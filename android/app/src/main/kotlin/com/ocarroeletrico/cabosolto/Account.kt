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

/** [name]: who is signed in, or null. [note]: what to say about the last try, a string of the app. */
data class Person(val name: String? = null, val busy: Boolean = false, val note: Int? = null)

/**
 * Signing in to olh'o'posto, only to send photos. It happens in the phone's browser, with
 * OpenStreetMap: the app never sees a password. It gets a token that can only send photos, kept
 * encrypted with a key that never leaves the phone's Keystore.
 */
class Account(private val app: App) {
    private val prefs = app.getSharedPreferences("account", Context.MODE_PRIVATE)
    private val _state = MutableStateFlow(Person(if (token() != null) prefs.getString("name", null) else null))
    val state: StateFlow<Person> = _state.asStateFlow()

    /** Opens the browser. Kept until it comes back, which may be after Android closed the app. */
    fun signIn(context: Context) {
        val verifier = random(48)
        val state = random(16)
        prefs.edit(commit = true) { putString("verifier", verifier); putString("state", state) }
        _state.update { it.copy(note = null) }
        val url = "${Api.site}/auth/app".toUri().buildUpon()
            .appendQueryParameter("redirect_uri", REDIRECT)
            .appendQueryParameter("state", state)
            .appendQueryParameter("code_challenge", base64(MessageDigest.getInstance("SHA-256").digest(verifier.toByteArray())))
            .appendQueryParameter("code_challenge_method", "S256")
            .appendQueryParameter("lang", if (Alerts.english(context)) "en" else "pt")
            .build()
        // In a tab over the app, in the browsers that have them, with the sign-in the person already has there.
        context.go(Intent(Intent.ACTION_VIEW, url).putExtras(Bundle().apply { putBinder("android.support.customtabs.extra.SESSION", null) }))
    }

    /** The browser is back. Any app can send this: only the answer to our own question counts, once. */
    fun finish(answer: Uri) {
        val verifier = prefs.getString("verifier", null)
        if (verifier == null || answer.getQueryParameter("state") != prefs.getString("state", null)) return
        prefs.edit(commit = true) { remove("verifier"); remove("state") }
        val code = answer.getQueryParameter("code")
        if (code == null) {
            _state.update { it.copy(note = R.string.sign_in_cancelled) }
            return
        }
        _state.update { it.copy(busy = true, note = null) }
        app.scope.launch {
            _state.value = try {
                val a = Api.swapCode(code, verifier, REDIRECT)
                val token = answerField(a.body, "token")
                when {
                    a.status == 409 -> Person(note = R.string.sign_in_full)
                    !a.ok || token == null -> Person(note = R.string.sign_in_failed)
                    else -> {
                        val name = answerField(a.body, "name").orEmpty()
                        keep(token, name)
                        Person(name)
                    }
                }
            } catch (_: IOException) {
                Person(note = R.string.sign_in_failed)
            } catch (_: GeneralSecurityException) {
                Person(note = R.string.sign_in_failed)
            }
        }
    }

    /** Here at once, and on olh'o'posto if it answers: otherwise the person can do it there. */
    fun signOut() {
        val token = token()
        forget(null)
        if (token != null) app.scope.launch {
            val done = try { Api.revoke(token).ok } catch (_: IOException) { false }
            if (!done) _state.update { it.copy(note = R.string.sign_out_here_only) }
        }
    }

    /** olh'o'posto no longer takes the token: revoked there, or a year old. */
    fun expired() = forget(R.string.sign_in_ended)

    private fun forget(note: Int?) {
        prefs.edit(commit = true) { clear() }
        _state.value = Person(note = note)
    }

    private fun keep(token: String, name: String) {
        val cipher = Cipher.getInstance("AES/GCM/NoPadding").apply { init(Cipher.ENCRYPT_MODE, key()) }
        prefs.edit(commit = true) {
            putString("token", Base64.encodeToString(cipher.iv + cipher.doFinal(token.toByteArray()), Base64.NO_WRAP))
            putString("name", name)
        }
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
        /** olh'o'posto has the same list (`src/appauth.ts`). */
        const val REDIRECT = "${BuildConfig.APPLICATION_ID}:/signed-in"
        fun base64(b: ByteArray): String = Base64.encodeToString(b, Base64.URL_SAFE or Base64.NO_PADDING or Base64.NO_WRAP)
        fun random(bytes: Int) = base64(ByteArray(bytes).also(SecureRandom()::nextBytes))
    }
}

/** Where the browser brings the answer. Shows nothing: it takes the person back to the photos, and closes the browser's tab. */
class SignInActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        intent.data?.let(app.account::finish)
        startActivity(Intent(this, SendActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP))
        finish()
    }
}
