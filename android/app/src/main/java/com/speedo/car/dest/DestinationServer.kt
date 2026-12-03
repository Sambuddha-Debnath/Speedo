package com.speedo.car.dest

import com.speedo.car.Controls
import com.speedo.car.Glance
import com.speedo.car.Here
import com.speedo.core.GpsVehicleEstimator
import java.util.Locale
import com.speedo.car.Wake
import com.speedo.core.AmsCommand
import com.speedo.core.Destination
import com.speedo.core.DestinationParser
import com.speedo.core.DestinationRequest
import org.json.JSONObject
import java.io.BufferedInputStream
import java.io.ByteArrayOutputStream
import java.io.InputStream
import java.net.InetSocketAddress
import java.net.ServerSocket
import java.net.Socket
import java.net.URLDecoder
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors

/**
 * A tiny web server on the iPhone hotspot network, so the iPhone can send a destination:
 * - Safari: open http://<speedo address>:8765 and type where to go;
 * - Shortcut: "Get contents of URL" http://<address>:8765/go?q=<Shortcut Input> (works from the
 *   share sheet of Apple Maps or Google Maps);
 * - POST /destination with JSON {"lat":..,"lon":..,"name":".."} or {"q":"..."}.
 */
class DestinationServer(private val port: Int = PORT) {
    @Volatile private var socket: ServerSocket? = null
    @Volatile private var stopped = false
    private val pool: ExecutorService = Executors.newCachedThreadPool()

    fun start() {
        pool.execute {
            try {
                val s = ServerSocket()
                s.reuseAddress = true
                s.bind(InetSocketAddress(port))
                socket = s
                Glance.log("Destination server listening on port $port")
                while (!stopped) {
                    val client = s.accept()
                    pool.execute { handle(client) }
                }
            } catch (e: Exception) {
                if (!stopped) Glance.log("Destination server stopped: ${e.message}")
            }
        }
    }

    fun stop() {
        stopped = true
        runCatching { socket?.close() }
        pool.shutdownNow()
    }

    private fun handle(client: Socket) {
        client.use { c ->
            runCatching {
                c.soTimeout = 15_000
                val input = BufferedInputStream(c.getInputStream())
                val requestLine = readLine(input) ?: return
                val headers = HashMap<String, String>()
                while (true) {
                    val line = readLine(input) ?: break
                    if (line.isEmpty()) break
                    val i = line.indexOf(':')
                    if (i > 0) headers[line.substring(0, i).trim().lowercase()] = line.substring(i + 1).trim()
                }
                val parts = requestLine.split(' ')
                val method = parts.getOrNull(0).orEmpty()
                val target = parts.getOrNull(1).orEmpty()
                val length = headers["content-length"]?.toIntOrNull()?.coerceIn(0, 65_536) ?: 0
                val body = if (length > 0) String(readBytes(input, length), Charsets.UTF_8) else ""
                val path = target.substringBefore('?')
                val params = query(target.substringAfter('?', ""))
                val (status, type, response) = route(method, path, params, headers["content-type"].orEmpty(), body)
                val bytes = response.toByteArray(Charsets.UTF_8)
                val out = c.getOutputStream()
                out.write(
                    ("HTTP/1.1 $status\r\nContent-Type: $type; charset=utf-8\r\nContent-Length: ${bytes.size}\r\n" +
                        "Cache-Control: no-store\r\nConnection: close\r\n\r\n").toByteArray(Charsets.US_ASCII),
                )
                out.write(bytes)
                out.flush()
            }.onFailure { Glance.log("Destination request failed: ${it.message}") }
        }
    }

    private fun route(method: String, path: String, params: Map<String, String>, contentType: String, body: String): Triple<String, String, String> {
        return when {
            method == "GET" && (path == "/" || path == "/index.html") -> Triple("200 OK", "text/html", page(null, null))
            method == "GET" && path == "/status" -> Triple("200 OK", "application/json", status())
            method == "GET" && path == "/setup" -> Triple("200 OK", "text/html", setupPage())
            method == "GET" && path == "/find" -> Triple("200 OK", "text/html", findPage(params["q"].orEmpty()))
            path == "/hello" -> {
                // The iPhone's car automation: bring Speedo up; "play=1" also starts the music.
                Controls.app.let { Wake.bringToFront(it, "the iPhone said hello") }
                if (params["play"] == "1") Controls.media(AmsCommand.PLAY)
                Triple("200 OK", "text/plain", "Speedo is ready")
            }
            method == "GET" && path == "/go" -> {
                val result = receive(fromParams(params))
                if (params["format"] == "text") {
                    Triple(if (result.isSuccess) "200 OK" else "422 Unprocessable Entity", "text/plain", message(result))
                } else {
                    Triple("200 OK", "text/html", page(result, params["q"]))
                }
            }
            method == "POST" && (path == "/destination" || path == "/go") -> {
                val request = if (contentType.contains("json") || body.trimStart().startsWith("{")) {
                    runCatching { fromJson(JSONObject(body)) }.getOrNull()
                } else if (contentType.contains("form")) {
                    fromParams(query(body))
                } else {
                    DestinationParser.parse(body)
                }
                val result = receive(request)
                Triple(if (result.isSuccess) "200 OK" else "422 Unprocessable Entity", "text/plain", message(result))
            }
            else -> Triple("404 Not Found", "text/plain", "Not found")
        }
    }

    private fun fromParams(p: Map<String, String>): DestinationRequest? {
        val lat = p["lat"]?.toDoubleOrNull()
        val lon = p["lon"]?.toDoubleOrNull() ?: p["lng"]?.toDoubleOrNull()
        if (lat != null && lon != null) return DestinationRequest.Resolved(Destination(lat, lon, p["name"]))
        return DestinationParser.parse(p["q"] ?: p["url"] ?: p["text"])
    }

    private fun fromJson(j: JSONObject): DestinationRequest? {
        if (j.has("lat") && (j.has("lon") || j.has("lng"))) {
            return DestinationRequest.Resolved(
                Destination(j.getDouble("lat"), if (j.has("lon")) j.getDouble("lon") else j.getDouble("lng"), j.optString("name").ifBlank { null }),
            )
        }
        return DestinationParser.parse(j.optString("q").ifBlank { j.optString("url") }.ifBlank { j.optString("text") })
    }

    private fun receive(request: DestinationRequest?): Result<Destination> = DestinationIntake.receive(request, "the iPhone")

    private fun message(r: Result<Destination>): String =
        r.fold({ "Sent to Speedo: ${it.label()}" }, { it.message ?: "Couldn't find that place" })

    private fun status(): String {
        val s = Glance.state.value
        return JSONObject()
            .put("iphoneLink", s.link.phase.name)
            .put("destination", s.destination?.let { JSONObject().put("lat", it.lat).put("lon", it.lon).put("name", it.name) } ?: JSONObject.NULL)
            // Read by tools/realme-test.sh on the real phone.
            .put("iphoneName", s.link.iphoneName ?: JSONObject.NULL)
            .put("notificationsShared", s.link.ancs)
            .put("musicShared", s.link.ams)
            .put("iphoneBattery", s.iphoneBattery ?: JSONObject.NULL)
            .put("nowPlaying", s.nowPlaying?.toString() ?: JSONObject.NULL)
            .put("gps", s.gps?.let {
                JSONObject().put("lat", it.lat).put("lon", it.lon).put("accuracyM", it.accuracy?.toDouble() ?: JSONObject.NULL)
                    .put("speedKmh", it.speedKmh?.toDouble() ?: JSONObject.NULL)
                    .put("ageS", (System.currentTimeMillis() - it.timeMillis) / 1000)
            } ?: JSONObject.NULL)
            .put("navigating", s.nav != null)
            .put("speedLimitKmh", s.speedLimitKmh ?: JSONObject.NULL)
            .put("roadName", s.roadName ?: JSONObject.NULL)
            .put("wifi", s.network.wifi).put("internet", s.network.internet)
            .put("iphoneHotspot", s.network.onIphoneHotspot).put("address", s.network.address ?: JSONObject.NULL)
            .put("demo", s.demo)
            .toString()
    }

    private fun page(result: Result<Destination>?, typed: String?): String {
        val note = when {
            result == null -> ""
            result.isSuccess -> """<p class="ok">✓ ${esc(message(result))}</p>"""
            else -> """<p class="bad">${esc(message(result))}</p>"""
        }
        val current = Glance.state.value.destination?.let { """<p class="muted">Now going to: ${esc(it.label())}</p>""" } ?: ""
        return """<!doctype html><html><head><meta charset="utf-8">
<meta name="viewport" content="width=device-width,initial-scale=1">
<meta name="apple-mobile-web-app-capable" content="yes"><title>Send to Speedo</title>
<style>
body{margin:0;font:17px -apple-system,system-ui,sans-serif;background:#0e1116;color:#f2f4f7;padding:24px 16px}
h1{font-size:24px;margin:0 0 16px}
form{display:flex;gap:8px}
input{flex:1;font-size:18px;padding:14px;border-radius:12px;border:1px solid #2a3240;background:#171c24;color:#f2f4f7}
button{font-size:18px;padding:14px 18px;border:0;border-radius:12px;background:#4c8dff;color:#fff;font-weight:600}
.row{display:block;margin:10px 0;padding:16px;border-radius:14px;background:#171c24;color:#f2f4f7;text-decoration:none;font-size:19px}
.row span{display:block;color:#9aa4b2;font-size:15px;margin-top:4px}
.ok{color:#3bc47a}.bad{color:#e5484d}.muted{color:#9aa4b2;font-size:15px}
</style></head><body>
<h1>Send a destination to Speedo</h1>
<form action="/find" method="get"><input name="q" placeholder="Place, address, or a maps link" value="${esc(if (result?.isSuccess == true) "" else typed.orEmpty())}" autofocus><button>Send</button></form>
<!--results-->$note$current
<p class="muted">Tip: Share → Add to Home Screen keeps this page one tap away. <a href="/setup" style="color:inherit">Set up Siri and the share button</a></p>
</body></html>"""
    }

    /**
     * The iPhone page's search: a short list of matches near the car, nearest first, so the
     * driver taps the right one. Maps links and coordinates skip the list and go straight away.
     */
    private fun findPage(q: String): String {
        val request = DestinationParser.parse(q)
        if (request !is DestinationRequest.Search) return page(receive(request), q)
        Glance.state.value.places.match(q)?.let { return page(receive(DestinationRequest.Resolved(it)), q) }
        val here = Here.best()
        val results = runCatching { DestinationResolver.searchMany(q, Glance.state.value.gps, 6) }
        val rows = results.getOrNull().orEmpty().joinToString("") { d ->
            val km = GpsVehicleEstimator.haversineKm(here.lat, here.lon, d.lat, d.lon)
            val link = String.format(Locale.US, "/go?lat=%.6f&lon=%.6f&name=", d.lat, d.lon) + java.net.URLEncoder.encode(d.label(), "UTF-8")
            """<a class="row" href="$link"><b>${esc(d.label())}</b><span>${String.format(Locale.US, "%.1f km away", km)}</span></a>"""
        }
        val body = when {
            results.isFailure -> """<p class="bad">Search needs the internet: ${esc(results.exceptionOrNull()?.message ?: "")}</p>"""
            rows.isEmpty() -> """<p class="bad">Nothing called “${esc(q)}” near the car. Try adding the area, e.g. “${esc(q)}, Indiranagar”.</p>"""
            else -> """<p class="muted">Tap the right one:</p>$rows"""
        }
        return page(null, q).replace("<!--results-->", body)
    }

    /** How to set up the iPhone side once: Shortcut, Siri and the car automation. */
    private fun setupPage(): String {
        val base = "http://" + (Glance.state.value.network.address ?: "172.20.10.5") + ":$port"
        return """<!doctype html><html><head><meta name="viewport" content="width=device-width,initial-scale=1">
<title>Set up Speedo on the iPhone</title><style>
body{font:17px -apple-system,system-ui;margin:0;padding:18px;background:#0b1114;color:#eaf6f4}
h1{font-size:24px}h2{font-size:19px;margin-top:26px;color:#2ec4b6}code{background:#1c292f;padding:2px 6px;border-radius:6px;word-break:break-all}
li{margin:8px 0}.note{color:#8fa6a3;font-size:15px}</style></head><body>
<h1>Speedo on your iPhone (one-time setup)</h1>
<p class="note">Speedo's address: <code>$base</code>. Keep Personal Hotspot's "Allow Others to Join" on, and the Realme joins by itself.</p>
<h2>1. "Send to Speedo" in the share sheet</h2><ol>
<li>Shortcuts → + → name it <b>Send to Speedo</b>. Tap ⓘ → turn on <b>Show in Share Sheet</b> (accepts URLs and Text).</li>
<li>Add <b>Get Contents of URL</b>: <code>$base/go?format=text&amp;q=</code> then insert <b>Shortcut Input</b> at the end.</li>
<li>Add <b>Show Notification</b> with <b>Contents of URL</b>.</li></ol>
<p>Now in Apple Maps or Google Maps: Share → <b>Send to Speedo</b>. Speedo starts turn-by-turn by itself.</p>
<h2>2. Siri: "Take me home" and "Send to car"</h2><ol>
<li>New shortcut named <b>Take me home</b>: Get Contents of URL <code>$base/go?format=text&amp;q=home</code>. Say "Hey Siri, take me home". Same for <code>q=work</code>.</li>
<li>New shortcut named <b>Send to car</b>: <b>Ask for Input</b> (Text) → Get Contents of URL <code>$base/go?format=text&amp;q=</code> + Provided Input. Say "Hey Siri, send to car", then the place.</li></ol>
<h2>3. When you get in the car</h2><ol>
<li>Shortcuts → Automation → + → <b>Bluetooth</b> (the Tiago's stereo) or <b>Driving Focus</b> → Run Immediately.</li>
<li>Actions: <b>Set Personal Hotspot</b> isn't available to Shortcuts, so leave Allow Others to Join on. Add Get Contents of URL <code>$base/hello?play=1</code> to wake Speedo and start the music.</li></ol>
<h2>Honest limits</h2><ul class="note">
<li>iOS can't turn Personal Hotspot on from a Shortcut; leaving "Allow Others to Join" on is enough for the Realme to join.</li>
<li>Siri can't read the place open on screen; use the share sheet for that.</li>
<li>Calls stay on the iPhone (or the car's Bluetooth). Speedo shows the caller and Answer/Decline.</li>
<li>If the address changes, set the Realme's Wi-Fi to a static IP of 172.20.10.5 (router 172.20.10.1, mask 255.255.255.240).</li></ul>
</body></html>"""
    }

    private fun esc(s: String) = s.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;").replace("\"", "&quot;")

    private fun query(q: String): Map<String, String> {
        if (q.isEmpty()) return emptyMap()
        val out = LinkedHashMap<String, String>()
        for (part in q.split('&')) {
            if (part.isEmpty()) continue
            val k = runCatching { URLDecoder.decode(part.substringBefore('='), "UTF-8") }.getOrDefault(part)
            val v = runCatching { URLDecoder.decode(part.substringAfter('=', ""), "UTF-8") }.getOrDefault("")
            if (k !in out) out[k] = v
        }
        return out
    }

    private fun readLine(input: InputStream): String? {
        val buf = ByteArrayOutputStream()
        while (true) {
            val b = input.read()
            if (b == -1) return if (buf.size() == 0) null else buf.toString("UTF-8")
            if (b == '\n'.code) break
            if (b != '\r'.code) buf.write(b)
            if (buf.size() > 16_384) break
        }
        return buf.toString("UTF-8")
    }

    private fun readBytes(input: InputStream, length: Int): ByteArray {
        val out = ByteArray(length)
        var read = 0
        while (read < length) {
            val n = input.read(out, read, length - read)
            if (n < 0) break
            read += n
        }
        return if (read == length) out else out.copyOf(read)
    }

    companion object {
        const val PORT = 8765
    }
}
