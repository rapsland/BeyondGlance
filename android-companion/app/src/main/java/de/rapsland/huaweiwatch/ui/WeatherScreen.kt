package de.rapsland.huaweiwatch.ui

import android.Manifest
import android.content.pm.PackageManager
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Air
import androidx.compose.material.icons.filled.LocationOn
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.OutlinedTextField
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
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import de.rapsland.huaweiwatch.ble.HuaweiBleManager
import de.rapsland.huaweiwatch.data.HubState
import de.rapsland.huaweiwatch.data.HubStore
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.roundToInt
import kotlin.math.sin

private enum class WeatherVisualKind {
    CLEAR, PARTLY_CLOUDY, OVERCAST, FOG, RAIN, SNOW, THUNDER
}

private fun visualKindForWmo(wmo: Int): WeatherVisualKind = when (wmo) {
    0 -> WeatherVisualKind.CLEAR
    1, 2 -> WeatherVisualKind.PARTLY_CLOUDY
    3 -> WeatherVisualKind.OVERCAST
    45, 48 -> WeatherVisualKind.FOG
    in 51..67, in 80..82 -> WeatherVisualKind.RAIN
    in 71..77, 85, 86 -> WeatherVisualKind.SNOW
    in 95..99 -> WeatherVisualKind.THUNDER
    else -> WeatherVisualKind.PARTLY_CLOUDY
}

private fun wmoDescription(wmo: Int, langCode: String): String {
    val l = if (langCode == "auto") Locale.getDefault().language.lowercase(Locale.ROOT) else langCode.lowercase(Locale.ROOT)
    val de = l.startsWith("de")
    return when (visualKindForWmo(wmo)) {
        WeatherVisualKind.CLEAR -> if (de) "Sonnig" else "Sunny"
        WeatherVisualKind.PARTLY_CLOUDY -> if (de) "Leicht bewölkt" else "Partly Cloudy"
        WeatherVisualKind.OVERCAST -> if (de) "Bedeckt" else "Overcast"
        WeatherVisualKind.FOG -> if (de) "Nebel" else "Fog"
        WeatherVisualKind.RAIN -> if (de) "Regen" else "Rain"
        WeatherVisualKind.SNOW -> if (de) "Schnee" else "Snow"
        WeatherVisualKind.THUNDER -> if (de) "Gewitter" else "Thunderstorm"
    }
}

private fun gradientForKind(kind: WeatherVisualKind): List<Color> = when (kind) {
    WeatherVisualKind.CLEAR -> listOf(Color(0xFF1E3A8A), Color(0xFF0EA5E9))
    WeatherVisualKind.PARTLY_CLOUDY -> listOf(Color(0xFF1E293B), Color(0xFF0284C7))
    WeatherVisualKind.OVERCAST -> listOf(Color(0xFF1F2937), Color(0xFF334155))
    WeatherVisualKind.FOG -> listOf(Color(0xFF334155), Color(0xFF475569))
    WeatherVisualKind.RAIN -> listOf(Color(0xFF0F172A), Color(0xFF1D4ED8))
    WeatherVisualKind.SNOW -> listOf(Color(0xFF1E293B), Color(0xFF38BDF8))
    WeatherVisualKind.THUNDER -> listOf(Color(0xFF1E1B4B), Color(0xFF4338CA))
}

@Composable
internal fun AnimatedWeatherIcon(
    wmoCode: Int,
    size: Dp,
    animate: Boolean = true
) {
    val kind = visualKindForWmo(wmoCode)
    val transition = rememberInfiniteTransition(label = "weather_anim")
    val spin by transition.animateFloat(
        initialValue = 0f,
        targetValue = 360f,
        animationSpec = infiniteRepeatable(tween(14_000, easing = LinearEasing), RepeatMode.Restart),
        label = "spin"
    )
    val floatPhase by transition.animateFloat(
        initialValue = -1f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(tween(2_400, easing = LinearEasing), RepeatMode.Reverse),
        label = "float"
    )
    val dropProgress by transition.animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(tween(1_100, easing = LinearEasing), RepeatMode.Restart),
        label = "drop"
    )
    val flashAlpha by transition.animateFloat(
        initialValue = 0.25f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(tween(750, easing = LinearEasing), RepeatMode.Reverse),
        label = "flash"
    )

    val effSpin = if (animate) spin else 0f
    val effFloat = if (animate) floatPhase else 0f
    val effDrop = if (animate) dropProgress else 0.45f
    val effFlash = if (animate) flashAlpha else 1f

    Canvas(modifier = Modifier.size(size)) {
        val w = this.size.width
        val h = this.size.height
        when (kind) {
            WeatherVisualKind.CLEAR -> {
                drawSun(Offset(w * 0.5f, h * 0.5f), w * 0.22f, effSpin)
            }
            WeatherVisualKind.PARTLY_CLOUDY -> {
                drawSun(Offset(w * 0.34f, h * 0.34f), w * 0.16f, effSpin)
                drawCloud(Offset(w * 0.54f + effFloat * w * 0.025f, h * 0.58f), w * 0.62f, Color(0xFFF1F5F9))
            }
            WeatherVisualKind.OVERCAST -> {
                drawCloud(Offset(w * 0.42f - effFloat * w * 0.02f, h * 0.44f), w * 0.52f, Color(0xFF94A3B8))
                drawCloud(Offset(w * 0.54f + effFloat * w * 0.025f, h * 0.58f), w * 0.64f, Color(0xFFE2E8F0))
            }
            WeatherVisualKind.FOG -> {
                drawCloud(Offset(w * 0.5f, h * 0.40f), w * 0.58f, Color(0xFFCBD5E1))
                for (i in 0..2) {
                    val y = h * (0.64f + i * 0.11f)
                    val dx = effFloat * w * (0.04f * if (i % 2 == 0) 1f else -1f)
                    drawLine(
                        color = Color(0xFF94A3B8),
                        start = Offset(w * 0.20f + dx, y),
                        end = Offset(w * 0.80f + dx, y),
                        strokeWidth = w * 0.055f,
                        cap = StrokeCap.Round
                    )
                }
            }
            WeatherVisualKind.RAIN -> {
                drawCloud(Offset(w * 0.5f, h * 0.40f), w * 0.62f, Color(0xFFCBD5E1))
                for (i in 0..2) {
                    val p = (effDrop + i * 0.33f) % 1f
                    val x = w * (0.30f + i * 0.20f) - p * w * 0.05f
                    val yStart = h * (0.62f + p * 0.24f)
                    drawLine(
                        color = Color(0xFF38BDF8).copy(alpha = 1f - p * 0.6f),
                        start = Offset(x, yStart),
                        end = Offset(x - w * 0.04f, yStart + h * 0.12f),
                        strokeWidth = w * 0.055f,
                        cap = StrokeCap.Round
                    )
                }
            }
            WeatherVisualKind.SNOW -> {
                drawCloud(Offset(w * 0.5f, h * 0.40f), w * 0.62f, Color(0xFFE2E8F0))
                for (i in 0..2) {
                    val p = (effDrop + i * 0.33f) % 1f
                    val x = w * (0.28f + i * 0.22f) + sin((p * 2f * PI).toFloat()) * w * 0.04f
                    val y = h * (0.62f + p * 0.28f)
                    drawCircle(
                        color = Color.White.copy(alpha = 1f - p * 0.5f),
                        radius = w * 0.045f,
                        center = Offset(x, y)
                    )
                }
            }
            WeatherVisualKind.THUNDER -> {
                drawCloud(Offset(w * 0.5f, h * 0.38f), w * 0.64f, Color(0xFF94A3B8))
                val bolt = Path().apply {
                    moveTo(w * 0.54f, h * 0.52f)
                    lineTo(w * 0.42f, h * 0.72f)
                    lineTo(w * 0.52f, h * 0.72f)
                    lineTo(w * 0.45f, h * 0.92f)
                    lineTo(w * 0.63f, h * 0.66f)
                    lineTo(w * 0.52f, h * 0.66f)
                    close()
                }
                drawPath(bolt, color = Color(0xFFFACC15).copy(alpha = effFlash))
            }
        }
    }
}

private fun DrawScope.drawSun(center: Offset, radius: Float, angleDeg: Float) {
    drawCircle(color = Color(0xFFFBBF24).copy(alpha = 0.22f), radius = radius * 1.45f, center = center)
    rotate(degrees = angleDeg, pivot = center) {
        for (i in 0 until 8) {
            val rad = (i * 45.0 * PI / 180.0)
            val start = Offset(
                center.x + (radius * 1.18f * cos(rad)).toFloat(),
                center.y + (radius * 1.18f * sin(rad)).toFloat()
            )
            val end = Offset(
                center.x + (radius * 1.55f * cos(rad)).toFloat(),
                center.y + (radius * 1.55f * sin(rad)).toFloat()
            )
            drawLine(
                color = Color(0xFFFBBF24),
                start = start,
                end = end,
                strokeWidth = radius * 0.20f,
                cap = StrokeCap.Round
            )
        }
    }
    drawCircle(color = Color(0xFFFDE047), radius = radius, center = center)
}

private fun DrawScope.drawCloud(center: Offset, width: Float, color: Color) {
    val r1 = width * 0.26f
    val r2 = width * 0.21f
    val r3 = width * 0.18f
    drawCircle(color = color, radius = r1, center = Offset(center.x - width * 0.04f, center.y - r1 * 0.35f))
    drawCircle(color = color, radius = r2, center = Offset(center.x - width * 0.25f, center.y + r2 * 0.1f))
    drawCircle(color = color, radius = r3, center = Offset(center.x + width * 0.24f, center.y + r3 * 0.2f))
    drawRoundRect(
        color = color,
        topLeft = Offset(center.x - width * 0.45f, center.y - r1 * 0.05f),
        size = Size(width * 0.88f, r1 * 1.15f),
        cornerRadius = CornerRadius(r1 * 0.6f, r1 * 0.6f)
    )
}

@Composable
internal fun WeatherSettingsScreen(
    hub: HubState,
    store: HubStore,
    bleManager: HuaweiBleManager
) {
    val context = LocalContext.current
    val strings = LocalStrings.current
    var cityInput by remember(hub.weatherCity) { mutableStateOf(hub.weatherCity) }
    val timeFmt = remember { SimpleDateFormat("HH:mm", Locale.getDefault()) }
    val dateFmt = remember { SimpleDateFormat("EEE, dd.MM.", Locale.getDefault()) }
    val kind = visualKindForWmo(hub.weather.wmoCode)

    val locationPermLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) { grants ->
        val granted = grants[Manifest.permission.ACCESS_FINE_LOCATION] == true ||
            grants[Manifest.permission.ACCESS_COARSE_LOCATION] == true
        if (granted) {
            store.setWeatherUseGps(true)
            bleManager.refreshAndPushWeather()
        }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        // Animated Hero Weather Card
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(20.dp))
                .background(Brush.linearGradient(gradientForKind(kind)))
                .padding(18.dp)
        ) {
            if (hub.weather.hasValue) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                            Icon(Icons.Default.LocationOn, contentDescription = null, tint = Color.White.copy(alpha = 0.85f), modifier = Modifier.size(16.dp))
                            Text(hub.weather.city, fontSize = 16.sp, fontWeight = FontWeight.SemiBold, color = Color.White)
                        }
                        Text("${hub.weather.temperatureC}°C", fontSize = 44.sp, fontWeight = FontWeight.Bold, color = Color.White)
                        Text(wmoDescription(hub.weather.wmoCode, hub.appLanguage), fontSize = 14.sp, color = Color.White.copy(alpha = 0.9f))
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            Text("↑ ${hub.weather.highC}°  ↓ ${hub.weather.lowC}°", fontSize = 12.sp, color = Color.White.copy(alpha = 0.85f))
                            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(3.dp)) {
                                Icon(Icons.Default.Air, contentDescription = null, tint = Color.White.copy(alpha = 0.85f), modifier = Modifier.size(14.dp))
                                Text("${hub.weather.windKmh.roundToInt()} km/h", fontSize = 12.sp, color = Color.White.copy(alpha = 0.85f))
                            }
                            Text(timeFmt.format(Date(hub.weather.updatedAtMs)), fontSize = 12.sp, color = Color.White.copy(alpha = 0.75f))
                        }
                    }
                    AnimatedWeatherIcon(wmoCode = hub.weather.wmoCode, size = 92.dp, animate = true)
                }
            } else {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text(strings.weatherTitle, fontSize = 18.sp, fontWeight = FontWeight.Bold, color = Color.White)
                        Text("Open-Meteo (0x0F)", fontSize = 13.sp, color = Color.White.copy(alpha = 0.8f))
                    }
                    AnimatedWeatherIcon(wmoCode = 1, size = 76.dp, animate = true)
                }
            }
        }

        // Visual 8-day forecast with weather icons + min/max range bars
        if (hub.weather.forecastDays.isNotEmpty()) {
            val minWeek = hub.weather.forecastDays.minOf { it.lowC }
            val maxWeek = hub.weather.forecastDays.maxOf { it.highC }.coerceAtLeast(minWeek + 1)
            val span = (maxWeek - minWeek).toFloat()

            Card(
                colors = CardDefaults.cardColors(containerColor = Color(0xFF111827)),
                shape = RoundedCornerShape(16.dp)
            ) {
                Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(
                        "${hub.weather.forecastDays.size}d Forecast",
                        color = Color(0xFFFBBF24),
                        fontWeight = FontWeight.Bold,
                        fontSize = 14.sp
                    )
                    hub.weather.forecastDays.forEach { day ->
                        val startFrac = ((day.lowC - minWeek) / span).coerceIn(0f, 1f)
                        val endFrac = ((day.highC - minWeek) / span).coerceIn(startFrac, 1f)
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Text(
                                dateFmt.format(Date(day.timestampSec * 1000L)),
                                fontSize = 12.sp,
                                color = Color(0xFFD1D5DB),
                                modifier = Modifier.width(74.dp)
                            )
                            AnimatedWeatherIcon(wmoCode = day.wmoCode, size = 28.dp, animate = false)
                            Text(
                                "${day.lowC}°",
                                fontSize = 12.sp,
                                color = Color(0xFF93C5FD),
                                modifier = Modifier.width(30.dp)
                            )
                            Canvas(
                                modifier = Modifier
                                    .weight(1f)
                                    .height(7.dp)
                            ) {
                                drawRoundRect(
                                    color = Color(0xFF1F2937),
                                    cornerRadius = CornerRadius(4.dp.toPx(), 4.dp.toPx())
                                )
                                val x0 = size.width * startFrac
                                val bw = (size.width * (endFrac - startFrac)).coerceAtLeast(8.dp.toPx())
                                drawRoundRect(
                                    brush = Brush.horizontalGradient(listOf(Color(0xFF38BDF8), Color(0xFFFBBF24))),
                                    topLeft = Offset(x0, 0f),
                                    size = Size(bw.coerceAtMost(size.width - x0), size.height),
                                    cornerRadius = CornerRadius(4.dp.toPx(), 4.dp.toPx())
                                )
                            }
                            Text(
                                "${day.highC}°",
                                fontSize = 12.sp,
                                fontWeight = FontWeight.SemiBold,
                                color = Color(0xFFFDE047),
                                modifier = Modifier.width(30.dp)
                            )
                        }
                    }
                }
            }
        }

        // Settings & Sync Controls
        Card(
            colors = CardDefaults.cardColors(containerColor = Color(0xFF111827)),
            shape = RoundedCornerShape(16.dp)
        ) {
            Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                OutlinedTextField(
                    value = cityInput,
                    onValueChange = { cityInput = it },
                    label = { Text("City (Fallback)") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                SwitchRow(
                    title = "GPS",
                    subtitle = "Auto location",
                    checked = hub.weatherUseGps,
                    onCheckedChange = { enabled ->
                        if (enabled) {
                            val hasFine = ContextCompat.checkSelfPermission(context, Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED
                            val hasCoarse = ContextCompat.checkSelfPermission(context, Manifest.permission.ACCESS_COARSE_LOCATION) == PackageManager.PERMISSION_GRANTED
                            if (hasFine || hasCoarse) {
                                store.setWeatherUseGps(true)
                                bleManager.refreshAndPushWeather()
                            } else {
                                locationPermLauncher.launch(
                                    arrayOf(
                                        Manifest.permission.ACCESS_FINE_LOCATION,
                                        Manifest.permission.ACCESS_COARSE_LOCATION
                                    )
                                )
                            }
                        } else {
                            store.setWeatherUseGps(false)
                        }
                    }
                )
                SwitchRow(
                    title = strings.weatherTitle,
                    subtitle = "Open-Meteo (60m + watch request)",
                    checked = hub.weatherEnabled,
                    onCheckedChange = { store.setWeatherEnabled(it) }
                )
                Button(
                    onClick = {
                        store.setWeatherCity(cityInput)
                        bleManager.refreshAndPushWeather()
                    },
                    modifier = Modifier.fillMaxWidth(),
                    colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF0EA5E9), contentColor = Color.White)
                ) {
                    Icon(Icons.Default.Refresh, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("${strings.syncNow} & ${strings.sendToWatch}")
                }
            }
        }
    }
}
