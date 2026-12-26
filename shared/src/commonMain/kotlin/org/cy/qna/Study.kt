package org.cy.qna

import kotlin.uuid.Uuid

enum class BankKind { Imported, Favorite, Exam }

data class Bank(
    val id: Uuid,
    val name: String,
    val size: Int,
    val kind: BankKind = BankKind.Imported,
    val correctCount: Int = 0,
    val examFinished: Boolean = false,
    val examSize: Int = if (kind == BankKind.Imported) size else 0,
) {
    val isList get() = kind == BankKind.Favorite
    val isExam get() = kind == BankKind.Exam
}

data class Item(
    val question: Question,
    val id: Uuid = Uuid.generateV7(),
    val listIds: Set<Uuid> = emptySet(),
    internal val originalOptions: List<Option>? = null,
) {
    val saved get() = listIds.isNotEmpty()

    internal fun forList() =
        if (originalOptions == null) this else copy(question = question.copy(options = originalOptions), originalOptions = null)
}

internal const val SEARCH_PAGE_SIZE = 64

data class SearchHit(
    val bankId: Uuid,
    val id: Uuid,
    val heading: String,
    val stem: String,
    val detail: String,
    val cursor: Long,
    val match: MatchKind? = null,
)

class StudyItems private constructor(
    private val rows: List<Item>,
    private val positions: Map<Uuid, Int>,
) : AbstractList<Item>() {
    constructor(rows: List<Item>) : this(rows, rows.indices.associateBy { rows[it].id })

    override val size get() = rows.size

    override fun get(index: Int) = rows[index]

    operator fun get(id: Uuid) = rows[positionOf(id)]

    internal fun indexOfId(id: Uuid) = positions[id]

    fun positionOf(id: Uuid) = positions.getValue(id)

    internal fun withMemberships(updated: List<Item>) = StudyItems(updated, positions)
}

data class Study(
    val banks: List<Bank>,
    val bank: Bank,
    val items: StudyItems,
    val position: Int,
    // null 表示尚未揭晓，0 表示主动查看答案，考试中按不会计分。第 i 位对应当前试卷中的第 i 个选项。
    val answer: Int? = null,
    val draft: Int = 0,
    internal val examAnswers: List<Int> = emptyList(),
) {
    val current get() = items[position]
    val answeredCount get() = examAnswers.size
    val examFinished get() = bank.examFinished

    private fun withBank(updated: Bank) = copy(bank = updated, banks = banks.map { if (it.id == updated.id) updated else it })

    fun focus(index: Int) = if (bank.isExam) this else copy(position = index, answer = null, draft = 0)

    fun focus(id: Uuid) = if (bank.isExam || current.id == id) this else focus(items.positionOf(id))

    fun preview() = if (bank.isExam || answer != null) this else copy(answer = 0, draft = 0)

    fun respond(choice: Int): Study {
        if (answer != null || examFinished || choice !in current.question.options.indices) return this
        val bit = 1 shl choice
        return if (current.question.format == QuestionKind.Multiple) copy(draft = draft xor bit) else submit(bit)
    }

    fun skip(): Study = if (bank.isExam && !examFinished && answer == null) submit(0) else this

    fun confirmChoices() = if (draft == 0) this else submit(draft)

    private fun submit(mask: Int): Study {
        val answered = copy(answer = mask, draft = 0)
        if (!bank.isExam) return answered
        val correct = current.question.correctMask == mask
        val finished = position == items.lastIndex
        val recorded = answered.copy(examAnswers = examAnswers + mask)
        if (!correct && !finished) return recorded
        val score = bank.correctCount + if (correct) 1 else 0
        val next = recorded.withBank(bank.copy(correctCount = score, examFinished = finished))
        return if (finished) next else next.copy(position = position + 1, answer = null)
    }

    fun nextAfterMistake(): Study =
        if (bank.isExam && !examFinished && answer != null && position < items.lastIndex) {
            copy(position = position + 1, answer = null)
        } else {
            this
        }

    fun turnPage(forward: Boolean): Study {
        if (bank.isExam && !examFinished) return if (forward) nextAfterMistake() else this
        val index = position + if (forward) 1 else -1
        return when {
            index !in items.indices -> this
            examFinished -> review(index)
            else -> focus(index)
        }
    }

    fun finishExam(): Study {
        if (!bank.isExam || examFinished) return this
        return copy(draft = 0).withBank(bank.copy(examFinished = true))
    }

    fun review(index: Int): Study {
        if (!examFinished || index !in items.indices || index == position) return this
        return copy(position = index, answer = examAnswers.getOrNull(index))
    }
}
