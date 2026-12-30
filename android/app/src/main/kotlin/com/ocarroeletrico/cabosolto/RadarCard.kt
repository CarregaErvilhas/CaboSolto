package com.ocarroeletrico.cabosolto

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringArrayResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.ocarroeletrico.core.AlertEngine
import com.ocarroeletrico.core.BaseMap
import com.ocarroeletrico.core.Centre
import com.ocarroeletrico.core.Fix
import com.ocarroeletrico.core.Place
import com.ocarroeletrico.core.linksFor
import com.ocarroeletrico.core.metresBetween
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.withContext
import kotlin.math.cos
import kotlin.math.sin

val RADII_KM = listOf(1, 2, 5, 10, 20, 50)
private const val STALE_MS = 2 * 60_000L

// Further than this, "the nearest one" is no use to anybody.
private const val FAR_M = 300_000.0

/** What the radar shows: worked out off the main thread, then only drawn. */
private class Scene(val fix: Fix, val metres: Double, val places: List<Pair<Place, Double>>, val nearest: Pair<Place, Double>?, val map: BaseMap?) {
    val centre = Centre(fix.lat, fix.lon)
}

/** The chargers around the person, over the main roads and towns. Nothing is asked by position. */
@Composable
fun RadarCard(trip: Trip?, places: Places, settings: Settings, located: Boolean, now: Long, onAsk: () -> Unit, change: ((Settings) -> Settings) -> Unit) = Section(R.string.map) {
    val context = LocalContext.current
    val muted = MaterialTheme.colorScheme.onSurfaceVariant
    if (!located) {
        Text(stringResource(R.string.map_ask), color = muted)
        OutlinedButton(onAsk) { Text(stringResource(R.string.map_show)) }
        return@Section
    }
    // Trip mode already watches the position, or makes one up for the test drive.
    val watching = trip != null
    val own by remember(watching) { if (watching) flowOf(Here()) else here(context) }.collectAsStateWithLifecycle(Here())
    var last by remember { mutableStateOf<Fix?>(null) }
    val current = if (trip != null) trip.fix else own.fix
    if (current != null && trip?.simulated != true) last = current
    val fix = current ?: last?.takeIf { now - it.timeMs < STALE_MS }

    val base by produceState<BaseMap?>(null) { value = context.app.feed.baseMap() }
    val engine = remember(places.list) { AlertEngine(places.list) }
    val metres = settings.mapKm * 1000.0
    val scene by produceState<Scene?>(null, fix, metres, engine, settings.alerts, base) {
        value = fix?.let {
            withContext(Dispatchers.Default) {
                val found = engine.around(it.lat, it.lon, settings.alerts, metres)
                val nearest = found.firstOrNull() ?: engine.around(it.lat, it.lon, settings.alerts, FAR_M).firstOrNull()
                Scene(it, metres, found, nearest, base?.around(it.lat, it.lon, metres))
            }
        }
    }
    val s = scene
    when {
        (trip?.gpsOff ?: own.off) -> Text(stringResource(R.string.gps_off), color = MaterialTheme.colorScheme.error)
        s == null -> Text(stringResource(R.string.trip_waiting), color = muted)
        else -> {
            var chosen by rememberSaveable { mutableStateOf<String?>(null) }
            val shown = s.places.firstOrNull { it.first.id == chosen } ?: s.nearest
            val radius = stringResource(R.string.kilometres, (s.metres / 1000).toInt())
            val count = if (s.places.isEmpty()) stringResource(R.string.map_none, radius)
            else pluralStringResource(R.plurals.map_count, s.places.size, s.places.size, radius)
            Radar(s, shown?.first?.id, count) { chosen = it }
            Text(count, style = MaterialTheme.typography.titleMedium)
            if (shown != null) Shown(s, shown, isNearest = shown.first.id == s.nearest?.first?.id)
            if (s.places.size > 1) Text(stringResource(R.string.map_tap), style = MaterialTheme.typography.bodySmall, color = muted)
        }
    }
    Bar(R.string.map_radius, stringResource(R.string.kilometres, settings.mapKm), RADII_KM.indexOf(settings.mapKm).coerceAtLeast(0), RADII_KM.indices) { i ->
        change { it.copy(mapKm = RADII_KM[i]) }
    }
    if (s?.map != null) Text(
        stringResource(R.string.map_credit),
        Modifier.clickable(role = Role.Button) { context.go(Alerts.open("https://www.openstreetmap.org/copyright")) },
        style = MaterialTheme.typography.bodySmall, color = muted,
    )
}

@Composable
private fun Shown(s: Scene, shown: Pair<Place, Double>, isNearest: Boolean) {
    val context = LocalContext.current
    val (place, away) = shown
    val links = remember(place.id) { linksFor(place.id, Alerts.english(context)) }
    val others = s.places.count { (p, _) -> p.id != place.id && metresBetween(p.lat, p.lon, place.lat, place.lon) <= AlertEngine.SAME_SPOT_M }
    Column(Modifier.fillMaxWidth().clickable(role = Role.Button) { context.go(Alerts.open(links.page)) }) {
        if (isNearest) Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.size(12.dp).background(MaterialTheme.colorScheme.primary, CircleShape))
            Text(stringResource(R.string.map_nearest), style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.primary)
        }
        Text(place.title(context), style = MaterialTheme.typography.titleMedium)
        Text(stringResource(R.string.map_where, distance(context, away), stringArrayResource(R.array.compass)[s.centre.compass(place.lat, place.lon)]))
        Text(place.wants(context, others))
    }
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        // Photos are for when the car has stopped.
        if (place.photo && (s.fix.speed ?: 0.0) < AlertEngine.MOVING_MPS) Button({ context.go(Alerts.open(links.photo)) }) { Text(stringResource(R.string.send_photo)) }
        OutlinedButton({ context.go(Alerts.navigate(place.lat, place.lon, place.title(context))) }) { Text(stringResource(R.string.navigate)) }
    }
}

/** North is up. The person is in the middle, and the outer ring is the radius. */
@Composable
private fun Radar(scene: Scene, shown: String?, description: String, onChoose: (String?) -> Unit) {
    val context = LocalContext.current
    val measurer = rememberTextMeasurer()
    val colours = MaterialTheme.colorScheme
    val type = MaterialTheme.typography
    val north = stringResource(R.string.north)
    val current by rememberUpdatedState(shown)
    val choose by rememberUpdatedState(onChoose)
    var side by remember { mutableIntStateOf(0) }
    val density = LocalDensity.current
    val marks = remember(scene, side) { scene.marks(side.toFloat(), with(density) { 25.dp.toPx() }) }
    val touchable by rememberUpdatedState(marks)
    Canvas(
        Modifier.fillMaxWidth().onSizeChanged { side = it.width }.aspectRatio(1f).clip(CircleShape).background(colours.surfaceVariant)
            .semantics { contentDescription = description }
            .pointerInput(Unit) {
                detectTapGestures { tap ->
                    val mark = touchable.minByOrNull { (it.at - tap).getDistance() }?.takeIf { (it.at - tap).getDistance() <= 24.dp.toPx() }
                    // Another tap on the same mark goes on to the next place in it.
                    choose(mark?.places?.let { it[(it.indexOfFirst { p -> p.id == current } + 1) % it.size].id })
                }
            }
            .drawWithCache {
                val side = size.width
                val roads = scene.map?.roads.orEmpty().groupBy { it.rank }.mapValues { (_, roads) ->
                    Path().apply {
                        for (road in roads) for (i in road.line.indices step 2) {
                            val o = scene.at(road.line[i + 1], road.line[i], side)
                            if (i == 0) moveTo(o.x, o.y) else lineTo(o.x, o.y)
                        }
                    }
                }
                val taken = marks.mapTo(mutableListOf()) { Rect(it.at, it.radius.toPx() + 2.dp.toPx()) }
                // Each distance goes on its ring, wherever around it no charger is.
                val signs = (listOf(1.0 to north) + listOf(0.5, 1.0).map { it to distance(context, scene.metres * it) }).mapNotNull { (part, words) ->
                    val text = measurer.measure(words, if (words == north) type.titleMedium else type.labelMedium)
                    val half = Offset(text.size.width / 2f, text.size.height / 2f)
                    val away = side / 2 * part.toFloat() - half.getDistance() - 2.dp.toPx()
                    val spots = (if (words == north) listOf(0) else listOf(180, 160, 200, 140, 220, 120, 240, 100, 260, 60, 300, 30, 330)).map {
                        val turn = Math.toRadians(it.toDouble())
                        Rect(Offset(side / 2 + (sin(turn) * away).toFloat(), side / 2 - (cos(turn) * away).toFloat()) - half, Size(half.x * 2, half.y * 2))
                    }
                    val box = spots.firstOrNull { s -> taken.none { it.overlaps(s) } } ?: if (part == 1.0) spots.first() else return@mapNotNull null
                    taken += box
                    text to box.topLeft
                }
                val towns = towns(scene, side, measurer, type.labelMedium, 30.dp.toPx(), taken)
                onDrawBehind {
                    roads.forEach { (rank, path) ->
                        drawPath(path, colours.outline.copy(alpha = if (rank == 0) 0.6f else 0.35f), style = Stroke((if (rank == 0) 2.5.dp else 1.5.dp).toPx()))
                    }
                    for (i in 1..4) drawCircle(colours.primary.copy(alpha = if (i % 2 == 0) 0.45f else 0.2f), side / 2 * i / 4 - 0.5.dp.toPx(), style = Stroke(1.dp.toPx()))
                    (towns + signs.drop(1)).forEach { (text, o) -> drawText(text, colours.onSurfaceVariant, o) }
                    drawText(signs[0].first, colours.primary, signs[0].second)
                }
            },
    ) {
        // The person goes under the chargers: standing at one, that is the one to see.
        drawCircle(colours.surfaceContainerLowest, 10.dp.toPx())
        val bearing = scene.fix.bearing?.takeIf { (scene.fix.speed ?: 0.0) >= 1 }
        if (bearing == null) drawCircle(colours.onSurface, 6.dp.toPx())
        else rotate(bearing.toFloat()) {
            val (w, h) = 6.dp.toPx() to 8.dp.toPx()
            drawPath(Path().apply {
                moveTo(center.x, center.y - h); lineTo(center.x + w, center.y + h)
                lineTo(center.x, center.y + h / 2); lineTo(center.x - w, center.y + h); close()
            }, colours.onSurface)
        }
        // The nearest one last, on top of the others.
        for (mark in marks.asReversed()) {
            val near = mark === marks.first()
            val r = mark.radius.toPx()
            drawCircle(if (near) colours.primary else colours.tertiaryContainer, r, mark.at)
            drawCircle(if (near) colours.surfaceContainerLowest else colours.onTertiaryContainer, r, mark.at, style = Stroke(1.dp.toPx()))
            if (mark.places.any { it.id == shown }) drawCircle(colours.onSurface, r + 4.dp.toPx(), mark.at, style = Stroke(2.5.dp.toPx()))
            if (mark.places.size > 1) {
                val text = measurer.measure("${mark.places.size}", type.labelMedium.copy(fontWeight = FontWeight(800)))
                drawText(text, if (near) colours.onPrimary else colours.onTertiaryContainer, mark.at - Offset(text.size.width / 2f, text.size.height / 2f))
            }
        }
    }
}

/** Places that would cover one another are one mark. The first has the nearest place. */
private class Mark(val at: Offset, val places: MutableList<Place>) {
    val radius get() = if (places.size == 1) 6.dp else if (places.size < 100) 11.dp else 14.dp
}

private fun Scene.marks(side: Float, gap: Float): List<Mark> {
    val marks = mutableListOf<Mark>()
    if (side > 0) for ((p, _) in places) {
        val o = at(p.lat, p.lon, side)
        val same = marks.firstOrNull { (it.at - o).getDistance() < gap }
        if (same != null) same.places += p else marks += Mark(o, mutableListOf(p))
    }
    return marks
}

private fun Scene.at(lat: Double, lon: Double, side: Float): Offset {
    val scale = side / 2 / metres
    return Offset((side / 2 + centre.east(lon) * scale).toFloat(), (side / 2 - centre.north(lat) * scale).toFloat())
}

/** The names that fit without covering one another, the biggest places first. */
private fun towns(scene: Scene, side: Float, measurer: TextMeasurer, style: TextStyle, gap: Float, taken: MutableList<Rect>): List<Pair<TextLayoutResult, Offset>> = buildList {
    val middle = Offset(side / 2, side / 2)
    // Nothing over the person.
    taken += Rect(middle, side / 20)
    for (t in scene.map?.towns.orEmpty().take(60)) {
        if (this.size == 8) break
        val text = measurer.measure(t.name, style)
        val o = scene.at(t.lat, t.lon, side)
        val size = Size(text.size.width.toFloat(), text.size.height.toFloat())
        // On the spot, or else just below or above whatever covers it.
        val box = listOf(0f, 1f, -1f).map { Rect(o + Offset(-size.width / 2, -size.height / 2 + it * gap), size) }.firstOrNull { box ->
            listOf(box.topLeft, box.topRight, box.bottomLeft, box.bottomRight).all { (it - middle).getDistance() < side / 2 } && taken.none { it.overlaps(box) }
        } ?: continue
        taken += box
        add(text to box.topLeft)
    }
}
