package com.speedo.car.link

import android.annotation.SuppressLint
import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothGatt
import android.bluetooth.BluetoothGattCallback
import android.bluetooth.BluetoothGattCharacteristic
import android.bluetooth.BluetoothGattDescriptor
import android.bluetooth.BluetoothGattServer
import android.bluetooth.BluetoothGattServerCallback
import android.bluetooth.BluetoothGattService
import android.bluetooth.BluetoothManager
import android.bluetooth.BluetoothProfile
import android.bluetooth.BluetoothStatusCodes
import android.bluetooth.le.AdvertiseCallback
import android.bluetooth.le.AdvertiseData
import android.bluetooth.le.AdvertiseSettings
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.ParcelUuid
import androidx.core.content.ContextCompat
import com.speedo.car.Glance
import com.speedo.car.LinkPhase
import com.speedo.car.LinkStatus
import com.speedo.car.SpeedoPermissions
import com.speedo.core.Ams
import com.speedo.core.AmsCommand
import com.speedo.core.Ancs
import com.speedo.core.AncsAttributes
import com.speedo.core.AncsCategory
import com.speedo.core.AncsEvent
import com.speedo.core.AncsNotificationEvent
import com.speedo.core.AncsResponseAssembler
import com.speedo.core.IncomingCall
import com.speedo.core.NowPlaying
import com.speedo.core.NowPlayingReducer
import com.speedo.core.PhoneNotification
import java.util.UUID

/**
 * The Bluetooth LE link to the iPhone, with no dongle and no iPhone app.
 *
 * 1. Speedo advertises as a peripheral that asks for Apple's notification service (ANCS).
 *    That makes it show up in the iPhone's Settings → Bluetooth.
 * 2. When the iPhone connects, Speedo opens a GATT client on the same link and bonds with it.
 * 3. Over that bond it subscribes to ANCS (calls, notifications) and AMS (now playing, music
 *    controls). These are Apple's published accessory services; no CarPlay or MFi is involved.
 *
 * Everything runs on the main thread; Bluetooth callbacks post back to it.
 */
@SuppressLint("MissingPermission")
class IphoneLink(private val context: Context) {
    private val manager = context.getSystemService(BluetoothManager::class.java)
    private val adapter: BluetoothAdapter? get() = manager?.adapter
    private val main = Handler(Looper.getMainLooper())
    private val prefs = context.getSharedPreferences("iphone", Context.MODE_PRIVATE)

    private var running = false
    private var server: BluetoothGattServer? = null
    private var advertising = false
    private var advertiseWithName = true
    private var gatt: BluetoothGatt? = null
    private var remote: BluetoothDevice? = null
    private val queue = GattQueue(main)
    private var subscribed = false
    /** When the current connection attempt started, and whether its services were found. */
    private var attemptAt = 0L
    private var discovered = false
    private var retries = 0
    /** Times we asked the same connection again for its services (iOS shows them only once the link is encrypted). */
    private var rediscovers = 0

    private val assembler = AncsResponseAssembler()
    private val events = HashMap<Long, AncsNotificationEvent>()
    private val pendingAttributes = ArrayDeque<Long>()
    private var fetchingUid: Long? = null
    private var nowPlaying = NowPlaying()
    private var supportedCommands: Set<AmsCommand> = emptySet()

    fun start() {
        if (running) return
        running = true
        val filter = IntentFilter().apply {
            addAction(BluetoothDevice.ACTION_BOND_STATE_CHANGED)
            addAction(BluetoothAdapter.ACTION_STATE_CHANGED)
        }
        ContextCompat.registerReceiver(context, receiver, filter, ContextCompat.RECEIVER_EXPORTED)
        bringUp()
        main.postDelayed(watchdog, WATCHDOG_MS)
    }

    /**
     * Keeps the link coming back by itself. The drive log showed a reconnect that stalled after
     * "mtu" and "discover" timed out: the half-open connection blocked every later attempt, so the
     * iPhone stayed unlinked for over an hour. Now a stuck attempt is closed and retried, with a
     * growing pause (5 s up to 60 s) so the iPhone's battery isn't hammered.
     */
    private val watchdog = object : Runnable {
        override fun run() {
            if (!running) return
            val linked = Glance.state.value.link.phase == LinkPhase.CONNECTED
            val a = adapter
            if (!linked && a != null && a.isEnabled && SpeedoPermissions.hasBluetooth(context)) {
                val now = System.currentTimeMillis()
                val g = gatt
                val pause = (5_000L shl retries.coerceAtMost(4)).coerceAtMost(60_000L)
                val phase = Glance.state.value.link.phase
                val limit = if (phase == LinkPhase.PAIRING) 90_000L else if (discovered) 30_000L else 25_000L
                if (g != null && now - attemptAt > limit) {
                    // Not linked in time: stalled steps, or services hidden until the link was encrypted.
                    Glance.log("iPhone link attempt stuck; starting again")
                    dropClient(g)
                    attemptAt = now
                } else if (g == null && now - attemptAt > pause) {
                    retries++
                    reconnectSaved()
                }
            }
            if (linked) retries = 0
            main.postDelayed(this, WATCHDOG_MS)
        }
    }

    private fun dropClient(g: BluetoothGatt) {
        runCatching { g.disconnect() }
        runCatching { g.close() }
        if (gatt == g) gatt = null
        queue.clear()
        subscribed = false
        discovered = false
        rediscovers = 0
    }

    fun stop() {
        if (!running) return
        running = false
        main.removeCallbacks(watchdog)
        runCatching { context.unregisterReceiver(receiver) }
        tearDown()
    }

    /** Stops and starts again, for example after permissions were granted. A working link is left alone. */
    fun restart() {
        if (Glance.state.value.link.phase == LinkPhase.CONNECTED) return
        tearDown()
        if (running) bringUp()
    }

    fun media(command: AmsCommand) {
        val g = gatt ?: return Glance.log("Music control ignored: the iPhone is not linked")
        val ch = g.getService(Ams.SERVICE)?.getCharacteristic(Ams.REMOTE_COMMAND)
            ?: return Glance.log("The iPhone is not sharing media controls")
        queue.enqueue("music $command") { write(g, ch, byteArrayOf(command.code.toByte())) }
    }

    fun notificationAction(uid: Long, positive: Boolean) {
        val g = gatt ?: return
        val cp = g.getService(Ancs.SERVICE)?.getCharacteristic(Ancs.CONTROL_POINT) ?: return
        queue.enqueue("action $uid") { write(g, cp, Ancs.performActionCommand(uid, positive)) }
    }

    // ---- set up and tear down ------------------------------------------------------------

    private fun bringUp() {
        val a = adapter
        when {
            a == null -> return status(LinkPhase.ERROR, "This phone has no Bluetooth.")
            !SpeedoPermissions.hasBluetooth(context) ->
                return status(LinkPhase.ERROR, "Speedo needs the Nearby devices permission. Open the iPhone screen and tap Grant permissions.")
            !a.isEnabled -> return status(LinkPhase.OFF, "Bluetooth is off. Turn it on to link the iPhone.")
        }
        openServer()
        startAdvertising()
        reconnectSaved()
    }

    private fun tearDown() {
        queue.clear()
        stopAdvertising()
        gatt?.let { runCatching { it.disconnect() }; runCatching { it.close() } }
        gatt = null
        remote = null
        subscribed = false
        runCatching { server?.close() }
        server = null
        resetSession()
    }

    private fun resetSession() {
        assembler.reset()
        events.clear()
        pendingAttributes.clear()
        fetchingUid = null
        Glance.update { it.copy(call = null, link = it.link.copy(ancs = false, ams = false)) }
    }

    private fun openServer() {
        if (server != null) return
        val s = manager?.openGattServer(context, serverCallback)
            ?: return status(LinkPhase.ERROR, "Couldn't open the Bluetooth server on this phone.")
        // A small Speedo service. Reading it needs encryption, which makes an iPhone pair.
        val service = BluetoothGattService(SPEEDO_SERVICE, BluetoothGattService.SERVICE_TYPE_PRIMARY)
        service.addCharacteristic(
            BluetoothGattCharacteristic(
                SPEEDO_INFO,
                BluetoothGattCharacteristic.PROPERTY_READ,
                BluetoothGattCharacteristic.PERMISSION_READ_ENCRYPTED,
            ),
        )
        s.addService(service)
        server = s
    }

    private fun startAdvertising() {
        if (advertising) return
        val advertiser = adapter?.bluetoothLeAdvertiser
            ?: return status(LinkPhase.ERROR, "This phone can't advertise over Bluetooth LE, so the iPhone can't find it.")
        val settings = AdvertiseSettings.Builder()
            .setAdvertiseMode(AdvertiseSettings.ADVERTISE_MODE_BALANCED)
            .setTxPowerLevel(AdvertiseSettings.ADVERTISE_TX_POWER_MEDIUM)
            .setConnectable(true)
            .setTimeout(0)
            .build()
        val data = AdvertiseData.Builder().setIncludeDeviceName(false).setIncludeTxPowerLevel(false).apply {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                addServiceSolicitationUuid(ParcelUuid(Ancs.SERVICE))
            } else {
                addServiceUuid(ParcelUuid(SPEEDO_SERVICE))
            }
        }.build()
        val scanResponse = AdvertiseData.Builder().setIncludeDeviceName(advertiseWithName).apply {
            if (!advertiseWithName) addServiceUuid(ParcelUuid(SPEEDO_SERVICE))
        }.build()
        runCatching { advertiser.startAdvertising(settings, data, scanResponse, advertiseCallback) }
            .onFailure { status(LinkPhase.ERROR, "Couldn't start Bluetooth advertising: ${it.message}") }
    }

    private fun stopAdvertising() {
        if (!advertising) return
        runCatching { adapter?.bluetoothLeAdvertiser?.stopAdvertising(advertiseCallback) }
        advertising = false
    }

    private val advertiseCallback = object : AdvertiseCallback() {
        override fun onStartSuccess(settingsInEffect: AdvertiseSettings?) {
            main.post {
                advertising = true
                if (remote == null) waitingStatus()
            }
        }

        override fun onStartFailure(errorCode: Int) {
            main.post {
                if (errorCode == ADVERTISE_FAILED_ALREADY_STARTED) {
                    advertising = true
                    return@post
                }
                if (errorCode == ADVERTISE_FAILED_DATA_TOO_LARGE && advertiseWithName) {
                    Glance.log("Phone name too long to advertise; advertising without it")
                    advertiseWithName = false
                    startAdvertising()
                    return@post
                }
                status(LinkPhase.ERROR, "Bluetooth advertising failed (code $errorCode). Turn Bluetooth off and on, then tap Restart link.")
            }
        }
    }

    private fun waitingStatus() {
        val name = runCatching { adapter?.name }.getOrNull() ?: "this phone"
        val saved = prefs.getString(KEY_NAME, null)
        val detail = if (saved != null) {
            "Waiting for $saved. On the iPhone, open Settings → Bluetooth and tap \"$name\" if it doesn't reconnect by itself."
        } else {
            "Ready to pair. On the iPhone, open Settings → Bluetooth and tap \"$name\" under Other Devices."
        }
        status(LinkPhase.ADVERTISING, detail)
    }

    /** Tries the iPhone paired before, in case it reconnects to us as a central. */
    private fun reconnectSaved() {
        val address = prefs.getString(KEY_ADDRESS, null) ?: return
        val device = runCatching { adapter?.getRemoteDevice(address) }.getOrNull() ?: return
        if (device.bondState != BluetoothDevice.BOND_BONDED) return
        if (gatt != null) return
        Glance.log("Trying to reconnect to the paired iPhone")
        remote = device
        attemptAt = System.currentTimeMillis()
        discovered = false
        gatt = device.connectGatt(context, true, clientCallback, BluetoothDevice.TRANSPORT_LE)
    }

    // ---- connection from the iPhone -------------------------------------------------------

    private val serverCallback = object : BluetoothGattServerCallback() {
        override fun onConnectionStateChange(device: BluetoothDevice, status: Int, newState: Int) {
            main.post {
                if (newState == BluetoothProfile.STATE_CONNECTED) onPeerConnected(device) else onPeerDisconnected(device)
            }
        }

        override fun onCharacteristicReadRequest(
            device: BluetoothDevice,
            requestId: Int,
            offset: Int,
            characteristic: BluetoothGattCharacteristic,
        ) {
            val value = "Speedo".toByteArray()
            val slice = if (offset < value.size) value.copyOfRange(offset, value.size) else ByteArray(0)
            runCatching { server?.sendResponse(device, requestId, BluetoothGatt.GATT_SUCCESS, offset, slice) }
        }
    }

    private fun onPeerConnected(device: BluetoothDevice) {
        if (remote?.address == device.address && gatt != null) return
        Glance.log("Bluetooth connection from ${label(device)}")
        gatt?.let { runCatching { it.close() } }
        remote = device
        status(LinkPhase.CONNECTING, "Connected to ${label(device)}. Reading its services…")
        connectClient(device)
    }

    private fun onPeerDisconnected(device: BluetoothDevice) {
        if (remote?.address != device.address) return
        Glance.log("${label(device)} disconnected")
    }

    private fun connectClient(device: BluetoothDevice) {
        queue.clear()
        subscribed = false
        resetSession()
        attemptAt = System.currentTimeMillis()
        discovered = false
        gatt = device.connectGatt(context, false, clientCallback, BluetoothDevice.TRANSPORT_LE)
    }

    private val clientCallback = object : BluetoothGattCallback() {
        override fun onConnectionStateChange(g: BluetoothGatt, status: Int, newState: Int) {
            main.post {
                if (g != gatt) return@post
                if (newState == BluetoothProfile.STATE_CONNECTED) {
                    remote = g.device
                    attemptAt = System.currentTimeMillis()
                    discovered = false
                    queue.clear()
                    queue.enqueue("mtu") { g.requestMtu(185) }
                    queue.enqueue("discover") { g.discoverServices() }
                } else {
                    onClientDisconnected(g, status)
                }
            }
        }

        override fun onMtuChanged(g: BluetoothGatt, mtu: Int, status: Int) {
            main.post { queue.done() }
        }

        override fun onServicesDiscovered(g: BluetoothGatt, status: Int) {
            main.post {
                queue.done()
                if (g != gatt) return@post
                if (status != BluetoothGatt.GATT_SUCCESS) {
                    Glance.log("iPhone services not read (status $status); retrying")
                    dropClient(g)
                    return@post
                }
                discovered = true
                onDiscovered(g)
            }
        }

        override fun onDescriptorWrite(g: BluetoothGatt, descriptor: BluetoothGattDescriptor, status: Int) {
            main.post {
                queue.done()
                if (status != BluetoothGatt.GATT_SUCCESS) onWriteFailed(g, "subscribe ${descriptor.characteristic.uuid}", status)
            }
        }

        override fun onCharacteristicWrite(g: BluetoothGatt, characteristic: BluetoothGattCharacteristic, status: Int) {
            main.post {
                queue.done()
                if (status != BluetoothGatt.GATT_SUCCESS) onWriteFailed(g, "write ${characteristic.uuid}", status)
            }
        }

        override fun onCharacteristicChanged(g: BluetoothGatt, characteristic: BluetoothGattCharacteristic, value: ByteArray) {
            val uuid = characteristic.uuid
            val copy = value.copyOf()
            main.post { onNotify(uuid, copy) }
        }

        override fun onCharacteristicRead(g: BluetoothGatt, characteristic: BluetoothGattCharacteristic, value: ByteArray, status: Int) {
            val uuid = characteristic.uuid
            val copy = value.copyOf()
            main.post {
                queue.done()
                if (status == BluetoothGatt.GATT_SUCCESS) onNotify(uuid, copy)
            }
        }

        @Deprecated("Used before Android 13")
        @Suppress("DEPRECATION")
        override fun onCharacteristicRead(g: BluetoothGatt, characteristic: BluetoothGattCharacteristic, status: Int) {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) return
            val uuid = characteristic.uuid
            val copy = characteristic.value?.copyOf() ?: ByteArray(0)
            main.post {
                queue.done()
                if (status == BluetoothGatt.GATT_SUCCESS) onNotify(uuid, copy)
            }
        }

        @Deprecated("Used before Android 13")
        @Suppress("DEPRECATION")
        override fun onCharacteristicChanged(g: BluetoothGatt, characteristic: BluetoothGattCharacteristic) {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) return
            val uuid = characteristic.uuid
            val copy = characteristic.value?.copyOf() ?: return
            main.post { onNotify(uuid, copy) }
        }
    }

    private fun onClientDisconnected(g: BluetoothGatt, status: Int) {
        Glance.log("iPhone link closed (status $status)")
        runCatching { g.close() }
        gatt = null
        remote = null
        queue.clear()
        subscribed = false
        resetSession()
        discovered = false
        attemptAt = System.currentTimeMillis()
        if (running) {
            waitingStatus()
            // Quick first retry; the watchdog keeps trying after that.
            main.postDelayed({ if (running && gatt == null) reconnectSaved() }, 2_000)
        }
    }

    private fun onDiscovered(g: BluetoothGatt) {
        val ancs = g.getService(Ancs.SERVICE)
        val ams = g.getService(Ams.SERVICE)
        Glance.log("Services found: notifications=${ancs != null}, media=${ams != null}")
        Glance.update { it.copy(link = it.link.copy(ancs = ancs != null, ams = ams != null)) }
        if (ancs == null && ams == null) {
            if (g.device.bondState == BluetoothDevice.BOND_NONE) {
                status(LinkPhase.PAIRING, "Pairing… accept the request on the iPhone.")
                g.device.createBond()
            } else if (rediscovers < 3) {
                // The log showed this right after reconnecting, then a full restart a minute later
                // found them. Asking the same connection again after a few seconds is quicker.
                rediscovers++
                Glance.log("iPhone hasn't shown notifications or media yet; asking again ($rediscovers)")
                attemptAt = System.currentTimeMillis()
                main.postDelayed({ if (running && gatt == g) queue.enqueue("discover") { g.discoverServices() } }, 3_000L)
            } else {
                status(LinkPhase.ERROR, "Connected, but this device isn't sharing iPhone notifications or media.")
            }
            return
        }
        rediscovers = 0
        when (g.device.bondState) {
            BluetoothDevice.BOND_NONE -> {
                status(LinkPhase.PAIRING, "Pairing… tap Pair on the iPhone, then Allow for notifications.")
                g.device.createBond()
            }
            BluetoothDevice.BOND_BONDING -> status(LinkPhase.PAIRING, "Pairing… tap Pair on the iPhone.")
            else -> subscribe(g)
        }
    }

    private fun subscribe(g: BluetoothGatt) {
        if (subscribed) return
        subscribed = true
        val name = label(g.device)
        prefs.edit().putString(KEY_ADDRESS, g.device.address).putString(KEY_NAME, name).apply()
        val ancs = g.getService(Ancs.SERVICE)
        val ams = g.getService(Ams.SERVICE)
        ancs?.let {
            enableNotify(g, it.getCharacteristic(Ancs.DATA_SOURCE))
            enableNotify(g, it.getCharacteristic(Ancs.NOTIFICATION_SOURCE))
        }
        ams?.let { service ->
            enableNotify(g, service.getCharacteristic(Ams.REMOTE_COMMAND))
            val entity = service.getCharacteristic(Ams.ENTITY_UPDATE)
            if (entity != null) {
                enableNotify(g, entity)
                queue.enqueue("subscribe player") { write(g, entity, Ams.subscribePlayer()) }
                queue.enqueue("subscribe track") { write(g, entity, Ams.subscribeTrack()) }
            }
        }
        // iPhone battery level (standard Battery Service), for the iPhone tab and the low-battery warning.
        g.getService(BATTERY_SERVICE)?.getCharacteristic(BATTERY_LEVEL)?.let { level ->
            enableNotify(g, level)
            queue.enqueue("read battery") { readCharacteristic(g, level) }
        }
        queue.enqueue("linked") {
            if (subscribed) {
                val what = listOfNotNull(
                    if (ancs != null) "calls and notifications" else null,
                    if (ams != null) "music" else null,
                ).joinToString(" and ")
                status(LinkPhase.CONNECTED, "Linked to $name: $what.", name)
            }
            false
        }
    }

    private fun onWriteFailed(g: BluetoothGatt, what: String, status: Int) {
        Glance.log("iPhone refused $what (status $status)")
        val authProblem = status == GATT_INSUFFICIENT_AUTHENTICATION ||
            status == GATT_INSUFFICIENT_ENCRYPTION || status == GATT_AUTH_FAIL
        if (authProblem && subscribed) {
            subscribed = false
            queue.clear()
            if (g.device.bondState != BluetoothDevice.BOND_BONDED) {
                status(LinkPhase.PAIRING, "Pairing… tap Pair on the iPhone, then Allow for notifications.")
                g.device.createBond()
            } else {
                status(
                    LinkPhase.ERROR,
                    "The iPhone didn't allow notifications. On the iPhone, open Settings → Bluetooth, tap ⓘ next to this phone and turn on Share System Notifications.",
                )
            }
        }
    }

    // ---- data from the iPhone -------------------------------------------------------------

    private fun onNotify(uuid: UUID, value: ByteArray) {
        when (uuid) {
            Ancs.NOTIFICATION_SOURCE -> Ancs.parseNotificationSource(value)?.let(::onAncsEvent)
            Ancs.DATA_SOURCE -> assembler.feed(value).forEach(::onAncsAttributes)
            Ams.ENTITY_UPDATE -> Ams.parseEntityUpdate(value)?.let { update ->
                nowPlaying = NowPlayingReducer.apply(nowPlaying, update, System.currentTimeMillis())
                Glance.update { it.copy(nowPlaying = nowPlaying) }
            }
            BATTERY_LEVEL -> value.firstOrNull()?.let { b -> Glance.update { it.copy(iphoneBattery = b.toInt() and 0xFF) } }
            Ams.REMOTE_COMMAND -> supportedCommands = AmsCommand.parseSupported(value)
        }
    }

    private fun onAncsEvent(e: AncsNotificationEvent) {
        when (e.event) {
            AncsEvent.REMOVED -> {
                events.remove(e.uid)
                Glance.update { s ->
                    s.copy(
                        call = s.call?.takeIf { it.uid != e.uid },
                        banner = s.banner?.takeIf { it.uid != e.uid },
                        notifications = s.notifications.filterNot { it.uid == e.uid },
                    )
                }
            }
            AncsEvent.ADDED, AncsEvent.MODIFIED -> {
                events[e.uid] = e
                if (e.category == AncsCategory.INCOMING_CALL) {
                    Glance.update { s ->
                        if (s.call?.uid == e.uid) s else s.copy(
                            call = IncomingCall(e.uid, "Incoming call", e.hasPositiveAction, e.hasNegativeAction),
                        )
                    }
                }
                pendingAttributes.addLast(e.uid)
                pumpAttributes()
            }
            AncsEvent.UNKNOWN -> Unit
        }
    }

    private fun pumpAttributes() {
        if (fetchingUid != null) return
        val g = gatt ?: return
        val cp = g.getService(Ancs.SERVICE)?.getCharacteristic(Ancs.CONTROL_POINT) ?: return
        var uid = pendingAttributes.removeFirstOrNull() ?: return
        while (!events.containsKey(uid)) uid = pendingAttributes.removeFirstOrNull() ?: return
        fetchingUid = uid
        val asked = uid
        queue.enqueue("details $uid") { write(g, cp, Ancs.getAttributesCommand(asked)) }
        main.postDelayed({
            if (fetchingUid == asked) {
                Glance.log("No details for notification $asked; skipping")
                fetchingUid = null
                assembler.reset()
                pumpAttributes()
            }
        }, 4_000)
    }

    private fun onAncsAttributes(a: AncsAttributes) {
        if (fetchingUid == a.uid) fetchingUid = null
        val e = events[a.uid]
        if (e != null) {
            val n = PhoneNotification(
                uid = a.uid,
                category = e.category,
                appId = a.appId,
                title = a.title,
                subtitle = a.subtitle,
                message = a.message,
                positiveLabel = a.positiveLabel,
                negativeLabel = a.negativeLabel,
                flags = e.flags,
                receivedAtMillis = System.currentTimeMillis(),
            )
            if (e.category == AncsCategory.INCOMING_CALL) {
                Glance.update {
                    it.copy(call = IncomingCall(a.uid, a.title.ifBlank { "Unknown caller" }, e.hasPositiveAction, e.hasNegativeAction))
                }
            } else {
                Glance.update { s ->
                    val list = (listOf(n) + s.notifications.filterNot { it.uid == n.uid }).take(40)
                    val showBanner = !e.preExisting && !e.silent && e.event == AncsEvent.ADDED
                    s.copy(notifications = list, banner = if (showBanner) n else s.banner)
                }
            }
        }
        pumpAttributes()
    }

    // ---- GATT helpers ---------------------------------------------------------------------

    private fun enableNotify(g: BluetoothGatt, ch: BluetoothGattCharacteristic?) {
        if (ch == null) return
        queue.enqueue("notify ${ch.uuid}") {
            if (!g.setCharacteristicNotification(ch, true)) return@enqueue false
            val cccd = ch.getDescriptor(CCCD) ?: return@enqueue false
            writeDescriptor(g, cccd, BluetoothGattDescriptor.ENABLE_NOTIFICATION_VALUE)
        }
    }

    @android.annotation.SuppressLint("MissingPermission")
    private fun readCharacteristic(g: BluetoothGatt, ch: BluetoothGattCharacteristic): Boolean = g.readCharacteristic(ch)

    @Suppress("DEPRECATION")
    private fun writeDescriptor(g: BluetoothGatt, d: BluetoothGattDescriptor, value: ByteArray): Boolean =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            g.writeDescriptor(d, value) == BluetoothStatusCodes.SUCCESS
        } else {
            d.value = value
            g.writeDescriptor(d)
        }

    @Suppress("DEPRECATION")
    private fun write(g: BluetoothGatt, ch: BluetoothGattCharacteristic, value: ByteArray): Boolean {
        val type = if (ch.properties and BluetoothGattCharacteristic.PROPERTY_WRITE != 0) {
            BluetoothGattCharacteristic.WRITE_TYPE_DEFAULT
        } else {
            BluetoothGattCharacteristic.WRITE_TYPE_NO_RESPONSE
        }
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            g.writeCharacteristic(ch, value, type) == BluetoothStatusCodes.SUCCESS
        } else {
            ch.writeType = type
            ch.value = value
            g.writeCharacteristic(ch)
        }
    }

    // ---- bonding and Bluetooth on/off ------------------------------------------------------

    private val receiver = object : BroadcastReceiver() {
        override fun onReceive(c: Context, intent: Intent) {
            when (intent.action) {
                BluetoothDevice.ACTION_BOND_STATE_CHANGED -> onBondChanged(intent)
                BluetoothAdapter.ACTION_STATE_CHANGED -> {
                    when (intent.getIntExtra(BluetoothAdapter.EXTRA_STATE, -1)) {
                        BluetoothAdapter.STATE_ON -> if (running) bringUp()
                        BluetoothAdapter.STATE_OFF -> {
                            tearDown()
                            status(LinkPhase.OFF, "Bluetooth is off. Turn it on to link the iPhone.")
                        }
                    }
                }
            }
        }
    }

    private fun onBondChanged(intent: Intent) {
        @Suppress("DEPRECATION")
        val device: BluetoothDevice = intent.getParcelableExtra(BluetoothDevice.EXTRA_DEVICE) ?: return
        if (device.address != remote?.address) return
        val state = intent.getIntExtra(BluetoothDevice.EXTRA_BOND_STATE, BluetoothDevice.ERROR)
        val previous = intent.getIntExtra(BluetoothDevice.EXTRA_PREVIOUS_BOND_STATE, BluetoothDevice.ERROR)
        when (state) {
            BluetoothDevice.BOND_BONDED -> {
                Glance.log("Paired with ${label(device)}")
                val g = gatt ?: return
                main.postDelayed({ if (gatt == g) onDiscovered(g) }, 500)
            }
            BluetoothDevice.BOND_NONE -> if (previous == BluetoothDevice.BOND_BONDING) {
                status(LinkPhase.ERROR, "Pairing was cancelled or failed. Tap the phone again in the iPhone's Settings → Bluetooth.")
            }
        }
    }

    private fun label(device: BluetoothDevice): String =
        runCatching { device.name }.getOrNull()?.takeIf { it.isNotBlank() } ?: "iPhone"

    private fun status(phase: LinkPhase, detail: String, name: String? = null) {
        Glance.update { s ->
            s.copy(link = LinkStatus(phase, detail, name ?: s.link.iphoneName ?: prefs.getString(KEY_NAME, null), s.link.ancs, s.link.ams))
        }
        Glance.log(detail)
    }

    companion object {
        val SPEEDO_SERVICE: UUID = UUID.fromString("5bd0a000-6e2f-4c1b-9f1e-53504545444f")
        val SPEEDO_INFO: UUID = UUID.fromString("5bd0a001-6e2f-4c1b-9f1e-53504545444f")
        val CCCD: UUID = UUID.fromString("00002902-0000-1000-8000-00805f9b34fb")
        val BATTERY_SERVICE: UUID = UUID.fromString("0000180f-0000-1000-8000-00805f9b34fb")
        val BATTERY_LEVEL: UUID = UUID.fromString("00002a19-0000-1000-8000-00805f9b34fb")
        private const val GATT_INSUFFICIENT_AUTHENTICATION = 5
        private const val GATT_INSUFFICIENT_ENCRYPTION = 15
        private const val GATT_AUTH_FAIL = 137
        private const val KEY_ADDRESS = "address"
        private const val KEY_NAME = "name"
        private const val WATCHDOG_MS = 5_000L
    }
}
