package com.ocarroeletrico.cabosolto

import android.Manifest
import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings.ACTION_APPLICATION_DETAILS_SETTINGS
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.LocalActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts.RequestMultiplePermissions
import androidx.activity.result.contract.ActivityResultContracts.RequestPermission
import androidx.compose.foundation.Image
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.RadioButton
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.repeatOnLifecycle
import androidx.lifecycle.withResumed
import com.ocarroeletrico.core.Alert
import com.ocarroeletrico.core.AlertSettings
import com.ocarroeletrico.core.linksFor
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlin.math.roundToInt

class MainActivity : ComponentActivity() {
    override fun attachBaseContext(base: Context) = super.attachBaseContext(Look.wrap(Lang.wrap(base)))

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        setContent { CaboSoltoTheme { Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) { Home() } } }
    }
}

private fun Context.has(permission: String) = ContextCompat.checkSelfPermission(this, permission) == PackageManager.PERMISSION_GRANTED

internal fun Context.go(intent: Intent) = try {
    startActivity(intent)
} catch (_: ActivityNotFoundException) {
    Toast.makeText(this, R.string.no_app, Toast.LENGTH_LONG).show()
}

private enum class Then { Trip, Always, Drive, Now, Map }

@Composable
private fun Home() {
    val context = LocalContext.current
    val app = context.app
    val settings by app.store.settings.collectAsStateWithLifecycle()
    val given by app.store.given.collectAsStateWithLifecycle()
    val places by app.feed.state.collectAsStateWithLifecycle()
    val trip by TripService.trip.collectAsStateWithLifecycle()
    val update by app.updates.state.collectAsStateWithLifecycle()

    // Permissions change behind the app's back, in Android's settings.
    var checks by remember { mutableIntStateOf(0) }
    LifecycleResumeEffect(Unit) { checks++; onPauseOrDispose { } }
    LaunchedEffect(Unit) { app.scope.launch { app.feed.refresh() } }
    LaunchedEffect(checks) { app.scope.launch { app.updates.check() } }
    val located = remember(checks) { context.has(Manifest.permission.ACCESS_FINE_LOCATION) }
    val always = remember(checks) { context.has(Manifest.permission.ACCESS_BACKGROUND_LOCATION) }
    val installs = remember(checks) { context.packageManager.canRequestPackageInstalls() }
    val notified = remember(checks) { Alerts.allowed(context) }
    // For "3 minutes ago" to stay true while the screen is open.
    var now by remember { mutableLongStateOf(System.currentTimeMillis()) }
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    LaunchedEffect(lifecycle) {
        lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) {
            while (true) {
                now = System.currentTimeMillis()
                delay(20_000)
            }
        }
    }
    // Android's question about installing, once the app is back on the screen.
    LaunchedEffect(lifecycle, update.confirm) {
        val confirm = update.confirm ?: return@LaunchedEffect
        lifecycle.withResumed {
            context.go(confirm)
            app.updates.asked()
        }
    }
    var asked by rememberSaveable { mutableStateOf(false) }

    var refused by rememberSaveable { mutableStateOf(false) }

    fun run(then: Then) {
        when (then) {
            Then.Trip -> TripService.start(context)
            Then.Always -> {
                val on = context.has(Manifest.permission.ACCESS_BACKGROUND_LOCATION)
                refused = !on
                if (on) {
                    app.store.change { it.copy(always = true) }
                    TripService.start(context)
                }
            }
            Then.Drive -> TripService.simulate(context)
            Then.Map -> Unit // the map shows as soon as the permission is there
            Then.Now -> places.list.filter { it.photo }.randomOrNull()?.let {
                Alerts.show(context, Alert(it, 800.0, settings.alerts.leadSeconds, 0))
            }
        }
    }
    var pending by rememberSaveable { mutableStateOf(Then.Trip) }
    // Android only grants "always" on its own, after "while using the app".
    val askAlways = rememberLauncherForActivityResult(RequestPermission()) {
        checks++
        run(Then.Always)
    }
    val ask = rememberLauncherForActivityResult(RequestMultiplePermissions()) {
        checks++
        asked = true
        if (pending == Then.Always) {
            if (context.has(Manifest.permission.ACCESS_FINE_LOCATION)) askAlways.launch(Manifest.permission.ACCESS_BACKGROUND_LOCATION)
            return@rememberLauncherForActivityResult
        }
        if (pending == Then.Now || context.has(Manifest.permission.ACCESS_FINE_LOCATION)) run(pending)
    }
    fun ready(then: Then) {
        val missing = buildList {
            if (then != Then.Now && !context.has(Manifest.permission.ACCESS_FINE_LOCATION)) {
                add(Manifest.permission.ACCESS_FINE_LOCATION)
                add(Manifest.permission.ACCESS_COARSE_LOCATION)
            }
            if (then != Then.Map && Build.VERSION.SDK_INT >= 33 && !context.has(Manifest.permission.POST_NOTIFICATIONS)) add(Manifest.permission.POST_NOTIFICATIONS)
        }
        if (missing.isEmpty()) {
            if (then == Then.Always && !context.has(Manifest.permission.ACCESS_BACKGROUND_LOCATION)) askAlways.launch(Manifest.permission.ACCESS_BACKGROUND_LOCATION)
            else run(then)
            return
        }
        pending = then
        ask.launch(missing.toTypedArray())
    }

    val appSettings = { context.go(Intent(ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", context.packageName, null))) }
    var licence by rememberSaveable { mutableStateOf<Int?>(null) }
    licence?.let { shown -> AlertDialog(
        onDismissRequest = { licence = null },
        confirmButton = { TextButton({ licence = null }) { Text(stringResource(R.string.close)) } },
        title = { Text(stringResource(shown)) },
        text = {
            val resources = LocalResources.current
            val text = remember { resources.openRawResource(when (shown) { R.string.font_licence -> R.raw.ofl_nunito; R.string.plates_licence -> R.raw.gpl_plates; else -> R.raw.apache_faces }).bufferedReader().use { it.readText() } }
            Text(text, Modifier.verticalScroll(rememberScrollState()), style = MaterialTheme.typography.bodySmall)
        },
    ) }

    val insets = WindowInsets.safeDrawing.asPaddingValues()
    val list = rememberLazyListState()
    val radar = remember { RadarState() }
    val scope = rememberCoroutineScope()
    LazyColumn(
        Modifier.fillMaxSize(),
        list,
        contentPadding = PaddingValues(16.dp, insets.calculateTopPadding() + 12.dp, 16.dp, insets.calculateBottomPadding() + 24.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        item { Header() }
        // Not in the middle of a trip: installing closes the app. "Always" comes back by itself.
        val offer = update.version?.takeIf { trip == null || settings.always && always }
        if (offer != null && !update.later) item { UpdateCard(offer, update, installs, { app.scope.launch { app.updates.install() } }) { app.updates.later(true) } }
        item { TripCard(trip, places, onStart = { ready(Then.Trip) }, onStop = { TripService.stop(context) }, onRetry = { app.scope.launch { app.feed.refresh(maxAgeMs = 0) } }) }
        item { VoltaHome(app) }
        item { SendHome(app) }
        item { RadarCard(radar, trip, places, settings, located, now, onAsk = { ready(Then.Map) }) { app.store.change(it) } }
        item {
            Box {
                Toggle(R.string.always, settings.always) { on -> if (on) ready(Then.Always) else app.store.change { it.copy(always = false) } }
                Text(stringResource(R.string.always_help), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                if (settings.always && !always || refused && !always) {
                    Text(stringResource(R.string.need_always), color = MaterialTheme.colorScheme.error)
                    FilledTonalButton(appSettings) { Text(stringResource(R.string.open_settings)) }
                }
            }
        }
        if (asked && !located) item { Problem(R.string.need_location, appSettings) }
        if ((asked || trip != null || settings.always) && !notified) item { Problem(R.string.need_notifications, appSettings) }
        item { Recent(given) { app.store.clearGiven() } }
        items(given, key = { it.id + it.timeMs }) { GivenCard(it, now) }
        item { SettingsCard(settings) { app.store.change(it) } }
        item {
            Section(R.string.how) {
                Text(stringResource(R.string.sound_help), color = MaterialTheme.colorScheme.onSurfaceVariant)
                FilledTonalButton({ context.go(Alerts.soundSettings(context)) }) { Text(stringResource(R.string.sound)) }
                HorizontalDivider()
                Toggle(R.string.car, settings.car) { on -> app.store.change { it.copy(car = on) } }
                if (settings.car) Text(stringResource(R.string.car_help), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
        item {
            Section(R.string.try_it) {
                Text(stringResource(R.string.try_help), color = MaterialTheme.colorScheme.onSurfaceVariant)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilledTonalButton({ ready(Then.Drive) }, enabled = trip == null && places.list.isNotEmpty()) { Text(stringResource(R.string.try_drive)) }
                    FilledTonalButton({ ready(Then.Now) }, enabled = places.list.isNotEmpty()) { Text(stringResource(R.string.try_now)) }
                }
            }
        }
        item { LookCard() }
        item { LanguageCard() }
        item {
            Column(Modifier.widthIn(max = 600.dp).fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
                TextButton({ context.go(Alerts.open("https://cabosolto.ocarroeletrico.com/" + if (Alerts.english(context)) "en/" else "")) }) { Text(stringResource(R.string.open_site)) }
                Text(stringResource(R.string.footer), textAlign = TextAlign.Center, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                TextButton({ licence = R.string.font_licence }) { Text(stringResource(R.string.font_licence)) }
                TextButton({ licence = R.string.faces_licence }) { Text(stringResource(R.string.faces_licence)) }
                TextButton({ licence = R.string.plates_licence }) { Text(stringResource(R.string.plates_licence)) }
                Text(stringResource(R.string.version, BuildConfig.VERSION_NAME), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                if (offer != null && update.later) TextButton({
                    app.updates.later(false)
                    app.scope.launch { app.updates.install() }
                    scope.launch { list.animateScrollToItem(0) }
                }) { Text(stringResource(R.string.update_to, offer)) }
            }
        }
    }
}

@Composable
private fun Header() = Row(Modifier.widthIn(max = 600.dp).fillMaxWidth(), Arrangement.spacedBy(12.dp), Alignment.CenterVertically) {
    Image(painterResource(R.drawable.mascot), null, Modifier.size(72.dp))
    Column {
        Text(stringResource(R.string.app_name), Modifier.semantics { heading() }, style = MaterialTheme.typography.headlineMedium)
        Text(stringResource(R.string.hashtag), style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.primary)
        Text(stringResource(R.string.intro), style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable
internal fun Box(colour: Color = MaterialTheme.colorScheme.surfaceBright, content: @Composable ColumnScope.() -> Unit) = Card(
    Modifier.widthIn(max = 600.dp).fillMaxWidth(), RoundedCornerShape(20.dp),
    CardDefaults.cardColors(containerColor = colour, contentColor = MaterialTheme.colorScheme.onSurface),
) { Column(Modifier.padding(16.dp), Arrangement.spacedBy(10.dp), content = content) }

@Composable
internal fun Section(title: Int, content: @Composable ColumnScope.() -> Unit) = Box {
    Text(stringResource(title), Modifier.semantics { heading() }, style = MaterialTheme.typography.titleLarge)
    content()
}

@Composable
private fun TripCard(trip: Trip?, places: Places, onStart: () -> Unit, onStop: () -> Unit, onRetry: () -> Unit) =
    Box(if (trip != null) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceBright) {
        val context = LocalContext.current
        Text(
            stringResource(if (trip == null) R.string.trip_off else if (trip.simulated) R.string.trip_simulated else R.string.trip_on),
            Modifier.semantics { heading() }, style = MaterialTheme.typography.headlineSmall,
        )
        when {
            trip == null -> Text(stringResource(R.string.trip_off_text))
            trip.gpsOff -> Text(stringResource(R.string.gps_off), color = MaterialTheme.colorScheme.error)
            trip.resting -> Text(stringResource(R.string.trip_resting))
            trip.kmh == null -> Text(stringResource(R.string.trip_waiting))
            else -> Text(stringResource(R.string.trip_speed, trip.kmh), style = MaterialTheme.typography.headlineMedium)
        }
        val size = Modifier.fillMaxWidth().heightIn(min = 56.dp)
        if (trip == null) Button(onStart, size) { Text(stringResource(R.string.trip_start), style = MaterialTheme.typography.titleMedium) }
        else FilledTonalButton(onStop, size) { Text(stringResource(R.string.trip_stop), style = MaterialTheme.typography.titleMedium) }
        val muted = MaterialTheme.colorScheme.onSurfaceVariant
        when {
            places.loading && places.list.isEmpty() -> Text(stringResource(R.string.data_loading), color = muted)
            places.failed -> {
                Text(
                    if (places.list.isEmpty()) stringResource(R.string.data_error)
                    else stringResource(R.string.data_stale, date(context, places.timeMs)),
                    color = MaterialTheme.colorScheme.error)
                TextButton(onRetry) { Text(stringResource(R.string.retry)) }
            }
            places.list.isNotEmpty() -> Text(pluralStringResource(R.plurals.data_count, places.list.size, places.list.size), style = MaterialTheme.typography.bodyMedium, color = muted)
        }
    }

@Composable
private fun VoltaHome(app: App) = Section(R.string.volta_plan) {
    val context = LocalContext.current
    val kept by app.store.volta.collectAsStateWithLifecycle()
    val open = kept?.takeIf { k -> k.trip.ids.any { it !in k.marks } }
    Text(stringResource(R.string.volta_home))
    if (open != null) Text(stringResource(R.string.volta_progress, open.marks.count { it.value == Past.Done }, open.trip.ids.size), color = MaterialTheme.colorScheme.primary)
    Button({ context.startActivity(Intent(context, VoltaActivity::class.java)) }) { Text(stringResource(when {
        open != null -> R.string.volta_go_on
        // All seen to: it opens there still, with "new trip" under it.
        kept != null -> R.string.volta_see
        else -> R.string.volta_plan
    })) }
}

@Composable
private fun SendHome(app: App) = Section(R.string.send_photos) {
    val context = LocalContext.current
    val left = app.sender.left
    Text(stringResource(R.string.send_home))
    if (left > 0) Text(pluralStringResource(R.plurals.send_left, left, left), color = MaterialTheme.colorScheme.primary)
    Button({ context.startActivity(SendActivity.intent(context)) }, colors = ButtonDefaults.buttonColors(NeedColours.photo, NeedColours.onPhoto)) { Text(stringResource(R.string.send_photos)) }
}

@Composable
private fun UpdateCard(version: String, update: Update, allowed: Boolean, onInstall: () -> Unit, onLater: () -> Unit) = Box(MaterialTheme.colorScheme.secondaryContainer) {
    val context = LocalContext.current
    Text(stringResource(R.string.update_title, version), Modifier.semantics { heading() }, style = MaterialTheme.typography.titleLarge)
    if (update.busy) {
        Text(stringResource(R.string.update_busy))
        LinearProgressIndicator(Modifier.fillMaxWidth())
        return@Box
    }
    Text(stringResource(R.string.update_text))
    if (!allowed) Text(stringResource(R.string.update_allow))
    if (update.failed) Text(stringResource(R.string.update_failed), color = MaterialTheme.colorScheme.error)
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Button(onInstall) { Text(stringResource(if (update.failed) R.string.retry else R.string.update_now)) }
        if (update.failed) TextButton({
            context.go(Alerts.open("https://cabosolto.ocarroeletrico.com/" + if (Alerts.english(context)) "en/android/" else "android/"))
        }) { Text(stringResource(R.string.update_site)) }
        TextButton(onLater) { Text(stringResource(R.string.update_later)) }
    }
}

@Composable
private fun Problem(text: Int, onSettings: () -> Unit) = Box {
    Text(stringResource(text), color = MaterialTheme.colorScheme.error)
    FilledTonalButton(onSettings) { Text(stringResource(R.string.open_settings)) }
}

@Composable
private fun Recent(given: List<Given>, onClear: () -> Unit) = Column(Modifier.widthIn(max = 600.dp).fillMaxWidth()) {
    Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween, Alignment.CenterVertically) {
        Text(stringResource(R.string.recent), Modifier.semantics { heading() }, style = MaterialTheme.typography.titleLarge)
        if (given.isNotEmpty()) TextButton(onClear) { Text(stringResource(R.string.clear)) }
    }
    if (given.isEmpty()) Text(stringResource(R.string.recent_empty), color = MaterialTheme.colorScheme.onSurfaceVariant)
}

@Composable
private fun GivenCard(g: Given, now: Long) = Box {
    val context = LocalContext.current
    val links = remember(g.id) { linksFor(g.id, Alerts.english(context)) }
    Column(Modifier.fillMaxWidth().clickable(role = Role.Button) { context.go(Alerts.open(links.page)) }) {
        Text(g.name, style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.primary)
        Text(g.text)
        Text(ago(context, g.timeMs, now), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        SendButtons(g.id.takeIf { g.photo }, g.asks)
        FilledTonalButton({ context.go(Alerts.navigate(g.lat, g.lon, g.name)) }) { Text(stringResource(R.string.navigate)) }
    }
}

@Composable
private fun LookCard() = Section(R.string.look) {
    val activity = LocalActivity.current ?: return@Section
    var now by remember { mutableStateOf(Look.get(activity)) }
    SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
        Look.entries.forEachIndexed { i, look ->
            SegmentedButton(look == now, {
                if (look != now) {
                    now = look
                    Look.set(activity, look)
                    // From Android 12 the system does it, when it has to.
                    if (Build.VERSION.SDK_INT < 31) activity.recreate()
                }
            }, SegmentedButtonDefaults.itemShape(i, Look.entries.size)) {
                Text(stringResource(when (look) {
                    Look.System -> R.string.look_system
                    Look.Light -> R.string.look_light
                    Look.Dark -> R.string.look_dark
                }))
            }
        }
    }
}

@Composable
private fun LanguageCard() = Section(R.string.language) {
    val activity = LocalActivity.current ?: return@Section
    val now = Lang.get(activity)
    Column(Modifier.selectableGroup()) {
        Lang.entries.forEach { lang ->
            Row(
                Modifier.fillMaxWidth().heightIn(min = 48.dp).selectable(lang == now, role = Role.RadioButton) {
                    if (lang != now) {
                        Lang.set(activity, lang)
                        // From Android 13 the system does both.
                        if (Build.VERSION.SDK_INT < 33) {
                            Alerts.createChannels(activity.applicationContext)
                            activity.recreate()
                        }
                    }
                },
                Arrangement.spacedBy(12.dp), Alignment.CenterVertically,
            ) {
                RadioButton(lang == now, null)
                // Each language in its own words, for who can't read the other.
                Text(when (lang) {
                    Lang.System -> stringResource(R.string.language_system)
                    Lang.Portuguese -> "Português"
                    Lang.English -> "English"
                })
            }
        }
    }
}

private val REPEATS = listOf(1, 4, 12, 24, 72, 168, 720)
private const val NO_LIMIT = 31

@Composable
private fun SettingsCard(settings: Settings, change: ((Settings) -> Settings) -> Unit) = Section(R.string.settings) {
    val context = LocalContext.current
    val s = settings.alerts
    fun set(f: AlertSettings.() -> AlertSettings) = change { it.copy(alerts = it.alerts.f()) }

    Bar(R.string.lead, if (s.leadSeconds % 60 == 0 || s.leadSeconds < 60) duration(context, s.leadSeconds) else stringResource(R.string.seconds, s.leadSeconds),
        s.leadSeconds / 15, 1..12) { set { copy(leadSeconds = it * 15) } }
    Text(
        stringResource(R.string.lead_help, distance(context, s.leadSeconds * 50 / 3.6), distance(context, s.leadSeconds * 120 / 3.6)),
        style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
    Bar(R.string.per_hour, s.maxPerHour?.toString() ?: stringResource(R.string.no_limit), s.maxPerHour ?: NO_LIMIT, 1..NO_LIMIT) {
        set { copy(maxPerHour = it.takeIf { n -> n < NO_LIMIT }) }
    }
    val repeat = when {
        s.repeatHours < 24 -> pluralStringResource(R.plurals.repeat_hours, s.repeatHours, s.repeatHours)
        else -> pluralStringResource(R.plurals.repeat_days, s.repeatHours / 24, s.repeatHours / 24)
    }
    Bar(R.string.repeat, repeat, REPEATS.indexOf(s.repeatHours).coerceAtLeast(0), REPEATS.indices) { set { copy(repeatHours = REPEATS[it]) } }
    HorizontalDivider()
    Text(stringResource(R.string.what), Modifier.semantics { heading() }, style = MaterialTheme.typography.titleMedium)
    Toggle(R.string.filter_photos, s.photos) { set { copy(photos = it) } }
    Toggle(R.string.filter_questions, s.questions) { set { copy(questions = it) } }
    Toggle(R.string.filter_maybes, s.maybes) { set { copy(maybes = it) } }
}

@Composable
internal fun Bar(label: Int, shown: String, value: Int, range: IntRange, onChange: (Int) -> Unit) = Column {
    val name = stringResource(label)
    Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween) {
        Text(name, Modifier.weight(1f))
        Text(shown, style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.primary)
    }
    Slider(
        value.toFloat(), { onChange(it.roundToInt()) },
        Modifier.semantics { contentDescription = name; stateDescription = shown },
        valueRange = range.first.toFloat()..range.last.toFloat(),
    )
}

@Composable
internal fun Toggle(label: Int, on: Boolean, onChange: (Boolean) -> Unit) = Row(
    Modifier.fillMaxWidth().heightIn(min = 48.dp).toggleable(on, role = Role.Switch, onValueChange = onChange),
    Arrangement.SpaceBetween, Alignment.CenterVertically,
) {
    Text(stringResource(label), Modifier.weight(1f))
    Switch(on, null)
}
