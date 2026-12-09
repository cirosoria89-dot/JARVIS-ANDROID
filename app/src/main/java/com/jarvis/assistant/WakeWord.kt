package com.jarvis.assistant

import java.text.Normalizer

/** Detecta la palabra de activación "Jarvis" en lo que reconoce el micrófono. */
object WakeWord {

    // El reconocedor a veces escribe "Yarvis", "Charvis", "Harvis", "Jarbis"...
    private val wake = Regex("\\b(?:j|y|ch|ll|h|g)ar[vb][iy]s\\b")

    private val stopPhrases = listOf(
        "deja de escuchar",
        "dejar de escuchar",
        "deten la escucha",
        "detene la escucha",
        "desactiva la escucha",
        "desactiva escucha",
        "apaga la escucha",
        "modo manual",
        "manos libres off"
    )

    /**
     * Devuelve lo que se dijo después de "Jarvis" (puede ser vacío si solo dijo "Jarvis"),
     * o null si no empezó llamando a Jarvis.
     */
    fun extract(heard: String): String? {
        val folded = fold(heard)
        val match = wake.find(folded) ?: return null
        // "Jarvis" tiene que estar al principio (a lo sumo "oye jarvis", "hola jarvis").
        val before = folded.substring(0, match.range.first).trim()
        if (before.isNotEmpty() && before.split(" ").size > 2) return null

        // fold() conserva el largo del texto, así que los índices coinciden con el original.
        val after = heard.substring(match.range.last + 1)
        return after.trim().trimStart(',', '.', ':', ';', '!', '¡', '?', '¿', ' ').trim()
    }

    fun isStop(text: String): Boolean {
        val folded = fold(text).replace(Regex("[^a-z ]"), " ").replace(Regex("\\s+"), " ")
        return stopPhrases.any { folded.contains(it) }
    }

    // Minúsculas y sin tildes, conservando el largo del texto original.
    private fun fold(value: String): String = buildString {
        for (c in value) {
            append(Normalizer.normalize(c.toString(), Normalizer.Form.NFD)[0].lowercaseChar())
        }
    }
}
