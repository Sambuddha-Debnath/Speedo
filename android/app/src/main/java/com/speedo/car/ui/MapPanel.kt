package com.speedo.car.ui

import android.annotation.SuppressLint
import android.content.Context
import android.view.GestureDetector
import android.view.MotionEvent
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.speedo.car.Glance
import com.speedo.car.SpeedoPermissions
import com.speedo.core.Destination
import com.speedo.core.LatLon
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import org.maplibre.android.annotations.Marker
import org.maplibre.android.annotations.MarkerOptions
import org.maplibre.android.camera.CameraPosition
import org.maplibre.android.camera.CameraUpdateFactory
import org.maplibre.android.geometry.LatLng
import org.maplibre.android.geometry.LatLngBounds
import org.maplibre.android.location.LocationComponentActivationOptions
import org.maplibre.android.location.modes.CameraMode
import org.maplibre.android.location.modes.RenderMode
import org.maplibre.android.maps.MapLibreMap
import org.maplibre.android.maps.MapLibreMapOptions
import org.maplibre.android.maps.MapView
import org.maplibre.android.maps.Style
import org.maplibre.android.style.layers.LineLayer
import org.maplibre.android.style.layers.Property
import org.maplibre.android.style.layers.PropertyFactory
import org.maplibre.android.style.sources.GeoJsonSource
import org.maplibre.geojson.Feature
import org.maplibre.geojson.FeatureCollection
import org.maplibre.geojson.LineString
import org.maplibre.geojson.Point

/** One MapLibre map with its lifecycle: the car, the destination pin, the route and a replayed track. */
@SuppressLint("ClickableViewAccessibility")
class MapHolder(context: Context) {
    val view: MapView = MapView(context, MapLibreMapOptions.createFromAttributes(context).textureMode(true))
    private var map: MapLibreMap? = null
    private var marker: Marker? = null
    private var destination: Destination? = null
    private var route: List<LatLon>? = null
    private var track: List<LatLon>? = null
    private var navigating = false
    private var night: Boolean? = null
    private var started = false
    private var resumed = false
    private var destroyed = false
    private var locationOn = false
    private var doubleTap: (() -> Unit)? = null
    private val taps = GestureDetector(context, object : GestureDetector.SimpleOnGestureListener() {
        override fun onDoubleTap(e: MotionEvent): Boolean {
            val f = doubleTap ?: return false
            f()
            return true
        }
    })

    init {
        view.onCreate(null)
        view.setOnTouchListener { _, e ->
            taps.onTouchEvent(e)
            false
        }
        view.getMapAsync { m ->
            map = m
            m.addOnCameraMoveStartedListener { reason ->
                if (reason == MapLibreMap.OnCameraMoveStartedListener.REASON_API_GESTURE && navigating) userPanned = true
            }
            m.uiSettings.isLogoEnabled = false
            m.uiSettings.isCompassEnabled = false
            m.uiSettings.isTiltGesturesEnabled = false
            m.uiSettings.isDoubleTapGesturesEnabled = doubleTap == null
            m.cameraPosition = CameraPosition.Builder().target(LatLng(12.9716, 77.5946)).zoom(12.0).build()
            applyStyle(Glance.state.value.night)
        }
    }

    /** A double tap runs [f] instead of zooming in; null restores double-tap zoom. */
    fun onDoubleTap(f: (() -> Unit)?) {
        doubleTap = f
        map?.uiSettings?.isDoubleTapGesturesEnabled = f == null
    }

    fun onStart() { if (!started && !destroyed) { view.onStart(); started = true } }
    fun onResume() { if (started && !resumed) { view.onResume(); resumed = true } }
    fun onPause() { if (resumed) { view.onPause(); resumed = false } }
    fun onStop() { if (started) { onPause(); view.onStop(); started = false } }

    fun destroy() {
        if (destroyed) return
        destroyed = true
        onStop()
        view.onDestroy()
        destroyed = true
    }

    fun applyStyle(isNight: Boolean) {
        val m = map ?: return
        if (night == isNight && m.style != null) return
        night = isNight
        locationOn = false
        marker = null
        m.setStyle(Style.Builder().fromUri(if (isNight) NIGHT_STYLE else DAY_STYLE)) { style ->
            style.addSource(GeoJsonSource(ROUTE_SOURCE))
            style.addSource(GeoJsonSource(TRACK_SOURCE))
            addTraffic(style)
            style.addLayer(
                LineLayer(TRACK_LAYER, TRACK_SOURCE).withProperties(
                    PropertyFactory.lineColor("#F2B84B"),
                    PropertyFactory.lineWidth(5f),
                    PropertyFactory.lineCap(Property.LINE_CAP_ROUND),
                    PropertyFactory.lineJoin(Property.LINE_JOIN_ROUND),
                ),
            )
            style.addLayer(
                LineLayer(ROUTE_CASING, ROUTE_SOURCE).withProperties(
                    PropertyFactory.lineColor("#1B3F8F"),
                    PropertyFactory.lineWidth(11f),
                    PropertyFactory.lineCap(Property.LINE_CAP_ROUND),
                    PropertyFactory.lineJoin(Property.LINE_JOIN_ROUND),
                ),
            )
            style.addLayer(
                LineLayer(ROUTE_LAYER, ROUTE_SOURCE).withProperties(
                    PropertyFactory.lineColor("#4C8DFF"),
                    PropertyFactory.lineWidth(7f),
                    PropertyFactory.lineCap(Property.LINE_CAP_ROUND),
                    PropertyFactory.lineJoin(Property.LINE_JOIN_ROUND),
                ),
            )
            enableLocation(m, style)
            drawLine(ROUTE_SOURCE, route)
            showAlternatives(alts)
            drawLine(TRACK_SOURCE, track)
            frameTrack(track)
            applyDestination(moveCamera = route == null && track == null)
            if (navigating) follow()
        }
    }

    fun showDestination(d: Destination?) {
        if (d == destination && marker != null) return
        destination = d
        applyDestination(moveCamera = !navigating && track == null)
    }

    fun showRoute(points: List<LatLon>?, guiding: Boolean) {
        if (points !== route) {
            route = points
            lastRemainingDraw = System.currentTimeMillis()
            drawLine(ROUTE_SOURCE, points)
        }
        if (guiding && !navigating) {
            navigating = true
            follow()
        } else if (!guiding && navigating) {
            navigating = false
            overview = false
            drawLine(JOIN_SOURCE, null)
            joinShown = false
            map?.let {
                camera(it, zoom = null, tilt = 0.0, top = 0.0)
                if (locationOn) runCatching { it.locationComponent.cameraMode = CameraMode.TRACKING }
            }
        }
    }

    private var trafficKey = ""

    /** TomTom traffic colours and incident icons, under Speedo's route, when a key is set. */
    private fun addTraffic(style: Style) {
        trafficKey = if (com.speedo.car.nav.Traffic.enabled && com.speedo.car.nav.Traffic.showOnMap) com.speedo.car.nav.Traffic.key else ""
        if (trafficKey.isBlank()) return
        runCatching {
            style.addSource(org.maplibre.android.style.sources.RasterSource(TRAFFIC_FLOW, org.maplibre.android.style.sources.TileSet("2.2.0", com.speedo.car.nav.Traffic.flowTiles()), 256))
            style.addSource(org.maplibre.android.style.sources.RasterSource(TRAFFIC_INCIDENTS, org.maplibre.android.style.sources.TileSet("2.2.0", com.speedo.car.nav.Traffic.incidentTiles()), 256))
            style.addLayer(org.maplibre.android.style.layers.RasterLayer(TRAFFIC_FLOW, TRAFFIC_FLOW).withProperties(PropertyFactory.rasterOpacity(0.85f)))
            style.addLayer(org.maplibre.android.style.layers.RasterLayer(TRAFFIC_INCIDENTS, TRAFFIC_INCIDENTS))
        }.onFailure { Glance.log("Traffic layer failed: ${it.message}") }
    }

    /** Re-applies the style when the traffic key or switch changes. */
    fun refreshTraffic() {
        val want = if (com.speedo.car.nav.Traffic.enabled && com.speedo.car.nav.Traffic.showOnMap) com.speedo.car.nav.Traffic.key else ""
        if (want == trafficKey) return
        val n = night ?: return
        night = !n
        applyStyle(n)
    }

    private var alts: List<List<LatLon>>? = null

    /** Other routes on offer, drawn grey under the chosen one. */
    fun showAlternatives(lines: List<List<LatLon>>?) {
        alts = lines
        if (destroyed) return
        if (!ensureLayer(ALT_SOURCE, ALT_LAYER, "#8A96A8", 6f, 0.8f, lines?.firstOrNull())) return
        val source = map?.style?.getSourceAs<GeoJsonSource>(ALT_SOURCE) ?: return
        val features = lines.orEmpty().filter { it.size >= 2 }.map { pts -> Feature.fromGeometry(LineString.fromLngLats(pts.map { Point.fromLngLat(it.lon, it.lat) })) }
        source.setGeoJson(FeatureCollection.fromFeatures(features))
    }

    /** A past trip, drawn and framed on the map. */
    fun showTrack(points: List<LatLon>?) {
        track = points
        drawLine(TRACK_SOURCE, points)
        frameTrack(points)
    }

    private fun frameTrack(points: List<LatLon>?) {
        val m = map ?: return
        if (points != null && points.size >= 2) {
            if (locationOn) runCatching { m.locationComponent.cameraMode = CameraMode.NONE }
            val b = LatLngBounds.Builder()
            points.forEach { b.include(LatLng(it.lat, it.lon)) }
            runCatching { m.animateCamera(CameraUpdateFactory.newLatLngBounds(b.build(), 60)) }
        }
    }

    /** Back to following the car. */
    fun recenter() {
        val m = map ?: return
        if (navigating) {
            follow()
            return
        }
        if (locationOn) {
            runCatching {
                m.locationComponent.cameraMode = CameraMode.TRACKING
                m.animateCamera(CameraUpdateFactory.zoomTo(15.0))
            }
        } else {
            Glance.state.value.gps?.let { m.animateCamera(CameraUpdateFactory.newLatLngZoom(LatLng(it.lat, it.lon), 15.0)) }
        }
    }

    /** While guiding Speedo moves the camera itself on every fix (see [guideCamera]). */
    private fun follow() {
        val m = map ?: return
        overview = false
        userPanned = false
        lastZoom = 16.6
        if (locationOn) {
            // Same as the builds that ran clean on the emulator: tracking with the heading, then tilt.
            runCatching {
                m.locationComponent.cameraMode = CameraMode.TRACKING_GPS
                m.locationComponent.zoomWhileTracking(16.6, 800)
                m.animateCamera(CameraUpdateFactory.tiltTo(GUIDE_TILT))
            }
            return
        }
        val fix = Glance.state.value.gps ?: return
        val p = Glance.state.value.nav?.progress
        val at = p?.snapped ?: LatLon(fix.lat, fix.lon)
        runCatching {
            m.animateCamera(
                CameraUpdateFactory.newCameraPosition(
                    CameraPosition.Builder().target(LatLng(at.lat, at.lon)).zoom(16.6).tilt(GUIDE_TILT)
                        .bearing(p?.routeBearing ?: fix.bearing?.toDouble() ?: 0.0).build(),
                ),
                800,
            )
        }
    }

    /** Set when the driver drags the map during guidance; the locate button resumes following. */
    private var userPanned = false

    @SuppressLint("MissingPermission")
    fun enableLocationIfAllowed() {
        val m = map ?: return
        val style = m.style ?: return
        enableLocation(m, style)
    }

    @SuppressLint("MissingPermission")
    private fun enableLocation(m: MapLibreMap, style: Style) {
        if (locationOn || !SpeedoPermissions.hasLocation(view.context)) return
        runCatching {
            val lc = m.locationComponent
            // The puck follows Speedo's own fixes (fused location, or the demo drive), not a second GPS listener.
            lc.activateLocationComponent(LocationComponentActivationOptions.builder(view.context, style).useDefaultLocationEngine(false).build())
            lc.isLocationComponentEnabled = true
            lc.renderMode = RenderMode.GPS
            lc.cameraMode = if (destination == null && track == null) CameraMode.TRACKING else CameraMode.NONE
            locationOn = true
            Glance.state.value.gps?.let(::showFix)
        }.onFailure { Glance.log("Map location failed: ${it.message}") }
    }

    private var lastZoom = 0.0
    private var lastRemainingDraw = 0L
    private var joinShown = false
    private var overview = false

    /**
     * Moves the location puck to Speedo's latest fix. While guiding it works like phone
     * navigation: the puck sits on the road (snapped to the route) pointing along it, the
     * camera zooms out on fast roads and in before a turn, the part already driven disappears,
     * and a dotted line leads from a car park to the start of the route.
     */
    fun showFix(fix: com.speedo.car.GpsFix) {
        // Never touch the GL map after it was stopped or destroyed (the emulator tour crashed in the renderer).
        if (destroyed || !started) return
        val progress = Glance.state.value.nav?.progress
        val snapped = if (navigating) progress?.snapped else null
        val l = android.location.Location("speedo").apply {
            latitude = snapped?.lat ?: fix.lat
            longitude = snapped?.lon ?: fix.lon
            time = fix.timeMillis
            ((if (snapped != null) progress?.routeBearing?.toFloat() else null) ?: fix.bearing)?.let { bearing = it }
            fix.speedKmh?.let { speed = it / 3.6f }
            fix.accuracy?.let { accuracy = it }
            fix.altitude?.let { altitude = it }
        }
        if (locationOn) runCatching { map?.locationComponent?.forceLocationUpdate(l) }
        if (navigating && progress != null) guideCamera(fix, progress)
    }

    private fun guideCamera(fix: com.speedo.car.GpsFix, p: com.speedo.core.RouteState) {
        val m = map ?: return
        val now = System.currentTimeMillis()
        // Map sources change rarely: frequent GeoJSON updates crashed the emulator's map renderer.
        // The route line is trimmed to what's ahead every 30 s; the line to the route is drawn once and cleared on joining.
        if (now - lastRemainingDraw > 30_000) {
            lastRemainingDraw = now
            drawLine(ROUTE_SOURCE, remainingRoute(p))
        }
        val wantJoin = !p.joined
        if (wantJoin != joinShown) {
            joinShown = wantJoin
            drawLine(JOIN_SOURCE, if (wantJoin) route?.firstOrNull()?.let { listOf(LatLon(fix.lat, fix.lon), it) } else null)
        }
        if (overview || userPanned) return
        val speed = fix.speedKmh ?: 0f
        val target = when {
            p.distanceToNextM < 150 -> 17.6
            p.distanceToNextM < 400 -> 17.0
            speed > 70 -> 15.4
            speed > 45 -> 16.0
            else -> 16.6
        }
        if (locationOn) {
            // The location layer follows the (snapped) arrow and its heading; Speedo only changes the zoom.
            if (kotlin.math.abs(target - lastZoom) >= 0.3) {
                lastZoom = target
                runCatching { m.locationComponent.zoomWhileTracking(target, 1_500) }
            }
            return
        }
        // Without the location layer, move the camera with the car by hand.
        lastZoom += (target - lastZoom).coerceIn(-0.25, 0.25)
        val at = p.snapped ?: LatLon(fix.lat, fix.lon)
        val bearing = p.routeBearing?.takeIf { p.snapped != null } ?: fix.bearing?.toDouble() ?: m.cameraPosition.bearing
        // Heading-up, tilted, with the car in the lower part of the map so more road ahead shows.
        runCatching {
            m.animateCamera(
                CameraUpdateFactory.newCameraPosition(
                    CameraPosition.Builder().target(LatLng(at.lat, at.lon)).zoom(lastZoom).tilt(GUIDE_TILT).bearing(bearing)
                        .build(),
                ),
                900,
            )
        }
    }

    /** Tilt and top padding back to normal (after guidance), then follow the car north-up again. */
    private fun camera(m: MapLibreMap, zoom: Double?, tilt: Double, top: Double) {
        runCatching {
            val b = CameraPosition.Builder(m.cameraPosition).tilt(tilt).bearing(0.0).padding(0.0, top, 0.0, 0.0)
            zoom?.let { b.zoom(it) }
            m.moveCamera(CameraUpdateFactory.newCameraPosition(b.build()))
        }
    }

    /**
     * Extra lines (other routes, the line to the route) get their source and layer only when
     * there is something to draw, under Speedo's route. Keeps the map as simple as the builds
     * that never crashed the emulator's renderer. Returns false when there is nothing to draw.
     */
    private fun ensureLayer(sourceId: String, layerId: String, color: String, width: Float, opacity: Float, sample: List<LatLon>?): Boolean {
        val style = map?.style ?: return false
        if (style.getSource(sourceId) != null) return true
        if (sample == null || sample.size < 2) return false
        runCatching {
            style.addSource(GeoJsonSource(sourceId))
            style.addLayerBelow(
                LineLayer(layerId, sourceId).withProperties(
                    PropertyFactory.lineColor(color),
                    PropertyFactory.lineWidth(width),
                    PropertyFactory.lineOpacity(opacity),
                    PropertyFactory.lineCap(Property.LINE_CAP_ROUND),
                    PropertyFactory.lineJoin(Property.LINE_JOIN_ROUND),
                ),
                ROUTE_CASING,
            )
        }
        return style.getSource(sourceId) != null
    }

    /** The route ahead of the car only. */
    private fun remainingRoute(p: com.speedo.core.RouteState): List<LatLon>? {
        val pts = route ?: return null
        if (pts.size < 2 || p.alongM <= 0) return pts
        var acc = 0.0
        for (i in 1 until pts.size) {
            acc += com.speedo.core.RouteTracker.distanceM(pts[i - 1], pts[i])
            if (acc >= p.alongM) return listOfNotNull(p.snapped) + pts.subList(i, pts.size)
        }
        return pts.takeLast(2)
    }

    /** Whole remaining route on screen; tap again to follow the car. Returns true when now in overview. */
    fun toggleOverview(): Boolean {
        val m = map ?: return false
        if (!navigating) return false
        overview = !overview
        if (overview) {
            if (locationOn) runCatching { m.locationComponent.cameraMode = CameraMode.NONE }
            val pts = remainingRoute(Glance.state.value.nav?.progress ?: return false.also { overview = false }) ?: return false
            val b = LatLngBounds.Builder()
            pts.forEach { b.include(LatLng(it.lat, it.lon)) }
            Glance.state.value.gps?.let { b.include(LatLng(it.lat, it.lon)) }
            runCatching {
                m.moveCamera(CameraUpdateFactory.newCameraPosition(CameraPosition.Builder(m.cameraPosition).tilt(0.0).padding(0.0, 0.0, 0.0, 0.0).build()))
                m.animateCamera(CameraUpdateFactory.newLatLngBounds(b.build(), 80))
            }
        } else {
            follow()
        }
        return overview
    }

    private fun drawLine(sourceId: String, points: List<LatLon>?) {
        if (destroyed) return
        if (sourceId == JOIN_SOURCE && !ensureLayer(JOIN_SOURCE, JOIN_LAYER, "#4C8DFF", 4f, 0.55f, points)) return
        val source = map?.style?.getSourceAs<GeoJsonSource>(sourceId) ?: return
        if (points == null || points.size < 2) {
            source.setGeoJson(FeatureCollection.fromFeatures(emptyList<Feature>()))
        } else {
            source.setGeoJson(Feature.fromGeometry(LineString.fromLngLats(points.map { Point.fromLngLat(it.lon, it.lat) })))
        }
    }

    private fun applyDestination(moveCamera: Boolean) {
        val m = map ?: return
        if (m.style == null) return
        marker?.let { runCatching { m.removeMarker(it) } }
        marker = null
        val d = destination ?: return
        val target = LatLng(d.lat, d.lon)
        marker = m.addMarker(MarkerOptions().position(target).title(d.label()))
        if (!moveCamera) return
        if (locationOn) runCatching { m.locationComponent.cameraMode = CameraMode.NONE }
        val here = Glance.state.value.gps
        if (here != null) {
            val bounds = LatLngBounds.Builder().include(target).include(LatLng(here.lat, here.lon)).build()
            runCatching { m.animateCamera(CameraUpdateFactory.newLatLngBounds(bounds, 120)) }
        } else {
            m.animateCamera(CameraUpdateFactory.newLatLngZoom(target, 14.0))
        }
    }

    companion object {
        /** OpenFreeMap: free OpenStreetMap vector tiles, no key. */
        const val DAY_STYLE = "https://tiles.openfreemap.org/styles/liberty"
        const val NIGHT_STYLE = "https://tiles.openfreemap.org/styles/dark"
        private const val ROUTE_SOURCE = "speedo-route"
        private const val TRACK_SOURCE = "speedo-track"
        private const val ROUTE_LAYER = "speedo-route-line"
        private const val ROUTE_CASING = "speedo-route-casing"
        private const val TRACK_LAYER = "speedo-track-line"
        private const val JOIN_SOURCE = "speedo-join"
        /** 45° tilt with the car about a third up the map: steeper views drew so far to the horizon that the emulator's map renderer crashed. */
        private const val GUIDE_TILT = 45.0
        private const val GUIDE_PAD = 0.3
        private const val ALT_SOURCE = "speedo-alts"
        private const val TRAFFIC_FLOW = "speedo-traffic-flow"
        private const val TRAFFIC_INCIDENTS = "speedo-traffic-incidents"
        private const val ALT_LAYER = "speedo-alts-line"
        private const val JOIN_LAYER = "speedo-join-line"
    }
}

@Composable
fun rememberMapHolder(): MapHolder {
    val context = LocalContext.current
    val holder = remember { MapHolder(context) }
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    DisposableEffect(lifecycle, holder) {
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_START -> holder.onStart()
                Lifecycle.Event.ON_RESUME -> {
                    holder.onResume()
                    holder.enableLocationIfAllowed()
                }
                Lifecycle.Event.ON_PAUSE -> holder.onPause()
                Lifecycle.Event.ON_STOP -> holder.onStop()
                else -> Unit
            }
        }
        lifecycle.addObserver(observer)
        onDispose {
            lifecycle.removeObserver(observer)
            holder.destroy()
        }
    }
    return holder
}

/** The map for live screens: destination, route and day/night follow Speedo's state. */
@Composable
fun MapPanel(
    holder: MapHolder,
    destination: Destination?,
    modifier: Modifier = Modifier,
    route: List<LatLon>? = null,
    guiding: Boolean = false,
    night: Boolean = true,
    alternatives: List<List<LatLon>>? = null,
) {
    AndroidView(factory = { holder.view }, modifier = modifier)
    LaunchedEffect(night) { holder.applyStyle(night) }
    LaunchedEffect(destination) { holder.showDestination(destination) }
    LaunchedEffect(route, guiding) { holder.showRoute(route, guiding) }
    LaunchedEffect(alternatives) { holder.showAlternatives(alternatives) }
    LaunchedEffect(com.speedo.car.nav.Traffic.key, com.speedo.car.nav.Traffic.showOnMap) { holder.refreshTraffic() }
    // Fewer map frames once parked or on a low battery; full rate while driving.
    LaunchedEffect(holder) {
        com.speedo.car.Glance.state.map { com.speedo.car.Power.mapFps(com.speedo.car.Power.mode(it)) }.distinctUntilChanged()
            .collect { fps -> runCatching { holder.view.setMaximumFps(fps) } }
    }
    LaunchedEffect(holder) {
        com.speedo.car.Glance.state.map { it.gps }.distinctUntilChanged().collect { fix -> fix?.let(holder::showFix) }
    }
}
