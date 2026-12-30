package com.my.interview.domain

import org.junit.Assert.assertEquals
import org.junit.Test

class AnswerParserTest {

    private fun letters(vararg c: Char) = ParsedAnswer.Letters(c.toList())

    @Test
    fun singleLetter() {
        assertEquals(letters('D'), AnswerParser.parse("D"))
        assertEquals(letters('B'), AnswerParser.parse("  b \n"))
        assertEquals(letters('E'), AnswerParser.parse("E"))
    }

    @Test
    fun punctuationAndQuotesAreRemoved() {
        assertEquals(letters('A'), AnswerParser.parse("A."))
        assertEquals(letters('C'), AnswerParser.parse("\"C\""))
        assertEquals(letters('B'), AnswerParser.parse("(B)"))
    }

    @Test
    fun jsonWrapperIsRemoved() {
        assertEquals(letters('A'), AnswerParser.parse("""{"answer":"A"}"""))
        assertEquals(letters('A', 'C'), AnswerParser.parse("""{"answer":"A,C"}"""))
        assertEquals(letters('B', 'D'), AnswerParser.parse("""{"answer":["B","D"]}"""))
        assertEquals(letters('C'), AnswerParser.parse("```json\n{\"answer\": \"C\"}\n```"))
    }

    @Test
    fun twoAnswersWithCommaAndOr() {
        assertEquals(letters('A', 'C'), AnswerParser.parse("A, C"))
        assertEquals(letters('A', 'C'), AnswerParser.parse("A and C"))
        assertEquals(letters('B', 'D'), AnswerParser.parse("B & D"))
    }

    @Test
    fun threeAnswersAreKeptSoTheTextCanBeShown() {
        val parsed = AnswerParser.parse("A,B,C") as ParsedAnswer.Letters
        assertEquals("A,B,C", parsed.label)
        assertEquals(listOf('A', 'B', 'C'), parsed.letters)
    }

    @Test
    fun repeatedLettersCountOnce() {
        assertEquals(letters('A'), AnswerParser.parse("A, A"))
    }

    @Test
    fun sentencesAreLongTextNeverGuessed() {
        assertEquals(ParsedAnswer.LongText("The answer is C"), AnswerParser.parse("The answer is C"))
        assertEquals(ParsedAnswer.LongText("A and C are correct"), AnswerParser.parse("A and C are correct"))
    }

    @Test
    fun lettersOutsideAToEAreText() {
        assertEquals(ParsedAnswer.LongText("F"), AnswerParser.parse("F"))
        assertEquals(ParsedAnswer.LongText("True"), AnswerParser.parse("True"))
        assertEquals(ParsedAnswer.LongText("AC"), AnswerParser.parse("AC"))
    }

    @Test
    fun jsonWithoutAnswerKeyIsText() {
        assertEquals(ParsedAnswer.LongText("""{"result":"A"}"""), AnswerParser.parse("""{"result":"A"}"""))
    }

    @Test
    fun emptyThingsAreEmpty() {
        assertEquals(ParsedAnswer.Empty, AnswerParser.parse(null))
        assertEquals(ParsedAnswer.Empty, AnswerParser.parse("   "))
        assertEquals(ParsedAnswer.Empty, AnswerParser.parse("""{"answer":""}"""))
        assertEquals(ParsedAnswer.Empty, AnswerParser.parse("""{"answer":null}"""))
    }

    @Test
    fun storedText() {
        assertEquals("A,C", AnswerParser.storedText(letters('A', 'C')))
        assertEquals("because", AnswerParser.storedText(ParsedAnswer.LongText("because")))
        assertEquals(null, AnswerParser.storedText(ParsedAnswer.Empty))
    }
}
