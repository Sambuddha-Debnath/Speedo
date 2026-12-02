package com.speedo.car

import android.content.Intent
import android.os.Bundle
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import com.speedo.car.link.LinkService
import com.speedo.car.ui.SpeedoRoot
import com.speedo.car.ui.SpeedoTheme

class MainActivity : ComponentActivity() {
    lateinit var widgets: WidgetBoard
        private set

    private val permissionRequest = registerForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { result ->
        val denied = result.filterValues { !it }.keys
        if (denied.isNotEmpty()) Glance.log("Permissions not granted: ${denied.joinToString { it.substringAfterLast('.') }}")
        LinkService.refresh(this)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        WindowCompat.setDecorFitsSystemWindows(window, false)
        hideSystemBars()
        widgets = WidgetBoard(this)
        widgets.restore()
        setContent {
            SpeedoTheme {
                SpeedoRoot(widgets = widgets, onRequestPermissions = ::askPermissions)
            }
        }
        askPermissions()
        LinkService.start(this)
    }

    override fun onStart() {
        super.onStart()
        widgets.startListening()
    }

    override fun onStop() {
        widgets.stopListening()
        super.onStop()
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (hasFocus) hideSystemBars()
    }

    @Deprecated("Widget binding still uses activity results")
    @Suppress("DEPRECATION")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        if (!widgets.onActivityResult(requestCode, resultCode)) super.onActivityResult(requestCode, resultCode, data)
    }

    fun askPermissions() {
        val missing = SpeedoPermissions.missing(this)
        if (missing.isNotEmpty()) permissionRequest.launch(missing.toTypedArray()) else LinkService.refresh(this)
    }

    private fun hideSystemBars() {
        WindowInsetsControllerCompat(window, window.decorView).apply {
            hide(WindowInsetsCompat.Type.systemBars())
            systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        }
    }
}
