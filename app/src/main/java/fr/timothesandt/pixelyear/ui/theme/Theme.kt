package fr.timothesandt.pixelyear.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp

/** Couleurs de la charte. L'interface est neutre : la seule couleur vive est celle des journées. */
@Immutable
data class PixelYearColors(
    val background: Color,
    val surface: Color,
    val text: Color,
    val mutedText: Color,
    val line: Color,
    val futureDay: Color,
)

val DarkPixelYearColors = PixelYearColors(
    background = Color(0xFF17141F),
    surface = Color(0xFF231F2E),
    text = Color(0xFFF6F2FA),
    mutedText = Color(0xFFB3ABC2),
    line = Color(0xFF3B3549),
    futureDay = Color(0xFF2A2536),
)

val LightPixelYearColors = PixelYearColors(
    background = Color(0xFFFFFFFF),
    surface = Color(0xFFF3F0F7),
    text = Color(0xFF1D1829),
    mutedText = Color(0xFF655D75),
    line = Color(0xFFDAD4E3),
    futureDay = Color(0xFFECE8F2),
)

/** Angle d'un pixel de l'année. */
val PixelShape = RoundedCornerShape(3.dp)

/** Angle des boutons et des champs. */
val ButtonShape = RoundedCornerShape(14.dp)

private val LocalPixelYearColors = staticCompositionLocalOf { DarkPixelYearColors }

object PixelYearTheme {
    val colors: PixelYearColors
        @Composable get() = LocalPixelYearColors.current
}

/** Suit le thème clair ou sombre du téléphone. */
@Composable
fun PixelYearTheme(dark: Boolean = isSystemInDarkTheme(), content: @Composable () -> Unit) {
    val colors = if (dark) DarkPixelYearColors else LightPixelYearColors
    CompositionLocalProvider(LocalPixelYearColors provides colors) {
        MaterialTheme(
            colorScheme = colors.toColorScheme(dark),
            shapes = Shapes(small = ButtonShape, medium = ButtonShape, large = ButtonShape),
            typography = PixelYearTypography,
            content = content,
        )
    }
}

private fun PixelYearColors.toColorScheme(dark: Boolean): ColorScheme {
    val base = if (dark) darkColorScheme() else lightColorScheme()
    return base.copy(
        primary = text,
        onPrimary = background,
        secondary = text,
        onSecondary = background,
        background = background,
        onBackground = text,
        surface = background,
        onSurface = text,
        surfaceVariant = surface,
        onSurfaceVariant = mutedText,
        surfaceContainerLow = surface,
        surfaceContainer = surface,
        surfaceContainerHigh = surface,
        outline = mutedText,
        outlineVariant = line,
    )
}
