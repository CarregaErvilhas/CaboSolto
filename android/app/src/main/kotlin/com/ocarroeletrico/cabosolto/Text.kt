package com.ocarroeletrico.cabosolto

import android.content.Context
import android.icu.text.RelativeDateTimeFormatter
import com.ocarroeletrico.core.Alert
import com.ocarroeletrico.core.Place
import java.math.RoundingMode
import java.text.DateFormat
import java.text.NumberFormat
import java.util.Date
import java.util.Locale
import kotlin.math.roundToInt

fun distance(context: Context, metres: Double): String {
    if (metres < 975) return "${((metres / 50).roundToInt() * 50).coerceAtLeast(50)} m"
    val f = NumberFormat.getInstance(locale(context))
    f.maximumFractionDigits = 1
    return "${f.format(metres / 1000)} km"
}

/** Between chargers a few steps apart, finer than [distance]. */
fun steps(context: Context, metres: Double): String =
    if (metres < 995) "${(metres / 10).roundToInt() * 10} m" else distance(context, metres)

fun duration(context: Context, seconds: Int): String =
    if (seconds < 55) context.getString(R.string.seconds, ((seconds / 5.0).roundToInt() * 5).coerceAtLeast(5))
    else context.getString(R.string.minutes, (seconds / 60.0).roundToInt())

/** As the site has them: "1.3 km", "14 km". */
fun kilometres(context: Context, km: Double): String {
    val x = km.coerceAtLeast(0.1)
    val f = NumberFormat.getInstance(locale(context))
    f.maximumFractionDigits = if (x < 10) 1 else 0
    f.roundingMode = RoundingMode.HALF_UP
    return "${f.format(x)} km"
}

/** "45 min", "2 h", "2 h 05". */
fun span(context: Context, minutes: Double): String {
    val n = minutes.roundToInt().coerceAtLeast(1)
    return if (n < 60) context.getString(R.string.minutes, n)
    else if (n % 60 == 0) context.getString(R.string.hours, n / 60)
    else context.getString(R.string.hours_minutes, n / 60, "%02d".format(Locale.ROOT, n % 60))
}

private fun locale(context: Context) = Locale.forLanguageTag(context.getString(R.string.lang))

// Android's DateUtils follows the phone's language, not the app's, before Android 13.
fun ago(context: Context, timeMs: Long, nowMs: Long): String {
    val minutes = (nowMs - timeMs) / 60_000
    val f = RelativeDateTimeFormatter.getInstance(locale(context))
    fun last(n: Long, unit: RelativeDateTimeFormatter.RelativeUnit) = f.format(n.toDouble(), RelativeDateTimeFormatter.Direction.LAST, unit)
    return when {
        minutes < 1 -> context.getString(R.string.just_now)
        minutes < 60 -> last(minutes, RelativeDateTimeFormatter.RelativeUnit.MINUTES)
        minutes < 24 * 60 -> last(minutes / 60, RelativeDateTimeFormatter.RelativeUnit.HOURS)
        else -> last(minutes / (24 * 60), RelativeDateTimeFormatter.RelativeUnit.DAYS)
    }
}

fun date(context: Context, timeMs: Long): String =
    DateFormat.getDateTimeInstance(DateFormat.MEDIUM, DateFormat.SHORT, locale(context)).format(Date(timeMs))

fun Place.title(context: Context): String = name.of(locale(context).language)

/** What to do there: the short part first, for a glance; then the questions. */
fun Place.wants(context: Context, others: Int): String = buildList {
    add(context.getString(if (photo && asks.isNotEmpty()) R.string.wants_both else if (photo) R.string.wants_photo else R.string.wants_answer))
    if (maybe) add(context.getString(R.string.maybe))
    if (others > 0) add(context.resources.getQuantityString(R.plurals.others, others, others))
}.joinToString(". ") + "."

fun Place.questions(context: Context): List<String> = asks.flatMap { a ->
    a.text.map { q -> a.credit?.let { context.getString(R.string.lead_credit, q, it.name) } ?: q }
} + asks.flatMap { it.hints }.distinct().map { it.of(locale(context).language) }

fun Alert.where(context: Context): String = seconds?.let {
    context.getString(R.string.alert_ahead, distance(context, metres), duration(context, it))
} ?: context.getString(R.string.alert_near, distance(context, metres))
