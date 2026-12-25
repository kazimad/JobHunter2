package com.jobhunter2.app.analysis

import android.content.ClipData
import android.os.Build
import androidx.activity.compose.BackHandler
import androidx.annotation.StringRes
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.foundation.text.input.clearText
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.ClipEntry
import androidx.compose.ui.platform.LocalClipboard
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.LifecycleStartEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.jobhunter2.analysis.Field
import com.jobhunter2.analysis.VACANCY_TEXT_LENGTH
import com.jobhunter2.api.Application
import com.jobhunter2.api.ApplicationStatus
import com.jobhunter2.api.PageProblem
import com.jobhunter2.api.Vacancy
import com.jobhunter2.api.VacancyStatus
import com.jobhunter2.app.R
import com.jobhunter2.app.api.ApiFailure
import com.jobhunter2.app.theme.LocalPalette
import com.jobhunter2.app.ui.BackBar
import com.jobhunter2.app.ui.DeleteButton
import com.jobhunter2.app.ui.DeleteDialog
import com.jobhunter2.app.ui.FailureMessage
import com.jobhunter2.app.ui.Message
import com.jobhunter2.app.ui.PrimaryButton
import com.jobhunter2.app.ui.SecondaryButton
import com.jobhunter2.app.ui.VacancyTextField
import com.jobhunter2.app.ui.VacancyTextSaver
import com.jobhunter2.app.ui.WebLink
import com.jobhunter2.app.ui.dateText
import com.jobhunter2.app.ui.language
import com.jobhunter2.app.ui.webLink
import com.jobhunter2.app.ui.withLanguage
import kotlinx.coroutines.launch
import java.util.Locale

/** What the screen shows. The other parts need the same vacancy, so they are not screens of their own. */
private enum class Part(
    @StringRes val title: Int,
) {
    RESULT(R.string.analysis_title),

    /** The text that the server read. */
    TEXT(R.string.text_read),

    /** A field for another text of the same vacancy. */
    ANOTHER_TEXT(R.string.text_another),
}

internal class AnalysisActions(
    val onIntent: (AnalysisIntent) -> Unit,
    val onConnect: () -> Unit,
    val onCriteria: () -> Unit,
    val onRead: () -> Unit,
    val onAnotherText: () -> Unit,
    val onOpen: (WebLink) -> Unit,
    val onCopy: (List<Field>) -> Unit,
)

@Composable
fun AnalysisScreen(viewModel: AnalysisViewModel, onBack: () -> Unit, onConnect: () -> Unit, onCriteria: () -> Unit) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    LifecycleStartEffect(viewModel) {
        viewModel.onIntent(AnalysisIntent.Shown)
        onStopOrDispose { viewModel.onIntent(AnalysisIntent.Hidden) }
    }
    LaunchedEffect(state.isDeleted) { if (state.isDeleted) onBack() }
    AnalysisContent(state, viewModel::onIntent, onBack, onConnect, onCriteria)
}

@Composable
internal fun AnalysisContent(
    state: AnalysisState,
    onIntent: (AnalysisIntent) -> Unit,
    onBack: () -> Unit,
    onConnect: () -> Unit,
    onCriteria: () -> Unit,
) {
    var part by rememberSaveable { mutableStateOf(Part.RESULT) }
    val field = rememberSaveable(saver = VacancyTextSaver) { TextFieldState() }
    val vacancy = state.vacancy
    LaunchedEffect(vacancy) {
        // The server has the new text. A quick analysis can be over before the app sees that it runs.
        if (vacancy != null && (vacancy.status == VacancyStatus.PROCESSING || vacancy.text == field.text.toString())) {
            part = Part.RESULT
            field.clearText()
        }
    }
    BackHandler(enabled = part != Part.RESULT) { part = Part.RESULT }
    // Here and not in the result: the place must be the same after the text is read.
    val scroll = rememberScrollState()
    val snackbar = remember { SnackbarHostState() }
    val actions =
        AnalysisActions(
            onIntent = onIntent,
            onConnect = onConnect,
            onCriteria = onCriteria,
            onRead = { part = Part.TEXT },
            onAnotherText = { part = Part.ANOTHER_TEXT },
            onOpen = rememberPageOpener(snackbar),
            onCopy = rememberQuestionCopier(snackbar),
        )
    Scaffold(
        topBar = {
            BackBar(
                title = stringResource(part.title),
                onBack = { if (part == Part.RESULT) onBack() else part = Part.RESULT },
                actions = { if (part == Part.RESULT && vacancy != null) Menu(vacancy, state.isBusy, actions) },
            )
        },
        snackbarHost = { SnackbarHost(snackbar) },
    ) { padding ->
        when {
            part == Part.TEXT && vacancy?.text != null -> ReadText(vacancy.text.orEmpty(), padding)
            part == Part.ANOTHER_TEXT -> Scrolled(padding, rememberScrollState()) { TextForm(field, state, actions) }
            else -> Result(state, field, actions, padding, scroll)
        }
    }
}

@Composable
private fun Result(
    state: AnalysisState,
    field: TextFieldState,
    actions: AnalysisActions,
    padding: PaddingValues,
    scroll: ScrollState,
) {
    val vacancy = state.vacancy
    val link = remember(vacancy?.sourceUrl) { webLink(vacancy?.sourceUrl) }
    val words = LocalResources.current.let { remember(it) { FactWords(it) } }
    Scrolled(padding, scroll) {
        // The form of an unavailable page has its own place for it, next to the button.
        if (state.failure != null && vacancy?.status != VacancyStatus.PAGE_UNAVAILABLE) Failure(state.failure, actions)
        vacancy?.application?.let { ApplicationCard(it) }
        when (vacancy?.status) {
            null ->
                if (state.failure == null) {
                    LinearProgressIndicator(Modifier.fillMaxWidth())
                } else if (state.failure == ApiFailure.AppOutdated) {
                    Delete(state.isBusy, actions)
                }
            VacancyStatus.PROCESSING -> Processing(state.isLate, link)
            VacancyStatus.DONE -> DoneAnalysis(vacancy, link, words, actions)
            VacancyStatus.NOT_A_VACANCY -> NotAnalysed(NotAnalysed.NOT_A_VACANCY, state.isBusy, actions)
            VacancyStatus.UNSUPPORTED_LANGUAGE -> NotAnalysed(NotAnalysed.LANGUAGE, state.isBusy, actions)
            VacancyStatus.FAILED -> NotAnalysed(NotAnalysed.FAILED, state.isBusy, actions)
            VacancyStatus.PAGE_UNAVAILABLE -> PageUnavailable(vacancy.reason, link, state, field, actions)
        }
    }
}

@Composable
private fun Scrolled(padding: PaddingValues, scroll: ScrollState, content: @Composable () -> Unit) =
    Column(
        modifier =
            Modifier
                .padding(padding)
                .consumeWindowInsets(padding)
                .imePadding()
                .fillMaxSize()
                .verticalScroll(scroll)
                .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) { content() }

@Composable
private fun Processing(isLate: Boolean, link: WebLink?) {
    val colors = MaterialTheme.colorScheme
    Message(
        icon = R.drawable.ic_clock,
        title = stringResource(if (isLate) R.string.analysis_late else R.string.analysis_processing),
        text = stringResource(if (isLate) R.string.analysis_late_note else R.string.analysis_processing_note),
        background = colors.outlineVariant,
        tint = colors.onSurface,
    )
    LinearProgressIndicator(Modifier.fillMaxWidth())
    if (link != null) {
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(painterResource(R.drawable.ic_site), null, Modifier.size(20.dp), tint = colors.onSurfaceVariant)
            Hint(link.site)
        }
    }
}

/** The text is on the server, but there is no analysis. */
private enum class NotAnalysed(
    val icon: Int,
    @StringRes val title: Int,
    @StringRes val note: Int,
) {
    NOT_A_VACANCY(R.drawable.ic_text, R.string.analysis_not_a_vacancy, R.string.analysis_not_a_vacancy_note),
    LANGUAGE(R.drawable.ic_site, R.string.analysis_unsupported_language, R.string.analysis_unsupported_language_note),
    FAILED(R.drawable.ic_warning, R.string.analysis_failed, R.string.analysis_failed_note),
}

@Composable
private fun NotAnalysed(problem: NotAnalysed, isBusy: Boolean, actions: AnalysisActions) {
    val palette = LocalPalette.current
    val isFailed = problem == NotAnalysed.FAILED
    Message(
        icon = problem.icon,
        title = stringResource(problem.title),
        text = stringResource(problem.note),
        background = if (isFailed) palette.stopSoft else palette.askSoft,
        tint = if (isFailed) palette.stop else palette.ask,
    )
    if (isFailed) {
        PrimaryButton(
            stringResource(R.string.analysis_repeat),
            { actions.onIntent(AnalysisIntent.Repeat) },
            isBusy = isBusy,
        )
    } else {
        PrimaryButton(stringResource(R.string.text_another), actions.onAnotherText, enabled = !isBusy)
    }
    Delete(isBusy, actions)
}

@Composable
private fun PageUnavailable(
    reason: PageProblem?,
    link: WebLink?,
    state: AnalysisState,
    field: TextFieldState,
    actions: AnalysisActions,
) {
    val palette = LocalPalette.current
    Message(
        icon = R.drawable.ic_site,
        title = stringResource(reason.title),
        text = stringResource(R.string.page_note),
        background = palette.askSoft,
        tint = palette.ask,
    )
    if (reason == PageProblem.SITE_ERROR) {
        SecondaryButton(
            text = stringResource(R.string.page_try_again),
            icon = null,
            onClick = { actions.onIntent(AnalysisIntent.Repeat) },
            enabled = !state.isBusy,
        )
    }
    if (link != null) {
        SecondaryButton(stringResource(R.string.page_open), R.drawable.ic_open, { actions.onOpen(link) })
    }
    TextForm(field, state, actions)
}

/** The words of spec 003, FR-5. Null is a reason that this version of the app does not know. */
private val PageProblem?.title: Int
    get() =
        when (this) {
            PageProblem.BLOCKED -> R.string.page_blocked
            PageProblem.FORBIDDEN_BY_SITE -> R.string.page_forbidden_by_site
            PageProblem.NOT_FOUND -> R.string.page_not_found
            PageProblem.SITE_ERROR -> R.string.page_site_error
            PageProblem.BAD_LINK -> R.string.page_bad_link
            PageProblem.UNSUPPORTED_CONTENT -> R.string.page_unsupported_content
            PageProblem.TOO_LARGE -> R.string.page_too_large
            PageProblem.NO_TEXT -> R.string.page_no_text
            null -> R.string.page_unknown
        }

/** The text stays in the field until the server takes it (spec 003, FR-8). */
@Composable
private fun TextForm(field: TextFieldState, state: AnalysisState, actions: AnalysisActions) {
    val focus = LocalFocusManager.current
    VacancyTextField(
        field = field,
        label = stringResource(R.string.text_label),
        hint = stringResource(R.string.text_hint, VACANCY_TEXT_LENGTH.first, VACANCY_TEXT_LENGTH.last),
        readOnly = state.isBusy,
    )
    Failure(state.failure, actions) {
        PrimaryButton(
            text = stringResource(R.string.text_submit),
            onClick = {
                // Closes the keyboard: it would cover the answer.
                focus.clearFocus()
                actions.onIntent(AnalysisIntent.Replace(field.text.toString()))
            },
            enabled = field.text.isNotBlank(),
            isBusy = state.isBusy,
        )
    }
}

/** Scrolls to itself: the button of the action can be far from it. */
@Composable
private fun Failure(failure: ApiFailure?, actions: AnalysisActions, button: @Composable () -> Unit = {}) {
    val place = remember { BringIntoViewRequester() }
    LaunchedEffect(failure) { if (failure != null) place.bringIntoView() }
    Column(Modifier.bringIntoViewRequester(place), verticalArrangement = Arrangement.spacedBy(16.dp)) {
        failure?.let { FailureMessage(it, actions.onConnect) }
        button()
    }
}

@Composable
private fun Delete(isBusy: Boolean, actions: AnalysisActions) =
    DeleteButton(R.string.delete_saved_text, enabled = !isBusy, onDelete = { actions.onIntent(AnalysisIntent.Delete) })

@Composable
private fun Menu(vacancy: Vacancy, isBusy: Boolean, actions: AnalysisActions) {
    var isOpen by remember { mutableStateOf(false) }
    var isDeleting by rememberSaveable { mutableStateOf(false) }
    IconButton(onClick = { isOpen = true }, enabled = !isBusy) {
        Icon(painterResource(R.drawable.ic_more), contentDescription = stringResource(R.string.more))
    }
    DropdownMenu(expanded = isOpen, onDismissRequest = { isOpen = false }) {
        // The other results have a button for it.
        if (vacancy.status == VacancyStatus.DONE) {
            DropdownMenuItem(
                text = { Text(stringResource(R.string.text_another)) },
                onClick = {
                    isOpen = false
                    actions.onAnotherText()
                },
            )
        }
        DropdownMenuItem(
            text = { Text(stringResource(R.string.delete), color = MaterialTheme.colorScheme.error) },
            onClick = {
                isOpen = false
                isDeleting = true
            },
        )
    }
    if (isDeleting) {
        DeleteDialog(
            warning = R.string.delete_saved_text,
            onDelete = {
                isDeleting = false
                actions.onIntent(AnalysisIntent.Delete)
            },
            onCancel = { isDeleting = false },
        )
    }
}

/** What the user has already decided about this vacancy (spec 003, FR-10). */
@Composable
private fun ApplicationCard(application: Application) {
    val title =
        when (application.status) {
            ApplicationStatus.DECIDING -> return
            ApplicationStatus.APPLIED -> R.string.status_applied
            ApplicationStatus.INTERVIEW -> R.string.status_interview
            ApplicationStatus.OFFER -> R.string.status_offer
            ApplicationStatus.REJECTED -> R.string.status_rejected
            ApplicationStatus.SKIPPED -> R.string.status_skipped
        }
    Card(Modifier.semantics(mergeDescendants = true) {}) {
        Column {
            Text(stringResource(title), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
            Hint(dateText(application.statusChangedAt, LocalResources.current.language))
        }
    }
}

/** Plain text: links and tags in it do nothing (spec 003, FR-9). Lines are apart because one text of 20,000 characters is slow. */
@Composable
private fun ReadText(text: String, padding: PaddingValues) {
    val lines = remember(text) { text.lines() }
    LazyColumn(Modifier.padding(padding).fillMaxSize(), contentPadding = PaddingValues(16.dp)) {
        items(lines) { Text(it, style = MaterialTheme.typography.bodyLarge) }
    }
}

@Composable
private fun rememberPageOpener(snackbar: SnackbarHostState): (WebLink) -> Unit {
    val browser = LocalUriHandler.current
    val scope = rememberCoroutineScope()
    val failure = stringResource(R.string.page_no_browser)
    return { link ->
        try {
            browser.openUri(link.url)
        } catch (_: IllegalArgumentException) {
            scope.launch { snackbar.showSnackbar(failure) }
        }
    }
}

/** The recruiter reads English, so the copy does not depend on the language of the screen (spec 003, FR-6). */
@Composable
private fun rememberQuestionCopier(snackbar: SnackbarHostState): (List<Field>) -> Unit {
    val context = LocalContext.current
    val clipboard = LocalClipboard.current
    val scope = rememberCoroutineScope()
    val label = stringResource(R.string.questions_title)
    val done = stringResource(R.string.questions_copied)
    return { questions ->
        val english = FactWords(context.withLanguage(Locale.ENGLISH).resources)
        val text = questions.joinToString("\n") { english.question(it) }
        scope.launch {
            clipboard.setClipEntry(ClipEntry(ClipData.newPlainText(label, text)))
            // Newer systems say it themselves.
            if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) snackbar.showSnackbar(done)
        }
    }
}
