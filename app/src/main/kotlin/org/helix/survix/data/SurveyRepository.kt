package org.helix.survix.data

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.helix.survix.core.AnswerValue
import org.helix.survix.core.Response
import org.helix.survix.core.ResponseSet
import org.helix.survix.core.ResponseStore
import org.helix.survix.core.Survey
import org.helix.survix.core.SurveyStore
import org.helix.survix.core.SurvixFormat
import org.helix.survix.core.duplicated
import org.helix.survix.core.prepareImport
import java.io.File
import java.io.IOException
import java.util.concurrent.Executors

/**
 * The surveys of this phone, and the responses collected for them. Edits are applied in
 * memory at once (the UI never waits) and written to disk shortly after; responses are
 * written at once. All disk work runs on one background thread, in order.
 */
class SurveyRepository(dir: File, responsesDir: File, private val scope: CoroutineScope) {
    private val store = SurveyStore(dir)
    private val responseStore = ResponseStore(responsesDir)
    private val disk = Executors.newSingleThreadExecutor { Thread(it, "survix-disk") }.asCoroutineDispatcher()

    private val _surveys = MutableStateFlow<List<Survey>?>(null)

    /** Newest first. Null while the first load is running. */
    val surveys: StateFlow<List<Survey>?> = _surveys.asStateFlow()

    private val _unreadableFiles = MutableStateFlow(0)

    /** How many stored files could not be read at startup. */
    val unreadableFiles: StateFlow<Int> = _unreadableFiles.asStateFlow()

    private val _saveErrors = MutableSharedFlow<Unit>(extraBufferCapacity = 1)

    /** Emits when a write to disk failed (full storage, for example). */
    val saveErrors: SharedFlow<Unit> = _saveErrors.asSharedFlow()

    private val _responses = MutableStateFlow<Map<String, ResponseSet>>(emptyMap())

    /** Responses by survey id. Surveys with no response have no entry. */
    val responses: StateFlow<Map<String, ResponseSet>> = _responses.asStateFlow()

    /** Pending writes by survey id. Only touched on the main thread. */
    private val pending = HashMap<String, Job>()

    init {
        scope.launch {
            val (loaded, sets) = withContext(disk) {
                val loaded = store.loadAll()
                val sets = responseStore.loadAll()
                // Responses to a survey that is gone (deleted, and the app closed since) are
                // removed; those whose survey file is only unreadable are kept for later.
                val known = loaded.surveys.map { it.id }.toSet() +
                    loaded.unreadable.map { it.name.removeSuffix(SurvixFormat.EXTENSION) }
                sets.sets.filter { it.surveyId !in known }.forEach { responseStore.delete(it.surveyId) }
                loaded to sets.sets.filter { it.surveyId in known }
            }
            _unreadableFiles.value = loaded.unreadable.size
            // Keep anything created while the load was running (an example, an import).
            _surveys.update { early ->
                val created = early.orEmpty()
                (created + loaded.surveys.filterNot { s -> created.any { it.id == s.id } }).sortedByDescending { it.updatedAt }
            }
            _responses.update { early -> sets.associateBy { it.surveyId } + early }
        }
    }

    suspend fun awaitLoaded(): List<Survey> = surveys.filterNotNull().first()

    fun get(id: String): Survey? = _surveys.value?.firstOrNull { it.id == id }

    /**
     * Stores [survey] in memory now and on disk after [delayMs] (edits made meanwhile
     * replace the pending write). The survey moves to the top of the list.
     */
    fun put(survey: Survey, touch: Boolean = true, delayMs: Long = SAVE_DELAY_MS) {
        val s = if (touch) survey.copy(updatedAt = now()) else survey
        _surveys.update { list ->
            (listOf(s) + list.orEmpty().filterNot { it.id == s.id }).sortedByDescending { it.updatedAt }
        }
        schedule(s.id, delayMs)
    }

    fun create(survey: Survey) {
        val t = now()
        put(survey.copy(createdAt = t, updatedAt = t), touch = false, delayMs = 0)
    }

    fun duplicate(id: String, title: (String) -> String): Survey? {
        val source = get(id) ?: return null
        val copy = source.duplicated(now(), title(source.title))
        put(copy, touch = false, delayMs = 0)
        return copy
    }

    /** Removes the survey and returns it, so the caller can offer to undo with [restore]. */
    fun delete(id: String): Survey? {
        val survey = get(id) ?: return null
        pending.remove(id)?.cancel()
        _surveys.update { list -> list?.filterNot { it.id == id } }
        scope.launch(disk) { store.delete(id) }
        return survey
    }

    fun restore(survey: Survey) = put(survey, touch = false, delayMs = 0)

    /**
     * Adds imported surveys, and the responses that came with them, without ever replacing an
     * existing survey. Returns how many surveys were added.
     */
    suspend fun import(incoming: List<Survey>, responses: List<ResponseSet> = emptyList()): Int {
        val existing = awaitLoaded().map { it.id }.toSet()
        val ready = prepareImport(incoming, existing, now())
        ready.forEach { put(it, touch = false, delayMs = 0) }
        // A survey may get a new id on import: its responses follow it.
        val newIds = incoming.zip(ready).associate { (before, after) -> before.id to after.id }
        responses.forEach { set -> newIds[set.surveyId]?.let { saveResponses(set.copy(surveyId = it)) } }
        return ready.size
    }

    /* ── Responses ─────────────────────────────────────────────────────── */

    fun responsesOf(surveyId: String): ResponseSet = _responses.value[surveyId] ?: ResponseSet(surveyId)

    /** Records a response to [survey] as it is now. Written to disk at once. */
    fun addResponse(survey: Survey, answers: Map<String, AnswerValue>): Response {
        val (set, response) = responsesOf(survey.id).add(survey, answers, now())
        saveResponses(set)
        return response
    }

    /** Removes one response and returns it, so the caller can offer to undo with [restoreResponse]. */
    fun deleteResponse(surveyId: String, responseId: String): Response? {
        val set = _responses.value[surveyId] ?: return null
        val removed = set.responses.firstOrNull { it.id == responseId } ?: return null
        saveResponses(set.remove(responseId))
        return removed
    }

    fun restoreResponse(surveyId: String, response: Response) = saveResponses(responsesOf(surveyId).restore(response))

    /** Removes every response to a survey and returns them, for undo. */
    fun clearResponses(surveyId: String): ResponseSet? {
        val set = _responses.value[surveyId]?.takeIf { it.responses.isNotEmpty() } ?: return null
        saveResponses(set.copy(responses = emptyList()))
        return set
    }

    fun restoreResponses(set: ResponseSet) = saveResponses(set)

    private fun saveResponses(set: ResponseSet) {
        _responses.update { map -> if (set.responses.isEmpty()) map - set.surveyId else map + (set.surveyId to set) }
        scope.launch {
            val ok = withContext(disk) {
                try {
                    responseStore.save(set)
                    true
                } catch (e: IOException) {
                    false
                }
            }
            if (!ok) _saveErrors.tryEmit(Unit)
        }
    }

    /** Writes every pending edit now. Called when the app goes to the background. */
    fun flush() {
        pending.keys.toList().forEach { schedule(it, 0) }
    }

    private fun schedule(id: String, delayMs: Long) {
        pending.remove(id)?.cancel()
        pending[id] = scope.launch {
            if (delayMs > 0) delay(delayMs)
            val survey = get(id) ?: return@launch
            val ok = withContext(disk) {
                try {
                    store.save(survey)
                    true
                } catch (e: IOException) {
                    false
                }
            }
            if (pending[id] == coroutineContext[Job]) pending.remove(id)
            if (!ok) _saveErrors.tryEmit(Unit)
        }
    }

    private fun now() = System.currentTimeMillis()

    companion object {
        const val SAVE_DELAY_MS = 400L
    }
}
