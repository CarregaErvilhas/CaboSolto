package com.ocarroeletrico.core

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import java.net.URLDecoder
import java.net.URLEncoder
import kotlin.math.abs

// Where a trip starts, when it is written: readPoint() in volta-ui.js and site/nominatim.js, tested
// on the same fixture. Coordinates, and links that have them, are read on the phone. Only a name or
// an address goes to OpenStreetMap's Nominatim, and as its usage policy asks: when the person
// presses the button, at most one a second, in Portugal.

/** What to do with what was typed. */
sealed interface Typed {
    data class At(val point: Point) : Typed
    /** Only OpenStreetMap knows: [query] may be sent. */
    data class Ask(val query: String) : Typed
    /** Nothing that can be looked for. */
    data object Nothing : Typed
}

// JavaScript's \s has the spaces that don't break, and Android's \d has every script's digits.
private const val S = "[\\s\\u00a0\\u2009\\u202f]"
private const val D = "[0-9]"
private const val DECIMAL = "([+-]?$D{1,3}[.]$D+)"
private const val EITHER = "([+-]?$D{1,3}(?:\\.$D+)?)"
private val IN_LINK = listOf(
    Regex("!3d$DECIMAL!4d$DECIMAL"),
    Regex("[@=/]$DECIMAL,$S*\\+?$DECIMAL"),
    // Whole degrees only where they can't be anything else.
    Regex("(?:@|[?&](?:q|query|ll|origin|destination|saddr|daddr)=)$EITHER,$S*\\+?(-?$D{1,3}(?:\\.$D+)?)(?=$|[&,#])"),
)
private val PAIRS = listOf(
    Regex("$EITHER$S*[,; ]$S*$EITHER"),
    Regex("([+-]?$D{1,3},$D+)$S*[; ]$S*([+-]?$D{1,3},$D+)"),
)
private val LINK = Regex("https?://.*", setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL))
// Never an address, even when it is no whole link.
private val LINK_START = Regex("https?:.*", setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL))

private const val NUMBER = "[+-]?$D{1,3}(?:[.,]$D+)?"
private const val SIDE = "[NSEWO]"
private const val BETWEEN = "(?:$S*[,;/]$S*|$S+)"
private val DIRECTIONAL = Regex("$S*(?:($SIDE)$S*)?($NUMBER)$S*°?$S*($SIDE)?$BETWEEN(?:($SIDE)$S*)?($NUMBER)$S*°?$S*($SIDE)?$S*", RegexOption.IGNORE_CASE)
private const val DMS = "(?:$SIDE$S*)?[+-]?$D{1,3}$S*°$S*$D{1,2}(?:[.,]$D+)?$S*(?:['′’]$S*(?:$D{1,2}(?:[.,]$D+)?$S*(?:[\"″”]|''))?)?$S*(?:$SIDE)?"
private val DMS_PAIR = Regex("$S*$DMS$BETWEEN$DMS$S*", RegexOption.IGNORE_CASE)

fun readStart(text: String): Typed {
    val s = text.trim()
    (readPoint(s) ?: if (LINK.matches(s)) null else readDirectional(s))?.let { return Typed.At(it) }
    val asks = s.any(Char::isLetter) && !LINK_START.matches(s) && !DIRECTIONAL.matches(s) && !DMS_PAIR.matches(s)
    return if (asks) Typed.Ask(s) else Typed.Nothing
}

/** "41.157, -8.579", "41,157 -8,579", or a Google Maps link that has them. */
private fun readPoint(s: String): Point? {
    val found = if (LINK.matches(s)) {
        val link = try { URLDecoder.decode(s.replace("+", "%2B"), "UTF-8") } catch (_: IllegalArgumentException) { return null }
        IN_LINK.firstNotNullOfOrNull { it.find(link) }
    } else PAIRS.firstNotNullOfOrNull { it.matchEntire(s) }
    val (lat, lon) = found?.destructured?.toList()?.map { it.replace(',', '.').toDouble() } ?: return null
    return Point(lat, lon).takeIf { abs(lat) <= 90 && abs(lon) <= 180 }
}

/** "38.72N, 9.14W" or "38.72° N 9.14° W". */
private fun readDirectional(s: String): Point? {
    val (pre1, n1, post1, pre2, n2, post2) = DIRECTIONAL.matchEntire(s)?.destructured ?: return null
    fun side(pre: String, n: String, post: String): Pair<Boolean, Double>? {
        if (pre.isNotEmpty() && post.isNotEmpty() && !pre.equals(post, ignoreCase = true)) return null
        val to = pre.ifEmpty { post }.uppercase().firstOrNull() ?: return null
        val value = abs(n.replace(',', '.').toDouble())
        return (to == 'N' || to == 'S') to if (to in "SWO") -value else value
    }
    val sides = listOf(side(pre1, n1, post1) ?: return null, side(pre2, n2, post2) ?: return null)
    val lat = sides.firstOrNull { it.first }?.second ?: return null
    val lon = sides.firstOrNull { !it.first }?.second ?: return null
    return Point(lat, lon).takeIf { abs(lat) <= 90 && abs(lon) <= 180 }
}

const val NOMINATIM = "https://nominatim.openstreetmap.org"
/** Between two requests. */
const val NOMINATIM_GAP_MS = 1_100L

fun nominatimQuery(query: String, english: Boolean) =
    "$NOMINATIM/search?format=jsonv2&limit=1&countrycodes=pt&accept-language=${if (english) "en" else "pt-PT"}&q=" +
        URLEncoder.encode(query.take(200), "UTF-8")

/** The first place Nominatim found, or null. */
fun readNominatim(json: String): Point? {
    val hit = (Json.parseToJsonElement(json) as? JsonArray)?.firstOrNull() as? JsonObject ?: return null
    fun number(key: String) = (hit[key] as? JsonPrimitive)?.content?.toDoubleOrNull()?.takeIf { it.isFinite() }
    return Point(number("lat") ?: return null, number("lon") ?: return null)
}
