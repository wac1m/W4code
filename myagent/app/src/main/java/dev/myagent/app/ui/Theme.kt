package dev.myagent.app.ui

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight

/** Design tokens from W4code_product_spec/docs/PRODUCT_AND_UI_SPEC.md section 5. */
object Tokens {
    val Background = Color(0xFF09090A)
    val Surface = Color(0xFF141416)
    val Elevated = Color(0xFF1C1C1F)
    val Border = Color(0xFF343438)
    val TextPrimary = Color(0xFFF1F1F2)
    val TextSecondary = Color(0xFFA0A0A4)
    val TextTertiary = Color(0xFF707075)
    val Success = Color(0xFF64C7A0)
    val Warning = Color(0xFFD5AD52)
    val Error = Color(0xFFE27C7C)
    val Accent = Color(0xFFB8A0FF)
}

private val scheme = darkColorScheme(
    primary = Tokens.Accent,
    onPrimary = Tokens.Background,
    secondary = Tokens.Success,
    onSecondary = Tokens.Background,
    background = Tokens.Background,
    onBackground = Tokens.TextPrimary,
    surface = Tokens.Surface,
    onSurface = Tokens.TextPrimary,
    surfaceVariant = Tokens.Elevated,
    onSurfaceVariant = Tokens.TextSecondary,
    outline = Tokens.Border,
    outlineVariant = Tokens.Border,
    error = Tokens.Error,
    onError = Tokens.Background,
)

private val typography = Typography().let { t ->
    t.copy(
        headlineMedium = t.headlineMedium.copy(fontWeight = FontWeight.SemiBold),
        headlineLarge = t.headlineLarge.copy(fontWeight = FontWeight.SemiBold),
        titleMedium = t.titleMedium.copy(fontWeight = FontWeight.SemiBold),
    )
}

@Composable
fun W4Theme(content: @Composable () -> Unit) {
    MaterialTheme(colorScheme = scheme, typography = typography, content = content)
}
