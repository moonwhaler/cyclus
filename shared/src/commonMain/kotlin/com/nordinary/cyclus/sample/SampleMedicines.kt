package com.nordinary.cyclus.sample

import com.nordinary.cyclus.core.Day
import com.nordinary.cyclus.core.DayLog
import com.nordinary.cyclus.core.Medicine
import com.nordinary.cyclus.core.MedicineType
import com.nordinary.cyclus.core.Rng

/**
 * Demo medicines on top of [SampleScenarios] (its logs stay as generated, so they keep matching the prototype):
 * a painkiller on most first and second period days, and a regular thyroid tablet with one missed day.
 */
object SampleMedicines {
    const val PAIN = "demo-ibuprofen"
    const val THYROID = "demo-levothyroxine"

    fun apply(sample: SampleData, today: Day): Pair<List<Medicine>, Map<Day, DayLog>> {
        if (sample.logs.isEmpty()) return emptyList<Medicine>() to sample.logs
        val medicines = listOf(
            Medicine(PAIN, "Ibuprofen 400", MedicineType.PAIN.key),
            Medicine(THYROID, "Levothyroxine 50 µg", MedicineType.THYROID.key, regular = true, start = today - 200),
        )
        val rng = Rng(7)
        val logs = sample.logs.toMutableMap()
        val firstDays = logs.keys.sorted().filter { d -> logs[d]?.isBleed == true && logs[d - 1]?.isBleed != true }
        for (start in firstDays) for (d in start..start + 1) {
            if (rng.next() < 0.6) {
                val doses = 1 + (rng.next() * 3).toInt()
                logs[d] = (logs[d] ?: DayLog.EMPTY).let { it.copy(medicines = it.medicines + (PAIN to doses)) }
            }
        }
        val missed = today - 12
        logs[missed] = (logs[missed] ?: DayLog.EMPTY).let { it.copy(medicines = it.medicines + (THYROID to 0)) }
        return medicines to logs
    }
}
