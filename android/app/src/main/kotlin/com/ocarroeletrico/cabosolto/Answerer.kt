package com.ocarroeletrico.cabosolto

import android.widget.Toast
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.ocarroeletrico.core.ANSWER_MAX
import com.ocarroeletrico.core.Unanswered
import com.ocarroeletrico.core.answerBody
import com.ocarroeletrico.core.answerField
import com.ocarroeletrico.core.answerLength
import com.ocarroeletrico.core.unanswered
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import java.io.IOException

/**
 * The answer being written, to the questions about one station. It lives as long as the app, and
 * the text is kept on the phone until it is sent: signing in leaves the app. Only for the main thread.
 */
class Answerer(private val app: App) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    /** The station the questions are about: where the answer goes. */
    var station by mutableStateOf<String?>(null)
        private set
    var text by mutableStateOf("")
        private set
    var sending by mutableStateOf(false)
        private set
    var problem by mutableStateOf<Unanswered?>(null)
        private set
    /** True: already on the page. False: a moderator sees it first. */
    var published by mutableStateOf<Boolean?>(null)
        private set

    /** Asked for while another answer was on its way. */
    private var next: String? = null

    val ready get() = !sending && answerLength(text) in 1..ANSWER_MAX

    fun open(id: String) {
        // The one on its way finishes first: its text is kept, and it says how it went.
        if (sending) {
            next = id.takeIf { it != station }
            return
        }
        if (id == station && published == null) return
        station = id
        text = app.store.draft(id)
        problem = null
        published = null
    }

    fun write(new: String) {
        if (sending) return
        text = new
        problem = null
        station?.let { app.store.draft(it, new) }
    }

    fun send() {
        val id = station ?: return
        if (!ready) return
        val token = app.account.token() ?: return app.account.expired(null)
        sending = true
        problem = null
        scope.launch {
            val why = try {
                // Sent twice, if the answer to the first got lost, it is there once: the server sees to that.
                val a = Api.answer(token, id, answerBody(text))
                if (a.ok) {
                    app.store.draft(id, "")
                    text = ""
                    published = answerField(a.body, "status") == "published"
                    null
                } else unanswered(a.status, answerField(a.body, "error"))
            } catch (_: IOException) {
                Unanswered.Failed
            } finally {
                sending = false
            }
            // Those two are about who is signed in, and the screen asks for that: nothing to say once they have.
            when (why) {
                Unanswered.SignIn -> app.account.expired(token)
                Unanswered.Scope -> app.account.mayNotAnswer(token)
                else -> problem = why
            }
            // One that did not go stays in view, to try again.
            val other = next.also { next = null }
            if (other != null && why == null) {
                Toast.makeText(Lang.wrap(app), if (published == true) R.string.answer_published else R.string.answer_waiting, Toast.LENGTH_LONG).show()
                open(other)
            }
        }
    }

    /** One more, to the same station. */
    fun again() { published = null }
}
