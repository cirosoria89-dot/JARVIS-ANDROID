package com.jarvis.assistant

import android.content.Context
import android.provider.ContactsContract.CommonDataKinds.Phone
import java.text.Normalizer

/** Busca contactos parecidos cuando el nombre que se oyó no coincide exactamente. */
object ContactMatcher {

    /** Contacto sugerido por una llamada, a la espera de que el usuario diga sí o no. */
    var pendingCall: String? = null

    /** Devuelve hasta 3 nombres de contactos parecidos a [target], el más parecido primero. */
    fun suggest(context: Context, target: String): List<String> {
        val queryWords = words(target)
        if (queryWords.isEmpty()) return emptyList()

        val scored = mutableListOf<Pair<String, Double>>()
        for (name in contactNames(context)) {
            val score = score(queryWords, words(name)) ?: continue
            scored.add(name to score)
        }
        if (scored.isEmpty()) return emptyList()

        val sorted = scored.sortedByDescending { it.second }
        val best = sorted.first().second
        return sorted
            .filter { it.second >= best - 0.08 }
            .take(3)
            .map { it.first }
    }

    private fun contactNames(context: Context): Set<String> {
        val names = LinkedHashSet<String>()
        val cursor = context.contentResolver.query(
            Phone.CONTENT_URI,
            arrayOf(Phone.DISPLAY_NAME),
            null,
            null,
            null
        ) ?: return names

        cursor.use {
            while (it.moveToNext()) {
                val name = it.getString(0) ?: continue
                names.add(name)
            }
        }
        return names
    }

    // Cada palabra buscada tiene que parecerse a alguna palabra del nombre.
    private fun score(query: List<String>, name: List<String>): Double? {
        if (name.isEmpty()) return null
        var total = 0.0
        for (word in query) {
            var best = 0.0
            for (candidate in name) {
                val s = similarity(word, candidate)
                if (s > best) best = s
            }
            if (best < 0.65) return null
            total += best
        }
        return total / query.size
    }

    private fun similarity(a: String, b: String): Double {
        val pa = phonetic(a)
        val pb = phonetic(b)
        if (pa.isEmpty() || pb.isEmpty()) return 0.0
        if (pa == pb) return 1.0
        // Palabras muy cortas: solo si suenan igual.
        if (pa.length <= 3 || pb.length <= 3) return 0.0
        if (pa.length >= 3 && pb.startsWith(pa)) return 0.9

        val distance = levenshtein(pa, pb)
        return 1.0 - distance.toDouble() / maxOf(pa.length, pb.length)
    }

    // Aproxima cómo suena la palabra en español (b/v, s/z/c, ll/y, h muda...).
    private fun phonetic(word: String): String {
        var s = word
            .replace("ch", "x")
            .replace("ll", "y")
            .replace("qu", "k")
            .replace("ce", "se")
            .replace("ci", "si")
            .replace("c", "k")
            .replace("z", "s")
            .replace("ge", "je")
            .replace("gi", "ji")
            .replace("h", "")
            .replace("v", "b")
        s = s.replace(Regex("(.)\\1+"), "$1")
        return s
    }

    private fun levenshtein(a: String, b: String): Int {
        var previous = IntArray(b.length + 1) { it }
        for (i in 1..a.length) {
            val current = IntArray(b.length + 1)
            current[0] = i
            for (j in 1..b.length) {
                val cost = if (a[i - 1] == b[j - 1]) 0 else 1
                current[j] = minOf(
                    previous[j] + 1,
                    current[j - 1] + 1,
                    previous[j - 1] + cost
                )
            }
            previous = current
        }
        return previous[b.length]
    }

    private fun words(value: String): List<String> =
        Normalizer.normalize(value.lowercase(), Normalizer.Form.NFD)
            .replace(Regex("\\p{Mn}+"), "")
            .replace(Regex("[^a-z0-9 ]"), " ")
            .split(" ")
            .filter { it.isNotEmpty() }
}
