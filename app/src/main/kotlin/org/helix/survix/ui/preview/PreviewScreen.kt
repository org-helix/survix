package org.helix.survix.ui.preview

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.RestartAlt
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.launch
import org.helix.survix.R
import org.helix.survix.core.Question
import org.helix.survix.core.SectionBlock
import org.helix.survix.ui.LocalSurvixApp
import org.helix.survix.ui.components.PrimaryButton
import org.helix.survix.ui.form.FormAnswers
import org.helix.survix.ui.form.QuestionView
import org.helix.survix.ui.form.SectionView
import org.helix.survix.ui.form.SurveyIntro
import org.helix.survix.ui.form.problemOf
import org.helix.survix.ui.theme.Helix
import org.helix.survix.ui.theme.Radii

@Composable
fun PreviewScreen(surveyId: String, onBack: () -> Unit, snackbar: SnackbarHostState) {
    val repo = LocalSurvixApp.current.repository
    val surveys by repo.surveys.collectAsStateWithLifecycle()
    val survey = surveys?.firstOrNull { it.id == surveyId }
    val c = Helix.colors
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val answers = remember { FormAnswers() }
    var checked by remember { mutableStateOf(false) }
    val listState = rememberLazyListState()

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
                title = { Text(stringResource(R.string.preview_title)) },
                actions = {
                    IconButton(onClick = {
                        answers.clear()
                        checked = false
                    }) {
                        Icon(Icons.Rounded.RestartAlt, contentDescription = stringResource(R.string.preview_reset))
                    }
                },
            )
        },
    ) { padding ->
        if (survey == null) return@Scaffold
        val questions = survey.blocks.filterIsInstance<Question>()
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
            item(key = "notice") { Notice() }
            item(key = "intro") { SurveyIntro(survey) }
            if (survey.blocks.isEmpty()) {
                item(key = "empty") {
                    Text(stringResource(R.string.preview_empty), color = c.muted, style = MaterialTheme.typography.bodyLarge)
                }
            }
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
            if (questions.isNotEmpty()) {
                item(key = "check") {
                    PrimaryButton(
                        text = stringResource(R.string.preview_check),
                        onClick = {
                            checked = true
                            val missing = questions.count { answers.problemOf(it) != null }
                            scope.launch {
                                if (missing > 0) {
                                    val first = survey.blocks.indexOfFirst { it is Question && answers.problemOf(it) != null }
                                    if (first >= 0) listState.animateScrollToItem(first + 2)
                                }
                                snackbar.showSnackbar(
                                    if (missing == 0) {
                                        context.getString(R.string.preview_all_good)
                                    } else {
                                        context.resources.getQuantityString(R.plurals.preview_missing, missing, missing)
                                    },
                                )
                            }
                        },
                        modifier = Modifier.fillMaxWidth().padding(top = 8.dp),
                    )
                }
            }
        }
    }
}

@Composable
private fun Notice() {
    val c = Helix.colors
    Surface(color = c.fill, contentColor = c.text, shape = Radii.lg) {
        Row(Modifier.padding(12.dp), verticalAlignment = Alignment.Top) {
            Icon(Icons.Rounded.Info, contentDescription = null, tint = c.muted, modifier = Modifier.size(18.dp))
            Spacer(Modifier.width(8.dp))
            Text(stringResource(R.string.preview_notice), style = MaterialTheme.typography.bodySmall, color = c.body)
        }
    }
}
