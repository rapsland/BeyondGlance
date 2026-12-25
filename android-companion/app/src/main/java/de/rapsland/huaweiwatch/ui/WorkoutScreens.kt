package de.rapsland.huaweiwatch.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.DirectionsRun
import androidx.compose.material.icons.filled.ChevronRight
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import de.rapsland.huaweiwatch.ble.BleUiState
import de.rapsland.huaweiwatch.ble.HuaweiBleManager
import de.rapsland.huaweiwatch.data.HubState
import de.rapsland.huaweiwatch.data.WorkoutSummaryRecord
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@Composable
internal fun TrainingTab(
    hub: HubState,
    ble: BleUiState,
    bleManager: HuaweiBleManager,
    onSelectWorkout: (WorkoutSummaryRecord) -> Unit
) {
    val dtFmt = remember { SimpleDateFormat("dd.MM.yyyy · HH:mm", Locale.GERMANY) }
    val workouts = hub.workouts.filter { it.deviceAddress.isBlank() || it.deviceAddress == hub.lastWatchAddress }
    val recordedWorkouts = workouts.filter { it.source == "0x17" }
    val detectedActivities = workouts.filterNot { it.source == "0x17" }
    val totalMin = recordedWorkouts.sumOf { it.durationSec } / 60
    val totalKm = recordedWorkouts.sumOf { it.distanceMeters } / 1000.0
    val totalKcal = recordedWorkouts.sumOf { it.caloriesKcal }

    val strings = LocalStrings.current
    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Card(
            colors = CardDefaults.cardColors(containerColor = Color(0xFF111827)),
            shape = RoundedCornerShape(16.dp)
        ) {
            Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(strings.workoutOverviewTitle, color = Color(0xFF34D399), fontWeight = FontWeight.Bold)
                Text(
                    "${recordedWorkouts.size} aufgezeichnet · ${detectedActivities.size} erkannt",
                    fontSize = 22.sp,
                    fontWeight = FontWeight.Bold,
                    color = Color(0xFFF9FAFB)
                )
                Text(
                    "${String.format(Locale.GERMANY, "%.2f", totalKm)} km · $totalMin min · $totalKcal kcal",
                    fontSize = 13.sp,
                    color = Color(0xFFD1D5DB)
                )
                Button(
                    onClick = { bleManager.refreshWorkoutsNow() },
                    enabled = ble.isPaired,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(strings.workoutsSyncButton)
                }
            }
        }

        if (workouts.isEmpty()) {
            Card(colors = CardDefaults.cardColors(containerColor = Color(0xFF111827))) {
                Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(strings.noWorkoutsTitle, fontWeight = FontWeight.SemiBold, color = Color(0xFFF9FAFB))
                    Text(
                        strings.noWorkoutsBody,
                        fontSize = 12.sp,
                        color = Color(0xFF9CA3AF)
                    )
                }
            }
        } else {
            workouts.forEach { w ->
                Card(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable { onSelectWorkout(w) },
                    colors = CardDefaults.cardColors(containerColor = Color(0xFF111827)),
                    shape = RoundedCornerShape(14.dp)
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(14.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        Icon(
                            Icons.AutoMirrored.Filled.DirectionsRun,
                            contentDescription = null,
                            tint = Color(0xFF34D399)
                        )
                        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Text(w.typeNameDe, fontWeight = FontWeight.Bold, color = Color(0xFFF9FAFB))
                                Text(w.formattedDuration(), fontWeight = FontWeight.SemiBold, color = Color(0xFF34D399))
                            }
                            Text(
                                dtFmt.format(Date(w.startTimeSec * 1000L)),
                                fontSize = 12.sp,
                                color = Color(0xFF9CA3AF)
                            )
                            val metrics = buildList {
                                if (w.distanceMeters > 0) {
                                    add(String.format(Locale.GERMANY, "%.2f km", w.distanceMeters / 1000.0))
                                }
                                if (w.caloriesKcal > 0) add("${w.caloriesKcal} kcal")
                                if (w.hrMax > 0) add("Puls ${w.hrMin}–${w.hrMax}")
                                add(if (w.source == "0x17") "Aufgezeichnet" else "Erkannt · ${w.source}")
                            }
                            Text(metrics.joinToString(" · "), fontSize = 12.sp, color = Color(0xFFD1D5DB))
                        }
                        Icon(Icons.Default.ChevronRight, contentDescription = null, tint = Color(0xFF6B7280))
                    }
                }
            }
        }
    }
}

@Composable
internal fun WorkoutDetailScreen(workout: WorkoutSummaryRecord) {
    val dtFmt = remember { SimpleDateFormat("dd.MM.yyyy · HH:mm", Locale.GERMANY) }
    val timeFmt = remember { SimpleDateFormat("HH:mm", Locale.GERMANY) }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Card(
            colors = CardDefaults.cardColors(containerColor = Color(0xFF111827)),
            shape = RoundedCornerShape(16.dp)
        ) {
            Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(workout.typeNameDe, color = Color(0xFF34D399), fontWeight = FontWeight.Bold, fontSize = 18.sp)
                Text(
                    "${dtFmt.format(Date(workout.startTimeSec * 1000L))} – ${timeFmt.format(Date(workout.endTimeSec * 1000L))}",
                    fontSize = 13.sp,
                    color = Color(0xFF9CA3AF)
                )
                HorizontalDivider(color = Color(0xFF1F2937))

                DetailRow("Dauer", workout.formattedDuration())
                if (workout.distanceMeters > 0) {
                    DetailRow("Distanz", String.format(Locale.GERMANY, "%.2f km (%d m)", workout.distanceMeters / 1000.0, workout.distanceMeters))
                    if (workout.durationSec > 0) {
                        val paceSecPerKm = (workout.durationSec.toDouble() / (workout.distanceMeters / 1000.0)).toInt()
                        val pMin = paceSecPerKm / 60
                        val pSec = paceSecPerKm % 60
                        DetailRow("Ø Tempo (Pace)", String.format(Locale.GERMANY, "%d:%02d min/km", pMin, pSec))
                    }
                }
                if (workout.caloriesKcal > 0) {
                    DetailRow("Kalorien", "${workout.caloriesKcal} kcal")
                }
                if (workout.steps > 0) {
                    DetailRow("Schritte", "${workout.steps}")
                    if (workout.durationSec > 0) {
                        val cadence = (workout.steps * 60.0 / workout.durationSec).toInt()
                        DetailRow("Schrittfrequenz", "$cadence Schritte/Min")
                    }
                }
                if (workout.hrMax > 0) {
                    DetailRow("Herzfrequenz-Bereich", "${workout.hrMin} – ${workout.hrMax} bpm")
                }
                val sourceLabel = if (workout.source == "0x17") {
                    "Direktes Workout-Protokoll (0x17/0x08)"
                } else {
                    "Statussegment (${workout.source})"
                }
                DetailRow("Quelle", sourceLabel)
            }
        }
    }
}

@Composable
private fun DetailRow(label: String, value: String) {
    Row(
        modifier = Modifier.fillMaxWidth().padding(vertical = 2.dp),
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Text(label, fontSize = 13.sp, color = Color(0xFF9CA3AF))
        Text(value, fontSize = 14.sp, fontWeight = FontWeight.SemiBold, color = Color(0xFFF9FAFB))
    }
}
