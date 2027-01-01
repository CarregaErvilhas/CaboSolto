package com.ocarroeletrico.cabosolto

import android.Manifest
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts.RequestMultiplePermissions
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Button
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.ocarroeletrico.core.Ask
import com.ocarroeletrico.core.Mode
import com.ocarroeletrico.core.Stop
import com.ocarroeletrico.core.Volta
import com.ocarroeletrico.core.at
import com.ocarroeletrico.core.linksFor
import com.ocarroeletrico.core.routeLinks
import com.ocarroeletrico.core.sharedTrip
import com.ocarroeletrico.core.tripLink
import kotlinx.coroutines.launch

/** Planning a round trip and going on it. Also where a shared trip opens: from its link, or sent here by another app. */
class VoltaActivity : ComponentActivity() {
    override fun attachBaseContext(base: Context) = super.attachBaseContext(Look.wrap(Lang.wrap(base)))

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        if (savedInstanceState != null || !from(intent)) app.planner.comeBack()
        setContent { CaboSoltoTheme { Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) { Planning(app) } } }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        from(intent)
    }

    /** False when it brings no trip. Any app can send one: all that is read is the ids of places on the list. */
    private fun from(intent: Intent): Boolean {
        val text = (if (intent.action == Intent.ACTION_SEND) intent.getCharSequenceExtra(Intent.EXTRA_TEXT)?.toString() else intent.dataString) ?: return false
        val trip = sharedTrip(text)
        if (trip == null) Toast.makeText(this, R.string.volta_bad_link, Toast.LENGTH_LONG).show() else app.planner.open(trip)
        return trip != null
    }
}

private val TIMES = listOf(30, 60, 120, 240)

@Composable
private fun Planning(app: App) {
    val p = app.planner
    val settings by app.store.settings.collectAsStateWithLifecycle()
    val list = rememberLazyListState()
    val scope = rememberCoroutineScope()
    val map = remember(p.trips) { RadarState() }
    var seen by rememberSaveable { mutableStateOf(p.trips) }
    LaunchedEffect(p.trips) { if (seen != p.trips) { seen = p.trips; list.scrollToItem(0) } }
    val volta = p.volta
    Page(if (volta == null) R.string.volta_plan else R.string.volta_title, list) {
        if (volta == null) {
            if (p.nothingLeft) item { Box(MaterialTheme.colorScheme.primaryContainer) { Text(stringResource(R.string.volta_all_done), Modifier.semantics { liveRegion = LiveRegionMode.Polite }) } }
            item { Form(p, settings.streets) }
            return@Page
        }
        item { Sum(p, volta) }
        // Another trip is another map: what the last one was still loading is not for it.
        item { Box { key(map) { VoltaMap(map, volta, p.start, p.marks, settings.streets) { i -> scope.launch { list.animateScrollToItem(FIRST_STOP + i) } } } } }
        item { Progress(p, volta) }
        volta.stops.forEachIndexed { i, stop -> item(stop.place.id) { StopCard(p, volta, i, stop) } }
        item { Foot(app, p, volta) }
    }
}

/** After the title, the sum, the map and the progress. */
private const val FIRST_STOP = 4

// ---- The form

@Composable
private fun Form(p: Planner, streets: Boolean) = Box {
    val focus = LocalFocusManager.current
    val ask = rememberLauncherForActivityResult(RequestMultiplePermissions()) { if (it.values.any { yes -> yes }) p.fromHere() else p.notAllowed() }
    fun problem(field: Field) = p.problem?.takeIf { it.first == field }?.second
    Title(R.string.volta_start)
    FilledTonalButton({ ask.launch(arrayOf(Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION)) }) { Text(stringResource(R.string.volta_here)) }
    if (p.looking || p.here) Text(stringResource(if (p.looking) R.string.place_locating else R.string.volta_here_ok), Modifier.semantics { liveRegion = LiveRegionMode.Polite }, color = MaterialTheme.colorScheme.primary)
    OutlinedTextField(
        p.typed, p::type, Modifier.fillMaxWidth(), singleLine = true, isError = problem(Field.Start) != null,
        label = { Text(stringResource(R.string.volta_type)) },
        keyboardOptions = KeyboardOptions(autoCorrectEnabled = false, imeAction = ImeAction.Done), keyboardActions = KeyboardActions { focus.clearFocus() },
    )
    problem(Field.Start)?.let { Problem(stringResource(it)) }
    Muted(stringResource(R.string.volta_private))
    if (streets) Muted(stringResource(R.string.volta_private_area))
    Title(R.string.volta_how)
    Choices(Mode.entries, p.mode, { p.mode = it }) { stringResource(modeName(it)) }
    Title(R.string.volta_time)
    Choices(TIMES, p.minutes, { p.minutes = it }) { span(it.toDouble()) }
    OutlinedTextField(
        p.km, p::limit, Modifier.fillMaxWidth(), singleLine = true, isError = problem(Field.Km) != null,
        label = { Text(stringResource(R.string.volta_km)) },
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal, imeAction = ImeAction.Done), keyboardActions = KeyboardActions { focus.clearFocus() },
    )
    problem(Field.Km)?.let { Problem(stringResource(it)) }
    Button({ focus.clearFocus(); p.go() }, Modifier.fillMaxWidth().heightIn(min = 56.dp), enabled = !p.busy) {
        Text(stringResource(if (p.busy) R.string.volta_planning else R.string.volta_go), style = MaterialTheme.typography.titleMedium)
    }
    if (p.busy) LinearProgressIndicator(Modifier.fillMaxWidth())
    problem(Field.Form)?.let { Problem(stringResource(it)) }
}

@Composable
private fun Title(text: Int) = Text(stringResource(text), Modifier.semantics { heading() }, style = MaterialTheme.typography.titleMedium)

@Composable
private fun <T> Choices(all: List<T>, now: T, choose: (T) -> Unit, name: @Composable (T) -> String) =
    FlowRow(Modifier.selectableGroup(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        all.forEach { FilterChip(it == now, { choose(it) }, { Text(name(it)) }, Modifier.semantics { role = Role.RadioButton }) }
    }

private fun modeName(mode: Mode) = when (mode) {
    Mode.Foot -> R.string.volta_foot
    Mode.Micro -> R.string.volta_micro
    Mode.Car -> R.string.volta_car
}

// ---- The trip

@Composable
private fun span(minutes: Double) = span(LocalContext.current, minutes)

@Composable
private fun Sum(p: Planner, v: Volta) = Box {
    val context = LocalContext.current
    val stops = pluralStringResource(R.plurals.volta_stops, v.stops.size, v.stops.size)
    val (km, minutes) = v.km to v.minutes
    Text(if (km != null && minutes != null) stringResource(R.string.volta_sum, stops, kilometres(context, km), span(minutes)) else "$stops.", style = MaterialTheme.typography.titleMedium)
    Muted(stringResource(R.string.volta_approx))
    if (v.mode == Mode.Car) Muted(stringResource(R.string.volta_safe))
    if (v.gone > 0) Muted(pluralStringResource(R.plurals.volta_gone, v.gone, v.gone))
    if (p.start == null) Muted(stringResource(R.string.volta_no_start))
}

@Composable
private fun Progress(p: Planner, v: Volta) {
    val done = p.marks.count { it.value == Past.Done }
    // With some skipped there is nothing left to do, but it is not complete.
    Text(
        stringResource(R.string.volta_progress, done, v.stops.size) + if (done == v.stops.size) " " + stringResource(R.string.volta_all_done) else "",
        Modifier.widthIn(max = 600.dp).fillMaxWidth().semantics { liveRegion = LiveRegionMode.Polite }, style = MaterialTheme.typography.titleMedium,
    )
}

@Composable
private fun StopCard(p: Planner, v: Volta, i: Int, stop: Stop) {
    val context = LocalContext.current
    val place = stop.place
    val past = p.marks[place.id]
    val isNext = p.next?.id == place.id
    val name = place.title(context)
    var more by rememberSaveable(place.id) { mutableStateOf(false) }
    Box(if (isNext) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceBright) {
        val (km, minutes) = stop.legKm to stop.legMinutes
        if (km != null && minutes != null) Muted(stringResource(R.string.volta_leg, kilometres(context, km), span(minutes)))
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
            Number(i + 1, past, place.photo, place.asks.isNotEmpty())
            Column(Modifier.weight(1f)) {
                Text(name, Modifier.semantics { heading(); contentDescription = "${i + 1}. $name" }, style = MaterialTheme.typography.titleMedium)
                val need = stringResource(if (place.photo && place.asks.isNotEmpty()) R.string.wants_both else if (place.photo) R.string.wants_photo else R.string.wants_answer)
                Text(when (past) {
                    Past.Done -> stringResource(R.string.volta_done)
                    Past.Skipped -> stringResource(R.string.volta_skipped)
                    null -> if (isNext) stringResource(R.string.volta_next, need.replaceFirstChar(Char::lowercase)) else need
                })
            }
        }
        if (place.maybe) Muted(stringResource(R.string.volta_maybe))
        if (past == null) place.asks.forEachIndexed { k, ask -> Question(ask, (k + 1).takeIf { place.asks.size > 1 }) }
        if (!isNext && !more) {
            val whose = stringResource(R.string.volta_of, stringResource(R.string.volta_more), name)
            TextButton({ more = true }, Modifier.semantics { contentDescription = whose }) { Text(stringResource(R.string.volta_more)) }
        }
        else FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            val go: @Composable () -> Unit = { Text(stringResource(R.string.navigate)) }
            val navigate = { context.go(Alerts.navigate(place.lat, place.lon, name)) }
            if (isNext) Button(navigate) { go() } else FilledTonalButton(navigate) { go() }
            SendButtons(place.id.takeIf { place.photo }, place.asks.map { it.id })
            if (past != null) FilledTonalButton({ p.mark(place.id, null) }) { Text(stringResource(R.string.volta_undo)) }
            else {
                FilledTonalButton({ p.mark(place.id, Past.Done) }) { Text(stringResource(R.string.volta_done)) }
                TextButton({ p.mark(place.id, Past.Skipped) }) { Text(stringResource(R.string.volta_skip)) }
            }
            TextButton({ context.go(Alerts.open(linksFor(place.id, Alerts.english(context)).page)) }) { Text(stringResource(R.string.volta_page)) }
        }
    }
}

/** The stop's mark on the map, next to its name. The words say the same. */
@Composable
private fun Number(n: Int, past: Past?, photo: Boolean, answer: Boolean) {
    val colours = MaterialTheme.colorScheme
    val (ground, ink) = if (past != null) colours.surfaceVariant to colours.onSurfaceVariant
    else if (photo) NeedColours.photo to NeedColours.onPhoto else NeedColours.answer to NeedColours.onAnswer
    Text(
        when (past) { Past.Done -> "✓"; Past.Skipped -> "–"; null -> "$n" },
        Modifier.clearAndSetSemantics { }
            .background(if (past == null && answer) NeedColours.answer else ground, CircleShape).padding(3.dp)
            .background(ground, CircleShape).padding(horizontal = 9.dp, vertical = 4.dp),
        color = ink, style = MaterialTheme.typography.titleMedium,
    )
}

/** What somebody wants to know, in their words, and whose they are. [n]: which one, when there are more. */
@Composable
internal fun Question(ask: Ask, n: Int?) = Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
    val context = LocalContext.current
    Text(stringResource(R.string.question) + if (n != null) " ($n)" else "", style = MaterialTheme.typography.labelLarge)
    ask.text.forEach { Text("«$it»") }
    ask.hints.forEach { Muted(it.of(stringResource(R.string.lang))) }
    val credit = ask.credit
    if (credit == null) Muted(stringResource(R.string.question_osm))
    else TextButton({ context.go(Alerts.open(credit.url)) }) { Text(stringResource(R.string.question_by, credit.name)) }
}

@Composable
private fun Foot(app: App, p: Planner, v: Volta) = Box {
    val context = LocalContext.current
    val start = p.start
    v.backKm?.let { km -> if (start != null) Muted(stringResource(R.string.volta_back_leg, kilometres(context, km), span(v.backMinutes ?: 0.0))) }
    val left = v.stops.filter { it.place.id !in p.marks }
    // The start goes to the maps app the person opens here, and nowhere else.
    if (left.isEmpty() && start != null) {
        val name = stringResource(R.string.volta_start_mark)
        Button({ context.go(Alerts.navigate(start.lat, start.lon, name)) }) { Text(stringResource(R.string.volta_back)) }
    } else {
        val links = routeLinks(start, left.ifEmpty { v.stops }.map { it.place.at }, v.mode)
        links.forEachIndexed { i, link ->
            FilledTonalButton({ context.go(Alerts.open(link)) }) {
                Text(if (links.size == 1) stringResource(R.string.volta_whole) else stringResource(R.string.volta_whole_part, i + 1, links.size))
            }
        }
        if (v.stops.size > 3) Muted(stringResource(R.string.volta_whole_note))
    }
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        val title = stringResource(R.string.volta_share_title)
        FilledTonalButton({
            val link = tripLink(p.ids ?: return@FilledTonalButton, Alerts.english(context))
            context.go(Intent.createChooser(Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, link).putExtra(Intent.EXTRA_TITLE, title), null)
                // It opens trips too, but this one is here already.
                .putExtra(Intent.EXTRA_EXCLUDE_COMPONENTS, arrayOf(ComponentName(context, VoltaActivity::class.java))))
        }) { Text(stringResource(R.string.volta_share)) }
        TextButton(p::leave) { Text(stringResource(R.string.volta_new)) }
    }
    Muted(stringResource(R.string.volta_share_help))
}
