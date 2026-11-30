package org.helix.survix.core

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

/**
 * One answer to one question, stored with a `"type"` field like blocks (see `docs/format.md`).
 * Only answered questions appear in a [Response]: a skipped question has no entry.
 */
@Serializable
sealed class AnswerValue {
    @Serializable
    @SerialName("text")
    data class Text(val value: String) : AnswerValue()

    @Serializable
    @SerialName("number")
    data class Number(val value: Double) : AnswerValue()

    @Serializable
    @SerialName("yes_no")
    data class YesNo(val value: Boolean) : AnswerValue()

    @Serializable
    @SerialName("rating")
    data class Rating(val value: Int) : AnswerValue()

    /** A calendar day, as milliseconds since the epoch at 00:00 UTC (what the date picker returns). */
    @Serializable
    @SerialName("date")
    data class Date(val value: Long) : AnswerValue()

    /** Ticked option ids, in the order of the options, and the text typed after "Other". */
    @Serializable
    @SerialName("choice")
    data class Choices(val ids: List<String> = emptyList(), val other: String? = null) : AnswerValue()
}

/**
 * One filled-in survey. [revision] points into [ResponseSet.revisions]: the survey exactly as
 * the respondent saw it, so later edits never change what an old response means.
 */
@Serializable
data class Response(
    val id: String = newId(),
    val submittedAt: Long,
    val revision: Int,
    val answers: Map<String, AnswerValue> = emptyMap(),
)

/** Every response collected for one survey, with each version of the survey they were given. */
@Serializable
data class ResponseSet(
    val surveyId: String,
    val revisions: List<Survey> = emptyList(),
    val responses: List<Response> = emptyList(),
) {
    val count: Int get() = responses.size

    /** The survey a response was given: its revision, or null when the file is damaged. */
    fun surveyFor(response: Response): Survey? = revisions.getOrNull(response.revision)

    /**
     * Adds a response to [survey] as it is now. A new revision is stored only when the
     * blocks changed since the last one (a new title alone does not change what answers mean).
     */
    fun add(survey: Survey, answers: Map<String, AnswerValue>, now: Long, id: String = newId()): Pair<ResponseSet, Response> {
        val last = revisions.lastOrNull()
        val sameAsLast = last != null && last.blocks == survey.blocks
        val revisions = if (sameAsLast) revisions else revisions + survey
        val response = Response(id = id, submittedAt = now, revision = revisions.lastIndex, answers = answers)
        return copy(revisions = revisions, responses = responses + response) to response
    }

    fun remove(responseId: String): ResponseSet = copy(responses = responses.filterNot { it.id == responseId })

    /** Puts a removed response back where it was (by submission time). */
    fun restore(response: Response): ResponseSet =
        if (responses.any { it.id == response.id }) this else copy(responses = (responses + response).sortedBy { it.submittedAt })

    /** True when the survey's blocks changed since the last response was collected. */
    fun editedSince(survey: Survey): Boolean = responses.isNotEmpty() && revisions.lastOrNull()?.blocks != survey.blocks
}

/**
 * Repairs what a hand-edited or foreign file may get wrong: responses pointing at a revision
 * that does not exist, duplicated ids, answers to questions that are not in their revision.
 */
fun ResponseSet.sanitized(): ResponseSet {
    val ids = HashSet<String>()
    val responses = responses.mapNotNull { r ->
        val survey = revisions.getOrNull(r.revision) ?: return@mapNotNull null
        val questions = survey.blocks.filterIsInstance<Question>().map { it.id }.toSet()
        val id = if (r.id.isBlank() || !ids.add(r.id)) newId().also { ids.add(it) } else r.id
        r.copy(id = id, answers = r.answers.filterKeys { it in questions })
    }
    return copy(revisions = revisions.map { it.sanitizedBlocksOnly() }, responses = responses.sortedBy { it.submittedAt })
}

/** Revisions keep their block ids (answers point at them): only repair what does not touch ids. */
private fun Survey.sanitizedBlocksOnly(): Survey = copy(
    blocks = blocks.map { b ->
        when (b) {
            is RatingQuestion -> b.copy(max = b.max.coerceIn(RatingQuestion.MIN_MAX, RatingQuestion.MAX_MAX))
            else -> b
        }
    },
)
