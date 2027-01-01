package com.ocarroeletrico.cabosolto

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.core.net.toUri
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.ocarroeletrico.core.ANSWER_MAX
import com.ocarroeletrico.core.Unanswered
import com.ocarroeletrico.core.answerLength
import com.ocarroeletrico.core.answerLinks
import kotlinx.coroutines.launch

/** Answering what somebody wants to know about a station. The answer is a comment on its page, as on the site. */
class AnswerActivity : ComponentActivity() {
    override fun attachBaseContext(base: Context) = super.attachBaseContext(Look.wrap(Lang.wrap(base)))

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        // Turned around, it stays as it was; closed by Android meanwhile, it starts again from the address.
        if (savedInstanceState == null || app.answerer.station == null) from(intent)
        setContent { CaboSoltoTheme { Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) { Answer(app) } } }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        from(intent)
    }

    private fun from(intent: Intent) { intent.data?.lastPathSegment?.let(app.answerer::open) }

    companion object {
        /** [id]: the question's own, which is a station's. In the address, so that each alert's button keeps its own. */
        fun intent(context: Context, id: String): Intent = Intent(context, AnswerActivity::class.java)
            .setData("cabosolto://answer/${Uri.encode(id)}".toUri())
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP)
    }
}

@Composable
private fun Answer(app: App) {
    val a = app.answerer
    val id = a.station ?: return
    val person by app.account.state.collectAsStateWithLifecycle()
    val places by app.feed.state.collectAsStateWithLifecycle()
    LaunchedEffect(Unit) { app.scope.launch { app.feed.refresh() } }
    Page(R.string.answer, rememberLazyListState()) {
        item { Asked(places, id) }
        if (a.published != null) item { Sent(a) }
        else if (person.name == null || !person.answers) item { MayAnswer(app, person, id) }
        else item { Write(a, person, id) }
    }
}

@Composable
private fun Asked(places: Places, id: String) = Box {
    val context = LocalContext.current
    val place = remember(places.list, id) { places.list.firstOrNull { p -> p.asks.any { it.id == id } } }
    if (place == null) {
        if (places.loading) LinearProgressIndicator(Modifier.fillMaxWidth())
        else Text(stringResource(if (places.list.isEmpty()) R.string.data_error else R.string.answer_closed))
    } else {
        Text(place.title(context), Modifier.semantics { heading() }, style = MaterialTheme.typography.titleLarge)
        if (place.maybe) Muted(stringResource(R.string.volta_maybe))
        val asks = place.asks.filter { it.id == id }
        asks.forEachIndexed { i, ask -> Question(ask, (i + 1).takeIf { asks.size > 1 }) }
    }
    Link(R.string.answer_page, answerLinks(listOf(id), Alerts.english(context)).first())
}

/** Who is not signed in, or is since before the app could answer: that token only sends photos, and stays until there is another. */
@Composable
private fun MayAnswer(app: App, person: Person, id: String) = Section(if (person.name == null) R.string.sign_in_answer_title else R.string.sign_in_again_title) {
    val context = LocalContext.current
    val english = Alerts.english(context)
    Text(stringResource(if (person.name == null) R.string.sign_in_text else R.string.sign_in_again_text))
    Muted(stringResource(R.string.sign_in_kept))
    if (app.answerer.text.isNotBlank()) Muted(stringResource(R.string.sign_in_answer_waits))
    person.note?.let { Problem(stringResource(it)) }
    // The photos on their way go with the token there is, which the new one takes the place of.
    val sending = app.sender.going != null
    if (sending) Muted(stringResource(R.string.sign_in_after_photos))
    if (person.busy) LinearProgressIndicator(Modifier.fillMaxWidth())
    else Button({ app.account.signIn(context, answering = id) }, Modifier.fillMaxWidth().heightIn(min = 56.dp), enabled = !sending) { Text(stringResource(R.string.sign_in), style = MaterialTheme.typography.titleMedium) }
    FlowRow {
        Link(R.string.privacy, site(english, "privacidade", "privacy"))
        Link(R.string.terms, site(english, "condicoes", "terms"))
    }
}

@Composable
private fun Write(a: Answerer, person: Person, id: String) = Box {
    val english = Alerts.english(LocalContext.current)
    val length = answerLength(a.text)
    OutlinedTextField(
        a.text, a::write, Modifier.fillMaxWidth(), enabled = !a.sending, minLines = 4, isError = length > ANSWER_MAX,
        label = { Text(stringResource(R.string.answer_yours)) },
        supportingText = { Text(stringResource(R.string.answer_length, length, ANSWER_MAX)) },
    )
    Muted(stringResource(R.string.answer_public, person.name.orEmpty()))
    a.problem?.let { Problem(stringResource(reason(it))) }
    if (a.sending) LinearProgressIndicator(Modifier.fillMaxWidth())
    Button(a::send, Modifier.fillMaxWidth().heightIn(min = 56.dp), enabled = a.ready, colors = ButtonDefaults.buttonColors(NeedColours.answer, NeedColours.onAnswer)) {
        Text(stringResource(R.string.answer_send), style = MaterialTheme.typography.titleMedium)
    }
    Link(R.string.answer_rules, site(english, "condicoes#comentarios", "terms#comentarios"))
}

private fun reason(u: Unanswered) = when (u) {
    Unanswered.SignIn -> R.string.sign_in_ended
    Unanswered.Scope -> R.string.sign_in_again_title
    Unanswered.DailyLimit -> R.string.unanswered_daily
    Unanswered.Gone -> R.string.unanswered_gone
    Unanswered.Text -> R.string.unanswered_text
    Unanswered.Unavailable -> R.string.unanswered_unavailable
    Unanswered.Failed -> R.string.unanswered_failed
}

@Composable
private fun Sent(a: Answerer) = Box(MaterialTheme.colorScheme.primaryContainer) {
    Text(
        stringResource(if (a.published == true) R.string.answer_published else R.string.answer_waiting),
        Modifier.semantics { liveRegion = LiveRegionMode.Polite }, style = MaterialTheme.typography.titleMedium,
    )
    Muted(stringResource(R.string.answer_points))
    FlowRow {
        FilledTonalButton(a::again) { Text(stringResource(R.string.answer_again)) }
        Link(R.string.my_answers, site(Alerts.english(LocalContext.current), "conta/comentarios", "account/comments"))
    }
}
