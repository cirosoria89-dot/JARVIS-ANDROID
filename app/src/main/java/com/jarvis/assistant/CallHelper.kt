package com.jarvis.assistant

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.provider.ContactsContract.CommonDataKinds.Phone
import java.text.Normalizer

object CallHelper {

    const val NEEDS_PERMISSION = "__NEEDS_CALL_PERMISSION__"

    private class Contact(val name: String, val number: String, val mobile: Boolean)

    fun call(context: Context, target: String): String {
        val digits = target.replace(" ", "")
        val isNumber = digits.length >= 3 && digits.all { it.isDigit() }

        val canCall = has(context, Manifest.permission.CALL_PHONE)
        val canRead = has(context, Manifest.permission.READ_CONTACTS)
        if (!canCall || (!isNumber && !canRead)) return NEEDS_PERMISSION

        if (isNumber) return dial(context, digits, digits)

        val query = normalize(target)
        val byName = findContacts(context, query).groupBy { it.name }
        if (byName.isEmpty()) return notFound(context, target)

        val exact = byName.keys.filter { normalize(it) == query }
        val chosen = when {
            byName.size == 1 -> byName.keys.first()
            exact.size == 1 -> exact.first()
            else -> {
                val names = byName.keys.take(3).joinToString(", ")
                return "Encontré varios contactos: $names. Indíqueme el nombre completo."
            }
        }

        val numbers = byName.getValue(chosen)
        val best = numbers.firstOrNull { it.mobile } ?: numbers.first()
        return dial(context, best.number, chosen)
    }

    // Si no hay coincidencia exacta, se buscan nombres parecidos.
    private fun notFound(context: Context, target: String): String {
        val options = ContactMatcher.suggest(context, target)
        return when {
            options.isEmpty() -> "No encontré ningún contacto llamado $target."
            options.size == 1 -> {
                ContactMatcher.pendingCall = options[0]
                "No encontré a $target. ¿Quiso decir ${options[0]}? Diga sí o no."
            }
            else -> {
                val names = options.joinToString(", ")
                "No encontré a $target. ¿Quiso decir $names? Indíqueme el nombre completo."
            }
        }
    }

    private fun has(context: Context, permission: String): Boolean =
        context.checkSelfPermission(permission) == PackageManager.PERMISSION_GRANTED

    private fun findContacts(context: Context, query: String): List<Contact> {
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
                val normalized = normalize(name)
                if (words.isNotEmpty() && words.all { word -> normalized.contains(word) }) {
                    result.add(Contact(name, number, type == Phone.TYPE_MOBILE))
                }
            }
        }
        return result
    }

    private fun dial(context: Context, number: String, label: String): String {
        val clean = number.filter { it.isDigit() || it == '+' }
        return try {
            context.startActivity(Intent(Intent.ACTION_CALL, Uri.parse("tel:$clean")))
            "Llamando a $label."
        } catch (e: Exception) {
            "No pude realizar la llamada."
        }
    }

    private fun normalize(value: String): String =
        Normalizer.normalize(value.lowercase(), Normalizer.Form.NFD)
            .replace(Regex("\\p{Mn}+"), "")
            .replace(Regex("[^a-z0-9 ]"), " ")
            .replace(Regex("\\s+"), " ")
            .trim()
}
