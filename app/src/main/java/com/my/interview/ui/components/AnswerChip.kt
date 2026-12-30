package com.my.interview.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.my.interview.domain.ParsedAnswer
import com.my.interview.ui.theme.AnswerColors

/** Small colour chip for one answer: a tiny label ("Img", "Claude"...) over the letter. [answer] null shows a dash. */
@Composable
fun AnswerChip(label: String, answer: ParsedAnswer?, modifier: Modifier = Modifier) {
    val dark = isSystemInDarkTheme()
    val brush: Brush
    val text: Color
    val shown: String
    when (answer) {
        is ParsedAnswer.Letters -> {
            brush = AnswerColors.brush(answer, dark)
            text = AnswerColors.textOn(answer, dark)
            shown = answer.label
        }
        is ParsedAnswer.LongText -> {
            brush = SolidColor(AnswerColors.violet(dark))
            text = AnswerColors.textOn(AnswerColors.violet(dark))
            // The reply was a sentence, not letters: show how it starts instead of a meaningless "text".
            shown = answer.text.trim().let { if (it.length > 6) it.take(6) + "…" else it }
        }
        else -> {
            brush = SolidColor(AnswerColors.failed(dark))
            text = AnswerColors.textOn(AnswerColors.failed(dark))
            shown = "-"
        }
    }
    Column(
        modifier = modifier
            .defaultMinSize(minWidth = 44.dp)
            .clip(RoundedCornerShape(10.dp))
            .background(brush)
            .padding(horizontal = 6.dp, vertical = 3.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text(label, color = text.copy(alpha = 0.85f), fontSize = 9.sp, maxLines = 1)
        Text(shown, color = text, fontWeight = FontWeight.Bold, fontSize = 14.sp, maxLines = 1)
    }
}
