package com.gtapp.gtmap.ui.theme

import androidx.compose.ui.graphics.Color
import androidx.compose.material3.Typography
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp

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

