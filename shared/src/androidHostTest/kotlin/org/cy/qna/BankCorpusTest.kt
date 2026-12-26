package org.cy.qna

import com.hrm.latex.parser.LatexParser
import com.hrm.markdown.parser.MarkdownParser
import com.hrm.markdown.parser.ast.ContainerNode
import com.hrm.markdown.parser.ast.EscapedChar
import com.hrm.markdown.parser.ast.InlineMath
import com.hrm.markdown.parser.ast.MathBlock
import com.hrm.markdown.parser.ast.Node
import com.hrm.markdown.parser.ast.Text
import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class BankCorpusTest {
    @Test
    fun nativeMarkdownAndLatexParseEveryBankField() {
        val files = File("../content").listFiles().orEmpty().filter { it.name.matches(Regex("0[1-8]-.*[.]json")) }
        assertEquals(8, files.size)
        checkFiles(files)
    }

    @Test
    fun condensedMathExercisesPreserveAllEightChapters() {
        val file = File("../content/网络空间安全数学基础.json")
        assertEquals(372, QuestionFile.read(file.readText()).size)
        checkFiles(listOf(file))
    }

    private fun checkFiles(files: List<File>) {
        val parser = LatexParser()
        val blank = Regex("_{4,}")
        val diagnostics = mutableListOf<String>()
        var formulas = 0
        var count = 0
        for (file in files.sorted()) {
            val questions = QuestionFile.read(file.readText())
            assertEquals(questions, QuestionFile.read(QuestionFile.write(questions)))
            questions.forEachIndexed { index, q ->
                count++
                val id = "${file.name.take(2)} #${index + 1}"
                assertTrue(q.analysis.isNotBlank() && q.analysis != q.answers?.full, id)
                val fields = listOfNotNull(q.stem, q.answers?.direct, q.answers?.full, q.analysis) + q.options.map { it.text }
                for (source in fields) {
                    val rendered = if (q.format == QuestionKind.Fill && source == q.stem) StringBuilder() else null

                    fun visit(node: Node) {
                        if (node is Text) rendered?.append(node.literal)
                        if (node is EscapedChar) rendered?.append(node.literal)
                        val latex =
                            when (node) {
                                is InlineMath -> node.literal
                                is MathBlock -> node.literal
                                else -> null
                            }
                        if (node is Text && '$' in node.literal) diagnostics += "$id 未解析公式 $source"
                        if (latex != null) {
                            formulas++
                            val result = parser.parseWithDiagnostics(latex)
                            for (issue in result.diagnostics) {
                                diagnostics += "$id ${issue.severity} ${issue.message} $latex"
                            }
                        }
                        if (node is ContainerNode) node.children.forEach(::visit)
                    }
                    val markdown = if (source == q.stem) source.stemMarkdown() else source
                    visit(MarkdownParser().parse(markdown))
                    if (rendered != null && blank.findAll(source).count() != blank.findAll(rendered).count()) {
                        diagnostics += "$id 填空横线被解析成 Markdown 标记 $source -> $rendered"
                    }
                }
            }
        }
        println("$count 题，$formulas 处公式，${diagnostics.size} 条诊断")
        diagnostics.distinct().forEach(::println)
        assertTrue(diagnostics.isEmpty(), diagnostics.take(3).joinToString("\n"))
    }
}
