package io.pixdroid.backend.config

import io.pixdroid.backend.api.GatewaySettingsStore
import io.ktor.client.HttpClient
import io.ktor.client.call.body
import io.ktor.client.engine.okhttp.OkHttp
import io.ktor.client.plugins.contentnegotiation.ContentNegotiation
import io.ktor.client.request.get
import io.ktor.client.request.header
import io.ktor.client.request.post
import io.ktor.client.request.put
import io.ktor.client.request.setBody
import io.ktor.client.statement.HttpResponse
import io.ktor.http.ContentType
import io.ktor.http.contentType
import io.ktor.http.isSuccess
import io.ktor.serialization.kotlinx.json.json
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import android.content.Context
import java.io.Closeable
import java.io.IOException

@Serializable
data class ConfigSchema(val sections: List<SchemaSection>)

@Serializable
data class SchemaSection(val key: String, val label: String, val fields: List<SchemaField>)

@Serializable
data class SchemaField(
    val key: String,
    val label: String,
    val group: String = "",
    val depth: Int = 0,
    val type: String,
    val secret: Boolean = false,
    val default: JsonElement = Json.parseToJsonElement("null"),
)

@Serializable
data class SaveConfigResult(
    val status: String? = null,
    val restart: Boolean = false,
    val error: String? = null,
)

class AuthException(message: String) : IOException(message)

class ConfigApiClient(private val settingsStore: GatewaySettingsStore, private val context: Context) : Closeable {
    private val baseUrl: String
        get() = settingsStore.settings.value.httpBaseUrl

    private val apiKey: String
        get() = settingsStore.settings.value.apiKey

    private val client = HttpClient(OkHttp) {
        // Reading a mailbox or a picture with a vision model takes longer than OkHttp's default 10 s wait.
        engine {
            config {
                readTimeout(5, java.util.concurrent.TimeUnit.MINUTES)
                writeTimeout(60, java.util.concurrent.TimeUnit.SECONDS)
            }
        }
        install(ContentNegotiation) {
            json(Json { ignoreUnknownKeys = true; isLenient = true })
        }
    }

    suspend fun getSchema(): ConfigSchema {
        return client.get("$baseUrl/api/config/schema") {
            if (apiKey.isNotEmpty()) header("Authorization", "Bearer $apiKey")
            header("Accept-Language", context.resources.configuration.locales[0].language)
        }.ensureSuccess().body()
    }

    suspend fun getConfig(): JsonObject {
        return client.get("$baseUrl/api/config") {
            if (apiKey.isNotEmpty()) header("Authorization", "Bearer $apiKey")
        }.ensureSuccess().body()
    }

    suspend fun saveConfig(config: JsonObject): SaveConfigResult {
        return client.put("$baseUrl/api/config") {
            contentType(ContentType.Application.Json)
            setBody(config)
            if (apiKey.isNotEmpty()) header("Authorization", "Bearer $apiKey")
        }.ensureSuccess().body()
    }

    /** Plain-text debug endpoints: "log" or "tools". */
    suspend fun getDebugText(kind: String): String {
        return client.get("$baseUrl/api/debug/$kind") {
            if (apiKey.isNotEmpty()) header("Authorization", "Bearer $apiKey")
        }.ensureSuccess().body()
    }

    /** Tool-free, history-free translation through the configured LLM. */
    suspend fun translate(text: String, from: String, to: String): String {
        val body = kotlinx.serialization.json.buildJsonObject {
            put("text", kotlinx.serialization.json.JsonPrimitive(text))
            put("from", kotlinx.serialization.json.JsonPrimitive(from))
            put("to", kotlinx.serialization.json.JsonPrimitive(to))
        }
        val resp: JsonObject = client.post("$baseUrl/api/translate") {
            contentType(ContentType.Application.Json)
            setBody(body)
            if (apiKey.isNotEmpty()) header("Authorization", "Bearer $apiKey")
        }.ensureSuccess().body()
        return resp["translation"]?.let { (it as kotlinx.serialization.json.JsonPrimitive).content }.orEmpty()
    }

    /** Asks the backend whether [text] describes an event. Returns null when it does not. */
    suspend fun extractEvent(text: String, nowLocal: String, imageDataUrl: String? = null, fileBase64: String? = null, fileName: String = "", fileMime: String = ""): JsonObject? {
        val body = kotlinx.serialization.json.buildJsonObject {
            put("text", kotlinx.serialization.json.JsonPrimitive(text))
            put("now", kotlinx.serialization.json.JsonPrimitive(nowLocal))
            if (imageDataUrl != null) put("image", kotlinx.serialization.json.JsonPrimitive(imageDataUrl))
            if (fileBase64 != null) {
                put("file", kotlinx.serialization.json.JsonPrimitive(fileBase64))
                put("file_name", kotlinx.serialization.json.JsonPrimitive(fileName))
                put("file_mime", kotlinx.serialization.json.JsonPrimitive(fileMime))
            }
        }
        val resp: JsonObject = client.post("$baseUrl/api/events/extract") {
            contentType(ContentType.Application.Json)
            setBody(body)
            if (apiKey.isNotEmpty()) header("Authorization", "Bearer $apiKey")
        }.ensureSuccess().body()
        val isEvent = (resp["is_event"] as? kotlinx.serialization.json.JsonPrimitive)?.content == "true"
        return if (isEvent) resp else null
    }

    suspend fun getRoutines(): kotlinx.serialization.json.JsonArray {
        return client.get("$baseUrl/api/routines") {
            if (apiKey.isNotEmpty()) header("Authorization", "Bearer $apiKey")
        }.ensureSuccess().body()
    }

    /** Replaces the whole routines list; the backend validates it and returns an error message on bad input. */
    suspend fun saveRoutines(list: kotlinx.serialization.json.JsonArray) {
        client.put("$baseUrl/api/routines") {
            contentType(ContentType.Application.Json)
            setBody(list)
            if (apiKey.isNotEmpty()) header("Authorization", "Bearer $apiKey")
        }.ensureSuccess()
    }

    /** Saved models: {"profiles":[{name,model,base_url,vision_model,has_key,active,cooling_seconds}],"auto_swap":bool}. */
    suspend fun getModels(vision: Boolean = false): JsonObject {
        return client.get("$baseUrl/api/${if (vision) "vision-models" else "models"}") {
            if (apiKey.isNotEmpty()) header("Authorization", "Bearer $apiKey")
        }.ensureSuccess().body()
    }

    /** Replaces the saved models. An empty api_key keeps the key already saved under that name. */
    suspend fun saveModels(body: JsonObject, vision: Boolean = false): JsonObject {
        return client.put("$baseUrl/api/${if (vision) "vision-models" else "models"}") {
            contentType(ContentType.Application.Json)
            setBody(body)
            if (apiKey.isNotEmpty()) header("Authorization", "Bearer $apiKey")
        }.ensureSuccess().body()
    }

    /** Switches the active model right away, no restart. */
    suspend fun activateModel(name: String, vision: Boolean = false): JsonObject {
        return client.post("$baseUrl/api/${if (vision) "vision-models" else "models"}/activate") {
            contentType(ContentType.Application.Json)
            setBody(JsonObject(mapOf("name" to kotlinx.serialization.json.JsonPrimitive(name))))
            if (apiKey.isNotEmpty()) header("Authorization", "Bearer $apiKey")
        }.ensureSuccess().body()
    }

    /** Sends a tiny picture to a saved vision model: {ok, message}. */
    suspend fun testVisionModel(name: String): JsonObject {
        return client.post("$baseUrl/api/vision-models/test") {
            contentType(ContentType.Application.Json)
            setBody(JsonObject(mapOf("name" to kotlinx.serialization.json.JsonPrimitive(name))))
            if (apiKey.isNotEmpty()) header("Authorization", "Bearer $apiKey")
        }.ensureSuccess().body()
    }

    /** Opens every new mail of the saved account in full and returns the events in them (see /api/mail/scan). */
    suspend fun scanMail(sinceUid: Int, nowLocal: String): JsonObject {
        val body = JsonObject(mapOf(
            "since_uid" to kotlinx.serialization.json.JsonPrimitive(sinceUid),
            "now" to kotlinx.serialization.json.JsonPrimitive(nowLocal),
        ))
        return client.post("$baseUrl/api/mail/scan") {
            if (apiKey.isNotEmpty()) header("Authorization", "Bearer $apiKey")
            contentType(io.ktor.http.ContentType.Application.Json)
            setBody(body)
        }.ensureSuccess().body()
    }

    suspend fun getEmail(): JsonObject {
        return client.get("$baseUrl/api/email") {
            if (apiKey.isNotEmpty()) header("Authorization", "Bearer $apiKey")
        }.ensureSuccess().body()
    }

    /** Saves the mail account. A blank password keeps the saved one. */
    suspend fun saveEmail(body: JsonObject): JsonObject {
        return client.put("$baseUrl/api/email") {
            contentType(ContentType.Application.Json)
            setBody(body)
            if (apiKey.isNotEmpty()) header("Authorization", "Bearer $apiKey")
        }.ensureSuccess().body()
    }

    /** Sends a short test mail (to [to], or to the account itself when blank). Throws with the server's reason on failure. */
    suspend fun testEmail(to: String): JsonObject {
        return client.post("$baseUrl/api/email/test") {
            contentType(ContentType.Application.Json)
            setBody(JsonObject(mapOf("to" to kotlinx.serialization.json.JsonPrimitive(to))))
            if (apiKey.isNotEmpty()) header("Authorization", "Bearer $apiKey")
        }.ensureSuccess().body()
    }

    suspend fun clearDebugLog() {
        client.post("$baseUrl/api/debug/clear") {
            if (apiKey.isNotEmpty()) header("Authorization", "Bearer $apiKey")
        }.ensureSuccess()
    }

    override fun close() {
        client.close()
    }

    private suspend fun HttpResponse.ensureSuccess(): HttpResponse {
        if (!status.isSuccess()) {
            val error = runCatching { body<SaveConfigResult>().error }.getOrNull()
            val message = "HTTP ${status.value}: ${error ?: "request failed"}"
            if (status.value == 403) throw AuthException(message)
            throw IOException(message)
        }
        return this
    }
}
