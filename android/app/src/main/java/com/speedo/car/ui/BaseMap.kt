package com.speedo.car.ui

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.speedo.core.LatLon
import org.maplibre.android.camera.CameraPosition
import org.maplibre.android.geometry.LatLng
import org.maplibre.android.maps.MapLibreMap
import org.maplibre.android.maps.MapLibreMapOptions
import org.maplibre.android.maps.MapView
import org.maplibre.android.maps.Style
import kotlin.math.PI
import kotlin.math.atan
import kotlin.math.ln
import kotlin.math.log2
import kotlin.math.tan

/**
 * Web Mercator framing shared by a still map and the Canvas drawn over it, so lines drawn in
 * Compose land on the right streets. Units: the world is 0..1 across and down.
 */
class MapFit(private val cx: Double, private val cy: Double, val scale: Double, private val w: Float, private val h: Float) {
    fun pt(lat: Double, lon: Double): Offset = Offset((w / 2 + (mx(lon) - cx) * scale).toFloat(), (h / 2 + (my(lat) - cy) * scale).toFloat())
    fun pt(p: LatLon): Offset = pt(p.lat, p.lon)

    /** MapLibre zoom for this framing: the world is 512 dp wide at zoom 0. */
    fun zoom(density: Float): Double = log2(scale / (512.0 * density))
    val center: LatLng get() = LatLng(lat(cy), (cx * 360.0) - 180.0)

    companion object {
        fun mx(lon: Double) = (lon + 180.0) / 360.0
        fun my(lat: Double): Double {
            val r = Math.toRadians(lat.coerceIn(-85.0, 85.0))
            return (1 - ln(tan(r) + 1 / kotlin.math.cos(r)) / PI) / 2
        }
        fun lat(y: Double) = Math.toDegrees(atan(kotlin.math.sinh(PI * (1 - 2 * y))))

        /** Fits [points] inside [w]×[h] px with [pad] px spare, no closer than street level. */
        fun of(points: List<LatLon>, w: Float, h: Float, pad: Float, density: Float, maxZoom: Double = 16.5): MapFit? {
            if (points.isEmpty() || w <= 0 || h <= 0) return null
            val xs = points.map { mx(it.lon) }
            val ys = points.map { my(it.lat) }
            val x0 = xs.min(); val x1 = xs.max(); val y0 = ys.min(); val y1 = ys.max()
            val maxScale = 512.0 * density * Math.pow(2.0, maxZoom)
            val sx = if (x1 - x0 > 1e-12) (w - pad * 2) / (x1 - x0) else maxScale
            val sy = if (y1 - y0 > 1e-12) (h - pad * 2) / (y1 - y0) else maxScale
            val scale = minOf(sx, sy, maxScale).coerceAtLeast(512.0 * density * 2)
            return MapFit((x0 + x1) / 2, (y0 + y1) / 2, scale, w, h)
        }
    }
}

/**
 * A still street map framed on [points], with [overlay] drawn over it in the same projection.
 * No gestures, so drawings never slide off their streets. Offline, the map stays plain and the
 * overlay still shows.
 */
@Composable
fun BaseMap(points: List<LatLon>, night: Boolean, modifier: Modifier, pad: Float = 40f, overlay: @Composable (MapFit?) -> Unit) {
    BoxWithConstraints(modifier) {
        val density = LocalDensity.current.density
        val wPx = constraints.maxWidth.toFloat()
        val hPx = constraints.maxHeight.toFloat()
        val fit = remember(points, wPx, hPx) { MapFit.of(points, wPx, hPx, pad * density, density) }
        val context = LocalContext.current
        val view = remember {
            MapView(context, MapLibreMapOptions.createFromAttributes(context).textureMode(true)).apply { onCreate(null) }
        }
        val mapRef = remember { arrayOfNulls<MapLibreMap>(1) }
        val styleNight = remember { BooleanArray(2) } // [has style, is night]
        val lifecycle = LocalLifecycleOwner.current.lifecycle
        DisposableEffect(lifecycle, view) {
            val obs = LifecycleEventObserver { _, e ->
                when (e) {
                    Lifecycle.Event.ON_START -> view.onStart()
                    Lifecycle.Event.ON_RESUME -> view.onResume()
                    Lifecycle.Event.ON_PAUSE -> view.onPause()
                    Lifecycle.Event.ON_STOP -> view.onStop()
                    else -> Unit
                }
            }
            if (lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED)) view.onStart()
            if (lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)) view.onResume()
            lifecycle.addObserver(obs)
            onDispose {
                lifecycle.removeObserver(obs)
                view.onPause(); view.onStop(); view.onDestroy()
            }
        }
        LaunchedEffect(view) {
            view.getMapAsync { m ->
                mapRef[0] = m
                m.uiSettings.setAllGesturesEnabled(false)
                m.uiSettings.isLogoEnabled = false
                m.uiSettings.isCompassEnabled = false
                m.uiSettings.isAttributionEnabled = false
                apply(m, fit, density, night, styleNight)
            }
        }
        LaunchedEffect(fit, night) { mapRef[0]?.let { apply(it, fit, density, night, styleNight) } }
        Box(Modifier.fillMaxSize()) {
            AndroidView(factory = { view }, modifier = Modifier.fillMaxSize())
            overlay(fit)
        }
    }
}

private fun apply(m: MapLibreMap, fit: MapFit?, density: Float, night: Boolean, styleNight: BooleanArray) {
    if (!styleNight[0] || styleNight[1] != night) {
        styleNight[0] = true; styleNight[1] = night
        m.setStyle(Style.Builder().fromUri(if (night) MapHolder.NIGHT_STYLE else MapHolder.DAY_STYLE))
    }
    fit?.let { m.cameraPosition = CameraPosition.Builder().target(it.center).zoom(it.zoom(density)).tilt(0.0).bearing(0.0).build() }
}
