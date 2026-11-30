package org.helix.survix.ui.responses

import android.content.Context
import android.text.format.DateUtils
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.DeleteSweep
import androidx.compose.material.icons.rounded.ExpandLess
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.SaveAlt
import androidx.compose.material.icons.rounded.TableChart
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import java.text.DateFormat
import java.util.Date
import java.util.TimeZone
import kotlinx.coroutines.launch
import org.helix.survix.R
import org.helix.survix.core.AnswerValue
import org.helix.survix.core.ChoiceQuestion
import org.helix.survix.core.MarkdownExport
import org.helix.survix.core.Question
import org.helix.survix.core.RatingQuestion
import org.helix.survix.core.Response
import org.helix.survix.core.ResponseSet
import org.helix.survix.core.Survey
import org.helix.survix.ui.LocalSurvixApp
import org.helix.survix.ui.components.Eyebrow
import org.helix.survix.ui.components.HelixCard
import org.helix.survix.ui.components.PrimaryButton
import org.helix.survix.ui.library.MenuItem
import org.helix.survix.ui.rememberExporter
import org.helix.survix.ui.theme.Helix
import org.helix.survix.ui.theme.Radii

/** The responses collected for one survey: count, each response in detail, export and delete. */
@Composable
fun ResponsesScreen(surveyId: String, onBack: () -> Unit, onCollect: () -> Unit, snackbar: SnackbarHostState) {
    val repo = LocalSurvixApp.current.repository
    val surveys by repo.surveys.collectAsStateWithLifecycle()
    val sets by repo.responses.collectAsStateWithLifecycle()
    val survey = surveys?.firstOrNull { it.id == surveyId }
    val set = sets[surveyId] ?: ResponseSet(surveyId)
    val c = Helix.colors
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var menuOpen by remember { mutableStateOf(false) }
    var expanded by rememberSaveable { mutableStateOf<String?>(null) }

    fun message(text: String) = scope.launch { snackbar.showSnackbar(text) }

    val exporter = rememberExporter(
        surveysById = { ids -> ids.mapNotNull(repo::get) },
        onImported = { _, _ -> },
        onMessage = { message(it) },
        responsesById = { ids -> ids.mapNotNull { repo.responses.value[it] } },
    )

    fun undoable(text: String, undo: () -> Unit) = scope.launch {
        val result = snackbar.showSnackbar(text, actionLabel = context.getString(R.string.undo), duration = SnackbarDuration.Long)
        if (result == SnackbarResult.ActionPerformed) undo()
    }

    Scaffold(
        containerColor = c.canvas,
        snackbarHost = { SnackbarHost(snackbar) },
        topBar = {
            TopAppBar(
                colors = TopAppBarDefaults.topAppBarColors(containerColor = c.canvas, scrolledContainerColor = c.canvas),
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = stringResource(R.string.back))
                    }
                },
                title = { Text(stringResource(R.string.responses_title)) },
                actions = {
                    IconButton(onClick = onCollect) {
                        Icon(Icons.Rounded.PlayArrow, contentDescription = stringResource(R.string.action_collect))
                    }
                    IconButton(onClick = { menuOpen = true }) {
                        Icon(Icons.Rounded.MoreVert, contentDescription = stringResource(R.string.more))
                    }
                    DropdownMenu(expanded = menuOpen, onDismissRequest = { menuOpen = false }) {
                        val any = set.responses.isNotEmpty() && survey != null
                        MenuItem(R.string.responses_export_csv, Icons.Rounded.TableChart, enabled = any) {
                            menuOpen = false
                            survey?.let(exporter::exportCsv)
                        }
                        MenuItem(R.string.responses_export_json, Icons.Rounded.SaveAlt, enabled = any) {
                            menuOpen = false
                            survey?.let { exporter.exportJson(listOf(it), withResponses = true) }
                        }
                        HorizontalDivider(color = c.hairline)
                        MenuItem(R.string.responses_delete_all, Icons.Rounded.DeleteSweep, enabled = any, danger = true) {
                            menuOpen = false
                            val removed = repo.clearResponses(surveyId) ?: return@MenuItem
                            undoable(context.resources.getQuantityString(R.plurals.msg_responses_deleted, removed.count, removed.count)) {
                                repo.restoreResponses(removed)
                            }
                        }
                    }
                },
            )
        },
    ) { padding ->
        if (survey == null) return@Scaffold
        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(
                start = 20.dp,
                end = 20.dp,
                top = padding.calculateTopPadding() + 8.dp,
                bottom = padding.calculateBottomPadding() + 32.dp,
            ),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            item(key = "header") {
                Column(Modifier.padding(bottom = 8.dp)) {
                    Text(
                        survey.title.ifBlank { stringResource(R.string.untitled) },
                        style = MaterialTheme.typography.headlineMedium,
                        color = c.text,
                        modifier = Modifier.semantics { heading() },
                    )
                    Spacer(Modifier.height(4.dp))
                    Text(
                        pluralStringResource(R.plurals.response_count, set.count, set.count),
                        style = MaterialTheme.typography.bodyMedium,
                        color = c.muted,
                    )
                    if (set.editedSince(survey)) {
                        Spacer(Modifier.height(12.dp))
                        Note(stringResource(R.string.responses_edited_since))
                    }
                }
            }
            if (set.responses.isEmpty()) {
                item(key = "empty") {
                    Column {
                        Text(stringResource(R.string.responses_empty), style = MaterialTheme.typography.bodyLarge, color = c.body)
                        Spacer(Modifier.height(16.dp))
                        PrimaryButton(text = stringResource(R.string.action_collect), icon = Icons.Rounded.PlayArrow, onClick = onCollect)
                    }
                }
            }
            // Newest first, numbered in the order they were collected.
            val numbered = set.responses.mapIndexed { i, r -> i + 1 to r }.asReversed()
            itemsIndexed(numbered, key = { _, (_, r) -> r.id }) { _, (number, response) ->
                ResponseCard(
                    number = number,
                    response = response,
                    revision = set.surveyFor(response) ?: survey,
                    open = expanded == response.id,
                    onToggle = { expanded = if (expanded == response.id) null else response.id },
                    onDelete = {
                        val removed = repo.deleteResponse(surveyId, response.id) ?: return@ResponseCard
                        undoable(context.getString(R.string.msg_response_deleted, number)) { repo.restoreResponse(surveyId, removed) }
                    },
                    modifier = Modifier.animateItem(),
                )
            }
        }
    }
}

@Composable
private fun Note(text: String) {
    val c = Helix.colors
    Surface(color = c.fill, contentColor = c.text, shape = Radii.lg) {
        Row(Modifier.padding(12.dp), verticalAlignment = Alignment.Top) {
            Icon(Icons.Rounded.Info, contentDescription = null, tint = c.muted, modifier = Modifier.size(18.dp))
            Spacer(Modifier.width(8.dp))
            Text(text, style = MaterialTheme.typography.bodySmall, color = c.body)
        }
    }
}

@Composable
private fun ResponseCard(
    number: Int,
    response: Response,
    revision: Survey,
    open: Boolean,
    onToggle: () -> Unit,
    onDelete: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val c = Helix.colors
    val context = LocalContext.current
    val questions = revision.blocks.filterIsInstance<Question>()
    val answered = questions.count { it.id in response.answers }
    HelixCard(onClick = onToggle, modifier = modifier.fillMaxWidth(), contentPadding = 0.dp) {
        Row(Modifier.padding(start = 16.dp, top = 12.dp, bottom = 12.dp, end = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(stringResource(R.string.response_number, number), style = MaterialTheme.typography.titleMedium, color = c.text)
                Spacer(Modifier.height(4.dp))
                Eyebrow(
                    DateUtils.formatDateTime(context, response.submittedAt, DateUtils.FORMAT_SHOW_DATE or DateUtils.FORMAT_SHOW_TIME or DateUtils.FORMAT_ABBREV_MONTH),
                    stringResource(R.string.response_answered, answered, questions.size),
                )
            }
            Icon(
                if (open) Icons.Rounded.ExpandLess else Icons.Rounded.ExpandMore,
                contentDescription = stringResource(if (open) R.string.response_hide else R.string.response_show),
                tint = c.muted,
                modifier = Modifier.padding(12.dp),
            )
        }
        if (open) {
            HorizontalDivider(color = c.hairline)
            Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                questions.forEachIndexed { i, q ->
                    Column {
                        Text(
                            "${i + 1}. ${q.label.ifBlank { stringResource(R.string.block_untitled) }}",
                            style = MaterialTheme.typography.labelLarge,
                            color = c.muted,
                            maxLines = 3,
                            overflow = TextOverflow.Ellipsis,
                        )
                        Spacer(Modifier.height(2.dp))
                        val answer = response.answers[q.id]
                        Text(
                            answer?.let { context.display(it, q) } ?: stringResource(R.string.response_no_answer),
                            style = MaterialTheme.typography.bodyLarge,
                            color = if (answer == null) c.muted else c.text,
                        )
                    }
                }
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                    IconButton(onClick = onDelete) {
                        Icon(Icons.Rounded.Delete, contentDescription = stringResource(R.string.response_delete, number), tint = c.error)
                    }
                }
            }
        }
    }
}

/** An answer as people read it: labels for choices, the local date, Yes or No. */
private fun Context.display(answer: AnswerValue, q: Question): String = when (answer) {
    is AnswerValue.Text -> answer.value
    is AnswerValue.Number -> MarkdownExport.fmt(answer.value)
    is AnswerValue.YesNo -> getString(if (answer.value) R.string.yes else R.string.no)
    is AnswerValue.Rating -> getString(R.string.response_rating, answer.value, (q as? RatingQuestion)?.max ?: answer.value)
    is AnswerValue.Date -> DateFormat.getDateInstance(DateFormat.LONG).apply { timeZone = TimeZone.getTimeZone("UTC") }.format(Date(answer.value))
    is AnswerValue.Choices -> {
        val labels = (q as? ChoiceQuestion)?.options.orEmpty().associate { it.id to it.label }
        (answer.ids.map { labels[it].orEmpty().ifBlank { "—" } } + listOfNotNull(answer.other?.let { getString(R.string.response_other, it) }))
            .joinToString(", ")
    }
}
