package com.nordinary.cyclus.insights

import com.nordinary.cyclus.core.Day
import com.nordinary.cyclus.core.DayLog
import com.nordinary.cyclus.core.Medicine

/** Days a medicine was taken in one cycle, with doses (as needed) or missed days (regular). Counts only. */
data class MedicineCount(val start: Day, val days: Int, val doses: Int, val missed: Int)

/** One medicine on the Insights card: this cycle's count and, for as-needed ones, the range over earlier cycles. */
data class MedicineInsight(
    val medicine: Medicine,
    val thisCycle: MedicineCount,
    /** Lowest and highest number of days over up to [MedicineStats.EARLIER] earlier cycles; null below 2 cycles. */
    val earlier: IntRange?,
)

/** Medicine counts per cycle. Medicines never feed the pattern engine: they are usually taken because of a symptom. */
object MedicineStats {
    const val EARLIER = 6

    /** [m] on the days [from] until [until] (exclusive), never past [today]. */
    fun count(m: Medicine, from: Day, until: Day, today: Day, log: (Day) -> DayLog?): MedicineCount {
        var days = 0; var doses = 0; var missed = 0
        for (d in from until minOf(until, today + 1)) {
            val l = log(d)
            if (m.takenOn(d, l)) { days++; doses += if (m.regular) 1 else l?.medicines?.get(m.id) ?: 0 }
            if (m.missedOn(d, l)) missed++
        }
        return MedicineCount(from, days, doses, missed)
    }

    /**
     * The Insights card: as-needed medicines taken in the current or the last [EARLIER] cycles, and regular medicines
     * that ran in the current cycle. [starts]: period starts, the last one opens the current cycle.
     */
    fun insights(medicines: List<Medicine>, starts: List<Day>, today: Day, log: (Day) -> DayLog?): List<MedicineInsight> {
        val current = starts.lastOrNull() ?: return emptyList()
        val earlierCycles = starts.zipWithNext().takeLast(EARLIER)
        return medicines.mapNotNull { m ->
            val now = count(m, current, today + 1, today, log)
            if (m.regular) {
                if ((m.start ?: Int.MAX_VALUE) > today || (m.end != null && m.end < current)) return@mapNotNull null
                return@mapNotNull MedicineInsight(m, now, null)
            }
            val first = (current downTo starts.first()).lastOrNull { m.takenOn(it, log(it)) }
            val past = earlierCycles.filter { (_, e) -> first != null && e > first }.map { (s, e) -> count(m, s, e, today, log).days }
            if (now.days == 0 && past.all { it == 0 }) return@mapNotNull null
            MedicineInsight(m, now, if (past.size >= 2) past.min()..past.max() else null)
        }
    }

    /** Names of the regular medicines that ran on any day from [start] to [end]. */
    fun regularIn(medicines: List<Medicine>, start: Day, end: Day): List<String> =
        medicines.filter { m -> m.regular && m.start != null && m.start <= end && (m.end == null || m.end >= start) }.map { it.name }
}
