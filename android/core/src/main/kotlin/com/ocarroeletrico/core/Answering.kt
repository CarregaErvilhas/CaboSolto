package com.ocarroeletrico.core

import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

// Answering a question: a comment on its station, as on olh'o'posto's own page (src/comments.ts
// there), with the same rules. When they change, change these.

/** Characters as olh'o'posto counts them: an emoji is one. */
const val ANSWER_MAX = 1_000

fun answerLength(text: String) = text.trim().let { it.codePointCount(0, it.length) }

fun answerBody(text: String) = buildJsonObject { put("text", text.trim()) }.toString()

/** Why an answer was not taken. [Scope]: who is signed in allowed the app to send photos, but not this. */
enum class Unanswered { SignIn, Scope, DailyLimit, Gone, Text, Unavailable, Failed }

fun unanswered(status: Int, code: String?): Unanswered = when {
    code == "missing_scope" -> Unanswered.Scope
    status == 401 -> Unanswered.SignIn
    code == "daily_limit" -> Unanswered.DailyLimit
    status == 404 -> Unanswered.Gone
    code == "bad_text" || status == 413 -> Unanswered.Text
    status == 429 || status == 503 -> Unanswered.Unavailable
    else -> Unanswered.Failed
}
