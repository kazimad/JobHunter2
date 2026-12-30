package com.jobhunter2.app.presentation.analysis

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.DatePicker
import androidx.compose.material3.DatePickerDialog
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.SelectableDates
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberDatePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.jobhunter2.analysis.MAX_NOTE_LENGTH
import com.jobhunter2.api.Application
import com.jobhunter2.api.ApplicationStatus
import com.jobhunter2.app.R
import com.jobhunter2.app.domain.applications.isStepAfterAWeek
import com.jobhunter2.app.presentation.analysis.AnalysisIntent
import com.jobhunter2.app.presentation.analysis.label
import com.jobhunter2.app.presentation.applications.title
import com.jobhunter2.app.presentation.ui.BottomBar
import com.jobhunter2.app.presentation.ui.Card
import com.jobhunter2.app.presentation.ui.Hint
import com.jobhunter2.app.presentation.ui.InAppLanguage
import com.jobhunter2.app.presentation.ui.LongTextField
import com.jobhunter2.app.presentation.ui.PrimaryButton
import com.jobhunter2.app.presentation.ui.SecondaryButton
import com.jobhunter2.app.presentation.ui.VacancyTextSaver
import com.jobhunter2.app.presentation.ui.dateText
import com.jobhunter2.app.presentation.ui.isFontLarge
import com.jobhunter2.app.presentation.ui.language
import kotlinx.datetime.LocalDate
import kotlin.time.Duration.Companion.days

/** The user decides, whatever the verdict is (spec 003, FR-12). */
@Composable
internal fun DecisionBar(onIntent: (AnalysisIntent) -> Unit) =
    BottomBar {
        SideBySide { modifier ->
            PrimaryButton(
                text = stringResource(R.string.decide_applied),
                onClick = { onIntent(AnalysisIntent.Decide(ApplicationStatus.APPLIED)) },
                modifier = modifier,
            )
            SecondaryButton(
                text = stringResource(R.string.decide_skipped),
                icon = null,
                onClick = { onIntent(AnalysisIntent.Decide(ApplicationStatus.SKIPPED)) },
                modifier = modifier,
            )
        }
    }

/** Two buttons in one line, or one under another with a large font. */
@Composable
private fun SideBySide(buttons: @Composable (Modifier) -> Unit) =
    if (isFontLarge()) {
        buttons(Modifier)
    } else {
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) { buttons(Modifier.weight(1f)) }
    }

/** Will the phone remind of the next step? */
internal enum class Reminder {
    /** It has come already, or it was too late for it. */
    NONE,
    AHEAD,

    /** The user has turned off the notifications of the app. */
    NOT_ALLOWED,
}

/** What the user has already done about this vacancy (FR-10). Before the decision there is nothing to say, only a note or a date. */
@Composable
internal fun ApplicationCard(application: Application, reminder: Reminder, today: LocalDate, actions: AnalysisActions) {
    if (!application.hasCard) return
    Card {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f).semantics(mergeDescendants = true) {}) {
                Strong(stringResource(application.status.title))
                Hint(dateText(application.statusChangedAt, LocalResources.current.language))
            }
            StatusMenu(application.status) { actions.onIntent(AnalysisIntent.ChangeStatus(it)) }
        }
        if (!application.status.isFinal) {
            HorizontalDivider()
            NextStep(application, reminder, today, actions)
        }
        HorizontalDivider()
        val note = application.note
        if (note == null) {
            Quiet(stringResource(R.string.note_add), actions.onNote, PaddingValues(vertical = 8.dp))
        } else {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f).semantics(mergeDescendants = true) {}) {
                    Hint(stringResource(R.string.note_title))
                    Text(note, style = MaterialTheme.typography.bodyLarge)
                }
                Quiet(stringResource(R.string.change), actions.onNote)
            }
        }
    }
}

/** Without it a note starts from the menu of the screen. */
internal val Application.hasCard get() = status != ApplicationStatus.DECIDING || nextStepOn != null || note != null

@Composable
private fun Strong(text: String) =
    Text(text, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)

@Composable
private fun Quiet(
    text: String,
    onClick: () -> Unit,
    padding: PaddingValues = ButtonDefaults.TextButtonContentPadding,
) = TextButton(onClick, Modifier.heightIn(min = 48.dp), contentPadding = padding) { Text(text) }

/** Any status can follow any other: the user corrects mistakes here (FR-13). */
@Composable
private fun StatusMenu(current: ApplicationStatus, onChoose: (ApplicationStatus) -> Unit) {
    var isOpen by remember { mutableStateOf(false) }
    Column {
        Quiet(stringResource(R.string.status_change), { isOpen = true })
        DropdownMenu(expanded = isOpen, onDismissRequest = { isOpen = false }) {
            for (status in ApplicationStatus.entries) {
                DropdownMenuItem(
                    text = { Text(stringResource(status.title)) },
                    onClick = {
                        isOpen = false
                        onChoose(status)
                    },
                    modifier = Modifier.semantics { selected = status == current },
                    trailingIcon = {
                        if (status == current) Icon(painterResource(R.drawable.ic_check), null, Modifier.size(20.dp))
                    },
                )
            }
        }
    }
}

@Composable
private fun NextStep(application: Application, reminder: Reminder, today: LocalDate, actions: AnalysisActions) {
    val onChange = { date: LocalDate? -> actions.onIntent(AnalysisIntent.ChangeStep(date)) }
    var isChoosing by rememberSaveable { mutableStateOf(false) }
    val date = application.nextStepOn
    if (date == null) {
        SecondaryButton(stringResource(R.string.step_choose), R.drawable.ic_calendar, { isChoosing = true })
    } else {
        Row(
            modifier = Modifier.semantics(mergeDescendants = true) {},
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(painterResource(R.drawable.ic_calendar), contentDescription = null, Modifier.size(24.dp))
            Column {
                val day =
                    if (date == today) {
                        stringResource(R.string.step_today)
                    } else {
                        dateText(date, LocalResources.current.language)
                    }
                val title = if (reminder == Reminder.AHEAD) R.string.step_remind else R.string.step_next
                Strong(stringResource(title, day))
                if (application.isStepAfterAWeek) Hint(stringResource(R.string.step_after_a_week))
            }
        }
        if (reminder == Reminder.NOT_ALLOWED) {
            // With a large font the button goes under the text.
            FlowRow(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                itemVerticalAlignment = Alignment.CenterVertically,
            ) {
                Hint(stringResource(R.string.notifications_off))
                Quiet(stringResource(R.string.notifications_turn_on), actions.onAllowNotifications)
            }
        }
        SideBySide { modifier ->
            SecondaryButton(stringResource(R.string.change), icon = null, { isChoosing = true }, modifier)
            OutlinedButton(
                onClick = { onChange(null) },
                modifier = modifier.fillMaxWidth().heightIn(min = 48.dp),
                shape = MaterialTheme.shapes.small,
            ) { Text(stringResource(R.string.step_remove)) }
        }
    }
    if (isChoosing) {
        StepDialog(
            date = date,
            today = today,
            onChoose = {
                isChoosing = false
                onChange(it)
            },
            onCancel = { isChoosing = false },
        )
    }
}

/** A step in the past makes no sense, so those days cannot be chosen (FR-14). */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun StepDialog(date: LocalDate?, today: LocalDate, onChoose: (LocalDate) -> Unit, onCancel: () -> Unit) =
    InAppLanguage {
        val state =
            rememberDatePickerState(
                initialSelectedDateMillis = date?.takeIf { it >= today }?.millis,
                initialDisplayedMonthMillis = maxOf(date ?: today, today).millis,
                yearRange = today.year..maxOf(today.year + 1, date?.year ?: 0),
                selectableDates =
                    remember(today) {
                        object : SelectableDates {
                            override fun isSelectableDate(utcTimeMillis: Long) = utcTimeMillis >= today.millis
                        }
                    },
            )
        DatePickerDialog(
            onDismissRequest = onCancel,
            confirmButton = {
                TextButton(
                    onClick = { state.selectedDateMillis?.let { onChoose(dateOf(it)) } },
                    enabled = state.selectedDateMillis != null,
                ) { Text(stringResource(R.string.choose)) }
            },
            dismissButton = { TextButton(onCancel) { Text(stringResource(R.string.cancel)) } },
        ) { DatePicker(state, Modifier.verticalScroll(rememberScrollState())) }
    }

/** The calendar counts days in milliseconds, in UTC. */
private val LocalDate.millis: Long get() = toEpochDays() * 1.days.inWholeMilliseconds

private fun dateOf(millis: Long) = LocalDate.fromEpochDays(millis / 1.days.inWholeMilliseconds)

@Composable
internal fun NoteForm(note: String, padding: PaddingValues, onSave: (String) -> Unit) =
    Scrolled(padding, rememberScrollState()) {
        val field = rememberSaveable(saver = VacancyTextSaver) { TextFieldState(note) }
        val isTooLong = field.text.trim().length > MAX_NOTE_LENGTH
        LongTextField(
            field = field,
            label = stringResource(R.string.note_title),
            hint = stringResource(R.string.note_hint, MAX_NOTE_LENGTH),
            isError = isTooLong,
        )
        PrimaryButton(stringResource(R.string.save), { onSave(field.text.toString()) }, enabled = !isTooLong)
    }
