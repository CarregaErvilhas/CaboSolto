package com.ocarroeletrico.cabosolto

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.provider.MediaStore
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.LocalActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts.PickMultipleVisualMedia
import androidx.activity.result.contract.ActivityResultContracts.PickVisualMedia.ImageOnly
import androidx.activity.result.contract.ActivityResultContracts.RequestMultiplePermissions
import androidx.compose.foundation.Image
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
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import androidx.core.net.toUri
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.ocarroeletrico.core.Category
import com.ocarroeletrico.core.Found
import com.ocarroeletrico.core.Kind
import com.ocarroeletrico.core.Need
import com.ocarroeletrico.core.Part
import com.ocarroeletrico.core.Refusal
import com.ocarroeletrico.core.Shot
import com.ocarroeletrico.core.Socket
import com.ocarroeletrico.core.Spot
import com.ocarroeletrico.core.linksFor
import com.ocarroeletrico.core.missing
import com.ocarroeletrico.core.tooFar
import java.text.NumberFormat
import java.util.Locale

/** Sending photos to olh'o'posto: the place, the photos, what each shows, what to blur, and off they go. */
class SendActivity : ComponentActivity() {
    override fun attachBaseContext(base: Context) = super.attachBaseContext(Look.wrap(Lang.wrap(base)))

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        if (savedInstanceState == null) from(intent)
        setContent { CaboSoltoTheme { Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) { Send(app) } } }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        from(intent)
    }

    private fun from(intent: Intent) {
        intent.data?.takeIf { it.scheme == "cabosolto" }?.lastPathSegment?.let(app.sender::start)
    }

    companion object {
        /** With [place], it comes chosen. In the address, so that each alert's button keeps its own. */
        fun intent(context: Context, place: String? = null): Intent = Intent(context, SendActivity::class.java)
            .setData(place?.let { "cabosolto://send/${Uri.encode(it)}".toUri() })
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP)
    }
}

/**
 * Android's own picker, asked to say where the photos were taken. It asks the person, and the app
 * needs no access to the gallery. An Android that doesn't know the question hands the photos
 * without the position, and the person finds the place.
 */
private object PickPhotos : androidx.activity.result.contract.ActivityResultContract<Unit, List<Uri>>() {
    private val picker = PickMultipleVisualMedia(50)

    @SuppressLint("InlinedApi")
    override fun createIntent(context: Context, input: Unit): Intent =
        picker.createIntent(context, PickVisualMediaRequest(ImageOnly)).putExtra(MediaStore.EXTRA_REQUEST_LOCATION_METADATA_ACCESS, true)

    override fun parseResult(resultCode: Int, intent: Intent?): List<Uri> = picker.parseResult(resultCode, intent)
}

@Composable
private fun Send(app: App) {
    val s = app.sender
    val person by app.account.state.collectAsStateWithLifecycle()
    val insets = WindowInsets.safeDrawing.asPaddingValues()
    val list = rememberLazyListState()
    val going = s.going
    val activity = LocalActivity.current
    // A long list outlives the screen's own timeout.
    DisposableEffect(going != null) {
        if (going != null) activity?.window?.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        onDispose { activity?.window?.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON) }
    }
    // How it went is at the top.
    LaunchedEffect(s.done) { if (s.done != null) list.animateScrollToItem(0) }

    LazyColumn(
        Modifier.fillMaxSize().imePadding(), list,
        contentPadding = PaddingValues(16.dp, insets.calculateTopPadding() + 4.dp, 16.dp, insets.calculateBottomPadding() + 24.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp), horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        item {
            Column(Modifier.widthIn(max = 600.dp).fillMaxWidth()) {
                TextButton({
                    // Opened from an alert, there is nothing behind it.
                    if (activity?.isTaskRoot == true) activity.startActivity(Intent(activity, MainActivity::class.java))
                    activity?.finish()
                }) {
                    Icon(painterResource(R.drawable.ic_back), null, Modifier.padding(end = 6.dp).size(20.dp))
                    Text(stringResource(R.string.back))
                }
                Text(stringResource(R.string.send_photos), Modifier.semantics { heading() }, style = MaterialTheme.typography.headlineMedium)
            }
        }
        if (person.name == null) item { SignInCard(app, person, s.left) }
        else {
            // Signed in again, "sign in" has nothing left to say.
            s.done?.takeIf { s.photos.none { p -> p.refusal == Refusal.SignIn } }?.let { item { DoneCard(s, it) } }
            item { PlaceCard(s, enabled = going == null) }
            item { PhotosCard(s, enabled = going == null) }
            val photo = s.open
            if (photo != null && photo.draft != null && photo.sent == null && going == null) {
                item { ShowsCard(s) }
                item { BlurCard(s, photo) }
            }
            if (s.left > 0) item { SendCard(s) }
            item { AccountCard(app, person) }
        }
    }
}

@Composable
private fun Muted(text: String, modifier: Modifier = Modifier) =
    Text(text, modifier, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)

@Composable
private fun Said(say: Say?) { if (say != null) Text(stringResource(say.text, *say.args), Modifier.semantics { liveRegion = LiveRegionMode.Polite }) }

@Composable
private fun Link(text: Int, url: String) {
    val context = LocalContext.current
    TextButton({ context.go(Alerts.open(url)) }) { Text(stringResource(text)) }
}

private fun site(english: Boolean, pt: String, en: String) = Api.site + if (english) "/en/$en" else "/$pt"

// ---- Who sends ----

@Composable
private fun SignInCard(app: App, person: Person, left: Int) = Section(R.string.sign_in_title) {
    val context = LocalContext.current
    val english = Alerts.english(context)
    Text(stringResource(R.string.sign_in_text))
    Muted(stringResource(R.string.sign_in_kept))
    if (left > 0) Muted(stringResource(R.string.sign_in_photos_wait))
    person.note?.let { Text(stringResource(it), Modifier.semantics { liveRegion = LiveRegionMode.Polite }, color = MaterialTheme.colorScheme.error) }
    if (person.busy) LinearProgressIndicator(Modifier.fillMaxWidth())
    else Button({ app.account.signIn(context) }, Modifier.fillMaxWidth().heightIn(min = 56.dp)) { Text(stringResource(R.string.sign_in), style = MaterialTheme.typography.titleMedium) }
    FlowRow {
        Link(R.string.privacy, site(english, "privacidade", "privacy"))
        Link(R.string.terms, site(english, "condicoes", "terms"))
    }
}

@Composable
private fun AccountCard(app: App, person: Person) = Section(R.string.account) {
    val english = Alerts.english(LocalContext.current)
    Text(stringResource(R.string.signed_in, person.name.orEmpty()))
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        FilledTonalButton(app.account::signOut, enabled = app.sender.going == null) { Text(stringResource(R.string.sign_out)) }
        Link(R.string.my_photos, site(english, "conta/envios", "account/uploads"))
        Link(R.string.help, site(english, "ajuda", "help"))
        Link(R.string.privacy, site(english, "privacidade", "privacy"))
    }
}

@Composable
private fun DoneCard(s: Sender, done: Done) = Box(MaterialTheme.colorScheme.primaryContainer) {
    val sent = done.sent
    val all = done.all
    val published = done.published
    Column(Modifier.semantics(mergeDescendants = true) { liveRegion = LiveRegionMode.Polite }) {
        Text(
            if (sent == all) pluralStringResource(R.plurals.sent, sent, sent) else stringResource(R.string.sent_some, sent, all),
            Modifier.semantics { heading() }, style = MaterialTheme.typography.titleLarge,
        )
        if (sent > 0) Text(when (published) {
            sent -> stringResource(R.string.sent_published)
            0 -> stringResource(R.string.sent_waiting)
            else -> stringResource(R.string.sent_mixed, published, sent - published)
        })
        if (sent < all) s.photos.firstOrNull { it.sent == null && it.refusal != null }?.let { p ->
            Text("${stringResource(R.string.photo_n, p.n)}: ${stringResource(reason(p.refusal!!))}", color = MaterialTheme.colorScheme.error)
        }
    }
    if (s.left == 0) FilledTonalButton(s::again) { Text(stringResource(R.string.send_again)) }
}

private fun reason(r: Refusal) = when (r) {
    Refusal.Closed -> R.string.refused_closed
    Refusal.SignIn -> R.string.sign_in_ended
    Refusal.DailyLimit -> R.string.refused_daily
    Refusal.TooFast -> R.string.refused_fast
    Refusal.Unavailable -> R.string.refused_unavailable
    Refusal.Failed -> R.string.refused_failed
    Refusal.Duplicate -> R.string.refused_duplicate
    Refusal.BadTarget -> R.string.refused_target
    Refusal.Other -> R.string.refused_other
    Refusal.Unreadable -> R.string.refused_unreadable
    Refusal.NotMade -> R.string.refused_not_made
}

// ---- 1. The place ----

@Composable
private fun PlaceCard(s: Sender, enabled: Boolean) = Section(R.string.step_place) {
    val context = LocalContext.current
    val photo = s.open
    if (s.photos.size > 1 && photo != null) Muted(stringResource(R.string.place_for, photo.n))
    SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
        Kind.entries.forEachIndexed { i, kind ->
            SegmentedButton(kind == s.kind, { s.switchTo(kind) }, SegmentedButtonDefaults.itemShape(i, Kind.entries.size), enabled = enabled) {
                Text(stringResource(if (kind == Kind.Station) R.string.kind_station else R.string.kind_location))
            }
        }
    }
    Muted(stringResource(if (s.kind == Kind.Station) R.string.kind_station_help else R.string.kind_location_help))
    val spot = s.draft.spot
    if (spot != null) {
        HorizontalDivider()
        SpotDetails(s, spot, enabled)
        tooFar(spot, photo?.meta?.at)?.let { d ->
            Text(stringResource(R.string.place_far, distance(context, d)), Modifier.semantics { liveRegion = LiveRegionMode.Polite }, color = MaterialTheme.colorScheme.error)
        }
        if (photo != null && photo.meta.gpsLeftOut) Muted(stringResource(R.string.gps_left_out_placed))
        if (s.looking) LinearProgressIndicator(Modifier.fillMaxWidth())
        Said(s.said)
        FilledTonalButton(s::clearPlace, enabled = enabled) { Text(stringResource(R.string.place_change)) }
    } else Finder(s, photo, enabled)
}

@Composable
private fun ColumnScope.Finder(s: Sender, photo: Photo?, enabled: Boolean) {
    var text by rememberSaveable { mutableStateOf("") }
    val focus = LocalFocusManager.current
    val ask = rememberLauncherForActivityResult(RequestMultiplePermissions()) { if (it.values.any { yes -> yes }) s.nearMe() }
    if (photo?.draft != null && photo.meta.at == null) Muted(stringResource(if (photo.meta.gpsLeftOut) R.string.gps_left_out else R.string.gps_none))
    s.offer?.let { o ->
        FilledTonalButton(s::useOffered, enabled = enabled) { Text(stringResource(R.string.place_previous, listOfNotNull(o.id, o.name).joinToString(" · "))) }
    }
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Button({ ask.launch(arrayOf(Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION)) }, enabled = enabled) { Text(stringResource(R.string.near_me)) }
        if (photo?.meta?.at != null) FilledTonalButton(s::nearPhoto, enabled = enabled) { Text(stringResource(R.string.near_photo)) }
    }
    Muted(stringResource(R.string.near_me_help))
    fun search() { focus.clearFocus(); s.search(text) }
    OutlinedTextField(
        text, { text = it }, Modifier.fillMaxWidth(), enabled = enabled, singleLine = true,
        label = { Text(stringResource(if (s.kind == Kind.Station) R.string.find_station else R.string.find_location)) },
        supportingText = { Text(stringResource(if (s.kind == Kind.Station) R.string.find_station_help else R.string.find_location_help)) },
        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search), keyboardActions = KeyboardActions { search() },
    )
    FilledTonalButton(::search, enabled = enabled) { Text(stringResource(R.string.find)) }
    if (s.looking) LinearProgressIndicator(Modifier.fillMaxWidth())
    Said(s.said)
    Column { s.found.forEach { FoundRow(it, enabled) { s.choose(it) } } }
    if (s.kind == Kind.Station) {
        val english = Alerts.english(LocalContext.current)
        Link(R.string.add_station, site(english, "postos/adicionar", "stations/add"))
    }
}

@Composable
private fun FoundRow(f: Found, enabled: Boolean, onChoose: () -> Unit) {
    val context = LocalContext.current
    TextButton(onChoose, Modifier.fillMaxWidth(), enabled, shape = RoundedCornerShape(12.dp), contentPadding = PaddingValues(8.dp)) {
        Column(Modifier.weight(1f)) {
            Text(if (f.kind == Kind.Station) f.id else f.name ?: f.id, style = MaterialTheme.typography.titleMedium)
            if (f.kind == Kind.Location) Muted(stringResource(if (f.hub) R.string.level_hub else R.string.level_area))
            if (f.detail.isNotEmpty()) Muted(f.detail)
            if (f.building) Muted(stringResource(R.string.building))
            if (f.unconfirmed) Muted(stringResource(R.string.maybe))
        }
        f.metres?.let { Text(steps(context, it), Modifier.padding(start = 12.dp)) }
    }
}

@Composable
private fun SpotDetails(s: Sender, spot: Spot, enabled: Boolean) {
    val context = LocalContext.current
    val station = spot.kind == Kind.Station
    Column(Modifier.semantics(mergeDescendants = true) { }) {
        Muted(stringResource(if (station) R.string.kind_station else if (spot.hub) R.string.level_hub else R.string.level_area))
        Text(if (station) spot.id else spot.name ?: spot.id, style = MaterialTheme.typography.titleLarge, color = MaterialTheme.colorScheme.primary)
        listOfNotNull(
            if (station) spot.name else spot.floor?.let { stringResource(R.string.floor, it) }, spot.operator, spot.municipality,
        ).joinToString(" · ").takeIf { it.isNotEmpty() }?.let { Muted(it) }
        spot.partOf?.let { Muted(stringResource(R.string.part_of, it.name ?: it.id)) }
    }
    // What is there already, to see what is missing.
    val shots = spot.shots.size
    Text(if (shots == 0) stringResource(R.string.shots_none) else pluralStringResource(R.plurals.shots, shots, shots))
    if (shots > 0) FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) { spot.shots.take(4).forEach { ShotImage(it) } }
    // Each by itself comes in step 3, when the photo is of one.
    if (station && spot.sockets.isNotEmpty()) Muted(pluralStringResource(R.plurals.sockets_here, spot.sockets.size, spot.sockets.size, spot.sockets.count { !it.photo }))
    if (!station) {
        Muted(pluralStringResource(R.plurals.stations_here, spot.stations.size, spot.stations.size, spot.stations.count { !it.photo }))
        spot.partOf?.let { TextButton({ s.chooseArea(it.id) }, enabled = enabled) { Text(stringResource(R.string.use_whole, it.name ?: it.id)) } }
        spot.areas.forEach { a ->
            TextButton({ s.chooseArea(a.id) }, enabled = enabled) {
                Text(stringResource(R.string.use_area, listOfNotNull(a.name ?: a.id, a.floor?.let { stringResource(R.string.floor, it) }).joinToString(", ")))
            }
        }
    }
    TextButton({ context.go(Alerts.open(linksFor(spot.id, Alerts.english(context)).page)) }) { Text(stringResource(if (station) R.string.open_station else R.string.open_location)) }
}

@Composable
private fun socket(k: Socket): String {
    val number = NumberFormat.getInstance(Locale.forLanguageTag(stringResource(R.string.lang)))
    val plug = when (k.connector) { "T2" -> stringResource(R.string.plug_type_2); "CHADEMO" -> "CHAdeMO"; "domesticF" -> "Schuko"; "iec60309x2single16" -> "CEE 16 A"; "domesticG" -> "BS 1363"; else -> k.connector }
    return listOfNotNull(stringResource(R.string.socket, k.n), plug, k.kw?.let { "${number.format(it)} kW" }).joinToString(" · ")
}

@Composable
private fun ShotImage(shot: Shot) {
    val image by produceState<android.graphics.Bitmap?>(null, shot.thumb) { value = Api.image(shot.thumb) }
    val name = stringResource(if (shot.main) R.string.shot_main else R.string.shot_other)
    val modifier = Modifier.size(72.dp).clip(RoundedCornerShape(8.dp))
    image?.let { Image(it.asImageBitmap(), name, modifier, contentScale = ContentScale.Crop) }
        ?: Surface(modifier.semantics { contentDescription = name }, color = MaterialTheme.colorScheme.surfaceVariant) { }
}

// ---- 2. The photos ----

@Composable
private fun PhotosCard(s: Sender, enabled: Boolean) = Section(R.string.step_photos) {
    val pick = rememberLauncherForActivityResult(PickPhotos) { s.add(it) }
    Text(stringResource(R.string.photos_help))
    Muted(stringResource(R.string.photos_location))
    val choose = { pick.launch(Unit) }
    if (s.photos.isEmpty()) Button(choose, Modifier.fillMaxWidth().heightIn(min = 56.dp), enabled) { Text(stringResource(R.string.photos_choose), style = MaterialTheme.typography.titleMedium) }
    else FilledTonalButton(choose, enabled = enabled) { Text(stringResource(R.string.photos_more)) }
    if (s.opening) LinearProgressIndicator(Modifier.fillMaxWidth())
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) { s.photos.forEach { PhotoRow(s, it, enabled) } }
}

@Composable
private fun PhotoRow(s: Sender, p: Photo, enabled: Boolean) {
    val open = p == s.open
    val need = missing(p.draft)
    val status = when {
        p.sent == Photo.Status.Published -> R.string.state_published
        p.sent != null -> R.string.state_waiting
        p.refusal == Refusal.Unreadable -> R.string.refused_unreadable
        need == Need.Open -> R.string.need_open
        need == Need.Place -> R.string.need_place
        need == Need.Category -> R.string.need_category
        need == Need.Socket -> R.string.need_socket
        need == Need.Faces -> if (open) R.string.faces_searching else R.string.need_open
        need == Need.Privacy -> R.string.need_privacy
        p.refusal != null -> R.string.state_not_sent
        else -> R.string.state_ready
    }
    val bad = p.sent == null && (need != null || p.refusal != null)
    Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(8.dp), Alignment.CenterVertically) {
        Row(
            Modifier.weight(1f).clip(RoundedCornerShape(12.dp)).selectable(open, enabled && p.sent == null, Role.Tab) { s.show(p) },
            Arrangement.spacedBy(12.dp), Alignment.CenterVertically,
        ) {
            val shape = Modifier.size(64.dp).clip(RoundedCornerShape(8.dp))
            p.thumb?.let { Image(it.asImageBitmap(), null, shape, contentScale = ContentScale.Crop) } ?: Surface(shape, color = MaterialTheme.colorScheme.surfaceVariant) { }
            Column {
                Text(stringResource(if (open) R.string.photo_n_open else R.string.photo_n, p.n), style = MaterialTheme.typography.titleMedium)
                p.draft?.spot?.let { d -> Muted(listOfNotNull(if (d.kind == Kind.Station) d.id else d.name ?: d.id, what(p)?.let { stringResource(it) }).joinToString(" · ")) }
                Text(stringResource(status), style = MaterialTheme.typography.bodyMedium, color = if (bad) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary)
            }
        }
        if (p.sent == null) {
            val remove = stringResource(R.string.photo_remove_n, p.n)
            TextButton({ s.remove(p) }, Modifier.semantics { contentDescription = remove }, enabled) { Text(stringResource(R.string.photo_remove)) }
        }
    }
}

private fun what(p: Photo) = when (p.draft?.category) {
    null -> null
    Category.Station -> R.string.category_station
    Category.Socket -> R.string.category_socket
    Category.Plate -> R.string.category_plate
    Category.Location -> part(p.draft!!.part).first
}

// ---- 3. What it shows ----

private fun part(p: Part) = when (p) {
    Part.Overview -> R.string.part_overview to R.string.part_overview_help
    Part.Entrance -> R.string.part_entrance to R.string.part_entrance_help
    Part.Signs -> R.string.part_signs to R.string.part_signs_help
}

@Composable
private fun Choice(title: String, detail: String?, chosen: Boolean, onChoose: () -> Unit) = Row(
    Modifier.fillMaxWidth().heightIn(min = 48.dp).selectable(chosen, role = Role.RadioButton, onClick = onChoose).padding(vertical = 6.dp), Arrangement.spacedBy(12.dp), Alignment.CenterVertically,
) {
    RadioButton(chosen, null)
    Column(Modifier.weight(1f)) {
        Text(title, style = MaterialTheme.typography.titleMedium)
        detail?.let { Muted(it) }
    }
}

@Composable
private fun ShowsCard(s: Sender) = Section(R.string.step_shows) {
    val d = s.draft
    if (s.kind == Kind.Location) {
        Column(Modifier.selectableGroup()) {
            Part.entries.forEach { p -> part(p).let { (name, help) -> Choice(stringResource(name), stringResource(help), d.part == p) { s.change { it.copy(part = p) } } } }
        }
        return@Section
    }
    Column(Modifier.selectableGroup()) {
        for ((c, name, help) in listOf(
            Triple(Category.Station, R.string.category_station, R.string.category_station_help),
            Triple(Category.Socket, R.string.category_socket, R.string.category_socket_help),
            Triple(Category.Plate, R.string.category_plate, R.string.category_plate_help),
        )) Choice(stringResource(name), stringResource(help), d.category == c) { s.change { it.copy(category = c) } }
    }
    val spot = d.spot
    if (d.category == Category.Socket && spot != null) {
        HorizontalDivider()
        val sockets = spot.sockets.filter { it.code != null }
        if (sockets.isEmpty()) Text(stringResource(R.string.sockets_none), color = MaterialTheme.colorScheme.error)
        else {
            Text(stringResource(R.string.sockets), Modifier.semantics { heading() }, style = MaterialTheme.typography.titleMedium)
            Muted(stringResource(R.string.sockets_help))
            Column(Modifier.selectableGroup()) {
                sockets.forEach { k ->
                    Choice(socket(k), listOfNotNull(k.evse, stringResource(if (k.photo) R.string.has_photo else R.string.wants_photo)).joinToString(" · "), d.socket == k.code) { s.change { it.copy(socket = k.code) } }
                }
            }
        }
    }
}

// ---- 4. What to blur ----

@Composable
private fun Check(text: String, on: Boolean, enabled: Boolean = true, onChange: (Boolean) -> Unit) = Row(
    Modifier.fillMaxWidth().heightIn(min = 48.dp).toggleable(on, enabled = enabled, role = Role.Checkbox, onValueChange = onChange), Arrangement.spacedBy(12.dp), Alignment.CenterVertically,
) {
    Checkbox(on, null, enabled = enabled)
    Text(text, Modifier.weight(1f))
}

@Composable
private fun BlurCard(s: Sender, photo: Photo) = Section(R.string.step_blur) {
    val d = s.draft
    Text(stringResource(R.string.blur_help))
    if (s.searching) LinearProgressIndicator(Modifier.fillMaxWidth())
    Said(s.facesSaid)
    // Each photo starts whole: two of the same camera have the same size.
    key(photo) { s.shown?.let { ZoneEditor(it, d.zones, s::zones) } }
    if (!s.searching) TextButton(s::findFaces) { Text(stringResource(R.string.faces_find)) }
    HorizontalDivider()
    Check(stringResource(R.string.no_people), d.noPeople, enabled = d.searched && photo.draft != null) { on -> s.change { it.copy(noPeople = on) } }
}

// ---- 5. Off they go ----

@Composable
private fun SendCard(s: Sender) = Section(R.string.step_send) {
    // Said about these photos: another try, or other photos, ask again.
    var licence by remember(s.done, s.photos.toList()) { mutableStateOf(false) }
    val going = s.going
    if (going != null) {
        Column(Modifier.semantics { liveRegion = LiveRegionMode.Polite }, Arrangement.spacedBy(10.dp)) {
            Text(stringResource(if (going.waiting) R.string.going_waiting else R.string.going, going.n, going.all))
            Muted(stringResource(R.string.going_keep))
        }
        LinearProgressIndicator(Modifier.fillMaxWidth())
        return@Section
    }
    val english = Alerts.english(LocalContext.current)
    val ready = s.photos.count { it.ready }
    Muted(stringResource(R.string.send_exif))
    Check(stringResource(R.string.licence), licence) { licence = it }
    Link(R.string.terms, site(english, "condicoes", "terms"))
    Button({ s.send() }, Modifier.fillMaxWidth().heightIn(min = 56.dp), licence && ready > 0 && s.settled) {
        Text(if (ready == 0) stringResource(R.string.send) else pluralStringResource(R.plurals.send_ready, ready, ready), style = MaterialTheme.typography.titleMedium)
    }
    if (ready < s.left) Muted(stringResource(R.string.send_rest, ready, s.left))
    else if (!licence) Muted(stringResource(R.string.licence_first))
}
