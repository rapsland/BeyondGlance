package de.rapsland.huaweiwatch.ui

import android.graphics.Paint
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ChevronRight
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import de.rapsland.huaweiwatch.data.HeartRatePointSnapshot
import de.rapsland.huaweiwatch.data.SleepSegmentSnapshot
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@Composable
internal fun MetricCard(
    title: String,
    value: String,
    subtitle: String,
    accent: Color,
    icon: ImageVector,
    onClick: () -> Unit
) {
    Card(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick),
        colors = CardDefaults.cardColors(containerColor = Color(0xFF111827)),
        shape = RoundedCornerShape(16.dp)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(16.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            Box(
                modifier = Modifier
                    .size(44.dp)
                    .clip(CircleShape)
                    .background(accent.copy(alpha = 0.16f)),
                contentAlignment = Alignment.Center
            ) {
                Icon(icon, contentDescription = title, tint = accent, modifier = Modifier.size(24.dp))
            }
            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(title, fontSize = 13.sp, fontWeight = FontWeight.SemiBold, color = Color(0xFF9CA3AF))
                Text(value, fontSize = 20.sp, fontWeight = FontWeight.Bold, color = accent, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(subtitle, fontSize = 12.sp, color = Color(0xFFD1D5DB), maxLines = 2, overflow = TextOverflow.Ellipsis)
            }
            Icon(Icons.Default.ChevronRight, contentDescription = null, tint = Color(0xFF6B7280))
        }
    }
}

@Composable
internal fun MenuRow(
    icon: ImageVector,
    title: String,
    subtitle: String? = null,
    trailing: String? = null,
    iconTint: Color = Color(0xFF38BDF8),
    onClick: () -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Icon(icon, contentDescription = null, tint = iconTint, modifier = Modifier.size(22.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(title, fontSize = 15.sp, fontWeight = FontWeight.Medium, color = Color(0xFFF9FAFB))
            if (!subtitle.isNullOrBlank()) {
                Text(subtitle, fontSize = 12.sp, color = Color(0xFF9CA3AF), maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
        if (!trailing.isNullOrBlank()) {
            Text(trailing, fontSize = 12.sp, color = Color(0xFF9CA3AF))
        }
        Icon(Icons.Default.ChevronRight, contentDescription = null, tint = Color(0xFF6B7280))
    }
}

@Composable
internal fun SwitchRow(
    title: String,
    subtitle: String,
    checked: Boolean,
    enabled: Boolean = true,
    onCheckedChange: (Boolean) -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Column(modifier = Modifier.weight(1f).padding(end = 12.dp)) {
            Text(title, fontSize = 15.sp, fontWeight = FontWeight.SemiBold, color = Color(0xFFF9FAFB))
            Text(subtitle, fontSize = 12.sp, color = Color(0xFF9CA3AF))
        }
        Switch(checked = checked, onCheckedChange = onCheckedChange, enabled = enabled)
    }
}

@Composable
internal fun SectionHeader(text: String) {
    Text(
        text = text,
        fontSize = 12.sp,
        fontWeight = FontWeight.Bold,
        color = Color(0xFF9CA3AF),
        modifier = Modifier.padding(horizontal = 4.dp, vertical = 2.dp)
    )
}

@Composable
internal fun BarChart(
    values: List<Int>,
    labels: List<String>,
    maxValue: Int,
    barColor: (Int) -> Color,
    yTicks: List<Int>,
    modifier: Modifier = Modifier,
    yTickFormatter: (Int) -> String = { it.toString() },
    selectedIndex: Int? = null,
    onBarClick: ((Int) -> Unit)? = null
) {
    if (values.isEmpty() || maxValue <= 0) return

    val density = LocalDensity.current
    val textSizePx = with(density) { 11.sp.toPx() }
    val leftPadPx = with(density) { 42.dp.toPx() }
    val topPadPx = with(density) { 8.dp.toPx() }
    val bottomPadPx = with(density) { 6.dp.toPx() }

    Column(modifier = modifier.fillMaxWidth()) {
        Canvas(
            modifier = Modifier
                .fillMaxWidth()
                .height(150.dp)
                .then(
                    if (onBarClick != null) {
                        Modifier.pointerInput(values.size, leftPadPx) {
                            detectTapGestures { offset ->
                                val plotWidth = (size.width - leftPadPx).coerceAtLeast(1f)
                                val relX = (offset.x - leftPadPx).coerceIn(0f, plotWidth - 1f)
                                val idx = ((relX / plotWidth) * values.size).toInt()
                                    .coerceIn(0, values.size - 1)
                                onBarClick(idx)
                            }
                        }
                    } else {
                        Modifier
                    }
                )
        ) {
            val plotLeft = leftPadPx
            val plotRight = size.width
            val plotTop = topPadPx
            val plotBottom = size.height - bottomPadPx
            val plotHeight = (plotBottom - plotTop).coerceAtLeast(1f)
            val plotWidth = (plotRight - plotLeft).coerceAtLeast(1f)

            val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = android.graphics.Color.parseColor("#9CA3AF")
                textSize = textSizePx
                textAlign = Paint.Align.RIGHT
            }

            for (tick in yTicks) {
                if (tick !in 0..maxValue) continue
                val ratio = tick.toFloat() / maxValue.toFloat()
                val y = plotBottom - ratio * plotHeight
                drawLine(
                    color = Color(0xFF1F2937),
                    start = Offset(plotLeft, y),
                    end = Offset(plotRight, y),
                    strokeWidth = 1.dp.toPx()
                )
                drawContext.canvas.nativeCanvas.drawText(
                    yTickFormatter(tick),
                    plotLeft - 6.dp.toPx(),
                    y + textSizePx * 0.35f,
                    paint
                )
            }

            // Baseline
            drawLine(
                color = Color(0xFF374151),
                start = Offset(plotLeft, plotBottom),
                end = Offset(plotRight, plotBottom),
                strokeWidth = 1.dp.toPx()
            )

            val count = values.size
            val slotW = plotWidth / count.toFloat()
            val barW = (slotW * 0.56f).coerceIn(4.dp.toPx(), 26.dp.toPx())
            val corner = 4.dp.toPx()

            values.forEachIndexed { idx, v ->
                val clamped = v.coerceIn(0, maxValue)
                val barH = if (clamped == 0) 0f else (clamped.toFloat() / maxValue.toFloat() * plotHeight).coerceAtLeast(3.dp.toPx())
                val x = plotLeft + idx * slotW + (slotW - barW) / 2f
                val y = plotBottom - barH
                val isSelected = selectedIndex == null || selectedIndex == idx
                if (barH > 0f) {
                    val baseColor = barColor(v)
                    drawRoundRect(
                        color = if (isSelected) baseColor else baseColor.copy(alpha = 0.35f),
                        topLeft = Offset(x, y),
                        size = Size(barW, barH),
                        cornerRadius = CornerRadius(corner, corner)
                    )
                    if (selectedIndex != null && selectedIndex == idx) {
                        drawCircle(
                            color = Color(0xFFF9FAFB),
                            radius = 3.dp.toPx(),
                            center = Offset(x + barW / 2f, (y - 6.dp.toPx()).coerceAtLeast(3.dp.toPx()))
                        )
                    }
                }
            }
        }

        if (labels.isNotEmpty()) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(start = 42.dp),
                horizontalArrangement = Arrangement.SpaceEvenly
            ) {
                labels.forEachIndexed { idx, label ->
                    val isSelected = selectedIndex == null || selectedIndex == idx
                    Text(
                        text = label,
                        fontSize = 10.sp,
                        fontWeight = if (selectedIndex != null && selectedIndex == idx) FontWeight.Bold else FontWeight.Normal,
                        color = if (isSelected) Color(0xFFF9FAFB) else Color(0xFF6B7280),
                        maxLines = 1,
                        modifier = if (onBarClick != null) {
                            Modifier
                                .clip(RoundedCornerShape(4.dp))
                                .clickable { onBarClick(idx) }
                                .padding(horizontal = 4.dp, vertical = 2.dp)
                        } else {
                            Modifier
                        }
                    )
                }
            }
        }
    }
}

internal fun formatDurationHhMm(minutes: Int): String {
    if (minutes <= 0) return "00:00"
    val h = minutes / 60
    val m = minutes % 60
    return String.format(Locale.GERMANY, "%02d:%02d", h, m)
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun SleepStagesBar(deep: Int, light: Int, rem: Int = 0, awake: Int) {
    val total = (deep + light + rem + awake).coerceAtLeast(1)
    Column(modifier = Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .height(16.dp)
                .clip(RoundedCornerShape(8.dp))
                .background(Color(0xFF1F2937))
        ) {
            if (deep > 0) {
                Box(
                    modifier = Modifier
                        .weight(deep.toFloat() / total)
                        .fillMaxHeight()
                        .background(Color(0xFF6366F1))
                )
            }
            if (light > 0) {
                Box(
                    modifier = Modifier
                        .weight(light.toFloat() / total)
                        .fillMaxHeight()
                        .background(Color(0xFF38BDF8))
                )
            }
            if (rem > 0) {
                Box(
                    modifier = Modifier
                        .weight(rem.toFloat() / total)
                        .fillMaxHeight()
                        .background(Color(0xFFA855F7))
                )
            }
            if (awake > 0) {
                Box(
                    modifier = Modifier
                        .weight(awake.toFloat() / total)
                        .fillMaxHeight()
                        .background(Color(0xFFFBBF24))
                )
            }
        }
        FlowRow(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            StageLegendDot("${tr("Deep", "Tief")} ${formatDurationHhMm(deep)}", Color(0xFF6366F1))
            StageLegendDot("${tr("Light", "Leicht")} ${formatDurationHhMm(light)}", Color(0xFF38BDF8))
            if (rem > 0) {
                StageLegendDot("REM ${formatDurationHhMm(rem)}", Color(0xFFA855F7))
            }
            StageLegendDot("${tr("Awake", "Wach")} ${formatDurationHhMm(awake)}", Color(0xFFFBBF24))
        }
    }
}

@Composable
private fun StageLegendDot(label: String, color: Color) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Box(
            modifier = Modifier
                .size(8.dp)
                .clip(CircleShape)
                .background(color)
        )
        Spacer(Modifier.width(5.dp))
        Text(label, fontSize = 12.sp, color = Color(0xFFD1D5DB))
    }
}

internal fun shortDateLabel(dateIso: String): String {
    val parts = dateIso.split("-")
    return if (parts.size == 3) "${parts[2]}.${parts[1]}" else dateIso.takeLast(5)
}

@Composable
internal fun SleepHypnogramChart(
    segments: List<SleepSegmentSnapshot>,
    modifier: Modifier = Modifier
) {
    if (segments.isEmpty()) return
    val minStart = remember(segments) { segments.minOf { it.startTimeSec } }
    val maxEnd = remember(segments) { segments.maxOf { it.endTimeSec }.coerceAtLeast(minStart + 60L) }
    val totalSpan = (maxEnd - minStart).toFloat().coerceAtLeast(1f)
    val density = LocalDensity.current
    val leftPadPx = with(density) { 46.dp.toPx() }
    val labelSizePx = with(density) { 10.sp.toPx() }
    val timeFmt = remember { SimpleDateFormat("HH:mm", Locale.GERMANY) }

    var selectedTimeSec by remember(segments) { mutableStateOf<Long?>(null) }
    val selectedSegment = remember(selectedTimeSec, segments) {
        val t = selectedTimeSec ?: return@remember null
        segments.firstOrNull { t in it.startTimeSec..it.endTimeSec }
            ?: segments.minByOrNull { seg ->
                kotlin.math.min(
                    kotlin.math.abs(seg.startTimeSec - t),
                    kotlin.math.abs(seg.endTimeSec - t)
                )
            }
    }

    fun stageColor(stage: Int): Color = when (stage) {
        1 -> Color(0xFFFBBF24)
        2 -> Color(0xFFA855F7)
        3 -> Color(0xFF38BDF8)
        else -> Color(0xFF6366F1)
    }

    val awakeLabel = tr("Awake", "Wach")
    val lightFullLabel = tr("Light sleep", "Leichtschlaf")
    val deepFullLabel = tr("Deep sleep", "Tiefschlaf")
    val lightShortLabel = tr("Light", "Leicht")
    val deepShortLabel = tr("Deep", "Tief")

    fun stageName(stage: Int): String = when (stage) {
        1 -> awakeLabel
        2 -> "REM"
        3 -> lightFullLabel
        else -> deepFullLabel
    }

    Column(modifier = modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        if (selectedSegment != null && selectedTimeSec != null) {
            val sColor = stageColor(selectedSegment.stage)
            val durMin = ((selectedSegment.endTimeSec - selectedSegment.startTimeSec) / 60L).toInt().coerceAtLeast(1)
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(8.dp))
                    .background(Color(0xFF1F2937))
                    .padding(horizontal = 10.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Box(
                        modifier = Modifier
                            .size(9.dp)
                            .clip(CircleShape)
                            .background(sColor)
                    )
                    Text(
                        "${stageName(selectedSegment.stage)} · ${timeFmt.format(Date(selectedSegment.startTimeSec * 1000L))} – ${timeFmt.format(Date(selectedSegment.endTimeSec * 1000L))}",
                        fontSize = 12.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = Color(0xFFF9FAFB)
                    )
                }
                Text(
                    "${formatDurationHhMm(durMin)} (${timeFmt.format(Date(selectedTimeSec!! * 1000L))})",
                    fontSize = 11.sp,
                    color = sColor,
                    fontWeight = FontWeight.Bold
                )
            }
        } else {
            Text(
                tr("Tap or drag across the chart to inspect time & phase", "Tippe oder ziehe über das Diagramm, um Uhrzeit & Phase zu sehen"),
                fontSize = 11.sp,
                color = Color(0xFF9CA3AF)
            )
        }

        Canvas(
            modifier = Modifier
                .fillMaxWidth()
                .height(136.dp)
                .pointerInput(segments, minStart, maxEnd, leftPadPx) {
                    detectTapGestures { offset ->
                        val plotWidth = (size.width - leftPadPx).coerceAtLeast(1f)
                        val fraction = ((offset.x - leftPadPx) / plotWidth).coerceIn(0f, 1f)
                        selectedTimeSec = minStart + (fraction * totalSpan).toLong()
                    }
                }
                .pointerInput(segments, minStart, maxEnd, leftPadPx) {
                    detectHorizontalDragGestures { change, _ ->
                        change.consume()
                        val plotWidth = (size.width - leftPadPx).coerceAtLeast(1f)
                        val fraction = ((change.position.x - leftPadPx) / plotWidth).coerceIn(0f, 1f)
                        selectedTimeSec = minStart + (fraction * totalSpan).toLong()
                    }
                }
        ) {
            val plotLeft = leftPadPx
            val plotWidth = (size.width - plotLeft).coerceAtLeast(1f)
            val rowCount = 4
            val rowH = size.height / rowCount.toFloat()
            val stageLabels = listOf(awakeLabel, "REM", lightShortLabel, deepShortLabel)
            val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = android.graphics.Color.parseColor("#9CA3AF")
                textSize = labelSizePx
                textAlign = Paint.Align.RIGHT
            }
            for (r in 0 until rowCount) {
                val yTop = r * rowH
                drawLine(
                    color = Color(0xFF1F2937),
                    start = Offset(plotLeft, yTop + rowH),
                    end = Offset(size.width, yTop + rowH),
                    strokeWidth = 1.dp.toPx()
                )
                drawContext.canvas.nativeCanvas.drawText(
                    stageLabels[r],
                    plotLeft - 6.dp.toPx(),
                    yTop + rowH * 0.65f,
                    paint
                )
            }
            segments.forEach { seg ->
                val x0 = plotLeft + ((seg.startTimeSec - minStart).toFloat() / totalSpan) * plotWidth
                val x1 = plotLeft + ((seg.endTimeSec - minStart).toFloat() / totalSpan) * plotWidth
                val rowIdx = (seg.stage - 1).coerceIn(0, 3) // 1=Wach(0), 2=REM(1), 3=Leicht(2), 4=Tief(3)
                val color = stageColor(seg.stage)
                val isActive = selectedSegment == null || seg == selectedSegment
                val yTop = rowIdx * rowH + 4.dp.toPx()
                val h = (rowH - 8.dp.toPx()).coerceAtLeast(6.dp.toPx())
                drawRoundRect(
                    color = if (isActive) color else color.copy(alpha = 0.45f),
                    topLeft = Offset(x0, yTop),
                    size = Size((x1 - x0).coerceAtLeast(2.dp.toPx()), h),
                    cornerRadius = CornerRadius(3.dp.toPx(), 3.dp.toPx())
                )
            }

            selectedTimeSec?.let { tSec ->
                val cursorX = plotLeft + ((tSec - minStart).toFloat() / totalSpan).coerceIn(0f, 1f) * plotWidth
                drawLine(
                    color = Color(0xFFF9FAFB).copy(alpha = 0.85f),
                    start = Offset(cursorX, 0f),
                    end = Offset(cursorX, size.height),
                    strokeWidth = 1.5.dp.toPx()
                )
                selectedSegment?.let { seg ->
                    val rowIdx = (seg.stage - 1).coerceIn(0, 3)
                    val dotY = rowIdx * rowH + rowH / 2f
                    drawCircle(
                        color = Color(0xFFF9FAFB),
                        radius = 4.dp.toPx(),
                        center = Offset(cursorX, dotY)
                    )
                }
            }
        }
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = 46.dp),
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Text(timeFmt.format(Date(minStart * 1000L)), fontSize = 10.sp, color = Color(0xFF9CA3AF))
            Text(timeFmt.format(Date(((minStart + maxEnd) / 2L) * 1000L)), fontSize = 10.sp, color = Color(0xFF9CA3AF))
            Text(timeFmt.format(Date(maxEnd * 1000L)), fontSize = 10.sp, color = Color(0xFF9CA3AF))
        }
    }
}

@Composable
internal fun HeartRateTimelineChart(
    points: List<HeartRatePointSnapshot>,
    modifier: Modifier = Modifier
) {
    if (points.isEmpty()) return
    val sorted = remember(points) { points.sortedBy { it.timestampSec } }
    val minTs = remember(sorted) { sorted.first().timestampSec }
    val maxTs = remember(sorted) { sorted.last().timestampSec.coerceAtLeast(minTs + 60L) }
    val timeSpan = (maxTs - minTs).toFloat().coerceAtLeast(1f)
    val minBpm = remember(sorted) { ((sorted.minOf { it.bpm } - 10) / 10 * 10).coerceIn(30, 60) }
    val maxBpm = remember(sorted) { ((sorted.maxOf { it.bpm } + 15) / 10 * 10).coerceIn(110, 220) }
    val bpmSpan = (maxBpm - minBpm).toFloat().coerceAtLeast(1f)

    val density = LocalDensity.current
    val leftPadPx = with(density) { 36.dp.toPx() }
    val topPadPx = with(density) { 8.dp.toPx() }
    val bottomPadPx = with(density) { 8.dp.toPx() }
    val labelSizePx = with(density) { 10.sp.toPx() }
    val timeFmt = remember { SimpleDateFormat("HH:mm", Locale.GERMANY) }

    var selectedTs by remember(sorted) { mutableStateOf<Long?>(null) }
    val selectedPoint = remember(selectedTs, sorted) {
        val t = selectedTs ?: return@remember null
        sorted.minByOrNull { kotlin.math.abs(it.timestampSec - t) }
    }

    Column(modifier = modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        if (selectedPoint != null) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(8.dp))
                    .background(Color(0xFF1F2937))
                    .padding(horizontal = 10.dp, vertical = 6.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    "${tr("Time", "Uhrzeit")}: ${timeFmt.format(Date(selectedPoint.timestampSec * 1000L))}",
                    fontSize = 12.sp,
                    color = Color(0xFFD1D5DB)
                )
                Text(
                    "${selectedPoint.bpm} bpm",
                    fontSize = 13.sp,
                    fontWeight = FontWeight.Bold,
                    color = Color(0xFFF87171)
                )
            }
        } else {
            Text(
                tr("Tap or drag across the curve for exact time & heart rate", "Tippe oder ziehe über die Kurve für genaue Uhrzeit & Puls"),
                fontSize = 11.sp,
                color = Color(0xFF9CA3AF)
            )
        }

        Canvas(
            modifier = Modifier
                .fillMaxWidth()
                .height(160.dp)
                .pointerInput(sorted, minTs, maxTs, leftPadPx) {
                    detectTapGestures { offset ->
                        val plotW = (size.width - leftPadPx).coerceAtLeast(1f)
                        val frac = ((offset.x - leftPadPx) / plotW).coerceIn(0f, 1f)
                        selectedTs = minTs + (frac * timeSpan).toLong()
                    }
                }
                .pointerInput(sorted, minTs, maxTs, leftPadPx) {
                    detectHorizontalDragGestures { change, _ ->
                        change.consume()
                        val plotW = (size.width - leftPadPx).coerceAtLeast(1f)
                        val frac = ((change.position.x - leftPadPx) / plotW).coerceIn(0f, 1f)
                        selectedTs = minTs + (frac * timeSpan).toLong()
                    }
                }
        ) {
            val plotLeft = leftPadPx
            val plotRight = size.width
            val plotTop = topPadPx
            val plotBottom = size.height - bottomPadPx
            val plotW = (plotRight - plotLeft).coerceAtLeast(1f)
            val plotH = (plotBottom - plotTop).coerceAtLeast(1f)

            val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = android.graphics.Color.parseColor("#9CA3AF")
                textSize = labelSizePx
                textAlign = Paint.Align.RIGHT
            }
            val ticks = listOf(minBpm, (minBpm + maxBpm) / 2, maxBpm)
            for (tick in ticks) {
                val y = plotBottom - ((tick - minBpm) / bpmSpan) * plotH
                drawLine(
                    color = Color(0xFF1F2937),
                    start = Offset(plotLeft, y),
                    end = Offset(plotRight, y),
                    strokeWidth = 1.dp.toPx()
                )
                drawContext.canvas.nativeCanvas.drawText(
                    "$tick",
                    plotLeft - 6.dp.toPx(),
                    y + labelSizePx * 0.35f,
                    paint
                )
            }

            if (sorted.size == 1) {
                val p = sorted.first()
                val x = plotLeft + plotW / 2f
                val y = plotBottom - ((p.bpm - minBpm) / bpmSpan).coerceIn(0f, 1f) * plotH
                drawCircle(color = Color(0xFFF87171), radius = 4.dp.toPx(), center = Offset(x, y))
            } else {
                val linePath = Path()
                val fillPath = Path()
                sorted.forEachIndexed { idx, pt ->
                    val x = plotLeft + ((pt.timestampSec - minTs) / timeSpan) * plotW
                    val y = plotBottom - ((pt.bpm - minBpm) / bpmSpan).coerceIn(0f, 1f) * plotH
                    if (idx == 0) {
                        linePath.moveTo(x, y)
                        fillPath.moveTo(x, plotBottom)
                        fillPath.lineTo(x, y)
                    } else {
                        linePath.lineTo(x, y)
                        fillPath.lineTo(x, y)
                    }
                    if (idx == sorted.lastIndex) {
                        fillPath.lineTo(x, plotBottom)
                        fillPath.close()
                    }
                }
                drawPath(
                    path = fillPath,
                    brush = Brush.verticalGradient(
                        colors = listOf(Color(0x55F87171), Color(0x05F87171)),
                        startY = plotTop,
                        endY = plotBottom
                    )
                )
                drawPath(
                    path = linePath,
                    color = Color(0xFFF87171),
                    style = Stroke(width = 2.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round)
                )
            }

            selectedPoint?.let { pt ->
                val x = plotLeft + ((pt.timestampSec - minTs) / timeSpan).coerceIn(0f, 1f) * plotW
                val y = plotBottom - ((pt.bpm - minBpm) / bpmSpan).coerceIn(0f, 1f) * plotH
                drawLine(
                    color = Color(0xFFF9FAFB).copy(alpha = 0.7f),
                    start = Offset(x, plotTop),
                    end = Offset(x, plotBottom),
                    strokeWidth = 1.dp.toPx()
                )
                drawCircle(color = Color(0xFFF9FAFB), radius = 4.5.dp.toPx(), center = Offset(x, y))
                drawCircle(color = Color(0xFFF87171), radius = 2.5.dp.toPx(), center = Offset(x, y))
            }
        }

        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = 36.dp),
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Text(timeFmt.format(Date(minTs * 1000L)), fontSize = 10.sp, color = Color(0xFF9CA3AF))
            Text(timeFmt.format(Date(((minTs + maxTs) / 2L) * 1000L)), fontSize = 10.sp, color = Color(0xFF9CA3AF))
            Text(timeFmt.format(Date(maxTs * 1000L)), fontSize = 10.sp, color = Color(0xFF9CA3AF))
        }
    }
}

internal fun formatLastFullCharge(lastFullChargeMs: Long, nowMs: Long = System.currentTimeMillis()): String {
    if (lastFullChargeMs <= 0L) return "noch nicht erfasst (ab 100%)"
    val dateFmt = SimpleDateFormat("dd.MM. HH:mm", Locale.GERMANY)
    val diffMin = ((nowMs - lastFullChargeMs) / 60_000L).coerceAtLeast(0L)
    val ago = when {
        diffMin < 2L -> "gerade eben"
        diffMin < 60L -> "vor ${diffMin}m"
        diffMin < 24L * 60L -> {
            val h = diffMin / 60L
            val m = diffMin % 60L
            if (m > 0L) "vor ${h}h ${m}m" else "vor ${h}h"
        }
        else -> {
            val d = diffMin / (24L * 60L)
            val h = (diffMin % (24L * 60L)) / 60L
            if (h > 0L) "vor ${d}T ${h}h" else "vor ${d}T"
        }
    }
    return "${dateFmt.format(Date(lastFullChargeMs))} ($ago)"
}
