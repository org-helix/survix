package org.helix.survix.core

import kotlinx.serialization.SerializationException
import kotlinx.serialization.Serializable
import java.io.File
import java.io.IOException

/**
 * Responses on disk: one `<survey id>.responses.json` file per survey in [dir], written like
 * surveys (temporary file, then rename), so a crash never leaves half a file. Kept apart from
 * the surveys so a damaged responses file never hides a survey, and the other way round.
 *
 * Not thread-safe: callers serialise access (the app does it on a single dispatcher).
 */
class ResponseStore(private val dir: File) {

    @Serializable
    private data class Envelope(
        val format: String = FORMAT,
        val version: Int = VERSION,
        val set: ResponseSet,
    )

    data class Loaded(val sets: List<ResponseSet>, val unreadable: List<File>)

    fun loadAll(): Loaded {
        if (!dir.isDirectory) return Loaded(emptyList(), emptyList())
        val sets = ArrayList<ResponseSet>()
        val unreadable = ArrayList<File>()
        dir.listFiles { f -> f.isFile && f.name.endsWith(EXTENSION) }.orEmpty().sortedBy { it.name }.forEach { file ->
            try {
                val envelope = SurvixFormat.json.decodeFromString(Envelope.serializer(), file.readText())
                if (envelope.format != FORMAT || envelope.version > VERSION) {
                    unreadable += file
                } else {
                    sets += envelope.set.copy(surveyId = file.name.removeSuffix(EXTENSION)).sanitized()
                }
            } catch (e: SerializationException) {
                unreadable += file
            } catch (e: IllegalArgumentException) {
                unreadable += file
            } catch (e: IOException) {
                unreadable += file
            }
        }
        return Loaded(sets, unreadable)
    }

    @Throws(IOException::class)
    fun save(set: ResponseSet) {
        require(SurveyStore.isSafeId(set.surveyId)) { "Unsafe survey id: ${set.surveyId}" }
        if (set.responses.isEmpty()) {
            delete(set.surveyId)
            return
        }
        if (!dir.isDirectory && !dir.mkdirs()) throw IOException("Cannot create $dir")
        val target = fileFor(set.surveyId)
        val tmp = File(dir, ".${set.surveyId}.responses.tmp")
        tmp.writeText(SurvixFormat.json.encodeToString(Envelope.serializer(), Envelope(set = set)))
        if (!tmp.renameTo(target)) {
            target.delete()
            if (!tmp.renameTo(target)) {
                tmp.delete()
                throw IOException("Cannot write $target")
            }
        }
    }

    fun delete(surveyId: String): Boolean = SurveyStore.isSafeId(surveyId) && fileFor(surveyId).delete()

    private fun fileFor(id: String) = File(dir, id + EXTENSION)

    companion object {
        const val FORMAT = "survix-responses"
        const val VERSION = 1
        const val EXTENSION = ".responses.json"
    }
}
