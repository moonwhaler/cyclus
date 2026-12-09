package com.nordinary.cyclus.ui.insights

import android.graphics.Paint
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.nordinary.cyclus.R
import com.nordinary.cyclus.i18n.Fmt
import com.nordinary.cyclus.insights.Area
import com.nordinary.cyclus.insights.Pattern
import com.nordinary.cyclus.insights.PatternStatus
import com.nordinary.cyclus.presenter.CycleBar
import com.nordinary.cyclus.presenter.HeatMap
import com.nordinary.cyclus.presenter.InsightsUiState
import com.nordinary.cyclus.presenter.PatternSection
import com.nordinary.cyclus.presenter.TemperatureChart
import com.nordinary.cyclus.ui.common.CappedFontScale
import com.nordinary.cyclus.ui.common.Badge
import com.nordinary.cyclus.ui.common.CyclusCard
import com.nordinary.cyclus.insights.MedicineInsight
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import com.nordinary.cyclus.ui.common.dashedBorder
import com.nordinary.cyclus.ui.theme.Cyclus
import com.nordinary.cyclus.ui.theme.CyclusColors
import com.nordinary.cyclus.ui.theme.Nunito
import com.nordinary.cyclus.ui.theme.RobotoFlex

/** Einblicke tab (prototype `renderInsights`). */
@Composable
fun InsightsContent(
    state: InsightsUiState,
    fmt: Fmt,
    contentPadding: PaddingValues,
    onMethod: () -> Unit,
    onMute: (String) -> Unit,
    onReport: (() -> Unit)?,
    twoColumns: Boolean = false,
    onAllPatterns: () -> Unit = {},
) {
    val c = Cyclus.colors
    var sheetPattern by rememberSaveable { mutableStateOf<String?>(null) }
    var historyAll by rememberSaveable { mutableStateOf(false) }
    Column(
        Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(contentPadding).padding(horizontal = 16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        when (state) {
            InsightsUiState.Empty -> CyclusCard {
                Title(fmt.s("insEmptyT")); Body(fmt.s("insEmptyB"))
            }
            is InsightsUiState.Ready -> {
                val left: @Composable () -> Unit = {
                    // equal heights even when one label wraps (German: „Tage, dein typischer Zyklus“)
                    Row(Modifier.height(IntrinsicSize.Min), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        Stat("${state.typLo}–${state.typHi}", fmt.s("statCycle"), Modifier.weight(1f).fillMaxHeight())
                        Stat(state.periodTypical?.toString() ?: "–", fmt.s("statPeriod"), Modifier.weight(1f).fillMaxHeight())
                    }
                    CyclusCard {
                        // no tier badge here: the sentence below already says what the range is based on
                        Title(fmt.s("varyT", state.spread))
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(fmt.s("varyB", state.cyclesUsed) + " ", fontSize = 14.sp, color = c.ink2)
                        }
                        Text(
                            fmt.s("howWorks"), Modifier.clip(RoundedCornerShape(6.dp)).clickable(role = Role.Button, onClick = onMethod).padding(vertical = 4.dp),
                            fontSize = 14.sp, fontWeight = FontWeight.SemiBold, color = c.accent,
                        )
                    }
                    PatternSummaryCard(state.patterns, fmt, onOpen = { sheetPattern = it.id }, onAll = onAllPatterns)
                    if (state.medicines.isNotEmpty()) MedicinesCard(state.medicines, fmt)
                    CyclusCard(onClick = onReport) {
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) { Title(fmt.s("reportT")); if (onReport != null) Text("›", color = c.ink2, fontSize = 18.sp) }
                        Body(if (onReport != null) fmt.s("reportB") else androidx.compose.ui.res.stringResource(R.string.rep_unavailable))
                    }
                }
                val right: @Composable () -> Unit = {
                    CyclusCard {
                        Title(fmt.s("cycleLen"))
                        CycleLengthChart(state.bars, state.typLo, state.typHi, fmt)
                        Text(fmt.s("bandNote"), fontSize = 12.sp, color = c.ink2)
                    }
                    state.temperature?.let { t ->
                        CyclusCard {
                            Title(fmt.s("tempT"))
                            TemperatureChartView(t, fmt)
                            Text(
                                if (t.shiftCd != null && t.ovulationDay != null) fmt.s("tempShift", t.shiftCd!!, fmt.md(t.ovulationDay!!)) else fmt.s("tempNo"),
                                fontSize = 12.sp, color = c.ink2,
                            )
                        }
                    }
                    CyclusCard {
                        Title(fmt.s("heatT"))
                        Text(fmt.s("heatB"), fontSize = 12.sp, color = c.ink2, modifier = Modifier.padding(bottom = 6.dp))
                        Heat(state.heat, fmt)
                    }
                    SectionLabel(fmt.s("history"))
                    Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(c.surface)) {
                        val shown = if (historyAll) state.history else state.history.take(3)
                        shown.forEachIndexed { i, h ->
                            if (i > 0) HorizontalDivider(color = c.line)
                            Column(Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 12.dp)) {
                                Text(fmt.range(h.start, h.end), fontFamily = Nunito, fontWeight = FontWeight.Bold, color = c.ink, fontSize = 15.sp)
                                Text(fmt.s("histRow", h.length, h.periodLength), fontSize = 13.sp, color = c.ink2)
                                if (h.medicines.isNotEmpty()) Text(h.medicines.joinToString(", "), fontSize = 12.sp, color = c.ink2)
                            }
                        }
                        if (state.history.size > 3) {
                            HorizontalDivider(color = c.line)
                            Text(
                                androidx.compose.ui.res.stringResource(if (historyAll) R.string.hist_less else R.string.hist_all),
                                Modifier.fillMaxWidth().clickable(role = Role.Button) { historyAll = !historyAll }.padding(horizontal = 14.dp, vertical = 14.dp),
                                fontSize = 14.sp, fontWeight = FontWeight.SemiBold, color = c.accent,
                            )
                        }
                    }
                }
                // expanded width: two columns (summary + patterns | charts + history)
                if (twoColumns) Row(horizontalArrangement = Arrangement.spacedBy(16.dp), verticalAlignment = Alignment.Top) {
                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(12.dp)) { left() }
                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(12.dp)) { right() }
                } else { left(); right() }
                // the pattern tapped in the summary, looked up live (gone after „Ausblenden“)
                sheetPattern?.let { id ->
                    val p = state.patterns.found.firstOrNull { it.id == id }
                    if (p == null) sheetPattern = null
                    else PatternSheet(p, fmt, onMute = onMute, onDismiss = { sheetPattern = null })
                }
            }
        }
        Spacer(Modifier.height(96.dp))
    }
}

/** Counts per medicine: this cycle and, for as-needed ones, the range over earlier cycles. No links to symptoms. */
@Composable
private fun MedicinesCard(items: List<MedicineInsight>, fmt: Fmt) = CyclusCard {
    val c = Cyclus.colors
    Title(fmt.s("inc_meds"))
    for (i in items) Column(Modifier.padding(top = 6.dp)) {
        val m = i.medicine
        val start = m.start
        Text(m.name, fontSize = 14.sp, fontWeight = FontWeight.SemiBold, color = c.ink)
        val line = if (m.regular) listOfNotNull(
            start?.let { stringResource(R.string.med_since, fmt.full(it)) },
            if (i.thisCycle.missed > 0) pluralStringResource(R.plurals.med_missed_days, i.thisCycle.missed, i.thisCycle.missed) else null,
        ).joinToString(" · ")
        else stringResource(
            R.string.med_this_cycle,
            pluralStringResource(R.plurals.med_days, i.thisCycle.days, i.thisCycle.days) + " · " +
                pluralStringResource(R.plurals.med_doses, i.thisCycle.doses, i.thisCycle.doses),
        )
        Body(line)
        i.earlier?.let { e ->
            Body(stringResource(R.string.med_earlier, pluralStringResource(R.plurals.med_days_range, e.last, e.first, e.last)))
        }
    }
    Text(stringResource(R.string.med_insights_note), Modifier.padding(top = 6.dp), fontSize = 12.sp, color = c.ink2)
}

@Composable private fun Title(t: String) = Text(t, fontSize = 15.sp, fontWeight = FontWeight.SemiBold, color = Cyclus.colors.ink)
@Composable private fun Body(t: String) = Text(t, fontSize = 14.sp, color = Cyclus.colors.ink2)

@Composable
private fun SectionLabel(t: String) = Text(
    t.uppercase(), Modifier.padding(horizontal = 4.dp), fontSize = 12.sp, fontWeight = FontWeight.SemiBold, letterSpacing = 0.7.sp, color = Cyclus.colors.ink2,
)

@Composable
private fun Stat(value: String, label: String, modifier: Modifier) {
    val c = Cyclus.colors
    Column(modifier.clip(RoundedCornerShape(14.dp)).background(c.surface).padding(horizontal = 14.dp, vertical = 12.dp)) {
        Text(value, fontFamily = Nunito, fontWeight = FontWeight.ExtraBold, fontSize = 24.sp, color = c.ink)
        Text(label, fontSize = 12.sp, color = c.ink2)
    }
}

/** Cycle lengths (prototype SVG 320×150: bars, typical band, value labels, month labels). */
@Composable
private fun CycleLengthChart(bars: List<CycleBar>, typLo: Int, typHi: Int, fmt: Fmt) {
    val c = Cyclus.colors
    val density = LocalDensity.current
    val a11y = fmt.s("cycAria", bars.size, typLo, typHi, bars.minOf { it.length }, bars.maxOf { it.length })
    Canvas(Modifier.fillMaxWidth().aspectRatio(320f / 150f).clearAndSetSemantics { contentDescription = a11y }) {
        val u = size.width / 320f
        val l0 = 20f; val l1 = 36f; val x0 = 28f; val x1 = 312f; val y0 = 12f; val y1 = 128f
        fun sy(l: Float) = y1 - (l - l0) / (l1 - l0) * (y1 - y0)
        val text = Paint(Paint.ANTI_ALIAS_FLAG).apply { textSize = with(density) { 10.sp.toPx() }; color = c.ink2.toArgb() }
        drawRect(c.period.copy(alpha = .09f), Offset(x0 * u, sy(typHi.toFloat()) * u), Size((x1 - x0) * u, (sy(typLo.toFloat()) - sy(typHi.toFloat())) * u))
        for (l in listOf(20, 24, 28, 32, 36)) {
            drawLine(c.line, Offset(x0 * u, sy(l.toFloat()) * u), Offset(x1 * u, sy(l.toFloat()) * u), 1f * u)
            text.textAlign = Paint.Align.RIGHT
            drawContext.canvas.nativeCanvas.drawText("$l", (x0 - 6) * u, (sy(l.toFloat()) + 3) * u, text)
        }
        val bw = (x1 - x0) / bars.size
        bars.forEachIndexed { i, b ->
            val x = x0 + i * bw + bw * 0.22f; val w = bw * 0.56f
            val top = sy(b.length.toFloat())
            drawRoundRect(c.period.copy(alpha = if (b.latest) 1f else .6f), Offset(x * u, top * u), Size(w * u, (y1 - top) * u), CornerRadius(4f * u))
            text.textAlign = Paint.Align.CENTER
            text.color = c.ink.toArgb(); text.isFakeBoldText = true
            drawContext.canvas.nativeCanvas.drawText("${b.length}", (x + w / 2) * u, (top - 4) * u, text)
            text.color = c.ink2.toArgb(); text.isFakeBoldText = false
            drawContext.canvas.nativeCanvas.drawText(fmt.monthShort(b.start), (x + w / 2) * u, (150 - 8) * u, text)
        }
    }
}

/** BBT chart (prototype SVG 320×150: 36.1–36.9 °C, coverline, filled points after the shift). */
@Composable
internal fun TemperatureChartView(t: TemperatureChart, fmt: Fmt) {
    val c = Cyclus.colors
    val density = LocalDensity.current
    val a11y = fmt.s("tempT") + ". " + (if (t.shiftCd != null && t.ovulationDay != null) fmt.s("tempShift", t.shiftCd!!, fmt.md(t.ovulationDay!!)) else fmt.s("tempNo"))
    Canvas(Modifier.fillMaxWidth().aspectRatio(320f / 150f).clearAndSetSemantics { contentDescription = a11y }) {
        val u = size.width / 320f
        val tx0 = 34f; val tx1 = 312f; val ty0 = 14f; val ty1 = 128f; val t0 = 36.1f; val t1 = 36.9f; val n = t.maxCd
        fun sx(cd: Int) = tx0 + (cd - 1).toFloat() / (n - 1) * (tx1 - tx0)
        fun syT(v: Double) = (ty1 - (v.toFloat() - t0) / (t1 - t0) * (ty1 - ty0))
        val text = Paint(Paint.ANTI_ALIAS_FLAG).apply { textSize = with(density) { 10.sp.toPx() }; color = c.ink2.toArgb() }
        for (v in listOf(36.2, 36.4, 36.6, 36.8)) {
            drawLine(c.line, Offset(tx0 * u, syT(v) * u), Offset(tx1 * u, syT(v) * u), 1f * u)
            text.textAlign = Paint.Align.RIGHT
            drawContext.canvas.nativeCanvas.drawText(fmt.num(v, 1), (tx0 - 5) * u, (syT(v) + 3) * u, text)
        }
        t.cover?.let { cv ->
            drawLine(c.fertile, Offset(tx0 * u, syT(cv) * u), Offset(tx1 * u, syT(cv) * u), 1f * u, pathEffect = PathEffect.dashPathEffect(floatArrayOf(4f * u, 3f * u)))
            text.textAlign = Paint.Align.RIGHT; text.color = c.fertile.toArgb()
            drawContext.canvas.nativeCanvas.drawText(fmt.s("coverline"), tx1 * u, (syT(cv) - 4) * u, text)
            text.color = c.ink2.toArgb()
        }
        val path = Path()
        t.points.forEachIndexed { i, p -> val x = sx(p.cd) * u; val y = syT(p.celsius) * u; if (i == 0) path.moveTo(x, y) else path.lineTo(x, y) }
        drawPath(path, c.ink, style = Stroke(1.6f * u))
        for (p in t.points) {
            val o = Offset(sx(p.cd) * u, syT(p.celsius) * u)
            drawCircle(if (p.afterShift) c.fertile else c.surface, 3f * u, o)
            drawCircle(if (p.afterShift) c.fertile else c.ink, 3f * u, o, style = Stroke(1.5f * u))
        }
        text.textAlign = Paint.Align.CENTER
        for (cd in listOf(1, 7, 14, 21, 28).filter { it <= n }) {
            drawContext.canvas.nativeCanvas.drawText(fmt.s("cdAxis", cd), sx(cd) * u, (150 - 8) * u, text)
        }
    }
}

/** Symptom heatmap around the period start (prototype `.heat`). */
@Composable
private fun Heat(h: HeatMap, fmt: Fmt) = CappedFontScale {
    val c = Cyclus.colors
    Column(Modifier.clearAndSetSemantics { contentDescription = fmt.s("heatT") }, verticalArrangement = Arrangement.spacedBy(3.dp)) {
        Row(horizontalArrangement = Arrangement.spacedBy(3.dp)) {
            Spacer(Modifier.width(104.dp))
            for (r in h.rel) Text(
                when { r == 0 -> "P1"; r > 0 -> "+$r"; else -> "$r" }, Modifier.weight(1f),
                fontSize = 11.sp, color = c.ink2, textAlign = TextAlign.Center, fontFamily = RobotoFlex, maxLines = 1,
            )
        }
        h.symptoms.forEachIndexed { i, s ->
            Row(horizontalArrangement = Arrangement.spacedBy(3.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(fmt.item(s), Modifier.width(104.dp).padding(end = 4.dp), fontSize = 11.sp, color = c.ink, maxLines = 1, overflow = TextOverflow.Ellipsis)
                for (x in h.rates[i]) Box(Modifier.weight(1f).height(20.dp).clip(RoundedCornerShape(4.dp)).background(c.period.copy(alpha = (0.06 + x * 0.94).toFloat())))
            }
        }
    }
}
