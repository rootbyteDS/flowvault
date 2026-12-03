package de.flown8tive.flowvault.notify.ui.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

/** FlowVault / flown8tive Night Design System (identisch zu web/src/index.css, WCAG-AA-Kontrast optimiert). */
object FvColors {
    val Sidebar = Color(0xFF11151C)
    val Bg = Color(0xFF151A23)
    val Panel = Color(0xFF1A1F29)
    val Panel2 = Color(0xFF1C222D)
    val Panel3 = Color(0xFF232A36)
    val Line = Color(0x14EFE9DF)
    val Line2 = Color(0x22EFE9DF)

    val Text = Color(0xFFEFE9DF)
    val Muted = Color(0xFFA3A8B2)
    /** Leicht angehoben gegenüber #80868F für sicheren WCAG-AA-Kontrast auf Panel (#1A1F29). */
    val Dim = Color(0xFF9299A6)

    val Accent = Color(0xFFC2663F)
    val AccentHi = Color(0xFFE39A70)
    val AccentStrong = Color(0xFFA9552F)

    val Add = Color(0xFF4CC38A)
    val Del = Color(0xFFE5484D)
    val Mod = Color(0xFFD9B44A)
    val Info = Color(0xFF8AAED9)
}

private val FlowVaultDarkScheme = darkColorScheme(
    primary = FvColors.Accent,
    onPrimary = Color.White,
    primaryContainer = FvColors.AccentStrong,
    onPrimaryContainer = FvColors.Text,
    secondary = FvColors.AccentHi,
    onSecondary = FvColors.Sidebar,
    background = FvColors.Bg,
    onBackground = FvColors.Text,
    surface = FvColors.Panel,
    onSurface = FvColors.Text,
    surfaceVariant = FvColors.Panel3,
    onSurfaceVariant = FvColors.Muted,
    outline = FvColors.Line2,
    error = FvColors.Del,
    onError = Color.White,
)

private val BaseTypography = Typography()

/** Tabular-Nums für saubere Zähler, Fehlerquoten, Versionen und Zeitstempel. */
private val FlowVaultTypography = Typography(
    headlineSmall = BaseTypography.headlineSmall.copy(fontFeatureSettings = "tnum"),
    titleLarge = BaseTypography.titleLarge.copy(fontFeatureSettings = "tnum"),
    titleMedium = BaseTypography.titleMedium.copy(fontFeatureSettings = "tnum"),
    titleSmall = BaseTypography.titleSmall.copy(fontFeatureSettings = "tnum"),
    bodyLarge = BaseTypography.bodyLarge.copy(fontFeatureSettings = "tnum"),
    bodyMedium = BaseTypography.bodyMedium.copy(fontFeatureSettings = "tnum"),
    bodySmall = BaseTypography.bodySmall.copy(fontFeatureSettings = "tnum"),
    labelLarge = BaseTypography.labelLarge.copy(fontFeatureSettings = "tnum"),
    labelMedium = BaseTypography.labelMedium.copy(fontFeatureSettings = "tnum"),
    labelSmall = BaseTypography.labelSmall.copy(fontFeatureSettings = "tnum"),
)

@Composable
fun FlowVaultTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = FlowVaultDarkScheme,
        typography = FlowVaultTypography,
        content = content,
    )
}

fun parseHexColor(hex: String, fallback: Color = FvColors.Accent): Color =
    runCatching { Color(android.graphics.Color.parseColor(hex)) }.getOrDefault(fallback)
