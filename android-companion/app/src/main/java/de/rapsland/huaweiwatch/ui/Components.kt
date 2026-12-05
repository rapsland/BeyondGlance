package de.rapsland.huaweiwatch.ui

import android.graphics.Paint
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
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
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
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
    yTickFormatter: (Int) -> String = { it.toString() }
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
                if (barH > 0f) {
                    drawRoundRect(
                        color = barColor(v),
                        topLeft = Offset(x, y),
                        size = Size(barW, barH),
                        cornerRadius = CornerRadius(corner, corner)
                    )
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
                labels.forEach { label ->
                    Text(
                        text = label,
                        fontSize = 10.sp,
                        color = Color(0xFF9CA3AF),
                        maxLines = 1
                    )
                }
            }
        }
    }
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
            StageLegendDot("Tief ${deep}m", Color(0xFF6366F1))
            StageLegendDot("Leicht ${light}m", Color(0xFF38BDF8))
            if (rem > 0) {
                StageLegendDot("REM ${rem}m", Color(0xFFA855F7))
            }
            StageLegendDot("Wach ${awake}m", Color(0xFFFBBF24))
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
    val minStart = segments.minOf { it.startTimeSec }
    val maxEnd = segments.maxOf { it.endTimeSec }.coerceAtLeast(minStart + 60L)
    val totalSpan = (maxEnd - minStart).toFloat().coerceAtLeast(1f)
    val density = LocalDensity.current
    val leftPadPx = with(density) { 46.dp.toPx() }
    val labelSizePx = with(density) { 10.sp.toPx() }
    val timeFmt = SimpleDateFormat("HH:mm", Locale.GERMANY)

    Column(modifier = modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Canvas(
            modifier = Modifier
                .fillMaxWidth()
                .height(136.dp)
        ) {
            val plotLeft = leftPadPx
            val plotWidth = (size.width - plotLeft).coerceAtLeast(1f)
            val rowCount = 4
            val rowH = size.height / rowCount.toFloat()
            val stageLabels = listOf("Wach", "REM", "Leicht", "Tief")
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
                val color = when (seg.stage) {
                    1 -> Color(0xFFFBBF24)
                    2 -> Color(0xFFA855F7)
                    3 -> Color(0xFF38BDF8)
                    else -> Color(0xFF6366F1)
                }
                val yTop = rowIdx * rowH + 4.dp.toPx()
                val h = (rowH - 8.dp.toPx()).coerceAtLeast(6.dp.toPx())
                drawRoundRect(
                    color = color,
                    topLeft = Offset(x0, yTop),
                    size = Size((x1 - x0).coerceAtLeast(2.dp.toPx()), h),
                    cornerRadius = CornerRadius(3.dp.toPx(), 3.dp.toPx())
                )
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
