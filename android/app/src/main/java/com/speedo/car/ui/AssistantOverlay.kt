package com.speedo.car.ui

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.speedo.car.ai.Assistant
import com.speedo.car.ai.Assistant.Phase

/**
 * The assistant's card at the bottom of the screen: a live mic meter while listening, then what
 * was heard and the answer. Tap it to stop listening or to close an answer.
 */
@Composable
fun AssistantOverlay(modifier: Modifier = Modifier) {
    val phase = Assistant.phase
    AnimatedVisibility(
        visible = phase != Phase.IDLE, modifier = modifier,
        enter = fadeIn() + slideInVertically { it / 2 }, exit = fadeOut() + slideOutVertically { it / 2 },
    ) {
        val busy = phase == Phase.LISTENING || phase == Phase.HEARING || phase == Phase.THINKING
        Row(
            Modifier.widthIn(min = 320.dp, max = 620.dp).clip(RoundedCornerShape(22.dp))
                .background(Color(0xE6101418)).border(1.dp, if (phase == Phase.ERROR) Color(0xFFF5B400) else Color(0x33FFFFFF), RoundedCornerShape(22.dp))
                .clickable { if (busy) Assistant.cancel() else Assistant.dismiss() }
                .padding(horizontal = 18.dp, vertical = 14.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(
                Modifier.size(44.dp).clip(CircleShape).background(if (phase == Phase.LISTENING) Color(0xFF2F7BFF) else Color(0x22FFFFFF)),
                contentAlignment = Alignment.Center,
            ) { SvgIcon(if (phase == Phase.ERROR) Icon.WARN else Icon.MIC, Color.White, 22.dp) }
            Spacer(Modifier.width(14.dp))
            Column(Modifier.weight(1f, fill = false), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                val title = when (phase) {
                    Phase.LISTENING -> "Listening…"
                    Phase.HEARING -> "Got it…"
                    Phase.THINKING -> "Working it out…"
                    else -> null
                }
                if (Assistant.heard.isNotBlank()) Text("“${Assistant.heard}”", color = Color(0xB3FFFFFF), fontSize = 14.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(title ?: Assistant.answer, color = Color.White, fontSize = 18.sp, fontWeight = FontWeight.SemiBold, maxLines = 3, overflow = TextOverflow.Ellipsis)
                if (phase == Phase.LISTENING) Meter(Assistant.level)
                else if (busy) Text("Tap to stop", color = Color(0x80FFFFFF), fontSize = 12.sp)
            }
        }
    }
}

/** Twelve bars that fill with the mic level, so you can see Speedo hears you. */
@Composable
private fun Meter(level: Float) {
    Row(Modifier.height(16.dp).padding(top = 2.dp), horizontalArrangement = Arrangement.spacedBy(3.dp), verticalAlignment = Alignment.Bottom) {
        repeat(12) { i ->
            val on = level * 12 > i
            Box(Modifier.width(6.dp).fillMaxHeight(0.35f + 0.65f * (i % 4) / 3f).clip(RoundedCornerShape(2.dp)).background(if (on) Color(0xFF3DDC84) else Color(0x33FFFFFF)))
        }
    }
}
