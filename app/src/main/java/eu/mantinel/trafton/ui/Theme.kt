package eu.mantinel.trafton.ui

import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.Typography
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import eu.mantinel.trafton.R

object TrafTonPalette {
    // Core Brand Colors
    val Primary = Color(0xFFC57B85)        // Staroružová
    val PrimaryDark = Color(0xFFAE646E)    // Primary Hover / Active
    val PrimarySoft = Color(0xFFF9F0F1)    // Jemný ružový nádych

    val Secondary = Color(0xFF2F3C5E)      // Tmavomodrá (headings, primary text, reference notes)
    val SecondarySoft = Color(0xFFF2F4F8)  // Jemná modrosivá

    // Neutrals
    val BgMain = Color(0xFFFFFFFF)         // Čistá biela
    val Surface = Color(0xFFFFFFFF)
    val TextPrimary = Color(0xFF2F3C5E)
    val TextSecondary = Color(0xFF838383)  // Neutrálna sivá
    val Border = Color(0xFFE5E7EB)         // Svetlosivá

    // Semantic Feedback Colors
    val Success = Color(0xFF5B9A8B)        // Tlmená šalviová zelená
    val SuccessSoft = Color(0xFFEEF6F4)
    val Warning = Color(0xFFE0A458)        // Teplá medová
    val WarningSoft = Color(0xFFFDF6EC)
    val Error = Color(0xFFC85A5A)          // Tlmená koralová červená
    val ErrorSoft = Color(0xFFFCF1F1)
}

val NunitoFontFamily = FontFamily(
    Font(R.font.nunito_regular, FontWeight.Normal),
    Font(R.font.nunito_medium, FontWeight.Medium),
    Font(R.font.nunito_semibold, FontWeight.SemiBold),
    Font(R.font.nunito_bold, FontWeight.Bold),
    Font(R.font.nunito_extrabold, FontWeight.ExtraBold)
)

private val TrafTonColorScheme = lightColorScheme(
    primary = TrafTonPalette.Primary,
    onPrimary = Color.White,
    primaryContainer = TrafTonPalette.PrimarySoft,
    onPrimaryContainer = TrafTonPalette.Secondary,
    secondary = TrafTonPalette.Secondary,
    onSecondary = Color.White,
    secondaryContainer = TrafTonPalette.SecondarySoft,
    onSecondaryContainer = TrafTonPalette.Secondary,
    background = TrafTonPalette.BgMain,
    onBackground = TrafTonPalette.TextPrimary,
    surface = TrafTonPalette.Surface,
    onSurface = TrafTonPalette.TextPrimary,
    surfaceVariant = TrafTonPalette.SecondarySoft,
    onSurfaceVariant = TrafTonPalette.TextSecondary,
    outline = TrafTonPalette.Border,
    outlineVariant = TrafTonPalette.Border,
    error = TrafTonPalette.Error,
    onError = Color.White,
    errorContainer = TrafTonPalette.ErrorSoft,
    onErrorContainer = TrafTonPalette.Secondary
)

private val TrafTonTypography = Typography(
    headlineSmall = TextStyle(
        fontFamily = NunitoFontFamily,
        fontWeight = FontWeight.ExtraBold,
        fontSize = 24.sp,
        lineHeight = 32.sp,
        color = TrafTonPalette.TextPrimary
    ),
    titleLarge = TextStyle(
        fontFamily = NunitoFontFamily,
        fontWeight = FontWeight.ExtraBold,
        fontSize = 22.sp,
        lineHeight = 30.sp,
        color = TrafTonPalette.TextPrimary
    ),
    titleMedium = TextStyle(
        fontFamily = NunitoFontFamily,
        fontWeight = FontWeight.Bold,
        fontSize = 18.sp,
        lineHeight = 26.sp,
        color = TrafTonPalette.TextPrimary
    ),
    titleSmall = TextStyle(
        fontFamily = NunitoFontFamily,
        fontWeight = FontWeight.Bold,
        fontSize = 16.sp,
        lineHeight = 24.sp,
        color = TrafTonPalette.TextPrimary
    ),
    bodyLarge = TextStyle(
        fontFamily = NunitoFontFamily,
        fontWeight = FontWeight.Normal,
        fontSize = 16.sp,
        lineHeight = 24.sp,
        color = TrafTonPalette.TextPrimary
    ),
    bodyMedium = TextStyle(
        fontFamily = NunitoFontFamily,
        fontWeight = FontWeight.Medium,
        fontSize = 16.sp,
        lineHeight = 24.sp,
        color = TrafTonPalette.TextPrimary
    ),
    bodySmall = TextStyle(
        fontFamily = NunitoFontFamily,
        fontWeight = FontWeight.Normal,
        fontSize = 14.sp,
        lineHeight = 21.sp,
        color = TrafTonPalette.TextPrimary
    ),
    labelLarge = TextStyle(
        fontFamily = NunitoFontFamily,
        fontWeight = FontWeight.Bold,
        fontSize = 16.sp,
        lineHeight = 22.sp
    ),
    labelMedium = TextStyle(
        fontFamily = NunitoFontFamily,
        fontWeight = FontWeight.SemiBold,
        fontSize = 13.sp,
        lineHeight = 19.sp,
        color = TrafTonPalette.TextSecondary
    ),
    labelSmall = TextStyle(
        fontFamily = NunitoFontFamily,
        fontWeight = FontWeight.Medium,
        fontSize = 12.sp,
        lineHeight = 18.sp,
        color = TrafTonPalette.TextSecondary
    )
)

private val TrafTonShapes = Shapes(
    small = RoundedCornerShape(12.dp),   // --radius-sm
    medium = RoundedCornerShape(20.dp),  // --radius-md
    large = RoundedCornerShape(28.dp)    // --radius-lg
)

@Composable
fun TrafTonTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = TrafTonColorScheme,
        typography = TrafTonTypography,
        shapes = TrafTonShapes,
        content = content
    )
}
