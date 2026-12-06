package com.jarvis.assistant

import android.content.Context
import android.content.Intent
import android.provider.MediaStore
import java.text.Normalizer
import java.time.LocalTime
import java.time.format.DateTimeFormatter

object CommandProcessor {

    const val UNKNOWN = "__UNKNOWN__"

    private val openCommand = Regex(
        "^(?:jarvis )?(?:abri|abre|abrir|abrime|abreme) " +
            "(?:(?:la|el) )?(?:(?:app|aplicacion) (?:de )?)?(.+)$"
    )

    fun process(context: Context, input: String): String {
        val text = normalize(input)
        val match = openCommand.find(text)

        return when {
            match != null -> open(context, match.groupValues[1])
            text == "hola" || text == "hola jarvis" -> "Hola. ¿En qué puedo ayudarte?"
            text == "que hora es" || text == "hora" ->
                "Son las " + LocalTime.now().format(DateTimeFormatter.ofPattern("HH:mm"))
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

    private fun open(context: Context, name: String): String {
        if (name == "camara") {
            return launch(context, Intent(MediaStore.INTENT_ACTION_STILL_IMAGE_CAMERA), "la cámara")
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
}
