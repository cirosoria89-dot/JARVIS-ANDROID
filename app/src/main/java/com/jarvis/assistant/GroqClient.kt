package com.jarvis.assistant

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL

object GroqClient {

    // Si Groq retira este modelo, cambiá solo esta línea.
    const val MODEL = "openai/gpt-oss-20b"

    private const val API_URL = "https://api.groq.com/openai/v1/chat/completions"

    private fun systemPrompt(userName: String): String {
        val who = if (userName.isNotEmpty()) {
            "El usuario se llama $userName. Dirigite a esa persona por su nombre de vez en cuando, " +
                "sin repetirlo en cada frase. "
        } else {
            ""
        }
        return "Sos J.A.R.V.I.S., el asistente personal del usuario, inspirado en el de las películas de Iron Man. " +
            "Hablás en español neutro y formal, tratando al usuario de usted, con la elegancia, " +
            "la calma y la ironía sutil de ese personaje. " + who +
            "Tus respuestas se leen en voz alta: usá máximo 3 oraciones cortas, " +
            "sin listas, sin markdown y sin emojis. " +
            "Si no sabés algo o no podés consultarlo en tiempo real, decilo con honestidad."
    }

    suspend fun ask(
        apiKey: String,
        history: List<Pair<String, String>>,
        userName: String = ""
    ): String =
        withContext(Dispatchers.IO) {
            try {
                call(apiKey, history, userName)
            } catch (e: Exception) {
                "No pude conectarme. Revise su internet."
            }
        }

    private fun call(
        apiKey: String,
        history: List<Pair<String, String>>,
        userName: String
    ): String {
        val messages = JSONArray()
        messages.put(JSONObject().put("role", "system").put("content", systemPrompt(userName)))
        history.forEach { (role, content) ->
            messages.put(JSONObject().put("role", role).put("content", content))
        }

        val body = JSONObject()
            .put("model", MODEL)
            .put("messages", messages)
            .put("temperature", 0.7)
            .put("max_completion_tokens", 1000)
            .put("reasoning_effort", "low")

        val connection = URL(API_URL).openConnection() as HttpURLConnection
        try {
            connection.requestMethod = "POST"
            connection.connectTimeout = 15000
            connection.readTimeout = 30000
            connection.doOutput = true
            connection.setRequestProperty("Authorization", "Bearer $apiKey")
            connection.setRequestProperty("Content-Type", "application/json")
            connection.outputStream.use { it.write(body.toString().toByteArray()) }

            val code = connection.responseCode
            val stream = if (code in 200..299) connection.inputStream else connection.errorStream
            val text = stream?.bufferedReader()?.use { it.readText() } ?: ""

            return when {
                code in 200..299 -> {
                    val answer = JSONObject(text)
                        .getJSONArray("choices")
                        .getJSONObject(0)
                        .getJSONObject("message")
                        .optString("content")
                        .replace(Regex("[*#`_]"), "")
                        .trim()
                    answer.ifEmpty { "No tengo una respuesta para eso." }
                }
                code == 401 -> "La clave no es válida. Escriba: clave gsk_... con una nueva."
                code == 429 -> "Llegué al límite gratuito de consultas. Pruebe más tarde."
                else -> {
                    val detail = try {
                        JSONObject(text).optJSONObject("error")?.optString("message") ?: ""
                    } catch (e: Exception) {
                        ""
                    }
                    "Error $code de Groq. ${detail.take(120)}".trim()
                }
            }
        } finally {
            connection.disconnect()
        }
    }
}
