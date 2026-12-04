package com.speedo.car.ui

import android.content.Context
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlin.math.abs

/**
 * The left/right split on Home and Location. A handle between the two sides drags the split; it
 * snaps to a third, half or two thirds of the screen (like Android's split-screen divider), so it
 * never lands at an odd size. Double-tap the handle for half. Each tab remembers its own size.
 */
object SplitSetup {
    /** The first stop is "Essentials": a narrow dash with only the turn, speed and limit. */
    val SNAPS = listOf(0.2f, 1f / 3f, 0.5f, 2f / 3f)
    private val NAMES = listOf("Essentials", "One third", "Half", "Two thirds")
    const val ESSENTIALS = 0.2f
    /** The old fixed 340 dp dash on a 914 dp screen was close to a third. */
    const val DEFAULT = 1f / 3f
    val MIN_DASH: Dp = 170.dp

    fun name(f: Float) = NAMES[SNAPS.indexOf(nearest(f))]
    fun nearest(f: Float) = SNAPS.minBy { abs(it - f) }

    private val saved = androidx.compose.runtime.mutableStateMapOf<String, Float>()
    private fun p(c: Context) = c.getSharedPreferences("speedo", Context.MODE_PRIVATE)
    fun get(c: Context, key: String): Float = saved[key] ?: nearest(p(c).getFloat("split_$key", DEFAULT))
    fun set(c: Context, key: String, f: Float) {
        val v = nearest(f)
        saved[key] = v
        p(c).edit().putFloat("split_$key", v).apply()
    }
}

@Composable
fun SplitRow(
    key: String,
    modifier: Modifier = Modifier,
    /** False: only the right side, full width (Home's full-screen map). The right side stays in place so the map isn't rebuilt. */
    showLeft: Boolean = true,
    left: @Composable (Modifier) -> Unit,
    right: @Composable RowScope.(Modifier) -> Unit,
) {
    val c = LocalContext.current
    val stored = SplitSetup.get(c, key)
    var live by remember(key) { mutableStateOf<Float?>(null) }
    val fraction = live ?: stored
    val dragging = live != null
    val density = LocalDensity.current
    BoxWithConstraints(modifier.fillMaxSize()) {
        val total = maxWidth
        val totalPx = with(density) { total.toPx() }
        val minDash = SplitSetup.MIN_DASH
        val dashW = (total * fraction).coerceIn(minDash, total - minDash)
        Row(Modifier.fillMaxSize()) {
            if (showLeft) {
                left(Modifier.width(dashW).fillMaxHeight())
                Box(
                    Modifier.width(24.dp).fillMaxHeight()
                        .semantics { contentDescription = "Resize. Drag, or double-tap for half" }
                        .pointerInput(key) {
                            detectTapGestures(onDoubleTap = { SplitSetup.set(c, key, 0.5f) })
                        }
                        .pointerInput(key, totalPx) {
                            detectHorizontalDragGestures(
                                onDragStart = { live = SplitSetup.get(c, key) },
                                onDragEnd = {
                                    live?.let { SplitSetup.set(c, key, it) }
                                    live = null
                                },
                                onDragCancel = { live = null },
                            ) { change, dx ->
                                change.consume()
                                live = ((live ?: SplitSetup.get(c, key)) + dx / totalPx).coerceIn(0.17f, 0.75f)
                            }
                        },
                    contentAlignment = Alignment.Center,
                ) {
                    Box(
                        Modifier.size(width = if (dragging) 8.dp else 6.dp, height = if (dragging) 72.dp else 56.dp)
                            .clip(RoundedCornerShape(4.dp))
                            .background(if (dragging) Palette.accent else Palette.line),
                    )
                }
            }
            right(Modifier.weight(1f).fillMaxHeight())
        }
        if (dragging && showLeft) {
            // Where it will snap, shown while dragging.
            Text(
                SplitSetup.name(fraction), color = Palette.onAccent, fontSize = 15.sp, fontWeight = FontWeight.Bold,
                modifier = Modifier.align(Alignment.TopStart).offset(x = dashW - 30.dp, y = 120.dp)
                    .clip(RoundedCornerShape(14.dp)).background(Palette.accent).padding(horizontal = 14.dp, vertical = 8.dp),
            )
        }
    }
}
