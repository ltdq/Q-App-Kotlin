package org.cy.qna

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

internal val testLabels = listOf("单选题", "多选题", "判断题", "填空题", "解答题", "证明题")

class SearchTest {
    @Test
    fun searchPagesCoverSharedQuestionsOnceAndTreatSyntaxAsText() {
        Library(":memory:").use { db ->
            db.initialize()
            val options = listOf(Option("a\"b", true), Option("x_y"))
            val questions = List(145) { Question(CHOICE, "中文测试第 $it 项", options, "第一段，第二段") }
            val source = db.importBank(QuestionFile.write(questions), "检索测试")
            val ids = source.items.map { it.id }
            db.createList("题单", ids.reversed())
            for (term in listOf("单选题", "中文测试", "中文", "a\"b", "x_y", "第一段，第二段")) {
                val hits =
                    generateSequence(db.search(term, testLabels, "…")) { page ->
                        if (page.isEmpty()) null else db.search(term, testLabels, "…", page.last().cursor)
                    }.flatten().toList()
                assertEquals(ids, hits.map { it.id })
            }
            assertTrue(db.search("中文测试无此项", testLabels, "…").isEmpty())
        }
    }

    @Test
    fun sourceTakesPrecedenceEvenIfTheListWasCreatedFirst() {
        Library(":memory:").use { db ->
            db.initialize()
            val list = db.createList("旧题单", emptyList())
            val question = Question(CHOICE, "新题目", listOf(Option("甲", true), Option("乙")))
            val source = db.importBank(QuestionFile.write(listOf(question)), "检索测试")
            db.toggleList(list.id, source.current)
            assertEquals(source.bank.id, db.search("新题目", testLabels, "…").single().bankId)
            db.remove(source.bank.id)
            assertEquals(list.id, db.search("新题目", testLabels, "…").single().bankId)
        }
    }

    @Test
    fun findsEachUuidOnceAndFollowsRemainingReferences() {
        Library(":memory:").use { db ->
            db.initialize()
            val question =
                Question(
                    CHOICE,
                    "如何记录执行结果？",
                    listOf(Option("Cache_Line", true), Option("Cache%")),
                    analysis = "进行比较。".repeat(24) + "此处可以使用写回法。",
                    topic = "存储层次",
                )
            val bank = db.importBank(QuestionFile.write(listOf(question)), "体系结构")
            val id = bank.current.id
            val list = db.createList("重点", listOf(id))
            val other = question.copy(stem = "圆的面积", topic = "几何", analysis = "", options = listOf(Option("甲"), Option("乙", true)))
            val second = db.importBank(QuestionFile.write(listOf(other)), "数学")
            for (query in listOf("执行结果", "cache", "LINE", "_", "%", "写回法", "存储层次")) {
                val hit = db.search(query, testLabels, "…").single()
                assertEquals(id, hit.id)
                assertEquals(bank.bank.id, hit.bankId)
            }
            assertTrue(
                db
                    .search("写回法", testLabels, "…")
                    .single()
                    .detail
                    .contains("写回法"),
            )
            assertTrue(
                db
                    .search("cache", testLabels, "…")
                    .single()
                    .detail
                    .contains("Cache_Line"),
            )
            assertEquals(listOf(id, second.current.id), db.search("单选", testLabels, "…").map { it.id })
            for (query in listOf(id.toString(), "1", "2", " ", "无关")) assertTrue(db.search(query, testLabels, "…").isEmpty())
            assertEquals(second.bank, db.remove(bank.bank.id)?.bank)
            assertEquals(list.id, db.search("写回法", testLabels, "…").single().bankId)
            db.remove(list.id)
            assertTrue(db.search("写回法", testLabels, "…").isEmpty())
        }
    }
}
