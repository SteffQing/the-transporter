package ng.transporter.account

import android.content.Context
import kotlinx.serialization.Serializable
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.Json

@Serializable
data class TrustedContact(val name: String, val phone: String)

/**
 * The people someone wants told about their rides. Kept on this phone only:
 * those people never agreed to be on our servers, and texting them needs no server.
 */
interface TrustedContacts {
    fun load(userId: String): List<TrustedContact>
    fun save(userId: String, contacts: List<TrustedContact>)
}

class PrefsTrustedContacts(context: Context) : TrustedContacts {
    private val prefs = context.getSharedPreferences("trusted_contacts", Context.MODE_PRIVATE)
    private val list = ListSerializer(TrustedContact.serializer())

    // By person, so someone else signing in on this phone doesn't see them.
    override fun load(userId: String): List<TrustedContact> =
        prefs.getString(userId, null)?.let { runCatching { Json.decodeFromString(list, it) }.getOrNull() }.orEmpty()

    override fun save(userId: String, contacts: List<TrustedContact>) {
        prefs.edit().putString(userId, Json.encodeToString(list, contacts)).apply()
    }
}

internal const val MAX_CONTACTS = 5

/** Spaces and dashes go; a plus sign stays. Null when it can't be a phone number. */
internal fun cleanPhone(raw: String): String? {
    val digits = raw.filter(Char::isDigit)
    return if (digits.length in 7..15) (if (raw.trim().startsWith("+")) "+$digits" else digits) else null
}
