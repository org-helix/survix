package org.helix.survix.ui.collect

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Send
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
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
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.launch
import org.helix.survix.R
import org.helix.survix.core.Question
import org.helix.survix.core.SectionBlock
import org.helix.survix.core.problems
import org.helix.survix.core.toAnswers
import org.helix.survix.ui.LocalSurvixApp
import org.helix.survix.ui.components.HelixMark
import org.helix.survix.ui.components.PrimaryButton
import org.helix.survix.ui.form.FormAnswers
import org.helix.survix.ui.form.QuestionView
import org.helix.survix.ui.form.SectionView
import org.helix.survix.ui.form.SurveyIntro
import org.helix.survix.ui.form.problemOf
import org.helix.survix.ui.theme.Helix

/**
 * Response collection: the survey full screen, to hand the phone from one respondent to the
 * next. **Send** checks the answers, stores them as a response (written at once) and shows a
 * thank-you page, then an empty form for the next person. Leaving asks for confirmation, so a
 * respondent cannot fall into the editor by accident.
 */
@Composable
fun CollectScreen(surveyId: String, onExit: () -> Unit, snackbar: SnackbarHostState) {
    val app = LocalSurvixApp.current
    val repo = app.repository
    val surveys by repo.surveys.collectAsStateWithLifecycle()
    val responses by repo.responses.collectAsStateWithLifecycle()
    val survey = surveys?.firstOrNull { it.id == surveyId }
    val count = responses[surveyId]?.count ?: 0
    val c = Helix.colors
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val answers = remember { FormAnswers() }
    var checked by remember { mutableStateOf(false) }
    var thanks by rememberSaveable { mutableStateOf(false) }
    var confirmExit by remember { mutableStateOf(false) }
    val listState = rememberLazyListState()

    BackHandler { confirmExit = true }

    fun next() {
        answers.clear()
        checked = false
        thanks = false
        scope.launch { listState.scrollToItem(0) }
    }

    Scaffold(
        containerColor = c.canvas,
        snackbarHost = { SnackbarHost(snackbar) },
        topBar = {
            TopAppBar(
                colors = TopAppBarDefaults.topAppBarColors(containerColor = c.canvas, scrolledContainerColor = c.canvas),
                navigationIcon = {
                    IconButton(onClick = { confirmExit = true }) {
                        Icon(Icons.Rounded.Close, contentDescription = stringResource(R.string.collect_exit))
                    }
                },
                title = {
                    Text(
                        pluralStringResource(R.plurals.collect_count, count, count),
                        style = MaterialTheme.typography.titleSmall,
                        color = c.muted,
                    )
                },
            )
        },
    ) { padding ->
        if (survey == null) return@Scaffold
        if (thanks) {
            ThankYou(padding = padding, onNext = ::next)
            return@Scaffold
        }
        val numbers = survey.questionNumbers()
        LazyColumn(
            state = listState,
            modifier = Modifier
                .fillMaxSize()
                .consumeWindowInsets(padding)
                .imePadding(),
            contentPadding = PaddingValues(
                start = 16.dp,
                end = 16.dp,
                top = padding.calculateTopPadding() + 4.dp,
                bottom = padding.calculateBottomPadding() + 32.dp,
            ),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            item(key = "intro") { SurveyIntro(survey) }
            items(survey.blocks, key = { it.id }) { block ->
                when (block) {
                    is SectionBlock -> SectionView(block)
                    is Question -> QuestionView(
                        q = block,
                        number = numbers[block.id] ?: 0,
                        answers = answers,
                        problem = if (checked) answers.problemOf(block) else null,
                    )
                }
            }
            item(key = "send") {
                PrimaryButton(
                    text = stringResource(R.string.collect_send),
                    icon = Icons.AutoMirrored.Rounded.Send,
                    onClick = {
                        checked = true
                        val draft = answers.draft()
                        val problems = draft.problems(survey)
                        if (problems.isEmpty()) {
                            repo.addResponse(survey, draft.toAnswers(survey))
                            thanks = true
                        } else {
                            scope.launch {
                                val first = survey.blocks.indexOfFirst { it.id in problems }
                                if (first >= 0) listState.animateScrollToItem(first + 1)
                                snackbar.showSnackbar(
                                    context.resources.getQuantityString(R.plurals.preview_missing, problems.size, problems.size),
                                )
                            }
                        }
                    },
                    modifier = Modifier.fillMaxWidth().padding(top = 8.dp),
                )
            }
        }
    }

    if (confirmExit) {
        AlertDialog(
            onDismissRequest = { confirmExit = false },
            title = { Text(stringResource(R.string.collect_exit_title)) },
            text = { Text(stringResource(R.string.collect_exit_text)) },
            confirmButton = {
                TextButton(onClick = {
                    confirmExit = false
                    onExit()
                }) { Text(stringResource(R.string.collect_exit_confirm), color = c.text) }
            },
            dismissButton = {
                TextButton(onClick = { confirmExit = false }) { Text(stringResource(R.string.collect_exit_stay), color = c.text) }
            },
            containerColor = c.surface,
        )
    }
}

@Composable
private fun ThankYou(padding: PaddingValues, onNext: () -> Unit) {
    val c = Helix.colors
    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(padding)
            .padding(horizontal = 32.dp),
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        HelixMark(height = 24.dp)
        Spacer(Modifier.height(24.dp))
        Text(
            stringResource(R.string.collect_thanks_title),
            style = MaterialTheme.typography.headlineMedium,
            color = c.text,
            modifier = Modifier.semantics { heading() },
        )
        Spacer(Modifier.height(8.dp))
        Text(stringResource(R.string.collect_thanks_text), style = MaterialTheme.typography.bodyLarge, color = c.body)
        Spacer(Modifier.height(32.dp))
        PrimaryButton(
            text = stringResource(R.string.collect_next),
            icon = Icons.Rounded.Check,
            onClick = onNext,
            modifier = Modifier.fillMaxWidth(),
        )
    }
}
