package com.ocarroeletrico.cabosolto

import android.content.Context
import com.ocarroeletrico.core.Alert
import com.ocarroeletrico.core.Place
import java.text.NumberFormat
import java.util.Locale
import kotlin.math.roundToInt

fun distance(context: Context, metres: Double): String {
    if (metres < 975) return "${((metres / 50).roundToInt() * 50).coerceAtLeast(50)} m"
    val f = NumberFormat.getInstance(Locale.forLanguageTag(context.getString(R.string.lang)))
    f.maximumFractionDigits = 1
    return "${f.format(metres / 1000)} km"
}

fun duration(context: Context, seconds: Int): String =
    if (seconds < 55) context.getString(R.string.seconds, ((seconds / 5.0).roundToInt() * 5).coerceAtLeast(5))
    else context.getString(R.string.minutes, (seconds / 60.0).roundToInt())

fun Place.title(context: Context): String = name ?: city?.let {
    context.getString(if (maybe) R.string.unnamed_maybe_city else R.string.unnamed_city, it)
} ?: context.getString(R.string.unnamed)

/** What to do there: the short part first, for a glance; then the questions. */
fun Place.wants(context: Context, others: Int): String = buildList {
    add(context.getString(if (photo && asks.isNotEmpty()) R.string.wants_both else if (photo) R.string.wants_photo else R.string.wants_answer))
    if (maybe) add(context.getString(R.string.maybe))
    if (others > 0) add(context.resources.getQuantityString(R.plurals.others, others, others))
}.joinToString(". ") + "."

fun Place.questions(context: Context): List<String> = asks.flatMap { a ->
    a.text.map { if (a.lead) context.getString(R.string.lead_credit, it) else it }
}

fun Alert.where(context: Context): String = seconds?.let {
    context.getString(R.string.alert_ahead, distance(context, metres), duration(context, it))
} ?: context.getString(R.string.alert_near, distance(context, metres))
