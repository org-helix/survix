package org.helix.survix.core

import java.io.File
import java.nio.file.Files
import java.time.ZoneOffset
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class ResponsesTest {
    private val dir: File = Files.createTempDirectory("survix-responses").toFile()

    @AfterTest
    fun cleanup() {
        dir.deleteRecursively()
    }

    private val name = TextQuestion(id = "name", label = "Your name", required = true)
    private val age = NumberQuestion(id = "age", label = "Age", min = 0.0, max = 120.0)
    private val ok = YesNoQuestion(id = "ok", label = "Happy?")
    private val stars = RatingQuestion(id = "stars", label = "Stars", max = 5)
    private val day = DateQuestion(id = "day", label = "Day")
    private val how = ChoiceQuestion(
        id = "how",
        label = "How did you come?",
        options = listOf(Choice("foot", "On foot"), Choice("bus", "By bus")),
        multiple = true,
        allowOther = true,
    )
    private val survey = Survey(id = "s1", title = "T", blocks = listOf(SectionBlock(id = "sec", title = "Part"), name, age, ok, stars, day, how))

    private val labels = CsvLabels(submittedAt = "Submitted", yes = "Yes", no = "No", other = "Other", untitledQuestion = { "Question $it" })

    /* ── Draft checks ─────────────────────────────────────────────────── */

    @Test
    fun `required, number and bounds problems`() {
        val empty = Draft()
        assertEquals(mapOf<String, Problem>("name" to Problem.Required), empty.problems(survey))
        val d = Draft(values = mapOf("name" to "Ana", "age" to "abc"))
        assertEquals(Problem.NotANumber, d.problemOf(age))
        assertEquals(Problem.AboveMax(120.0), d.copy(values = d.values + ("age" to "130")).problemOf(age))
        assertEquals(Problem.BelowMin(0.0), d.copy(values = d.values + ("age" to "-1")).problemOf(age))
        assertNull(d.copy(values = d.values + ("age" to "41,5")).problemOf(age), "a comma is a decimal point")
    }

    @Test
    fun `other alone counts only with text`() {
        val required = how.copy(required = true)
        assertEquals(Problem.Required, Draft(choices = mapOf("how" to setOf(Draft.OTHER))).problemOf(required))
        assertNull(Draft(choices = mapOf("how" to setOf(Draft.OTHER)), other = mapOf("how" to "Bike")).problemOf(required))
    }

    @Test
    fun `a draft becomes typed answers, skipped questions left out`() {
        val d = Draft(
            values = mapOf("name" to "  Ana ", "age" to "41,5", "ok" to Draft.YES, "stars" to "4", "day" to "1764460800000"),
            choices = mapOf("how" to setOf("bus", Draft.OTHER, "foot")),
            other = mapOf("how" to " Bike "),
        )
        assertEquals(
            mapOf(
                "name" to AnswerValue.Text("Ana"),
                "age" to AnswerValue.Number(41.5),
                "ok" to AnswerValue.YesNo(true),
                "stars" to AnswerValue.Rating(4),
                "day" to AnswerValue.Date(1764460800000),
                // Options keep the survey's order, whatever the order they were ticked in.
                "how" to AnswerValue.Choices(listOf("foot", "bus"), "Bike"),
            ),
            d.toAnswers(survey),
        )
        assertEquals(mapOf("name" to AnswerValue.Text("Bo")), Draft(values = mapOf("name" to "Bo", "stars" to "9")).toAnswers(survey))
    }

    /* ── Revisions ────────────────────────────────────────────────────── */

    @Test
    fun `a revision is stored only when the blocks change`() {
        var set = ResponseSet("s1")
        set = set.add(survey, mapOf("name" to AnswerValue.Text("A")), now = 1).first
        set = set.add(survey.copy(title = "Renamed"), mapOf("name" to AnswerValue.Text("B")), now = 2).first
        assertEquals(1, set.revisions.size, "a new title does not change what answers mean")
        assertFalse(set.editedSince(survey))

        val edited = survey.copy(blocks = survey.blocks - age)
        assertTrue(set.editedSince(edited))
        set = set.add(edited, mapOf("name" to AnswerValue.Text("C")), now = 3).first
        assertEquals(2, set.revisions.size)
        assertEquals(listOf(0, 0, 1), set.responses.map { it.revision })
        assertEquals(survey.blocks, set.surveyFor(set.responses.first())?.blocks, "old responses keep the questions they were given")
    }

    @Test
    fun `remove and restore keep the order`() {
        var set = ResponseSet("s1")
        repeat(3) { i -> set = set.add(survey, emptyMap(), now = i.toLong(), id = "r$i").first }
        val second = set.responses[1]
        set = set.remove("r1")
        assertEquals(listOf("r0", "r2"), set.responses.map { it.id })
        assertEquals(listOf("r0", "r1", "r2"), set.restore(second).responses.map { it.id })
        assertEquals(3, set.restore(second).restore(second).count, "restoring twice adds nothing")
    }

    @Test
    fun `sanitizing drops broken responses and answers to unknown questions`() {
        val set = ResponseSet(
            surveyId = "s1",
            revisions = listOf(survey),
            responses = listOf(
                Response(id = "a", submittedAt = 2, revision = 0, answers = mapOf("name" to AnswerValue.Text("A"), "ghost" to AnswerValue.Rating(1))),
                Response(id = "a", submittedAt = 1, revision = 0),
                Response(id = "b", submittedAt = 3, revision = 7),
            ),
        ).sanitized()
        assertEquals(2, set.count)
        assertEquals(listOf(1L, 2L), set.responses.map { it.submittedAt })
        assertEquals(2, set.responses.map { it.id }.toSet().size, "duplicated ids get new ones")
        assertEquals(setOf("name"), set.responses.last().answers.keys)
    }

    /* ── CSV ──────────────────────────────────────────────────────────── */

    @Test
    fun `csv has a header, one row per response, quoting and formula guard`() {
        var set = ResponseSet("s1")
        set = set.add(
            survey,
            mapOf(
                "name" to AnswerValue.Text("Doe, \"Jo\""),
                "age" to AnswerValue.Number(42.0),
                "ok" to AnswerValue.YesNo(false),
                "stars" to AnswerValue.Rating(5),
                "day" to AnswerValue.Date(1764460800000),
                "how" to AnswerValue.Choices(listOf("foot", "bus"), "=cmd()"),
            ),
            now = 1764504000000,
        ).first
        set = set.add(survey, mapOf("name" to AnswerValue.Text("=1+1")), now = 1764507600000).first

        val csv = ResponseCsv.render(set, survey, labels, ZoneOffset.UTC)
        assertTrue(csv.startsWith(ResponseCsv.BOM))
        val lines = csv.removePrefix(ResponseCsv.BOM).split("\r\n")
        assertEquals("Submitted,Your name,Age,Happy?,Stars,Day,How did you come?", lines[0])
        assertEquals(
            "2025-11-30 12:00,\"Doe, \"\"Jo\"\"\",42,No,5,2025-11-30,\"On foot; By bus; Other: =cmd()\"",
            lines[1],
        )
        assertEquals("2025-11-30 13:00,'=1+1,,,,,", lines[2], "free text that looks like a formula is guarded")
        assertEquals("", lines.last(), "the file ends with a line break")
    }

    @Test
    fun `csv keeps questions removed since, and labels of the revision answered`() {
        var set = ResponseSet("s1")
        set = set.add(survey, mapOf("age" to AnswerValue.Number(30.0), "how" to AnswerValue.Choices(listOf("bus"))), now = 0).first
        val today = survey.copy(
            blocks = listOf(name, how.copy(label = "Transport", options = listOf(Choice("bus", "Coach")))),
        )
        val columns = ResponseCsv.columns(set, today).map { it.id }
        assertEquals(listOf("name", "how", "age", "ok", "stars", "day"), columns)
        val row = ResponseCsv.render(set, today, labels, ZoneOffset.UTC).removePrefix(ResponseCsv.BOM).split("\r\n")
        assertEquals("Submitted,Your name,Transport,Age,Happy?,Stars,Day", row[0])
        assertEquals("1970-01-01 00:00,,By bus,30,,,", row[1])
    }

    /* ── Storage and file format ──────────────────────────────────────── */

    @Test
    fun `store saves, loads and deletes, and removes the file when empty`() {
        val store = ResponseStore(File(dir, "responses"))
        val set = ResponseSet("s1").add(survey, mapOf("name" to AnswerValue.Text("A")), now = 5).first
        store.save(set)
        assertEquals(listOf(set), store.loadAll().sets)
        store.save(set.copy(responses = emptyList()))
        assertTrue(store.loadAll().sets.isEmpty())
        assertTrue(File(dir, "responses").listFiles().orEmpty().isEmpty(), "no file and no temporary file left")
    }

    @Test
    fun `a damaged responses file is reported, not fatal`() {
        val responses = File(dir, "responses").apply { mkdirs() }
        File(responses, "s1.responses.json").writeText("{ not json")
        val loaded = ResponseStore(responses).loadAll()
        assertTrue(loaded.sets.isEmpty())
        assertEquals(1, loaded.unreadable.size)
    }

    @Test
    fun `responses travel with their survey in an export`() {
        val set = ResponseSet("s1").add(survey, mapOf("ok" to AnswerValue.YesNo(true)), now = 9).first
        val other = ResponseSet("elsewhere").add(survey, emptyMap(), now = 1).first
        val text = SurvixFormat.encode(listOf(survey), listOf(set, other))
        val decoded = SurvixFormat.decodeDocument(text)
        assertEquals(listOf(survey), decoded.surveys)
        assertEquals(listOf(set), decoded.responses, "only responses to exported surveys are written")
    }

    @Test
    fun `version 1 files still open, without responses`() {
        val v1 = """{"format":"survix","version":1,"surveys":[{"id":"a","title":"T","blocks":[]}]}"""
        val decoded = SurvixFormat.decodeDocument(v1)
        assertEquals("T", decoded.surveys.single().title)
        assertTrue(decoded.responses.isEmpty())
    }

    @Test
    fun `responses follow their survey when its id is repaired`() {
        val text = """{"format":"survix","version":2,"surveys":[{"id":"../bad","title":"T","blocks":[{"type":"yes_no","id":"q"}]}],
            "responses":[{"surveyId":"../bad","revisions":[{"id":"../bad","blocks":[{"type":"yes_no","id":"q"}]}],
            "responses":[{"id":"r","submittedAt":1,"revision":0,"answers":{"q":{"type":"yes_no","value":true}}}]}]}"""
        val decoded = SurvixFormat.decodeDocument(text)
        val id = decoded.surveys.single().id
        assertTrue(SurveyStore.isSafeId(id))
        assertEquals(id, decoded.responses.single().surveyId)
        assertEquals(AnswerValue.YesNo(true), decoded.responses.single().responses.single().answers["q"])
    }
}
