package com.jarvis.assistant

import java.text.Normalizer

/**
 * Entiende formas más naturales de pedir las cosas ("poneme música",
 * "¿podrías abrir WhatsApp?") y las convierte a las órdenes que Jarvis ya conoce.
 */
object Understanding {

    private val fillerStart = Regex(
        "^(?:jarvis|che|oye|oiga|hey|ey|bueno|bien|dale|ahora|entonces|ok|okey|" +
            "disculpa|disculpame|perdon|por favor|porfa|" +
            "me podrias|me podes|me puedes|me puede|podrias|podes|puedes|puede|podria|" +
            "quiero que|necesito que|te pido que|quisiera que|me gustaria que|" +
            "quiero|necesito|quisiera|me gustaria|" +
            "hazme el favor de|haceme el favor de|serias tan amable de|seria tan amable de|favor de)\\s+"
    )
    private val fillerEnd = Regex(
        "\\s+(?:por favor|porfa|ahora|ya|nomas|no mas|gracias|jarvis)$"
    )

    private val wordMap = mapOf(
        "poneme" to "pon", "ponme" to "pon", "ponele" to "pon", "ponelo" to "pon",
        "pones" to "pon", "ponga" to "pon", "pone" to "pon",
        "reproducime" to "reproduce", "reproduces" to "reproduce", "reproduci" to "reproduce",
        "abrime" to "abre", "abreme" to "abre", "abris" to "abre", "abres" to "abre",
        "prendes" to "prende", "prendeme" to "prende",
        "apagas" to "apaga", "apagame" to "apaga",
        "subi" to "sube", "subile" to "sube", "subime" to "sube",
        "bajale" to "baja", "bajame" to "baja"
    )

    private val pauseMusic = Regex(
        "^(?:pausa|pausar|para|parar|deten|detene|frena|corta|cortar|silencia|apaga|apagar)\\b.*" +
            "\\b(?:musica|cancion|canciones|tema|reproduccion)\\b"
    )
    private val nextMusic = Regex(
        "\\b(?:siguiente|proxima|proximo|salta|saltar|cambia|cambiar|pasa|pasar|adelanta)\\b.*" +
            "\\b(?:cancion|tema|musica|pista)\\b|\\botra (?:cancion|musica)\\b|\\botro tema\\b"
    )
    private val previousMusic = Regex(
        "\\b(?:anterior|previa|vuelve|volver|atras)\\b.*\\b(?:cancion|tema|musica)\\b"
    )
    private val playMusic = Regex(
        "\\b(?:pon|poner|escuchar|escucho|reproduce|reproducir|reanuda|reanudar|continua|" +
            "continuar|segui|seguir|activa|activar|inicia|iniciar|arranca|arrancar)\\b.*" +
            "\\b(?:musica|cancion|canciones|tema|reproduccion)\\b"
    )
    private val volumeUp = Regex(
        "\\b(?:(?:sube|subir|aumenta|aumentar|alza)\\b.*\\b(?:volumen|musica|sonido)|" +
            "mas fuerte|mas alto|mas volumen)\\b"
    )
    private val volumeDown = Regex(
        "\\b(?:(?:baja|bajar|reduce|reducir|disminuye)\\b.*\\b(?:volumen|musica|sonido)|" +
            "mas bajo|menos volumen)\\b"
    )
    private val hour = Regex(
        "\\b(?:que hora|la hora|hora tenemos|hora son|hora es)\\b"
    )
    private val date = Regex(
        "\\b(?:que dia|que fecha|dia es hoy|fecha de hoy|a cuanto estamos)\\b"
    )
    private val battery = Regex("\\bbateria\\b")
    private val flashlight = Regex("\\b(?:flash|lampara|luz del celular|luz del telefono)\\b")
    private val openApp = Regex(
        "^(?:entra a|entrar a|anda a|ir a|ve a|lanza|lanzar|inicia|iniciar|ejecuta|ejecutar|" +
            "arranca|muestrame|mostrame) (.+)$"
    )
    private val search = Regex(
        "^(?:buscame|googleame|averigua|investiga|busca en internet|busca en google) (.+)$"
    )
    private val callPerson = Regex(
        "^(?:comunicame con|comunicame|contacta a|hablale a|llamale a|llamalo a|llamala a|" +
            "llamame a|telefonea a|telefonea) (.+)$"
    )

    /** Devuelve una forma equivalente que Jarvis entienda, o null si no hay nada que mejorar. */
    fun rewrite(original: String): String? {
        val folded = fold(original)
        if (folded.isEmpty()) return null

        var text = folded
        while (true) {
            val before = text
            text = fillerStart.replaceFirst(text, "")
            text = fillerEnd.replaceFirst(text, "")
            if (text == before) break
        }
        text = text.split(" ").joinToString(" ") { wordMap[it] ?: it }.trim()
        if (text.isEmpty()) return null

        val result = canonical(text)
        return if (result == folded) null else result
    }

    private fun canonical(text: String): String {
        val words = text.split(" ")
        return when {
            pauseMusic.containsMatchIn(text) -> "pausa la musica"
            previousMusic.containsMatchIn(text) -> "cancion anterior"
            nextMusic.containsMatchIn(text) -> "siguiente cancion"
            playMusic.containsMatchIn(text) -> "reproduce la musica"
            volumeUp.containsMatchIn(text) -> "sube el volumen"
            volumeDown.containsMatchIn(text) -> "baja el volumen"
            "ajustes" !in words && "configuracion" !in words && battery.containsMatchIn(text) ->
                "cuanta bateria tengo"
            "linterna" !in words && flashlight.containsMatchIn(text) ->
                if (words.any { it.startsWith("apag") || it == "desactiva" }) {
                    "apaga la linterna"
                } else {
                    "enciende la linterna"
                }
            hour.containsMatchIn(text) -> "que hora es"
            date.containsMatchIn(text) -> "que dia es hoy"
            callPerson.containsMatchIn(text) ->
                "llama a " + callPerson.find(text)!!.groupValues[1]
            search.containsMatchIn(text) ->
                "busca " + search.find(text)!!.groupValues[1]
            openApp.containsMatchIn(text) ->
                "abre " + openApp.find(text)!!.groupValues[1]
            else -> text
        }
    }

    private fun fold(value: String): String =
        Normalizer.normalize(value.lowercase(), Normalizer.Form.NFD)
            .replace(Regex("\\p{Mn}+"), "")
            .replace(Regex("[^a-z0-9 ]"), " ")
            .replace(Regex("\\s+"), " ")
            .trim()
}
