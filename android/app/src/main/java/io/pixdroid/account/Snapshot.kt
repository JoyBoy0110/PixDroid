package io.pixdroid.account

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.boolean
import kotlinx.serialization.json.int
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.long

data class Chat(val id: String, val title: String, val pinned: Boolean, val createdAt: Long, val updatedAt: Long)

data class Msg(
    val id: String,
    val chat: String,
    val content: String,
    val sender: String,
    val timestamp: Long,
    val status: String,
    val type: String? = null,
    val thoughts: String? = null,
    val thinkingMs: Long = 0
)

/**
 * What an account keeps in Drive. [files] are memory notes by path, [settings] a few named values.
 * No keys or passwords belong here.
 */
data class Snapshot(
    val chats: Map<String, Chat> = emptyMap(),
    val messages: Map<String, Msg> = emptyMap(),
    val files: Map<String, String> = emptyMap(),
    val settings: Map<String, String> = emptyMap()
) {
    fun encode(): String = JsonObject(
        mapOf(
            "v" to JsonPrimitive(VERSION),
            "chats" to JsonArray(chats.values.sortedBy { it.id }.map { c ->
                obj("id" to c.id, "title" to c.title, "pinned" to c.pinned, "createdAt" to c.createdAt, "updatedAt" to c.updatedAt)
            }),
            "messages" to JsonArray(messages.values.sortedWith(compareBy({ it.timestamp }, { it.id })).map { m ->
                obj(
                    "id" to m.id, "chat" to m.chat, "content" to m.content, "sender" to m.sender, "timestamp" to m.timestamp,
                    "status" to m.status, "type" to m.type, "thoughts" to m.thoughts, "thinkingMs" to m.thinkingMs
                )
            }),
            "files" to JsonObject(files.toSortedMap().mapValues { JsonPrimitive(it.value) }),
            "settings" to JsonObject(settings.toSortedMap().mapValues { JsonPrimitive(it.value) }),
        )
    ).toString()

    companion object {
        const val VERSION = 1

        /** Throws on text it can't read, so the caller never writes over it. */
        fun decode(text: String): Snapshot {
            val o = Json.parseToJsonElement(text).jsonObject
            val v = o.getValue("v").jsonPrimitive.int
            require(v <= VERSION) { "The copy in Drive was saved by a newer PixDroid. Update this phone first." }
            fun JsonObject.text(k: String) = this[k]?.jsonPrimitive?.takeIf { it.isString }?.content
            fun JsonObject.num(k: String) = getValue(k).jsonPrimitive.long
            fun strings(k: String) = o.getValue(k).jsonObject.mapValues { it.value.jsonPrimitive.content }
            return Snapshot(
                chats = o.getValue("chats").jsonArray.map { it.jsonObject }.map {
                    Chat(it.text("id")!!, it.text("title")!!, it.getValue("pinned").jsonPrimitive.boolean, it.num("createdAt"), it.num("updatedAt"))
                }.associateBy { it.id },
                messages = o.getValue("messages").jsonArray.map { it.jsonObject }.map {
                    Msg(
                        it.text("id")!!, it.text("chat")!!, it.text("content")!!, it.text("sender")!!, it.num("timestamp"),
                        it.text("status")!!, it.text("type"), it.text("thoughts"), it.num("thinkingMs")
                    )
                }.associateBy { it.id },
                files = strings("files"),
                settings = strings("settings"),
            )
        }

        private fun obj(vararg pairs: Pair<String, Any?>) = JsonObject(
            pairs.mapNotNull { (k, v) ->
                val json: JsonElement = when (v) {
                    null -> return@mapNotNull null
                    is Boolean -> JsonPrimitive(v)
                    is Number -> JsonPrimitive(v)
                    else -> JsonPrimitive(v.toString())
                }
                k to json
            }.toMap()
        )

        /**
         * Three-way merge. [base] is what both sides agreed on last time, which tells a deletion from
         * something new. With no [remote] copy there is nothing to delete by, so everything here stays.
         */
        fun merge(base: Snapshot, local: Snapshot, remote: Snapshot?): Snapshot {
            if (remote == null) return local
            val messages = three(base.messages, local.messages, remote.messages) { _, mine, _ -> mine }
            val chats = three(base.chats, local.chats, remote.chats) { b, mine, theirs ->
                // A new phone's empty first chat must not rename the saved one.
                val keepMine = mine != b && !(b == null && mine.title.isEmpty())
                (if (keepMine) mine else theirs).copy(updatedAt = maxOf(mine.updatedAt, theirs.updatedAt))
            }.toMutableMap()
            // A chat deleted on one device but written to on another comes back with the new messages.
            messages.values.map { it.chat }.distinct().filter { it !in chats }.forEach { id ->
                (local.chats[id] ?: remote.chats[id])?.let { chats[id] = it }
            }
            return Snapshot(
                chats = chats,
                messages = messages,
                files = three(base.files, local.files, remote.files) { b, mine, theirs ->
                    when {
                        mine == b -> theirs
                        theirs == b || mine == theirs -> mine
                        // Both changed: keep the lines of both.
                        else -> (mine.lines() + theirs.lines().filter { it !in mine.lines() }).joinToString("\n")
                    }
                },
                settings = three(base.settings, local.settings, remote.settings) { b, mine, theirs -> if (mine == b) theirs else mine },
            )
        }

        private fun <T : Any> three(
            base: Map<String, T>,
            local: Map<String, T>,
            remote: Map<String, T>,
            both: (base: T?, mine: T, theirs: T) -> T
        ): Map<String, T> = (local.keys + remote.keys).mapNotNull { key ->
            val mine = local[key]
            val theirs = remote[key]
            val value = if (mine != null && theirs != null) {
                both(base[key], mine, theirs)
            } else {
                // Only one side has it: gone if the other side deleted it unchanged.
                (mine ?: theirs)?.takeIf { it != base[key] }
            }
            value?.let { key to it }
        }.toMap()
    }
}
