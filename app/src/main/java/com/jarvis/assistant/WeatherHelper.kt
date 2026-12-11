package com.jarvis.assistant

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.location.Location
import android.location.LocationListener
import android.location.LocationManager
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.text.Normalizer

/** Clima con Open-Meteo (gratis, sin clave) usando la ubicación del teléfono. */
object WeatherHelper {

    val LOCATION_PERMISSIONS = arrayOf(
        Manifest.permission.ACCESS_COARSE_LOCATION,
        Manifest.permission.ACCESS_FINE_LOCATION
    )

    private val weatherQuestion = Regex(
        "\\b(?:clima|pronostico|temperatura|llover|llovera|llueve|lluvia|paraguas|" +
            "que tiempo (?:hace|hara)|como (?:esta|va a estar|estara) el tiempo|" +
            "el tiempo (?:hoy|manana|de hoy|de manana|en)|hace (?:calor|frio)|hara (?:calor|frio))\\b"
    )
    private val rainWords = Regex("\\b(?:llover|llovera|llueve|lluvia|paraguas)\\b")
    private val dayAfterTomorrow = Regex("\\bpasado manana\\b")
    private val tomorrow = Regex("(?<!de la )\\bmanana\\b")
    private val cityPattern = Regex("\\ben ((?:[a-z]+ ?)+)")
    private val notCity = setOf(
        "este", "esta", "ese", "esa", "estos", "estas", "mi", "el", "la", "los", "las",
        "casa", "ahora", "un", "una", "lo", "hoy", "manana", "cuanto", "donde"
    )
    private val cityStops = setOf("hoy", "manana", "ahora", "esta", "este", "por", "para", "y", "o")

    private val mainHandler = Handler(Looper.getMainLooper())

    fun isWeatherQuestion(text: String): Boolean {
        val f = fold(text)
        if ("bateria" in f) return false
        return weatherQuestion.containsMatchIn(f)
    }

    /** True si hay que usar el GPS (no se nombró otra ciudad). */
    fun needsLocation(text: String): Boolean = cityFrom(text) == null

    fun hasLocationPermission(context: Context): Boolean =
        context.checkSelfPermission(Manifest.permission.ACCESS_COARSE_LOCATION) ==
            PackageManager.PERMISSION_GRANTED ||
            context.checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION) ==
            PackageManager.PERMISSION_GRANTED

    /** Consulta el clima y entrega la respuesta (siempre en el hilo principal). */
    fun report(context: Context, text: String, onDone: (String) -> Unit) {
        val f = fold(text)
        val day = when {
            dayAfterTomorrow.containsMatchIn(f) -> 2
            tomorrow.containsMatchIn(f) -> 1
            else -> 0
        }
        val rain = rainWords.containsMatchIn(f)
        val city = cityFrom(text)

        if (city != null) {
            runInBackground(onDone) {
                val place = geocode(city) ?: return@runInBackground "No encontré la ciudad $city."
                forecast(place.lat, place.lon, "en ${place.name}", day, rain)
            }
            return
        }

        if (!AppState.visible) {
            // Con la app en segundo plano Android no entrega la ubicación: se usa la última guardada.
            val saved = savedLocation(context)
            if (saved == null) {
                onDone(
                    "Todavía no tengo una ubicación guardada. " +
                        "Pídame el clima una vez con la aplicación abierta."
                )
            } else {
                runInBackground(onDone) {
                    forecast(saved.latitude, saved.longitude, "en su ubicación", day, rain)
                }
            }
            return
        }

        locate(context) { location ->
            if (location != null) saveLocation(context, location)
            if (location == null) {
                onDone(
                    "No pude obtener su ubicación. " +
                        "Verifique que la ubicación del teléfono esté activada."
                )
            } else {
                runInBackground(onDone) {
                    forecast(location.latitude, location.longitude, "en su ubicación", day, rain)
                }
            }
        }
    }

    // ---------- Ubicación ----------

    private fun saveLocation(context: Context, location: Location) {
        context.getSharedPreferences("jarvis", Context.MODE_PRIVATE).edit()
            .putString("last_lat", location.latitude.toString())
            .putString("last_lon", location.longitude.toString())
            .apply()
    }

    private fun savedLocation(context: Context): Location? {
        val prefs = context.getSharedPreferences("jarvis", Context.MODE_PRIVATE)
        val lat = prefs.getString("last_lat", null)?.toDoubleOrNull() ?: return null
        val lon = prefs.getString("last_lon", null)?.toDoubleOrNull() ?: return null
        val location = Location("guardada")
        location.latitude = lat
        location.longitude = lon
        return location
    }

    @Suppress("DEPRECATION")
    private fun locate(context: Context, done: (Location?) -> Unit) {
        val manager = context.getSystemService(Context.LOCATION_SERVICE) as LocationManager

        var best: Location? = null
        for (provider in listOf(
            LocationManager.NETWORK_PROVIDER,
            LocationManager.GPS_PROVIDER,
            LocationManager.PASSIVE_PROVIDER
        )) {
            try {
                val last = manager.getLastKnownLocation(provider)
                if (last != null && (best == null || last.time > best.time)) best = last
            } catch (e: Exception) {
                // Proveedor no disponible o sin permiso.
            }
        }

        val lastKnown = best
        val twelveHours = 12L * 60 * 60 * 1000
        if (lastKnown != null && System.currentTimeMillis() - lastKnown.time < twelveHours) {
            done(lastKnown)
            return
        }

        val provider = when {
            manager.isProviderEnabled(LocationManager.NETWORK_PROVIDER) ->
                LocationManager.NETWORK_PROVIDER
            manager.isProviderEnabled(LocationManager.GPS_PROVIDER) ->
                LocationManager.GPS_PROVIDER
            else -> null
        }
        if (provider == null) {
            done(lastKnown)
            return
        }

        var finished = false
        val listener = object : LocationListener {
            override fun onLocationChanged(location: Location) {
                if (finished) return
                finished = true
                done(location)
            }

            override fun onStatusChanged(provider: String?, status: Int, extras: Bundle?) {}
            override fun onProviderEnabled(provider: String) {}
            override fun onProviderDisabled(provider: String) {}
        }

        try {
            manager.requestSingleUpdate(provider, listener, Looper.getMainLooper())
        } catch (e: Exception) {
            done(lastKnown)
            return
        }

        // Si en 20 segundos no llega nada, se usa lo último conocido.
        mainHandler.postDelayed({
            if (!finished) {
                finished = true
                try {
                    manager.removeUpdates(listener)
                } catch (e: Exception) {
                    // Nada que hacer.
                }
                done(lastKnown)
            }
        }, 20000)
    }

    // ---------- Red ----------

    private class Place(val name: String, val lat: Double, val lon: Double)

    private fun runInBackground(onDone: (String) -> Unit, work: () -> String) {
        Thread {
            val answer = try {
                work()
            } catch (e: Exception) {
                "No pude consultar el clima. Verifique su conexión a internet."
            }
            mainHandler.post { onDone(answer) }
        }.start()
    }

    private fun httpGet(address: String): String {
        val connection = URL(address).openConnection() as HttpURLConnection
        connection.connectTimeout = 10000
        connection.readTimeout = 10000
        try {
            return connection.inputStream.bufferedReader().use { it.readText() }
        } finally {
            connection.disconnect()
        }
    }

    private fun geocode(city: String): Place? {
        val query = URLEncoder.encode(city, "UTF-8")
        val json = JSONObject(
            httpGet(
                "https://geocoding-api.open-meteo.com/v1/search" +
                    "?name=$query&count=5&language=es&format=json"
            )
        )
        val results = json.optJSONArray("results") ?: return null
        if (results.length() == 0) return null

        // Se prefiere una ciudad de Argentina si hay varias con el mismo nombre.
        var chosen = results.getJSONObject(0)
        for (i in 0 until results.length()) {
            val item = results.getJSONObject(i)
            if (item.optString("country_code") == "AR") {
                chosen = item
                break
            }
        }
        return Place(
            chosen.optString("name", city),
            chosen.getDouble("latitude"),
            chosen.getDouble("longitude")
        )
    }

    private fun forecast(lat: Double, lon: Double, where: String, day: Int, rain: Boolean): String {
        val json = JSONObject(
            httpGet(
                "https://api.open-meteo.com/v1/forecast?latitude=$lat&longitude=$lon" +
                    "&current=temperature_2m,apparent_temperature,relative_humidity_2m," +
                    "weather_code,wind_speed_10m" +
                    "&daily=weather_code,temperature_2m_max,temperature_2m_min," +
                    "precipitation_probability_max" +
                    "&timezone=auto&forecast_days=3"
            )
        )
        val current = json.getJSONObject("current")
        val daily = json.getJSONObject("daily")

        val max = Math.round(daily.getJSONArray("temperature_2m_max").getDouble(day)).toInt()
        val min = Math.round(daily.getJSONArray("temperature_2m_min").getDouble(day)).toInt()
        val chance = daily.getJSONArray("precipitation_probability_max").optInt(day, 0)
        val dayCondition = describe(daily.getJSONArray("weather_code").getInt(day))

        val label = when (day) {
            0 -> "Hoy"
            1 -> "Mañana"
            else -> "Pasado mañana"
        }
        val forecastText = "$label: $dayCondition, máxima de $max grados, " +
            "mínima de $min grados y $chance por ciento de probabilidad de lluvia."

        val rainText = if (chance >= 50) {
            "Sí, es probable que llueva."
        } else if (chance >= 20) {
            "Hay posibilidad de lluvia."
        } else {
            "No es probable que llueva."
        }

        if (day > 0) {
            val prefix = if (rain) "$rainText " else ""
            return "$prefix$label $where: ${forecastText.substringAfter(": ")}"
        }

        val temp = Math.round(current.getDouble("temperature_2m")).toInt()
        val feels = Math.round(current.getDouble("apparent_temperature")).toInt()
        val humidity = Math.round(current.getDouble("relative_humidity_2m")).toInt()
        val wind = Math.round(current.getDouble("wind_speed_10m")).toInt()
        val condition = describe(current.getInt("weather_code"))

        val now = "Ahora $where hay $temp grados, $condition. " +
            "Sensación térmica de $feels. Humedad del $humidity por ciento " +
            "y viento de $wind kilómetros por hora. "
        val prefix = if (rain) "$rainText " else ""
        return prefix + now + forecastText
    }

    private fun describe(code: Int): String = when (code) {
        0 -> "cielo despejado"
        1 -> "mayormente despejado"
        2 -> "parcialmente nublado"
        3 -> "nublado"
        45, 48 -> "niebla"
        51, 53, 55 -> "llovizna"
        56, 57 -> "llovizna helada"
        61 -> "lluvia débil"
        63 -> "lluvia moderada"
        65 -> "lluvia fuerte"
        66, 67 -> "lluvia helada"
        71, 73, 75, 77 -> "nevadas"
        80, 81, 82 -> "chubascos"
        85, 86 -> "nevadas intensas"
        95 -> "tormenta"
        96, 99 -> "tormenta con granizo"
        else -> "condiciones variables"
    }

    // ---------- Texto ----------

    private fun cityFrom(text: String): String? {
        val f = fold(text)
        val match = cityPattern.find(f) ?: return null
        val words = match.groupValues[1].trim().split(" ").filter { it.isNotEmpty() }
        if (words.isEmpty() || words[0] in notCity) return null

        val city = mutableListOf<String>()
        for (word in words) {
            if (word in cityStops) break
            city.add(word)
            if (city.size == 3) break
        }
        return if (city.isEmpty()) null else city.joinToString(" ")
    }

    private fun fold(value: String): String =
        Normalizer.normalize(value.lowercase(), Normalizer.Form.NFD)
            .replace(Regex("\\p{Mn}+"), "")
            .replace(Regex("[^a-z0-9 ]"), " ")
            .replace(Regex("\\s+"), " ")
            .trim()
}
