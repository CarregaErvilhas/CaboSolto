package com.ocarroeletrico.cabosolto

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFontFamilyResolver
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.ocarroeletrico.core.BaseMap
import com.ocarroeletrico.core.Bounds
import com.ocarroeletrico.core.Fix
import com.ocarroeletrico.core.Place
import com.ocarroeletrico.core.Point
import com.ocarroeletrico.core.Streets
import com.ocarroeletrico.core.Volta
import com.ocarroeletrico.core.at
import com.ocarroeletrico.core.metresBetween
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.conflate
import kotlinx.coroutines.withContext

/** Never closer than this to each side, so that there are streets to show. */
private const val LEAST_M = 250.0
/** Further out than this, every street would be a blur. */
private const val SMALL_M = 4_000.0

/** Stops this close share a mark, "3–6": only those one after the other. */
private class Spot(val at: Offset, val first: Int, val places: MutableList<Place>)

/**
 * The trip on the map the radar draws, all of it in view: straight lines between the stops, as on
 * the site. Which streets are asked for depends only on the blocks the trip touches ([Streets.tiles]).
 */
@Composable
fun VoltaMap(state: RadarState, volta: Volta, start: Point?, marks: Map<String, Past>, streets: Boolean, onStop: (Int) -> Unit) {
    val context = LocalContext.current
    val points = remember(volta, start) { listOfNotNull(start) + volta.stops.map { it.place.at } }
    val bounds = remember(points) { Bounds.of(points) }
    val middle = bounds.middle
    val metres = remember(bounds) {
        val high = metresBetween(Point(bounds.south, middle.lon), Point(bounds.north, middle.lon)) / 2
        val wide = metresBetween(Point(middle.lat, bounds.west), Point(middle.lat, bounds.east)) / 2
        (maxOf(high, wide) * 1.2).coerceAtLeast(LEAST_M)
    }
    val small = metres <= SMALL_M
    val tiles = remember(bounds, metres, streets) { if (streets) Streets.tiles(bounds, metres) else emptySet() }

    val lifecycle = LocalLifecycleOwner.current.lifecycle
    LaunchedEffect(Unit) { lifecycle.untilDone { context.app.feed.baseMap()?.also { state.base = it } != null } }
    LaunchedEffect(tiles) { lifecycle.untilDone { context.app.streets.around(tiles, small).also { state.around = it }.missing.not() } }
    val base = state.base
    val around = state.around?.streets.orEmpty()
    val missing = state.around?.missing == true
    val scene = remember(volta, bounds, metres, base, around, missing) {
        // The main roads of the country's map are simplified: beside the real ones, they would show twice.
        // Until all the real ones are here, better twice than not at all.
        val ground = base?.around(middle.lat, middle.lon, metres)?.let { if (around.isEmpty() || missing) it else BaseMap(it.towns, emptyList()) }
        Scene(Fix(middle.lat, middle.lon, null, null, 0.0, 0), metres, volta.stops.map { it.place to 0.0 }, null, ground, around)
    }

    val colours = MaterialTheme.colorScheme
    val type = MaterialTheme.typography
    val ground = mapColours
    val measurer = rememberTextMeasurer()
    var side by remember { mutableIntStateOf(0) }
    val sheet by rememberUpdatedState(Sheet(
        scene, side, ground, colours, type, LocalDensity.current, LocalFontFamilyResolver.current, stringResource(R.string.north), emptyList(),
    ))
    LaunchedEffect(Unit) {
        snapshotFlow { sheet }.conflate().collect { if (it.side > 0) state.picture = withContext(Dispatchers.Default) { it.draw() } }
    }
    val gap = with(LocalDensity.current) { 24.dp.toPx() }
    // With large text they would cover one another: the list has the numbers as large as the person asked.
    val mark = with(LocalDensity.current) { type.labelMedium.run { copy(fontWeight = FontWeight(800), fontSize = minOf(fontSize.toPx(), 15.dp.toPx()).toSp(), lineHeight = 18.dp.toSp()) } }
    val spots = remember(scene, side) {
        buildList<Spot> {
            if (side > 0) volta.stops.forEachIndexed { i, s ->
                val at = scene.at(s.place.lat, s.place.lon, side.toFloat())
                val last = lastOrNull()
                if (last != null && (last.at - at).getDistance() < gap) last.places += s.place else add(Spot(at, i, mutableListOf(s.place)))
            }
        }
    }
    val tapped by rememberUpdatedState { tap: Offset ->
        spots.minByOrNull { (it.at - tap).getDistance() }?.takeIf { (it.at - tap).getDistance() <= gap }?.let { onStop(it.first) }
    }
    val next = volta.stops.firstOrNull { it.place.id !in marks }?.place?.id
    val description = stringResource(R.string.volta_map)
    Canvas(
        Modifier.fillMaxWidth().onSizeChanged { side = it.width }.aspectRatio(1f).clip(RoundedCornerShape(16.dp)).background(ground.land)
            .semantics { contentDescription = description }
            .pointerInput(Unit) { detectTapGestures { tapped?.invoke(it) } },
    ) {
        // The one drawn for this very trip: another one's streets would be somewhere else.
        state.picture?.takeIf { it.scene.centre.lat == middle.lat && it.scene.centre.lon == middle.lon && it.scene.metres == metres }?.let { drawImage(it.image) }
        fun on(p: Point) = scene.at(p.lat, p.lon, size.width)
        val way = Path().apply { (points + listOfNotNull(start)).map(::on).forEachIndexed { i, o -> if (i == 0) moveTo(o.x, o.y) else lineTo(o.x, o.y) } }
        drawPath(way, ground.land, style = Stroke(7.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round))
        drawPath(way, colours.primary, style = Stroke(3.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round))
        start?.let(::on)?.let { o ->
            val r = 9.dp.toPx()
            val diamond = Path().apply { moveTo(o.x - r, o.y); lineTo(o.x, o.y - r); lineTo(o.x + r, o.y); lineTo(o.x, o.y + r); close() }
            drawPath(diamond, colours.onSurface)
            drawPath(diamond, colours.surfaceContainerLowest, style = Stroke(2.dp.toPx()))
        }
        // The first ones last, on top of the others.
        for (spot in spots.asReversed()) {
            val left = spot.places.filter { it.id !in marks }
            val photo = left.any { it.photo }
            val answer = left.any { it.asks.isNotEmpty() }
            val last = spot.first + spot.places.size
            val text = measurer.measure(if (spot.places.size == 1) "$last" else "${spot.first + 1}–$last", mark)
            val high = 22.dp.toPx()
            val box = Size(maxOf(high, text.size.width + 12.dp.toPx()), high)
            val round = CornerRadius(high / 2)
            fun pill(colour: androidx.compose.ui.graphics.Color, more: Float, style: androidx.compose.ui.graphics.drawscope.DrawStyle = androidx.compose.ui.graphics.drawscope.Fill) =
                drawRoundRect(colour, spot.at - Offset(box.width / 2 + more, high / 2 + more), Size(box.width + 2 * more, high + 2 * more), CornerRadius(round.x + more), style)
            if (left.any { it.id == next }) pill(colours.onSurface, 4.dp.toPx(), Stroke(2.5.dp.toPx()))
            pill(if (left.isEmpty()) colours.surfaceVariant else if (answer) NeedColours.answer else NeedColours.photo, 0f)
            if (photo && answer) pill(NeedColours.photo, -3.dp.toPx())
            pill(if (left.isEmpty()) colours.outline else NeedColours.onPhoto, 0f, Stroke(1.dp.toPx()))
            drawText(
                text, if (left.isEmpty()) colours.onSurfaceVariant else if (photo) NeedColours.onPhoto else NeedColours.onAnswer,
                spot.at - Offset(text.size.width / 2f, text.size.height / 2f),
            )
        }
    }
    Legend()
    Text(stringResource(R.string.volta_straight), style = type.bodySmall, color = colours.onSurfaceVariant)
    if (scene.map != null || around.isNotEmpty()) Text(
        stringResource(R.string.map_credit), Modifier.clickable(role = Role.Button) { context.go(Alerts.open("https://www.openstreetmap.org/copyright")) },
        style = type.bodySmall, color = colours.onSurfaceVariant,
    )
}
