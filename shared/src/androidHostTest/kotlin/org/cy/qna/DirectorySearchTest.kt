package org.cy.qna

import kotlinx.coroutines.runBlocking
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertNull

class DirectorySearchTest {
    private val labels = listOf("单选题", "多选题", "判断题", "填空题", "解答题", "证明题")

    @Test
    fun largeDirectoryKeepsOriginalIndicesWhenNarrowingAndClearing() =
        runBlocking {
            val options = listOf(Option("甲", true), Option("乙"))
            val data =
                List(20_000) { index ->
                    val detail = if (index % 5000 == 0) "CPU 缓存 $index" else ""
                    Item(Question(CHOICE, "题干 $index", options, analysis = detail))
                }
            var reads = 0
            val source =
                object : List<Item> by data {
                    override fun get(index: Int): Item {
                        reads++
                        return data[index]
                    }
                }
            val rows = StudyItems(source)
            reads = 0
            assertNull(rows.searchDirectory("", labels, null))
            assertEquals(0, reads)
            val first = rows.searchDirectory("cpu", labels, null)
            assertContentEquals(intArrayOf(0, 5000, 10000, 15000), first?.indices)
            reads = 0
            val refined = rows.searchDirectory("CPU 缓存 1", labels, first)
            assertContentEquals(intArrayOf(10000, 15000), refined?.indices)
            assertEquals(4, reads)
            val absent = rows.searchDirectory("CPU 缓存 19", labels, refined)
            assertEquals(0, absent?.indices?.size)
            val all = rows.searchDirectory("单选题", labels, absent)
            assertContentEquals(IntArray(rows.size) { it }, all?.indices)
            reads = 0
            assertNull(rows.searchDirectory("", labels, all))
            assertEquals(0, reads)
        }
}
