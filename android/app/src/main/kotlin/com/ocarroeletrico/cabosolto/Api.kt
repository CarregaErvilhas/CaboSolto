package com.ocarroeletrico.cabosolto

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.util.UUID

/** olh'o'posto's API. Each throws [IOException] when there is no answer. */
object Api {
    val site: String = BuildConfig.SITE

    class Answer(val status: Int, val body: String) { val ok get() = status in 200..299 }

    private suspend fun ask(
        method: String, path: String, token: String? = null, type: String? = null, body: ByteArray? = null, readMs: Int = 30_000,
    ): Answer = withContext(Dispatchers.IO) {
        val c = URL(site + path).openConnection() as HttpURLConnection
        try {
            c.requestMethod = method
            c.connectTimeout = 15_000
            c.readTimeout = readMs
            // A token goes where it was sent, and nowhere else.
            c.instanceFollowRedirects = token == null && body == null
            c.setRequestProperty("User-Agent", "CaboSolto-Android/${BuildConfig.VERSION_NAME}")
            c.setRequestProperty("Accept", "application/json")
            token?.let { c.setRequestProperty("Authorization", "Bearer $it") }
            if (body != null) {
                c.doOutput = true
                c.setRequestProperty("Content-Type", type)
                c.setFixedLengthStreamingMode(body.size)
                c.outputStream.use { it.write(body) }
            }
            val status = c.responseCode
            Answer(status, (if (status < 400) c.inputStream else c.errorStream)?.use { String(it.readBytes()) }.orEmpty())
        } finally {
            c.disconnect()
        }
    }

    /** Null when there is no such thing. */
    suspend fun get(path: String): String? {
        val a = ask("GET", "/api/v1/$path")
        if (a.status == 404) return null
        if (!a.ok) throw IOException("HTTP ${a.status}")
        return a.body
    }

    suspend fun swapCode(code: String, verifier: String, redirect: String) = ask(
        "POST", "/auth/app/token", type = "application/x-www-form-urlencoded",
        body = listOf("code" to code, "code_verifier" to verifier, "redirect_uri" to redirect)
            .joinToString("&") { (k, v) -> "$k=${URLEncoder.encode(v, "UTF-8")}" }.toByteArray(),
    )

    suspend fun revoke(token: String) = ask("DELETE", "/auth/app/token", token)

    /** [station]: the question's own id, never its place's. */
    suspend fun answer(token: String, station: String, body: String) =
        ask("POST", "/api/v1/stations/${URLEncoder.encode(station, "UTF-8")}/comments", token, "application/json", body.toByteArray())

    suspend fun sendLarge(token: String, jpeg: ByteArray) = ask("POST", "/api/v1/photos/large", token, "image/jpeg", jpeg, 60_000)

    /** [files]: the photo in three sizes, by the names the server gives them. */
    suspend fun sendPhoto(token: String, files: Map<String, ByteArray>, meta: String): Answer {
        val edge = UUID.randomUUID().toString()
        val body = ByteArrayOutputStream(files.values.sumOf { it.size } + 2_000)
        fun line(text: String) = body.write("$text\r\n".toByteArray())
        for ((name, jpeg) in files) {
            line("--$edge")
            line("""Content-Disposition: form-data; name="$name"; filename="$name.jpg"""")
            line("Content-Type: image/jpeg\r\n")
            body.write(jpeg)
            line("")
        }
        line("--$edge")
        line("Content-Disposition: form-data; name=\"meta\"\r\n")
        line(meta)
        line("--$edge--")
        // The server answers only after it has kept the files.
        return ask("POST", "/api/v1/photos", token, "multipart/form-data; boundary=$edge", body.toByteArray(), 90_000)
    }

    /** A small published photo, or null: the page does without it. */
    suspend fun image(url: String): Bitmap? = withContext(Dispatchers.IO) {
        if (!url.startsWith("https://")) return@withContext null
        try {
            val c = URL(url).openConnection() as HttpURLConnection
            c.connectTimeout = 15_000
            c.readTimeout = 15_000
            c.setRequestProperty("User-Agent", "CaboSolto-Android/${BuildConfig.VERSION_NAME}")
            try { c.inputStream.use(BitmapFactory::decodeStream) } finally { c.disconnect() }
        } catch (_: IOException) {
            null
        }
    }
}
