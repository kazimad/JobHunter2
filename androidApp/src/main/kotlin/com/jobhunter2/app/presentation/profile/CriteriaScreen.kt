package com.jobhunter2.app.presentation.profile

import androidx.annotation.StringRes
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExposedDropdownMenuAnchorType
import androidx.compose.material3.ExposedDropdownMenuBox
import androidx.compose.material3.ExposedDropdownMenuDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.Saver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.LifecycleStartEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.jobhunter2.analysis.ContractType
import com.jobhunter2.analysis.Currency
import com.jobhunter2.analysis.LanguageSkill
import com.jobhunter2.analysis.Period
import com.jobhunter2.analysis.WorkMode
import com.jobhunter2.app.R
import com.jobhunter2.app.presentation.analysis.id
import com.jobhunter2.app.presentation.analysis.label
import com.jobhunter2.app.presentation.profile.CriteriaForm
import com.jobhunter2.app.presentation.profile.CriteriaIntent
import com.jobhunter2.app.presentation.profile.CriteriaState
import com.jobhunter2.app.presentation.profile.CriteriaViewModel
import com.jobhunter2.app.presentation.ui.BackBar
import com.jobhunter2.app.presentation.ui.BottomBar
import com.jobhunter2.app.presentation.ui.FailureMessage
import com.jobhunter2.app.presentation.ui.Hint
import com.jobhunter2.app.presentation.ui.LoadFailure
import com.jobhunter2.app.presentation.ui.PrimaryButton
import com.jobhunter2.app.presentation.ui.SectionTitle
import com.jobhunter2.app.presentation.ui.isFontLarge
import kotlinx.serialization.json.Json

@Composable
fun CriteriaScreen(
    viewModel: CriteriaViewModel,
    onBack: () -> Unit,
    onSignIn: () -> Unit,
    /** Null when there is no list to return to. */
    onList: (() -> Unit)?,
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    LifecycleStartEffect(viewModel) {
        viewModel.onIntent(CriteriaIntent.Load)
        onStopOrDispose { }
    }
    LaunchedEffect(state.isDone) { if (state.isDone) onBack() }
    CriteriaContent(state, viewModel::onIntent, onBack, onSignIn, onList)
}

/** The longest one is the last: so they take fewer lines. */
private val workModes = listOf(WorkMode.REMOTE, WorkMode.HYBRID, WorkMode.OFFICE, WorkMode.REMOTE_WITH_VISITS)

/** What is entered survives a rotation and the death of the process. */
private val FormSaver =
    Saver<CriteriaForm, String>(save = { Json.encodeToString(it) }, restore = { Json.decodeFromString(it) })

@Composable
internal fun CriteriaContent(
    state: CriteriaState,
    onIntent: (CriteriaIntent) -> Unit,
    onBack: () -> Unit,
    onSignIn: () -> Unit,
    onList: (() -> Unit)?,
) {
    val title =
        stringResource(
            if (state.isLoaded &&
                state.saved == null
            ) {
                R.string.criteria_first_title
            } else {
                R.string.criteria_title
            },
        )
    if (!state.isLoaded) {
        val failure = state.failure
        Scaffold(topBar = { BackBar(title, onBack) }) { padding ->
            if (failure == null) {
                LinearProgressIndicator(Modifier.padding(padding).padding(16.dp).fillMaxWidth())
            } else {
                LoadFailure(failure, { onIntent(CriteriaIntent.Load) }, onSignIn, Modifier.padding(padding))
            }
        }
        return
    }
    var form by rememberSaveable(stateSaver = FormSaver) {
        mutableStateOf(state.saved?.let(CriteriaForm::of) ?: CriteriaForm())
    }
    val focus = LocalFocusManager.current
    Scaffold(
        topBar = { BackBar(title, onBack) },
        bottomBar = {
            SaveBar(state, form, onSignIn, onList) {
                form.toCriteria()?.let {
                    // Closes the keyboard: it would cover the answer.
                    focus.clearFocus()
                    onIntent(CriteriaIntent.Save(it))
                }
            }
        },
    ) { padding ->
        Column(
            modifier =
                Modifier
                    .padding(padding)
                    .consumeWindowInsets(padding)
                    .imePadding()
                    .fillMaxSize()
                    .verticalScroll(rememberScrollState())
                    .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(24.dp),
        ) {
            if (state.saved == null) {
                Text(
                    text = stringResource(R.string.criteria_first_text),
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    style = MaterialTheme.typography.bodyLarge,
                )
            }
            Fields(form, enabled = !state.isBusy) {
                form = it
                onIntent(CriteriaIntent.Edit)
            }
        }
    }
}

@Composable
private fun Fields(form: CriteriaForm, enabled: Boolean, onChange: (CriteriaForm) -> Unit) {
    ManyOf(R.string.field_work_mode, workModes, form.workModes, { it.label.id }, enabled) {
        onChange(form.copy(workModes = it))
    }
    ManyOf(
        R.string.field_contract,
        ContractType.entries - ContractType.NOT_STATED,
        form.contracts,
        { it.label.id },
        enabled,
    ) {
        onChange(form.copy(contracts = it))
    }
    OneOf(R.string.criteria_polish, LanguageSkill.entries, form.polish, { it.label.id }, enabled) {
        onChange(form.copy(polish = it))
    }
    OneOf(R.string.criteria_english, LanguageSkill.entries, form.english, { it.label.id }, enabled) {
        onChange(form.copy(english = it))
    }
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        SectionTitle(stringResource(R.string.criteria_optional))
        Hint(stringResource(R.string.criteria_optional_text))
    }
    NumberField(
        value = form.hours,
        label = R.string.criteria_hours,
        error = R.string.criteria_hours_wrong.takeIf { form.isHoursWrong },
        enabled = enabled,
    ) { onChange(form.copy(hours = it)) }
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        NumberField(
            value = form.rate,
            label = R.string.criteria_rate,
            error = R.string.criteria_rate_wrong.takeIf { form.isRateWrong },
            enabled = enabled,
        ) { onChange(form.copy(rate = it)) }
        SideBySide { half ->
            Menu(
                R.string.criteria_currency,
                Currency.entries - Currency.OTHER,
                form.currency,
                { it.name },
                enabled,
                half,
            ) {
                onChange(form.copy(currency = it))
            }
            Menu(
                R.string.criteria_period,
                Period.entries,
                form.period,
                { stringResource(it.label.id) },
                enabled,
                half,
            ) {
                onChange(form.copy(period = it))
            }
        }
    }
    ParallelWork(form.needsParallelWork, enabled) { onChange(form.copy(needsParallelWork = it)) }
}

@Composable
private fun <T> ManyOf(
    @StringRes title: Int,
    options: List<T>,
    chosen: Set<T>,
    label: (T) -> Int,
    enabled: Boolean,
    onChange: (Set<T>) -> Unit,
) = Options(title) {
    options.forEach { option ->
        val isChosen = option in chosen
        Option(stringResource(label(option)), isChosen, Role.Checkbox, enabled) {
            onChange(if (isChosen) chosen - option else chosen + option)
        }
    }
}

@Composable
private fun <T> OneOf(
    @StringRes title: Int,
    options: List<T>,
    chosen: T?,
    label: (T) -> Int,
    enabled: Boolean,
    onChange: (T) -> Unit,
) = Options(title, Modifier.selectableGroup()) {
    options.forEach { option ->
        Option(stringResource(label(option)), option == chosen, Role.RadioButton, enabled) { onChange(option) }
    }
}

@Composable
private fun Options(
    @StringRes title: Int,
    modifier: Modifier = Modifier,
    content: @Composable () -> Unit,
) = Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
    SectionTitle(stringResource(title))
    FlowRow(
        modifier = modifier,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) { content() }
}

/** The bold text says "chosen" without the colour (spec 003, NFR-3). */
@Composable
private fun Option(text: String, isChosen: Boolean, role: Role, enabled: Boolean, onClick: () -> Unit) =
    FilterChip(
        selected = isChosen,
        onClick = onClick,
        label = {
            Text(
                text = text,
                modifier = Modifier.padding(horizontal = 6.dp, vertical = 8.dp),
                fontWeight = if (isChosen) FontWeight.SemiBold else FontWeight.Normal,
                style = MaterialTheme.typography.bodyLarge,
            )
        },
        modifier = Modifier.heightIn(min = 48.dp).semantics { this.role = role },
        enabled = enabled,
        shape = MaterialTheme.shapes.small,
        colors = FilterChipDefaults.filterChipColors(labelColor = MaterialTheme.colorScheme.onSurface),
        border =
            FilterChipDefaults.filterChipBorder(
                enabled = enabled,
                selected = isChosen,
                borderColor = MaterialTheme.colorScheme.outline,
                selectedBorderColor = MaterialTheme.colorScheme.primary,
                selectedBorderWidth = 1.dp,
            ),
    )

@Composable
private fun NumberField(
    value: String,
    @StringRes label: Int,
    @StringRes error: Int?,
    enabled: Boolean,
    onChange: (String) -> Unit,
) = OutlinedTextField(
    value = value,
    onValueChange = onChange,
    modifier = Modifier.fillMaxWidth(),
    enabled = enabled,
    label = { Text(stringResource(label)) },
    supportingText = error?.let { { Text(stringResource(it)) } },
    isError = error != null,
    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal, imeAction = ImeAction.Done),
    singleLine = true,
    shape = MaterialTheme.shapes.small,
    colors = fieldColors(),
)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun <T> Menu(
    @StringRes label: Int,
    options: List<T>,
    chosen: T,
    text: @Composable (T) -> String,
    enabled: Boolean,
    modifier: Modifier,
    onChange: (T) -> Unit,
) {
    var isOpen by remember { mutableStateOf(false) }
    ExposedDropdownMenuBox(isOpen, { isOpen = it && enabled }, modifier) {
        OutlinedTextField(
            value = text(chosen),
            onValueChange = { },
            modifier =
                Modifier
                    .fillMaxWidth()
                    .menuAnchor(ExposedDropdownMenuAnchorType.PrimaryNotEditable, enabled),
            enabled = enabled,
            readOnly = true,
            label = { Text(stringResource(label)) },
            trailingIcon = { ExposedDropdownMenuDefaults.TrailingIcon(isOpen) },
            singleLine = true,
            shape = MaterialTheme.shapes.small,
            colors = fieldColors(),
        )
        ExposedDropdownMenu(isOpen, { isOpen = false }) {
            options.forEach { option ->
                DropdownMenuItem(
                    text = { Text(text(option), style = MaterialTheme.typography.bodyLarge) },
                    onClick = {
                        isOpen = false
                        onChange(option)
                    },
                )
            }
        }
    }
}

@Composable
private fun fieldColors() =
    OutlinedTextFieldDefaults.colors(
        focusedContainerColor = MaterialTheme.colorScheme.surfaceContainer,
        unfocusedContainerColor = MaterialTheme.colorScheme.surfaceContainer,
        errorContainerColor = MaterialTheme.colorScheme.surfaceContainer,
    )

/** [content] gets the size of one part. */
@Composable
private fun SideBySide(content: @Composable (Modifier) -> Unit) =
    if (isFontLarge()) {
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) { content(Modifier.fillMaxWidth()) }
    } else {
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) { content(Modifier.weight(1f)) }
    }

/** The whole row is the switch: it is easier to hit, and TalkBack reads it once. */
@Composable
private fun ParallelWork(isNeeded: Boolean, enabled: Boolean, onChange: (Boolean) -> Unit) =
    Row(
        modifier =
            Modifier
                .fillMaxWidth()
                .toggleable(isNeeded, enabled, Role.Switch, onValueChange = onChange)
                .padding(vertical = 8.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(
                text = stringResource(R.string.criteria_parallel),
                style = MaterialTheme.typography.bodyLarge,
                fontWeight = FontWeight.SemiBold,
            )
            Hint(stringResource(R.string.criteria_parallel_text))
        }
        Switch(checked = isNeeded, onCheckedChange = null, enabled = enabled)
    }

@Composable
private fun SaveBar(
    state: CriteriaState,
    form: CriteriaForm,
    onSignIn: () -> Unit,
    onList: (() -> Unit)?,
    onSave: () -> Unit,
) = BottomBar {
    state.failure?.let { FailureMessage(it, onSignIn) }
    state.changedVerdicts?.let { changed ->
        Row(verticalAlignment = Alignment.CenterVertically) {
            Saved(changed, Modifier.weight(1f))
            if (changed > 0 && onList != null) {
                TextButton(onList, Modifier.heightIn(min = 48.dp)) { Text(stringResource(R.string.criteria_list)) }
            }
        }
    }
    if (!form.isComplete) Hint(stringResource(R.string.criteria_incomplete))
    PrimaryButton(
        text = stringResource(R.string.save),
        onClick = onSave,
        enabled = form.toCriteria() != null,
        isBusy = state.isBusy,
    )
}

/** The answer to the last save (FR-6). It stays until the user changes the form. */
@Composable
private fun Saved(changedVerdicts: Int, modifier: Modifier) =
    Text(
        text =
            if (changedVerdicts == 0) {
                stringResource(R.string.criteria_saved)
            } else {
                pluralStringResource(R.plurals.criteria_changed, changedVerdicts, changedVerdicts)
            },
        modifier = modifier.semantics { liveRegion = LiveRegionMode.Polite },
        color = MaterialTheme.colorScheme.tertiary,
        style = MaterialTheme.typography.titleMedium,
    )
