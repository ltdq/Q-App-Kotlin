package org.cy.qna

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import kotlin.random.Random

@RunWith(AndroidJUnit4::class)
class ExamTest {
    @get:Rule
    val directory = TemporaryFolder(InstrumentationRegistry.getInstrumentation().targetContext.cacheDir)

    private val questions =
        List(12) { index ->
            val options = List(2 + index % 5) { Option("选项 $index-$it", correct = it == index % 2) }
            Question(CHOICE, "练习题 $index", options, "解析 $index")
        }
    private val source = QuestionFile.write(questions)

    @Test
    fun fullExamReusesIdsAndShufflesOptionsTogetherWithTheirAnswers() {
        Library(":memory:").use { db ->
            db.initialize()
            val original = db.importBank(source, "测验题库")
            val bank = original.bank
            val exam = db.createExam("全卷", bank.id, random = Random(12))
            assertTrue(exam.isExam)
            assertFalse(exam.isList)
            assertEquals(0, exam.correctCount)
            assertEquals(bank.size, exam.size)
            assertEquals(bank, db.load()?.bank)
            val paper = db.select(exam.id)
            assertEquals(0, paper.position)
            val ids = paper.items.map { it.id }
            val originalIds = original.items.map { it.id }
            assertEquals(originalIds.toSet(), ids.toSet())
            assertTrue(ids != originalIds)
            assertTrue(paper.items.any { it.question.options != original.items[it.id].question.options })
            for (item in paper.items) {
                val question = original.items[item.id].question
                assertEquals(question.options.toSet(), item.question.options.toSet())
                assertEquals(question.options.size, item.question.options.size)
                assertEquals(question.stem, item.question.stem)
            }
            assertThrows(IllegalArgumentException::class.java) { db.exportBank(exam.id) }
            assertEquals(source, db.exportBank(bank.id))
        }
    }

    @Test
    fun fixedSlotsSurviveCachedAndUncachedDrawsAndReview() {
        val path = directory.newFile("fixed.db").absolutePath
        val mixed = List(26) { Option("选项 $it", correct = it == 2, fixed = it == 0 || it == 8 || it == 25) }
        val pinned = listOf(Option("甲"), Option("乙"), Option("丙"), Option("上述皆是", correct = true, fixed = true))
        val data =
            listOf(
                Question(CHOICE, "间隔固定", mixed),
                Question(CHOICE, "末项固定", pinned),
                Question(CHOICE, "全部固定", pinned.map { it.copy(fixed = true) }),
                Question(CHOICE, "仅一项可移动", pinned.mapIndexed { i, option -> option.copy(fixed = i != 1) }),
            )
        val (original, cached) =
            Library(path).use { db ->
                db.initialize()
                val study = db.importBank(QuestionFile.write(data), "固定选项")
                val paper = db.select(db.createExam("甲", study.bank.id, random = Random(19)).id)
                for (item in paper.items) {
                    val before = study.items[item.id].question.options
                    val after = item.question.options
                    assertEquals(before.size, after.size)
                    assertEquals(before.toSet(), after.toSet())
                    before.forEachIndexed { i, option -> if (option.fixed) assertEquals(option, after[i]) }
                }
                assertTrue(paper.items[study.items.first().id].question.options != mixed)
                study to paper
            }

        Library(path).use { db ->
            assertEquals(cached, db.initialize())
            val exam = db.createExam("乙", original.bank.id, random = Random(19))
            var paper = db.select(exam.id)
            assertEquals(cached.items, paper.items)
            assertEquals(data, QuestionFile.read(db.exportBank(original.bank.id)))
            for (item in paper.items) {
                val answer =
                    original.items[item.id]
                        .question.options
                        .single { it.correct }
                paper = paper.respond(item.question.options.indexOf(answer))
                db.saveProgress(paper)
            }
        }

        Library(path).use { db ->
            val done = checkNotNull(db.initialize())
            assertTrue(done.examFinished)
            assertEquals(data.size, done.bank.correctCount)
            assertEquals(cached.items, done.items)
            done.items.forEachIndexed { i, item ->
                val answer = checkNotNull(done.review(i).answer)
                assertEquals(
                    original.items[item.id]
                        .question.options
                        .single { it.correct },
                    item.question.options[answer.countTrailingZeroBits()],
                )
            }
        }
    }

    @Test
    fun samplingChecksSizeAndDrawsWithoutReplacement() {
        Library(":memory:").use { db ->
            db.initialize()
            val original = db.importBank(source, "测验题库")
            val bank = original.bank
            for (count in listOf(0, -1, bank.size + 1)) {
                assertThrows(IllegalArgumentException::class.java) { db.createExam("无效", bank.id, count) }
            }
            assertEquals(original, db.load())
            val a = db.createExam("甲", bank.id, 5, Random(17))
            val b = db.createExam("乙", bank.id, 5, Random(17))
            val subset = db.select(a.id).items
            val ids = subset.map { it.id }.toSet()
            assertEquals(5, subset.size)
            assertEquals(5, ids.size)
            assertTrue(original.items.map { it.id }.containsAll(ids))
            assertEquals(subset, db.select(b.id).items)
        }
    }

    @Test
    fun uncachedSourceUsesTheSameDrawAndExcludesListsAndOtherExams() {
        val path = directory.newFile("uncached.db").absolutePath
        val cached =
            Library(path).use { db ->
                db.initialize()
                val bank = db.importBank(source, "测验题库").bank
                db.select(db.createExam("甲", bank.id, 6, Random(32)).id)
            }
        Library(path).use { db ->
            db.initialize()
            val bank = cached.banks.first()
            val another = db.createExam("乙", bank.id, 6, Random(32))
            assertEquals(cached.items, db.select(another.id).items)
            val list = db.createList("题单", listOf(cached.current.id))
            assertThrows(IllegalArgumentException::class.java) { db.createExam("题单", list.id) }
            assertThrows(IllegalArgumentException::class.java) { db.createExam("考试", another.id) }
        }
    }

    @Test
    fun paperMistakeAndScoreSurviveSourceRemovalAndReopening() {
        val path = directory.newFile("exam.db").absolutePath
        val saved =
            Library(path).use { db ->
                db.initialize()
                val bank = db.importBank(source, "测验题库").bank
                val exam = db.createExam("测试", bank.id, 3, Random(42))
                val first = db.select(exam.id)
                val second =
                    first.respond(
                        first.current.question.options
                            .indexOfFirst { it.correct },
                    )
                db.saveProgress(second)
                val missed =
                    second.respond(
                        second.current.question.options
                            .indexOfFirst { !it.correct },
                    )
                db.saveProgress(missed)
                db.rename(exam.id, "期末")
                db.remove(bank.id)
                missed
            }
        Library(path).use { db ->
            val restored = checkNotNull(db.initialize())
            assertEquals("期末", restored.bank.name)
            assertEquals(saved.items, restored.items)
            assertEquals(1, restored.position)
            assertEquals(saved.answer, restored.answer)
            assertEquals(1, restored.bank.correctCount)
            assertFalse(restored.examFinished)
            assertTrue(db.search("练习题", testLabels, "…").isEmpty())
            assertTrue(db.search("单选题", testLabels, "…").isEmpty())
            val last = restored.nextAfterMistake()
            db.saveProgress(last)
            val finished =
                last.respond(
                    last.current.question.options
                        .indexOfFirst { it.correct },
                )
            db.saveProgress(finished)
            assertEquals(2, db.banks().single().correctCount)
        }
        Library(path).use { db ->
            val finished = checkNotNull(db.initialize())
            assertTrue(finished.examFinished)
            assertEquals(2, finished.bank.correctCount)
            assertEquals(3, finished.answeredCount)
            val first = finished.review(0)
            assertTrue(
                first.current.question.options[checkNotNull(first.answer).countTrailingZeroBits()]
                    .correct,
            )
            assertEquals(saved.answer, first.review(1).answer)
            assertEquals(finished, first.review(2))
            assertNull(db.remove(finished.bank.id))
            assertTrue(db.banks().isEmpty())
        }
    }

    @Test
    fun finishingEarlyAndReviewingPreserveOriginalSelectionsAcrossReopens() {
        val path = directory.newFile("review.db").absolutePath
        val early =
            Library(path).use { db ->
                db.initialize()
                val bank = db.importBank(source, "测验题库").bank
                val exam = db.createExam("期中", bank.id, 5, Random(22))
                val first = db.select(exam.id)
                val right =
                    first.current.question.options
                        .indexOfFirst { it.correct }
                val second = first.respond(right)
                db.saveProgress(second)
                val wrong =
                    second.current.question.options
                        .indexOfLast { !it.correct }
                val missed = second.respond(wrong)
                db.saveProgress(missed)
                val third = missed.nextAfterMistake()
                db.saveProgress(third)
                val done = third.finishExam()
                db.saveProgress(done)
                assertEquals(1 shl right, done.review(0).answer)
                assertEquals(1 shl wrong, done.review(1).answer)
                assertNull(done.answer)
                assertEquals(2, done.position)
                assertEquals(done, db.select(exam.id))
                done
            }
        Library(path).use { db ->
            val restored = checkNotNull(db.initialize())
            assertEquals(early, restored)
            assertTrue(restored.examFinished)
            assertEquals(2, restored.answeredCount)
            assertEquals(1, restored.bank.correctCount)
            assertEquals(5, restored.bank.size)
            val first = restored.review(0)
            db.saveProgress(first)
            db.select(restored.banks.first().id)
            assertEquals(first, db.select(restored.bank.id))
        }
        Library(path).use { db ->
            val first = checkNotNull(db.initialize())
            assertEquals(early.review(0), first)
            assertEquals(early.review(1), first.review(1))
            assertEquals(early, first.review(2))
            val last = first.review(4)
            assertEquals(4, last.position)
            assertNull(last.answer)
            assertEquals(last, last.respond(0))
            db.saveProgress(last)
        }
        Library(path).use { db ->
            val last = checkNotNull(db.initialize())
            assertEquals(early.review(4), last)
            assertEquals(early.review(1), last.review(1))
        }
    }

    @Test
    fun submittingBeforeAnsweringKeepsExamClosedOnReopen() {
        val path = directory.newFile("empty-exam.db").absolutePath
        Library(path).use { db ->
            db.initialize()
            val bank = db.importBank(source, "测验题库").bank
            val exam = db.createExam("空卷", bank.id)
            db.saveProgress(db.select(exam.id).finishExam())
        }
        Library(path).use { db ->
            val done = checkNotNull(db.initialize())
            assertTrue(done.examFinished)
            assertEquals(0, done.answeredCount)
            assertEquals(0, done.bank.correctCount)
            assertNull(done.answer)
            assertEquals(done, done.respond(0))
        }
    }

    @Test
    fun bookmarksFromExamsKeepOriginalOptionOrderInCachedLists() {
        Library(":memory:").use { db ->
            db.initialize()
            val original = db.importBank(source, "测验题库")
            val exam = db.createExam("全卷", original.bank.id, random = Random(12))
            val changed = db.select(exam.id).items.first { it.question.options != original.items[it.id].question.options }
            val another = original.items.first { it.id != changed.id }
            val list = db.createList("收藏", listOf(another.id))
            db.select(list.id)
            db.select(exam.id)
            val updated = checkNotNull(db.toggleList(list.id, changed))
            assertEquals(changed.question, updated.items[changed.id].question)
            assertEquals(setOf(list.id), updated.items[changed.id].listIds)
            assertEquals(original.items[changed.id].question, db.select(list.id).items[changed.id].question)
            db.remove(original.bank.id)
            assertEquals(listOf(list.id, list.id), db.search("练习题", testLabels, "…").map { it.bankId })
            db.remove(exam.id)
            val expected = original.items.filter { it.id == changed.id || it.id == another.id }.map { it.question }
            assertEquals(expected, QuestionFile.read(db.exportBank(list.id)))
        }
    }
}
