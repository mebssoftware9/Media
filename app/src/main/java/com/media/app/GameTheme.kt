package com.media.app

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp

/** Via's colours: black ground, white text, teal for what is live. */
object Ink {
    val Ground = Color(0xFF000000)
    val Raised = Color(0xFF0E0F12)
    val Card = Color(0xFF15161A)
    val Line = Color(0x1FFFFFFF)
    val Fill = Color(0x14FFFFFF)
    val FillStrong = Color(0x24FFFFFF)
    val Text = Color(0xFFF4F5F7)
    val Dim = Color(0xFFA8AEBA)
    val Faint = Color(0xFF6B7080)
    val Accent = Color(0xFF2DD4BF)
    val OnAccent = Color(0xFF04201C)
    val Gold = Color(0xFFFFC857)
    val Flame = Color(0xFFFF8A3D)
    val Bad = Color(0xFFEF4444)
    val Good = Color(0xFF34D399)
}

val Inter = FontFamily(Font(R.font.inter_variable))

object Type {
    private fun t(size: Float, weight: FontWeight, tracking: Float = 0f, line: Float = 1.25f) = TextStyle(
        fontFamily = Inter, fontWeight = weight, fontSize = size.sp,
        letterSpacing = (tracking / size).em, lineHeight = (size * line).sp, color = Ink.Text
    )
    val Hero = t(44f, FontWeight.ExtraBold, -1.4f, 1.05f)
    val Title = t(26f, FontWeight.Bold, -0.6f, 1.15f)
    val Section = t(18f, FontWeight.SemiBold, -0.2f)
    val Body = t(15f, FontWeight.Normal, 0f, 1.4f)
    val Strong = t(15f, FontWeight.SemiBold, -0.1f)
    val Small = t(13f, FontWeight.Medium, 0f, 1.35f)
    val Micro = t(11f, FontWeight.SemiBold, 0.8f)
    val Number = t(20f, FontWeight.Bold, -0.3f)
}

@Composable
fun GameTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = darkColorScheme(
            primary = Ink.Accent, onPrimary = Ink.OnAccent,
            background = Ink.Ground, surface = Ink.Raised, onSurface = Ink.Text, onBackground = Ink.Text
        ),
        content = content
    )
}
