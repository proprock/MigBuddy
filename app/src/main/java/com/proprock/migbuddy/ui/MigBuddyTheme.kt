package com.proprock.migbuddy.ui

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.proprock.migbuddy.R

// Palette follows MigAppka so the companion feels familiar; its logo and artwork are not used.
private val BrandRed = Color(0xFFC83E27)
private val BrandOrange = Color(0xFFE28527)

private val LightColors = lightColorScheme(
    primary = BrandRed,
    onPrimary = Color.White,
    tertiary = BrandOrange,
    background = Color(0xFFF3F4FA),
    onBackground = Color(0xFF1E1E1E),
    surface = Color.White,
    onSurface = Color(0xFF1E1E1E),
    surfaceContainer = Color.White,
    onSurfaceVariant = Color(0xFF66676D),
    outline = Color(0xFF85868C),
    outlineVariant = Color(0xFFC9CAD0),
    error = Color(0xFFB3301B),
)

private val DarkColors = darkColorScheme(
    primary = BrandRed,
    onPrimary = Color.White,
    tertiary = BrandOrange,
    background = Color(0xFF15161A),
    onBackground = Color(0xFFECECF1),
    surface = Color(0xFF24252B),
    onSurface = Color(0xFFECECF1),
    surfaceContainer = Color(0xFF24252B),
    onSurfaceVariant = Color(0xFFB4B5BD),
    outline = Color(0xFF8E8F97),
    outlineVariant = Color(0xFF484952),
    error = Color(0xFFFF9C87),
)

private val MigBuddyShapes = Shapes(small = RoundedCornerShape(8.dp), medium = RoundedCornerShape(12.dp), large = RoundedCornerShape(16.dp))

// Poppins has no Cyrillic glyphs, so Russian text falls back to the system font.
private val Poppins = FontFamily(
    Font(R.font.poppins_regular, FontWeight.Normal),
    Font(R.font.poppins_semibold, FontWeight.SemiBold),
)

// Only the styles used by the app are customized.
private val MigBuddyTypography = Typography().run {
    copy(
        titleLarge = titleLarge.copy(fontFamily = Poppins, fontWeight = FontWeight.SemiBold),
        titleMedium = titleMedium.copy(fontFamily = Poppins, fontWeight = FontWeight.SemiBold, letterSpacing = 0.sp),
        bodyLarge = bodyLarge.copy(fontFamily = Poppins, letterSpacing = 0.sp),
        bodyMedium = bodyMedium.copy(fontFamily = Poppins, letterSpacing = 0.sp),
        labelLarge = labelLarge.copy(
            fontFamily = Poppins, fontWeight = FontWeight.Normal, letterSpacing = 0.sp, fontSize = 16.sp, lineHeight = 24.sp,
        ),
    )
}

@Composable
fun MigBuddyTheme(dark: Boolean = isSystemInDarkTheme(), content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = if (dark) DarkColors else LightColors,
        shapes = MigBuddyShapes,
        typography = MigBuddyTypography,
        content = content,
    )
}
