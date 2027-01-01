package com.ocarroeletrico.cabosolto

import android.content.Intent
import androidx.activity.compose.LocalActivity
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp

/** A screen over the first one: the way back, a title, and its cards. */
@Composable
internal fun Page(title: Int, list: LazyListState, content: LazyListScope.() -> Unit) {
    val insets = WindowInsets.safeDrawing.asPaddingValues()
    val activity = LocalActivity.current
    LazyColumn(
        Modifier.fillMaxSize().imePadding(), list,
        contentPadding = PaddingValues(16.dp, insets.calculateTopPadding() + 4.dp, 16.dp, insets.calculateBottomPadding() + 24.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp), horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        item {
            Column(Modifier.widthIn(max = 600.dp).fillMaxWidth()) {
                TextButton({
                    // Opened from an alert or a link, there is nothing behind it.
                    if (activity?.isTaskRoot == true) activity.startActivity(Intent(activity, MainActivity::class.java))
                    activity?.finish()
                }) {
                    Icon(painterResource(R.drawable.ic_back), null, Modifier.padding(end = 6.dp).size(20.dp))
                    Text(stringResource(R.string.back))
                }
                Text(stringResource(title), Modifier.semantics { heading() }, style = MaterialTheme.typography.headlineMedium)
            }
        }
        content()
    }
}

@Composable
internal fun Muted(text: String, modifier: Modifier = Modifier) =
    Text(text, modifier, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)

@Composable
internal fun Problem(text: String) =
    Text(text, Modifier.semantics { liveRegion = LiveRegionMode.Polite }, color = MaterialTheme.colorScheme.error)

@Composable
internal fun Link(text: Int, url: String) {
    val context = LocalContext.current
    TextButton({ context.go(Alerts.open(url)) }) { Text(stringResource(text)) }
}

internal fun site(english: Boolean, pt: String, en: String) = Api.site + if (english) "/en/$en" else "/$pt"
