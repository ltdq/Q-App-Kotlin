package org.cy.qna

import androidx.sqlite.SQLiteStatement
import androidx.sqlite.driver.bundled.BundledSQLiteDriver
import androidx.sqlite.execSQL
import kotlin.random.Random
import kotlin.uuid.Uuid

// 搜索按题目去重，来源题库移除后由最早保留它的题单接替。
private val SOURCE_BANK = """
    (SELECT m.bank FROM bank_questions m JOIN banks b ON b.id = m.bank
     WHERE m.question = q.id AND b.kind != ${BankKind.Exam.ordinal}
     ORDER BY b.kind, m.bank LIMIT 1)
"""

class Library(
    path: String,
) : AutoCloseable {
    private val db = BundledSQLiteDriver().open(path)
    private val recent = linkedMapOf<Uuid, StudyItems>()

    private fun cache(
        id: Uuid,
        items: StudyItems,
    ): StudyItems {
        recent[id] = items
        if (recent.size > 3) recent.remove(recent.keys.first())
        return items
    }

    override fun close() = db.close()

    private inline fun <T> transaction(block: () -> T): T {
        db.execSQL("BEGIN IMMEDIATE")
        try {
            val result = block()
            db.execSQL("COMMIT")
            return result
        } finally {
            if (db.inTransaction()) db.execSQL("ROLLBACK")
        }
    }

    fun initialize(): Study? {
        db.execSQL("PRAGMA foreign_keys = ON")
        if (db.prepare("SELECT 1 FROM sqlite_schema LIMIT 1").use { it.step() }) return load()

        transaction {
            db.execSQL(
                """CREATE TABLE banks(
                    id BLOB NOT NULL PRIMARY KEY, name TEXT NOT NULL, kind INTEGER NOT NULL,
                    active INTEGER NOT NULL, size INTEGER NOT NULL, current_question BLOB, answer INTEGER, draft INTEGER NOT NULL DEFAULT 0, exam_size INTEGER NOT NULL,
                    FOREIGN KEY(id, current_question) REFERENCES bank_questions(bank, question) DEFERRABLE INITIALLY DEFERRED
                )""",
            )
            db.execSQL(
                """CREATE TABLE questions(
                    id BLOB NOT NULL PRIMARY KEY,
                    format INTEGER NOT NULL, stem TEXT NOT NULL, analysis TEXT NOT NULL, topic TEXT NOT NULL,
                    direct TEXT, full_answer TEXT
                )""",
            )
            db.execSQL(
                """CREATE TABLE options(
                    question BLOB NOT NULL REFERENCES questions(id) ON DELETE CASCADE,
                    choice INTEGER NOT NULL, text TEXT NOT NULL, correct INTEGER NOT NULL, fixed INTEGER NOT NULL,
                    PRIMARY KEY(question, choice)
                ) WITHOUT ROWID""",
            )
            db.execSQL(
                """CREATE TABLE bank_questions(
                    bank BLOB NOT NULL REFERENCES banks ON DELETE CASCADE,
                    question BLOB NOT NULL REFERENCES questions(id),
                    PRIMARY KEY(bank, question)
                ) WITHOUT ROWID""",
            )
            db.execSQL("CREATE INDEX question_banks ON bank_questions(question)")
            db.execSQL(
                """CREATE TABLE exams(
                    bank BLOB PRIMARY KEY REFERENCES banks ON DELETE CASCADE,
                    correct_count INTEGER NOT NULL DEFAULT 0,
                    finished INTEGER NOT NULL DEFAULT 0
                ) WITHOUT ROWID""",
            )
            db.execSQL(
                """CREATE TABLE exam_order(
                    bank BLOB NOT NULL REFERENCES exams ON DELETE CASCADE,
                    position INTEGER NOT NULL, question BLOB NOT NULL, choices BLOB NOT NULL, answer INTEGER,
                    PRIMARY KEY(bank, position)
                ) WITHOUT ROWID""",
            )
            db.execSQL(
                """CREATE VIRTUAL TABLE question_search USING fts5(
                    body, tokenize='trigram', detail=none, content='', contentless_delete=1
                )""",
            )
            db.execSQL(
                """CREATE TRIGGER remove_search_entry AFTER DELETE ON questions
                   BEGIN DELETE FROM question_search WHERE rowid = OLD.rowid; END""",
            )
            db.execSQL(
                """CREATE TRIGGER remove_unreferenced_question AFTER DELETE ON bank_questions
                   WHEN NOT EXISTS (SELECT 1 FROM bank_questions WHERE question = OLD.question)
                   BEGIN DELETE FROM questions WHERE id = OLD.question; END""",
            )
        }
        return null
    }

    fun importBank(
        source: String,
        name: String,
    ): Study {
        val items = QuestionFile.read(source).map { Item(it) }
        val existing = banks()
        val bank = Bank(Uuid.generateV7(), name, items.size, examSize = items.count { it.question.type == CHOICE })
        transaction {
            insertQuestions(items)
            db.execSQL("UPDATE banks SET active = 0 WHERE active = 1")
            insertBank(bank, items.map { it.id })
            indexBank(bank.id)
        }
        return Study(existing + bank, bank, cache(bank.id, StudyItems(items)), position = 0)
    }

    fun createList(
        name: String,
        ids: List<Uuid>,
    ): Bank {
        val bank = Bank(Uuid.generateV7(), name, ids.size, BankKind.Favorite)
        transaction { insertBank(bank, ids) }
        if (ids.isNotEmpty()) {
            val selected = ids.toSet()
            updateMemberships { item ->
                if (item.id in selected) item.copy(listIds = item.listIds + bank.id) else item
            }
        }
        return bank
    }

    fun createExam(
        name: String,
        sourceId: Uuid,
        count: Int? = null,
        random: Random = Random.Default,
    ): Bank {
        val source = banks().find { it.id == sourceId && it.kind == BankKind.Imported }
        if (source == null || source.examSize == 0) throw UserError(Res.string.invalid_exam_source)
        val size = count ?: source.examSize
        if (size !in 1..source.examSize) throw UserError(Res.string.invalid_exam_size, source.examSize)
        val bank = Bank(Uuid.generateV7(), name, size, BankKind.Exam)
        val cached = recent[sourceId]
        val selected =
            if (cached != null) {
                val pool = if (source.examSize == source.size) cached else cached.filter { it.question.type == CHOICE }
                pool.draw(size, random) { item ->
                    val options = item.question.options
                    ExamQuestion(item.id, options.size, options.mask { it.fixed })
                }
            } else {
                examQuestions(sourceId).draw(size, random) { it }
            }
        transaction {
            insertBank(bank, selected.map { it.id })
            db.prepare("INSERT INTO exams(bank) VALUES (?)").use {
                it.bindUuid(1, bank.id)
                it.step()
            }
            db.prepare("INSERT INTO exam_order(bank, position, question, choices) VALUES (?,?,?,?)").use { row ->
                row.bindUuid(1, bank.id)
                selected.forEachIndexed { position, question ->
                    row.bindInt(2, position)
                    row.bindUuid(3, question.id)
                    row.bindBlob(4, question.shuffledChoices(random))
                    row.step()
                    row.reset()
                }
            }
        }
        return bank
    }

    private fun examQuestions(id: Uuid): List<ExamQuestion> {
        val sql = """
            SELECT b.question, count(*), sum(o.fixed << o.choice)
            FROM bank_questions b JOIN options o ON o.question = b.question
            WHERE b.bank = ? GROUP BY b.question ORDER BY b.question
        """
        return db.prepare(sql).use { row ->
            row.bindUuid(1, id)
            buildList { while (row.step()) add(ExamQuestion(row.uuid(0), row.getInt(1), row.getInt(2))) }
        }
    }

    private fun insertBank(
        bank: Bank,
        ids: List<Uuid>,
    ) {
        val sql = "INSERT INTO banks(id, name, kind, active, size, current_question, exam_size) VALUES (?, ?, ?, ?, ?, ?, ?)"
        db.prepare(sql).use {
            it.bindUuid(1, bank.id)
            it.bindText(2, bank.name)
            it.bindInt(3, bank.kind.ordinal)
            it.bindBoolean(4, bank.kind == BankKind.Imported)
            it.bindInt(5, bank.size)
            it.bindInt(7, bank.examSize)
            if (ids.isEmpty()) it.bindNull(6) else it.bindUuid(6, if (bank.isList) ids.min() else ids.first())
            it.step()
        }
        db.prepare("INSERT INTO bank_questions(bank, question) VALUES (?, ?)").use { link ->
            link.bindUuid(1, bank.id)
            ids.forEach { id ->
                link.bindUuid(2, id)
                link.step()
                link.reset()
            }
        }
    }

    private inline fun updateMemberships(change: (Item) -> Item) {
        for (entry in recent.entries) {
            entry.setValue(entry.value.withMemberships(entry.value.map(change)))
        }
    }

    fun toggleList(
        id: Uuid,
        item: Item,
    ): Study? {
        val removing = id in item.listIds
        transaction {
            if (removing) {
                removeFromList(id, item.id)
            } else {
                db.prepare("INSERT INTO bank_questions(bank, question) VALUES (?, ?)").use {
                    it.bindUuid(1, id)
                    it.bindUuid(2, item.id)
                    it.step()
                }
                db.prepare("UPDATE banks SET size = size + 1, current_question = coalesce(current_question, ?) WHERE id = ?").use {
                    it.bindUuid(1, item.id)
                    it.bindUuid(2, id)
                    it.step()
                }
            }
        }
        val updated = item.copy(listIds = if (removing) item.listIds - id else item.listIds + id)
        for (entry in recent.entries) {
            val items = entry.value
            if (entry.key == id) {
                val copy = items.toMutableList()
                if (removing) {
                    copy.removeAt(items.positionOf(item.id))
                } else {
                    copy.add(-items.binarySearchBy(item.id) { it.id } - 1, updated.forList())
                }
                entry.setValue(StudyItems(copy))
            } else {
                val index = items.indexOfId(item.id) ?: continue
                val copy = items.toMutableList()
                copy[index] = items[index].copy(listIds = updated.listIds)
                entry.setValue(items.withMemberships(copy))
            }
        }
        return load()
    }

    private fun removeFromList(
        id: Uuid,
        question: Uuid,
    ) {
        db.prepare("DELETE FROM bank_questions WHERE bank = ? AND question = ?").use {
            it.bindUuid(1, id)
            it.bindUuid(2, question)
            it.step()
        }
        // 移除正在作答的题目时优先顺延，已到末尾则回到上一题。
        val sql = """
            UPDATE banks SET size = size - 1,
                current_question = CASE WHEN current_question = ?1 THEN coalesce(
                    (SELECT min(question) FROM bank_questions WHERE bank = ?2 AND question > ?1),
                    (SELECT max(question) FROM bank_questions WHERE bank = ?2)
                ) ELSE current_question END,
                draft = CASE WHEN current_question = ?1 THEN 0 ELSE draft END,
                answer = CASE WHEN current_question = ?1 THEN NULL ELSE answer END,
                active = CASE WHEN size = 1 THEN 0 ELSE active END
            WHERE id = ?2
        """
        db.prepare(sql).use {
            it.bindUuid(1, question)
            it.bindUuid(2, id)
            it.step()
        }
        activateFallback()
    }

    private fun activateFallback() {
        db.execSQL(
            """UPDATE banks SET active = 1
               WHERE id = (SELECT min(id) FROM banks WHERE size > 0)
               AND NOT EXISTS (SELECT 1 FROM banks WHERE active = 1)""",
        )
    }

    private fun insertQuestions(items: List<Item>) {
        val sql = "INSERT INTO questions(id, format, stem, analysis, topic, direct, full_answer) VALUES (?,?,?,?,?,?,?)"
        db.prepare(sql).use { row ->
            db.prepare("INSERT INTO options VALUES (?,?,?,?,?)").use { choice ->
                items.forEach { item ->
                    val id = item.id.toByteArray()
                    val q = item.question
                    row.bindBlob(1, id)
                    row.bindInt(2, q.format.ordinal)
                    row.bindText(3, q.stem)
                    row.bindText(4, q.analysis)
                    row.bindText(5, q.topic)
                    row.bindNullableText(6, q.answers?.direct)
                    row.bindNullableText(7, q.answers?.full)
                    row.step()
                    row.reset()
                    q.options.forEachIndexed { index, option ->
                        choice.bindBlob(1, id)
                        choice.bindInt(2, index)
                        choice.bindText(3, option.text)
                        choice.bindBoolean(4, option.correct)
                        choice.bindBoolean(5, option.fixed)
                        choice.step()
                        choice.reset()
                    }
                }
            }
        }
    }

    private fun indexBank(bankId: Uuid) {
        val sql = """
            INSERT INTO question_search(rowid, body)
            SELECT q.rowid, q.stem || char(10) || q.topic || char(10) || q.analysis || char(10) ||
                coalesce(q.direct, '') || char(10) || coalesce(q.full_answer, '') || char(10) ||
                coalesce((SELECT group_concat(text, char(10)) FROM options WHERE question = q.id), '')
            FROM bank_questions b JOIN questions q ON q.id = b.question
            WHERE b.bank = ?
        """
        db.prepare(sql).use {
            it.bindUuid(1, bankId)
            it.step()
        }
    }

    fun banks(): List<Bank> {
        val sql = """
            SELECT id, name, size, kind, coalesce(correct_count, 0), coalesce(finished, 0), exam_size
            FROM banks LEFT JOIN exams ON bank = id ORDER BY id
        """
        return db.prepare(sql).use { row ->
            buildList {
                while (row.step()) {
                    val kind = BankKind.entries[row.getInt(3)]
                    add(Bank(row.uuid(0), row.getText(1), row.getInt(2), kind, row.getInt(4), row.getBoolean(5), row.getInt(6)))
                }
            }
        }
    }

    fun select(id: Uuid): Study {
        db.prepare("UPDATE banks SET active = (id = ?1) WHERE active = 1 OR id = ?1").use {
            it.bindUuid(1, id)
            it.step()
        }
        return checkNotNull(load())
    }

    fun remove(id: Uuid): Study? {
        transaction {
            db.prepare("DELETE FROM banks WHERE id = ?").use {
                it.bindUuid(1, id)
                it.step()
            }
            activateFallback()
        }
        recent.remove(id)
        updateMemberships { item ->
            if (id in item.listIds) item.copy(listIds = item.listIds - id) else item
        }
        return load()
    }

    fun rename(
        id: Uuid,
        name: String,
    ) {
        db.prepare("UPDATE banks SET name = ? WHERE id = ?").use {
            it.bindText(1, name)
            it.bindUuid(2, id)
            it.step()
        }
    }

    fun load(): Study? {
        val sql = """
            SELECT id, current_question, answer, draft FROM banks WHERE active = 1
        """
        return db.prepare(sql).use {
            if (!it.step()) return null
            val banks = banks()
            val active = it.uuid(0)
            val bank = banks.first { bank -> bank.id == active }
            val answer = if (it.isNull(2)) null else it.getInt(2)
            val items = items(bank)
            val current = it.uuid(1)
            val history =
                if (bank.isExam) {
                    db.prepare("SELECT answer FROM exam_order WHERE bank = ? AND answer IS NOT NULL ORDER BY position").use { row ->
                        row.bindUuid(1, active)
                        buildList { while (row.step()) add(row.getInt(0)) }
                    }
                } else {
                    emptyList()
                }
            Study(banks, bank, items, items.positionOf(current), answer, it.getInt(3), history)
        }
    }

    private fun items(bank: Bank): StudyItems {
        val id = bank.id
        recent.remove(id)?.let { return cache(id, it) }
        val items = StudyItems(readItems(id))
        if (!bank.isExam) return cache(id, items)
        val shuffled =
            db.prepare("SELECT question, choices FROM exam_order WHERE bank = ? ORDER BY position").use { row ->
                row.bindUuid(1, id)
                buildList {
                    while (row.step()) {
                        val item = items[row.uuid(0)]
                        val source = item.question.options
                        val options = row.getBlob(1).map { source[it.toInt()] }
                        add(item.copy(question = item.question.copy(options = options), originalOptions = source))
                    }
                }
            }
        return cache(id, StudyItems(shuffled))
    }

    private fun readItems(bankId: Uuid): List<Item> {
        // 单独读取题单关系，避免同一道题的所有选项随题单数量重复展开。
        val memberships = mutableMapOf<Uuid, MutableSet<Uuid>>()
        val lists = """
            SELECT m.question, m.bank FROM bank_questions b
            JOIN bank_questions m ON m.question = b.question JOIN banks l ON l.id = m.bank
            WHERE b.bank = ? AND l.kind = ${BankKind.Favorite.ordinal}
        """
        db.prepare(lists).use { row ->
            row.bindUuid(1, bankId)
            while (row.step()) memberships.getOrPut(row.uuid(0)) { mutableSetOf() }.add(row.uuid(1))
        }
        // 每批导入的 UUID v7 单调递增，按主键读取保留浏览顺序，题单复用同一组键。
        val sql = """
            SELECT q.id, q.format, q.stem, q.analysis, q.topic, o.text, o.correct, o.choice, o.fixed, q.direct, q.full_answer
            FROM bank_questions b JOIN questions q ON q.id = b.question LEFT JOIN options o ON o.question = b.question
            WHERE b.bank = ? ORDER BY b.question, o.choice
        """
        return db.prepare(sql).use { row ->
            row.bindUuid(1, bankId)
            buildList {
                var options = mutableListOf<Option>()
                while (row.step()) {
                    if (row.isNull(7) || row.getInt(7) == 0) {
                        options = mutableListOf()
                        val id = row.uuid(0)
                        val kind = QuestionKind.entries[row.getInt(1)].key
                        val question =
                            Question(
                                type = if (kind == null) CHOICE else WRITTEN,
                                stem = row.getText(2),
                                options = if (kind == null) options else emptyList(),
                                analysis = row.getText(3),
                                topic = row.getText(4),
                                kind = kind,
                                answers = if (kind == null) null else Answers(row.nullableText(9), row.nullableText(10)),
                            )
                        add(Item(question, id, memberships[id].orEmpty()))
                    }
                    if (!row.isNull(7)) options.add(Option(row.getText(5), row.getBoolean(6), row.getBoolean(8)))
                }
            }
        }
    }

    fun search(
        query: String,
        labels: List<String>,
        ellipsis: String,
        after: Long = 0,
    ): List<SearchHit> {
        if (query.isBlank()) return emptyList()
        var formats = 0
        labels.forEachIndexed { index, label ->
            if (label.contains(query, true)) formats = formats or (1 shl index)
        }
        // detail=none 只索引三元组，取首个三元组筛选候选，再按完整关键词逐字段匹配。
        val prefix = query.take(3)
        val indexed = formats == 0 && prefix.length == 3 && prefix.none { it.isSurrogate() }
        val from = if (indexed) "question_search(?3) s JOIN questions q ON q.rowid = s.rowid" else "questions q"
        val cursor = if (indexed) "s.rowid" else "q.rowid"
        val sql = """
            SELECT $SOURCE_BANK AS source, q.id, q.topic, q.stem,
                CASE
                    WHEN (1 << q.format) & ?2 THEN 't'
                    WHEN instr(lower(q.stem), ?1) OR instr(lower(q.topic), ?1) THEN ''
                    ELSE coalesce(
                        (SELECT 'o' || o.text FROM options o
                         WHERE o.question = q.id AND instr(lower(o.text), ?1) LIMIT 1),
                        CASE WHEN instr(lower(q.direct), ?1) THEN 'r' || q.direct END,
                        CASE WHEN instr(lower(q.full_answer), ?1) THEN 'r' || q.full_answer END,
                        CASE WHEN instr(lower(q.analysis), ?1) THEN 'a' || q.analysis END
                    )
                END AS detail, $cursor, q.format
            FROM $from WHERE $cursor > ?4 AND detail IS NOT NULL AND source IS NOT NULL ORDER BY $cursor LIMIT $SEARCH_PAGE_SIZE
        """
        return db.prepare(sql).use { row ->
            row.bindText(1, query.lowercase())
            row.bindInt(2, formats)
            if (indexed) row.bindText(3, "\"" + prefix.replace("\"", "\"\"") + "\"")
            row.bindLong(4, after)
            buildList {
                while (row.step()) {
                    val typeLabel = labels[row.getInt(6)]
                    val topic = row.getText(2)
                    val detail = row.getText(4)
                    add(
                        SearchHit(
                            row.uuid(0),
                            row.uuid(1),
                            topic.ifBlank { typeLabel },
                            row.getText(3),
                            when {
                                detail == "t" -> if (topic.isBlank()) "" else typeLabel
                                detail.isEmpty() -> ""
                                else -> detail.substring(1).excerpt(query, ellipsis)
                            },
                            row.getLong(5),
                            when (detail.firstOrNull()) {
                                'o' -> MatchKind.Option
                                'r' -> MatchKind.Answer
                                'a' -> MatchKind.Analysis
                                else -> null
                            },
                        ),
                    )
                }
            }
        }
    }

    fun exportBank(id: Uuid): String {
        val bank = banks().first { it.id == id }
        if (bank.isExam) throw UserError(Res.string.cannot_export_exam)
        return QuestionFile.write(items(bank).map { it.question })
    }

    fun saveProgress(study: Study) {
        if (!study.bank.isExam) return savePosition(study)
        transaction {
            savePosition(study)
            if (study.answeredCount > 0) {
                db.prepare("UPDATE exam_order SET answer = ? WHERE bank = ? AND position = ? AND answer IS NULL").use {
                    it.bindInt(1, study.examAnswers.last())
                    it.bindUuid(2, study.bank.id)
                    it.bindInt(3, study.answeredCount - 1)
                    it.step()
                }
            }
            db.prepare("UPDATE exams SET correct_count = ?, finished = ? WHERE bank = ? AND NOT finished").use {
                it.bindInt(1, study.bank.correctCount)
                it.bindBoolean(2, study.examFinished)
                it.bindUuid(3, study.bank.id)
                it.step()
            }
        }
    }

    internal fun savePosition(study: Study) {
        db.prepare("UPDATE banks SET current_question = ?, answer = ?, draft = ? WHERE id = ?").use {
            it.bindUuid(1, study.current.id)
            if (study.answer == null) it.bindNull(2) else it.bindInt(2, study.answer)
            it.bindInt(3, study.draft)
            it.bindUuid(4, study.bank.id)
            it.step()
        }
    }
}

// 只置换所需的前缀，命中缓存时也只读取抽中题目的选项。
private inline fun <T> List<T>.draw(
    count: Int,
    random: Random,
    question: (T) -> ExamQuestion,
): List<ExamQuestion> {
    val indices = IntArray(size) { it }
    return List(count) { i ->
        val j = random.nextInt(i, indices.size)
        val pick = indices[j]
        indices[j] = indices[i]
        question(this[pick])
    }
}

// 每题最多 26 个选项，一个 Int 足够记录所有固定位置。
private class ExamQuestion(
    val id: Uuid,
    val optionCount: Int,
    val fixedMask: Int,
) {
    fun shuffledChoices(random: Random): ByteArray {
        val order = ByteArray(optionCount) { it.toByte() }
        if (fixedMask == 0) {
            order.shuffle(random)
            return order
        }
        val count = optionCount - fixedMask.countOneBits()
        if (count < 2) return order

        val slots = IntArray(count)
        var next = 0
        for (i in order.indices) {
            if (fixedMask and (1 shl i) == 0) slots[next++] = i
        }
        // 只在可移动的位置之间做 Fisher–Yates 交换。
        for (i in slots.lastIndex downTo 1) {
            val a = slots[i]
            val b = slots[random.nextInt(i + 1)]
            val tmp = order[a]
            order[a] = order[b]
            order[b] = tmp
        }
        return order
    }
}

private fun SQLiteStatement.bindUuid(
    index: Int,
    id: Uuid,
) = bindBlob(index, id.toByteArray())

private fun SQLiteStatement.uuid(index: Int) = Uuid.fromByteArray(getBlob(index))

private fun SQLiteStatement.bindNullableText(
    index: Int,
    value: String?,
) {
    if (value == null) bindNull(index) else bindText(index, value)
}

private fun SQLiteStatement.nullableText(index: Int) = if (isNull(index)) null else getText(index)
