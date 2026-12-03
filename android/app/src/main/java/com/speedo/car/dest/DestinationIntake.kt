package com.speedo.car.dest

import android.os.Handler
import android.os.Looper
import com.speedo.car.Controls
import com.speedo.car.Glance
import com.speedo.car.Here
import com.speedo.core.Destination
import com.speedo.core.DestinationParser
import com.speedo.core.DestinationRequest
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.Executors

/**
 * Every way a destination arrives ends here: the iPhone (Safari, Shortcut, Siri), Google Maps
 * on the Realme (share or "open with"), and Speedo's own search. It resolves the place and starts
 * Speedo's turn-by-turn straight away, like CarPlay does.
 */
object DestinationIntake {
    private val main = Handler(Looper.getMainLooper())
    private val worker = Executors.newSingleThreadExecutor()

    /** Blocking: for the web server's worker threads. */
    fun receive(request: DestinationRequest?, source: String): Result<Destination> {
        if (request == null) return Result.failure(IllegalArgumentException("Nothing to go to: type a place, an address or paste a maps link."))
        if (request is DestinationRequest.Search) {
            Glance.state.value.places.match(request.query)?.let { return Result.success(it).also { d -> start(d.getOrThrow(), source) } }
        }
        return runCatching { DestinationResolver.resolve(request, Glance.state.value.gps) }
            .onSuccess { start(it, source) }
            .onFailure { Glance.log("Destination not found: ${it.message}") }
    }

    /** Non-blocking: for intents from Google Maps and other apps on the Realme. */
    fun receiveText(text: String?, source: String) {
        val request = DestinationParser.parse(text)
        if (request == null) {
            Glance.log("Nothing to navigate to in what $source shared")
            return
        }
        Glance.update { it.copy(destinationNote = "Looking up what $source shared…") }
        worker.execute { receive(request, source) }
    }

    fun start(d: Destination, source: String) {
        val time = SimpleDateFormat("HH:mm", Locale.US).format(Date())
        val km = Here.kmTo(d.lat, d.lon)
        if (km > Here.MAX_TRIP_KM) {
            main.post {
                Glance.setDestination(d, "From $source: ${km.toInt()} km away, so not starting a route. Check the place.")
                Glance.log("Ignored a destination ${km.toInt()} km away: ${d.label()}")
            }
            return
        }
        if (source == "the iPhone" && com.speedo.car.ui.PlacesSetup.askFirst) {
            // Settings → Places → "Ask first": the place waits on Home with a Go button.
            main.post {
                Glance.setDestination(d, "From $source at $time: tap Go to start")
                Controls.updatePlaces { it.withRecent(d) }
                Glance.log("Destination from $source waiting for Go: ${d.label()}")
            }
            return
        }
        main.post {
            Glance.setDestination(d, "From $source at $time")
            Glance.log("Destination from $source: ${d.label()}")
            Controls.navigateTo(d)
        }
    }
}
