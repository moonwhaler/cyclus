package com.nordinary.cyclus

import app.cash.sqldelight.driver.jdbc.sqlite.JdbcSqliteDriver
import com.nordinary.cyclus.backup.ExportFile
import com.nordinary.cyclus.backup.SettingKeys
import com.nordinary.cyclus.engine.CycleData
import com.nordinary.cyclus.engine.CycleSnapshot
import com.nordinary.cyclus.core.DayLog
import com.nordinary.cyclus.core.Flow
import com.nordinary.cyclus.core.Medicine
import com.nordinary.cyclus.core.MedicineType
import com.nordinary.cyclus.core.Medicines
import com.nordinary.cyclus.insights.MedicineStats
import com.nordinary.cyclus.presenter.CalendarPresenter
import com.nordinary.cyclus.presenter.DayEntry
import com.nordinary.cyclus.presenter.LogGroup
import com.nordinary.cyclus.presenter.MedicineEntry
import com.nordinary.cyclus.presenter.QuickPicks
import com.nordinary.cyclus.presenter.ReportOptions
import com.nordinary.cyclus.presenter.ReportPresenter
import com.nordinary.cyclus.presenter.ReportSection
import com.nordinary.cyclus.sample.SampleMedicines
import com.nordinary.cyclus.sample.SampleScenario
import com.nordinary.cyclus.sample.SampleScenarios
import com.nordinary.cyclus.store.CyclusRepository
import com.nordinary.cyclus.store.db.CyclusDatabase
import java.io.File
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.datetime.LocalDate
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class MedicinesTest {
    private val today = LocalDate(2026, 11, 22).toEpochDays().toInt()
    private val pain = Medicine("p", "Ibuprofen 400", MedicineType.PAIN.key)
    private val thyroid = Medicine("t", "Levothyroxine 50", MedicineType.THYROID.key, regular = true, start = today - 30)

    private fun repo(now: Long = 1_000L): CyclusRepository {
        val driver = JdbcSqliteDriver(JdbcSqliteDriver.IN_MEMORY)
        CyclusDatabase.Schema.create(driver)
        return CyclusRepository(CyclusDatabase(driver), Dispatchers.Unconfined) { now }
    }

    @Test fun takenRules() {
        val log = DayLog(medicines = mapOf("p" to 2, "t" to 0))
        assertTrue(pain.takenOn(today, log))
        assertFalse(pain.takenOn(today, DayLog()))
        assertFalse(pain.takenOn(today, DayLog(medicines = mapOf("p" to 0))))
        // regular: taken every running day unless marked 0
        assertTrue(thyroid.takenOn(today, null))
        assertFalse(thyroid.takenOn(today, log))
        assertTrue(thyroid.missedOn(today, log))
        assertFalse(thyroid.takenOn(today - 31, null))
        val ended = thyroid.copy(end = today - 1)
        assertFalse(ended.isActiveOn(today))
        assertFalse(ended.isLoggable(today))
        assertTrue(ended.isLoggable(today - 1))
        assertFalse(pain.copy(archived = true).isLoggable(today))
        assertEquals(MedicineType.OTHER, Medicine("x", "X", "from-a-newer-app").kind)
    }

    @Test fun tapTicksOrMarksMissed() {
        val once = pain.tap(today, DayLog())
        assertEquals(mapOf("p" to 1), once.medicines)
        assertEquals(DayLog(), pain.tap(today, DayLog(medicines = mapOf("p" to 3))))
        val missed = thyroid.tap(today, DayLog())
        assertEquals(mapOf("t" to 0), missed.medicines)
        assertEquals(DayLog(), thyroid.tap(today, missed))
        assertEquals(DayLog(), thyroid.tap(today - 40, DayLog()))
        assertEquals(listOf(pain), Medicines.pickable(listOf(pain, thyroid, pain.copy(id = "a", archived = true)), today))
    }

    @Test fun logSheetShowsLoggableRunningAndAlreadyEntered() {
        val archived = pain.copy(id = "a", archived = true)
        val all = listOf(pain, thyroid, archived)
        assertEquals(listOf(pain, thyroid), Medicines.forDay(all, today, today, null))
        // before the regular one started: not shown; an archived one with an entry that day: shown
        assertEquals(listOf(pain, archived), Medicines.forDay(all, today - 40, today, DayLog(medicines = mapOf("a" to 1))))
        assertTrue(LogGroup.MEDICINE.has(DayLog(medicines = mapOf("p" to 1))))
        assertFalse(DayLog(medicines = mapOf("p" to 1)).isEmpty)
    }

    @Test fun repositoryStoresMedicinesAndEntries(): Unit = runBlocking {
        val r = repo()
        r.saveMedicine(pain); r.saveMedicine(thyroid)
        r.saveLog(today, DayLog(flow = Flow.LIGHT, medicines = mapOf("p" to 3, "t" to 0)))
        assertEquals(listOf(pain.copy(updatedAt = 1_000), thyroid.copy(updatedAt = 1_000)), r.observeMedicines().first())
        assertEquals(mapOf("p" to 3, "t" to 0), r.log(today)?.medicines)
        // export → replace import carries both
        val file = ExportFile.decode(r.exportAll("t", "test", false).encode())
        val b = repo()
        b.importReplace(file)
        assertEquals(r.observeMedicines().first(), b.observeMedicines().first())
        assertEquals(r.observeLogs().first(), b.observeLogs().first())
        b.eraseAll()
        assertTrue(b.observeMedicines().first().isEmpty())
    }

    @Test fun mergeKeepsTheNewerMedicine(): Unit = runBlocking {
        val old = repo(now = 100); val newer = repo(now = 200)
        old.saveMedicine(pain)
        newer.saveMedicine(pain.copy(name = "Ibuprofen 600"))
        newer.saveMedicine(thyroid)
        old.importMerge(newer.exportAll("t", "x", false))
        assertEquals(listOf("Ibuprofen 600", "Levothyroxine 50"), old.observeMedicines().first().map { it.name })
        newer.importMerge(repo(now = 50).apply { saveMedicine(pain.copy(name = "Old")) }.exportAll("t", "x", false))
        assertEquals("Ibuprofen 600", newer.observeMedicines().first().first { it.id == "p" }.name)
    }

    @Test fun deleteRemovesEntriesAndEmptyDays(): Unit = runBlocking {
        val r = repo()
        r.saveMedicine(pain); r.saveMedicine(thyroid)
        r.saveLog(today, DayLog(medicines = mapOf("p" to 1)))
        r.saveLog(today - 1, DayLog(mood = 3, medicines = mapOf("p" to 2, "t" to 0)))
        assertEquals(setOf(today, today - 1), r.medicineDays("p").toSet())
        r.deleteMedicine("p")
        assertNull(r.log(today))
        assertEquals(DayLog(mood = 3, medicines = mapOf("t" to 0)), r.log(today - 1))
        assertEquals(listOf("t"), r.observeMedicines().first().map { it.id })
    }

    @Test fun v2DatabaseMigratesWithDataIntact() {
        val v2 = File("src/commonMain/sqldelight/databases/2.db")
        val copy = File.createTempFile("cyclus-v2", ".db").also { v2.copyTo(it, overwrite = true) }
        val driver = JdbcSqliteDriver("jdbc:sqlite:${copy.absolutePath}")
        driver.execute(null, "INSERT INTO day_log (day, flow, updated_at) VALUES ($today, 'heavy', 1)", 0)
        CyclusDatabase.Schema.migrate(driver, 2, CyclusDatabase.Schema.version)
        val db = CyclusDatabase(driver)
        assertEquals("heavy", db.cyclusQueries.selectAllLogs().executeAsList().single().flow)
        db.cyclusQueries.upsertMedicine("p", "Ibuprofen", "pain", 0, null, null, 0, 1)
        db.cyclusQueries.insertDayMedicine(today.toLong(), "p", 2)
        assertEquals(1, db.cyclusQueries.selectAllDayMedicines().executeAsList().size)
        driver.close(); copy.delete()
    }

    @Test fun quickPicksKeepOnlyPickableMedicines() {
        val settings = mapOf(SettingKeys.QUICK_PICKS to "Cramps,med:p,med:gone")
        assertEquals(listOf("Cramps", "med:p"), QuickPicks.from(settings, setOf("p")))
        assertEquals(listOf("Cramps"), QuickPicks.from(settings))
        assertEquals(QuickPicks.Kind.MEDICINE, QuickPicks.kind(QuickPicks.medicineKey("p")))
        assertEquals("p", QuickPicks.medicineId("med:p"))
        assertEquals("Cramps,med:p", QuickPicks.value(listOf("Cramps", "med:p", "med:x"), setOf("p")))
    }

    private fun snap(logs: Map<Int, DayLog>) = CycleSnapshot.compute(CycleData(logs, emptyMap(), today))

    @Test fun daySheetListsMedicines() {
        val sample = SampleScenarios.generate(SampleScenario.DAY12, today)
        val logs = sample.logs + (today - 1 to DayLog(medicines = mapOf("p" to 2, "t" to 0)))
        val s = snap(logs)
        val entry = CalendarPresenter.daySheet(s, today - 1, logs[today - 1], listOf(pain, thyroid)).entries.filterIsInstance<DayEntry.Medicines>().single()
        assertEquals(listOf(MedicineEntry("Ibuprofen 400", 2), MedicineEntry("Levothyroxine 50", null, missed = true)), entry.items)
        // a regular medicine shows on its running days, not on future ones
        assertEquals(listOf(MedicineEntry("Levothyroxine 50", null)), CalendarPresenter.daySheet(s, today - 2, null, listOf(thyroid))
            .entries.filterIsInstance<DayEntry.Medicines>().single().items)
        assertTrue(CalendarPresenter.daySheet(s, today + 2, null, listOf(thyroid)).entries.none { it is DayEntry.Medicines })
    }

    @Test fun statsCountDaysAndDosesPerCycle() {
        val sample = SampleScenarios.generate(SampleScenario.DAY12, today)
        val (meds, logs) = SampleMedicines.apply(sample, today)
        val s = snap(logs)
        val insights = MedicineStats.insights(meds, s.starts, today) { logs[it] }
        val ibu = insights.single { it.medicine.id == SampleMedicines.PAIN }
        val last = s.starts.last()
        val expected = (last..today).count { (logs[it]?.medicines?.get(SampleMedicines.PAIN) ?: 0) >= 1 }
        assertEquals(expected, ibu.thisCycle.days)
        val earlier = assertNotNull(ibu.earlier)
        assertTrue(earlier.first in 0..2 && earlier.last in 0..2)
        val thy = insights.single { it.medicine.id == SampleMedicines.THYROID }
        assertEquals(today - last + 1 - thy.thisCycle.missed, thy.thisCycle.days)
        assertEquals(1, MedicineStats.count(meds[1], today - 12, today - 11, today) { logs[it] }.missed)
    }

    @Test fun reportListsMedicinesWithExclusions() {
        val sample = SampleScenarios.generate(SampleScenario.DAY12, today)
        val (meds, logs) = SampleMedicines.apply(sample, today)
        val s = snap(logs)
        assertTrue(ReportSection.MEDS in ReportOptions().include)
        val r = assertNotNull(ReportPresenter.build(s, ReportOptions(cycles = 6), emptySet(), emptyList(), meds))
        assertEquals(listOf("Levothyroxine 50 µg", "Ibuprofen 400"), r.medicines.map { it.name })
        assertEquals(1, r.medicines.first().missed)
        assertEquals(r.cyclesUsed, r.medicines.last().cycles.size)
        val without = ReportPresenter.build(s, ReportOptions(cycles = 6, excludedMedicines = setOf(SampleMedicines.PAIN)), emptySet(), emptyList(), meds)!!
        assertEquals(listOf("Levothyroxine 50 µg"), without.medicines.map { it.name })
        val off = ReportPresenter.build(s, ReportOptions(cycles = 6, include = ReportOptions().include - ReportSection.MEDS), emptySet(), emptyList(), meds)!!
        assertTrue(off.medicines.isEmpty())
        assertTrue(MedicineType.MOOD.privateByDefault && !MedicineType.PAIN.privateByDefault)
    }
}
