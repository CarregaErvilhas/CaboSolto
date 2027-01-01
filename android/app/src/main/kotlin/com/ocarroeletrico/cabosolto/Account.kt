package com.ocarroeletrico.cabosolto

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import androidx.activity.ComponentActivity
import androidx.core.content.edit
import androidx.core.net.toUri
import com.ocarroeletrico.core.answerField
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.io.IOException
import java.security.GeneralSecurityException
import java.security.KeyStore
import java.security.MessageDigest
import java.security.SecureRandom
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/** [name]: who is signed in, or null. [answers]: and the app may answer for them; signed in before 0.8.0, it may only send photos. [note]: what to say about the last try, a string of the app. */
data class Person(val name: String? = null, val answers: Boolean = false, val busy: Boolean = false, val note: Int? = null)

/**
 * Signing in to olh'o'posto, only to send photos and answers. It happens in the phone's browser, with
 * OpenStreetMap: the app never sees a password. It gets a token that can only do that, kept
 * encrypted with a key that never leaves the phone's Keystore.
 */
class Account(private val app: App) {
    private val prefs = app.getSharedPreferences("account", Context.MODE_PRIVATE)
    private val _state = MutableStateFlow(if (token() != null) Person(prefs.getString("name", null), prefs.getBoolean("answers", false)) else Person())
    val state: StateFlow<Person> = _state.asStateFlow()
    /** Goes up with each sign-out: a sign-in that was still on its way then counts for nothing. */
    private var signOuts = 0

    /** Where a sign-in goes back to: the question being answered, or null for the photos. */
    class Back(val answering: String?)

    /**
     * Opens the browser. Kept until it comes back, which may be after Android closed the app: then to
     * the photos, or to the question [answering]. Who is signed in stays so until there is a new token.
     */
    fun signIn(context: Context, answering: String? = null) {
        val verifier = random(48)
        val state = random(16)
        prefs.edit(commit = true) { putString("verifier", verifier); putString("state", state); putString("answering", answering) }
        _state.update { it.copy(note = null) }
        val url = "${Api.site}/auth/app".toUri().buildUpon()
            .appendQueryParameter("redirect_uri", REDIRECT)
            .appendQueryParameter("state", state)
            .appendQueryParameter("code_challenge", base64(MessageDigest.getInstance("SHA-256").digest(verifier.toByteArray())))
            .appendQueryParameter("code_challenge_method", "S256")
            .appendQueryParameter("scope", "photos:send $ANSWER")
            .appendQueryParameter("lang", if (Alerts.english(context)) "en" else "pt")
            .build()
        // In a tab over the app, in the browsers that have them, with the sign-in the person already has there.
        context.go(Intent(Intent.ACTION_VIEW, url).putExtras(Bundle().apply { putBinder("android.support.customtabs.extra.SESSION", null) }))
    }

    /** The browser is back. Any app can send this: only the answer to our own question counts, once. Null for any other. */
    fun finish(answer: Uri): Back? {
        val verifier = prefs.getString("verifier", null)
        if (verifier == null || answer.getQueryParameter("state") != prefs.getString("state", null)) return null
        val back = Back(prefs.getString("answering", null))
        prefs.edit(commit = true) { remove("verifier"); remove("state"); remove("answering") }
        val code = answer.getQueryParameter("code")
        if (code == null) {
            _state.update { it.copy(note = R.string.sign_in_cancelled) }
            return back
        }
        val before = synchronized(this) { signOuts }
        _state.update { it.copy(busy = true, note = null) }
        app.scope.launch {
            // What went wrong leaves the person as they were: they may be signed in already, to send photos.
            fun failed(note: Int) = synchronized(this@Account) { if (signOuts == before) _state.update { it.copy(busy = false, note = note) } }
            try {
                val a = Api.swapCode(code, verifier, REDIRECT)
                val token = answerField(a.body, "token")
                if (a.status == 409) return@launch failed(R.string.sign_in_full)
                if (!a.ok || token == null) return@launch failed(R.string.sign_in_failed)
                val new = Person(answerField(a.body, "name").orEmpty(), answerField(a.body, "scope").orEmpty().split(" ").contains(ANSWER))
                // The one nobody uses any more: the old one or, if the person signed out meanwhile, this one.
                val spare = synchronized(this@Account) {
                    if (signOuts != before) token
                    else {
                        val old = token()
                        val kept = keep(token, new)
                        _state.value = if (new.answers) new else new.copy(note = R.string.sign_in_no_answers)
                        // Not on the disk, the app starts with the old one next time: it has to be good still.
                        old.takeIf { kept }
                    }
                }
                // Or it would take one of the few that an account can have. If this fails, it is on their account page.
                if (spare != null) try { Api.revoke(spare) } catch (_: IOException) { }
            } catch (_: IOException) {
                failed(R.string.sign_in_failed)
            } catch (_: GeneralSecurityException) {
                failed(R.string.sign_in_failed)
            }
        }
        return back
    }

    /** Here at once, and on olh'o'posto if it answers: otherwise the person can do it there. */
    fun signOut() {
        val token = synchronized(this) {
            signOuts++
            token().also {
                prefs.edit(commit = true) { clear() }
                _state.value = Person()
            }
        }
        if (token != null) app.scope.launch {
            val done = try { Api.revoke(token).ok } catch (_: IOException) { false }
            if (!done) _state.update { it.copy(note = R.string.sign_out_here_only) }
        }
    }

    /** olh'o'posto says [token] may not answer, whatever the app thought. */
    @Synchronized fun mayNotAnswer(token: String) {
        if (token != token()) return
        prefs.edit { putBoolean("answers", false) }
        _state.update { it.copy(answers = false) }
    }

    /** olh'o'posto no longer takes [token]: revoked there, or a year old. Or there is none that can be read. One that took its place since stays. */
    @Synchronized fun expired(token: String?) {
        if (token != token()) return
        prefs.edit(commit = true) { remove("token"); remove("name"); remove("answers") }
        _state.update { Person(busy = it.busy, note = R.string.sign_in_ended) }
    }

    /** False when it could not be written: then it only lasts until the app is closed. */
    private fun keep(token: String, person: Person): Boolean {
        val cipher = Cipher.getInstance("AES/GCM/NoPadding").apply { init(Cipher.ENCRYPT_MODE, key()) }
        return prefs.edit()
            .putString("token", Base64.encodeToString(cipher.iv + cipher.doFinal(token.toByteArray()), Base64.NO_WRAP))
            .putString("name", person.name)
            .putBoolean("answers", person.answers)
            .commit()
    }

    /** Null when nobody is signed in, the phone lost the key, or what was kept is damaged. */
    fun token(): String? = prefs.getString("token", null)?.let {
        try {
            val kept = Base64.decode(it, Base64.NO_WRAP)
            if (kept.size <= IV) return null
            val cipher = Cipher.getInstance("AES/GCM/NoPadding").apply { init(Cipher.DECRYPT_MODE, key(), GCMParameterSpec(128, kept, 0, IV)) }
            String(cipher.doFinal(kept, IV, kept.size - IV))
        } catch (_: GeneralSecurityException) {
            null
        } catch (_: IOException) {
            null
        } catch (_: IllegalArgumentException) {
            null
        }
    }

    private fun key(): SecretKey {
        val store = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        (store.getKey(KEY, null) as? SecretKey)?.let { return it }
        return KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore").apply {
            init(KeyGenParameterSpec.Builder(KEY, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM).setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE).build())
        }.generateKey()
    }

    private companion object {
        const val KEY = "olhaoposto"
        const val IV = 12
        const val ANSWER = "comments:send"
        /** olh'o'posto has the same list (`src/appauth.ts`). */
        const val REDIRECT = "${BuildConfig.APPLICATION_ID}:/signed-in"
        fun base64(b: ByteArray): String = Base64.encodeToString(b, Base64.URL_SAFE or Base64.NO_PADDING or Base64.NO_WRAP)
        fun random(bytes: Int) = base64(ByteArray(bytes).also(SecureRandom()::nextBytes))
    }
}

/** Where the browser brings the answer. Shows nothing: it takes the person back to the photos or the question, and closes the browser's tab. */
class SignInActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        intent.data?.let(app.account::finish)?.let { back ->
            startActivity(back.answering?.let { AnswerActivity.intent(this, it) } ?: SendActivity.intent(this))
        }
        finish()
    }
}
