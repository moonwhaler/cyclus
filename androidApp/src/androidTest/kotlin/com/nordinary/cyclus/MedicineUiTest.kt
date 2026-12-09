package com.nordinary.cyclus

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performSemanticsAction
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.nordinary.cyclus.core.DayLog
import com.nordinary.cyclus.core.Medicine
import com.nordinary.cyclus.core.MedicineType
import com.nordinary.cyclus.engine.Mode
import com.nordinary.cyclus.i18n.Fmt
import com.nordinary.cyclus.i18n.rememberFmt
import com.nordinary.cyclus.ui.log.LogSheet
import com.nordinary.cyclus.ui.theme.CyclusTheme
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import java.time.LocalDate

/** Log sheet medicines (spec §7.3): tap ticks one dose, long press sets the doses, unticking a regular one marks it missed. */
@RunWith(AndroidJUnit4::class)
class MedicineUiTest {
    @get:Rule val rule = createComposeRule()
    private val today = LocalDate.now().toEpochDay().toInt()
    private val pain = Medicine("p", "Ibuprofen 400", MedicineType.PAIN.key)
    private val thyroid = Medicine("t", "Levothyroxine 50", MedicineType.THYROID.key, regular = true, start = today - 10)
    private val res = InstrumentationRegistry.getInstrumentation().targetContext.resources

    @Test fun tickDosesAndMissed() {
        var fmt: Fmt? = null
        var log by mutableStateOf(DayLog.EMPTY)
        rule.setContent {
            CyclusTheme {
                fmt = rememberFmt()
                LogSheet(
                    day = today, today = today, log = log, mode = Mode.TRACK, suggestions = emptyList(), fmt = fmt!!,
                    onDayChange = {}, onUpdate = { t -> log = t(log) }, medicines = listOf(pain, thyroid),
                    onDone = {}, onDismiss = {},
                )
            }
        }
        val daily = "Levothyroxine 50 · ${res.getString(R.string.med_daily)}"
        // the section is open by itself: a regular medicine runs today
        rule.onNodeWithText("Ibuprofen 400").performScrollTo().performClick()
        rule.runOnIdle { check(log.medicines == mapOf("p" to 1)) { log.medicines } }
        rule.onNodeWithText("Ibuprofen 400").performClick()
        rule.runOnIdle { check(log.medicines.isEmpty()) { log.medicines } }

        rule.onNodeWithText("Ibuprofen 400").performSemanticsAction(SemanticsActions.OnLongClick)
        rule.onNodeWithText(res.getString(R.string.med_doses_title)).assertExists()
        repeat(2) { rule.onNodeWithContentDescription(fmt!!.s("higher")).performClick() }
        rule.onNodeWithText(res.getString(R.string.med_save)).performClick()
        rule.runOnIdle { check(log.medicines == mapOf("p" to 3)) { log.medicines } }
        rule.onNodeWithText("Ibuprofen 400 ×3").assertExists()

        rule.onNodeWithText(daily).performScrollTo().performClick()
        rule.runOnIdle { check(log.medicines["t"] == 0) { log.medicines } }
        rule.onNodeWithText(daily).performClick()
        rule.runOnIdle { check("t" !in log.medicines) { log.medicines } }
    }
}
