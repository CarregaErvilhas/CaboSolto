package com.ocarroeletrico.cabosolto

import android.graphics.Bitmap
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculateCentroid
import androidx.compose.foundation.gestures.calculatePan
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChanged
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import com.ocarroeletrico.core.Box
import com.ocarroeletrico.core.Target
import com.ocarroeletrico.core.Zone
import com.ocarroeletrico.core.changed
import kotlin.math.abs
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * The photo as it will be sent, with its areas: a tap turns one on or off, a drag moves it, two
 * fingers bring the photo closer. The list below does the same without touching the photo.
 */
@Composable
fun ZoneEditor(shown: Bitmap, zones: List<Zone>, onZones: (List<Zone>) -> Unit) {
    val now by rememberUpdatedState(zones)
    val change by rememberUpdatedState(onZones)
    var drawing by remember { mutableStateOf(false) }
    var ghost by remember { mutableStateOf<Box?>(null) }
    var scale by remember(shown.width, shown.height) { mutableFloatStateOf(1f) }
    var offset by remember(shown.width, shown.height) { mutableStateOf(Offset.Zero) }
    var size by remember { mutableStateOf(IntSize(1, 1)) }
    val image = remember(shown) { shown.asImageBitmap() }
    val picture = stringResource(R.string.blur_photo)
    val on = MaterialTheme.colorScheme.primary
    val suggested = MaterialTheme.colorScheme.tertiaryContainer

    Canvas(
        Modifier.fillMaxWidth().aspectRatio(shown.width / shown.height.toFloat()).clip(RoundedCornerShape(12.dp))
            .onSizeChanged { size = it }
            .semantics { contentDescription = picture }
            .pointerInput(shown.width, shown.height) {
                fun at(p: Offset) = ((p - offset) / scale).let { Offset((it.x / size.width).coerceIn(0f, 1f), (it.y / size.height).coerceIn(0f, 1f)) }
                fun kept(o: Offset) = Offset(o.x.coerceIn(size.width * (1 - scale), 0f), o.y.coerceIn(size.height * (1 - scale), 0f))
                awaitEachGesture {
                    val down = awaitFirstDown(requireUnconsumed = false)
                    val from = at(down.position)
                    // A little wider than it looks: a number plate is smaller than a finger.
                    val room = 12.dp.toPx() / scale
                    val hit = now.indexOfLast { z ->
                        from.x in z.box.x - room / size.width..z.box.x + z.box.w + room / size.width &&
                            from.y in z.box.y - room / size.height..z.box.y + z.box.h + room / size.height
                    }
                    val start = now.getOrNull(hit)?.box
                    // The area as it was at each step of this gesture, never its place in the list: a search
                    // that ends meanwhile changes the list, and the one now in that place would be overwritten.
                    val held = mutableSetOf<Zone>().apply { now.getOrNull(hit)?.let(::add) }
                    fun hold(new: (Zone) -> Zone) {
                        val i = now.indexOfFirst { it in held }
                        if (i < 0) return
                        val z = new(now[i])
                        held += z
                        change(now.mapIndexed { k, old -> if (k == i) z else old })
                    }
                    var moved = false
                    var two = false
                    if (drawing) down.consume()
                    while (true) {
                        val event = awaitPointerEvent()
                        val fingers = event.changes.count { it.pressed }
                        if (fingers >= 2) {
                            two = true
                            ghost = null
                            val centre = event.calculateCentroid()
                            val next = (scale * event.calculateZoom()).coerceIn(1f, 8f)
                            if (centre != Offset.Unspecified) {
                                val pan = event.calculatePan()
                                val about = (centre - offset) / scale
                                scale = next
                                offset = kept(centre + pan - about * next)
                            }
                            event.changes.forEach { it.consume() }
                            continue
                        }
                        val finger = event.changes.firstOrNull { it.id == down.id } ?: event.changes.first()
                        if (!finger.pressed) {
                            val drawn = ghost
                            // However short the drag, what the outline showed is what stays.
                            if (drawing && drawn != null) change(now + Zone(drawn.changed()))
                            else if (!drawing && !moved && !two) hold { it.copy(on = !it.on) }
                            if (drawing && drawn != null) drawing = false
                            ghost = null
                            if (drawing || moved || hit >= 0) finger.consume()
                            break
                        }
                        if (two || !finger.positionChanged()) continue
                        val to = at(finger.position)
                        if (!moved && (finger.position - down.position).getDistance() < viewConfiguration.touchSlop) continue
                        moved = true
                        when {
                            drawing -> ghost = Box(min(from.x, to.x), min(from.y, to.y), abs(from.x - to.x), abs(from.y - to.y))
                            start != null -> hold { it.copy(box = start.changed(dx = to.x - from.x, dy = to.y - from.y), auto = null) }
                            scale > 1f -> offset = kept(offset + finger.position - finger.previousPosition)
                            else -> break // The page scrolls.
                        }
                        finger.consume()
                    }
                }
            },
    ) {
        drawImage(
            image, dstOffset = IntOffset(offset.x.roundToInt(), offset.y.roundToInt()),
            dstSize = IntSize((size.width * scale).roundToInt(), (size.height * scale).roundToInt()), filterQuality = FilterQuality.Medium,
        )
        fun outline(b: Box, colour: Color, dashed: Boolean) {
            val corner = Offset(offset.x + b.x * size.width * scale, offset.y + b.y * size.height * scale)
            val side = Size(b.w * size.width * scale, b.h * size.height * scale)
            // White under the colour, to be seen on any photo.
            drawRect(Color.White, corner, side, style = Stroke(5.dp.toPx()))
            drawRect(colour, corner, side, style = Stroke(2.5.dp.toPx(), pathEffect = if (dashed) PathEffect.dashPathEffect(floatArrayOf(6.dp.toPx(), 5.dp.toPx())) else null))
        }
        zones.forEach { outline(it.box, if (!it.on) Color(0xFF42474E) else if (it.auto != null) suggested else on, !it.on) }
        // As it will be once the finger lifts, which is never smaller than an area can be.
        ghost?.let { outline(it.changed(), on, true) }
    }

    val muted = MaterialTheme.colorScheme.onSurfaceVariant
    Text(
        if (drawing) stringResource(R.string.zone_drawing) else if (zones.isEmpty()) stringResource(R.string.zones_none)
        else stringResource(R.string.zones_count, zones.count { it.on }, zones.size),
        style = MaterialTheme.typography.bodyMedium, color = muted,
    )
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        FilledTonalButton({ drawing = !drawing }) { Text(stringResource(if (drawing) R.string.cancel else R.string.zone_draw)) }
        // Shaped as a number plate, in the middle of what is on the screen.
        FilledTonalButton({
            val w = 0.2f / scale
            val h = 0.1f / scale
            val x = (0.5f - offset.x / size.width) / scale
            val y = (0.5f - offset.y / size.height) / scale
            onZones(zones + Zone(Box(x - w / 2, y - h / 2, w, h).changed()))
        }) { Text(stringResource(R.string.zone_add)) }
    }
    if (zones.isNotEmpty()) Column { zones.forEachIndexed { i, z -> ZoneRow(i, z, zones, onZones) } }
}

@Composable
private fun ZoneRow(i: Int, z: Zone, zones: List<Zone>, onZones: (List<Zone>) -> Unit) = Row(
    Modifier.fillMaxWidth().heightIn(min = 48.dp), Arrangement.spacedBy(8.dp), Alignment.CenterVertically,
) {
    fun with(new: Zone) = onZones(zones.mapIndexed { k, old -> if (k == i) new else old })
    val actions = listOf<Pair<Int, Box.() -> Box>>(
        R.string.zone_left to { changed(dx = -STEP) }, R.string.zone_right to { changed(dx = STEP) },
        R.string.zone_up to { changed(dy = -STEP) }, R.string.zone_down to { changed(dy = STEP) },
        R.string.zone_wider to { changed(dw = STEP) }, R.string.zone_narrower to { changed(dw = -STEP) },
        R.string.zone_taller to { changed(dh = STEP) }, R.string.zone_shorter to { changed(dh = -STEP) },
    ).map { (name, move) -> CustomAccessibilityAction(stringResource(name)) { with(z.copy(box = z.box.move(), auto = null)); true } }
    Row(
        Modifier.weight(1f).heightIn(min = 48.dp).toggleable(z.on, role = Role.Switch) { with(z.copy(on = it)) }.semantics { customActions = actions },
        Arrangement.spacedBy(12.dp), Alignment.CenterVertically,
    ) {
        Switch(z.on, null)
        Text(stringResource(when (z.auto) { Target.Face -> R.string.zone_face; Target.Plate -> R.string.zone_plate; null -> R.string.zone }, i + 1))
    }
    val delete = stringResource(R.string.zone_delete_name, i + 1)
    TextButton({ onZones(zones.filterIndexed { k, _ -> k != i }) }, Modifier.semantics { contentDescription = delete }) { Text(stringResource(R.string.zone_delete)) }
}

private const val STEP = 0.02f
