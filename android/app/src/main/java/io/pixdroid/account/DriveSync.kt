package io.pixdroid.account

import android.content.Context
import io.pixdroid.AppLog
import io.pixdroid.core.data.local.AppDatabase
import io.pixdroid.core.data.local.entity.ConversationEntity
import io.pixdroid.core.data.local.entity.MessageEntity
import io.pixdroid.feature.chat.UserProfile
import io.pixdroid.google.GoogleAccount
import io.pixdroid.prefs.PixPrefs
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.io.File
import java.util.zip.GZIPInputStream
import java.util.zip.GZIPOutputStream

/**
 * Saves the account's chats and memory in Drive's hidden app folder. The phone stays the working copy:
 * read what is there, merge, write it back, then apply to the phone.
 */
object DriveSync {
    private const val API = "https://www.googleapis.com"
    private const val NAME = "pixdroid.json.gz"
    private const val LIMIT = 5 * 1024 * 1024
    private val http = OkHttpClient()
    private val lock = Mutex()

    suspend fun sync(context: Context, db: AppDatabase) = lock.withLock {
        withContext(Dispatchers.IO) {
            val prefs = PixPrefs.from(context)
            check(prefs.saveToDrive && UserSpace.of(context).email() != null) { "Saving to Drive is off" }
            var token = GoogleAccount.token(context, "appdata")
            fun call(build: Request.Builder.() -> Unit): ByteArray {
                for (attempt in 0..1) {
                    val request = Request.Builder().apply(build).header("Authorization", "Bearer $token").build()
                    http.newCall(request).execute().use { response ->
                        if (response.code == 401 && attempt == 0) {
                            token = GoogleAccount.token(context, "appdata", token)
                        } else {
                            val bytes = response.body.bytes()
                            check(response.isSuccessful) { "Google Drive answered ${response.code}: ${String(bytes).take(300)}" }
                            return bytes
                        }
                    }
                }
                error("Google Drive refused the sign-in")
            }

            // The oldest one, so two devices that create the file at once still agree.
            val found = JSONObject(
                String(call { url("$API/drive/v3/files?spaces=appDataFolder&q=name%3D'$NAME'&orderBy=createdTime&pageSize=1&fields=files(id)") })
            ).getJSONArray("files")
            var id = found.optJSONObject(0)?.getString("id")
            val remote = id?.let { file ->
                val bytes = call { url("$API/drive/v3/files/$file?alt=media") }
                // Unreadable text throws here and the file is left as it is.
                if (bytes.isEmpty()) null else Snapshot.decode(GZIPInputStream(bytes.inputStream()).bufferedReader().readText())
            }

            val baseFile = File(context.filesDir, "sync_base.json")
            val base = if (baseFile.exists()) Snapshot.decode(baseFile.readText()) else Snapshot()
            val local = read(context, db)
            val merged = Snapshot.merge(base, local, remote)

            if (merged != remote) {
                val packed = ByteArrayOutputStream().also { out -> GZIPOutputStream(out).use { it.write(merged.encode().toByteArray()) } }.toByteArray()
                // shortcut: Drive's simple upload takes 5 MB. Use a resumable upload beyond that.
                check(packed.size <= LIMIT) { "Your chats are over 5 MB compressed, too large to save for now" }
                if (id == null) {
                    val meta = """{"name":"$NAME","parents":["appDataFolder"]}""".toRequestBody("application/json".toMediaType())
                    id = JSONObject(String(call { url("$API/drive/v3/files?fields=id").post(meta) })).getString("id")
                }
                call { url("$API/upload/drive/v3/files/$id?uploadType=media").patch(packed.toRequestBody("application/gzip".toMediaType())) }
            }
            apply(context, db, local, merged)
            baseFile.writeText(merged.encode())
            AppLog.add("Drive", "saved: ${merged.chats.size} chats, ${merged.messages.size} messages")
        }
    }

    private fun memoryDir(context: Context) = File(context.filesDir, ".pixdroid/data/memory")

    private suspend fun read(context: Context, db: AppDatabase): Snapshot {
        val dir = memoryDir(context)
        val prefs = PixPrefs.from(context)
        return Snapshot(
            chats = db.conversationDao().observeAll().first()
                .map { Chat(it.id, it.title, it.pinned, it.createdAt, it.updatedAt) }.associateBy { it.id },
            // Pictures stay on the phone: they are large and their paths mean nothing elsewhere.
            messages = db.messageDao().all().map {
                Msg(it.id, it.conversationId, it.content, it.sender, it.timestamp, it.status, it.messageType, it.thoughts, it.thinkingMs)
            }.associateBy { it.id },
            files = dir.walkTopDown().filter { it.isFile && it.extension == "md" }
                .associate { it.relativeTo(dir).path to it.readText() },
            settings = listOfNotNull(
                UserProfile.callName(context).takeIf { it.isNotEmpty() }?.let { "call_name" to it },
                prefs.customPersonalitiesJson.takeIf { it.isNotEmpty() }?.let { "personalities" to it },
            ).toMap(),
        )
    }

    /** Changes only what differs from [before], so anything written meanwhile is left alone. */
    private suspend fun apply(context: Context, db: AppDatabase, before: Snapshot, after: Snapshot) {
        val messages = db.messageDao()
        after.messages.values.filter { it.id !in before.messages }.forEach {
            messages.insert(
                MessageEntity(it.id, it.content, it.sender, null, it.timestamp, it.status, it.type, it.chat, it.thoughts, it.thinkingMs)
            )
        }
        (before.messages.keys - after.messages.keys).forEach { messages.deleteById(it) }
        val chats = db.conversationDao()
        after.chats.values.filter { it != before.chats[it.id] }.forEach {
            chats.upsert(ConversationEntity(it.id, it.title, it.pinned, it.createdAt, it.updatedAt))
        }
        (before.chats.keys - after.chats.keys).forEach { chats.delete(it) }

        val dir = memoryDir(context)
        after.files.filter { it.value != before.files[it.key] }.forEach { (path, text) ->
            val file = File(dir, path)
            // A path from outside must stay inside the memory folder.
            if (!file.canonicalPath.startsWith(dir.canonicalPath + File.separator)) return@forEach
            file.parentFile?.mkdirs()
            if (file.exists()) file.copyTo(File(file.path + ".bak"), overwrite = true)
            file.writeText(text)
        }
        (before.files.keys - after.files.keys).forEach { File(dir, it).let { f -> if (f.exists()) f.renameTo(File(f.path + ".bak")) } }

        after.settings["call_name"]?.let { if (it != before.settings["call_name"]) UserProfile.setCallName(context, it) }
        after.settings["personalities"]?.let {
            if (it != before.settings["personalities"]) PixPrefs.from(context).customPersonalitiesJson = it
        }
    }
}
