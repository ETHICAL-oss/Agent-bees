package com.agentbee.app.ai.online

import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.net.Uri
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONObject
import java.util.concurrent.TimeUnit

class OnlineSearchClient(private val context: Context) {

    private val client = OkHttpClient.Builder()
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(20, TimeUnit.SECONDS)
        .build()

    fun isOnline(): Boolean {
        val cm = context.getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager
        val net = cm.activeNetwork ?: return false
        val caps = cm.getNetworkCapabilities(net) ?: return false
        return caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
    }

    suspend fun fetchLiveWeather(
        cityQuery: String?,
        deviceLat: Double?,
        deviceLon: Double?
    ): Result<String> = withContext(Dispatchers.IO) {
        if (!isOnline()) {
            return@withContext Result.failure(
                IllegalStateException("Internet connection is required for quick weather search.")
            )
        }

        try {
            var lat = deviceLat
            var lon = deviceLon
            var resolvedPlace = "Your current location"

            if (!cityQuery.isNullOrBlank()) {
                val geoUrl = "https://geocoding-api.open-meteo.com/v1/search?name=${Uri.encode(cityQuery.trim())}&count=1&language=en&format=json"
                val geoReq = Request.Builder().url(geoUrl).build()
                client.newCall(geoReq).execute().use { resp ->
                    if (resp.isSuccessful) {
                        val json = JSONObject(resp.body?.string().orEmpty())
                        val first = json.optJSONArray("results")?.optJSONObject(0)
                        if (first != null) {
                            lat = first.getDouble("latitude")
                            lon = first.getDouble("longitude")
                            val name = first.optString("name", cityQuery)
                            val country = first.optString("country", "")
                            resolvedPlace = if (country.isNotBlank()) "$name, $country" else name
                        }
                    }
                }
            }

            if (lat == null || lon == null) {
                return@withContext Result.failure(
                    IllegalStateException("Location access is needed for local weather, or specify a city like 'weather in Tokyo'.")
                )
            }

            val weatherUrl =
                "https://api.open-meteo.com/v1/forecast?latitude=$lat&longitude=$lon" +
                    "&current=temperature_2m,relative_humidity_2m,apparent_temperature,weather_code,wind_speed_10m" +
                    "&daily=temperature_2m_max,temperature_2m_min,precipitation_probability_max&timezone=auto&forecast_days=2"

            val weatherReq = Request.Builder().url(weatherUrl).build()
            client.newCall(weatherReq).execute().use { resp ->
                if (!resp.isSuccessful) {
                    return@withContext Result.failure(RuntimeException("Weather service HTTP ${resp.code}"))
                }
                val root = JSONObject(resp.body?.string().orEmpty())
                val current = root.getJSONObject("current")
                val tempC = current.optDouble("temperature_2m", Double.NaN)
                val feelsC = current.optDouble("apparent_temperature", Double.NaN)
                val humidity = current.optInt("relative_humidity_2m")
                val wind = current.optDouble("wind_speed_10m", 0.0)
                val code = current.optInt("weather_code")
                val daily = root.optJSONObject("daily")
                val maxT = daily?.optJSONArray("temperature_2m_max")?.optDouble(0, Double.NaN) ?: Double.NaN
                val minT = daily?.optJSONArray("temperature_2m_min")?.optDouble(0, Double.NaN) ?: Double.NaN
                val rainArr = daily?.optJSONArray("precipitation_probability_max")
                val rainChance = if (rainArr != null && rainArr.length() > 0) rainArr.optInt(0, -1) else -1

                val condition = describeWmoCode(code)
                val summary = buildString {
                    append("Weather for $resolvedPlace:\n")
                    append("• Condition: $condition\n")
                    if (!tempC.isNaN()) {
                        append("• Temperature: ${tempC}°C")
                        if (!feelsC.isNaN()) append(" (Feels like ${feelsC}°C)")
                        append("\n")
                    }
                    append("• Humidity: $humidity% · Wind: ${wind} km/h")
                    if (!minT.isNaN() && !maxT.isNaN()) {
                        append("\n• Today's Range: ${minT}°C – ${maxT}°C")
                    }
                    if (rainChance >= 0) {
                        append(" · Rain Chance: $rainChance%")
                    }
                }
                Result.success(summary)
            }
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    suspend fun searchWebQuick(query: String): Result<String> = withContext(Dispatchers.IO) {
        if (!isOnline()) {
            return@withContext Result.failure(
                IllegalStateException("Internet connection is required to search the web.")
            )
        }
        val encoded = Uri.encode(query.trim())
        val searchUrl = "https://www.google.com/search?q=$encoded"
        try {
            val ddgUrl = "https://api.duckduckgo.com/?q=$encoded&format=json&no_html=1&skip_disambig=1"
            val req = Request.Builder().url(ddgUrl).header("User-Agent", "AgentBeeAndroid/1.0").build()
            client.newCall(req).execute().use { resp ->
                val raw = resp.body?.string().orEmpty()
                val json = if (resp.isSuccessful && raw.startsWith("{")) JSONObject(raw) else JSONObject()
                val abstractText = json.optString("AbstractText", "").trim()
                val heading = json.optString("Heading", "").trim()
                val abstractUrl = json.optString("AbstractURL", "").trim()

                val reply = buildString {
                    if (abstractText.isNotBlank()) {
                        if (heading.isNotBlank()) append("$heading\n")
                        append(abstractText)
                        if (abstractUrl.isNotBlank()) append("\nSource: $abstractUrl")
                        append("\n\nFull Web Results: $searchUrl")
                    } else {
                        append("Opened web search results for \"$query\":\n$searchUrl")
                    }
                }
                Result.success(reply)
            }
        } catch (e: Exception) {
            Result.success("Web search link for \"$query\": $searchUrl")
        }
    }

    private fun describeWmoCode(code: Int): String = when (code) {
        0 -> "Clear sky"
        1, 2 -> "Partly cloudy"
        3 -> "Overcast"
        45, 48 -> "Foggy"
        51, 53, 55 -> "Drizzle"
        61, 63, 65 -> "Rain"
        71, 73, 75 -> "Snow"
        80, 81, 82 -> "Rain showers"
        95, 96, 99 -> "Thunderstorm"
        else -> "Mixed conditions (WMO $code)"
    }
}
