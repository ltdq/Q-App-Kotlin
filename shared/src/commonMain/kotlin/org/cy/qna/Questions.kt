package org.cy.qna

import kotlinx.serialization.KSerializer
import kotlinx.serialization.Serializable
import kotlinx.serialization.SerializationException
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.builtins.serializer
import kotlinx.serialization.encoding.Decoder
import kotlinx.serialization.encoding.Encoder
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonDecoder
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.JsonTransformingSerializer
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.intOrNull
import org.jetbrains.compose.resources.StringResource

const val CHOICE = 1
const val WRITTEN = 2

enum class QuestionKind(
    val label: StringResource,
    val key: String? = null,
) {
    Single(Res.string.single_choice),
    Multiple(Res.string.multiple_choice),
    Judgment(Res.string.judgment),
    Fill(Res.string.fill_blank, "fill"),
    Solution(Res.string.solution, "solution"),
    Proof(Res.string.proof, "proof"),
}

@Serializable
data class Answers(
    val direct: String? = null,
    val full: String? = null,
)

internal fun Int.includes(index: Int) = this and (1 shl index) != 0

internal inline fun List<Option>.mask(predicate: (Option) -> Boolean): Int {
    var result = 0
    forEachIndexed { index, option ->
        if (predicate(option)) result = result or (1 shl index)
    }
    return result
}

// 默认 Int 解码器也接受带引号的数字。
private object QuestionTypeId : KSerializer<Int> {
    override val descriptor = Int.serializer().descriptor

    override fun deserialize(decoder: Decoder): Int {
        val token = (decoder as JsonDecoder).decodeJsonElement()
        return (token as? JsonPrimitive)?.takeUnless { it.isString }?.intOrNull
            ?: throw SerializationException()
    }

    override fun serialize(
        encoder: Encoder,
        value: Int,
    ) = encoder.encodeInt(value)
}

private object OptionFlag : KSerializer<Boolean> {
    override val descriptor = Boolean.serializer().descriptor

    override fun deserialize(decoder: Decoder): Boolean {
        val token = (decoder as JsonDecoder).decodeJsonElement()
        return (token as? JsonPrimitive)?.takeUnless { it.isString }?.booleanOrNull
            ?: throw SerializationException()
    }

    override fun serialize(
        encoder: Encoder,
        value: Boolean,
    ) = encoder.encodeBoolean(value)
}

@Serializable
data class Option(
    val text: String,
    @Serializable(with = OptionFlag::class)
    val correct: Boolean = false,
    @Serializable(with = OptionFlag::class)
    val fixed: Boolean = false,
)

@Serializable
data class Question(
    @Serializable(with = QuestionTypeId::class)
    val type: Int,
    val stem: String,
    val options: List<Option> = emptyList(),
    val analysis: String = "",
    val topic: String = "",
    val kind: String? = null,
    val answers: Answers? = null,
) {
    val correctMask get() = options.mask { it.correct }

    val format: QuestionKind
        get() =
            when {
                type == WRITTEN -> QuestionKind.entries.first { it.key == kind }
                correctMask.countOneBits() > 1 -> QuestionKind.Multiple
                isJudgment -> QuestionKind.Judgment
                else -> QuestionKind.Single
            }

    internal val isJudgment get() = options.size == 2 && options[0].text == "正确" && options[1].text == "错误"

    internal fun choiceText(
        mask: Int,
        separator: String = "、",
    ) = options.indices.filter { mask.includes(it) }.joinToString(separator) { options[it].text }
}

enum class MatchKind { Option, Answer, Analysis }

internal fun Question.matches(
    query: String,
    typeLabel: String,
): Boolean =
    topic.contains(query, true) ||
        stem.contains(query, true) ||
        typeLabel.contains(query, true) ||
        options.any { it.text.contains(query, true) } ||
        answers?.direct?.contains(query, true) == true ||
        answers?.full?.contains(query, true) == true ||
        analysis.contains(query, true)

internal fun Question.matchDetail(
    query: String,
    typeLabel: String,
    ellipsis: String,
): Pair<MatchKind?, String> {
    if (query.isEmpty() || topic.contains(query, true) || stem.contains(query, true)) return null to ""
    if (typeLabel.contains(query, true)) return null to if (topic.isBlank()) "" else typeLabel
    val option = options.firstOrNull { it.text.contains(query, true) }
    if (option != null) return MatchKind.Option to option.text.excerpt(query, ellipsis)
    answers?.direct?.takeIf { it.contains(query, true) }?.let { return MatchKind.Answer to it.excerpt(query, ellipsis) }
    answers?.full?.takeIf { it.contains(query, true) }?.let { return MatchKind.Answer to it.excerpt(query, ellipsis) }
    return if (analysis.contains(query, true)) MatchKind.Analysis to analysis.excerpt(query, ellipsis) else null to ""
}

internal fun String.excerpt(
    query: String,
    ellipsis: String,
): String {
    val start = (indexOf(query, ignoreCase = true) - 12).coerceAtLeast(0)
    val end = (start + 64).coerceAtMost(length)
    return buildString {
        if (start > 0) append(ellipsis)
        append(this@excerpt.substring(start, end).replace('\n', ' '))
        if (end < this@excerpt.length) append(ellipsis)
    }
}

// 按题检查字段是否出现，避免显式 null 或空选项数组被默认值掩盖。
private object InputQuestion : JsonTransformingSerializer<Question>(Question.serializer()) {
    override fun transformDeserialize(element: JsonElement): JsonElement {
        if (element !is JsonObject || JsonNull in element.values ||
            (element["answers"] as? JsonObject)?.containsValue(JsonNull) == true ||
            ("options" in element && ("answers" in element || "kind" in element))
        ) {
            throw SerializationException()
        }
        return element
    }
}

object QuestionFile {
    private val json = Json { prettyPrint = true }

    fun read(source: String): List<Question> {
        val rows =
            try {
                json.decodeFromString(ListSerializer(InputQuestion), source)
            } catch (_: SerializationException) {
                throw UserError(Res.string.invalid_question_file)
            }
        if (rows.isEmpty()) throw UserError(Res.string.empty_question_file)
        rows.forEachIndexed { index, q ->
            val row = index + 1
            if (q.stem.isBlank()) throw UserError(Res.string.missing_stem, row)
            when (q.type) {
                CHOICE -> {
                    if (q.options.size !in 2..26 || q.options.any { it.text.isBlank() }) throw UserError(Res.string.invalid_options, row)
                    if (q.correctMask == 0) throw UserError(Res.string.invalid_answer, row)
                    if (q.isJudgment && (q.options.any { !it.fixed } || q.correctMask.countOneBits() != 1)) {
                        throw UserError(Res.string.invalid_judgment, row)
                    }
                }

                WRITTEN -> {
                    val a = q.answers ?: throw UserError(Res.string.invalid_written, row)
                    if (a.direct?.isBlank() == true || a.full?.isBlank() == true) throw UserError(Res.string.invalid_written, row)
                    when (q.kind) {
                        "fill" -> if (a.direct == null || a.full != null) throw UserError(Res.string.invalid_fill, row)
                        "solution", "proof" -> if (a.full == null) throw UserError(Res.string.invalid_written, row)
                        else -> throw UserError(Res.string.unsupported_question_type, row)
                    }
                }

                else -> {
                    throw UserError(Res.string.unsupported_question_type, row)
                }
            }
        }
        return rows
    }

    fun write(questions: List<Question>): String = json.encodeToString(questions)
}
