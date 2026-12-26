package io.pixdroid.account

import android.content.Context
import io.pixdroid.AppLog
import io.pixdroid.core.data.local.AppDatabase
import io.pixdroid.core.data.local.entity.ConversationEntity
import io.pixdroid.core.data.local.entity.MessageEntity
import io.pixdroid.feature.chat.UserProfile
import io.pixdroid.google.GoogleAccount
import io.pixdroid.prefs.PixPrefs
import io.pixdroid.prefs.PixStorage
import io.pixdroid.wake.VoiceSampleRecorder
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.io.File
import java.util.zip.GZIPInputStream
import java.util.zip.GZIPOutputStream

/**
 * Saves the account's chats, memory and voice samples in Drive's hidden app folder. For chats and memory the
 * phone stays the working copy: read what is there, merge, write it back, then apply to the phone.
 * Voice samples are not used by the app, so they move to Drive and leave the phone.
 */
object DriveSync {
    private const val API = "https://www.googleapis.com"
    private const val NAME = "pixdroid.json.gz"
    private const val SAMPLE = "wake-sample_"
    private const val BASE = "sync_base.json"
    private const val LIMIT = 5 * 1024 * 1024
    private val http = OkHttpClient()
    private val lock = Mutex()

    suspend fun sync(context: Context, db: AppDatabase) = lock.withLock {
        withContext(Dispatchers.IO) {
            val drive = signIn(context)
            syncChats(context, db, drive)
            uploadSamples(context, drive)
        }
    }

    /**
     * Brings everything back to this phone, then deletes it from Drive. A file is deleted only after it
     * is here, and saving stays on Drive if anything fails, so it can be tried again.
     */
    suspend fun moveToPhone(context: Context, db: AppDatabase) = lock.withLock {
        withContext(Dispatchers.IO) {
            val drive = signIn(context)
            syncChats(context, db, drive)
            val prefs = PixPrefs.from(context)
            val here = PixStorage.files(context, VoiceSampleRecorder.SUB_DIR).associateBy { it.name }
            drive.list("name contains '$SAMPLE'").forEach { file ->
                val name = safeName(file.name) ?: return@forEach
                if (here[name]?.read?.invoke()?.size?.toLong() != file.size) {
                    val bytes = drive.download(file.id)
                    check(bytes.size.toLong() == file.size) { "a recording did not download completely" }
                    PixStorage.openOutput(context, VoiceSampleRecorder.SUB_DIR, name, "audio/wav")!!.use { it.write(bytes) }
                }
                drive.delete(file.id)
                prefs.driveSamples -= name
            }
            drive.list("name='$NAME'").forEach { drive.delete(it.id) }
            // Without this, a later sync would read the missing copy's entries as deletions.
            File(context.filesDir, BASE).delete()
            prefs.driveSamples = emptySet()
            prefs.saveToDrive = false
            AppLog.add("Drive", "moved to this phone")
        }
    }

    /** Uploads each recording and removes it from the phone once Drive holds all of it. */
    private fun uploadSamples(context: Context, drive: Drive) {
        val prefs = PixPrefs.from(context)
        val remote = drive.list("name contains '$SAMPLE'").associateBy { it.name }
        PixStorage.files(context, VoiceSampleRecorder.SUB_DIR).filter { it.name.endsWith(".wav") }.forEach { local ->
            val bytes = local.read()
            val old = remote[SAMPLE + local.name]
            if (old?.size != bytes.size.toLong()) {
                val id = old?.id ?: drive.create(SAMPLE + local.name, "audio/wav")
                check(drive.upload(id, bytes, "audio/wav") == bytes.size.toLong()) { "a recording did not upload completely" }
            }
            local.delete()
        }
        prefs.driveSamples = drive.list("name contains '$SAMPLE'").mapNotNull { safeName(it.name) }.toSet()
    }

    /** The file name of a recording in Drive, or null for one that could escape its folder. */
    internal fun safeName(remote: String) =
        remote.removePrefix(SAMPLE).takeIf { remote.startsWith(SAMPLE) && '/' !in it && it.endsWith(".wav") }

    private class Remote(val id: String, val name: String, val size: Long)

    /** The few calls to the app's hidden Drive folder. */
    private class Drive(private val context: Context, private var token: String) {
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

        /** Every match, oldest first. */
        fun list(query: String): List<Remote> {
            val found = mutableListOf<Remote>()
            var page: String? = null
            do {
                val url = "$API/drive/v3/files".toHttpUrl().newBuilder()
                    .addQueryParameter("spaces", "appDataFolder")
                    .addQueryParameter("q", query)
                    .addQueryParameter("orderBy", "createdTime")
                    .addQueryParameter("fields", "nextPageToken,files(id,name,size)")
                    .apply { page?.let { addQueryParameter("pageToken", it) } }
                    .build()
                val json = JSONObject(String(call { url(url) }))
                val files = json.getJSONArray("files")
                for (i in 0 until files.length()) {
                    val f = files.getJSONObject(i)
                    found += Remote(f.getString("id"), f.getString("name"), f.optLong("size"))
                }
                page = json.optString("nextPageToken").ifEmpty { null }
            } while (page != null)
            return found
        }

        fun download(id: String) = call { url("$API/drive/v3/files/$id?alt=media") }

        fun create(name: String, mime: String): String {
            val meta = JSONObject().put("name", name).put("mimeType", mime).put("parents", JSONArray().put("appDataFolder"))
            val body = meta.toString().toRequestBody("application/json".toMediaType())
            return JSONObject(String(call { url("$API/drive/v3/files?fields=id").post(body) })).getString("id")
        }

        /** Returns the size Drive now holds. */
        fun upload(id: String, bytes: ByteArray, mime: String): Long = JSONObject(
            String(call { url("$API/upload/drive/v3/files/$id?uploadType=media&fields=size").patch(bytes.toRequestBody(mime.toMediaType())) })
        ).optLong("size", -1)

        fun delete(id: String) {
            call { url("$API/drive/v3/files/$id").delete() }
        }
    }

    private fun signIn(context: Context): Drive {
        check(PixPrefs.from(context).saveToDrive && UserSpace.of(context).email() != null) { "Saving to Drive is off" }
        return Drive(context, GoogleAccount.token(context, "appdata"))
    }

    private suspend fun syncChats(context: Context, db: AppDatabase, drive: Drive) {
        // The oldest one, so two devices that create the file at once still agree.
        var id = drive.list("name='$NAME'").firstOrNull()?.id
        val remote = id?.let { file ->
            val bytes = drive.download(file)
            // Unreadable text throws here and the file is left as it is.
            if (bytes.isEmpty()) null else Snapshot.decode(GZIPInputStream(bytes.inputStream()).bufferedReader().readText())
        }

        val baseFile = File(context.filesDir, BASE)
        val base = if (baseFile.exists()) Snapshot.decode(baseFile.readText()) else Snapshot()
        val local = read(context, db)
        val merged = Snapshot.merge(base, local, remote)

        if (merged != remote) {
            val packed = ByteArrayOutputStream().also { out -> GZIPOutputStream(out).use { it.write(merged.encode().toByteArray()) } }.toByteArray()
            // shortcut: Drive's simple upload takes 5 MB. Use a resumable upload beyond that.
            check(packed.size <= LIMIT) { "Your chats are over 5 MB compressed, too large to save for now" }
            val file = id ?: drive.create(NAME, "application/gzip")
            drive.upload(file, packed, "application/gzip")
        }
        apply(context, db, local, merged)
        baseFile.writeText(merged.encode())
        AppLog.add("Drive", "saved: ${merged.chats.size} chats, ${merged.messages.size} messages")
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
