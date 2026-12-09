package com.jarvis.assistant

import android.content.Context
import android.content.Intent
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraManager
import android.net.Uri
import android.provider.AlarmClock
import android.provider.ContactsContract
import android.provider.MediaStore
import android.provider.Settings
import java.text.Normalizer
import java.time.LocalDate
import java.time.LocalTime
import java.time.format.DateTimeFormatter
import java.util.Locale

object CommandProcessor {

    const val UNKNOWN = "__UNKNOWN__"

    private var torchOn = false

    private val openCommand = Regex(
        "^(?:jarvis )?(?:abri|abre|abrir|abrime|abreme) " +
            "(?:(?:la|el|los|las) )?(?:(?:app|aplicacion) (?:de )?)?(.+)$"
    )
    private val alarmCommand = Regex(
        "alarma(?: para| a)?(?: las?)? (\\d{1,2})(?: (?:y )?(\\d{2}|media|cuarto))?"
    )
    private val durationPart = Regex("(\\d{1,4}) (segundos?|minutos?|horas?)")
    private val callCommand = Regex(
        "^(?:jarvis )?(?:llama|llamar|llame|marca|marcar) (?:a |al |a la )?(.+)$"
    )
    private val mapCommand = Regex(
        "^(?:jarvis )?(?:como llego a|como llegar a|llevame a|navega a|navegar a|ruta a|mapa de) (.+)$"
    )
    private val searchCommand = Regex(
        "^(?:jarvis )?(?:busca|buscar|busque|googlea) (.+)$"
    )

    private val torchOff = setOf("apaga", "apague", "apagar", "desactiva", "desactive")
    private val torchOnWords = setOf(
        "enciende", "encende", "encienda", "encender", "prende", "prenda",
        "prender", "activa", "active", "abri", "abre"
    )
    private val dateQuestions = setOf(
        "que dia es hoy", "que dia es", "que fecha es hoy", "que fecha es", "fecha"
    )

    fun process(context: Context, input: String): String {
        val text = normalize(input)
        val words = text.split(" ")
                ExtraCommands.process(context, input)?.let { return it }
        val alarmMatch = alarmCommand.find(text)
        val callMatch = callCommand.find(text)
        val mapMatch = mapCommand.find(text)
        val searchMatch = searchCommand.find(text)
        val openMatch = openCommand.find(text)

        return when {
            "linterna" in words -> torch(context, words)
            "temporizador" in words || "timer" in words -> timer(context, text)
            alarmMatch != null -> setAlarm(context, text, alarmMatch)
            callMatch != null -> CallHelper.call(context, callMatch.groupValues[1])
            mapMatch != null -> maps(context, mapMatch.groupValues[1])
            searchMatch != null -> search(context, searchMatch.groupValues[1])
            text.startsWith("ajustes") || text.startsWith("configuracion") -> open(context, text)
            openMatch != null -> open(context, openMatch.groupValues[1])
            text == "hola" || text == "hola jarvis" -> "Hola. ¿En qué puedo asistirle?"
            text == "que hora es" || text == "hora" ->
                "Son las " + LocalTime.now().format(DateTimeFormatter.ofPattern("HH:mm"))
            text in dateQuestions ->
                "Hoy es " + LocalDate.now().format(
                    DateTimeFormatter.ofPattern("EEEE d 'de' MMMM 'de' yyyy", Locale("es", "AR"))
                )
            else -> UNKNOWN
        }
    }

    private fun normalize(value: String): String =
        Normalizer.normalize(value.lowercase(), Normalizer.Form.NFD)
            .replace(Regex("\\p{Mn}+"), "")
            .replace(Regex("[^a-z0-9 ]"), " ")
            .replace(Regex("\\s+"), " ")
            .trim()
            .removeSuffix(" por favor")
            .removePrefix("por favor ")

    // ---------- Linterna ----------

    private fun torch(context: Context, words: List<String>): String {
        val target = when {
            words.any { it in torchOff } -> false
            words.any { it in torchOnWords } -> true
            else -> !torchOn
        }
        return try {
            val manager = context.getSystemService(Context.CAMERA_SERVICE) as CameraManager
            val id = manager.cameraIdList.firstOrNull {
                manager.getCameraCharacteristics(it)
                    .get(CameraCharacteristics.FLASH_INFO_AVAILABLE) == true
            } ?: return "Este teléfono no tiene linterna."
            manager.setTorchMode(id, target)
            torchOn = target
            if (target) "Linterna encendida." else "Linterna apagada."
        } catch (e: Exception) {
            "No pude controlar la linterna."
        }
    }

    // ---------- Alarma y temporizador ----------

    private fun setAlarm(context: Context, text: String, match: MatchResult): String {
        var hour = match.groupValues[1].toInt()
        val extra = match.groupValues[2]
        val minute = when {
            extra.isEmpty() -> 0
            extra == "media" -> 30
            extra == "cuarto" -> 15
            else -> extra.toInt()
        }

        val afternoon = "de la tarde" in text || "de la noche" in text
        val morning = "de la manana" in text || "de la madrugada" in text
        if (afternoon && hour < 12) hour += 12
        if (morning && hour == 12) hour = 0
        if ("de la noche" in text && hour == 12) hour = 0

        if (hour !in 0..23 || minute !in 0..59) {
            return "No entendí la hora. Pruebe con: alarma a las 7 y media."
        }

        val intent = Intent(AlarmClock.ACTION_SET_ALARM)
            .putExtra(AlarmClock.EXTRA_HOUR, hour)
            .putExtra(AlarmClock.EXTRA_MINUTES, minute)
            .putExtra(AlarmClock.EXTRA_MESSAGE, "J.A.R.V.I.S.")
            .putExtra(AlarmClock.EXTRA_SKIP_UI, true)

        return try {
            context.startActivity(intent)
            "Alarma configurada para las " + String.format(Locale.US, "%02d:%02d", hour, minute) + "."
        } catch (e: Exception) {
            "No pude configurar la alarma."
        }
    }

    private fun timer(context: Context, text: String): String {
        var seconds = if ("media hora" in text) 1800 else 0
        for (part in durationPart.findAll(text)) {
            val number = part.groupValues[1].toInt()
            val unit = part.groupValues[2]
            seconds += when {
                unit.startsWith("hora") -> number * 3600
                unit.startsWith("min") -> number * 60
                else -> number
            }
        }
        if (seconds !in 1..86400) {
            return "Indíqueme la duración. Por ejemplo: temporizador de 10 minutos."
        }

        val intent = Intent(AlarmClock.ACTION_SET_TIMER)
            .putExtra(AlarmClock.EXTRA_LENGTH, seconds)
            .putExtra(AlarmClock.EXTRA_MESSAGE, "J.A.R.V.I.S.")
            .putExtra(AlarmClock.EXTRA_SKIP_UI, true)

        return try {
            context.startActivity(intent)
            "Temporizador de ${describe(seconds)} en marcha."
        } catch (e: Exception) {
            "No pude configurar el temporizador."
        }
    }

    private fun describe(total: Int): String {
        val parts = mutableListOf<String>()
        val hours = total / 3600
        val minutes = total % 3600 / 60
        val seconds = total % 60
        if (hours > 0) parts.add(if (hours == 1) "1 hora" else "$hours horas")
        if (minutes > 0) parts.add(if (minutes == 1) "1 minuto" else "$minutes minutos")
        if (seconds > 0) parts.add(if (seconds == 1) "1 segundo" else "$seconds segundos")
        return parts.joinToString(" y ")
    }

    // ---------- Llamadas, mapas y búsquedas ----------

    private fun call(context: Context, target: String): String {
        val digits = target.replace(" ", "")
        if (digits.length >= 3 && digits.all { it.isDigit() }) {
            return launchFirst(
                context,
                "Abriendo el marcador con el número $digits.",
                "No pude abrir el marcador.",
                Intent(Intent.ACTION_DIAL, Uri.parse("tel:$digits"))
            )
        }
        val filter = Intent("com.android.contacts.action.FILTER_CONTACTS")
            .putExtra("com.android.contacts.extra.FILTER_TEXT", target)
        val list = Intent(Intent.ACTION_VIEW, ContactsContract.Contacts.CONTENT_URI)
        return launchFirst(
            context,
            "Abriendo sus contactos. Busque a $target para llamarle.",
            "No pude abrir los contactos.",
            filter,
            list
        )
    }

    private fun maps(context: Context, place: String): String =
        launchFirst(
            context,
            "Abriendo el mapa para $place.",
            "No pude abrir el mapa.",
            Intent(Intent.ACTION_VIEW, Uri.parse("geo:0,0?q=" + Uri.encode(place))),
            Intent(
                Intent.ACTION_VIEW,
                Uri.parse("https://www.google.com/maps/search/?api=1&query=" + Uri.encode(place))
            )
        )

    private fun search(context: Context, rawQuery: String): String {
        return if (rawQuery.endsWith(" en youtube")) {
            val query = rawQuery.removeSuffix(" en youtube")
            launchFirst(
                context,
                "Buscando $query en YouTube.",
                "No pude abrir YouTube.",
                Intent(
                    Intent.ACTION_VIEW,
                    Uri.parse("https://www.youtube.com/results?search_query=" + Uri.encode(query))
                )
            )
        } else {
            val query = rawQuery.removePrefix("en google ").removeSuffix(" en google")
            launchFirst(
                context,
                "Buscando $query en Google.",
                "No pude abrir el navegador.",
                Intent(
                    Intent.ACTION_VIEW,
                    Uri.parse("https://www.google.com/search?q=" + Uri.encode(query))
                )
            )
        }
    }

    // ---------- Ajustes y aplicaciones ----------

    private fun settingsIntent(name: String): Intent? = when (name) {
        "wifi", "wi fi", "internet" -> Intent(Settings.ACTION_WIFI_SETTINGS)
        "bluetooth" -> Intent(Settings.ACTION_BLUETOOTH_SETTINGS)
        "brillo", "pantalla" -> Intent(Settings.ACTION_DISPLAY_SETTINGS)
        "sonido", "volumen" -> Intent(Settings.ACTION_SOUND_SETTINGS)
        "bateria" -> Intent(Intent.ACTION_POWER_USAGE_SUMMARY)
        "ubicacion", "gps" -> Intent(Settings.ACTION_LOCATION_SOURCE_SETTINGS)
        "modo avion" -> Intent(Settings.ACTION_AIRPLANE_MODE_SETTINGS)
        "redes", "datos", "datos moviles" -> Intent(Settings.ACTION_WIRELESS_SETTINGS)
        "ajustes", "configuracion" -> Intent(Settings.ACTION_SETTINGS)
        else -> null
    }

    private fun open(context: Context, name: String): String {
        if (name == "camara") {
            return launch(context, Intent(MediaStore.INTENT_ACTION_STILL_IMAGE_CAMERA), "la cámara")
        }

        val setting = name.replace(Regex("^(?:ajustes|configuracion) (?:de(?:l)? )?"), "")
        val settings = settingsIntent(setting)
        if (settings != null) {
            val label = if (setting == "ajustes" || setting == "configuracion") {
                "los ajustes"
            } else {
                "los ajustes de $setting"
            }
            return launch(context, settings, label)
        }

        val manager = context.packageManager
        val query = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
        val apps = manager.queryIntentActivities(query, 0).map {
            it.loadLabel(manager).toString() to it.activityInfo.packageName
        }

        val app = apps.firstOrNull { normalize(it.first) == name }
            ?: apps.firstOrNull { name.length >= 3 && normalize(it.first).startsWith(name) }
            ?: return "No encontré la aplicación $name."

        val intent = manager.getLaunchIntentForPackage(app.second)
            ?: return "No puedo abrir ${app.first}."

        return launch(context, intent, app.first)
    }

    private fun launch(context: Context, intent: Intent, label: String): String =
        try {
            context.startActivity(intent)
            "Abriendo $label."
        } catch (e: Exception) {
            "No pude abrir $label."
        }

    private fun launchFirst(
        context: Context,
        ok: String,
        fail: String,
        vararg intents: Intent
    ): String {
        for (intent in intents) {
            try {
                context.startActivity(intent)
                return ok
            } catch (e: Exception) {
                // Se prueba la siguiente opción.
            }
        }
        return fail
    }
}
