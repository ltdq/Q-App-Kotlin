package org.cy.qna

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.IO
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.jetbrains.compose.resources.StringResource
import org.jetbrains.compose.resources.getString
import kotlin.uuid.Uuid

class StudyModel(
    path: String,
) : ViewModel() {
    private val worker = Dispatchers.IO.limitedParallelism(1)
    private val connection = lazy { Library(path) }
    private val db by connection
    private val state = MutableStateFlow<Study?>(null)
    val study = state.asStateFlow()
    private val catalogue = MutableStateFlow<List<Bank>>(emptyList())
    val banks = catalogue.asStateFlow()
    private val notifications = Channel<String>(Channel.BUFFERED)
    val messages = notifications.receiveAsFlow()
    private val ready = MutableStateFlow(false)
    val loaded = ready.asStateFlow()
    private val failure = MutableStateFlow<String?>(null)
    val loadError = failure.asStateFlow()

    init {
        load()
    }

    private fun runTask(
        fallback: StringResource,
        block: suspend () -> Unit,
    ) {
        viewModelScope.launch(worker) {
            try {
                block()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                val message = if (e is UserError) getString(e.resource, *e.args) else getString(fallback)
                if (ready.value) notifications.send(message) else failure.value = message
            }
        }
    }

    private fun publish(study: Study?) {
        catalogue.value = study?.banks ?: db.banks()
        state.value = study
    }

    fun load() =
        runTask(Res.string.error_load_library) {
            failure.value = null
            publish(db.initialize())
            ready.value = true
        }

    fun select(id: Uuid) = runTask(Res.string.error_open_bank) { state.value = db.select(id) }

    internal suspend fun search(
        query: String,
        after: Long,
    ) = withContext(worker) {
        db.search(query, QuestionKind.entries.map { getString(it.label) }, getString(Res.string.excerpt_ellipsis), after)
    }

    fun openQuestion(
        bankId: Uuid,
        id: Uuid,
    ) = runTask(Res.string.error_open_question) {
        val active = state.value!!
        val source = if (active.bank.id == bankId) active else db.select(bankId)
        val next = source.focus(id)
        if (next !== source) db.saveProgress(next)
        state.value = next
    }

    fun createList(
        name: String,
        ids: List<Uuid>,
    ) = runTask(Res.string.error_create_list) {
        db.createList(name.trim(), ids)
        publish(db.load())
    }

    fun createExam(
        name: String,
        sourceId: Uuid,
        count: Int,
    ) = runTask(Res.string.error_create_exam) {
        val exam = db.createExam(name, sourceId, count)
        val active = state.value!!
        publish(active.copy(banks = active.banks + exam))
    }

    fun remove(id: Uuid) =
        runTask(Res.string.error_remove_bank) {
            publish(db.remove(id))
        }

    fun rename(
        id: Uuid,
        name: String,
    ) = runTask(Res.string.error_rename) {
        db.rename(id, name.trim())
        publish(db.load())
    }

    fun importBank(
        name: String? = null,
        read: () -> String,
    ) = runTask(Res.string.error_import_bank) {
        val study = db.importBank(read(), name?.trim()?.takeIf { it.isNotEmpty() } ?: nextBankName(catalogue.value))
        publish(study)
        notifications.trySend(getString(Res.string.bank_imported, study.bank.size, study.bank.name))
    }

    fun exportBank(
        id: Uuid,
        write: (String) -> Unit,
    ) = runTask(Res.string.error_export_bank) {
        write(db.exportBank(id))
        notifications.trySend(getString(Res.string.bank_exported))
    }

    private fun updateProgress(
        questionId: Uuid? = null,
        change: Study.() -> Study,
    ) = runTask(Res.string.error_save_progress) {
        val active = state.value!!
        // 自动翻页时，离场卡片仍可能收到第二次点击。
        if (questionId != null && active.current.id != questionId) return@runTask
        val next = active.change()
        if (next === active) return@runTask
        if (active.answeredCount == next.answeredCount && active.examFinished == next.examFinished) {
            db.savePosition(next)
        } else {
            db.saveProgress(next)
        }
        publish(next)
    }

    fun respond(
        choice: Int,
        questionId: Uuid,
    ) = updateProgress(questionId) { respond(choice) }

    fun confirmChoices(questionId: Uuid) = updateProgress(questionId) { confirmChoices() }

    fun preview(questionId: Uuid) = updateProgress(questionId) { preview() }

    fun skip(questionId: Uuid) = updateProgress(questionId) { skip() }

    fun turnPage(
        forward: Boolean,
        questionId: Uuid,
    ) = updateProgress(questionId) { turnPage(forward) }

    fun finishExam() = updateProgress { this.finishExam() }

    fun review(index: Int) = updateProgress { this.review(index) }

    fun focus(index: Int) = updateProgress { this.focus(index) }

    fun toggleList(id: Uuid) =
        runTask(Res.string.error_save_bookmark) {
            publish(db.toggleList(id, state.value!!.current))
        }

    override fun onCleared() {
        if (connection.isInitialized()) db.close()
    }
}

private suspend fun nextBankName(banks: List<Bank>): String {
    val names = banks.mapTo(mutableSetOf()) { it.name }
    val base = getString(Res.string.unnamed_bank)
    var name = base
    var number = 2
    while (name in names) name = getString(Res.string.numbered_name, base, number++)
    return name
}
