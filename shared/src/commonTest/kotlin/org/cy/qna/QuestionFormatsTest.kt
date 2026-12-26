package org.cy.qna

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNull
import kotlin.test.assertSame
import kotlin.test.assertTrue
import kotlin.uuid.Uuid

class QuestionFormatsTest {
    private val multi = Question(CHOICE, "偶数", listOf(Option("二", true), Option("三"), Option("四", true)))
    private val paper = Bank(Uuid.generateV7(), "测验", 2, BankKind.Exam)
    private val exam = Study(listOf(paper), paper, StudyItems(List(2) { Item(multi) }), 0)

    @Test
    fun skippingRecordsZeroAndUnlocksOnlyForwardNavigation() {
        val draft = exam.respond(0)
        assertSame(draft, draft.turnPage(true))
        val skipped = draft.skip()
        assertEquals(0, skipped.answer)
        assertEquals(0, skipped.draft)
        assertEquals(1, skipped.answeredCount)
        assertEquals(0, skipped.bank.correctCount)
        assertSame(skipped, skipped.skip())
        assertSame(skipped, skipped.respond(2))
        assertSame(skipped, skipped.turnPage(false))
        val second = skipped.turnPage(true)
        assertEquals(1, second.position)
        assertSame(second, second.turnPage(false))
        val done = second.skip()
        assertTrue(done.examFinished)
        assertSame(done, done.turnPage(true))
        assertEquals(0, done.turnPage(false).answer)
        assertEquals(2, done.answeredCount)
        val early = second.finishExam()
        assertNull(early.answer)
        assertEquals(0, early.turnPage(false).answer)
    }

    @Test
    fun lastQuestionHasNoNextPageWhileConfirmingACorrectAnswer() {
        val confirming = exam.copy(position = paper.size - 1, answer = multi.correctMask)
        assertSame(confirming, confirming.turnPage(true))
    }

    @Test
    fun multipleChoiceTogglesUntilConfirmedAndScoresExactlyOnce() {
        val draft = exam.respond(2).respond(1).respond(1)
        assertEquals(4, draft.draft)
        assertNull(draft.answer)
        assertEquals(0, draft.answeredCount)
        assertSame(exam, exam.confirmChoices())
        assertEquals(exam, draft.respond(2))
        val short = draft.confirmChoices()
        assertEquals(0, short.position)
        assertEquals(0, short.bank.correctCount)
        assertEquals(4, short.answer)
        assertSame(short, short.respond(0))
        assertSame(short, short.confirmChoices())
        val excess =
            exam
                .respond(0)
                .respond(1)
                .respond(2)
                .confirmChoices()
        assertEquals(0, excess.bank.correctCount)
        val correct = draft.respond(0).confirmChoices()
        assertEquals(1, correct.bank.correctCount)
        assertEquals(1, correct.position)
        assertEquals(0, correct.draft)
        val done = correct.respond(0).finishExam()
        assertNull(done.answer)
        assertEquals(1, done.answeredCount)
        assertEquals(0, done.draft)
        assertEquals("二、四", multi.choiceText(checkNotNull(done.review(0).answer)))
    }

    @Test
    fun firstAndLastBitSurviveReorderingAndPreview() {
        val options = List(26) { Option(it.toString(), it == 0 || it == 25) }
        val question = multi.copy(options = options)
        assertEquals(33554433, question.correctMask)
        assertEquals("25、0", question.copy(options = options.reversed()).choiceText(question.correctMask))
        assertSame(exam, exam.preview())
        val learning = exam.copy(bank = paper.copy(kind = BankKind.Imported))
        assertEquals(0, learning.respond(0).preview().answer)
        assertEquals(learning, learning.respond(0).confirmChoices().focus(0))
    }

    @Test
    fun sixFormatsRoundTripAndSearchAnswers() {
        val rows =
            listOf(
                multi.copy(options = multi.options.take(2)),
                multi,
                Question(CHOICE, "判断", listOf(Option("正确", fixed = true), Option("错误", true, true))),
                Question(WRITTEN, "填空", kind = "fill", answers = Answers("四")),
                Question(WRITTEN, "解答", kind = "solution", answers = Answers("最终结果", "计算步骤")),
                Question(WRITTEN, "证明", kind = "proof", answers = Answers(full = "完整证明")),
            )
        val decoded = QuestionFile.read(QuestionFile.write(rows))
        assertEquals(rows, decoded)
        assertEquals(QuestionKind.entries, rows.map { it.format })
        assertTrue(rows[4].matches("步骤", "解答题"))
        assertEquals(MatchKind.Answer to "最终结果", rows[4].matchDetail("最终", "解答题", "…"))
    }

    @Test
    fun rejectsMixedPayloadsAndMissingWrittenAnswers() {
        val options = """"options":[{"text":"甲"},{"text":"乙","correct":true}]"""
        for (fields in listOf(
            """"type":1,$options,"kind":"fill"""",
            """"type":1,$options,"answers":null""",
            """"type":1,"options":[{"text":"正确","correct":true},{"text":"错误"}]""",
            """"type":2,"kind":"fill","options":[],"answers":{"direct":"甲"}""",
            """"type":2,"kind":"fill","answers":{"direct":"甲","full":"乙"}""",
            """"type":2,"kind":"fill","answers":{"direct":4}""",
            """"type":2,"kind":"proof","answers":{"direct":"甲"}""",
            """"type":2,"kind":"solution","answers":{"full":" "}""",
            """"type":2,"kind":"proof","answers":{"full":"证明","direct":null}""",
            """"type":2,"kind":"other","answers":{"full":"证明"}""",
        )) {
            assertFailsWith<IllegalArgumentException>(fields) { QuestionFile.read("""[{"stem":"题干",$fields}]""") }
        }
    }
}
