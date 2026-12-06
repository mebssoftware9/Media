package com.media.app

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp

// ============================================================================
//  THE LOOK - neon over a night sky: electric blue, violet and magenta for
//  what is live, cyan edges, gold kept for what is worth the most; Exo 2
//  heavy italic for the game's voice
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

    val Text = Color(0xFFF4F2FF)
    /** Lavender: second lines, never grey. */
    val Dim = Color(0xFFC3C2F5)
    val Faint = Color(0xFF8E92D8)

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

    /** Neon magenta and pink: the title's colours, the brightest edges. */
    val Magenta = Color(0xFFE040FB)
    val Pink = Color(0xFFFF4FD8)
    /** The glossy button: blue into violet into magenta. */
    val Glossy = listOf(Color(0xFF2F6BFF), Color(0xFF7C3AED), Color(0xFFD946EF))
    /** A neon edge, round a panel: cyan, violet, magenta. */
    val Edge = listOf(Color(0xFF22D3EE), Color(0xFF8B5CF6), Color(0xFFE040FB))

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

/** Inter at its real weights (the font is variable): no faked bold anywhere. Body text. */
val Inter = FontFamily(
    listOf(400, 500, 600, 700, 800, 900).map { Font(R.font.inter_variable, FontWeight(it)) }
)

/**
 * Exo 2 (SIL OFL, assets/licenses): the game's voice. Heavy italic for
 * titles, buttons and big numbers; bold upright for labels.
 */
val Exo = FontFamily(
    Font(R.font.exo2_bold, FontWeight(700)),
    Font(R.font.exo2_bold_italic, FontWeight(700), FontStyle.Italic),
    Font(R.font.exo2_extrabold_italic, FontWeight(800), FontStyle.Italic),
    Font(R.font.exo2_black_italic, FontWeight(900), FontStyle.Italic)
)

object Type {
    private fun t(size: Float, weight: Int, tracking: Float = 0f, line: Float = 1.25f) = TextStyle(
        fontFamily = Inter, fontWeight = FontWeight(weight), fontSize = size.sp,
        letterSpacing = (tracking / size).em, lineHeight = (size * line).sp, color = Ink.Text
    )
    private fun exo(size: Float, weight: Int, italic: Boolean, tracking: Float = 0f, line: Float = 1.15f) = TextStyle(
        fontFamily = Exo, fontWeight = FontWeight(weight), fontStyle = if (italic) FontStyle.Italic else FontStyle.Normal,
        fontSize = size.sp, letterSpacing = (tracking / size).em, lineHeight = (size * line).sp, color = Ink.Text,
        shadow = Shadow(Color(0x9910052E), Offset(0f, 3f), 8f)
    )
    /** The level's name on its own screen. */
    val Display = exo(46f, 900, true, 0f, 1.0f)
    val Hero = exo(40f, 900, true, 0f, 1.05f)
    val Title = exo(25f, 900, true, 0.2f, 1.15f)
    val Section = exo(18f, 800, true, 0.2f)
    val Body = t(15f, 400, 0f, 1.4f)
    val Strong = t(15f, 700, 0f)
    val Small = t(13f, 500, 0f, 1.35f)
    /** Upper-case labels: LEVEL 01, CAMPAIGN. */
    val Label = exo(12f, 700, false, 0.9f)
    val LabelBig = exo(16f, 700, false, 1.1f)
    /** A heading over a group: DAILY CHALLENGES. */
    val Heading = exo(18f, 800, true, 0.4f)
    val Number = exo(22f, 800, true, 0f)
    val NumberBig = exo(30f, 900, true, 0f)
    val Button = exo(22f, 900, true, 1.0f)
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
