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

// Material 3's roles and tones, from the teal of the Cabo Solto site. The greys lean to slate, as
// the group's do (brand/DESIGN.md). Every surface has its own, or Material's purple ones show.
private val Light = lightColorScheme(
    primary = Color(0xFF0F766E), onPrimary = Color.White,
    primaryContainer = Color(0xFFCCFBF1), onPrimaryContainer = Color(0xFF00201D),
    secondary = Color(0xFF466460), onSecondary = Color.White,
    secondaryContainer = Color(0xFFCEEFEA), onSecondaryContainer = Color(0xFF042421),
    // The map: what needs a photo is this orange on olh'o'posto too.
    tertiaryContainer = Color(0xFFEFA02F), onTertiaryContainer = Color(0xFF0F172A),
    background = Color(0xFFEEF0F4), onBackground = Color(0xFF1A1C1E),
    surface = Color(0xFFEEF0F4), onSurface = Color(0xFF1A1C1E),
    surfaceVariant = Color(0xFFDEE3EB), onSurfaceVariant = Color(0xFF42474E), surfaceTint = Color(0xFF0F766E),
    surfaceBright = Color.White, surfaceDim = Color(0xFFDADADD),
    surfaceContainerLowest = Color.White, surfaceContainerLow = Color(0xFFF7F9FF), surfaceContainer = Color(0xFFF0F4FC),
    surfaceContainerHigh = Color(0xFFEAEEF6), surfaceContainerHighest = Color(0xFFE4E8F1),
    outline = Color(0xFF72777F), outlineVariant = Color(0xFFC2C7CF),
    error = Color(0xFFBA1A1A), errorContainer = Color(0xFFFFDAD6), onErrorContainer = Color(0xFF410002),
)
private val Dark = darkColorScheme(
    primary = Color(0xFF74D7CC), onPrimary = Color(0xFF003733),
    primaryContainer = Color(0xFF00504A), onPrimaryContainer = Color(0xFFC4FFF7),
    secondary = Color(0xFFADCDC8), onSecondary = Color(0xFF173532),
    secondaryContainer = Color(0xFF2E4C48), onSecondaryContainer = Color(0xFFD4F5EF),
    tertiaryContainer = Color(0xFFEFA02F), onTertiaryContainer = Color(0xFF0F172A),
    background = Color(0xFF0C0E11), onBackground = Color(0xFFE8E8EB),
    surface = Color(0xFF0C0E11), onSurface = Color(0xFFE8E8EB),
    surfaceVariant = Color(0xFF42474E), onSurfaceVariant = Color(0xFFC2C7CF), surfaceTint = Color(0xFF74D7CC),
    surfaceBright = Color(0xFF252A31), surfaceDim = Color(0xFF0C0E11),
    surfaceContainerLowest = Color(0xFF090F14), surfaceContainerLow = Color(0xFF171C22), surfaceContainer = Color(0xFF1B2026),
    surfaceContainerHigh = Color(0xFF252A31), surfaceContainerHighest = Color(0xFF30353C),
    outline = Color(0xFF8C9199), outlineVariant = Color(0xFF42474E),
    error = Color(0xFFFFB4AB), errorContainer = Color(0xFF93000A), onErrorContainer = Color(0xFFFFDAD6),
)

/** What a charger needs, by colour, in both themes. The same as --v-photo and --v-answer in volta.css: a test compares them. */
object NeedColours {
    val photo = Color(0xFFF2B33D)
    val onPhoto = Color(0xFF0F172A)
    val answer = Color(0xFF7C5CE0)
    val onAnswer = Color(0xFFFFFFFF)
}

/** What the chargers are drawn over: quiet enough for them to stand out, clear enough to read. */
class MapColours(val land: Color, val water: Color, val motorway: Color, val road: Color, val street: Color)

val mapColours @Composable get() = if (isSystemInDarkTheme()) DarkMap else LightMap
private val LightMap = MapColours(Color(0xFFEDF1F9), Color(0xFFA9D3EE), Color(0xFF7C8CA3), Color(0xFFA5B1C2), Color(0xFFC6CEDA))
private val DarkMap = MapColours(Color(0xFF12161C), Color(0xFF123A56), Color(0xFF7F8DA0), Color(0xFF596577), Color(0xFF3B4552))

@OptIn(ExperimentalTextApi::class)
private val Nunito = FontFamily(listOf(500, 600, 800).map {
    Font(R.font.nunito, FontWeight(it), variationSettings = FontVariation.Settings(FontVariation.weight(it)))
})

private val Type = Typography().run {
    fun TextStyle.n(w: Int) = copy(fontFamily = Nunito, fontWeight = FontWeight(w), letterSpacing = 0.sp)
    copy(
        headlineMedium = headlineMedium.n(800), headlineSmall = headlineSmall.n(800),
        titleLarge = titleLarge.n(800), titleMedium = titleMedium.n(800),
        // Nunito is thin at 400, and light text on dark looks thinner still.
        bodyLarge = bodyLarge.n(500), bodyMedium = bodyMedium.n(500), bodySmall = bodySmall.n(500),
        labelLarge = labelLarge.n(800), labelMedium = labelMedium.n(600),
    )
}

@Composable
fun CaboSoltoTheme(content: @Composable () -> Unit) =
    MaterialTheme(if (isSystemInDarkTheme()) Dark else Light, typography = Type, content = content)
