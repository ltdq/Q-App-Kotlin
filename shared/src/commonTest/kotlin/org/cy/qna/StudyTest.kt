package org.cy.qna

import androidx.compose.runtime.State
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNull
import kotlin.test.assertSame
import kotlin.test.assertTrue
import kotlin.uuid.Uuid

class StudyTest {
    private val options = listOf(Option("甲"), Option("乙", true))
    private val question = Question(CHOICE, "题干", options, "**解析**")
    private val bank = Bank(Uuid.generateV7(), "题库", 8)
    private val study = Study(listOf(bank), bank, StudyItems(List(8) { Item(question.copy(stem = "题干 $it")) }), 0)

    private fun exam(): Study {
        val paper = bank.copy(kind = BankKind.Exam)
        return study.copy(banks = listOf(paper), bank = paper)
    }

    @Test
    fun examLocksMistakesAndOnlyAdvancesAfterAnAnswer() {
        val start = exam()
        assertSame(start, start.respond(-1))
        assertSame(start, start.nextAfterMistake())
        assertSame(start, start.focus(3))
        val second = start.respond(1)
        assertEquals(1, second.position)
        assertNull(second.answer)
        assertEquals(1, second.banks.single().correctCount)
        assertSame(second, second.focus(0))
        assertSame(second, second.focus(start.current.id))
        val missed = second.respond(0)
        assertEquals(1, missed.position)
        assertEquals(1, missed.answer)
        assertSame(missed, missed.respond(1))
        val third = missed.nextAfterMistake()
        assertNull(third.answer)
        assertEquals(2, third.position)
        assertEquals(1, third.bank.correctCount)
        assertSame(start.items, third.items)
    }

    @Test
    fun finalExamAnswerIsScoredOnlyOnceAndNeverWrapsAround() {
        var last = exam()
        repeat(study.items.lastIndex) { last = last.respond(1) }
        for (answer in options.indices) {
            val result = last.respond(answer)
            assertTrue(result.examFinished)
            assertEquals(1 shl answer, result.answer)
            assertEquals(result.items.size, result.answeredCount)
            assertEquals(if (options[answer].correct) result.items.size else result.items.lastIndex, result.bank.correctCount)
            assertSame(result, result.respond(1))
            assertSame(result, result.nextAfterMistake())
            assertSame(result, result.focus(0))
            assertEquals(2, result.review(0).answer)
            assertEquals(result, result.review(0).review(result.items.lastIndex))
        }
    }

    @Test
    fun earlySubmissionOpensTheWholePaperWithoutInventingAnswers() {
        val missed = exam().respond(1).respond(0)
        assertEquals(2, missed.answeredCount)
        assertSame(missed, missed.review(0))
        val done = missed.finishExam()
        val third = missed.nextAfterMistake().finishExam()
        assertEquals(2, third.position)
        assertNull(third.answer)
        assertEquals(done, third.review(1))
        assertTrue(done.examFinished)
        assertEquals(1, done.position)
        assertEquals(1, done.answer)
        val first = done.review(0)
        assertEquals(0, first.position)
        assertEquals(2, first.answer)
        assertEquals(1, first.bank.correctCount)
        assertSame(first, first.respond(0))
        assertSame(first, first.nextAfterMistake())
        assertSame(first, first.finishExam())
        assertEquals(third, first.review(2))
        val last = first.review(first.items.lastIndex)
        assertEquals(first.items.lastIndex, last.position)
        assertNull(last.answer)
        assertEquals(2, last.answeredCount)
        assertSame(last, last.respond(1))
        assertSame(last, last.review(first.items.size))
        assertSame(first, first.review(-1))
        assertEquals(done, first.review(1))
    }

    @Test
    fun submittingAnEmptyPaperDoesNotInventAnAnswer() {
        val done = exam().finishExam()
        assertTrue(done.examFinished)
        assertEquals(0, done.answeredCount)
        assertNull(done.answer)
        assertSame(done, done.review(0))
        val next = done.review(1)
        assertEquals(1, next.position)
        assertNull(next.answer)
        assertSame(next, next.respond(0))
        assertSame(done, done.respond(1))
        assertSame(study, study.finishExam())
        assertSame(study, study.review(1))
    }

    @Test
    fun practiceStopsAtBothEndsWithoutResettingAnswers() {
        for (kind in listOf(BankKind.Imported, BankKind.Favorite)) {
            val first = study.copy(bank = bank.copy(kind = kind)).preview()
            assertSame(first, first.turnPage(false))
            assertEquals(1, first.turnPage(true).position)
            val last = first.focus(first.items.lastIndex).respond(0)
            assertSame(last, last.turnPage(true))
            assertEquals(last.position - 1, last.turnPage(false).position)
        }
    }

    @Test
    fun ordinaryStudyKeepsManualNavigationAndAnswerPreview() {
        for (kind in listOf(BankKind.Imported, BankKind.Favorite)) {
            val page = study.copy(bank = bank.copy(kind = kind))
            assertEquals(0, page.preview().answer)
            val answered = page.respond(1)
            assertEquals(0, answered.position)
            assertEquals(2, answered.answer)
            assertEquals(page, answered.focus(0))
        }
    }

    @Test
    fun collapsingRailKeepsTheTitleMovingInOneDirectionToTheLastPixel() {
        val progress =
            object : State<Float> {
                override var value = 1f
            }
        val rail = RailPosition(progress, width = 861, button = 121)
        var previous = 861
        for (step in 999 downTo 0) {
            progress.value = step / 1000f
            val left = rail.titleOffset
            assertTrue(left in 121..previous)
            previous = left
        }
        assertEquals(121, previous)
    }

    @Test
    fun retryHidesTheExplanationAndKeepsTheBookmark() {
        val listId = Uuid.generateV7()
        val item = study.current.copy(listIds = setOf(listId))
        val missed = study.copy(items = StudyItems(listOf(item) + study.items.drop(1)), answer = 0)
        val retry = missed.focus(0)
        assertNull(retry.answer)
        assertTrue(retry.current.saved)
        assertEquals(setOf(listId), retry.current.listIds)
        assertEquals(study.current.question, retry.current.question)
    }

    @Test
    fun navigatingResetsAnswerAndKeepsSourceOrder() {
        var page = study
        for (position in study.items.indices) {
            page = page.copy(answer = 1).focus(position)
            assertEquals(study.items[position], page.current)
            assertNull(page.answer)
        }
    }

    @Test
    fun uuidNavigationSharesThePrefetchedIndexAcrossAnswers() {
        val answered = study.copy(answer = 1)
        val last = answered.items.last()
        val focused = answered.focus(last.id)
        assertSame(study.items, focused.items)
        assertSame(last, focused.items[last.id])
        assertEquals(study.items.lastIndex, focused.position)
        assertNull(focused.answer)
    }

    @Test
    fun optionalAnalysisAndIncorrectFlagCanBeOmitted() {
        val input = """[{"type":1,"stem":"题干","options":[{"text":"甲"},{"text":"乙","correct":true}]}]"""
        assertEquals(question.copy(analysis = ""), QuestionFile.read(input).single())
    }

    @Test
    fun fixedIsAnOptionalBooleanOnEachOption() {
        val input =
            """
            [{"type":1,"stem":"题干","options":[
                {"text":"20 以上"},
                {"text":"甲","fixed":false},
                {"text":"上述都不对","correct":true,"fixed":true}
            ]}]
            """.trimIndent()
        val decoded = QuestionFile.read(input)
        assertEquals(listOf(false, false, true), decoded.single().options.map { it.fixed })
        val exported = QuestionFile.write(decoded)
        assertTrue("\"fixed\": false" !in exported)
        assertEquals(decoded, QuestionFile.read(exported))
        for (invalid in listOf("\"true\"", "1", "null")) {
            assertFailsWith<IllegalArgumentException> { QuestionFile.read(input.replace("\"fixed\":true", "\"fixed\":$invalid")) }
        }
    }

    @Test
    fun rejectsTextualTypesAndQuestionIds() {
        val body = """"stem":"题干","options":[{"text":"甲"},{"text":"乙","correct":true}]"""
        assertFailsWith<IllegalArgumentException> { QuestionFile.read("""[{"type":"单选题",$body}]""") }
        assertFailsWith<IllegalArgumentException> { QuestionFile.read("""[{"type":"1",$body}]""") }
        assertFailsWith<IllegalArgumentException> { QuestionFile.read("""[{"id":1,"type":1,$body}]""") }
    }

    @Test
    fun exportedQuestionsUseNumericTypesWithoutIds() {
        val copy = listOf(question, question)
        val json = QuestionFile.write(copy)
        assertTrue("\"id\"" !in json)
        assertTrue("\"type\": 1" in json)
        assertEquals(copy, QuestionFile.read(json))
    }

    @Test
    fun searchesNumbersAsText() {
        val item = question.copy(topic = "IP 地址", stem = "IPv4 地址有 32 位吗？")
        assertTrue(item.matches("32", "单选题"))
        assertTrue(item.matches("ip 地址", "单选题"))
        assertTrue(!item.matches("1", "单选题"))
    }

    @Test
    fun searchesQuestionContentWithoutIds() {
        val item = question.copy(topic = "知识点", analysis = "分析".repeat(40) + "CPU 时钟")
        for (query in listOf("知识", "题干", "乙", "cpu", "单选题")) {
            assertTrue(item.matches(query, "单选题"))
        }
        assertTrue(item.matchDetail("cpu", "单选题", "…").second.contains("CPU 时钟"))
        assertEquals(MatchKind.Option to "乙", item.matchDetail("乙", "单选题", "…"))
        assertTrue(!item.matches(study.current.id.toString(), "单选题"))
    }

    @Test
    fun rejectsMalformedOrAmbiguousQuestions() {
        val invalid =
            listOf(
                question.copy(stem = ""),
                question.copy(type = 0),
                question.copy(type = 2),
                question.copy(options = options.map { it.copy(correct = false) }),
                question.copy(options = options + Option(" ")),
            )
        invalid.forEach { q ->
            assertFailsWith<IllegalArgumentException> { QuestionFile.read(QuestionFile.write(listOf(q))) }
        }
    }
}
