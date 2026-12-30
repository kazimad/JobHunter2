package com.jobhunter2.app.presentation.analysis

import android.content.ClipData
import android.os.Build
import androidx.activity.compose.BackHandler
import androidx.annotation.StringRes
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.foundation.text.input.clearText
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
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
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.LifecycleStartEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.jobhunter2.analysis.Field
import com.jobhunter2.analysis.VACANCY_TEXT_LENGTH
import com.jobhunter2.api.ApplicationStatus
import com.jobhunter2.api.PageProblem
import com.jobhunter2.api.VacancyStatus
import com.jobhunter2.app.R
import com.jobhunter2.app.domain.api.ApiFailure
import com.jobhunter2.app.domain.applications.today
import com.jobhunter2.app.presentation.analysis.AnalysisIntent
import com.jobhunter2.app.presentation.analysis.AnalysisState
import com.jobhunter2.app.presentation.analysis.AnalysisViewModel
import com.jobhunter2.app.presentation.analysis.Decision
import com.jobhunter2.app.presentation.analysis.FactWords
import com.jobhunter2.app.presentation.analysis.label
import com.jobhunter2.app.presentation.applications.title
import com.jobhunter2.app.presentation.reminders.isAllowedNow
import com.jobhunter2.app.presentation.reminders.openNotificationSettings
import com.jobhunter2.app.presentation.theme.LocalPalette
import com.jobhunter2.app.presentation.ui.BackBar
import com.jobhunter2.app.presentation.ui.DeleteButton
import com.jobhunter2.app.presentation.ui.DeleteDialog
import com.jobhunter2.app.presentation.ui.FailureMessage
import com.jobhunter2.app.presentation.ui.Hint
import com.jobhunter2.app.presentation.ui.LongTextField
import com.jobhunter2.app.presentation.ui.Message
import com.jobhunter2.app.presentation.ui.PrimaryButton
import com.jobhunter2.app.presentation.ui.Revealed
import com.jobhunter2.app.presentation.ui.SecondaryButton
import com.jobhunter2.app.presentation.ui.StatusText
import com.jobhunter2.app.presentation.ui.VacancyTextSaver
import com.jobhunter2.app.presentation.ui.WebLink
import com.jobhunter2.app.presentation.ui.webLink
import com.jobhunter2.app.presentation.ui.withLanguage
import kotlinx.coroutines.launch
import kotlinx.datetime.LocalDate
import java.util.Locale
import kotlin.time.Clock

/** What the screen shows. The other parts need the same vacancy, so they are not screens of their own. */
private enum class Part(
    @StringRes val title: Int,
) {
    RESULT(R.string.analysis_title),

    /** The text that the server read. */
    TEXT(R.string.text_read),

    /** A field for another text of the same vacancy. */
    ANOTHER_TEXT(R.string.text_another),

    NOTE(R.string.note_title),
}

internal class AnalysisActions(
    val onIntent: (AnalysisIntent) -> Unit,
    val onSignIn: () -> Unit,
    val onCriteria: () -> Unit,
    val onCv: () -> Unit,
    val onRead: () -> Unit,
    val onAnotherText: () -> Unit,
    val onNote: () -> Unit,
    val onAllowNotifications: () -> Unit,
    val onOpen: (WebLink) -> Unit,
    val onCopy: (List<Field>) -> Unit,
)

@Composable
fun AnalysisScreen(
    viewModel: AnalysisViewModel,
    canRemind: () -> Boolean,
    onBack: () -> Unit,
    onSignIn: () -> Unit,
    onCriteria: () -> Unit,
    onCv: () -> Unit,
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    LifecycleStartEffect(viewModel) {
        viewModel.onIntent(AnalysisIntent.Shown)
        onStopOrDispose { viewModel.onIntent(AnalysisIntent.Hidden) }
    }
    LaunchedEffect(state.isDeleted) { if (state.isDeleted) onBack() }
    AnalysisContent(state, viewModel::onIntent, onBack, onSignIn, onCriteria, onCv, isAllowedNow(canRemind))
}

@Composable
internal fun AnalysisContent(
    state: AnalysisState,
    onIntent: (AnalysisIntent) -> Unit,
    onBack: () -> Unit,
    onSignIn: () -> Unit,
    onCriteria: () -> Unit,
    onCv: () -> Unit,
    canRemind: Boolean = true,
    today: LocalDate = Clock.System.today(),
) {
    var part by rememberSaveable { mutableStateOf(Part.RESULT) }
    val field = rememberSaveable(saver = VacancyTextSaver) { TextFieldState() }
    val vacancy = state.vacancy
    LaunchedEffect(vacancy) {
        // The server has the new text. A quick analysis can be over before the app sees that it runs.
        if (vacancy != null && (vacancy.status == VacancyStatus.PROCESSING || vacancy.text == field.text.toString())) {
            // A note is not about the text, and it must not be lost.
            if (part != Part.NOTE) part = Part.RESULT
            field.clearText()
        }
    }
    BackHandler(enabled = part != Part.RESULT) { part = Part.RESULT }
    // Here and not in the result: the place must be the same after the text is read.
    val scroll = rememberScrollState()
    val place = remember(scroll) { ReadingPlace(scroll) }
    // What the user has opened stays open too.
    val opened = rememberSaveableStateHolder()
    val snackbar = remember { SnackbarHostState() }
    val actions =
        AnalysisActions(
            onIntent = onIntent,
            onSignIn = onSignIn,
            onCriteria = onCriteria,
            onCv = onCv,
            onRead = { part = Part.TEXT },
            onAnotherText = { part = Part.ANOTHER_TEXT },
            onNote = { part = Part.NOTE },
            onAllowNotifications = LocalContext.current::openNotificationSettings,
            onOpen = rememberPageOpener(snackbar),
            onCopy = rememberQuestionCopier(snackbar),
        )
    val application = state.application
    val reminder =
        when {
            !state.isReminderAhead -> Reminder.NONE
            canRemind -> Reminder.AHEAD
            else -> Reminder.NOT_ALLOWED
        }
    UndoOffer(state.decision, snackbar, onIntent)
    Scaffold(
        topBar = {
            BackBar(
                title = stringResource(part.title),
                onBack = { if (part == Part.RESULT) onBack() else part = Part.RESULT },
                actions = { if (part == Part.RESULT && (vacancy != null || application != null)) Menu(state, actions) },
            )
        },
        bottomBar = {
            val canDecide = vacancy?.status == VacancyStatus.DONE && application?.status == ApplicationStatus.DECIDING
            if (part == Part.RESULT && canDecide) DecisionBar(onIntent)
        },
        snackbarHost = { SnackbarHost(snackbar) },
    ) { padding ->
        when {
            part == Part.TEXT && vacancy?.text != null -> ReadText(vacancy.text.orEmpty(), padding)
            part == Part.ANOTHER_TEXT -> Scrolled(padding, rememberScrollState()) { TextForm(field, state, actions) }
            part == Part.NOTE ->
                NoteForm(application?.note.orEmpty(), padding) {
                    onIntent(AnalysisIntent.ChangeNote(it))
                    part = Part.RESULT
                }
            else ->
                opened.SaveableStateProvider(
                    Part.RESULT,
                ) { Result(state, field, actions, reminder, today, padding, place) }
        }
    }
}

@Composable
private fun Result(
    state: AnalysisState,
    field: TextFieldState,
    actions: AnalysisActions,
    reminder: Reminder,
    today: LocalDate,
    padding: PaddingValues,
    place: ReadingPlace,
) {
    val vacancy = state.vacancy
    val row = state.summary?.vacancy
    val url = vacancy?.sourceUrl ?: row?.sourceUrl
    val link = remember(url) { webLink(url) }
    // Without a network an analysis that was never opened is not an error (FR-25).
    val isWaiting = vacancy == null && state.isOffline && state.failure == ApiFailure.ServerSilent
    val words = LocalResources.current.let { remember(it) { FactWords(it) } }
    Scrolled(padding, place.scroll) {
        // The form of an unavailable page has its own place for it, next to the button.
        if (state.failure != null && !isWaiting && vacancy?.status != VacancyStatus.PAGE_UNAVAILABLE) {
            Failure(state.failure, actions)
        }
        when {
            vacancy?.status == VacancyStatus.DONE ->
                Heading(vacancy.title, vacancy.company, vacancy.analyzedAt, link)
            vacancy == null && row != null -> Heading(row.title, row.company, row.analyzedAt, link)
        }
        state.application?.let { ApplicationCard(it, reminder, today, actions) }
        when (vacancy?.status) {
            null ->
                if (isWaiting) {
                    StatusText(stringResource(R.string.analysis_waits))
                } else if (state.failure == null) {
                    LinearProgressIndicator(Modifier.fillMaxWidth())
                } else if (state.failure == ApiFailure.AppOutdated) {
                    Delete(state.isBusy, actions)
                }
            VacancyStatus.PROCESSING -> Processing(state.isLate, link)
            VacancyStatus.DONE -> DoneAnalysis(vacancy, state, link, words, actions, place)
            VacancyStatus.NOT_A_VACANCY -> NotAnalysed(NotAnalysed.NOT_A_VACANCY, state.isBusy, actions)
            VacancyStatus.UNSUPPORTED_LANGUAGE -> NotAnalysed(NotAnalysed.LANGUAGE, state.isBusy, actions)
            VacancyStatus.FAILED -> NotAnalysed(NotAnalysed.FAILED, state.isBusy, actions)
            VacancyStatus.PAGE_UNAVAILABLE -> PageUnavailable(vacancy.reason, link, state, field, actions)
        }
    }
}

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
            text = stringResource(R.string.try_again),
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
internal val PageProblem?.title: Int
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
    LongTextField(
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

@Composable
private fun Failure(failure: ApiFailure?, actions: AnalysisActions, button: @Composable () -> Unit = {}) =
    Revealed(failure) {
        failure?.let { FailureMessage(it, actions.onSignIn) }
        button()
    }

@Composable
private fun Delete(isBusy: Boolean, actions: AnalysisActions) =
    DeleteButton(R.string.delete_saved_text, enabled = !isBusy, onDelete = { actions.onIntent(AnalysisIntent.Delete) })

/** After a quick decision (FR-12). */
@Composable
private fun UndoOffer(decision: Decision?, snackbar: SnackbarHostState, onIntent: (AnalysisIntent) -> Unit) {
    val message = decision?.let { stringResource(it.status.title) }.orEmpty()
    val action = stringResource(R.string.undo)
    LaunchedEffect(decision) {
        if (decision == null) return@LaunchedEffect
        val answer = snackbar.showSnackbar(message, action, duration = SnackbarDuration.Long)
        onIntent(if (answer == SnackbarResult.ActionPerformed) AnalysisIntent.Undo else AnalysisIntent.KeepDecision)
    }
}

@Composable
private fun Menu(state: AnalysisState, actions: AnalysisActions) {
    var isOpen by remember { mutableStateOf(false) }
    var isDeleting by rememberSaveable { mutableStateOf(false) }
    IconButton(onClick = { isOpen = true }, enabled = !state.isBusy) {
        Icon(painterResource(R.drawable.ic_more), contentDescription = stringResource(R.string.more))
    }
    DropdownMenu(expanded = isOpen, onDismissRequest = { isOpen = false }) {
        // The other results have a button for it.
        if (state.vacancy?.status == VacancyStatus.DONE) {
            DropdownMenuItem(
                text = { Text(stringResource(R.string.text_another)) },
                onClick = {
                    isOpen = false
                    actions.onAnotherText()
                },
            )
        }
        if (state.application?.hasCard == false) {
            DropdownMenuItem(
                text = { Text(stringResource(R.string.note_add)) },
                onClick = {
                    isOpen = false
                    actions.onNote()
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
