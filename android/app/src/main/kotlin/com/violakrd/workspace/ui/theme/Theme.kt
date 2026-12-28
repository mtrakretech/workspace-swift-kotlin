package com.violakrd.workspace.ui.theme

import android.content.Context
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialExpressiveTheme
import androidx.compose.material3.MotionScheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.PlatformTextStyle
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.LineHeightStyle
import androidx.compose.ui.text.style.TextDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/** The workspace is dark for everyone, with one cream accent. Designs are yellow and reels are red wherever they appear. */
object Viola {
    val night = Color(0xFF0B0B0B)
    val raised = Color(0xFF17191C)
    val raisedLow = Color(0xFF101113)
    val inset = Color(0x0DFFFFFF)
    val line = Color(0x24FFFFFF)
    val lineSoft = Color(0x12FFFFFF)
    val text = Color(0xFFF5F5F5)
    val quiet = Color(0xFFA6A6A6)
    val faint = Color(0xFF7C7C7C)
    val cream = Color(0xFFF4E8BE)
    val creamPressed = Color(0xFFE8D99F)
    val onCream = Color(0xFF12100E)
    val design = Color(0xFFFACC15)
    val reel = Color(0xFFFB4B55)
    val done = Color(0xFF10B981)
    val late = Color(0xFFFF6B5C)
}

private val colors = darkColorScheme(
    primary = Viola.cream, onPrimary = Viola.onCream, primaryContainer = Color(0xFF3A3423), onPrimaryContainer = Viola.cream,
    secondary = Color(0xFFC2C2C2), onSecondary = Viola.night, secondaryContainer = Color(0xFF26282B), onSecondaryContainer = Viola.text,
    tertiary = Viola.design, onTertiary = Viola.onCream,
    background = Viola.night, onBackground = Viola.text,
    surface = Viola.night, onSurface = Viola.text, surfaceVariant = Viola.raised, onSurfaceVariant = Viola.quiet,
    surfaceContainerLowest = Viola.night, surfaceContainerLow = Color(0xFF141517), surfaceContainer = Viola.raised,
    surfaceContainerHigh = Color(0xFF1D1F22), surfaceContainerHighest = Color(0xFF26282B),
    outline = Color(0xFF4A4A4A), outlineVariant = Color(0xFF2C2C2C),
    error = Viola.late, onError = Viola.night, errorContainer = Color(0xFF43191A), onErrorContainer = Color(0xFFFFD9D5),
)

private val shapes = Shapes(
    extraSmall = RoundedCornerShape(10.dp), small = RoundedCornerShape(14.dp), medium = RoundedCornerShape(20.dp),
    large = RoundedCornerShape(26.dp), extraLarge = RoundedCornerShape(34.dp),
)

/**
 * Viola Eng for Latin and Viola Krd for Kurdish and Arabic. tools/fetch-fonts.sh puts the files into the app before a
 * build; without them the phone's own fonts stand in.
 */
@Immutable
class Brand(val latin: FontFamily, val arabic: FontFamily)

val LocalBrand = staticCompositionLocalOf { Brand(FontFamily.Default, FontFamily.Default) }

private fun brandOf(context: Context): Brand {
    val here = context.assets.list("fonts").orEmpty().toSet()
    fun family(vararg files: Pair<String, FontWeight>): FontFamily {
        val fonts = files.filter { "${it.first}.ttf" in here }.map { (name, weight) -> Font("fonts/$name.ttf", context.assets, weight) }
        return if (fonts.size == files.size) FontFamily(fonts) else FontFamily.Default
    }
    return Brand(
        latin = family(
            "ViolaEng-Light" to FontWeight.Light, "ViolaEng-Regular" to FontWeight.Normal, "ViolaEng-Medium" to FontWeight.Medium,
            "ViolaEng-SemiBold" to FontWeight.SemiBold, "ViolaEng-Bold" to FontWeight.Bold,
        ),
        arabic = family("ViolaKrd-Regular" to FontWeight.Normal, "ViolaKrd-Bold" to FontWeight.Bold),
    )
}

private fun typography(family: FontFamily): Typography {
    fun style(size: Int, line: Int, weight: FontWeight, spacing: Double = 0.0) = TextStyle(
        fontFamily = family, fontSize = size.sp, lineHeight = line.sp, fontWeight = weight, letterSpacing = spacing.sp,
        // Each paragraph goes the way its own first letter goes, so Kurdish reads from the right inside an English screen.
        textDirection = TextDirection.Content,
        platformStyle = PlatformTextStyle(includeFontPadding = false),
        lineHeightStyle = LineHeightStyle(LineHeightStyle.Alignment.Center, LineHeightStyle.Trim.None),
    )
    return Typography(
        displayLarge = style(56, 60, FontWeight.Light, -1.0), displayMedium = style(44, 48, FontWeight.Light, -0.6), displaySmall = style(34, 40, FontWeight.Medium, -0.4),
        headlineLarge = style(30, 36, FontWeight.SemiBold, -0.3), headlineMedium = style(26, 32, FontWeight.SemiBold, -0.2), headlineSmall = style(22, 28, FontWeight.SemiBold),
        titleLarge = style(20, 26, FontWeight.SemiBold), titleMedium = style(16, 22, FontWeight.SemiBold), titleSmall = style(14, 20, FontWeight.SemiBold),
        bodyLarge = style(16, 24, FontWeight.Normal), bodyMedium = style(14, 21, FontWeight.Normal), bodySmall = style(12, 17, FontWeight.Normal),
        labelLarge = style(15, 20, FontWeight.SemiBold), labelMedium = style(12, 16, FontWeight.Medium), labelSmall = style(11, 14, FontWeight.Medium),
    )
}

@Composable
fun ViolaTheme(content: @Composable () -> Unit) {
    val context = LocalContext.current
    val brand = remember { brandOf(context) }
    CompositionLocalProvider(LocalBrand provides brand) {
        MaterialExpressiveTheme(
            colorScheme = colors,
            motionScheme = MotionScheme.expressive(),
            shapes = shapes,
            typography = remember(brand) { typography(brand.latin) },
            content = content,
        )
    }
}
