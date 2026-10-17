/**
 * HTML 复刻主题色、字体与 Theme。
 *
 * 边界：共享 UI 组件/主题；不含业务逻辑。
 */
package com.gtapp.gtmap.ui.theme

import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Shapes
import androidx.compose.ui.unit.dp
import androidx.compose.ui.graphics.Color
import androidx.compose.material3.Typography
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp
import android.app.Activity
import android.os.Build
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.platform.LocalContext

/** Shared palette for the HTML-replica screens. */
internal object HtmlReplicaColors {
    val Primary = Color(0xFF0066FF)
    val PrimaryDark = Color(0xFF0052CC)
    val SurfaceLight = Color(0xFFF2F4F7)
    val SurfaceDark = Color(0xFF111214)
    val CardLight = Color(0xFFFFFFFF)
    val CardDark = Color(0xFF202226)
    val PanelLight = Color.White
    val PanelDark = Color(0xFF1A1C20)
    val BorderLight = Color(0xFFE5E7EB)
    val BorderDark = Color(0x3DFFFFFF)
    val SubtitleLight = Color(0xFF6B7280)
    val SubtitleDark = Color(0xFF9CA3AF)
}

val Purple80 = Color(0xFFD0BCFF)
val PurpleGrey80 = Color(0xFFCCC2DC)
val Pink80 = Color(0xFFEFB8C8)

val Purple40 = Color(0xFF6650a4)
val PurpleGrey40 = Color(0xFF625b71)
val Pink40 = Color(0xFF7D5260)



// Set of Material typography styles to start with
val Typography = Typography(
    bodyLarge = TextStyle(
        fontFamily = FontFamily.Default,
        fontWeight = FontWeight.Normal,
        fontSize = 16.sp,
        lineHeight = 24.sp,
        letterSpacing = 0.5.sp
    )
    /* Other default text styles to override
    titleLarge = TextStyle(
        fontFamily = FontFamily.Default,
        fontWeight = FontWeight.Normal,
        fontSize = 22.sp,
        lineHeight = 28.sp,
        letterSpacing = 0.sp
    ),
    labelSmall = TextStyle(
        fontFamily = FontFamily.Default,
        fontWeight = FontWeight.Medium,
        fontSize = 11.sp,
        lineHeight = 16.sp,
        letterSpacing = 0.5.sp
    )
    */
)

private val DarkColorScheme = darkColorScheme(
    primary = HtmlReplicaColors.Primary,
    onPrimary = Color.White,
    secondary = HtmlReplicaColors.PrimaryDark,
    tertiary = Color(0xFF2BC4A8),
    background = HtmlReplicaColors.SurfaceDark,
    surface = HtmlReplicaColors.CardDark,
    onBackground = Color(0xFFE8EAED),
    onSurface = Color(0xFFE8EAED),
)

private val LightColorScheme = lightColorScheme(
    primary = HtmlReplicaColors.Primary,
    onPrimary = Color.White,
    secondary = HtmlReplicaColors.PrimaryDark,
    tertiary = Color(0xFF00897B),
    background = HtmlReplicaColors.SurfaceLight,
    surface = HtmlReplicaColors.CardLight,
    onBackground = Color(0xFF111827),
    onSurface = Color(0xFF111827),
)

@Composable
fun GTMAPTheme(
    darkTheme: Boolean = isSystemInDarkTheme(),
    // Dynamic color is available on Android 12+
    dynamicColor: Boolean = true,
    content: @Composable () -> Unit
) {
    val colorScheme = when {
        dynamicColor && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S -> {
            val context = LocalContext.current
            if (darkTheme) dynamicDarkColorScheme(context) else dynamicLightColorScheme(context)
        }

        darkTheme -> DarkColorScheme
        else -> LightColorScheme
    }

    MaterialTheme(
        colorScheme = colorScheme,
        typography = Typography,
        shapes = Shapes(
            extraSmall = RoundedCornerShape(10.dp),
            small = RoundedCornerShape(12.dp),
            medium = RoundedCornerShape(14.dp),
            large = RoundedCornerShape(18.dp),
            extraLarge = RoundedCornerShape(22.dp),
        ),
        content = content
    )
}
