package org.helix.survix.core

import java.time.Instant
import java.time.ZoneId
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter

/** Words used in the CSV export, supplied by the app in the interface language. */
data class CsvLabels(
    val submittedAt: String,
    val yes: String,
    val no: String,
    val other: String,
    /** Header of a question with no label; receives its number. */
    val untitledQuestion: (number: Int) -> String,
)

/**
 * Responses as CSV (RFC 4180): one row per response, one column per question. Opens in any
 * spreadsheet: UTF-8 with a byte-order mark (so accents survive Excel), CRLF line ends, and
 * free text that could be read as a formula (`=`, `+`, `-`, `@`) is prefixed with `'`.
 *
 * Columns follow the survey as it is now; questions that only exist in older revisions come
 * after them, so no answer is ever dropped. Choice answers use the labels of the revision the
 * respondent saw.
 */
object ResponseCsv {
    const val BOM = "﻿"
    const val EXTENSION = ".csv"
    const val MIME = "text/csv"

    fun render(set: ResponseSet, current: Survey, l: CsvLabels, zone: ZoneId = ZoneId.systemDefault()): String {
        val columns = columns(set, current)
        val time = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm").withZone(zone)
        val day = DateTimeFormatter.ISO_LOCAL_DATE.withZone(ZoneOffset.UTC)

        val rows = ArrayList<List<String>>()
        rows += listOf(l.submittedAt) + columns.mapIndexed { i, q -> q.label.trim().ifEmpty { l.untitledQuestion(i + 1) } }
        for (response in set.responses) {
            val revision = set.surveyFor(response)
            rows += listOf(time.format(Instant.ofEpochMilli(response.submittedAt))) + columns.map { column ->
                val answer = response.answers[column.id] ?: return@map ""
                val question = revision?.blocks?.firstOrNull { it.id == column.id } as? Question ?: column
                cell(answer, question, l, day)
            }
        }
        return BOM + rows.joinToString("\r\n", postfix = "\r\n") { row -> row.joinToString(",") { quote(it) } }
    }

    /** The questions to show as columns: today's survey first, then those removed since. */
    fun columns(set: ResponseSet, current: Survey): List<Question> {
        val seen = LinkedHashMap<String, Question>()
        current.blocks.filterIsInstance<Question>().forEach { seen[it.id] = it }
        for (revision in set.revisions.asReversed()) {
            revision.blocks.filterIsInstance<Question>().forEach { if (it.id !in seen) seen[it.id] = it }
        }
        return seen.values.toList()
    }

    private fun cell(answer: AnswerValue, q: Question, l: CsvLabels, day: DateTimeFormatter): String = when (answer) {
        is AnswerValue.Text -> safe(answer.value)
        is AnswerValue.Number -> MarkdownExport.fmt(answer.value)
        is AnswerValue.YesNo -> if (answer.value) l.yes else l.no
        is AnswerValue.Rating -> answer.value.toString()
        is AnswerValue.Date -> day.format(Instant.ofEpochMilli(answer.value))
        is AnswerValue.Choices -> {
            val labels = (q as? ChoiceQuestion)?.options.orEmpty().associate { it.id to it.label }
            val picked = answer.ids.map { labels[it]?.trim()?.ifEmpty { null } ?: it }
            val other = answer.other?.let { "${l.other}: ${it.trim()}" }
            safe((picked + listOfNotNull(other)).joinToString("; "))
        }
    }

    /** Free text starting like a formula is shown as text, not run, by spreadsheets. */
    private fun safe(text: String): String = if (text.isNotEmpty() && text[0] in "=+-@\t\r") "'$text" else text

    private fun quote(text: String): String =
        if (text.any { it == ',' || it == '"' || it == '\n' || it == '\r' || it == ';' }) "\"" + text.replace("\"", "\"\"") + "\"" else text
}
