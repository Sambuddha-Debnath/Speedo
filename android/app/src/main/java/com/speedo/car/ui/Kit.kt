package com.speedo.car.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Fill
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.vector.PathParser
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.speedo.car.Controls
import com.speedo.car.LinkStatus
import com.speedo.core.AmsCommand
import com.speedo.core.IncomingCall
import com.speedo.core.NowPlaying
import com.speedo.core.PhoneNotification

/** Line icons from the design board, as SVG path data on a 24×24 grid. */
object Icon {
    const val CHEVRON_RIGHT = "M9 6l6 6-6 6"
    const val CHEVRON_LEFT = "M15 6l-6 6 6 6"
    const val PENCIL = "M4 20h4L19 9l-4-4L4 16z"
    const val SPEAKER = "M4 9h4l5-4v14l-5-4H4z M17 9a4 4 0 0 1 0 6"
    const val SPEAKER_OFF = "M4 9h4l5-4v14l-5-4H4z M17 9l5 6 M22 9l-5 6"
    const val SEARCH = "M17 11a6 6 0 1 1-12 0a6 6 0 1 1 12 0 M20 20l-4.5-4.5"
    const val CLOSE = "M6 6l12 12 M18 6L6 18"
    const val PIN_PLUS = "M12 21s-7-6.2-7-11.5A7 7 0 0 1 19 9.5c0 1-.2 2-.6 3 M14.5 9.5a2.5 2.5 0 1 1-5 0a2.5 2.5 0 1 1 5 0 M18 15v6 M15 18h6"
    const val NOTE = "M9 18V5l11-2v13 M9 18a3 3 0 1 1-6 0a3 3 0 1 1 6 0 M20 16a3 3 0 1 1-6 0a3 3 0 1 1 6 0"
    const val OVERVIEW = "M5 19c4-2 3-8 7-9s5-3 7-5 M6.5 19a1.5 1.5 0 1 1-3 0a1.5 1.5 0 1 1 3 0 M20.5 5a1.5 1.5 0 1 1-3 0a1.5 1.5 0 1 1 3 0"
    const val LOCATE = "M12 2v3 M12 19v3 M2 12h3 M19 12h3 M18 12a6 6 0 1 1-12 0a6 6 0 1 1 12 0"
    const val PIN = "M12 21s-7-6.2-7-11.5A7 7 0 0 1 19 9.5C19 14.8 12 21 12 21z M14.5 9.5a2.5 2.5 0 1 1-5 0a2.5 2.5 0 1 1 5 0"
    const val SHARE = "M12 3v12 M7 8l5-5 5 5 M5 13v6a2 2 0 0 0 2 2h10a2 2 0 0 0 2-2v-6"
    const val HOUSE = "M4 11l8-7 8 7 M6 10v10h12V10"
    const val BRIEFCASE = "M4 8h16v11H4z M9 8V5h6v3"
    const val STAR = "M12 3l2.7 5.6 6.1.9-4.4 4.3 1 6.1L12 17l-5.4 2.9 1-6.1-4.4-4.3 6.1-.9z"
    const val CLOCK = "M21 12a9 9 0 1 1-18 0a9 9 0 1 1 18 0 M12 7v5l3 2"
    const val NAV_ARROW = "M12 2l8 19-8-4-8 4z"
    const val PHONE_OUTLINE = "M8 2h8a2 2 0 0 1 2 2v16a2 2 0 0 1-2 2H8a2 2 0 0 1-2-2V4a2 2 0 0 1 2-2 M11 18h2"
    const val BUBBLE = "M4 5h16v11H9l-5 4z"
    const val WIFI = "M2 8.5a15 15 0 0 1 20 0 M5 12a10 10 0 0 1 14 0 M8.5 15.5a5 5 0 0 1 7 0 M12 19h.01"
    const val WIFI_OFF = "M2 8.5a15 15 0 0 1 20 0 M5 12a10 10 0 0 1 14 0 M8.5 15.5a5 5 0 0 1 7 0 M3 3l18 18"
    const val BELL_OFF = "M18 8a6 6 0 0 0-12 0c0 7-3 9-3 9h18s-3-2-3-9 M10 21h4 M4 4l16 16"
    const val INFO = "M21 12a9 9 0 1 1-18 0a9 9 0 1 1 18 0 M12 11v6 M12 7.5v.5"
    const val CALENDAR = "M4 6h16v14H4z M4 10h16 M8 3v5 M16 3v5"
    const val CHECK = "M5 12l5 5 9-10"
    const val WARN = "M12 3l10 18H2z M12 10v5 M12 18v.5"
    const val BATTERY = "M3 7h16v10H3z M21 10v4"
    const val MIC = "M9 5a3 3 0 0 1 6 0v6a3 3 0 0 1-6 0z M5 11a7 7 0 0 0 14 0 M12 18v3 M8 21h8"
    const val LOCK = "M5 11h14v10H5z M8 11V8a4 4 0 0 1 8 0v3"
    const val PLUS = "M12 5v14 M5 12h14"
    const val PAUSE_FILL = "M6 4h4v16H6z M14 4h4v16h-4z"
    const val PLAY_FILL = "M7 4l13 8-13 8z"
    const val NEXT_FILL = "M3 6l8 6-8 6z M12 6l8 6-8 6z"
    const val PREV_FILL = "M21 6l-8 6 8 6z M12 6l-8 6 8 6z"
    const val PHONE_FILL = "M5 4h4l2 5-2.5 1.5a11 11 0 0 0 5 5L15 13l5 2v4a2 2 0 0 1-2 2A16 16 0 0 1 3 6a2 2 0 0 1 2-2"
    const val HANGUP_FILL = "M3 15c5-5 13-5 18 0l-2.5 2.5-3.5-1.5v-3a10 10 0 0 0-6 0v3l-3.5 1.5z"
}

/** Draws one [Icon] path. Stroked by default, filled when [fill] is true. */
@Composable
fun SvgIcon(path: String, color: Color = Palette.text, size: Dp = 22.dp, strokeWidth: Float = 2.2f, fill: Boolean = false, modifier: Modifier = Modifier) {
    val p = remember(path) { PathParser().parsePathString(path).toPath() }
    Canvas(modifier.size(size)) {
        scale(this.size.width / 24f, pivot = Offset.Zero) {
            if (fill) drawPath(p, color, style = Fill)
            else drawPath(p, color, style = Stroke(width = strokeWidth, cap = StrokeCap.Round, join = StrokeJoin.Round))
        }
    }
}

/** A square touch target holding an icon. */
@Composable
fun IconButton(
    path: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    size: Dp = 44.dp,
    background: Color = Color.Transparent,
    tint: Color = Palette.muted,
    fill: Boolean = false,
    shape: RoundedCornerShape = RoundedCornerShape(12.dp),
) {
    Box(
        modifier.size(size).clip(shape).background(background).clickable(onClick = onClick),
        contentAlignment = Alignment.Center,
    ) { SvgIcon(path, tint, size * 0.46f, fill = fill) }
}

/** A see-through round button that sits on the map without hiding it. */
@Composable
fun MapGlassButton(path: String, onClick: () -> Unit, modifier: Modifier = Modifier, size: Dp = 44.dp) {
    val night = Palette.colors.dark
    Box(
        modifier
            .size(size)
            .clip(CircleShape)
            .background(if (night) Color(0x59111416) else Color(0x73FFFFFF))
            .border(1.dp, if (night) Color(0x47FFFFFF) else Color(0x380E1113), CircleShape)
            .clickable(onClick = onClick),
        contentAlignment = Alignment.Center,
    ) { SvgIcon(path, if (night) Color.White else Palette.text, size * 0.45f, strokeWidth = 2.4f) }
}

/** A pill on the map, like "Where to?" or "Back". */
@Composable
fun MapPill(text: String, path: String, onClick: () -> Unit, modifier: Modifier = Modifier, iconTint: Color = Palette.accent) {
    val night = Palette.colors.dark
    Row(
        modifier
            .height(44.dp)
            .clip(RoundedCornerShape(22.dp))
            .background(if (night) Color(0xD9111416) else Color(0xEBFFFFFF))
            .clickable(onClick = onClick)
            .padding(start = 12.dp, end = 16.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        SvgIcon(path, iconTint, 18.dp, strokeWidth = 2.4f)
        Text(text, color = Palette.text, fontSize = 15.sp, fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

/**
 * The music ribbon, styled like the iPhone's now-playing bar. It always sits on the dash side,
 * never over the map.
 */
@Composable
fun Ribbon(np: NowPlaying?, link: LinkStatus, modifier: Modifier = Modifier, height: Dp = 60.dp) {
    val night = Palette.colors.dark
    val hasTrack = np != null && np.hasTrack
    Row(
        modifier
            .fillMaxWidth()
            .height(height)
            .clip(RoundedCornerShape(20.dp))
            .background(if (night) Color(0xFF1C1C1E) else Color.White)
            .border(1.dp, if (night) Color(0xFF2C2C2E) else Palette.line, RoundedCornerShape(20.dp))
            .padding(start = 8.dp, end = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Box(
            Modifier.size(height - 16.dp).clip(RoundedCornerShape(9.dp)).background(if (night) Color(0xFF5B3E8A) else Color(0xFFD9CCF0)),
            contentAlignment = Alignment.Center,
        ) { SvgIcon(Icon.NOTE, if (night) Color(0xFFE5D9FA) else Color(0xFF4A3270), 20.dp, strokeWidth = 1.8f) }
        Column(Modifier.weight(1f)) {
            Text(
                if (hasTrack) np!!.title else if (link.ams) "Nothing playing" else "iPhone music",
                color = Palette.text, fontSize = 15.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis,
            )
            Text(
                if (hasTrack) np!!.artist.ifBlank { np.player } else if (link.ams) "Play something on your iPhone" else "Not linked yet",
                color = if (night) Color(0xFF98989F) else Color(0xFF6C6C70), fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis,
            )
        }
        if (np?.playing == true) EqualizerBars()
        IconButton(if (np?.playing == true) Icon.PAUSE_FILL else Icon.PLAY_FILL, { Controls.media(AmsCommand.TOGGLE_PLAY_PAUSE) }, tint = Palette.text, fill = true)
        IconButton(Icon.NEXT_FILL, { Controls.media(AmsCommand.NEXT_TRACK) }, tint = Palette.text, fill = true)
    }
}

/**
 * Music as a block (not a ribbon): art and title on top, previous / play / next underneath.
 * [glass]: see-through, for laying over the Location scene. [big]: large buttons for the Phone tab.
 */
@Composable
fun MusicBlock(np: NowPlaying?, link: LinkStatus, modifier: Modifier = Modifier, glass: Color? = null, ink: Color = Palette.text, big: Boolean = false) {
    val night = Palette.colors.dark
    val hasTrack = np != null && np.hasTrack
    val art = if (big) 76.dp else 44.dp
    Column(
        modifier.clip(RoundedCornerShape(if (big) 22.dp else 20.dp))
            .background(glass ?: if (night) Color(0xFF1C1C1E) else Color.White)
            .then(if (glass == null) Modifier.border(1.dp, if (night) Color(0xFF2C2C2E) else Palette.line, RoundedCornerShape(22.dp)) else Modifier)
            .padding(if (big) 16.dp else 10.dp),
        verticalArrangement = if (big) Arrangement.SpaceBetween else Arrangement.spacedBy(4.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Box(
                Modifier.size(art).clip(RoundedCornerShape(if (big) 14.dp else 10.dp)).background(if (night) Color(0xFF5B3E8A) else Color(0xFFD9CCF0)),
                contentAlignment = Alignment.Center,
            ) { SvgIcon(Icon.NOTE, if (night) Color(0xFFE5D9FA) else Color(0xFF4A3270), if (big) 32.dp else 20.dp, strokeWidth = 1.8f) }
            Column(Modifier.weight(1f)) {
                Text(
                    if (hasTrack) np!!.title else if (link.ams) "Nothing playing" else "Phone music",
                    color = ink, fontSize = if (big) 20.sp else 15.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis,
                )
                Text(
                    if (hasTrack) listOf(np!!.artist, if (big) np.player else "").filter { it.isNotBlank() }.joinToString(" · ") else if (link.ams) "Play something on your phone" else "Not linked yet",
                    color = ink.copy(alpha = 0.72f), fontSize = if (big) 15.sp else 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis,
                )
            }
            if (np?.playing == true && big) EqualizerBars()
        }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceAround, verticalAlignment = Alignment.CenterVertically) {
            val pad = if (big) (if (night) Color(0xFF2C2C2E) else Color(0xFFE9ECEE)) else Color.Transparent
            IconButton(Icon.PREV_FILL, { Controls.media(AmsCommand.PREVIOUS_TRACK) }, size = if (big) 72.dp else 48.dp, background = pad, tint = ink, fill = true, shape = RoundedCornerShape(18.dp))
            IconButton(
                if (np?.playing == true) Icon.PAUSE_FILL else Icon.PLAY_FILL, { Controls.media(AmsCommand.TOGGLE_PLAY_PAUSE) },
                size = if (big) 72.dp else 48.dp, background = if (big) ink else Color.Transparent, tint = if (big) (if (night) Color(0xFF111416) else Color.White) else ink, fill = true, shape = RoundedCornerShape(18.dp),
            )
            IconButton(Icon.NEXT_FILL, { Controls.media(AmsCommand.NEXT_TRACK) }, size = if (big) 72.dp else 48.dp, background = pad, tint = ink, fill = true, shape = RoundedCornerShape(18.dp))
        }
    }
}

@Composable
private fun EqualizerBars() {
    val green = if (Palette.colors.dark) Color(0xFF1DB954) else Color(0xFF1AA34A)
    Canvas(Modifier.size(18.dp, 16.dp)) {
        val w = size.width / 6f
        val hs = listOf(0.62f, 0.88f, 0.5f, 0.75f)
        hs.forEachIndexed { i, f ->
            val h = size.height * f
            drawRoundRect(green, topLeft = Offset(i * w * 1.66f, size.height - h), size = androidx.compose.ui.geometry.Size(w, h), cornerRadius = androidx.compose.ui.geometry.CornerRadius(w / 2))
        }
    }
}

/** An incoming call, shown in the dash in place of the tiles. The map is never covered. */
@Composable
fun CallCard(call: IncomingCall, modifier: Modifier = Modifier) {
    Column(
        modifier.clip(RoundedCornerShape(18.dp)).background(Color(0xFF0E1113)).padding(horizontal = 14.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp, Alignment.CenterVertically),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.size(48.dp).clip(CircleShape).background(Color(0xFF4A2E2E)), contentAlignment = Alignment.Center) {
                Text(call.caller.take(1).uppercase(), color = Color(0xFFFFC9C9), fontSize = 20.sp, fontWeight = FontWeight.Bold)
            }
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text(call.caller, color = Color.White, fontSize = 22.sp, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text("iPhone call · audio on iPhone", color = Color(0xFFB8C0C6), fontSize = 13.sp)
            }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            if (call.canDecline) CallAction("Decline", Icon.HANGUP_FILL, Color(0xFFE53935)) { Controls.declineCall(call.uid) }
            if (call.canAnswer) CallAction("Answer", Icon.PHONE_FILL, Color(0xFF1B873F)) { Controls.answerCall(call.uid) }
        }
    }
}

@Composable
private fun RowScope.CallAction(text: String, path: String, color: Color, onClick: () -> Unit) {
    Row(
        Modifier.weight(1f).height(52.dp).clip(RoundedCornerShape(16.dp)).background(color).clickable(onClick = onClick),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.Center,
    ) {
        SvgIcon(path, Color.White, 20.dp, fill = true)
        Spacer(Modifier.width(8.dp))
        Text(text, color = Color.White, fontSize = 16.sp, fontWeight = FontWeight.Bold)
    }
}

/**
 * A new iPhone notification in the dash. While moving only who and what are shown; the text
 * appears when parked.
 */
@Composable
fun NoticeCard(n: PhoneNotification, moving: Boolean, modifier: Modifier = Modifier, onDismiss: () -> Unit) {
    Column(
        modifier.clip(RoundedCornerShape(18.dp)).background(Palette.panel).clickable(onClick = onDismiss).padding(14.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp, Alignment.CenterVertically),
    ) {
        Label(n.appName, Palette.accent)
        Text(n.title.ifBlank { n.appName }, color = Palette.text, fontSize = 20.sp, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
        if (!moving && n.message.isNotBlank()) Text(n.message, color = Palette.muted, fontSize = 15.sp, maxLines = 3, overflow = TextOverflow.Ellipsis)
        if (moving) Text("Text shown when parked", color = Palette.muted, fontSize = 13.sp)
    }
}

/** Segmented choice, like Square | Circle. */
@Composable
fun Segmented(options: List<String>, selected: String, onSelect: (String) -> Unit, modifier: Modifier = Modifier) {
    Row(
        modifier.clip(RoundedCornerShape(13.dp)).background(Palette.panel2).padding(3.dp),
        horizontalArrangement = Arrangement.spacedBy(3.dp),
    ) {
        for (o in options) {
            val on = o == selected
            Box(
                Modifier.height(38.dp).clip(RoundedCornerShape(10.dp)).background(if (on) Palette.text else Color.Transparent).clickable { onSelect(o) }.padding(horizontal = 14.dp),
                contentAlignment = Alignment.Center,
            ) {
                Text(o, color = if (on) Palette.bg else Palette.text, fontSize = 15.sp, fontWeight = if (on) FontWeight.Bold else FontWeight.Medium, maxLines = 1)
            }
        }
    }
}

/** On/off switch. */
@Composable
fun Toggle(on: Boolean, onChange: (Boolean) -> Unit, enabled: Boolean = true) {
    Box(
        Modifier
            .size(52.dp, 32.dp)
            .clip(RoundedCornerShape(16.dp))
            .background(if (on) Palette.accent else Palette.line)
            .clickable(enabled = enabled) { onChange(!on) }
            .padding(3.dp),
        contentAlignment = if (on) Alignment.CenterEnd else Alignment.CenterStart,
    ) { Box(Modifier.size(26.dp).clip(CircleShape).background(Color.White)) }
}

/** − value + stepper. */
@Composable
fun Stepper(value: String, unit: String, onMinus: () -> Unit, onPlus: () -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.size(42.dp).clip(RoundedCornerShape(12.dp)).background(Palette.panel2).clickable(onClick = onMinus), contentAlignment = Alignment.Center) {
            Text("−", color = Palette.text, fontSize = 22.sp, fontWeight = FontWeight.Bold)
        }
        Row(Modifier.width(96.dp), horizontalArrangement = Arrangement.Center, verticalAlignment = Alignment.Bottom) {
            Text(value, color = Palette.text, fontSize = 20.sp, fontWeight = FontWeight.Bold)
            if (unit.isNotEmpty()) Text(" $unit", color = Palette.muted, fontSize = 13.sp, modifier = Modifier.padding(bottom = 2.dp))
        }
        Box(Modifier.size(42.dp).clip(RoundedCornerShape(12.dp)).background(Palette.panel2).clickable(onClick = onPlus), contentAlignment = Alignment.Center) {
            Text("+", color = Palette.text, fontSize = 22.sp, fontWeight = FontWeight.Bold)
        }
    }
}
