package de.rapsland.huaweiwatch.service

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.pm.PackageManager
import android.location.Geocoder
import android.location.Location
import android.location.LocationManager
import androidx.core.content.ContextCompat
import de.rapsland.huaweiwatch.data.WeatherForecastSnapshot
import de.rapsland.huaweiwatch.data.WeatherSnapshot
import de.rapsland.huaweiwatch.protocol.WatchWeather
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.text.SimpleDateFormat
import java.util.Locale
import java.util.TimeZone
import kotlin.math.roundToInt

/**
 * Fetches current weather and 7-day forecast from Open-Meteo (free, no API key required)
 * and builds LinkLayer `0x0F` payloads for the GT 2 Pro.
 */
object WeatherProvider {

    data class WeatherFetchResult(
        val current: WatchWeather.CurrentWeatherPayload,
        val forecast: List<WatchWeather.DailyForecastItem>,
        val hourly: List<WatchWeather.HourlyForecastItem>,
        val snapshot: WeatherSnapshot,
        val latitude: Double = 0.0,
        val longitude: Double = 0.0
    )

    suspend fun fetchForCity(cityQuery: String): WeatherFetchResult = withContext(Dispatchers.IO) {
        val cleanCity = cityQuery.trim().ifBlank { "Berlin" }
        val (resolvedName, lat, lon) = geocodeCity(cleanCity)
        fetchForecastForLocation(resolvedName, lat, lon)
    }

    @Suppress("DEPRECATION")
    suspend fun fetchForCoordinates(context: Context, lat: Double, lon: Double): WeatherFetchResult = withContext(Dispatchers.IO) {
        val resolvedName = runCatching {
            val geocoder = Geocoder(context, Locale.GERMANY)
            val list = geocoder.getFromLocation(lat, lon, 1)
            val addr = list?.firstOrNull()
            addr?.locality
                ?: addr?.subAdminArea
                ?: addr?.adminArea
                ?: addr?.featureName
        }.getOrNull()?.takeIf { it.isNotBlank() }
            ?: String.format(Locale.US, "GPS %.2f, %.2f", lat, lon)
        fetchForecastForLocation(resolvedName, lat, lon)
    }

    @SuppressLint("MissingPermission")
    fun resolveDeviceLocation(context: Context): Pair<Double, Double>? {
        val hasFine = ContextCompat.checkSelfPermission(context, Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED
        val hasCoarse = ContextCompat.checkSelfPermission(context, Manifest.permission.ACCESS_COARSE_LOCATION) == PackageManager.PERMISSION_GRANTED
        if (!hasFine && !hasCoarse) return null

        val lm = context.getSystemService(Context.LOCATION_SERVICE) as? LocationManager ?: return null
        val providers = buildList {
            if (hasFine) add(LocationManager.GPS_PROVIDER)
            add(LocationManager.NETWORK_PROVIDER)
            add(LocationManager.PASSIVE_PROVIDER)
        }
        var best: Location? = null
        for (p in providers) {
            val loc = runCatching { lm.getLastKnownLocation(p) }.getOrNull() ?: continue
            if (best == null || loc.time > best.time) {
                best = loc
            }
        }
        return best?.let { it.latitude to it.longitude }
    }

    private fun fetchForecastForLocation(resolvedName: String, lat: Double, lon: Double): WeatherFetchResult {
        val forecastUrl = "https://api.open-meteo.com/v1/forecast" +
            "?latitude=$lat&longitude=$lon" +
            "&current=temperature_2m,weather_code,wind_speed_10m,wind_direction_10m,pressure_msl" +
            "&hourly=temperature_2m,weather_code" +
            "&daily=weather_code,temperature_2m_max,temperature_2m_min,sunrise,sunset" +
            "&timeformat=unixtime&timezone=auto&forecast_days=8"

        val root = JSONObject(httpGet(forecastUrl))
        val currentObj = root.getJSONObject("current")
        val dailyObj = root.getJSONObject("daily")
        val hourlyObj = root.optJSONObject("hourly")

        val tempC = currentObj.optDouble("temperature_2m", 0.0).roundToInt()
        val wmo = currentObj.optInt("weather_code", 0)
        val windKmh = currentObj.optDouble("wind_speed_10m", 0.0)
        val windDeg = currentObj.optInt("wind_direction_10m", 0)
        val pressureHpa = currentObj.optDouble("pressure_msl", 1013.25)

        val times = dailyObj.optJSONArray("time")
        val codes = dailyObj.optJSONArray("weather_code")
        val maxArr = dailyObj.optJSONArray("temperature_2m_max")
        val minArr = dailyObj.optJSONArray("temperature_2m_min")
        val sunriseArr = dailyObj.optJSONArray("sunrise")
        val sunsetArr = dailyObj.optJSONArray("sunset")

        val nowMs = System.currentTimeMillis()
        val nowSec = (nowMs / 1000L).toInt()

        val forecastItems = ArrayList<WatchWeather.DailyForecastItem>()
        val forecastSnapshots = ArrayList<WeatherForecastSnapshot>()
        val count = minOf(times?.length() ?: 0, 8)
        for (i in 0 until count) {
            val tsSec = times?.optLong(i, 0L)?.toInt() ?: 0
            val dayWmo = codes?.optInt(i, wmo) ?: wmo
            val hi = maxArr?.optDouble(i, tempC.toDouble())?.roundToInt() ?: tempC
            val lo = minArr?.optDouble(i, tempC.toDouble())?.roundToInt() ?: tempC
            val sr = sunriseArr?.optLong(i, 0L)?.toInt() ?: 0
            val ss = sunsetArr?.optLong(i, 0L)?.toInt() ?: 0
            forecastItems.add(
                WatchWeather.DailyForecastItem(
                    timestampSec = tsSec,
                    weatherIcon = WatchWeather.mapWmoToHuaweiIcon(dayWmo),
                    highTempC = hi,
                    lowTempC = lo,
                    sunriseSec = sr,
                    sunsetSec = ss
                )
            )
            forecastSnapshots.add(
                WeatherForecastSnapshot(
                    timestampSec = tsSec,
                    wmoCode = dayWmo,
                    highC = hi,
                    lowC = lo
                )
            )
        }

        val hourlyItems = ArrayList<WatchWeather.HourlyForecastItem>()
        if (hourlyObj != null) {
            val hTimes = hourlyObj.optJSONArray("time")
            val hTemps = hourlyObj.optJSONArray("temperature_2m")
            val hCodes = hourlyObj.optJSONArray("weather_code")
            val hLen = hTimes?.length() ?: 0
            for (i in 0 until hLen) {
                val hTs = hTimes?.optLong(i, 0L)?.toInt() ?: 0
                if (hTs < nowSec - 1800) continue
                val hTemp = hTemps?.optDouble(i, tempC.toDouble())?.roundToInt() ?: tempC
                val hWmo = hCodes?.optInt(i, wmo) ?: wmo
                hourlyItems.add(
                    WatchWeather.HourlyForecastItem(
                        timestampSec = hTs,
                        weatherIcon = WatchWeather.mapWmoToHuaweiIcon(hWmo),
                        tempC = hTemp
                    )
                )
                if (hourlyItems.size >= 24) break
            }
        }

        val todayHigh = forecastItems.firstOrNull()?.highTempC ?: tempC
        val todayLow = forecastItems.firstOrNull()?.lowTempC ?: tempC

        val payload = WatchWeather.CurrentWeatherPayload(
            cityName = resolvedName,
            currentTempC = tempC,
            highTempC = todayHigh,
            lowTempC = todayLow,
            weatherIcon = WatchWeather.mapWmoToHuaweiIcon(wmo),
            windDirection = WatchWeather.windDegreesToHuaweiDirection(windDeg),
            windLevel = WatchWeather.windKmhToBeaufort(windKmh),
            airQualityIndexLevel = 1,
            pressureHpa = pressureHpa,
            temperatureUnit = 0,
            observationTimeSec = nowSec
        )

        val snapshot = WeatherSnapshot(
            city = resolvedName,
            temperatureC = tempC,
            highC = todayHigh,
            lowC = todayLow,
            wmoCode = wmo,
            windKmh = windKmh,
            windDeg = windDeg,
            forecastDays = forecastSnapshots,
            updatedAtMs = nowMs
        )

        return WeatherFetchResult(payload, forecastItems, hourlyItems, snapshot, lat, lon)
    }

    private fun geocodeCity(city: String): Triple<String, Double, Double> {
        return runCatching {
            val encoded = URLEncoder.encode(city, "UTF-8")
            val geoUrl = "https://geocoding-api.open-meteo.com/v1/search?name=$encoded&count=1&language=de&format=json"
            val geo = JSONObject(httpGet(geoUrl))
            val first = geo.optJSONArray("results")?.optJSONObject(0)
            if (first != null) {
                Triple(
                    first.optString("name", city),
                    first.getDouble("latitude"),
                    first.getDouble("longitude")
                )
            } else {
                Triple("Berlin", 52.52, 13.405)
            }
        }.getOrElse {
            Triple("Berlin", 52.52, 13.405)
        }
    }

    private fun httpGet(urlStr: String): String {
        val conn = (URL(urlStr).openConnection() as HttpURLConnection).apply {
            connectTimeout = 8_000
            readTimeout = 8_000
            requestMethod = "GET"
            setRequestProperty("User-Agent", "BeyondGlanceWatch/1.3")
        }
        return try {
            val code = conn.responseCode
            val stream = if (code in 200..299) conn.inputStream else conn.errorStream
            val body = stream?.bufferedReader(Charsets.UTF_8)?.use { it.readText() }.orEmpty()
            if (code !in 200..299) {
                throw IllegalStateException("HTTP $code")
            }
            body
        } finally {
            conn.disconnect()
        }
    }
}
