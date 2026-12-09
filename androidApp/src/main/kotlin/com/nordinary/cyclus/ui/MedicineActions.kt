package com.nordinary.cyclus.ui

import com.nordinary.cyclus.backup.SettingKeys
import com.nordinary.cyclus.core.Day
import com.nordinary.cyclus.core.Medicine
import com.nordinary.cyclus.presenter.QuickPicks
import kotlin.uuid.ExperimentalUuidApi
import kotlin.uuid.Uuid

/** The person's medicine list (Settings › My medicines and the Log sheet's add sheet). */
@OptIn(ExperimentalUuidApi::class)
class MedicineActions internal constructor(private val c: VmContext, private val model: () -> AppModel?) {
    private val repo = c.repo

    /** Adds [draft] under a new id; as-needed ones become a quick pick while there is room. */
    fun add(draft: Medicine) {
        val m = draft.copy(id = Uuid.random().toString(), name = draft.name.trim().take(Medicine.MAX_NAME))
        c.launch {
            repo.saveMedicine(m)
            if (!m.regular) addQuickPick(m.id)
            c.emit(UiMessage("tSaved"))
        }
    }

    /** Name and type; for a regular medicine also its start. The kind stays as created. */
    fun edit(m: Medicine) { c.launch { repo.saveMedicine(m.copy(name = m.name.trim().take(Medicine.MAX_NAME))) } }

    /**
     * New strength or product from [from] on. A regular medicine ends the day before and a copy starts on [from] (or is
     * renamed when it started that day); an as-needed one is archived and the copy takes its quick pick.
     */
    fun changeDose(m: Medicine, name: String, from: Day) {
        val clean = name.trim().take(Medicine.MAX_NAME)
        c.launch {
            if (m.regular && (m.start ?: from) >= from) { repo.saveMedicine(m.copy(name = clean)); return@launch }
            val copy = m.copy(id = Uuid.random().toString(), name = clean, start = if (m.regular) from else null, end = if (m.regular) m.end else null)
            repo.saveMedicine(if (m.regular) m.copy(end = from - 1) else m.copy(archived = true))
            repo.saveMedicine(copy)
            if (!m.regular) replaceQuickPick(m.id, copy.id)
        }
    }

    /** A regular medicine's last day. */
    fun end(m: Medicine, last: Day) { c.launch { repo.saveMedicine(m.copy(end = maxOf(last, m.start ?: last))) } }

    /** Hidden from logging, history kept. A running regular medicine ends [today]. */
    fun archive(m: Medicine, today: Day) {
        c.launch {
            repo.saveMedicine(m.copy(archived = true, end = if (m.regular && m.end == null) maxOf(today, m.start ?: today) else m.end))
            replaceQuickPick(m.id, null)
        }
    }

    fun unarchive(m: Medicine) { c.launch { repo.saveMedicine(m.copy(archived = false)) } }

    /** Days with an entry for [m] plus, for a regular one, the days it ran up to [today]. */
    suspend fun historyDays(m: Medicine, today: Day): Int {
        val entries = repo.medicineDays(m.id).toSet()
        val start = m.start
        val ran = if (m.regular && start != null) (start..minOf(m.end ?: today, today)).toSet() else emptySet()
        return (entries + ran).size
    }

    /** Deletes [m] and every entry of it. */
    fun delete(m: Medicine) {
        c.launch {
            replaceQuickPick(m.id, null)
            repo.deleteMedicine(m.id)
        }
    }

    private fun picks(): List<String> = model()?.let { QuickPicks.from(it.settings, it.pickableIds) }.orEmpty()

    /** Written as is: a medicine saved a moment ago is not in the model yet, so [QuickPicks.value] would drop it. */
    private suspend fun savePicks(picks: List<String>) = repo.setSetting(SettingKeys.QUICK_PICKS, picks.joinToString(","))

    private suspend fun addQuickPick(id: String) {
        val picks = picks()
        if (picks.size < QuickPicks.MAX) savePicks(picks + QuickPicks.medicineKey(id))
    }

    private suspend fun replaceQuickPick(old: String, new: String?) {
        val picks = picks()
        val oldKey = QuickPicks.medicineKey(old)
        if (oldKey in picks) savePicks(picks.mapNotNull { if (it == oldKey) new?.let(QuickPicks::medicineKey) else it })
    }
}
