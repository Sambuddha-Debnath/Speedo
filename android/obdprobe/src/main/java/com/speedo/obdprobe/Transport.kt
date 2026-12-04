package com.speedo.obdprobe

import android.annotation.SuppressLint
import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothGatt
import android.bluetooth.BluetoothGattCallback
import android.bluetooth.BluetoothGattCharacteristic
import android.bluetooth.BluetoothGattDescriptor
import android.bluetooth.BluetoothProfile
import android.bluetooth.BluetoothSocket
import android.content.Context
import java.io.IOException
import java.util.UUID
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

/** A text pipe to the ELM327: send one command, get everything up to its ">" prompt. */
interface Transport {
    val kind: String
    /** Throws IOException when the link is gone. Returns what arrived, even without a prompt, on timeout. */
    fun send(command: String, timeoutMs: Long): String
    fun close()
}

/** Bluetooth Classic adapters (most cheap "OBDII" ones): the serial port profile. */
@SuppressLint("MissingPermission")
class ClassicTransport private constructor(private val socket: BluetoothSocket) : Transport {
    override val kind = "Bluetooth Classic (serial)"
    private val input = socket.inputStream
    private val output = socket.outputStream

    override fun send(command: String, timeoutMs: Long): String {
        while (input.available() > 0) input.read() // anything stale
        output.write((command + "\r").toByteArray(Charsets.US_ASCII))
        output.flush()
        val out = StringBuilder()
        val end = System.currentTimeMillis() + timeoutMs
        while (System.currentTimeMillis() < end) {
            if (input.available() > 0) {
                val c = input.read()
                if (c < 0) throw IOException("adapter closed the link")
                if (c == '>'.code) return out.toString()
                out.append(c.toChar())
            } else {
                Thread.sleep(5)
            }
        }
        return out.toString()
    }

    override fun close() {
        runCatching { socket.close() }
    }

    companion object {
        private val SPP = UUID.fromString("00001101-0000-1000-8000-00805F9B34FB")

        /** Tries the normal way, then insecure, then channel 1 directly (some clones need it). */
        fun open(device: BluetoothDevice, log: (String) -> Unit): ClassicTransport {
            runCatching { BluetoothAdapter.getDefaultAdapter()?.cancelDiscovery() }
            val attempts = listOf<Pair<String, () -> BluetoothSocket>>(
                "secure SPP" to { device.createRfcommSocketToServiceRecord(SPP) },
                "insecure SPP" to { device.createInsecureRfcommSocketToServiceRecord(SPP) },
                "channel 1" to {
                    device.javaClass.getMethod("createRfcommSocket", Int::class.javaPrimitiveType).invoke(device, 1) as BluetoothSocket
                },
            )
            var last: Throwable? = null
            for ((name, make) in attempts) {
                val socket = runCatching { make() }.getOrElse { last = it; log("  $name: ${it.message}"); null } ?: continue
                try {
                    socket.connect()
                    log("  connected with $name")
                    return ClassicTransport(socket)
                } catch (e: Exception) {
                    last = e
                    log("  $name failed: ${e.message}")
                    runCatching { socket.close() }
                }
            }
            throw IOException("couldn't open the serial link: ${last?.message}")
        }
    }
}

/** Bluetooth LE adapters (Vgate iCar, Veepeak BLE, Konnwei…): a notify characteristic and a write one. */
@SuppressLint("MissingPermission")
@Suppress("DEPRECATION")
class BleTransport private constructor() : Transport {
    override val kind = "Bluetooth LE"
    private var gatt: BluetoothGatt? = null
    private var writeChar: BluetoothGattCharacteristic? = null
    private val buffer = StringBuilder()
    private val lock = Object()
    @Volatile private var connected = false
    @Volatile private var ready = CountDownLatch(1)
    @Volatile private var writeDone = CountDownLatch(1)
    private var failure: String? = null
    private var log: (String) -> Unit = {}

    private val callback = object : BluetoothGattCallback() {
        override fun onConnectionStateChange(g: BluetoothGatt, status: Int, newState: Int) {
            if (newState == BluetoothProfile.STATE_CONNECTED) {
                connected = true
                log("  LE connected (status $status), finding services")
                g.discoverServices()
            } else {
                connected = false
                failure = "disconnected (status $status)"
                ready.countDown()
                synchronized(lock) { lock.notifyAll() }
            }
        }

        override fun onServicesDiscovered(g: BluetoothGatt, status: Int) {
            for (s in g.services) {
                log("  service ${s.uuid}: " + s.characteristics.joinToString { "${it.uuid.toString().substring(4, 8)}(${props(it.properties)})" })
            }
            val pick = pickCharacteristics(g)
            if (pick == null) {
                failure = "no serial-like characteristic found"
                ready.countDown()
                return
            }
            val (notify, write) = pick
            log("  using notify ${notify.uuid} and write ${write.uuid}")
            writeChar = write
            g.setCharacteristicNotification(notify, true)
            val cccd = notify.getDescriptor(CCCD)
            if (cccd != null) {
                cccd.value = if (notify.properties and BluetoothGattCharacteristic.PROPERTY_NOTIFY != 0)
                    BluetoothGattDescriptor.ENABLE_NOTIFICATION_VALUE else BluetoothGattDescriptor.ENABLE_INDICATION_VALUE
                g.writeDescriptor(cccd)
            } else {
                ready.countDown()
            }
        }

        override fun onDescriptorWrite(g: BluetoothGatt, d: BluetoothGattDescriptor, status: Int) {
            ready.countDown()
        }

        @Deprecated("Deprecated in Android")
        override fun onCharacteristicChanged(g: BluetoothGatt, c: BluetoothGattCharacteristic) {
            val text = String(c.value ?: return, Charsets.US_ASCII)
            synchronized(lock) {
                buffer.append(text)
                lock.notifyAll()
            }
        }

        override fun onCharacteristicWrite(g: BluetoothGatt, c: BluetoothGattCharacteristic, status: Int) {
            writeDone.countDown()
        }
    }

    override fun send(command: String, timeoutMs: Long): String {
        val g = gatt ?: throw IOException("not connected")
        val c = writeChar ?: throw IOException("not connected")
        if (!connected) throw IOException(failure ?: "disconnected")
        synchronized(lock) { buffer.setLength(0) }
        val bytes = (command + "\r").toByteArray(Charsets.US_ASCII)
        val noResponse = c.properties and BluetoothGattCharacteristic.PROPERTY_WRITE_NO_RESPONSE != 0 &&
            c.properties and BluetoothGattCharacteristic.PROPERTY_WRITE == 0
        c.writeType = if (noResponse) BluetoothGattCharacteristic.WRITE_TYPE_NO_RESPONSE else BluetoothGattCharacteristic.WRITE_TYPE_DEFAULT
        for (chunk in bytes.toList().chunked(20)) {
            writeDone = CountDownLatch(1)
            c.value = chunk.toByteArray()
            var tries = 0
            while (!g.writeCharacteristic(c)) {
                if (++tries > 20) throw IOException("write refused")
                Thread.sleep(20)
            }
            writeDone.await(1, TimeUnit.SECONDS)
        }
        val end = System.currentTimeMillis() + timeoutMs
        synchronized(lock) {
            while (true) {
                val i = buffer.indexOf(">")
                if (i >= 0) return buffer.substring(0, i)
                if (!connected) throw IOException(failure ?: "disconnected")
                val left = end - System.currentTimeMillis()
                if (left <= 0) return buffer.toString()
                lock.wait(left)
            }
        }
    }

    override fun close() {
        runCatching { gatt?.disconnect() }
        runCatching { gatt?.close() }
        gatt = null
        connected = false
    }

    companion object {
        private val CCCD = UUID.fromString("00002902-0000-1000-8000-00805f9b34fb")
        /** Services ELM327 BLE clones are known to use, best first. */
        private val KNOWN = listOf("0000fff0", "0000ffe0", "000018f0", "e7810a71", "0000ae30", "49535343")
        private val SKIP = listOf("00001800", "00001801", "0000180a", "0000180f")

        private fun props(p: Int) = buildString {
            if (p and BluetoothGattCharacteristic.PROPERTY_READ != 0) append('R')
            if (p and BluetoothGattCharacteristic.PROPERTY_WRITE != 0) append('W')
            if (p and BluetoothGattCharacteristic.PROPERTY_WRITE_NO_RESPONSE != 0) append('w')
            if (p and BluetoothGattCharacteristic.PROPERTY_NOTIFY != 0) append('N')
            if (p and BluetoothGattCharacteristic.PROPERTY_INDICATE != 0) append('I')
        }

        private fun pickCharacteristics(g: BluetoothGatt): Pair<BluetoothGattCharacteristic, BluetoothGattCharacteristic>? {
            val services = g.services
                .filter { s -> SKIP.none { s.uuid.toString().startsWith(it) } }
                .sortedBy { s -> KNOWN.indexOfFirst { s.uuid.toString().startsWith(it) }.let { if (it < 0) 99 else it } }
            for (s in services) {
                val notify = s.characteristics.firstOrNull {
                    it.properties and (BluetoothGattCharacteristic.PROPERTY_NOTIFY or BluetoothGattCharacteristic.PROPERTY_INDICATE) != 0
                } ?: continue
                val write = s.characteristics.firstOrNull {
                    it.properties and (BluetoothGattCharacteristic.PROPERTY_WRITE or BluetoothGattCharacteristic.PROPERTY_WRITE_NO_RESPONSE) != 0
                } ?: continue
                return notify to write
            }
            return null
        }

        fun open(context: Context, device: BluetoothDevice, log: (String) -> Unit): BleTransport {
            val t = BleTransport()
            t.log = log
            t.gatt = device.connectGatt(context, false, t.callback, BluetoothDevice.TRANSPORT_LE)
            if (!t.ready.await(20, TimeUnit.SECONDS)) {
                t.close()
                throw IOException("LE connection timed out")
            }
            t.failure?.let { t.close(); throw IOException(it) }
            return t
        }
    }
}
