package com.nordinary.cyclus.store

import app.cash.sqldelight.coroutines.asFlow
import app.cash.sqldelight.coroutines.mapToList
import com.nordinary.cyclus.backup.ExportEpisode
import com.nordinary.cyclus.backup.ExportFile
import com.nordinary.cyclus.backup.ExportLog
import com.nordinary.cyclus.backup.ExportMedicine
import com.nordinary.cyclus.backup.ExportOverride
import com.nordinary.cyclus.backup.ExportTag
import com.nordinary.cyclus.backup.SettingKeys
import com.nordinary.cyclus.core.CycleOverride
import com.nordinary.cyclus.core.Day
import com.nordinary.cyclus.core.DayLog
import com.nordinary.cyclus.core.Episode
import com.nordinary.cyclus.core.EpisodeKind
import com.nordinary.cyclus.core.Flow as LogFlow
import com.nordinary.cyclus.core.LhResult
import com.nordinary.cyclus.core.Medicine
import com.nordinary.cyclus.core.Mucus
import com.nordinary.cyclus.core.OverrideKind
import com.nordinary.cyclus.health.HealthLink
import com.nordinary.cyclus.health.HealthSample
import com.nordinary.cyclus.health.HealthType
import com.nordinary.cyclus.health.LinkState
import com.nordinary.cyclus.presenter.DoctorQuestions
import com.nordinary.cyclus.store.db.CyclusDatabase
import com.nordinary.cyclus.store.db.Day_log
import com.nordinary.cyclus.store.db.Day_pain
import com.nordinary.cyclus.store.db.Day_symptom
import com.nordinary.cyclus.store.db.Health_sample
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

/**
 * Single writer for all personal data (ANDROID_PLAN §2.4). Platform code provides the (encrypted) driver.
 * Empty day logs are deleted rather than stored.
 */
class CyclusRepository(
    private val db: CyclusDatabase,
    private val io: CoroutineDispatcher,
    private val onClose: () -> Unit = {},
    private val nowMillis: () -> Long,
) {
    /** Closes the underlying driver. Stop all collectors first. */
    fun close() = onClose()

    private val q get() = db.cyclusQueries

    /** All day logs; re-emits after every committed change. */
    fun observeLogs(): Flow<Map<Day, DayLog>> =
        q.selectAllLogs().asFlow().mapToList(io).map { readAllLogs() }

    fun observeOverrides(): Flow<Map<Day, CycleOverride>> =
        q.selectAllOverrides().asFlow().mapToList(io).map { rows ->
            rows.associate { it.day.toInt() to CycleOverride(OverrideKind.of(it.kind), it.reason) }
        }

    fun observeEpisodes(): Flow<List<Episode>> =
        q.selectAllEpisodes().asFlow().mapToList(io).map { rows ->
            rows.map { Episode(it.id, EpisodeKind.of(it.kind), it.start_day.toInt(), it.end_day?.toInt()) }
        }

    fun observeMedicines(): Flow<List<Medicine>> =
        q.selectAllMedicines().asFlow().mapToList(io).map { rows -> rows.map { it.toMedicine() } }

    fun observeSettings(): Flow<Map<String, String>> =
        q.selectAllSettings().asFlow().mapToList(io).map { rows -> rows.associate { it.key to it.value_ } }

    suspend fun log(day: Day): DayLog? = withContext(io) { readLog(day) }

    suspend fun hasLogs(): Boolean = withContext(io) { q.countLogs().executeAsOne() > 0 }

    /**
     * Read-modify-write of one day in a single transaction (SQLite serialises writers), so two quick changes to the
     * same day can never overwrite each other. Returns the log as it was before.
     */
    suspend fun updateLog(day: Day, transform: (DayLog) -> DayLog): DayLog? = dayLock.withLock {
        withContext(io) {
            db.transactionWithResult {
                val before = readLog(day)
                val after = transform(before ?: DayLog.EMPTY)
                if (after != (before ?: DayLog.EMPTY)) writeLog(day, after)
                before
            }.also { changes++ }
        }
    }

    /** Orders [updateLog] calls in-process too, independent of how the driver handles concurrent transactions. */
    private val dayLock = Mutex()

    // ---- Health Connect (schema v2). Imported samples and links are device data: never exported, gone with the DB.

    fun observeHealthSamples(): Flow<List<HealthSample>> =
        q.selectAllSamples().asFlow().mapToList(io).map { rows -> rows.mapNotNull { it.toSample() } }

    private fun Health_sample.toSample() =
        HealthType.of(type)?.let { HealthSample(record_id, it, day.toInt(), value_, origin, updated_at) }

    suspend fun healthSampleCount(): Long = withContext(io) { q.countSamples().executeAsOne() }

    suspend fun healthLinks(): Map<String, HealthLink> = withContext(io) {
        q.selectAllLinks().executeAsList().mapNotNull { r ->
            HealthType.of(r.type)?.let {
                r.sync_id to HealthLink(
                    r.sync_id, it, r.day.toInt(), r.record_id, r.version, r.hash, LinkState.of(r.state),
                )
            }
        }.toMap()
    }

    suspend fun upsertHealthLink(l: HealthLink) = withContext(io) {
        q.upsertLink(l.syncId, l.type.key, l.day.toLong(), l.recordId, l.version, l.hash, l.state.key)
    }

    suspend fun deleteHealthLink(syncId: String) = withContext(io) { q.deleteLink(syncId) }

    suspend fun deleteHealthLinksOfType(t: HealthType) = withContext(io) { q.deleteLinksOfType(t.key) }

    /**
     * One page of Health Connect data applied atomically together with the token it came with, so a crash or a
     * cancelled read never moves the token past data that wasn't stored. [replaceTypes]: full read, drop old samples first.
     */
    suspend fun applyHealthPage(
        replaceTypes: Set<HealthType>,
        upserts: List<HealthSample>,
        deletedRecordIds: List<String>,
        tokens: Map<String, String?>,
    ) = withContext(io) {
        db.transaction {
            for (t in replaceTypes) q.deleteSamplesOfType(t.key)
            for (s in upserts) q.upsertSample(s.recordId, s.type.key, s.day.toLong(), s.value, s.origin, s.updatedAt)
            for (id in deletedRecordIds) {
                q.deleteSample(id)
                // one of ours deleted in Health Connect: keep the Cyclus data, ask the user (rule 6)
                q.setLinkStateByRecord(LinkState.REMOVED.key, id)
            }
            for ((k, v) in tokens) if (v == null) q.deleteSetting(k) else q.upsertSetting(k, v)
        }
    }

    /** Disconnect: imported samples, links and tokens go; Cyclus' own entries stay. */
    suspend fun clearHealth() = withContext(io) {
        db.transaction {
            q.deleteAllSamples(); q.deleteAllLinks()
            q.selectAllSettings().executeAsList().map { it.key }.filter { it.startsWith("hc.") }.forEach { q.deleteSetting(it) }
        }
    }

    /** Reinstall recovery: own records become user entries, only while the store has no logs (checked in the transaction). */
    suspend fun restoreFromHealth(logs: Map<Day, DayLog>): Boolean = withContext(io) {
        db.transactionWithResult {
            if (q.selectAllLogs().executeAsList().isNotEmpty()) return@transactionWithResult false
            for ((d, l) in logs) writeLog(d, l)
            true
        }.also { if (it) changes++ }
    }

    suspend fun saveLog(day: Day, log: DayLog) = withContext(io) {
        db.transaction { writeLog(day, log) }
        changes++
    }

    suspend fun setOverride(day: Day, override: CycleOverride?) = withContext(io) {
        if (override == null) q.deleteOverride(day.toLong())
        else q.upsertOverride(day.toLong(), override.kind.key, override.reason)
        changes++
    }

    suspend fun saveEpisode(episode: Episode) = withContext(io) {
        q.upsertEpisode(episode.id, episode.kind.key, episode.start.toLong(), episode.end?.toLong())
        changes++
    }

    suspend fun deleteEpisode(id: String) = withContext(io) { q.deleteEpisode(id); changes++ }

    /** Adds or changes a medicine; [Medicine.updatedAt] is set to now. */
    suspend fun saveMedicine(m: Medicine) = withContext(io) {
        upsertMedicine(m.copy(updatedAt = nowMillis()))
        changes++
    }

    /** Days with an entry for medicine [id] (taken, doses or missed). */
    suspend fun medicineDays(id: String): List<Day> = withContext(io) { q.selectDaysOfMedicine(id).executeAsList().map { it.toInt() } }

    /** Deletes medicine [id] and its entries on every day; days left empty are removed. */
    suspend fun deleteMedicine(id: String) = dayLock.withLock {
        withContext(io) {
            db.transaction {
                for (d in q.selectDaysOfMedicine(id).executeAsList()) {
                    val day = d.toInt()
                    val log = readLog(day) ?: continue
                    writeLog(day, log.copy(medicines = log.medicines - id))
                }
                q.deleteMedicine(id)
            }
            changes++
        }
    }

    suspend fun setSetting(key: String, value: String?) = withContext(io) {
        if (value == null) q.deleteSetting(key) else q.upsertSetting(key, value)
        if (key in SettingKeys.USER_PREFS || key in SettingKeys.SECURITY) changes++
    }

    suspend fun setting(key: String): String? = withContext(io) { q.selectSetting(key).executeAsOneOrNull() }

    /** Erase all personal data (logs, medicines, overrides, episodes, user tags, settings). */
    suspend fun eraseAll() = withContext(io) { db.transaction { eraseAllInTransaction() } }

    /** Replace everything with [logs] (debug demo data). */
    suspend fun replaceAll(
        logs: Map<Day, DayLog>,
        episodes: List<Episode> = emptyList(),
        settings: Map<String, String> = emptyMap(),
        medicines: List<Medicine> = emptyList(),
    ) =
        withContext(io) {
            db.transaction {
                eraseAllInTransaction()
                for (m in medicines) upsertMedicine(m.copy(updatedAt = nowMillis()))
                for ((d, l) in logs) writeLog(d, l)
                for (e in episodes) q.upsertEpisode(e.id, e.kind.key, e.start.toLong(), e.end?.toLong())
                for ((k, v) in settings) q.upsertSetting(k, v)
            }
        }

    // ---------------- export / import (.cyclus) ----------------

    /** Everything personal as an [ExportFile]. Security settings only for the device snapshot. */
    suspend fun exportAll(exportedAt: String, app: String, includeSecurity: Boolean): ExportFile = withContext(io) {
        val settings = q.selectAllSettings().executeAsList().associate { it.key to it.value_ }
        val logs = readAllLogs()
        val updated = q.selectAllLogs().executeAsList().associate { it.day.toInt() to it.updated_at }
        ExportFile(
            exportedAt = exportedAt, app = app,
            logs = logs.entries.sortedBy { it.key }.map { (d, l) -> l.toExport(d, updated[d] ?: 0) },
            overrides = q.selectAllOverrides().executeAsList().map { ExportOverride(iso(it.day.toInt()), it.kind, it.reason) },
            episodes = q.selectAllEpisodes().executeAsList().map { ExportEpisode(it.id, it.kind, iso(it.start_day.toInt()), it.end_day?.let { e -> iso(e.toInt()) }) },
            tags = q.selectAllTags().executeAsList().filter { it.builtin == 0L }.map { ExportTag(it.id, it.name, it.symbol, it.archived != 0L) },
            medicines = q.selectAllMedicines().executeAsList().map { it.toMedicine().toExport() },
            prefs = settings.filterKeys { it in SettingKeys.USER_PREFS },
            security = if (includeSecurity) settings.filterKeys { it in SettingKeys.SECURITY } else null,
        )
    }

    /** Replace all personal data with [file]; security and device settings stay unless the file carries them (device restore). */
    suspend fun importReplace(file: ExportFile) = withContext(io) {
        db.transaction {
            q.deleteAllLogs(); q.deleteAllSymptoms(); q.deleteAllEmotions(); q.deleteAllPains(); q.deleteAllDayTags()
            q.deleteAllDayMedicines(); q.deleteAllMedicines()
            q.deleteAllOverrides(); q.deleteAllEpisodes(); q.deleteUserTags()
            SettingKeys.USER_PREFS.forEach { q.deleteSetting(it) }
            insertAll(file, onlyIfNewer = false)
            file.prefs.filterKeys { it in SettingKeys.USER_PREFS }.forEach { (k, v) -> q.upsertSetting(k, v) }
            file.security?.filterKeys { it in SettingKeys.SECURITY }?.forEach { (k, v) -> q.upsertSetting(k, v) }
        }
        changes++
    }

    /**
     * Merge [file] into the store: per day and per medicine the newer `updatedAt` wins; overrides/episodes/tags by key;
     * prefs only if absent.
     */
    suspend fun importMerge(file: ExportFile) = withContext(io) {
        db.transaction {
            insertAll(file, onlyIfNewer = true)
            val existing = q.selectAllSettings().executeAsList().map { it.key }.toSet()
            file.prefs.filterKeys { it in SettingKeys.USER_PREFS && it !in existing && it != SettingKeys.DOCTOR_QUESTIONS }
                .forEach { (k, v) -> q.upsertSetting(k, v) }
            // the appointment questions are a list: union by id, newer change wins
            file.prefs[SettingKeys.DOCTOR_QUESTIONS]?.let { theirs ->
                val mine = DoctorQuestions.parse(q.selectSetting(SettingKeys.DOCTOR_QUESTIONS).executeAsOneOrNull())
                val merged = DoctorQuestions.encode(DoctorQuestions.merge(mine, DoctorQuestions.parse(theirs), nowMillis()))
                if (merged == null) q.deleteSetting(SettingKeys.DOCTOR_QUESTIONS) else q.upsertSetting(SettingKeys.DOCTOR_QUESTIONS, merged)
            }
        }
        changes++
    }

    /** Incremented on every write (device snapshot trigger). */
    @kotlin.concurrent.Volatile var changes: Long = 0
        private set

    private fun insertAll(file: ExportFile, onlyIfNewer: Boolean) {
        val current = if (onlyIfNewer) q.selectAllLogs().executeAsList().associate { it.day.toInt() to it.updated_at } else emptyMap()
        for (e in file.logs) {
            val d = epoch(e.day)
            // a clock that ran far ahead elsewhere must not make that day win every later merge
            val now = nowMillis()
            val at = if (e.updatedAt > now + 86_400_000L) now else e.updatedAt
            val mine = current[d]
            if (mine != null && mine >= at) continue
            writeLog(d, e.toDayLog(), at)
        }
        for (o in file.overrides) q.upsertOverride(epoch(o.day).toLong(), OverrideKind.of(o.kind).key, o.reason)
        for (ep in file.episodes) q.upsertEpisode(ep.id, EpisodeKind.of(ep.kind).key, epoch(ep.start).toLong(), ep.end?.let { epoch(it).toLong() })
        for (t in file.tags) q.upsertTag(t.id, t.name, t.symbol, if (t.archived) 1 else 0)
        for (em in file.medicines) {
            val m = em.toMedicine()
            val now = nowMillis()
            val at = if (m.updatedAt > now + 86_400_000L) now else m.updatedAt
            val mine = if (onlyIfNewer) q.selectMedicineUpdatedAt(m.id).executeAsOneOrNull() else null
            if (mine != null && mine >= at) continue
            upsertMedicine(m.copy(updatedAt = at))
        }
    }

    private fun upsertMedicine(m: Medicine) = q.upsertMedicine(
        m.id, m.name.trim(), m.type, if (m.regular) 1 else 0, m.start?.toLong(), m.end?.toLong(), if (m.archived) 1 else 0, m.updatedAt,
    )

    private fun com.nordinary.cyclus.store.db.Medicine.toMedicine() = Medicine(
        id = id, name = name, type = type, regular = regular != 0L, start = start_day?.toInt(), end = end_day?.toInt(),
        archived = archived != 0L, updatedAt = updated_at,
    )

    private fun Medicine.toExport() = ExportMedicine(id, name, type, regular, start?.let { iso(it) }, end?.let { iso(it) }, archived, updatedAt)

    private fun ExportMedicine.toMedicine() = Medicine(
        id = id, name = name, type = type, regular = regular, start = start?.let { epoch(it) }, end = end?.let { epoch(it) },
        archived = archived, updatedAt = updatedAt,
    )

    private fun iso(day: Day) = kotlinx.datetime.LocalDate.fromEpochDays(day).toString()
    private fun epoch(iso: String): Day = kotlinx.datetime.LocalDate.parse(iso).toEpochDays().toInt()

    private fun eraseAllInTransaction() {
        q.deleteAllLogs(); q.deleteAllSymptoms(); q.deleteAllEmotions(); q.deleteAllPains(); q.deleteAllDayTags()
        q.deleteAllDayMedicines(); q.deleteAllMedicines()
        q.deleteAllOverrides(); q.deleteAllEpisodes(); q.deleteUserTags(); q.deleteAllSettings()
        q.deleteAllSamples(); q.deleteAllLinks()
    }

    private fun writeLog(day: Day, log: DayLog, updatedAt: Long = nowMillis()) {
        val d = day.toLong()
        q.deleteSymptoms(d); q.deleteEmotions(d); q.deletePains(d); q.deleteDayTags(d); q.deleteDayMedicines(d)
        if (log.isEmpty) { q.deleteLog(d); return }
        q.upsertLog(
            day = d, flow = log.flow?.key,
            mood = log.mood?.toLong(), energy = log.energy?.toLong(), sleep = log.sleep?.toLong(), libido = log.libido?.toLong(),
            mucus = log.mucus?.key, lh = log.lh?.key, bbt = log.bbt,
            sex = if (log.sex) 1 else 0, sex_protected = log.sexProtected?.let { if (it) 1L else 0L },
            note = log.note, nothing_else = if (log.nothingElse) 1 else 0, updated_at = updatedAt,
        )
        for (s in log.symptoms) q.insertSymptom(d, s, log.symptomSeverity[s]?.toLong())
        for (e in log.emotions) q.insertEmotion(d, e)
        for ((r, v) in log.pain) q.insertPain(d, r, v.toLong())
        for (t in log.tags) q.insertDayTag(d, t)
        for ((m, n) in log.medicines) q.insertDayMedicine(d, m, n.toLong())
    }

    private fun readLog(day: Day): DayLog? {
        val d = day.toLong()
        val r = q.selectLog(d).executeAsOneOrNull() ?: return null
        return toDayLog(r, q.selectSymptomsOf(d).executeAsList(), q.selectEmotionsOf(d).executeAsList(),
            q.selectPainsOf(d).executeAsList(), q.selectDayTagsOf(d).executeAsList(),
            q.selectDayMedicinesOf(d).executeAsList().associate { it.medicine_id to it.doses.toInt() })
    }

    private fun toDayLog(
        r: Day_log,
        sym: List<Day_symptom>,
        emotions: List<String>,
        pains: List<Day_pain>,
        tags: List<String>,
        medicines: Map<String, Int>,
    ) = DayLog(
        flow = r.flow?.let { LogFlow.of(it) },
        symptoms = sym.map { it.symptom }.toSet(),
        symptomSeverity = sym.mapNotNull { s -> s.severity?.let { s.symptom to it.toInt() } }.toMap(),
        pain = pains.associate { it.region to it.score.toInt() },
        emotions = emotions.toSet(),
        tags = tags.toSet(),
        medicines = medicines,
        mood = r.mood?.toInt(), energy = r.energy?.toInt(), sleep = r.sleep?.toInt(), libido = r.libido?.toInt(),
        mucus = r.mucus?.let { Mucus.of(it) }, lh = r.lh?.let { LhResult.of(it) }, bbt = r.bbt,
        sex = r.sex != 0L, sexProtected = r.sex_protected?.let { it != 0L },
        note = r.note, nothingElse = r.nothing_else != 0L,
    )

    private fun readAllLogs(): Map<Day, DayLog> {
        val symptoms = q.selectAllSymptoms().executeAsList().groupBy { it.day.toInt() }
        val emotions = q.selectAllEmotions().executeAsList().groupBy({ it.day.toInt() }, { it.emotion })
        val pains = q.selectAllPains().executeAsList().groupBy { it.day.toInt() }
        val tags = q.selectAllDayTags().executeAsList().groupBy({ it.day.toInt() }, { it.tag_id })
        val medicines = q.selectAllDayMedicines().executeAsList().groupBy { it.day.toInt() }
        return q.selectAllLogs().executeAsList().associate { r ->
            val d = r.day.toInt()
            d to toDayLog(r, symptoms[d].orEmpty(), emotions[d].orEmpty(), pains[d].orEmpty(), tags[d].orEmpty(),
                medicines[d].orEmpty().associate { it.medicine_id to it.doses.toInt() })
        }
    }
}

internal fun DayLog.toExport(day: Day, updatedAt: Long) = ExportLog(
    day = kotlinx.datetime.LocalDate.fromEpochDays(day).toString(), flow = flow?.key,
    symptoms = symptoms.toList(), symptomSeverity = symptomSeverity, pain = pain, emotions = emotions.toList(), tags = tags.toList(),
    medicines = medicines, mood = mood, energy = energy, sleep = sleep, libido = libido, mucus = mucus?.key, lh = lh?.key, bbt = bbt,
    sex = sex, sexProtected = sexProtected, note = note, nothingElse = nothingElse, updatedAt = updatedAt,
)

internal fun ExportLog.toDayLog() = DayLog(
    flow = flow?.let { LogFlow.of(it) }, symptoms = symptoms.toSet(), symptomSeverity = symptomSeverity, pain = pain,
    emotions = emotions.toSet(), tags = tags.toSet(), medicines = medicines, mood = mood, energy = energy, sleep = sleep, libido = libido,
    mucus = mucus?.let { Mucus.of(it) }, lh = lh?.let { LhResult.of(it) }, bbt = bbt, sex = sex, sexProtected = sexProtected,
    note = note, nothingElse = nothingElse,
)
