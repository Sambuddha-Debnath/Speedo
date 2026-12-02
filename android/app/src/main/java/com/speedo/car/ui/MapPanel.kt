package com.speedo.car.ui

import android.annotation.SuppressLint
import android.content.Context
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
import org.maplibre.android.maps.MapView
import org.maplibre.android.maps.Style

/** One MapLibre map with its lifecycle, the car's position and the destination pin. */
class MapHolder(context: Context) {
    val view: MapView = MapView(context)
    private var map: MapLibreMap? = null
    private var marker: Marker? = null
    private var destination: Destination? = null
    private var started = false
    private var resumed = false
    private var destroyed = false
    private var locationOn = false

    init {
        view.onCreate(null)
        view.getMapAsync { m ->
            map = m
            m.uiSettings.isLogoEnabled = false
            m.uiSettings.isCompassEnabled = false
            m.uiSettings.isRotateGesturesEnabled = false
            m.uiSettings.isTiltGesturesEnabled = false
            m.cameraPosition = CameraPosition.Builder().target(LatLng(12.9716, 77.5946)).zoom(12.0).build()
            m.setStyle(Style.Builder().fromUri(STYLE_URL)) { style ->
                enableLocation(m, style)
                applyDestination(moveCamera = true)
            }
        }
    }

    fun onStart() { if (!started && !destroyed) { view.onStart(); started = true } }
    fun onResume() { if (started && !resumed) { view.onResume(); resumed = true } }
    fun onPause() { if (resumed) { view.onPause(); resumed = false } }
    fun onStop() { if (started) { onPause(); view.onStop(); started = false } }

    fun destroy() {
        if (destroyed) return
        onStop()
        view.onDestroy()
        destroyed = true
    }

    fun showDestination(d: Destination?) {
        if (d == destination && marker != null) return
        destination = d
        applyDestination(moveCamera = true)
    }

    /** Back to following the car. */
    fun recenter() {
        val m = map ?: return
        if (locationOn) {
            runCatching {
                m.locationComponent.cameraMode = CameraMode.TRACKING_GPS
                m.animateCamera(CameraUpdateFactory.zoomTo(15.0))
            }
        } else {
            Glance.state.value.gps?.let { m.animateCamera(CameraUpdateFactory.newLatLngZoom(LatLng(it.lat, it.lon), 15.0)) }
        }
    }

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
            lc.activateLocationComponent(LocationComponentActivationOptions.builder(view.context, style).build())
            lc.isLocationComponentEnabled = true
            lc.renderMode = RenderMode.GPS
            lc.cameraMode = if (destination == null) CameraMode.TRACKING_GPS else CameraMode.NONE
            locationOn = true
        }.onFailure { Glance.log("Map location failed: ${it.message}") }
    }

    private fun applyDestination(moveCamera: Boolean) {
        val m = map ?: return
        if (m.style == null) return
        marker?.let { m.removeMarker(it) }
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
        const val STYLE_URL = "https://tiles.openfreemap.org/styles/liberty"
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

@Composable
fun MapPanel(holder: MapHolder, destination: Destination?, modifier: Modifier = Modifier) {
    AndroidView(factory = { holder.view }, modifier = modifier)
    LaunchedEffect(destination) { holder.showDestination(destination) }
}
