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

// ============================================================================
//  THE LOOK - midnight blue and near-black, electric blue and violet for
//  what is live, amber and gold kept for what is worth the most
//
//  Each lane has its colour for good: 1 electric blue, 2 violet, 3 amber,
//  4 cyan. Nothing else in the game uses those four as a fill, so a lane is
//  always its colour.
// ============================================================================

object Ink {
    /** Near-black: the ground under everything. */
    val Ground = Color(0xFF03050C)
    /** Midnight blue: the sky of the menus. */
    val Midnight = Color(0xFF07102B)
    val Deep = Color(0xFF0B1638)
    /** A panel over the world. */
    val Panel = Color(0xCC0A1230)
    val PanelSolid = Color(0xFF0C1533)
    val Raised = Color(0xFF111C40)
    val Line = Color(0x2E8FA8FF)
    val LineStrong = Color(0x557C9BFF)
    val Fill = Color(0x149FB4FF)
    val FillStrong = Color(0x269FB4FF)

    val Text = Color(0xFFEEF2FF)
    val Dim = Color(0xFF9AA6C8)
    val Faint = Color(0xFF5D6890)

    /** Electric blue: the primary accent. */
    val Electric = Color(0xFF2E7BFF)
    val ElectricBright = Color(0xFF6FA6FF)
    /** Violet: the second accent. */
    val Violet = Color(0xFF8B5CFF)
    val Amber = Color(0xFFFFB020)
    val Cyan = Color(0xFF22D3EE)
    /** High value only: stars, records, rewards. */
    val Gold = Color(0xFFFFC857)
    val GoldDeep = Color(0xFFE09A1F)

    val Good = Color(0xFF3BE0A0)
    val Bad = Color(0xFFFF4D6D)

    /** The four lanes. */
    val Lanes = arrayOf(Electric, Violet, Amber, Cyan)
    /** Each lane's colour, lighter, for a note's core. */
    val LanesBright = arrayOf(Color(0xFF9CC2FF), Color(0xFFC9B3FF), Color(0xFFFFDB8A), Color(0xFF9EF2FF))

    fun judgement(j: Judgement): Color = when (j) {
        Judgement.PERFECT -> Gold
        Judgement.GREAT -> ElectricBright
        Judgement.GOOD -> Good
        Judgement.MISS -> Bad
    }

    fun difficulty(d: Difficulty): Color = when (d) {
        Difficulty.EASY -> Cyan
        Difficulty.NORMAL -> Electric
        Difficulty.HARD -> Violet
    }
}

/** Inter at its real weights (the font is variable): no faked bold anywhere. */
val Inter = FontFamily(
    listOf(400, 500, 600, 700, 800, 900).map { Font(R.font.inter_variable, FontWeight(it)) }
)

object Type {
    private fun t(size: Float, weight: Int, tracking: Float = 0f, line: Float = 1.25f) = TextStyle(
        fontFamily = Inter, fontWeight = FontWeight(weight), fontSize = size.sp,
        letterSpacing = (tracking / size).em, lineHeight = (size * line).sp, color = Ink.Text
    )
    /** The level's name on its own screen. */
    val Display = t(46f, 900, -1.2f, 1.0f)
    val Hero = t(36f, 900, -0.8f, 1.05f)
    val Title = t(24f, 800, -0.4f, 1.15f)
    val Section = t(17f, 700, -0.1f)
    val Body = t(15f, 400, 0f, 1.4f)
    val Strong = t(15f, 600, 0f)
    val Small = t(13f, 500, 0f, 1.35f)
    /** Upper-case labels, spaced out: LEVEL 01, DAILY CHALLENGES. */
    val Label = t(11f, 700, 1.6f)
    val LabelBig = t(13f, 800, 2.2f)
    val Number = t(22f, 800, -0.3f)
    val NumberBig = t(30f, 900, -0.6f)
    val Button = t(16f, 800, 1.2f)
}

@Composable
fun GameTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = darkColorScheme(
            primary = Ink.Electric, onPrimary = Color.White,
            secondary = Ink.Violet,
            background = Ink.Ground, surface = Ink.PanelSolid, onSurface = Ink.Text, onBackground = Ink.Text
        ),
        content = content
    )
}
