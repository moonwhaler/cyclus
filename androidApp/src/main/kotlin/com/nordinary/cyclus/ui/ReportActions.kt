package com.nordinary.cyclus.ui

import com.nordinary.cyclus.backup.SettingKeys
import com.nordinary.cyclus.R
import com.nordinary.cyclus.presenter.ReportOptions
import com.nordinary.cyclus.presenter.ReportPresenter
import com.nordinary.cyclus.report.ReportFiles
import com.nordinary.cyclus.report.ReportPdf
import java.io.File
import java.time.LocalDate
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.withContext

/**
 * Doctor Visit Pack builder. Its state lives in memory only (not saved state). The questions text starts from the
 * person's open „Fragen für die Ärztin“ (stored encrypted, see DoctorQuestions); what is typed here is not stored.
 */
class ReportActions internal constructor(private val c: VmContext, private val model: () -> AppModel?) {
    private val repo = c.repo
    private val app = c.app


    /** Builder state lives here only (not saved state): edits to the questions text are never stored. */
    val options = MutableStateFlow<ReportOptions?>(null)
    val file = MutableStateFlow<File?>(null)
    val working = MutableStateFlow(false)
    /** PDF language: the single source for the toggle and the renderer. */
    val locale = MutableStateFlow(java.util.Locale.ENGLISH)

    fun start(defaultQuestions: String, uiLocale: java.util.Locale) {
        if (options.value == null) {
            // the open appointment questions, one per line; the sample question only when there are none
            val open = model()?.doctorQuestions?.let { com.nordinary.cyclus.presenter.DoctorQuestions.open(it) }.orEmpty()
            options.value = ReportOptions(
                questions = if (open.isEmpty()) defaultQuestions else open.joinToString("\n") { "– ${it.text}" },
                excludedMedicines = model()?.medicines.orEmpty().filter { it.kind.privateByDefault }.map { it.id }.toSet(),
            )
            locale.value = com.nordinary.cyclus.i18n.AppLanguages.pdfDefault(uiLocale)
            // the name is remembered on this device only (encrypted DB, never exported)
            c.launch {
                repo.setting(SettingKeys.REPORT_NAME)?.let { n -> update { if (it.name.isEmpty()) it.copy(name = n) else it } }
            }
        }
    }

    fun update(change: (ReportOptions) -> ReportOptions) {
        options.value = options.value?.let(change)
    }

    /** Builds the PDF (same file is previewed and shared). */
    fun build(regionLocale: java.util.Locale) {
        options.value?.name?.trim()?.let { n -> c.launch { repo.setSetting(SettingKeys.REPORT_NAME, n.ifEmpty { null }) } }
        val m = model() ?: return
        val opts = options.value ?: return
        val locale = locale.value
        working.value = true
        c.launch {
            try {
                val pdf = withContext(Dispatchers.Default) {
                    val r = ReportPresenter.build(m.snapshot, opts, m.muted, m.episodes, m.medicines) ?: return@withContext null
                    val bytes = ReportPdf.render(app, r, locale, ReportPdf.paperFor(regionLocale))
                    // the file name in the PDF's language (not the app's), ASCII only for share targets
                    val name = ReportPdf.localized(app, locale).getString(R.string.tx_pdfName) + "-" + LocalDate.now() + ".pdf"
                    ReportFiles.write(app, name, bytes)
                }
                file.value = pdf
            } catch (e: Exception) {
                c.msg(R.string.export_failed)
            } finally {
                working.value = false
            }
        }
    }

    fun close() { file.value = null; options.value = null; ReportFiles.clear(app) }
}
