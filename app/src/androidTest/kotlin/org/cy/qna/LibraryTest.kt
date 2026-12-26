package org.cy.qna

import android.database.DatabaseUtils
import android.database.SQLException
import android.database.sqlite.SQLiteDatabase
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import kotlin.uuid.toJavaUuid

@RunWith(AndroidJUnit4::class)
class LibraryTest {
    private val instrumentation = InstrumentationRegistry.getInstrumentation()

    @get:Rule
    val directory = TemporaryFolder(instrumentation.targetContext.cacheDir)

    private val sample by lazy {
        instrumentation.context.assets
            .open("计算机组成原理.json")
            .bufferedReader()
            .use { it.readText() }
    }

    @Test
    fun skippingAnExamQuestionSurvivesReopenAndDiffersFromEarlySubmission() {
        val path = directory.newFile("skip.db").absolutePath
        Library(path).use { db ->
            db.initialize()
            val bank = db.importBank(sample, "原题库").bank
            val paper = db.select(db.createExam("练习", bank.id, count = 2).id)
            db.saveProgress(paper.skip())
        }
        Library(path).use { db ->
            val first = checkNotNull(db.initialize())
            assertEquals(0, first.answer)
            assertEquals(1, first.answeredCount)
            db.saveProgress(first.turnPage(true).finishExam())
        }
        Library(path).use { db ->
            val second = checkNotNull(db.initialize())
            assertNull(second.answer)
            assertEquals(0, second.turnPage(false).answer)
            assertEquals(0, second.bank.correctCount)
            assertEquals(1, second.answeredCount)
        }
    }

    @Test
    fun mathBanksSurviveReopeningAndExamSampling() {
        val path = directory.newFile("banks.db").absolutePath
        val assets = instrumentation.context.assets
        val files =
            assets
                .list("")
                .orEmpty()
                .filter { it.matches(Regex("0[1-8]-.*[.]json")) || it == "网络空间安全数学基础.json" }
                .sorted()
        assertEquals(9, files.size)
        val expected =
            Library(path).use { db ->
                db.initialize()
                files.associate { name ->
                    val source = assets.open(name).bufferedReader().use { it.readText() }
                    val original = db.importBank(source, name)
                    original.bank to QuestionFile.read(source)
                }
            }
        Library(path).use { db ->
            db.initialize()
            for ((bank, questions) in expected) {
                val n = questions.count { it.options.isNotEmpty() }
                assertEquals(n, bank.examSize)
                val exam = db.createExam("测试", bank.id)
                val paper = db.select(exam.id)
                assertEquals(n, paper.items.size)
                assertTrue(paper.items.all { it.question.options.isNotEmpty() })
                assertEquals(questions, QuestionFile.read(db.exportBank(bank.id)))
            }
        }
    }

    @Test
    fun documentedExampleSurvivesImportAndExport() {
        val json =
            instrumentation.context.assets
                .open("example.json")
                .bufferedReader()
                .use { it.readText() }
        Library(":memory:").use { library ->
            library.initialize()
            val bank = library.importBank(json, "示例").bank
            val questions = QuestionFile.read(library.exportBank(bank.id))
            assertEquals(QuestionFile.read(json), questions)
            assertEquals(QuestionKind.entries, questions.map { it.format })
            assertEquals(listOf(1, 6, 2), questions.take(3).map { it.correctMask })
            assertTrue(questions[2].options.all { it.fixed })
            assertTrue(
                questions
                    .last()
                    .answers
                    ?.full
                    .orEmpty()
                    .isNotBlank(),
            )
        }
    }

    @Test
    fun mixedBanksPreserveAllFormatsAndOnlyDrawGradableQuestions() {
        val path = directory.newFile("mixed.db").absolutePath
        val json =
            instrumentation.context.assets
                .open("example.json")
                .bufferedReader()
                .use { it.readText() }
        val source = QuestionFile.read(json)
        val bank =
            Library(path).use { db ->
                db.initialize()
                val study = db.importBank(json, "混合")
                assertEquals(3, study.bank.examSize)
                assertThrows(IllegalArgumentException::class.java) { db.createExam("过多", study.bank.id, 4) }
                val written = db.importBank(QuestionFile.write(source.takeLast(3)), "学习")
                assertEquals(0, written.bank.examSize)
                assertThrows(IllegalArgumentException::class.java) { db.createExam("空", written.bank.id) }
                db.remove(written.bank.id)
                val list = db.createList("证明", listOf(study.items.last().id))
                assertEquals(source.last(), QuestionFile.read(db.exportBank(list.id)).single())
                val cached = db.createExam("缓存", study.bank.id, random = kotlin.random.Random(7))
                db.select(cached.id)
            }
        Library(path).use { db ->
            assertEquals(bank, db.initialize())
            val original = bank.banks.first()
            val cold = db.createExam("重开", original.id, random = kotlin.random.Random(7))
            val paper = db.select(cold.id)
            assertEquals(bank.items, paper.items)
            assertEquals(3, paper.items.size)
            assertTrue(paper.items.all { it.question.type == CHOICE })
            assertEquals(source, QuestionFile.read(db.exportBank(original.id)))
            testLabels.forEachIndexed { i, label ->
                assertEquals(source[i].stem, db.search(label, testLabels, "…").single().stem)
            }
            assertEquals(MatchKind.Answer, db.search("额外等待的期望", testLabels, "…").single().match)
            assertEquals(MatchKind.Answer, db.search("每行只能容纳一个块", testLabels, "…").single().match)
            val multi = source[1]
            val sourceBank = db.importBank(QuestionFile.write(listOf(multi, multi)), "多选").bank
            val start = db.select(db.createExam("多选考试", sourceBank.id).id)
            val index =
                start.current.question.options
                    .indexOfFirst { it.correct }
            db.saveProgress(start.respond(index))
        }
        Library(path).use { db ->
            val draft = checkNotNull(db.initialize())
            assertTrue(draft.draft != 0 && draft.answer == null)
            val firstMask = draft.current.question.correctMask
            val second = draft.respond((draft.draft xor firstMask).countTrailingZeroBits()).confirmChoices()
            assertEquals(1, second.bank.correctCount)
            db.saveProgress(second)
            val miss = second.respond(0).confirmChoices()
            db.saveProgress(miss)
            assertTrue(miss.examFinished)
            assertEquals(1, miss.bank.correctCount)
            assertEquals(firstMask, miss.review(0).answer)
        }
        Library(path).use { db ->
            val done = checkNotNull(db.initialize())
            assertEquals(2, done.answeredCount)
            assertEquals(
                done.items
                    .first()
                    .question.correctMask,
                done.review(0).answer,
            )
            assertEquals(1, done.review(1).answer)
        }
    }

    @Test
    fun sampleQuestionsAreCompleteAndSurviveSqliteRoundTrip() {
        val questions = QuestionFile.read(sample)
        assertEquals(173, questions.size)
        questions.forEach { question ->
            val label = question.stem
            assertEquals(label, CHOICE, question.type)
            assertEquals(label, 4, question.options.size)
            assertTrue(label, question.analysis.isNotBlank())
            val fields = listOf(question.stem, question.analysis, question.topic) + question.options.map { it.text }
            fields.forEach { field ->
                assertTrue(label, field.none { it.isISOControl() && it != '\n' })
            }
        }

        fun answer(fragment: String) =
            questions
                .single { fragment in it.stem }
                .options
                .single { it.correct }
                .text
        assertEquals("1", answer("命中 Cache 的次数"))
        assertEquals("外设工作完成和系统允许时", answer("响应外设可屏蔽中断请求的条件"))
        assertEquals("19", answer("地址引脚和数据引脚总数"))

        Library(":memory:").use { library ->
            library.initialize()
            val study = library.importBank(sample, "未命名题库")
            assertEquals(questions, study.items.map { it.question })
            assertEquals(questions, QuestionFile.read(library.exportBank(study.bank.id)))
        }
    }

    @Test
    fun newLibraryStaysEmptyAcrossReopens() {
        val path = directory.newFile("empty.db").absolutePath
        repeat(2) {
            Library(path).use { library ->
                assertNull(library.initialize())
                assertTrue(library.banks().isEmpty())
            }
        }
    }

    @Test
    fun existingDatabaseIsNeverPatchedOnOpen() {
        val path = directory.newFile("other.db").absolutePath
        SQLiteDatabase.openOrCreateDatabase(path, null).use { db ->
            db.execSQL("CREATE TABLE other(value INTEGER)")
        }
        Library(path).use { library ->
            assertThrows(SQLException::class.java) { library.initialize() }
        }
        SQLiteDatabase.openDatabase(path, null, SQLiteDatabase.OPEN_READONLY).use { db ->
            assertEquals(0L, DatabaseUtils.queryNumEntries(db, "sqlite_master", "name = 'banks'"))
            assertEquals(1L, DatabaseUtils.queryNumEntries(db, "sqlite_master", "name = 'other'"))
        }
    }

    @Test
    fun importedBanksRemainDistinctAndSelectedBankPersists() {
        val path = directory.newFile("library.db").absolutePath
        val questions = QuestionFile.read(sample)
        val subset = listOf(questions.last(), questions.first())
        val source = QuestionFile.write(subset)
        val selected =
            Library(path).use { library ->
                library.initialize()
                val original = library.importBank(sample, "未命名题库")
                val first = library.importBank(source, "未命名题库 2")
                assertEquals(subset, first.items.map { it.question })
                assertEquals(source, library.exportBank(first.bank.id))
                val second = library.importBank(library.exportBank(first.bank.id), "未命名题库 3")
                assertEquals(3, second.banks.size)
                library.rename(first.bank.id, "Q&A · 复习")
                assertEquals(questions, library.select(original.bank.id).items.map { it.question })
                library.select(first.bank.id)
            }

        Library(path).use { library ->
            val restored = checkNotNull(library.initialize())
            assertEquals("Q&A · 复习", restored.bank.name)
            assertEquals(selected.bank, restored.bank)
            assertEquals(selected.banks, restored.banks)
            assertEquals(subset, restored.items.map { it.question })
            assertEquals(source, library.exportBank(restored.bank.id))
        }
    }

    @Test
    fun duplicateQuestionsAndBanksHaveIndependentPersistentV7IdsExcludedFromJson() {
        val path = directory.newFile("duplicates.db").absolutePath
        val question = QuestionFile.read(sample).first()
        val source = QuestionFile.write(listOf(question, question))
        val (original, copy) =
            Library(path).use { library ->
                library.initialize()
                val second = library.importBank(source, "样本").focus(1)
                library.saveProgress(second)
                val list = library.createList("重复", listOf(second.current.id))
                val updated = checkNotNull(library.load())
                assertEquals(second.bank, updated.bank)
                assertEquals(second.current.id, updated.current.id)
                assertEquals(setOf(list.id), updated.current.listIds)
                val created = library.importBank(source, "重复题")
                val ids = (second.items + created.items).map { it.id } + created.banks.map { it.id }
                assertEquals(7, ids.toSet().size)
                assertTrue(ids.all { it.toJavaUuid().version() == 7 })
                updated.copy(banks = created.banks) to created
            }
        Library(path).use { library ->
            assertEquals(copy, library.initialize())
            val restored = library.select(original.bank.id)
            assertEquals(original, restored)
            assertEquals(listOf(false, true), restored.items.map { it.saved })
            val exported = library.exportBank(original.bank.id)
            assertFalse("\"id\"" in exported)
            assertEquals(source, exported)
        }
    }

    @Test
    fun listSharesQuestionIdsButKeepsIndependentProgress() {
        val path = directory.newFile("library.db").absolutePath
        val questions = QuestionFile.read(sample)
        val source = listOf(questions[90], questions[0], questions[17])
        val expected = listOf(source.first(), source.last())
        val (original, created) =
            Library(path).use { library ->
                library.initialize()
                val initial = library.importBank(QuestionFile.write(source), "原题库")
                library.saveProgress(initial.copy(position = 2, answer = 1))
                val bank = library.createList("重点回顾", listOf(initial.items.last().id, initial.current.id))
                val saved = checkNotNull(library.load())
                assertEquals(initial.bank, saved.bank)
                assertFalse(saved.bank.isList)
                assertEquals(1, saved.answer)
                assertEquals(2, saved.position)
                val list = library.select(bank.id)
                assertEquals("重点回顾", list.bank.name)
                assertTrue(list.bank.isList)
                assertEquals(2, list.bank.size)
                assertEquals(saved.items.filter { it.saved }, list.items)
                assertEquals(0, list.position)
                assertNull(list.answer)
                val reading = list.copy(position = 1, answer = 2)
                library.saveProgress(reading)
                assertEquals(source, QuestionFile.read(library.exportBank(saved.bank.id)))
                saved to reading
            }
        assertRowCounts(path, banks = 2, questions = 3, options = 12, links = 5)
        Library(path).use { library ->
            assertEquals(created, library.initialize())
            assertEquals(original, library.select(original.bank.id))
            val retained = checkNotNull(library.remove(original.bank.id))
            assertEquals(created.copy(banks = listOf(created.bank)), retained)
            assertEquals(expected, QuestionFile.read(library.exportBank(created.bank.id)))
        }
        assertRowCounts(path, banks = 1, questions = 2, options = 8, links = 2)
        Library(path).use { library ->
            library.initialize()
            assertNull(library.remove(created.bank.id))
            assertTrue(library.banks().isEmpty())
        }
        assertRowCounts(path, banks = 0, questions = 0, options = 0, links = 0)
    }

    @Test
    fun identicalQuestionsInSeparateImportsCanBelongToOneMixedList() {
        val path = directory.newFile("favorites.db").absolutePath
        val first = QuestionFile.read(sample).take(2)
        val second = first.reversed()
        val created =
            Library(path).use { library ->
                library.initialize()
                val a = library.importBank(QuestionFile.write(first), "原题库")
                val b = library.importBank(QuestionFile.write(second), "样本")
                val ids = listOf(a.items[1].id, b.items[0].id, b.items[1].id)
                library.createList("混合题单", ids)
            }
        Library(path).use { library ->
            val active = checkNotNull(library.initialize())
            assertTrue(active.items.all { created.id in it.listIds })
            val exported = library.exportBank(created.id)
            val copy = listOf(first[1], second[0], second[1])
            assertEquals(copy, QuestionFile.read(exported))
            val imported = library.importBank(exported, "样本")
            assertEquals(copy, imported.items.map { it.question })
            assertTrue(imported.items.none { it.saved })
            assertEquals(second, QuestionFile.read(library.exportBank(active.bank.id)))
            library.remove(active.bank.id)
            assertEquals(copy, QuestionFile.read(library.exportBank(created.id)))
            library.remove(created.id)
            assertTrue(library.select(active.banks.first().id).items.none { it.saved })
        }
    }

    @Test
    fun changesPropagateToCachedListsAndPersistAfterReopen() {
        val path = directory.newFile("multiple.db").absolutePath
        val source = QuestionFile.write(QuestionFile.read(sample).take(3))
        val persisted =
            Library(path).use { library ->
                library.initialize()
                val study = library.importBank(source, "样本")
                library.saveProgress(study.copy(answer = 2))
                val a = library.createList("甲", listOf(study.current.id))
                val b = library.createList("乙", emptyList())
                val initial = library.select(a.id)
                assertEquals(setOf(a.id), initial.current.listIds)
                val both = checkNotNull(library.toggleList(b.id, initial.current))
                assertEquals(setOf(a.id, b.id), both.current.listIds)
                assertEquals(both.current, library.select(b.id).current)
                val original = library.select(study.bank.id)
                assertEquals(both.current, original.current)
                assertEquals(2, original.answer)
                assertSame(study.current.question, original.current.question)
                val onlyB = checkNotNull(library.toggleList(a.id, original.current))
                assertEquals(setOf(b.id), onlyB.current.listIds)
                assertEquals(0, onlyB.banks.single { it.id == a.id }.size)
                assertEquals(onlyB.current, library.select(b.id).current)
                library.select(study.bank.id)
            }
        Library(path).use { library ->
            assertEquals(persisted, library.initialize())
            val cleared = checkNotNull(library.remove(persisted.current.listIds.single()))
            assertFalse(cleared.current.saved)
            assertEquals(2, cleared.answer)
        }
    }

    @Test
    fun removingCurrentQuestionAdvancesOrFallsBackAndEmptyListCanBeReused() {
        val path = directory.newFile("last.db").absolutePath
        val source = QuestionFile.write(QuestionFile.read(sample).take(3))
        val list =
            Library(path).use { library ->
                library.initialize()
                val study = library.importBank(source, "样本")
                val list = library.createList("易错", study.items.map { it.id })
                val middle = library.select(list.id).copy(position = 1, answer = 1)
                library.saveProgress(middle)
                val last = checkNotNull(library.toggleList(list.id, middle.current))
                assertEquals(study.items[2].id, last.current.id)
                assertNull(last.answer)
                val first = checkNotNull(library.toggleList(list.id, last.current))
                assertEquals(study.current.id, first.current.id)
                val back = checkNotNull(library.toggleList(list.id, first.current))
                assertEquals(study.bank, back.bank)
                assertEquals(study.items, back.items)
                assertNull(library.remove(study.bank.id))
                list.copy(size = 0)
            }
        assertRowCounts(path, banks = 1, questions = 0, options = 0, links = 0)
        Library(path).use { library ->
            assertNull(library.initialize())
            assertEquals(listOf(list), library.banks())
            val imported = library.importBank(source, "样本")
            val renewed = checkNotNull(library.toggleList(list.id, imported.current))
            assertEquals(renewed.current, library.select(list.id).current)
            val alone = checkNotNull(library.remove(imported.bank.id))
            assertNull(library.toggleList(list.id, alone.current))
            assertTrue(library.search("单选", testLabels, "…").isEmpty())
            assertEquals(listOf(list), library.banks())
        }
        assertRowCounts(path, banks = 1, questions = 0, options = 0, links = 0)
    }

    @Test
    fun editingOtherListRetainsItsCurrentQuestionAndAnswer() {
        Library(":memory:").use { library ->
            library.initialize()
            val study = library.importBank(QuestionFile.write(QuestionFile.read(sample).take(3)), "样本")
            val list = library.createList("复习", study.items.drop(1).map { it.id })
            val answered = library.select(list.id).copy(answer = 1)
            library.saveProgress(answered)
            val original = library.select(study.bank.id)
            library.toggleList(list.id, original.current)
            val inserted = library.select(list.id)
            assertEquals(1, inserted.position)
            assertEquals(1, inserted.answer)
            assertEquals(answered.current, inserted.current)
            library.toggleList(list.id, library.select(study.bank.id).current)
            assertEquals(answered, library.select(list.id))
        }
    }

    @Test
    fun removingBanksCascadesAndKeepsAnEmptyLibraryUntilImport() {
        val path = directory.newFile("library.db").absolutePath
        val questions = QuestionFile.read(sample).take(3)
        val source = QuestionFile.write(questions)
        Library(path).use { library ->
            library.initialize()
            val original = library.importBank(source, "样本")
            val inactive = library.importBank(QuestionFile.write(questions.take(1)), "样本")
            val active = library.importBank(QuestionFile.write(questions.takeLast(2)), "样本")
            val retained = checkNotNull(library.remove(inactive.bank.id))
            assertEquals(listOf(original.bank, active.bank), retained.banks)
            assertEquals(active.bank, retained.bank)
            assertEquals(active.items, retained.items)
            assertEquals(original, library.remove(active.bank.id))
            assertNull(library.remove(original.bank.id))
        }

        assertRowCounts(path, banks = 0, questions = 0, options = 0, links = 0)

        Library(path).use { library ->
            assertNull(library.initialize())
            val imported = library.importBank(source, "样本")
            assertEquals(imported.bank, imported.banks.single())
            assertEquals(questions, imported.items.map { it.question })
            assertEquals(source, library.exportBank(imported.bank.id))
        }
    }

    private fun assertRowCounts(
        path: String,
        banks: Long,
        questions: Long,
        options: Long,
        links: Long,
    ) {
        SQLiteDatabase.openDatabase(path, null, SQLiteDatabase.OPEN_READONLY).use { db ->
            assertEquals("banks", banks, DatabaseUtils.queryNumEntries(db, "banks"))
            assertEquals("questions", questions, DatabaseUtils.queryNumEntries(db, "questions"))
            assertEquals("options", options, DatabaseUtils.queryNumEntries(db, "options"))
            assertEquals("bank_questions", links, DatabaseUtils.queryNumEntries(db, "bank_questions"))
            db.rawQuery("PRAGMA foreign_key_check", null).use { assertFalse(it.moveToFirst()) }
        }
    }

    @Test
    fun invalidImportKeepsExistingDataAndSelection() {
        val path = directory.newFile("library.db").absolutePath
        val questions = QuestionFile.read(sample)
        val unknownType = QuestionFile.write(listOf(questions.first().copy(type = 99)))
        val original =
            Library(path).use { library ->
                library.initialize()
                val study = library.importBank(sample, "未命名题库")
                for (source in listOf("[", "[]", unknownType)) {
                    assertThrows(IllegalArgumentException::class.java) { library.importBank(source, "样本") }
                }
                study
            }
        Library(path).use { library ->
            val restored = checkNotNull(library.initialize())
            assertEquals(original.banks, restored.banks)
            assertEquals(original.bank, restored.bank)
            assertEquals(questions, QuestionFile.read(library.exportBank(restored.bank.id)))
        }
    }
}
