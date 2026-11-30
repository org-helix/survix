package org.helix.survix.core

/**
 * What a respondent has typed so far, as the form holds it: text for every field, ticked
 * option ids for choice questions. Shared by the preview and by response collection, so
 * both check answers the same way.
 */
data class Draft(
    /** Text, number, yes/no (`"yes"`, `"no"`), rating (`"1"`…) and date (epoch millis) answers. */
    val values: Map<String, String> = emptyMap(),
    /** Ticked option ids of choice questions. [OTHER] stands for the "Other" option. */
    val choices: Map<String, Set<String>> = emptyMap(),
    /** Text typed after "Other". */
    val other: Map<String, String> = emptyMap(),
) {
    companion object {
        const val OTHER = "__other__"
        const val YES = "yes"
        const val NO = "no"
    }
}

/** Why a question's answer is not acceptable yet. */
sealed interface Problem {
    data object Required : Problem
    data object NotANumber : Problem
    data class BelowMin(val min: Double) : Problem
    data class AboveMax(val max: Double) : Problem
}

/** Reads a number the way people type it: `3,5` and `3.5` are the same. */
fun parseNumber(text: String): Double? = text.trim().replace(',', '.').toDoubleOrNull()

private fun Draft.isAnswered(q: Question): Boolean = when (q) {
    is ChoiceQuestion -> {
        val picked = choices[q.id].orEmpty()
        picked.isNotEmpty() && (Draft.OTHER !in picked || other[q.id].orEmpty().isNotBlank() || picked.size > 1)
    }
    else -> values[q.id].orEmpty().isNotBlank()
}

/** The problem with [q]'s answer in this draft, or null when it can be sent. */
fun Draft.problemOf(q: Question): Problem? {
    if (!isAnswered(q)) return if (q.required) Problem.Required else null
    if (q is NumberQuestion) {
        val n = parseNumber(values[q.id].orEmpty()) ?: return Problem.NotANumber
        q.min?.let { if (n < it) return Problem.BelowMin(it) }
        q.max?.let { if (n > it) return Problem.AboveMax(it) }
    }
    return null
}

/** Every question of [survey] whose answer is not acceptable, in survey order. */
fun Draft.problems(survey: Survey): Map<String, Problem> =
    survey.blocks.filterIsInstance<Question>().mapNotNull { q -> problemOf(q)?.let { q.id to it } }.toMap()

/**
 * The answers to store for [survey]: one entry per answered question, typed. Call only once
 * [problems] is empty; a value that still does not parse is left out rather than stored wrong.
 */
fun Draft.toAnswers(survey: Survey): Map<String, AnswerValue> {
    val draft = this
    return buildMap {
        for (q in survey.blocks.filterIsInstance<Question>()) {
            if (!draft.isAnswered(q)) continue
            val text = draft.values[q.id].orEmpty().trim()
            val answer: AnswerValue? = when (q) {
                is TextQuestion -> AnswerValue.Text(text)
                is NumberQuestion -> parseNumber(text)?.let { AnswerValue.Number(it) }
                is YesNoQuestion -> when (text) {
                    Draft.YES -> AnswerValue.YesNo(true)
                    Draft.NO -> AnswerValue.YesNo(false)
                    else -> null
                }
                is RatingQuestion -> text.toIntOrNull()?.takeIf { it in 1..q.max }?.let { AnswerValue.Rating(it) }
                is DateQuestion -> text.toLongOrNull()?.let { AnswerValue.Date(it) }
                is ChoiceQuestion -> {
                    val picked = draft.choices[q.id].orEmpty()
                    val ids = q.options.map { it.id }.filter { it in picked }
                    val typed = draft.other[q.id]?.trim()?.takeIf { Draft.OTHER in picked && q.allowOther && it.isNotEmpty() }
                    if (ids.isEmpty() && typed == null) null else AnswerValue.Choices(ids, typed)
                }
            }
            if (answer != null) put(q.id, answer)
        }
    }
}
