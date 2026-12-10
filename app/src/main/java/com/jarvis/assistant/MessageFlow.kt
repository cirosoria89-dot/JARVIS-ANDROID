package com.jarvis.assistant

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.provider.ContactsContract.CommonDataKinds.Phone
import android.telephony.SmsManager
import java.text.Normalizer

private val COMMAND = Regex(
    "^(?:jarvis[ ,]+)?" +
        "(?:manda|mandale|mandar|mande|envia|enviale|enviar|escribile|escribe|escribi)\\s+" +
        "(?:(?:un|el)\\s+)?" +
        "(?:(?:mensaje|sms|whatsapp|wasap|guasap|whats app)(?:\\s+de\\s+(?:texto|whatsapp|wasap))?\\s+)?" +
        "(?:a|al|a la)\\s+(.+?)" +
        "(?:\\s+(?:por|en|via)\\s+(sms|whatsapp|wasap|guasap|whats app|mensaje))?" +
        "(?:\\s*:\\s*|[ ,]+(?:que|diciendo(?: que)?|diciendole(?: que)?|dile que|decile que|con el texto|con el mensaje)\\s+)" +
        "(.+)$"
)

private val YES_WORDS = setOf(
    "si", "dale", "confirmo", "confirmar", "enviar", "envialo", "enviala",
    "mandalo", "mandala", "ok", "okey", "afirmativo", "claro", "adelante"
)
private val NO_WORDS = setOf("no", "cancela", "cancelar", "cancelalo", "negativo", "no gracias")

class MessageFlow(private val context: Context) {

    var reply: (String) -> Unit = {}
    var requestPermissions: (Array<String>) -> Unit = {}

    private class Command(val whatsapp: Boolean, val target: String, val body: String)
    private class Contact(val name: String, val number: String, val mobile: Boolean)
    private class PendingSms(val name: String, val number: String, val body: String)
    private class Suggestion(val command: Command, val name: String)

    private var waiting: Command? = null
    private var pendingSms: PendingSms? = null
    private var suggestion: Suggestion? = null
    private var waitingWeather: String? = null

    /** Devuelve true si el texto era una orden de mensaje (o la confirmación de un SMS). */
    fun handle(text: String): Boolean {
        // Respuesta a "¿Quiso decir...?" de una llamada.
        val callName = ContactMatcher.pendingCall
        if (callName != null) {
            ContactMatcher.pendingCall = null
            val answer = fold(text).replace(Regex("[^a-z ]"), "").trim()
            when {
                answer in YES_WORDS -> {
                    val result = CallHelper.call(context, callName)
                    reply(
                        if (result == CallHelper.NEEDS_PERMISSION) {
                            "Necesito permiso para llamar."
                        } else {
                            result
                        }
                    )
                    return true
                }
                answer in NO_WORDS -> {
                    reply("De acuerdo, cancelado.")
                    return true
                }
            }
        }

        // Respuesta a "¿Quiso decir...?" de un mensaje.
        val suggested = suggestion
        if (suggested != null) {
            suggestion = null
            val answer = fold(text).replace(Regex("[^a-z ]"), "").trim()
            when {
                answer in YES_WORDS -> {
                    val old = suggested.command
                    execute(Command(old.whatsapp, suggested.name, old.body))
                    return true
                }
                answer in NO_WORDS -> {
                    reply("De acuerdo, cancelado.")
                    return true
                }
            }
        }

        val sms = pendingSms
        if (sms != null) {
            pendingSms = null
            val answer = fold(text).replace(Regex("[^a-z ]"), "").trim()
            when {
                answer in YES_WORDS -> {
                    sendSms(sms)
                    return true
                }
                answer in NO_WORDS -> {
                    reply("Envío cancelado.")
                    return true
                }
                else -> reply("Envío cancelado.")
            }
        }

        val command = parse(text)
        if (command == null) {
            if (WeatherHelper.isWeatherQuestion(text)) {
                startWeather(text)
                return true
            }
            return false
        }
        val missing = missingPermissions(command)
        if (missing.isNotEmpty()) {
            waiting = command
            requestPermissions(missing.toTypedArray())
            return true
        }
        execute(command)
        return true
    }

    private fun startWeather(text: String) {
        if (!WeatherHelper.needsLocation(text) || WeatherHelper.hasLocationPermission(context)) {
            WeatherHelper.report(context, text) { answer -> reply(answer) }
        } else {
            waitingWeather = text
            requestPermissions(WeatherHelper.LOCATION_PERMISSIONS)
        }
    }

    fun onPermissionsResult() {
        val weatherText = waitingWeather
        if (weatherText != null) {
            waitingWeather = null
            if (WeatherHelper.hasLocationPermission(context)) {
                WeatherHelper.report(context, weatherText) { answer -> reply(answer) }
            } else {
                reply("Sin el permiso de ubicación no puedo consultar el clima.")
            }
            return
        }

        val command = waiting ?: return
        waiting = null
        if (missingPermissions(command).isNotEmpty()) {
            reply("Sin esos permisos no puedo enviar ese mensaje.")
        } else {
            execute(command)
        }
    }

    private fun parse(original: String): Command? {
        val text = fold(original)
        val match = COMMAND.find(text) ?: return null
        val nameRange = match.groups[1]?.range ?: return null
        val bodyRange = match.groups[3]?.range ?: return null

        val target = original.substring(nameRange.first, nameRange.last + 1).trim()
        val body = original.substring(bodyRange.first, bodyRange.last + 1).trim()
        if (target.isEmpty() || body.isEmpty()) return null

        val head = text.substring(0, bodyRange.first)
        val words = head.split(Regex("[^a-z]+"))
        val sms = "sms" in words || "texto" in words
        return Command(!sms, target, body)
    }

    private fun missingPermissions(command: Command): List<String> {
        val missing = mutableListOf<String>()
        if (!isNumber(command.target) && !has(Manifest.permission.READ_CONTACTS)) {
            missing.add(Manifest.permission.READ_CONTACTS)
        }
        if (!command.whatsapp && !has(Manifest.permission.SEND_SMS)) {
            missing.add(Manifest.permission.SEND_SMS)
        }
        return missing
    }

    private fun execute(command: Command) {
        val name: String
        val number: String
        if (isNumber(command.target)) {
            number = command.target.filter { it.isDigit() || it == '+' }
            name = number
        } else {
            val found = lookup(command) ?: return
            name = found.first
            number = found.second
        }

        val body = command.body.trim().replaceFirstChar { it.uppercase() }
        if (command.whatsapp) {
            openWhatsApp(name, number, body)
        } else {
            pendingSms = PendingSms(name, number, body)
            reply("Enviaré por SMS a $name el mensaje: $body. ¿Lo confirma? Diga sí o no.")
        }
    }

    @Suppress("DEPRECATION")
    private fun sendSms(sms: PendingSms) {
        try {
            val manager = SmsManager.getDefault()
            val parts = manager.divideMessage(sms.body)
            val number = sms.number.filter { it.isDigit() || it == '+' }
            manager.sendMultipartTextMessage(number, null, parts, null, null)
            reply("Mensaje enviado a ${sms.name}.")
        } catch (e: Exception) {
            reply("No pude enviar el SMS.")
        }
    }

    private fun openWhatsApp(name: String, number: String, body: String) {
        val uri = Uri.parse(
            "https://api.whatsapp.com/send?phone=" + whatsappNumber(number) +
                "&text=" + Uri.encode(body)
        )
        for (pkg in listOf("com.whatsapp", "com.whatsapp.w4b", null)) {
            try {
                val intent = Intent(Intent.ACTION_VIEW, uri)
                if (pkg != null) intent.setPackage(pkg)
                context.startActivity(intent)
                reply("Abriendo WhatsApp con el mensaje para $name. Toque enviar para mandarlo.")
                return
            } catch (e: Exception) {
                // Se prueba la siguiente opción.
            }
        }
        reply("No pude abrir WhatsApp.")
    }

    // WhatsApp necesita el número con código de país. Se asume Argentina (54) si falta.
    private fun whatsappNumber(raw: String): String {
        val hasPlus = raw.trim().startsWith("+")
        var digits = raw.filter { it.isDigit() }
        if (digits.startsWith("00")) {
            digits = digits.removePrefix("00")
        } else if (!hasPlus) {
            digits = digits.removePrefix("0")
            digits = when {
                digits.startsWith("54") -> digits
                digits.length == 10 -> "549$digits"
                else -> "54$digits"
            }
        }
        if (digits.startsWith("54") && !digits.startsWith("549") && digits.length == 12) {
            digits = "549" + digits.substring(2)
        }
        return digits
    }

    private fun isNumber(target: String): Boolean {
        val cleaned = target.replace(Regex("[ -]"), "")
        return cleaned.count { it.isDigit() } >= 3 && cleaned.all { it.isDigit() || it == '+' }
    }

    private fun lookup(command: Command): Pair<String, String>? {
        val target = command.target
        val query = clean(target)
        val byName = findContacts(query).groupBy { it.name }
        if (byName.isEmpty()) {
            val options = ContactMatcher.suggest(context, target)
            when {
                options.isEmpty() ->
                    reply("No encontré ningún contacto llamado $target.")
                options.size == 1 -> {
                    suggestion = Suggestion(command, options[0])
                    reply("No encontré a $target. ¿Quiso decir ${options[0]}? Diga sí o no.")
                }
                else -> {
                    val names = options.joinToString(", ")
                    reply("No encontré a $target. ¿Quiso decir $names? Indíqueme el nombre completo.")
                }
            }
            return null
        }

        val exact = byName.keys.filter { clean(it) == query }
        val chosen = when {
            byName.size == 1 -> byName.keys.first()
            exact.size == 1 -> exact.first()
            else -> {
                val names = byName.keys.take(3).joinToString(", ")
                reply("Encontré varios contactos: $names. Indíqueme el nombre completo.")
                return null
            }
        }

        val numbers = byName.getValue(chosen)
        val best = numbers.firstOrNull { it.mobile } ?: numbers.first()
        return chosen to best.number
    }

    private fun findContacts(query: String): List<Contact> {
        val result = mutableListOf<Contact>()
        val cursor = context.contentResolver.query(
            Phone.CONTENT_URI,
            arrayOf(Phone.DISPLAY_NAME, Phone.NUMBER, Phone.TYPE),
            null,
            null,
            null
        ) ?: return result

        val words = query.split(" ").filter { it.isNotEmpty() }
        cursor.use {
            while (it.moveToNext()) {
                val name = it.getString(0) ?: continue
                val number = it.getString(1) ?: continue
                val type = it.getInt(2)
                val normalized = clean(name)
                if (words.isNotEmpty() && words.all { word -> normalized.contains(word) }) {
                    result.add(Contact(name, number, type == Phone.TYPE_MOBILE))
                }
            }
        }
        return result
    }

    private fun has(permission: String): Boolean =
        context.checkSelfPermission(permission) == PackageManager.PERMISSION_GRANTED

    // Minúsculas y sin tildes, conservando el largo del texto original.
    private fun fold(value: String): String = buildString {
        for (c in value) {
            append(Normalizer.normalize(c.toString(), Normalizer.Form.NFD)[0].lowercaseChar())
        }
    }

    private fun clean(value: String): String =
        fold(value).replace(Regex("[^a-z0-9 ]"), " ").replace(Regex("\\s+"), " ").trim()
}
