package com.nordinary.cyclus.ui.medicines

import androidx.annotation.StringRes
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.DatePicker
import androidx.compose.material3.DatePickerDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SelectableDates
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberDatePickerState
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.nordinary.cyclus.R
import com.nordinary.cyclus.core.Day
import com.nordinary.cyclus.core.Medicine
import com.nordinary.cyclus.core.MedicineType
import com.nordinary.cyclus.i18n.Fmt
import com.nordinary.cyclus.ui.common.CyclusChip
import com.nordinary.cyclus.ui.log.StepButton
import com.nordinary.cyclus.ui.settings.Segments
import com.nordinary.cyclus.ui.theme.Cyclus
import com.nordinary.cyclus.ui.today.PrimaryButton

@StringRes
fun MedicineType.label(): Int = when (this) {
    MedicineType.PAIN -> R.string.med_type_pain
    MedicineType.HORMONES -> R.string.med_type_hormones
    MedicineType.FERTILITY -> R.string.med_type_fertility
    MedicineType.THYROID -> R.string.med_type_thyroid
    MedicineType.MOOD -> R.string.med_type_mood
    MedicineType.SUPPLEMENT -> R.string.med_type_supplement
    MedicineType.ANTIHISTAMINE -> R.string.med_type_antihistamine
    MedicineType.ANTIBIOTIC -> R.string.med_type_antibiotic
    MedicineType.OTHER -> R.string.med_type_other
}

private const val DAY_MS = 86_400_000L

/** Sheet with a title row and a scrolling body; [action] is the confirm button. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun MedSheet(title: String, fmt: Fmt, action: String, enabled: Boolean, onAction: () -> Unit, onDismiss: () -> Unit, content: @Composable ColumnScope.() -> Unit) {
    val c = Cyclus.colors
    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true), containerColor = c.bg) {
        Row(Modifier.fillMaxWidth().padding(start = 16.dp, end = 8.dp, bottom = 6.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(title, Modifier.weight(1f).semantics { heading() }, fontSize = 17.sp, fontWeight = FontWeight.Bold, color = c.ink)
            TextButton(onClick = onDismiss) { Text(fmt.s("cancel"), color = c.accent, fontWeight = FontWeight.SemiBold) }
        }
        Column(
            Modifier.fillMaxWidth().weight(1f, fill = false).verticalScroll(rememberScrollState()).imePadding().padding(horizontal = 16.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
            content = content,
        )
        PrimaryButton(action, onAction, Modifier.fillMaxWidth().padding(horizontal = 16.dp).padding(top = 8.dp, bottom = 16.dp), enabled = enabled)
    }
}

@Composable
private fun Label(text: String) = Text(text, fontWeight = FontWeight.SemiBold, color = Cyclus.colors.ink)

/** Calendar for one day between [min] and [max]. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun DayPicker(initial: Day, min: Day?, max: Day, onPick: (Day) -> Unit) {
    val state = rememberDatePickerState(
        initialSelectedDateMillis = initial * DAY_MS,
        selectableDates = object : SelectableDates {
            override fun isSelectableDate(utcTimeMillis: Long) = (utcTimeMillis / DAY_MS).toInt().let { (min == null || it >= min) && it <= max }
        },
    )
    DatePicker(state, title = null, headline = null, showModeToggle = false, colors = DatePickerDefaults.colors(containerColor = Cyclus.colors.bg))
    LaunchedEffect(state.selectedDateMillis) { state.selectedDateMillis?.let { onPick((it / DAY_MS).toInt()) } }
}

@Composable
private fun NameField(value: String, onChange: (String) -> Unit) = OutlinedTextField(
    value, { onChange(it.take(Medicine.MAX_NAME)) }, Modifier.fillMaxWidth(),
    label = { Text(stringResource(R.string.med_name)) },
    placeholder = { Text(stringResource(R.string.med_name_ph)) },
    supportingText = { Text("${value.length}/${Medicine.MAX_NAME}") },
    singleLine = true,
    keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences, imeAction = ImeAction.Done),
)

/**
 * Add ([initial] null) or edit a medicine. The kind is chosen once; a regular medicine also has its first day. Saves a
 * draft: the caller assigns the id of a new one.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun MedicineSheet(initial: Medicine?, today: Day, fmt: Fmt, onSave: (Medicine) -> Unit, onDismiss: () -> Unit) {
    val c = Cyclus.colors
    var name by rememberSaveable { mutableStateOf(initial?.name.orEmpty()) }
    var type by rememberSaveable { mutableStateOf(initial?.type) }
    var regular by rememberSaveable { mutableStateOf(initial?.regular ?: false) }
    var start by rememberSaveable { mutableIntStateOf(initial?.start ?: today) }
    MedSheet(
        stringResource(if (initial == null) R.string.med_add_title else R.string.med_edit_title), fmt,
        stringResource(R.string.med_save), name.isNotBlank(),
        onAction = {
            val base = initial ?: Medicine(id = "", name = name)
            onSave(base.copy(name = name.trim(), type = type, regular = regular, start = if (regular) start else null))
        },
        onDismiss = onDismiss,
    ) {
        NameField(name) { name = it }
        Label(stringResource(R.string.med_type))
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            for (t in MedicineType.entries) CyclusChip(stringResource(t.label()), type == t.key, { type = if (type == t.key) null else t.key })
        }
        Text(stringResource(R.string.med_contra_hint), fontSize = 13.sp, color = c.ink2)
        if (initial == null) {
            Label(stringResource(R.string.med_kind))
            Segments(listOf(stringResource(R.string.med_kind_needed), stringResource(R.string.med_kind_regular)), if (regular) 1 else 0) { regular = it == 1 }
        }
        if (regular) {
            Label(stringResource(R.string.med_start) + " " + fmt.full(start))
            DayPicker(start, null, minOf(today, initial?.end ?: today)) { start = it }
        }
    }
}

/** Number of doses on one day (1…[Medicine.MAX_DOSES]). */
@Composable
fun DoseSheet(name: String, doses: Int, fmt: Fmt, onSet: (Int) -> Unit, onDismiss: () -> Unit) {
    val c = Cyclus.colors
    var n by rememberSaveable { mutableIntStateOf(doses.coerceIn(1, Medicine.MAX_DOSES)) }
    MedSheet(stringResource(R.string.med_doses_title), fmt, stringResource(R.string.med_save), true, { onSet(n) }, onDismiss) {
        Text(name, color = c.ink2)
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(16.dp, Alignment.CenterHorizontally), verticalAlignment = Alignment.CenterVertically) {
            StepButton("−", fmt.s("lower")) { n = (n - 1).coerceAtLeast(1) }
            Text(
                pluralStringResource(R.plurals.med_doses, n, n), Modifier.width(120.dp).semantics { liveRegion = LiveRegionMode.Polite },
                textAlign = TextAlign.Center, fontWeight = FontWeight.Bold, fontSize = 20.sp, color = c.ink,
            )
            StepButton("+", fmt.s("higher")) { n = (n + 1).coerceAtMost(Medicine.MAX_DOSES) }
        }
    }
}

/** New strength or product from a chosen day on (see MedicineActions.changeDose). */
@Composable
fun ChangeDoseSheet(m: Medicine, today: Day, fmt: Fmt, onSave: (String, Day) -> Unit, onDismiss: () -> Unit) {
    val c = Cyclus.colors
    var name by rememberSaveable { mutableStateOf(m.name) }
    var from by rememberSaveable { mutableIntStateOf(today) }
    MedSheet(stringResource(R.string.med_change), fmt, stringResource(R.string.med_save), name.isNotBlank() && name.trim() != m.name, { onSave(name, from) }, onDismiss) {
        NameField(name) { name = it }
        Text(stringResource(if (m.regular) R.string.med_change_body else R.string.med_change_body_needed), fontSize = 13.sp, color = c.ink2)
        if (m.regular) {
            Label(stringResource(R.string.med_from) + " " + fmt.full(from))
            DayPicker(from, m.start, today) { from = it }
        }
    }
}

/** Last day a regular medicine was taken. */
@Composable
fun EndSheet(m: Medicine, today: Day, fmt: Fmt, onSave: (Day) -> Unit, onDismiss: () -> Unit) {
    var last by rememberSaveable { mutableIntStateOf(m.end ?: today) }
    MedSheet(stringResource(R.string.med_end_title), fmt, stringResource(R.string.med_save), true, { onSave(last) }, onDismiss) {
        Label(m.name + " · " + fmt.full(last))
        DayPicker(last, m.start, today) { last = it }
    }
}
