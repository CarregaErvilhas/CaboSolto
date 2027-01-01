package com.ocarroeletrico.cabosolto

import android.graphics.Bitmap
import android.net.ConnectivityManager
import android.net.Uri
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.ocarroeletrico.core.Box
import com.ocarroeletrico.core.Draft
import com.ocarroeletrico.core.Found
import com.ocarroeletrico.core.Kind
import com.ocarroeletrico.core.PhotoMeta
import com.ocarroeletrico.core.Point
import com.ocarroeletrico.core.Previous
import com.ocarroeletrico.core.Refusal
import com.ocarroeletrico.core.Spot
import com.ocarroeletrico.core.Target
import com.ocarroeletrico.core.Zone
import com.ocarroeletrico.core.answerField
import com.ocarroeletrico.core.carrierFor
import com.ocarroeletrico.core.metaFor
import com.ocarroeletrico.core.missing
import com.ocarroeletrico.core.nearQuery
import com.ocarroeletrico.core.previousPlace
import com.ocarroeletrico.core.readFound
import com.ocarroeletrico.core.readLocation
import com.ocarroeletrico.core.readStation
import com.ocarroeletrico.core.refusal
import com.ocarroeletrico.core.suggest
import com.ocarroeletrico.core.textQuery
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.IOException
import java.net.URLEncoder

/** A photo on its way to olh'o'posto. [draft]: null until somebody looks at it. */
class Photo(val uri: Uri, val n: Int) {
    var draft by mutableStateOf<Draft?>(null)
    var meta by mutableStateOf(PhotoMeta())
    var thumb by mutableStateOf<Bitmap?>(null)
    var refusal by mutableStateOf<Refusal?>(null)
    /** Null until it is there. [Status.Published]: already on the site; otherwise a moderator sees it first. */
    var sent by mutableStateOf<Status?>(null)
    /** The larger file already there, and the areas it was made with: another try does not send it twice. */
    internal var large: Pair<List<Zone>, String>? = null
    /** The last try got no answer: the photo may be there all the same. */
    internal var unsure = false
    internal var side = 0
    /** Of the file the person looked at. */
    internal var print: String? = null

    enum class Status { Waiting, Published }

    val ready get() = sent == null && missing(draft) == null
}

/** A text of the app, with what goes in it. */
class Say(val text: Int, vararg val args: Any)

/** How a sending went: [sent] of [all], and how many of those are [published] already. Two are never the same one. */
class Done(val sent: Int, val all: Int, val published: Int)

/** [n] of [all] is going. [waiting]: the server takes 6 a minute. */
data class Going(val n: Int, val all: Int, val waiting: Boolean = false)

/**
 * The photos being sent, and everything done to each, as olh'o'posto's upload page keeps them. It
 * lives as long as the app, so leaving the screen loses nothing. Only for the main thread.
 */
class Sender(private val app: App) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    val photos = mutableStateListOf<Photo>()
    var open by mutableStateOf<Photo?>(null)
        private set
    var opening by mutableStateOf(false)
        private set
    /** The open photo as it will be sent, its areas hidden. */
    var shown by mutableStateOf<Bitmap?>(null)
        private set
    private var base: Bitmap? = null
    var searching by mutableStateOf(false)
        private set
    var facesSaid by mutableStateOf<Say?>(null)
        private set

    /** What was chosen before there is a photo: it goes to the first one. */
    private var next by mutableStateOf(Draft())
    private var last: Spot? = null
    /** The place of the photo before, when nothing says if it is this one's too. */
    var offer by mutableStateOf<Spot?>(null)
        private set

    var kind by mutableStateOf(Kind.Station)
        private set
    var found by mutableStateOf<List<Found>>(emptyList())
        private set
    var said by mutableStateOf<Say?>(null)
        private set
    var looking by mutableStateOf(false)
        private set
    private var lookup: Job? = null
    /** That one will set the place. */
    var choosing by mutableStateOf(false)
        private set
    private var opener: Job? = null
    private var painter: Job? = null
    private var finder: Job? = null
    /** The areas changed since [shown] was made. */
    private var stale = false
    /** What a switch between station and location replaced, to switch back. */
    private var switched: Draft? = null
    private var find: Find? = null

    var going by mutableStateOf<Going?>(null)
        private set
    var done by mutableStateOf<Done?>(null)
        private set

    /** Nothing on its way that would change what is sent: a place would be another one, a photo opening again may have been edited, and a search adds areas. */
    val settled: Boolean get() = !choosing && !opening && !searching

    val draft: Draft get() = open?.draft ?: next
    val left: Int get() = photos.count { it.sent == null }

    fun change(f: (Draft) -> Draft) {
        if (going != null) return
        val p = open
        if (p?.draft != null) p.draft = f(draft) else next = f(next)
    }

    // ---- The place ----

    private class Find(val query: String, val from: Point?, val near: Boolean, val here: Boolean = false)

    private fun look(chooses: Boolean = false, block: suspend () -> Unit) {
        lookup?.cancel()
        looking = true
        choosing = chooses
        lookup = scope.launch {
            try {
                block()
            } catch (e: CancellationException) {
                throw e
            } catch (_: IOException) {
                said = Say(R.string.place_failed)
            } catch (_: IllegalArgumentException) {
                said = Say(R.string.place_failed) // Not an answer this can read.
            }
            looking = false
            choosing = false
        }
    }

    private fun stop() {
        lookup?.cancel()
        looking = false
        choosing = false
    }

    private suspend fun list(f: Find, intro: Say? = null) {
        find = f
        val kind = kind
        said = intro ?: Say(R.string.place_searching)
        val rows = readFound(Api.get("${kind.path}?${f.query}") ?: """{"results":[]}""", kind, f.from)
        found = rows
        val station = kind == Kind.Station
        said = intro ?: Say(when {
            rows.isEmpty() && f.near -> if (station) R.string.stations_none_near else R.string.locations_none_near
            rows.isEmpty() -> if (station) R.string.stations_none else R.string.locations_none
            !f.near -> if (station) R.string.stations_found else R.string.locations_found
            f.here -> if (station) R.string.stations_near_you else R.string.locations_near_you
            else -> if (station) R.string.stations_near_photo else R.string.locations_near_photo
        })
    }

    fun search(text: String) {
        val q = text.trim()
        if (q.length < 2) {
            stop()
            said = Say(R.string.place_short)
        } else look { list(Find(textQuery(q), open?.meta?.at, near = false)) }
    }

    fun nearPhoto() {
        val at = open?.meta?.at ?: return
        look { list(Find(nearQuery(at), at, near = true)) }
    }

    /** Needs the location permission. About 100 m of it goes to olh'o'posto; the distances are worked out here. */
    fun nearMe() = look {
        said = Say(R.string.place_locating)
        val (fix, off) = locate(app)
        if (fix == null) said = Say(if (off) R.string.gps_off else R.string.place_no_fix)
        else Point(fix.lat, fix.lon).let { list(Find(nearQuery(it), it, near = true, here = true)) }
    }

    fun choose(f: Found) = look(chooses = true) { take(load(f.kind, f.id, f.nearest?.id)) }

    /** The whole location, or one part of it, from the place chosen. */
    fun chooseArea(id: String) {
        val near = draft.spot?.carrier
        look(chooses = true) { take(load(Kind.Location, id, near)) }
    }

    fun useOffered() { offer?.let(::take) }

    private suspend fun load(kind: Kind, id: String, near: String?): Spot? =
        Api.get("${kind.path}/${URLEncoder.encode(id, "UTF-8")}")?.let { if (kind == Kind.Station) readStation(it) else readLocation(it, near) }

    private fun take(spot: Spot?) {
        if (spot == null) {
            said = Say(R.string.place_gone)
            return
        }
        switched = null
        offer = null
        found = emptyList()
        said = null
        kind = spot.kind
        change { it.at(spot) }
    }

    /** Look for another place. This one stays until another is chosen. */
    fun clearPlace() {
        stop()
        change { it.at(null) }
        found = emptyList()
        said = null
    }

    /** From a station to the location it is in, and back, with nothing lost. */
    fun switchTo(to: Kind) {
        if (to == kind || going != null) return
        stop()
        val before = draft
        val back = switched
        val from = before.spot
        kind = to
        switched = null
        found = emptyList()
        said = null
        if (from == null) {
            if (back?.spot?.kind == to) change { it.at(back.spot).copy(category = back.category, socket = back.socket) }
            else find?.let { look { list(it) } }
            return
        }
        change { it.at(null) }
        switched = before
        when {
            back?.spot?.kind == to -> {
                change { it.at(back.spot).copy(category = back.category, socket = back.socket) }
                switched = before
            }
            to == Kind.Station -> {
                found = from.stations.map { Found(Kind.Station, it.id, null, it.operator.orEmpty(), hub = false, building = false, unconfirmed = false, at = from.at) }
                said = Say(R.string.place_of_location)
            }
            from.partOf != null -> look(chooses = true) {
                // It is still the station.
                fun stay() {
                    kind = from.kind
                    switched = null
                    change { it.at(from).copy(category = before.category, socket = before.socket) }
                }
                try {
                    val spot = load(Kind.Location, from.partOf!!.id, from.id)
                    take(spot)
                    if (spot != null) switched = before
                } catch (e: IOException) {
                    stay()
                    throw e
                } catch (e: IllegalArgumentException) {
                    stay()
                    throw e
                }
            }
            else -> look { list(Find(nearQuery(from.at), from.at, near = true), Say(R.string.place_alone, from.id)) }
        }
    }

    /** From an alert or the map: what is there keeps its place, and the next photo gets this one. */
    fun start(id: String) {
        if (going != null) return
        close()
        photos.removeAll { it.sent != null }
        done = null
        val to = if (id.startsWith("HUB-") || id.startsWith("EST-")) Kind.Location else Kind.Station
        next = Draft()
        kind = to
        look(chooses = true) { take(load(to, id, null)) }
    }

    // ---- The photos ----

    fun add(uris: List<Uri>) {
        if (going != null) return
        val n = photos.maxOfOrNull { it.n } ?: 0
        val new = uris.distinct().filter { u -> photos.none { it.uri == u } }.mapIndexed { i, u -> Photo(u, n + 1 + i) }
        photos += new
        done = null
        if (new.isNotEmpty() && (open == null || open?.sent != null || open?.draft == null && !opening)) show(new.first())
    }

    fun remove(photo: Photo) {
        if (going != null) return
        photos -= photo
        if (photo == open) {
            close()
            photos.firstOrNull { it.sent == null }?.let(::show)
        }
    }

    private fun close() {
        stop()
        opener?.cancel()
        painter?.cancel()
        finder?.cancel()
        opening = false
        searching = false
        open?.draft?.spot?.let { last = it }
        open = null
        base = null
        shown = null
        facesSaid = null
        offer = null
        switched = null
        find = null
        found = emptyList()
        said = null
    }

    fun show(photo: Photo) {
        if (going != null || photo == open && photo.draft != null) return
        // What was being looked for before there was a photo is for this one.
        val coming = if (open == null) lookup.takeIf { choosing } else null
        if (open != null) close()
        // What went wrong with a place before is not about this photo, which has one.
        else if (coming == null && next.spot != null) said = null
        open = photo
        opening = true
        opener = scope.launch {
            val o = try {
                val (o, thumb) = withContext(Dispatchers.Default) { PhotoFiles.open(app, photo.uri).let { it to PhotoFiles.thumb(it.image) } }
                photo.thumb = thumb
                o
            } catch (_: IOException) { null } catch (_: OutOfMemoryError) { null }
            opening = false
            if (o == null) {
                photo.refusal = Refusal.Unreadable
                return@launch
            }
            if (photo.refusal == Refusal.Unreadable) photo.refusal = null
            // Edited in the gallery since: what was blurred may no longer be where it was.
            if (photo.print != null && photo.print != o.print) {
                photo.draft = photo.draft?.copy(zones = emptyList(), searched = false, noPeople = false)
                photo.large = null
            }
            photo.print = o.print
            photo.meta = o.meta
            photo.side = o.side
            base = o.image
            shown = o.image
            if (photo.draft == null) {
                coming?.join()
                val before = previousPlace(last, o.meta.at)
                photo.draft = when {
                    next.spot != null -> next
                    before == Previous.Keep -> Draft().at(last)
                    else -> Draft()
                }
                next = Draft()
                if (photo.draft?.spot == null) {
                    offer = last.takeIf { before == Previous.Offer }
                    if (o.meta.at != null) nearPhoto()
                }
            } else if (photo.draft?.spot == null && o.meta.at != null) nearPhoto()
            photo.draft?.spot?.let { kind = it.kind }
            paint()
            if (photo.draft?.searched == false) findFaces()
        }
    }

    fun findFaces() {
        val photo = open ?: return
        val image = base ?: return
        searching = true
        facesSaid = Say(R.string.faces_searching)
        finder?.cancel()
        finder = scope.launch {
            // One that fails leaves the other alone.
            val faces = looked { FaceFinder(app).use { it.find(image) } }
            val plates = looked { PlateFinder(app).use { it.find(image) } }
            if (photo != open) return@launch
            searching = false
            photo.draft = draft.run {
                var all = zones
                if (faces != null) all = all.suggest(Target.Face, faces)
                if (plates != null) all = all.suggest(Target.Plate, plates)
                with(all)
            }.copy(searched = true)
            paint()
            // Without those already hidden under an area of the person's.
            val found = draft.zones.count { it.auto != null }
            facesSaid = when {
                faces == null && plates == null -> Say(R.string.search_failed)
                plates == null -> Say(R.string.plates_failed)
                faces == null -> Say(R.string.faces_failed)
                found == 0 -> Say(R.string.found_none)
                found == 1 -> Say(R.string.found_one)
                else -> Say(R.string.found_many, found)
            }
        }
    }

    private suspend fun looked(look: suspend () -> List<Box>): List<Box>? = try {
        withContext(Dispatchers.Default) { look() }
    } catch (e: CancellationException) {
        throw e
    } catch (_: Exception) { null } catch (_: LinkageError) { null } catch (_: OutOfMemoryError) { null } // LinkageError: no code for this phone's processor.

    fun zones(zones: List<Zone>) {
        change { it.with(zones) }
        paint()
    }

    private fun paint() {
        stale = true
        // One at a time: under a finger there is a new one on every frame, each with its own copy of the photo.
        if (painter?.isActive == true) return
        painter = scope.launch {
            while (stale) {
                stale = false
                val image = base ?: break
                val zones = draft.zones
                shown = withContext(Dispatchers.Default) { PhotoFiles.hide(image, zones) }
            }
        }
    }

    // ---- Sending ----

    fun send() {
        if (going != null || !settled) return
        val ready = photos.filter { it.ready }
        if (ready.isEmpty()) return
        scope.launch {
            var failed: Photo? = null
            try {
                for ((i, photo) in ready.withIndex()) {
                    going = Going(i + 1, ready.size)
                    photo.refusal = null
                    var token = app.account.token()
                    var why = trySending(photo, token)
                    // Signed in again meanwhile, to answer a question: the token it went with was revoked.
                    if (why == Refusal.SignIn) app.account.token()?.takeIf { it != token }?.let { token = it; why = trySending(photo, it) }
                    photo.refusal = why
                    if (why == null) continue
                    if (failed == null) failed = photo
                    if (why == Refusal.SignIn) app.account.expired(token)
                    if (why.stops) break
                }
            } finally {
                going = null
            }
            done = Done(ready.count { it.sent != null }, ready.size, ready.count { it.sent == Photo.Status.Published })
            // To what is left to do, if there is anything.
            (failed ?: photos.firstOrNull { it.sent == null }).let { if (it == null) close() else show(it) }
        }
    }

    /** Waits for the next minute when the server says so, a few times. */
    private suspend fun patiently(ask: suspend () -> Api.Answer): Api.Answer {
        repeat(WAITS) {
            val a = ask()
            if (refusal(a.status, answerField(a.body, "error")) != Refusal.TooFast || a.ok) return a
            going = going?.copy(waiting = true)
            delay(60_000)
            going = going?.copy(waiting = false)
        }
        return ask()
    }

    private suspend fun trySending(photo: Photo, token: String?): Refusal? =
        if (token == null) Refusal.SignIn
        else try { sendOne(photo, token) } catch (_: IOException) { Refusal.NotMade } catch (_: OutOfMemoryError) { Refusal.NotMade }

    /** Null when it is there. */
    private suspend fun sendOne(photo: Photo, token: String): Refusal? {
        val draft = photo.draft!!
        val spot = draft.spot!!
        val at = photo.meta.at
        val carrier = if (spot.kind == Kind.Location && at != null) {
            // The server compares the two. Without an answer, the one the location has.
            val near = try { Api.get("stations?${nearQuery(at, 50)}")?.let { readFound(it, Kind.Station, at) } } catch (_: IOException) { null } catch (_: IllegalArgumentException) { null }
            carrierFor(spot, near.orEmpty())
        } else spot.carrier

        val opened = base.takeIf { photo == open } // Not while it is still opening.
        val (files, large) = withContext(Dispatchers.Default) {
            val image = opened ?: PhotoFiles.open(app, photo.uri).also { if (it.print != photo.print) throw IOException("changed") }.image
            // Given back at once: the larger file needs the memory.
            try {
                val hidden = PhotoFiles.hide(image, draft.zones)
                val sizes = try { PhotoFiles.sizes(hidden) } finally { hidden.recycle() }
                sizes to if (photo.side <= PhotoFiles.FULL || savingData() || photo.large?.first == draft.zones) null
                else PhotoFiles.large(app, photo.uri, photo.print!!, image, draft.zones)
            } finally {
                if (image !== opened) image.recycle()
            }
        }
        if (photo.large?.first != draft.zones) photo.large = null
        if (large != null) {
            val a = try { patiently { Api.sendLarge(token, large) } } catch (_: IOException) { null }
            if (a != null && refusal(a.status, answerField(a.body, "error")) in setOf(Refusal.TooFast, Refusal.SignIn) && !a.ok) return refusal(a.status, answerField(a.body, "error"))
            // For any other reason, the photo goes without it.
            if (a?.ok == true) photo.large = answerField(a.body, "large")?.let { draft.zones to it }
        }

        val a = try {
            patiently { Api.sendPhoto(token, files, metaFor(draft, photo.meta, true, carrier, photo.large?.second)) }
        } catch (_: IOException) {
            photo.unsure = true
            return Refusal.Failed
        }
        val code = answerField(a.body, "error")
        if (a.ok || code == "duplicate" && photo.unsure) {
            photo.sent = if (answerField(a.body, "status") == "published") Photo.Status.Published else Photo.Status.Waiting
            photo.large = null
            return null
        }
        if (code == "bad_large") photo.large = null
        return refusal(a.status, code)
    }

    private fun savingData() =
        app.getSystemService(ConnectivityManager::class.java).restrictBackgroundStatus == ConnectivityManager.RESTRICT_BACKGROUND_STATUS_ENABLED

    /** Another photo of the place the last one went to. */
    fun again() {
        photos.removeAll { it.sent != null }
        done = null
        last?.let(::take)
    }

    private companion object { const val WAITS = 3 }
}
