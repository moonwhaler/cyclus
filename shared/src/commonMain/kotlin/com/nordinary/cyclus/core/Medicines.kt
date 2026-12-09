package com.nordinary.cyclus.core

/** What a medicine is for, from a fixed list so it can be translated; the name stays the person's own. */
enum class MedicineType(val key: String) {
    PAIN("pain"), HORMONES("hormones"), FERTILITY("fertility"), THYROID("thyroid"), MOOD("mood"),
    SUPPLEMENT("supplement"), ANTIHISTAMINE("antihistamine"), ANTIBIOTIC("antibiotic"), OTHER("other");

    /** Left out of the Doctor Visit Pack unless the person ticks it. */
    val privateByDefault: Boolean get() = this == MOOD

    companion object {
        /** Unknown keys (from a newer app) read as [OTHER]; the stored value is kept as it is. */
        fun of(key: String?): MedicineType = entries.firstOrNull { it.key == key } ?: OTHER
    }
}

/**
 * One of the person's medicines (spec §11.3). As needed: ticked on the days it is taken ([DayLog.medicines] holds the
 * doses). Regular: taken every day from [start] to [end] (open = ongoing); a 0 in [DayLog.medicines] marks a missed day.
 * Medicines never change predictions.
 */
data class Medicine(
    val id: String,
    val name: String,
    /** Stored type key; [kind] reads it. */
    val type: String? = null,
    val regular: Boolean = false,
    val start: Day? = null,
    val end: Day? = null,
    val archived: Boolean = false,
    val updatedAt: Long = 0,
) {
    val kind: MedicineType get() = MedicineType.of(type)

    /** Regular medicine running on [day]. */
    fun isActiveOn(day: Day): Boolean = regular && start != null && start <= day && (end == null || day <= end)

    /** Taken on [day] according to that day's log. */
    fun takenOn(day: Day, log: DayLog?): Boolean {
        val doses = log?.medicines?.get(id)
        return if (regular) isActiveOn(day) && doses != 0 else (doses ?: 0) >= 1
    }

    /** Regular medicine marked as missed on [day]. */
    fun missedOn(day: Day, log: DayLog?): Boolean = isActiveOn(day) && log?.medicines?.get(id) == 0

    /** Offered for new entries on [today]: not archived and, if regular, not ended before [today]. */
    fun isLoggable(today: Day): Boolean = !archived && (!regular || end == null || end >= today)

    /**
     * A tap on its chip for [day]: as needed ticks one dose or clears the entry; regular marks a running day as missed
     * or clears the mark (back to taken).
     */
    fun tap(day: Day, log: DayLog): DayLog = log.copy(
        medicines = if (id in log.medicines || (regular && !isActiveOn(day))) log.medicines - id
        else log.medicines + (id to if (regular) 0 else 1),
    )

    companion object {
        const val MAX_NAME = 60
        const val MAX_DOSES = 20
    }
}

object Medicines {
    /** Medicines that can be quick picks: as needed and loggable on [today]. */
    fun pickable(all: List<Medicine>, today: Day): List<Medicine> = all.filter { !it.regular && it.isLoggable(today) }

    /**
     * Medicines shown for [day] in the Log sheet: the loggable as-needed ones, regular ones running that day, and any
     * medicine that already has an entry that day (so it can be changed even after archiving or ending).
     */
    fun forDay(all: List<Medicine>, day: Day, today: Day, log: DayLog?): List<Medicine> = all.filter { m ->
        log?.medicines?.containsKey(m.id) == true || (if (m.regular) m.isActiveOn(day) else m.isLoggable(today))
    }
}
