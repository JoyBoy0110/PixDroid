package io.pixdroid.account

import android.content.Context
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import java.io.File

/**
 * Each Google account has its own space: chats, memory, settings and keys. The active space lives in
 * the app's normal folders, so nothing else in the app knows about accounts. The others are parked aside,
 * and a switch moves folders at the very start of a fresh process, before anything has opened them.
 */
class UserSpace(private val state: File, private val roots: List<Root>) {

    /** A folder that belongs to one space. [park] is where it waits (same disk, so moving is a rename). */
    class Root(val live: File, val park: (String) -> File, val shared: Set<String> = emptySet())

    private data class State(val active: String, val owners: Map<String, String>, val to: String?, val step: String)

    private fun read(): State {
        val o = if (state.exists()) Json.parseToJsonElement(state.readText()).jsonObject else JsonObject(emptyMap())
        fun text(k: String) = o[k]?.jsonPrimitive?.content?.takeIf { it.isNotEmpty() }
        val owners = o["owners"]?.jsonObject?.mapValues { it.value.jsonPrimitive.content }.orEmpty()
        return State(text("active") ?: FIRST, owners, text("to"), text("step") ?: "out")
    }

    private fun write(s: State) {
        val json = JsonObject(
            mapOf(
                "active" to JsonPrimitive(s.active),
                "owners" to JsonObject(s.owners.mapValues { JsonPrimitive(it.value) }),
                "to" to JsonPrimitive(s.to.orEmpty()),
                "step" to JsonPrimitive(s.step),
            )
        )
        val tmp = File(state.path + ".tmp")
        tmp.writeText(json.toString())
        check(tmp.renameTo(state)) { "could not save the account list" }
    }

    /** The account signed in now, or null. */
    fun email(): String? = read().let { s -> s.owners.entries.firstOrNull { it.value == (s.to ?: s.active) }?.key }

    /** True when the chats here belong to nobody and [email] is new, so the person may keep them. */
    fun canKeep(email: String): Boolean = read().let { email.lowercase() !in it.owners && it.active !in it.owners.values }

    /** Signs [email] in. Returns true when the app must restart to show that account's space. */
    fun signIn(email: String, keep: Boolean): Boolean {
        val s = read()
        val key = email.lowercase()
        val target = s.owners[key] ?: if (keep && s.active !in s.owners.values) s.active else unused(s, "u")
        return moveTo(s.copy(owners = s.owners + (key to target)), target)
    }

    /** Hides the signed-in account's data by going to a space nobody owns. Returns true when a restart is needed. */
    fun signOut(): Boolean {
        val s = read()
        if (s.active !in s.owners.values) return false
        val guest = (listOf(FIRST, "guest") + (2..99).map { "guest$it" }).first { it !in s.owners.values }
        return moveTo(s, guest)
    }

    private fun unused(s: State, prefix: String) = (1..999).map { "$prefix$it" }.first { it !in s.owners.values }

    private fun moveTo(s: State, target: String): Boolean {
        write(s.copy(to = target.takeIf { it != s.active }, step = "out"))
        return target != s.active
    }

    /** Finishes a switch, also one that was cut off half way. Returns true if folders moved. */
    fun applyPending(): Boolean {
        var s = read()
        val to = s.to ?: return false
        if (s.step == "out") {
            roots.forEach { move(it.live, it.park(s.active), it.shared) }
            s = s.copy(step = "in")
            write(s)
        }
        roots.forEach { move(it.park(to), it.live, it.shared) }
        write(s.copy(active = to, to = null, step = "out"))
        return true
    }

    // Nothing is ever deleted: something already in the way is renamed aside.
    private fun move(from: File, into: File, shared: Set<String>) {
        val items = from.listFiles()?.filter { it.name !in shared }.orEmpty()
        if (items.isEmpty()) return
        into.mkdirs()
        items.forEach { item ->
            val target = File(into, item.name)
            if (target.exists()) check(target.renameTo(File(into, "${item.name}.old-${System.nanoTime()}"))) { "cannot move $target" }
            check(item.renameTo(target)) { "cannot move $item" }
        }
    }

    companion object {
        private const val FIRST = "main"

        fun of(context: Context): UserSpace {
            val data = context.dataDir
            fun inData(name: String, live: File, shared: Set<String> = emptySet()) =
                Root(live, { File(data, "spaces/$it/$name") }, shared)
            val external = context.getExternalFilesDir(null)
            return UserSpace(
                File(context.noBackupFilesDir, "spaces.json"),
                listOfNotNull(
                    inData("databases", File(data, "databases")),
                    inData("shared_prefs", File(data, "shared_prefs")),
                    // The wake-word model is large and belongs to the phone, not to a person.
                    inData("files", context.filesDir, setOf("vosk", "profileInstalled")),
                    external?.let { ext -> Root(File(ext, "PixDroid"), { File(ext, "spaces/$it") }) },
                )
            )
        }
    }
}
