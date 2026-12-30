package com.ocarroeletrico.cabosolto

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.ExperimentalTextApi
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontVariation
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp

// The colours of the Cabo Solto site (site/site.css) and the group's font (Brand).
private val Light = lightColorScheme(
    primary = Color(0xFF0F766E), onPrimary = Color.White,
    primaryContainer = Color(0xFFCCFBF1), onPrimaryContainer = Color(0xFF0F172A),
    secondaryContainer = Color(0xFFCCFBF1), onSecondaryContainer = Color(0xFF0F172A),
    background = Color(0xFFF6FAF9), onBackground = Color(0xFF0F172A),
    surface = Color(0xFFF6FAF9), onSurface = Color(0xFF0F172A),
    surfaceVariant = Color(0xFFE3ECEA), onSurfaceVariant = Color(0xFF475569),
    surfaceContainerLowest = Color.White, surfaceContainerHighest = Color(0xFFE3ECEA),
    outline = Color(0xFF64748B), outlineVariant = Color(0xFFCBD5E1), error = Color(0xFFB91C1C),
    // The map: what needs a photo is this orange on olh'o'posto too.
    tertiaryContainer = Color(0xFFEFA02F), onTertiaryContainer = Color(0xFF0F172A),
)
private val Dark = darkColorScheme(
    primary = Color(0xFF5EEAD4), onPrimary = Color(0xFF07221F),
    primaryContainer = Color(0xFF133936), onPrimaryContainer = Color(0xFFEEF6F5),
    secondaryContainer = Color(0xFF133936), onSecondaryContainer = Color(0xFFEEF6F5),
    background = Color(0xFF0C1417), onBackground = Color(0xFFEEF6F5),
    surface = Color(0xFF0C1417), onSurface = Color(0xFFEEF6F5),
    surfaceVariant = Color(0xFF273C44), onSurfaceVariant = Color(0xFFA6BEC1),
    surfaceContainerLowest = Color(0xFF132026), surfaceContainerHighest = Color(0xFF273C44),
    outline = Color(0xFF52707A), outlineVariant = Color(0xFF273C44), error = Color(0xFFFCA5A5),
    tertiaryContainer = Color(0xFFEFA02F), onTertiaryContainer = Color(0xFF0F172A),
)

/** Sea and rivers on the map. */
val water @Composable get() = if (isSystemInDarkTheme()) Color(0xFF14323F) else Color(0xFFB5DAE8)

@OptIn(ExperimentalTextApi::class)
private val Nunito = FontFamily(listOf(400, 600, 800).map {
    Font(R.font.nunito, FontWeight(it), variationSettings = FontVariation.Settings(FontVariation.weight(it)))
})

private val Type = Typography().run {
    fun TextStyle.n(w: Int) = copy(fontFamily = Nunito, fontWeight = FontWeight(w), letterSpacing = 0.sp)
    copy(
        headlineMedium = headlineMedium.n(800), headlineSmall = headlineSmall.n(800),
        titleLarge = titleLarge.n(800), titleMedium = titleMedium.n(800),
        bodyLarge = bodyLarge.n(400), bodyMedium = bodyMedium.n(400), bodySmall = bodySmall.n(400),
        labelLarge = labelLarge.n(800), labelMedium = labelMedium.n(600),
    )
}

@Composable
fun CaboSoltoTheme(content: @Composable () -> Unit) =
    MaterialTheme(if (isSystemInDarkTheme()) Dark else Light, typography = Type, content = content)
