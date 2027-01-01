package com.ocarroeletrico.cabosolto

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculateZoom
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
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.Typography
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.CanvasDrawScope
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Fill
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFontFamilyResolver
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringArrayResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.repeatOnLifecycle
import com.ocarroeletrico.core.AlertEngine
import com.ocarroeletrico.core.BaseMap
import com.ocarroeletrico.core.Centre
import com.ocarroeletrico.core.Fix
import com.ocarroeletrico.core.Place
import com.ocarroeletrico.core.Road
import com.ocarroeletrico.core.STREETS_M
import com.ocarroeletrico.core.Streets
import com.ocarroeletrico.core.answerLinks
import com.ocarroeletrico.core.linksFor
import com.ocarroeletrico.core.metresBetween
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.conflate
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.withContext
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.ln
import kotlin.math.roundToInt
import kotlin.math.sin

/** In metres. */
val RADII = listOf(200, 500, 1_000, 2_000, 5_000, 10_000, 20_000, 50_000)
// Older than this, the map says it is waiting for a new position. Much older, and there is no map.
private const val STALE_MS = 2 * 60_000L
private const val OLD_MS = 15 * 60_000L
private const val RETRY_MS = 30_000L
private const val MAX_RETRY_MS = 10 * 60_000L

// Further than this, "the nearest one" is no use to anybody.
private const val FAR_M = 300_000.0

/** Tries again in a while, and then less and less often, but only while the app is on screen. */
private suspend fun Lifecycle.untilDone(attempt: suspend () -> Boolean) {
    var done = false
    repeatOnLifecycle(Lifecycle.State.STARTED) {
        var wait = RETRY_MS
        while (!done) {
            done = attempt()
            if (!done) delay(wait)
            wait = (wait * 2).coerceAtMost(MAX_RETRY_MS)
        }
    }
}

/** What the radar shows: worked out off the main thread, then only drawn. */
internal class Scene(val fix: Fix, val metres: Double, val places: List<Pair<Place, Double>>, val nearest: Pair<Place, Double>?, val map: BaseMap?, val streets: List<Streets>) {
    val centre = Centre(fix.lat, fix.lon)
}

/** What the radar had. Out of sight, the list forgets the card: with this it comes back as it was, and not waiting for the GPS. */
class RadarState {
    internal var last by mutableStateOf<Fix?>(null)
    internal var base by mutableStateOf<BaseMap?>(null)
    internal var around by mutableStateOf<Around?>(null)
    internal var scene by mutableStateOf<Scene?>(null)
    internal var picture by mutableStateOf<Picture?>(null)
}

/**
 * The chargers around the person, over the main roads and towns, which come whole. Close up,
 * the streets too, unless turned off: only whole blocks of the map are ever asked for.
 */
@Composable
fun RadarCard(state: RadarState, trip: Trip?, places: Places, settings: Settings, located: Boolean, now: Long, onAsk: () -> Unit, change: ((Settings) -> Settings) -> Unit) = Section(R.string.map) {
    val context = LocalContext.current
    val muted = MaterialTheme.colorScheme.onSurfaceVariant
    if (!located) {
        Text(stringResource(R.string.map_ask), color = muted)
        FilledTonalButton(onAsk) { Text(stringResource(R.string.map_show)) }
        return@Section
    }
    // Trip mode already watches the position, or makes one up for the test drive.
    val watching = trip != null
    val own by remember(watching) { if (watching) flowOf(Here()) else here(context) }.collectAsStateWithLifecycle(Here())
    val current = if (trip != null) trip.fix else own.fix
    if (current != null && trip?.simulated != true) state.last = current
    val fix = (current ?: state.last)?.takeIf { now - it.timeMs < OLD_MS }

    val lifecycle = LocalLifecycleOwner.current.lifecycle
    LaunchedEffect(Unit) { lifecycle.untilDone { context.app.feed.baseMap()?.also { state.base = it } != null } }
    val base = state.base
    val engine = remember(places.list) { AlertEngine(places.list) }
    val metres = settings.mapMetres.toDouble()
    val close = metres <= STREETS_M
    val tiles = remember(fix?.lat, fix?.lon, metres, settings.streets) {
        if (fix != null && close && settings.streets) Streets.tiles(fix.lat, fix.lon, metres) else emptySet()
    }
    LaunchedEffect(tiles) { lifecycle.untilDone { context.app.streets.around(tiles).also { state.around = it }.missing.not() } }
    val around = state.around
    LaunchedEffect(fix, metres, engine, settings.alerts, base, around, settings.streets) {
        state.scene = fix?.let {
            withContext(Dispatchers.Default) {
                val found = engine.around(it.lat, it.lon, settings.alerts, metres)
                val nearest = found.firstOrNull() ?: engine.around(it.lat, it.lon, settings.alerts, FAR_M).firstOrNull()
                Scene(it, metres, found, nearest, base?.around(it.lat, it.lon, metres), if (close && settings.streets) around?.streets.orEmpty() else emptyList())
            }
        }
    }
    val s = state.scene
    when {
        (trip?.gpsOff ?: own.off) -> Text(stringResource(R.string.gps_off), color = MaterialTheme.colorScheme.error)
        s == null -> Text(stringResource(R.string.trip_waiting), color = muted)
        else -> {
            var chosen by rememberSaveable { mutableStateOf<String?>(null) }
            val shown = s.places.firstOrNull { it.first.id == chosen } ?: s.nearest
            val radius = distance(context, s.metres)
            val count = if (places.list.isEmpty()) stringResource(if (places.failed) R.string.data_error else R.string.data_loading)
            else if (s.places.isEmpty()) stringResource(R.string.map_none, radius)
            else pluralStringResource(R.plurals.map_count, s.places.size, s.places.size, radius)
            // For who can't tap a dot: one charger after another, from the nearest.
            fun step(by: Int): Boolean {
                if (s.places.isEmpty()) return false
                chosen = s.places[(s.places.indexOfFirst { it.first.id == shown?.first?.id } + by).mod(s.places.size)].first.id
                return true
            }
            val steps = listOf(stringResource(R.string.map_next) to 1, stringResource(R.string.map_previous) to -1).map { (label, by) -> CustomAccessibilityAction(label) { step(by) } }
            if (now - s.fix.timeMs >= STALE_MS) Text(stringResource(R.string.trip_waiting), color = muted)
            Radar(state, s, settings.mapMetres, shown?.first?.id, count, steps, onRadius = { to -> change { it.copy(mapMetres = to) } }) { chosen = it }
            Text(count, style = MaterialTheme.typography.titleMedium)
            if (s.places.isNotEmpty()) Legend()
            if (shown != null) Shown(s, shown, isNearest = shown.first.id == s.nearest?.first?.id)
            if (s.places.size > 1) Text(stringResource(R.string.map_tap), style = MaterialTheme.typography.bodySmall, color = muted)
            Text(stringResource(R.string.map_pinch), style = MaterialTheme.typography.bodySmall, color = muted)
        }
    }
    Bar(R.string.map_radius, distance(context, metres), RADII.indices.minBy { abs(ln(metres / RADII[it])) }, RADII.indices) { i ->
        change { it.copy(mapMetres = RADII[i]) }
    }
    if (close) {
        Toggle(R.string.map_streets, settings.streets) { on -> change { it.copy(streets = on) } }
        val failed = settings.streets && around?.missing == true
        Text(
            stringResource(if (failed) R.string.map_streets_failed else R.string.map_streets_help), style = MaterialTheme.typography.bodySmall,
            color = if (failed) MaterialTheme.colorScheme.error else muted,
        )
    }
    if (s?.map != null || s?.streets?.isNotEmpty() == true) Text(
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
    val answers = remember(place) { answerLinks(place.asks.map { it.id }, Alerts.english(context)) }
    val others = s.places.count { (p, _) -> p.id != place.id && metresBetween(p.lat, p.lon, place.lat, place.lon) <= AlertEngine.SAME_SPOT_M }
    Column(Modifier.fillMaxWidth().clickable(role = Role.Button) { context.go(Alerts.open(links.page)) }) {
        if (isNearest) Text(stringResource(R.string.map_nearest), style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.primary)
        Text(place.title(context), style = MaterialTheme.typography.titleMedium)
        Text(stringResource(R.string.map_where, distance(context, away), stringArrayResource(R.array.compass)[s.centre.compass(place.lat, place.lon)]))
        Text(place.wants(context, others))
    }
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        // Photos and answers are for when the car has stopped.
        if ((s.fix.speed ?: 0.0) < AlertEngine.MOVING_MPS) {
            SendButtons(place.id.takeIf { place.photo }, answers)
        }
        FilledTonalButton({ context.go(Alerts.navigate(place.lat, place.lon, place.title(context))) }) { Text(stringResource(R.string.navigate)) }
    }
}

/** In the colour of what each one sends. [photo]: the place that wants one, sent from the app. As on the site, one for each question, numbered when there are more. */
@Composable
fun SendButtons(photo: String?, answers: List<String>) {
    val context = LocalContext.current
    if (photo != null) Button({ context.startActivity(SendActivity.intent(context, photo)) }, colors = ButtonDefaults.buttonColors(NeedColours.photo, NeedColours.onPhoto)) {
        Text(stringResource(R.string.send_photo))
    }
    answers.forEachIndexed { i, link ->
        Button({ context.go(Alerts.open(link)) }, colors = ButtonDefaults.buttonColors(NeedColours.answer, NeedColours.onAnswer)) {
            Text(stringResource(R.string.answer) + if (answers.size > 1) " ${i + 1}" else "")
        }
    }
}

/** What each colour on the map asks for. */
@Composable
private fun Legend() = FlowRow(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
    for ((text, photo, answer) in listOf(Triple(R.string.legend_photo, true, false), Triple(R.string.legend_answer, false, true), Triple(R.string.legend_both, true, true))) {
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
            Canvas(Modifier.size(14.dp)) { need(center, 6.dp.toPx(), photo, answer) }
            Text(stringResource(text), style = MaterialTheme.typography.bodySmall)
        }
    }
}

/** Amber for a photo, violet for an answer, and amber inside violet for both. */
private fun DrawScope.need(at: Offset, r: Float, photo: Boolean, answer: Boolean) {
    drawCircle(if (answer) NeedColours.answer else NeedColours.photo, r, at)
    if (photo && answer) drawCircle(NeedColours.photo, r - 3.dp.toPx(), at)
    drawCircle(NeedColours.onPhoto, r, at, style = Stroke(1.dp.toPx()))
}

/** Everything the picture of the map depends on. */
private data class Sheet(
    val scene: Scene, val side: Int, val ground: MapColours, val colours: ColorScheme, val type: Typography,
    val density: Density, val fonts: FontFamily.Resolver, val north: String, val rings: List<String>,
)

/** The map as an image, with the chargers that go on top of it. */
internal class Picture(val scene: Scene, val marks: List<Mark>, val image: ImageBitmap)

/** North is up. The person is in the middle, and the outer ring is the radius, [metres], which two fingers change. */
@Composable
private fun Radar(state: RadarState, scene: Scene, metres: Int, shown: String?, description: String, steps: List<CustomAccessibilityAction>, onRadius: (Int) -> Unit, onChoose: (String?) -> Unit) {
    val context = LocalContext.current
    val measurer = rememberTextMeasurer()
    val colours = MaterialTheme.colorScheme
    val type = MaterialTheme.typography
    val ground = mapColours
    val current by rememberUpdatedState(shown)
    val choose by rememberUpdatedState(onChoose)
    val radius by rememberUpdatedState(metres)
    val settle by rememberUpdatedState(onRadius)
    // The radius under the fingers, and then the one they left until [metres] is that one.
    var pinched by remember { mutableStateOf<Float?>(null) }
    LaunchedEffect(metres) { pinched = null }
    // The picture there is, stretched to the radius wanted, until the one for it is drawn.
    fun stretch(p: Picture) = p.scene.metres.toFloat() / (pinched ?: radius.toFloat())
    var side by remember { mutableIntStateOf(0) }
    val sheet by rememberUpdatedState(Sheet(
        scene, side, ground, colours, type, LocalDensity.current, LocalFontFamilyResolver.current,
        stringResource(R.string.north), listOf(0.5, 1.0).map { distance(context, scene.metres * it) },
    ))
    // A city's streets take a while to draw, so never on the main thread. One that is under way
    // gets finished: on a slow phone, starting over at each new position would never end.
    LaunchedEffect(Unit) {
        snapshotFlow { sheet }.conflate().collect { if (it.side > 0) state.picture = withContext(Dispatchers.Default) { it.draw() } }
    }
    Canvas(
        Modifier.fillMaxWidth().onSizeChanged { side = it.width }.aspectRatio(1f).clip(CircleShape).background(ground.land)
            .semantics { contentDescription = description; customActions = steps }
            .pointerInput(Unit) {
                awaitEachGesture {
                    // Before the list the map is in, and the taps: one finger still scrolls.
                    awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
                    var pinching = false
                    var settled: Int? = null
                    try {
                        do {
                            val event = awaitPointerEvent(PointerEventPass.Initial)
                            if (event.changes.count { it.pressed } > 1) {
                                pinching = true
                                pinched = ((pinched ?: radius.toFloat()) / event.calculateZoom()).coerceIn(RADII.first().toFloat(), RADII.last().toFloat())
                            }
                            if (pinching) event.changes.forEach { it.consume() }
                        } while (event.changes.any { it.pressed })
                        // Where they left it, and not at the nearest of [RADII]: the map would jump.
                        if (pinching) settled = pinched?.roundToInt()?.takeIf { it != radius }
                    } finally {
                        pinched = settled?.toFloat()
                    }
                    settled?.let(settle)
                }
            }
            .pointerInput(Unit) {
                detectTapGestures { tap ->
                    val middle = Offset(size.width / 2f, size.height / 2f)
                    val away = { mark: Mark -> (middle + (mark.at - middle) * (state.picture?.let(::stretch) ?: 1f) - tap).getDistance() }
                    val mark = state.picture?.marks.orEmpty().minByOrNull(away)?.takeIf { away(it) <= 24.dp.toPx() }
                    // Another tap on the same mark goes on to the next place in it.
                    choose(mark?.places?.let { it[(it.indexOfFirst { p -> p.id == current } + 1) % it.size].id })
                }
            },
    ) {
        val p = state.picture ?: return@Canvas
        val stretch = stretch(p)
        scale(stretch) { drawImage(p.image) }
        // The person goes under the chargers: standing at one, that is the one to see.
        drawCircle(colours.surfaceContainerLowest, 10.dp.toPx())
        val bearing = p.scene.fix.bearing?.takeIf { (p.scene.fix.speed ?: 0.0) >= 1 }
        if (bearing == null) drawCircle(colours.onSurface, 6.dp.toPx())
        else rotate(bearing.toFloat()) {
            val (w, h) = 6.dp.toPx() to 8.dp.toPx()
            drawPath(Path().apply {
                moveTo(center.x, center.y - h); lineTo(center.x + w, center.y + h)
                lineTo(center.x, center.y + h / 2); lineTo(center.x - w, center.y + h); close()
            }, colours.onSurface)
        }
        // The nearest one last, on top of the others.
        for (mark in p.marks.asReversed()) {
            val r = mark.radius.toPx()
            val at = center + (mark.at - center) * stretch
            val photo = mark.places.any { it.photo }
            need(at, r, photo, mark.places.any { it.asks.isNotEmpty() })
            if (mark.places.any { it.id == shown }) drawCircle(colours.onSurface, r + 4.dp.toPx(), at, style = Stroke(2.5.dp.toPx()))
            if (mark.places.size > 1) {
                val text = measurer.measure("${mark.places.size}", type.labelMedium.copy(fontWeight = FontWeight(800)))
                drawText(text, if (photo) NeedColours.onPhoto else NeedColours.onAnswer, at - Offset(text.size.width / 2f, text.size.height / 2f))
            }
        }
    }
}

/** The land, the roads, the rings and the names. The chargers are left for the screen, where they answer to taps. */
private fun Sheet.draw(): Picture {
    val image = ImageBitmap(side, side)
    val side = side.toFloat()
    val measurer = TextMeasurer(fonts, density, LayoutDirection.Ltr, 0)
    val marks = scene.marks(side, with(density) { 25.dp.toPx() })
    CanvasDrawScope().draw(density, LayoutDirection.Ltr, androidx.compose.ui.graphics.Canvas(image), Size(side, side)) {
        fun Path.add(line: DoubleArray) {
            for (i in line.indices step 2) scene.at(line[i + 1], line[i], side).let { if (i == 0) moveTo(it.x, it.y) else lineTo(it.x, it.y) }
        }
        drawPath(Path().apply { for (s in scene.streets) for (rings in s.water) for (ring in rings) { add(ring); close() } }, ground.water)
        // The small ones first, under the others.
        val roads = scene.map?.roads.orEmpty() + scene.streets.flatMap { it.roads }
        for ((rank, some) in roads.groupBy { it.rank }.toSortedMap(reverseOrder())) {
            val wide = if (rank == 0) 2.5.dp else if (rank == 4) 1.2.dp else if (scene.streets.isEmpty()) 1.5.dp else 2.dp
            drawPath(
                Path().apply { some.forEach { add(it.line) } },
                if (rank == 0) ground.motorway else if (rank == 4) ground.street else ground.road, style = Stroke(wide.toPx()),
            )
        }
        for (i in 1..4) drawCircle(colours.primary.copy(alpha = if (i % 2 == 0) 0.45f else 0.2f), side / 2 * i / 4 - 0.5.dp.toPx(), style = Stroke(1.dp.toPx()))

        val taken = marks.mapTo(mutableListOf()) { Rect(it.at, it.radius.toPx() + 2.dp.toPx()) }
        // Each distance goes on its ring, wherever around it no charger is.
        val signs = (listOf(1.0 to north) + listOf(0.5, 1.0).zip(rings)).mapNotNull { (part, words) ->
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
        val halo = Stroke(3.dp.toPx(), join = StrokeJoin.Round)
        fun write(text: TextLayoutResult, at: Offset, colour: Color) {
            drawText(text, ground.land, at, drawStyle = halo)
            drawText(text, colour, at, drawStyle = Fill)
        }
        for (n in names(scene, side, measurer, type.labelMedium.copy(fontSize = 10.sp, lineHeight = 10.sp), 4.5.sp.toPx(), taken)) rotate(n.degrees, n.at) {
            write(n.text, n.at - Offset(n.text.size.width / 2f, n.text.size.height / 2f), colours.onSurfaceVariant)
        }
        for ((text, at) in towns + signs.drop(1)) write(text, at, colours.onSurfaceVariant)
        write(signs[0].first, signs[0].second, colours.primary)
    }
    return Picture(scene, marks, image)
}

/** Places that would cover one another are one mark. The first has the nearest place. */
internal class Mark(val at: Offset, val places: MutableList<Place>) {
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

// As street signs do.
private val SHORT = mapOf("Avenida" to "Av.", "Rua" to "R.", "Travessa" to "Tv.", "Estrada" to "Est.")

/** A street's name, turned to go along it. */
private class Name(val text: TextLayoutResult, val at: Offset, val degrees: Float)

/** The names that fit on a straight stretch of their street, the main ones first. [letter]: about how wide one is. */
private fun names(scene: Scene, side: Float, measurer: TextMeasurer, style: TextStyle, letter: Float, taken: MutableList<Rect>): List<Name> = buildList {
    val middle = Offset(side / 2, side / 2)
    val streets = scene.streets.flatMap { it.roads }.filter { it.name != null }.groupBy { it.name!! }
    for ((name, lines) in streets.entries.sortedBy { (_, lines) -> lines.minOf(Road::rank) }) {
        if (size == 12) break
        val short = SHORT.entries.fold(name) { n, (long, short) -> if (n.startsWith("$long ")) short + n.drop(long.length) else n }
        // Measuring is what takes long: only for the streets with room for it.
        val long = joined(lines.map { r -> List(r.line.size / 2) { scene.at(r.line[2 * it + 1], r.line[2 * it], side) } })
            .filter { line -> line.zipWithNext { a, b -> (b - a).getDistance() }.sum() > short.length * letter && line.any { (it - middle).getDistance() < side / 2 } }
        if (long.isEmpty()) continue
        val text = measurer.measure(short, style, maxLines = 1)
        val wide = text.size.width.toFloat()
        // The letters themselves: the line has air above and below.
        val high = text.size.height * 0.65f
        if (wide > side / 2) continue
        for (points in long) {
            val (at, turn) = straight(points, wide) { at, along ->
                // Boxes along the name: one around it all would be mostly empty.
                val boxes = List((wide / high).toInt() + 1) { i -> Rect(at + along * ((i + 0.5f) * high - wide / 2), high / 2) }
                (boxes.all { b -> (b.center - middle).getDistance() < side / 2 - high && taken.none { it.overlaps(b) } }).also { if (it) taken += boxes }
            } ?: continue
            // Never upside down.
            add(Name(text, at, if (turn > 90) turn - 180 else if (turn < -90) turn + 180 else turn))
            break
        }
    }
}

/** A street comes in pieces, cut at crossings and at the tiles' edges. Those that go straight on from one another are one line. */
private fun joined(pieces: List<List<Offset>>): List<List<Offset>> {
    val left = pieces.sortedByDescending { it.size }.toMutableList()
    fun onwards(start: List<Offset>): List<Offset> {
        var line = start
        while (true) {
            val end = line.last()
            val way = end - line[line.lastIndex - 1]
            val (piece, next, _) = left.flatMap { listOf(it to it, it to it.asReversed()) }.filter { (_, p) -> (p[0] - end).getDistance() < 2 }.map { (piece, p) ->
                val turn = p[1] - p[0]
                Triple(piece, p, (way.x * turn.x + way.y * turn.y) / (way.getDistance() * turn.getDistance()))
            }.filter { it.third > 0.9f }.maxByOrNull { it.third } ?: return line
            left.remove(piece)
            line = line + next.drop(1)
        }
    }
    return buildList { while (left.isNotEmpty()) add(onwards(onwards(left.removeAt(0)).asReversed())) }
}

/** The middle and the angle of the first nearly straight stretch that is long enough, and that [fits]. */
private fun straight(line: List<Offset>, length: Float, fits: (at: Offset, along: Offset) -> Boolean): Pair<Offset, Float>? {
    // Points close enough together to try all along a long straight one.
    val points = line.zipWithNext { a, b -> List(((b - a).getDistance() / 12).toInt() + 1) { a + (b - a) * (it / ((b - a).getDistance() / 12).toInt().plus(1f)) } }.flatten() + line.last()
    for (i in points.indices) {
        var walked = 0f
        for (j in i + 1..points.lastIndex) {
            walked += (points[j] - points[j - 1]).getDistance()
            val across = points[j] - points[i]
            if (walked < length) continue
            if (across.getDistance() > walked * 0.98f) {
                val at = points[i] + across / 2f
                if (fits(at, across / across.getDistance())) return at to Math.toDegrees(atan2(across.y, across.x).toDouble()).toFloat()
            }
            break
        }
    }
    return null
}
