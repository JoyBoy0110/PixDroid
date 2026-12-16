package io.pixdroid.assistant.actions

import android.content.Context
import android.provider.ContactsContract

/** One phone number of one contact, as read from the phone's contacts. */
data class PhoneMatch(
    val contactId: Long,
    val name: String,
    val number: String,
    val isMobile: Boolean = false,
    val isPrimary: Boolean = false
)

sealed interface Resolution {
    data class Found(val name: String, val number: String) : Resolution
    data class Ambiguous(val names: List<String>) : Resolution
    data object NotFound : Resolution
}

/** Turns a spoken or typed name into one phone number, or says why it could not. */
object ContactResolver {

    private fun norm(s: String) = s.trim().lowercase().replace(Regex("\\s+"), " ")

    /** Pure decision logic, kept apart from the Android query so it can be unit tested. */
    fun pick(query: String, matches: List<PhoneMatch>): Resolution {
        val withNumber = matches.filter { it.number.isNotBlank() }
        if (withNumber.isEmpty()) return Resolution.NotFound
        var byContact = withNumber.groupBy { it.contactId }
        if (byContact.size > 1) {
            // "Yosef" should not be ambiguous when one contact is exactly "Yosef".
            val exact = byContact.filterValues { rows -> rows.any { norm(it.name) == norm(query) } }
            if (exact.size == 1) byContact = exact
        }
        if (byContact.size > 1) {
            return Resolution.Ambiguous(byContact.values.map { it.first().name }.distinct())
        }
        val rows = byContact.values.first()
        val best = rows.firstOrNull { it.isPrimary } ?: rows.firstOrNull { it.isMobile } ?: rows.first()
        return Resolution.Found(best.name, best.number)
    }

    fun resolve(context: Context, query: String): Resolution {
        val q = query.trim()
        if (q.isEmpty()) return Resolution.NotFound
        var matches = queryByName(context, listOf(q))
        if (matches.isEmpty()) {
            // Every word of the query must appear, in any order ("Harley Yosef").
            val words = q.split(Regex("\\s+")).filter { it.length > 1 }
            if (words.size > 1) matches = queryByName(context, words)
        }
        return pick(q, matches)
    }

    private fun queryByName(context: Context, parts: List<String>): List<PhoneMatch> {
        val phone = ContactsContract.CommonDataKinds.Phone.CONTENT_URI
        val selection = parts.joinToString(" AND ") {
            "${ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME} LIKE ? ESCAPE '\\'"
        }
        val args = parts.map { "%" + it.replace("\\", "\\\\").replace("%", "\\%").replace("_", "\\_") + "%" }.toTypedArray()
        val out = mutableListOf<PhoneMatch>()
        context.contentResolver.query(
            phone,
            arrayOf(
                ContactsContract.CommonDataKinds.Phone.CONTACT_ID,
                ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME,
                ContactsContract.CommonDataKinds.Phone.NUMBER,
                ContactsContract.CommonDataKinds.Phone.TYPE,
                ContactsContract.CommonDataKinds.Phone.IS_PRIMARY
            ),
            selection, args, null
        )?.use { c ->
            while (c.moveToNext() && out.size < 50) {
                out += PhoneMatch(
                    contactId = c.getLong(0),
                    name = c.getString(1).orEmpty(),
                    number = c.getString(2).orEmpty(),
                    isMobile = c.getInt(3) == ContactsContract.CommonDataKinds.Phone.TYPE_MOBILE,
                    isPrimary = c.getInt(4) != 0
                )
            }
        }
        return out
    }
}
