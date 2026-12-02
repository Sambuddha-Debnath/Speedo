package com.speedo.car.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.speedo.car.Controls
import com.speedo.car.Glance
import com.speedo.car.LinkPhase
import com.speedo.car.LinkStatus
import com.speedo.core.AmsCommand
import com.speedo.core.IncomingCall
import com.speedo.core.NowPlaying
import com.speedo.core.PhoneNotification
import kotlinx.coroutines.delay

@Composable
fun Panel(modifier: Modifier = Modifier, padding: Dp = 14.dp, content: @Composable ColumnScope.() -> Unit) {
    Column(
        modifier
            .clip(RoundedCornerShape(18.dp))
            .background(Palette.panel)
            .padding(padding),
        content = content,
    )
}

@Composable
fun Label(text: String, color: Color = Palette.muted, size: TextUnit = 13.sp, modifier: Modifier = Modifier) =
    Text(text.uppercase(), color = color, fontSize = size, fontWeight = FontWeight.SemiBold, letterSpacing = 1.sp, modifier = modifier)

@Composable
fun BigButton(text: String, color: Color = Palette.panel2, textColor: Color = Palette.text, modifier: Modifier = Modifier, onClick: () -> Unit) {
    Box(
        modifier
            .heightIn(min = 56.dp)
            .clip(RoundedCornerShape(14.dp))
            .background(color)
            .clickable(onClick = onClick)
            .padding(horizontal = 18.dp, vertical = 12.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(text, color = textColor, fontSize = 17.sp, fontWeight = FontWeight.SemiBold, maxLines = 1)
    }
}

/** A ticking clock for progress bars and the rail clock. */
@Composable
fun rememberNow(periodMs: Long = 1_000): Long {
    val now by produceState(System.currentTimeMillis()) {
        while (true) {
            value = System.currentTimeMillis()
            delay(periodMs)
        }
    }
    return now
}

fun linkColor(link: LinkStatus): Color = when (link.phase) {
    LinkPhase.CONNECTED -> Palette.good
    LinkPhase.ADVERTISING, LinkPhase.CONNECTING, LinkPhase.PAIRING, LinkPhase.STARTING -> Palette.warn
    LinkPhase.OFF, LinkPhase.ERROR -> Palette.bad
}

@Composable
fun StatusDot(color: Color, size: Dp = 10.dp) = Box(Modifier.size(size).clip(CircleShape).background(color))

enum class Glyph { PLAY, PAUSE, NEXT, PREVIOUS }

@Composable
fun MediaGlyph(glyph: Glyph, color: Color = Palette.text, size: Dp = 26.dp) {
    Canvas(Modifier.size(size)) {
        val w = this.size.width
        val h = this.size.height
        fun triangle(left: Float, right: Float, pointRight: Boolean) {
            val p = Path()
            if (pointRight) {
                p.moveTo(left, h * 0.15f); p.lineTo(right, h / 2); p.lineTo(left, h * 0.85f)
            } else {
                p.moveTo(right, h * 0.15f); p.lineTo(left, h / 2); p.lineTo(right, h * 0.85f)
            }
            p.close()
            drawPath(p, color)
        }
        when (glyph) {
            Glyph.PLAY -> triangle(w * 0.22f, w * 0.88f, true)
            Glyph.PAUSE -> {
                drawRect(color, Offset(w * 0.2f, h * 0.15f), Size(w * 0.2f, h * 0.7f))
                drawRect(color, Offset(w * 0.6f, h * 0.15f), Size(w * 0.2f, h * 0.7f))
            }
            Glyph.NEXT -> {
                triangle(w * 0.1f, w * 0.7f, true)
                drawRect(color, Offset(w * 0.72f, h * 0.15f), Size(w * 0.14f, h * 0.7f))
            }
            Glyph.PREVIOUS -> {
                drawRect(color, Offset(w * 0.14f, h * 0.15f), Size(w * 0.14f, h * 0.7f))
                triangle(w * 0.3f, w * 0.9f, false)
            }
        }
    }
}

@Composable
private fun RoundControl(onClick: () -> Unit, size: Dp = 56.dp, color: Color = Palette.panel2, content: @Composable () -> Unit) {
    Box(
        Modifier.size(size).clip(CircleShape).background(color).clickable(onClick = onClick),
        contentAlignment = Alignment.Center,
    ) { content() }
}

private fun fmt(sec: Double?): String {
    if (sec == null || sec.isNaN()) return "–:––"
    val s = sec.toInt()
    return "%d:%02d".format(s / 60, s % 60)
}

/** Now playing from the iPhone (AMS) with controls. Works for Spotify and any other player. */
@Composable
fun NowPlayingCard(np: NowPlaying?, link: LinkStatus, modifier: Modifier = Modifier, compact: Boolean = false) {
    val now = rememberNow()
    Panel(modifier) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Label(np?.player?.ifBlank { null } ?: "Now playing")
            Spacer(Modifier.weight(1f))
            if (!link.ams) Label("not linked", Palette.warn, 11.sp)
        }
        Spacer(Modifier.height(6.dp))
        if (np == null || !np.hasTrack) {
            Text(
                if (link.ams) "Nothing playing on the iPhone" else "Link the iPhone to see and control music",
                color = Palette.muted, fontSize = 16.sp,
            )
        } else {
            Text(np.title, color = Palette.text, fontSize = if (compact) 18.sp else 22.sp, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(listOf(np.artist, np.album).filter { it.isNotBlank() }.joinToString(" · "), color = Palette.muted, fontSize = 15.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
            val pos = np.positionAt(now)
            val dur = np.durationSec
            if (dur != null && dur > 0 && pos != null) {
                Spacer(Modifier.height(8.dp))
                LinearProgressIndicator(
                    progress = { (pos / dur).toFloat().coerceIn(0f, 1f) },
                    modifier = Modifier.fillMaxWidth().height(4.dp).clip(RoundedCornerShape(2.dp)),
                    color = Palette.accent,
                    trackColor = Palette.panel2,
                )
                Row(Modifier.fillMaxWidth()) {
                    Text(fmt(pos), color = Palette.muted, fontSize = 12.sp)
                    Spacer(Modifier.weight(1f))
                    Text(fmt(dur), color = Palette.muted, fontSize = 12.sp)
                }
            }
        }
        Spacer(Modifier.height(8.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
            RoundControl({ Controls.media(AmsCommand.PREVIOUS_TRACK) }) { MediaGlyph(Glyph.PREVIOUS) }
            RoundControl({ Controls.media(AmsCommand.TOGGLE_PLAY_PAUSE) }, size = 64.dp, color = Palette.accent) {
                MediaGlyph(if (np?.playing == true) Glyph.PAUSE else Glyph.PLAY, Color.White, 28.dp)
            }
            RoundControl({ Controls.media(AmsCommand.NEXT_TRACK) }) { MediaGlyph(Glyph.NEXT) }
            if (!compact) {
                Spacer(Modifier.width(6.dp))
                RoundControl({ Controls.media(AmsCommand.VOLUME_DOWN) }, size = 48.dp) { Text("−", color = Palette.text, fontSize = 24.sp) }
                RoundControl({ Controls.media(AmsCommand.VOLUME_UP) }, size = 48.dp) { Text("+", color = Palette.text, fontSize = 22.sp) }
            }
        }
    }
}

/** Previous, play/pause and next for the iPhone's player. */
@Composable
fun MediaButtons(playing: Boolean) {
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
        RoundControl({ Controls.media(AmsCommand.PREVIOUS_TRACK) }, size = 48.dp) { MediaGlyph(Glyph.PREVIOUS, size = 22.dp) }
        RoundControl({ Controls.media(AmsCommand.TOGGLE_PLAY_PAUSE) }, size = 52.dp, color = Palette.accent) {
            MediaGlyph(if (playing) Glyph.PAUSE else Glyph.PLAY, Palette.onAccent, 24.dp)
        }
        RoundControl({ Controls.media(AmsCommand.NEXT_TRACK) }, size = 48.dp) { MediaGlyph(Glyph.NEXT, size = 22.dp) }
    }
}

/** Incoming call from the iPhone (ANCS). Answer/Decline act on the iPhone; audio stays there. */
@Composable
fun CallBanner(call: IncomingCall, modifier: Modifier = Modifier) {
    Row(
        modifier
            .widthIn(max = 640.dp)
            .fillMaxWidth()
            .clip(RoundedCornerShape(20.dp))
            .background(Palette.panel2)
            .padding(14.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Label("Incoming call", Palette.good)
            Text(call.caller, color = Palette.text, fontSize = 24.sp, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        if (call.canDecline) BigButton("Decline", Palette.bad, Color.White) { Controls.declineCall(call.uid) }
        Spacer(Modifier.width(10.dp))
        if (call.canAnswer) BigButton("Answer", Palette.good, Color.White) { Controls.answerCall(call.uid) }
    }
}

/** A new iPhone notification, shown for a few seconds. */
@Composable
fun NotificationBanner(n: PhoneNotification, modifier: Modifier = Modifier) {
    LaunchedEffect(n.uid, n.receivedAtMillis) {
        delay(7_000)
        Glance.clearBanner(n.uid)
    }
    Column(
        modifier
            .widthIn(max = 640.dp)
            .fillMaxWidth()
            .clip(RoundedCornerShape(20.dp))
            .background(Palette.panel2)
            .clickable { Glance.clearBanner(n.uid) }
            .padding(14.dp),
    ) {
        Label(n.appName, Palette.accent)
        if (n.title.isNotBlank()) Text(n.title, color = Palette.text, fontSize = 19.sp, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
        if (n.message.isNotBlank()) Text(n.message, color = Palette.muted, fontSize = 16.sp, maxLines = 2, overflow = TextOverflow.Ellipsis)
    }
}
