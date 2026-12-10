package com.jarvis.assistant

import android.content.Context
import android.content.Intent
import android.provider.AlarmClock
import org.json.JSONArray
import org.json.JSONObject
import java.text.Normalizer
import java.util.Calendar

/** Recordatorios (con el reloj del teléfono) y notas guardadas en el teléfono. */
object Notebook {

    private val reminderStart = Regex(
        "^(?:jarvis\\s+)?(?:recuerdame|recordame|recordarme|recuerdeme|avisame|avisarme|haceme acordar|hazme acordar)\\b"
    )

    private val relative = Regex(
        "\\b(?:en|dentro de) (media|\\d{1,3}|[a-z]+) (minutos?|horas?|segundos?)\\b"
    )

    private const val HOUR = "\\d{1,2}|una|dos|tres|cuatro|cinco|seis|siete|ocho|nueve|diez|once|doce"
    private val absolute = Regex(
        "\\ba las? ($HOUR)(?::(\\d{2})| y (media|cuarto|\\d{2}))?" +
            "(?: (?:de la|del|de) (manana|tarde|noche|madrugada))?\\b"
    )

    private val dayPart = Regex("\\b(?:esta|por la) (tarde|noche)\\b")
    private val tomorrow = Regex("(?<!de la )\\bmanana\\b")
    private val today = Regex("\\bhoy\\b")

    private val addNote = Regex(
        "^(?:jarvis\\s+)?(?:(?:anota|anotame|apunta|apuntame)(?:\\s+una nota)?|toma nota|tomar nota|" +
            "(?:crea|agrega|guarda|haz|hace)\\s+una nota|nota)(?:\\s+de)?(?:\\s+que)?\\s+(.+)$"
    )

    private val numberWords = mapOf(
        "un" to 1, "una" to 1, "dos" to 2, "tres" to 3, "cuatro" to 4, "cinco" to 5,
        "seis" to 6, "siete" to 7, "ocho" to 8, "nueve" to 9, "diez" to 10, "once" to 11,
        "doce" to 12, "quince" to 15, "veinte" to 20, "treinta" to 30, "cuarenta" to 40,
        "cincuenta" to 50, "sesenta" to 60
    )

    /** Devuelve la respuesta, o null si el texto no es un recordatorio ni una nota. */
    fun process(context: Context, input: String): String? {
        val folded = fold(input, keepColon = true)
        if (reminderStart.containsMatchIn(folded)) return reminder(context, input, folded)
        return notes(context, input)
    }

    // ---------- Recordatorios ----------

    private fun reminder(context: Context, original: String, f: String): String {
        val start = reminderStart.find(f)!!.range.last + 1
        val removed = mutableListOf<IntRange>()

        val rel = relative.find(f)
        val abs = absolute.find(f)

        var seconds = -1
        var hour = -1
        var minute = 0
        var rolled = false

        if (rel != null) {
            val token = rel.groupValues[1]
            val unit = rel.groupValues[2]
            val amount: Double? = if (token == "media") {
                if (unit.startsWith("hora")) 0.5 else null
            } else {
                (token.toIntOrNull() ?: numberWords[token])?.toDouble()
            }
            if (amount != null) {
                val perUnit = when {
                    unit.startsWith("hora") -> 3600
                    unit.startsWith("min") -> 60
                    else -> 1
                }
                seconds = Math.round(amount * perUnit).toInt()
                removed.add(rel.range)
            }
        }

        if (seconds < 0 && abs != null) {
            val h = abs.groupValues[1].toIntOrNull() ?: numberWords[abs.groupValues[1]] ?: -1
            var m = 0
            val colon = abs.groupValues[2]
            val after = abs.groupValues[3]
            if (colon.isNotEmpty()) {
                m = colon.toInt()
            } else if (after == "media") {
                m = 30
            } else if (after == "cuarto") {
                m = 15
            } else if (after.isNotEmpty()) {
                m = after.toInt()
            }

            var period = abs.groupValues[4]
            if (period.isEmpty()) {
                dayPart.find(f)?.let {
                    period = it.groupValues[1]
                    removed.add(it.range)
                }
            }

            var hh = h
            if ((period == "tarde" || period == "noche") && hh in 1..11) hh += 12
            if ((period == "noche" || period == "madrugada") && hh == 12) hh = 0

            if (hh !in 0..23 || m !in 0..59) {
                return "No entendí esa hora. Pruebe con: recuérdame a las 8 y media sacar la basura."
            }
            hour = hh
            minute = m
            removed.add(abs.range)
        }

        if (seconds < 0 && hour < 0) {
            return "¿Para cuándo? Diga, por ejemplo: recuérdame a las 8 sacar la basura, " +
                "o recuérdame en 10 minutos llamar a mamá."
        }

        val saidTomorrow = tomorrow.find(f)
        tomorrow.findAll(f).forEach { removed.add(it.range) }
        today.findAll(f).forEach { removed.add(it.range) }

        if (hour >= 0) {
            val now = Calendar.getInstance()
            val target = Calendar.getInstance().apply {
                set(Calendar.HOUR_OF_DAY, hour)
                set(Calendar.MINUTE, minute)
                set(Calendar.SECOND, 0)
                set(Calendar.MILLISECOND, 0)
            }
            val later = target.after(now)
            if (saidTomorrow != null && later) {
                return "Por ahora solo puedo programar la próxima vez que llegue esa hora. " +
                    "Como todavía no pasó hoy, pídamelo mañana o dígame una hora que ya haya pasado."
            }
            rolled = !later
        }

        val task = cleanTask(original, f, start, removed)

        return try {
            val intent = if (seconds >= 0) {
                if (seconds !in 1..86400) {
                    return "Los recordatorios por tiempo admiten hasta 24 horas."
                }
                Intent(AlarmClock.ACTION_SET_TIMER).apply {
                    putExtra(AlarmClock.EXTRA_LENGTH, seconds)
                    putExtra(AlarmClock.EXTRA_MESSAGE, task)
                    putExtra(AlarmClock.EXTRA_SKIP_UI, true)
                }
            } else {
                Intent(AlarmClock.ACTION_SET_ALARM).apply {
                    putExtra(AlarmClock.EXTRA_HOUR, hour)
                    putExtra(AlarmClock.EXTRA_MINUTES, minute)
                    putExtra(AlarmClock.EXTRA_MESSAGE, task)
                    putExtra(AlarmClock.EXTRA_SKIP_UI, true)
                }
            }
            intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            context.startActivity(intent)

            if (seconds >= 0) {
                "Listo. Le recordaré en ${describe(seconds)}: $task."
            } else {
                val time = String.format("%02d:%02d", hour, minute)
                val day = if (rolled) "mañana a las" else "a las"
                "Listo. Le recordaré $day $time: $task."
            }
        } catch (e: Exception) {
            "No pude programar el recordatorio."
        }
    }

    private fun describe(seconds: Int): String = when {
        seconds % 3600 == 0 -> {
            val h = seconds / 3600
            if (h == 1) "1 hora" else "$h horas"
        }
        seconds % 60 == 0 -> {
            val m = seconds / 60
            if (m == 1) "1 minuto" else "$m minutos"
        }
        else -> "$seconds segundos"
    }

    // Texto del recordatorio: lo que queda sin la orden ni la hora.
    private fun cleanTask(
        original: String,
        folded: String,
        start: Int,
        removed: List<IntRange>
    ): String {
        val chars = original.toCharArray()
        for (range in removed) {
            for (i in range) {
                if (i in chars.indices) chars[i] = ' '
            }
        }

        var text = String(chars).substring(start.coerceAtMost(chars.size))
            .replace(Regex("\\s+"), " ")
            .trim()
            .trim(',', '.', ':', ';', '!', '¡', '?', '¿', ' ')

        val connectors = setOf("que", "de", "para", "a")
        while (true) {
            val first = text.substringBefore(' ')
            if (text.contains(' ') && fold(first, keepColon = false).trim() in connectors) {
                text = text.substringAfter(' ').trim()
            } else {
                break
            }
        }

        if (text.isEmpty()) return "Recordatorio"
        return text.replaceFirstChar { it.uppercase() }
    }

    // ---------- Notas ----------

    private fun notes(context: Context, input: String): String? {
        val f = fold(input, keepColon = false)
        val prefs = context.getSharedPreferences("jarvis_notes", Context.MODE_PRIVATE)

        val add = addNote.find(f)
        if (add != null) {
            val range = add.groups[1]?.range ?: return null
            val body = input.substring(range.first, range.last + 1).trim()
            if (body.isEmpty()) return null

            val list = load(prefs.getString("list", "[]"))
            list.put(
                JSONObject()
                    .put("t", System.currentTimeMillis())
                    .put("x", body.replaceFirstChar { it.uppercase() })
            )
            prefs.edit().putString("list", list.toString()).apply()
            return "Anotado. Ahora tiene ${list.length()} ${if (list.length() == 1) "nota" else "notas"}."
        }

        val words = f.split(Regex("\\s+")).filter { it.isNotEmpty() }
        if ("notas" !in words && "nota" !in words) return null

        val deleteWords = setOf("borra", "borrar", "borrame", "elimina", "eliminar", "limpia")
        val readWords = setOf("mis", "lee", "leer", "leeme", "dime", "muestrame", "cuales", "cuantas", "revisa")

        if (words.any { it in deleteWords }) {
            val list = load(prefs.getString("list", "[]"))
            if (list.length() == 0) return "No tiene notas guardadas."
            return when {
                "todas" in words -> {
                    prefs.edit().putString("list", "[]").apply()
                    "Listo. Borré todas las notas."
                }
                "ultima" in words -> {
                    list.remove(list.length() - 1)
                    prefs.edit().putString("list", list.toString()).apply()
                    "Listo. Borré la última nota."
                }
                else -> "Diga: borra la última nota, o borra todas las notas."
            }
        }

        if (words.any { it in readWords }) {
            val list = load(prefs.getString("list", "[]"))
            if (list.length() == 0) return "No tiene notas guardadas."

            val total = list.length()
            val first = maxOf(0, total - 5)
            val lines = mutableListOf<String>()
            for (i in total - 1 downTo first) {
                val text = list.getJSONObject(i).optString("x")
                lines.add("Nota ${i + 1}: $text")
            }
            val header = if (total == 1) "Tiene 1 nota." else "Tiene $total notas. Las últimas:"
            return header + "\n" + lines.joinToString("\n")
        }

        return null
    }

    private fun load(raw: String?): JSONArray =
        try {
            JSONArray(raw ?: "[]")
        } catch (e: Exception) {
            JSONArray()
        }

    // Minúsculas y sin tildes, conservando el largo del texto original.
    private fun fold(value: String, keepColon: Boolean): String = buildString {
        for (c in value) {
            val base = Normalizer.normalize(c.toString(), Normalizer.Form.NFD)[0].lowercaseChar()
            val keep = base in 'a'..'z' || base in '0'..'9' || (keepColon && base == ':')
            append(if (keep) base else ' ')
        }
    }
}
