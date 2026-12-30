package com.my.interview.ui.theme

import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.luminance
import com.my.interview.domain.ParsedAnswer

/** Soft answer colours (see requirements/SCREEN_SPECS.md). */
object AnswerColors {
    private val lightLetters = mapOf(
        'A' to Color(0xFFE57C7C),
        'B' to Color(0xFF6FBF8B),
        'C' to Color(0xFF6B97E6),
        'D' to Color(0xFFE8C75A),
        'E' to Color(0xFF3F444D),
    )
    private val darkLetters = mapOf(
        'A' to Color(0xFFD96B6B),
        'B' to Color(0xFF5BAE7A),
        'C' to Color(0xFF5A86D6),
        'D' to Color(0xFFD9B64A),
        'E' to Color(0xFF2E3239),
    )

    fun letter(letter: Char, dark: Boolean): Color =
        (if (dark) darkLetters else lightLetters).getValue(letter)

    fun waiting(dark: Boolean) = if (dark) Color(0xFF5C626B) else Color(0xFFB5BAC2)
    fun failed(dark: Boolean) = if (dark) Color(0xFF4A4F57) else Color(0xFF9AA0A9)
    fun violet(dark: Boolean) = if (dark) Color(0xFF7A6BAA) else Color(0xFF9B8CC9)

    /** Solid for one answer, a hard 45-degree split for two. Further answers get no colour. */
    fun brush(answer: ParsedAnswer.Letters, dark: Boolean): Brush {
        val first = letter(answer.letters[0], dark)
        if (answer.letters.size == 1) return SolidColor(first)
        val second = letter(answer.letters[1], dark)
        return Brush.linearGradient(
            0.5f to first, 0.5f to second,
            start = Offset.Zero, end = Offset(Float.POSITIVE_INFINITY, Float.POSITIVE_INFINITY),
        )
    }

    /** Black or white, whichever reads better on [background]. */
    fun textOn(background: Color): Color = if (background.luminance() > 0.45f) Color(0xFF14171C) else Color.White

    /** Text colour for a letter answer; for a split fill it uses the first colour's contrast. */
    fun textOn(answer: ParsedAnswer.Letters, dark: Boolean): Color = textOn(letter(answer.letters[0], dark))
}
