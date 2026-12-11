package com.jarvis.assistant

import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.media.AudioManager
import android.os.BatteryManager
import android.view.KeyEvent
import java.text.Normalizer

/** Estado de la música, compartido con VoiceManager para no cortarla al escuchar. */
object MusicState {
    /** True si el usuario pidió pausar: no hay que reanudarla sola. */
    @Volatile var userPaused = false

    /** Momento en que se pidió reproducir (la música tarda un instante en sonar). */
    @Volatile var requestedAt = 0L
}

/** Comandos extra: volumen, música, batería, calculadora, moneda y dado. */
object ExtraCommands {

    private val calc = Regex(
        "^(?:jarvis )?(?:cuanto es|cuanto da|cuanto son|calcula|calcular|calcule) (.+)$"
    )
    private val operation = Regex(
        "^\\s*(-?\\d+(?:[.,]\\d+)?)\\s*([+\\-*/])\\s*(-?\\d+(?:[.,]\\d+)?)\\s*$"
    )

    private val raiseWords = setOf("sube", "subi", "subir", "suba", "aumenta", "aumentar", "alza", "mas")
    private val lowerWords = setOf("baja", "bajar", "bajalo", "baje", "disminuye", "reduce", "menos")
    private val throwWords = setOf("tira", "tirar", "tire", "lanza", "lanzar", "lance", "arroja")
    private val musicWords = setOf("musica", "cancion", "tema", "reproduccion")

    /** Devuelve la respuesta, o null si el texto no es uno de estos comandos. */
    fun process(context: Context, input: String): String? {
        Notebook.process(context, input)?.let { return it }

        val text = fold(input)
        val words = text.split(" ")

        val calcMatch = calc.find(text)
        if (calcMatch != null) {
            val answer = calculate(input, calcMatch.groupValues[1])
            if (answer != null) return answer
        }

        return when {
            "volumen" in words -> volume(context, text, words)
            "bateria" in words && !words.contains("ajustes") &&
                words.any { it in setOf("cuanta", "que", "nivel", "tengo", "queda", "porcentaje") } ->
                battery(context)
            "moneda" in words && words.any { it in throwWords } ->
                if ((0..1).random() == 0) "Salió cara." else "Salió cruz."
            "dado" in words && words.any { it in throwWords } ->
                "Salió el ${(1..6).random()}."
            else -> media(context, text, words)
        }
    }

    // ---------- Volumen ----------

    private fun volume(context: Context, text: String, words: List<String>): String {
        val audio = context.getSystemService(Context.AUDIO_SERVICE) as AudioManager
        val max = audio.getStreamMaxVolume(AudioManager.STREAM_MUSIC)
        val number = Regex("\\d{1,3}").find(text)?.value?.toIntOrNull()

        return when {
            number != null -> {
                val percent = number.coerceIn(0, 100)
                val target = Math.round(max * percent / 100.0).toInt()
                audio.setStreamVolume(AudioManager.STREAM_MUSIC, target, AudioManager.FLAG_SHOW_UI)
                "Volumen al $percent por ciento."
            }
            "maximo" in words -> {
                audio.setStreamVolume(AudioManager.STREAM_MUSIC, max, AudioManager.FLAG_SHOW_UI)
                "Volumen al máximo."
            }
            "minimo" in words || "silencio" in words -> {
                audio.setStreamVolume(AudioManager.STREAM_MUSIC, 0, AudioManager.FLAG_SHOW_UI)
                "Volumen al mínimo."
            }
            words.any { it in raiseWords } -> {
                audio.adjustStreamVolume(
                    AudioManager.STREAM_MUSIC, AudioManager.ADJUST_RAISE, AudioManager.FLAG_SHOW_UI
                )
                "Subiendo el volumen."
            }
            words.any { it in lowerWords } -> {
                audio.adjustStreamVolume(
                    AudioManager.STREAM_MUSIC, AudioManager.ADJUST_LOWER, AudioManager.FLAG_SHOW_UI
                )
                "Bajando el volumen."
            }
            else -> {
                val now = audio.getStreamVolume(AudioManager.STREAM_MUSIC)
                val percent = Math.round(now * 100.0 / max).toInt()
                "El volumen está al $percent por ciento."
            }
        }
    }

    // ---------- Música ----------

    private fun media(context: Context, text: String, words: List<String>): String? {
        val about = words.any { it in musicWords }
        val single = text in setOf("pausa", "pausar", "play", "siguiente", "anterior", "continua")

        val code: Int
        val answer: String
        when {
            (about || single) && words.any { it in setOf("pausa", "pausar", "pausala", "deten", "detene", "para", "parar", "frena") } -> {
                code = KeyEvent.KEYCODE_MEDIA_PAUSE
                answer = "Música en pausa."
            }
            (about || single) && words.any { it in setOf("siguiente", "proxima", "proximo", "salta", "saltar", "adelanta") } -> {
                code = KeyEvent.KEYCODE_MEDIA_NEXT
                answer = "Siguiente canción."
            }
            (about || single) && words.any { it in setOf("anterior", "previa", "previo", "atras", "vuelve") } -> {
                code = KeyEvent.KEYCODE_MEDIA_PREVIOUS
                answer = "Canción anterior."
            }
            (about || single) && words.any {
                it in setOf("reproduce", "reproducir", "play", "continua", "continuar", "reanuda", "pone", "pon", "poner", "inicia")
            } -> {
                code = KeyEvent.KEYCODE_MEDIA_PLAY
                answer = "Reproduciendo."
            }
            else -> return null
        }

        if (code == KeyEvent.KEYCODE_MEDIA_PAUSE) {
            MusicState.userPaused = true
        } else {
            MusicState.userPaused = false
            MusicState.requestedAt = System.currentTimeMillis()
        }

        val audio = context.getSystemService(Context.AUDIO_SERVICE) as AudioManager
        audio.dispatchMediaKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, code))
        audio.dispatchMediaKeyEvent(KeyEvent(KeyEvent.ACTION_UP, code))
        return answer
    }

    // ---------- Batería ----------

    private fun battery(context: Context): String {
        val status: Intent? = context.registerReceiver(
            null, IntentFilter(Intent.ACTION_BATTERY_CHANGED)
        )
        val level = status?.getIntExtra(BatteryManager.EXTRA_LEVEL, -1) ?: -1
        val scale = status?.getIntExtra(BatteryManager.EXTRA_SCALE, -1) ?: -1
        if (level < 0 || scale <= 0) return "No pude leer el estado de la batería."

        val percent = Math.round(level * 100.0 / scale).toInt()
        val state = status?.getIntExtra(BatteryManager.EXTRA_STATUS, -1) ?: -1
        val charging = state == BatteryManager.BATTERY_STATUS_CHARGING ||
            state == BatteryManager.BATTERY_STATUS_FULL
        return if (charging) {
            "Su batería está al $percent por ciento y se está cargando."
        } else {
            "Su batería está al $percent por ciento."
        }
    }

    // ---------- Calculadora ----------

    private fun calculate(original: String, expression: String): String? {
        var e = original.lowercase()
        val start = e.indexOfFirst { it.isDigit() || it == '-' }
        if (start < 0) return null
        e = e.substring(start)
        e = e.replace("multiplicado por", "*")
            .replace("dividido por", "/")
            .replace("dividido", "/")
            .replace(" entre ", "/")
            .replace(" sobre ", "/")
            .replace(" por ", "*")
            .replace(" mas ", "+")
            .replace(" menos ", "-")
            .replace(" x ", "*")
            .replace("×", "*")
            .replace("÷", "/")
            .replace("?", "")
        val match = operation.find(e) ?: return null

        val a = match.groupValues[1].replace(',', '.').toDoubleOrNull() ?: return null
        val b = match.groupValues[3].replace(',', '.').toDoubleOrNull() ?: return null
        val result = when (match.groupValues[2]) {
            "+" -> a + b
            "-" -> a - b
            "*" -> a * b
            else -> {
                if (b == 0.0) return "No es posible dividir entre cero."
                a / b
            }
        }
        return "El resultado es ${format(result)}."
    }

    private fun format(value: Double): String {
        if (value == Math.floor(value) && Math.abs(value) < 1e12) {
            return value.toLong().toString()
        }
        return String.format(java.util.Locale("es", "AR"), "%.4f", value)
            .trimEnd('0')
            .trimEnd(',')
    }

    private fun fold(value: String): String =
        Normalizer.normalize(value.lowercase(), Normalizer.Form.NFD)
            .replace(Regex("\\p{Mn}+"), "")
            .replace(Regex("[^a-z0-9 ]"), " ")
            .replace(Regex("\\s+"), " ")
            .trim()
            .removeSuffix(" por favor")
            .removePrefix("por favor ")
}
