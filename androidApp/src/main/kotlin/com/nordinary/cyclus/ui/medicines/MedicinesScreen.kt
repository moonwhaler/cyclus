package com.nordinary.cyclus.ui.medicines

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LargeFlexibleTopAppBar
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.nordinary.cyclus.R
import com.nordinary.cyclus.core.Day
import com.nordinary.cyclus.core.Medicine
import com.nordinary.cyclus.i18n.Fmt
import com.nordinary.cyclus.ui.common.CyclusIcons
import com.nordinary.cyclus.ui.settings.Section
import com.nordinary.cyclus.ui.theme.BarTitleStyle
import com.nordinary.cyclus.ui.theme.Cyclus
import com.nordinary.cyclus.ui.today.PrimaryButton

/** What can be done with one medicine from its row menu. */
private enum class MedAction { EDIT, CHANGE, END, DELETE }

/** Einstellungen › Meine Medikamente: add, edit, change dose, stop, archive and delete. */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun MedicinesScreen(
    medicines: List<Medicine>,
    today: Day,
    fmt: Fmt,
    onBack: () -> Unit,
    onAdd: (Medicine) -> Unit,
    onEdit: (Medicine) -> Unit,
    onChangeDose: (Medicine, String, Day) -> Unit,
    onEnd: (Medicine, Day) -> Unit,
    onArchive: (Medicine) -> Unit,
    onUnarchive: (Medicine) -> Unit,
    onDelete: (Medicine) -> Unit,
    historyDays: suspend (Medicine) -> Int,
) {
    val c = Cyclus.colors
    val scroll = TopAppBarDefaults.exitUntilCollapsedScrollBehavior()
    var adding by rememberSaveable { mutableStateOf(false) }
    var target by rememberSaveable { mutableStateOf<String?>(null) }
    var action by rememberSaveable { mutableStateOf<MedAction?>(null) }
    var showArchived by rememberSaveable { mutableStateOf(false) }
    fun open(m: Medicine, a: MedAction) { target = m.id; action = a }
    fun close() { target = null; action = null }
    Scaffold(
        modifier = Modifier.nestedScroll(scroll.nestedScrollConnection),
        containerColor = c.bg,
        topBar = {
            LargeFlexibleTopAppBar(
                title = { Text(stringResource(R.string.med_screen_title), style = BarTitleStyle) },
                subtitle = { Text(stringResource(R.string.med_screen_sub)) },
                navigationIcon = { IconButton(onClick = onBack) { Icon(CyclusIcons.Back, fmt.s("back"), tint = c.accent) } },
                scrollBehavior = scroll,
                colors = TopAppBarDefaults.topAppBarColors(containerColor = c.bg, scrolledContainerColor = c.bg),
            )
        },
    ) { padding ->
        Column(
            Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(padding).padding(horizontal = 16.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Column(Modifier.widthIn(max = 640.dp).fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(16.dp)) {
                val active = medicines.filter { !it.archived }
                val archived = medicines.filter { it.archived }
                if (medicines.isEmpty()) Text(stringResource(R.string.med_empty), Modifier.padding(horizontal = 4.dp), color = c.ink2)
                for ((label, list) in listOf(
                    stringResource(R.string.med_kind_regular) to active.filter { it.regular },
                    stringResource(R.string.med_kind_needed) to active.filter { !it.regular },
                )) if (list.isNotEmpty()) Section(label) {
                    Rows(list) { m -> MedicineRow(m, today, fmt, onAction = { open(m, it) }, onArchive = { onArchive(m) }) }
                }
                PrimaryButton(stringResource(R.string.med_add_title), { adding = true }, Modifier.fillMaxWidth())
                if (archived.isNotEmpty()) {
                    TextButton(onClick = { showArchived = !showArchived }) {
                        Text((if (showArchived) "▾ " else "▸ ") + stringResource(R.string.med_group_archived) + " (${archived.size})", color = c.ink2, fontWeight = FontWeight.SemiBold)
                    }
                    if (showArchived) Rows(archived) { m -> MedicineRow(m, today, fmt, onAction = { open(m, it) }, onArchive = { onUnarchive(m) }) }
                }
                Spacer(Modifier.height(32.dp))
            }
        }
    }
    if (adding) MedicineSheet(null, today, fmt, onSave = { onAdd(it); adding = false }, onDismiss = { adding = false })
    val m = medicines.firstOrNull { it.id == target } ?: return
    when (action) {
        MedAction.EDIT -> MedicineSheet(m, today, fmt, onSave = { onEdit(it); close() }, onDismiss = ::close)
        MedAction.CHANGE -> ChangeDoseSheet(m, today, fmt, onSave = { name, from -> onChangeDose(m, name, from); close() }, onDismiss = ::close)
        MedAction.END -> EndSheet(m, today, fmt, onSave = { onEnd(m, it); close() }, onDismiss = ::close)
        MedAction.DELETE -> DeleteDialog(m, fmt, historyDays, onConfirm = { onDelete(m); close() }, onDismiss = ::close)
        null -> {}
    }
}

@Composable
private fun Rows(list: List<Medicine>, row: @Composable (Medicine) -> Unit) {
    Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(Cyclus.colors.surface)) {
        list.forEachIndexed { i, m ->
            if (i > 0) HorizontalDivider(color = Cyclus.colors.line)
            row(m)
        }
    }
}

@Composable
private fun MedicineRow(m: Medicine, today: Day, fmt: Fmt, onAction: (MedAction) -> Unit, onArchive: () -> Unit) {
    val c = Cyclus.colors
    var menu by rememberSaveable { mutableStateOf(false) }
    val start = m.start
    val end = m.end
    val dates = when {
        !m.regular || start == null -> null
        end == null -> stringResource(R.string.med_since, fmt.full(start))
        else -> stringResource(R.string.med_range, fmt.full(start), fmt.full(end))
    }
    Row(Modifier.fillMaxWidth().heightIn(min = 56.dp).padding(start = 14.dp, top = 10.dp, bottom = 10.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text(m.name, fontWeight = FontWeight.Medium, color = c.ink)
            Text(listOfNotNull(stringResource(m.kind.label()), dates).joinToString(" · "), fontSize = 13.sp, color = c.ink2)
        }
        IconButton(onClick = { menu = true }, Modifier.semantics { contentDescription = m.name }) {
            Text("⋯", fontSize = 20.sp, color = c.ink2)
            DropdownMenu(menu, onDismissRequest = { menu = false }) {
                @Composable fun item(res: Int, run: () -> Unit) = DropdownMenuItem(text = { Text(stringResource(res)) }, onClick = { menu = false; run() })
                item(R.string.med_edit_title) { onAction(MedAction.EDIT) }
                if (!m.archived) item(R.string.med_change) { onAction(MedAction.CHANGE) }
                if (m.regular && !m.archived && (end == null || end >= today)) item(R.string.med_end) { onAction(MedAction.END) }
                item(if (m.archived) R.string.med_unarchive else R.string.med_archive, onArchive)
                item(R.string.med_delete) { onAction(MedAction.DELETE) }
            }
        }
    }
}

@Composable
private fun DeleteDialog(m: Medicine, fmt: Fmt, historyDays: suspend (Medicine) -> Int, onConfirm: () -> Unit, onDismiss: () -> Unit) {
    val c = Cyclus.colors
    var days by rememberSaveable(m.id) { mutableStateOf<Int?>(null) }
    LaunchedEffect(m.id) { days = historyDays(m) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.med_delete_title, m.name)) },
        text = { days?.let { Text(pluralStringResource(R.plurals.med_delete_days, it, it)) } },
        confirmButton = { TextButton(onClick = onConfirm, enabled = days != null) { Text(stringResource(R.string.med_delete), color = c.danger) } },
        dismissButton = { TextButton(onClick = onDismiss) { Text(fmt.s("cancel"), color = c.accent) } },
        containerColor = c.bg,
    )
}
