package io.github.yourname.casapilot.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp

private val DarkColors = darkColorScheme(
    primary = Color(0xFF59E1FF),
    onPrimary = Color(0xFF00212B),
    primaryContainer = Color(0xFF0E3F50),
    onPrimaryContainer = Color(0xFFB9F3FF),
    secondary = Color(0xFF909EFF),
    onSecondary = Color(0xFF101A4A),
    secondaryContainer = Color(0xFF232E63),
    onSecondaryContainer = Color(0xFFDDE1FF),
    tertiary = Color(0xFFC29BFF),
    onTertiary = Color(0xFF2C0D55),
    tertiaryContainer = Color(0xFF3D2466),
    onTertiaryContainer = Color(0xFFEDDCFF),
    background = Color(0xFF080B12),
    onBackground = Color(0xFFE6EDF7),
    surface = Color(0xFF0E1421),
    onSurface = Color(0xFFE6EDF7),
    surfaceVariant = Color(0xFF182133),
    onSurfaceVariant = Color(0xFFA9B6CC),
    outline = Color(0xFF3A4860),
    outlineVariant = Color(0xFF232E44),
    error = Color(0xFFFF8A8A),
    onError = Color(0xFF4A0808),
    errorContainer = Color(0xFF4A1616),
    onErrorContainer = Color(0xFFFFDAD6),
    scrim = Color(0xFF000000)
)

private val LightColors = lightColorScheme(
    primary = Color(0xFF00798F),
    onPrimary = Color(0xFFFFFFFF),
    primaryContainer = Color(0xFFB5EBFA),
    onPrimaryContainer = Color(0xFF00202A),
    secondary = Color(0xFF4C5BD4),
    onSecondary = Color(0xFFFFFFFF),
    secondaryContainer = Color(0xFFDFE3FF),
    onSecondaryContainer = Color(0xFF101A4A),
    tertiary = Color(0xFF7B4DDB),
    onTertiary = Color(0xFFFFFFFF),
    tertiaryContainer = Color(0xFFECDCFF),
    onTertiaryContainer = Color(0xFF2C0D55),
    background = Color(0xFFF4F8FC),
    onBackground = Color(0xFF101828),
    surface = Color(0xFFFFFFFF),
    onSurface = Color(0xFF101828),
    surfaceVariant = Color(0xFFE5EBF5),
    onSurfaceVariant = Color(0xFF46536A),
    outline = Color(0xFF9AA8BD),
    outlineVariant = Color(0xFFD5DDEA),
    error = Color(0xFFBA1A1A),
    onError = Color(0xFFFFFFFF),
    errorContainer = Color(0xFFFFDAD6),
    onErrorContainer = Color(0xFF410002),
    scrim = Color(0xFF000000)
)

private val CasaShapes = Shapes(
    extraSmall = RoundedCornerShape(8.dp),
    small = RoundedCornerShape(12.dp),
    medium = RoundedCornerShape(18.dp),
    large = RoundedCornerShape(26.dp),
    extraLarge = RoundedCornerShape(32.dp)
)

@Composable
fun CasaPilotTheme(
    darkTheme: Boolean = isSystemInDarkTheme(),
    content: @Composable () -> Unit
) {
    MaterialTheme(
        colorScheme = if (darkTheme) DarkColors else LightColors,
        shapes = CasaShapes,
        content = content
    )
}
