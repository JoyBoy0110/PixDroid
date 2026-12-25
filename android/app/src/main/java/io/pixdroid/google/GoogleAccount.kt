package io.pixdroid.google

import android.accounts.Account
import android.content.Context
import android.net.LocalServerSocket
import android.net.LocalSocket
import android.os.Process
import com.google.android.gms.auth.api.identity.AuthorizationRequest
import com.google.android.gms.auth.api.identity.AuthorizationResult
import com.google.android.gms.auth.api.identity.ClearTokenRequest
import com.google.android.gms.auth.api.identity.Identity
import com.google.android.gms.auth.api.identity.RevokeAccessRequest
import com.google.android.gms.common.api.Scope
import com.google.android.gms.tasks.Task
import com.google.android.gms.tasks.Tasks
import io.pixdroid.AppLog
import io.pixdroid.account.UserSpace
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONObject
import java.util.concurrent.TimeUnit
import kotlin.concurrent.thread

/**
 * Google sign-in through Play services, which keeps the lasting grant (no client id in the app:
 * Google knows it by package and signing key). The backend asks for a one-hour token over a local
 * socket that only this app's own processes may use.
 */
object GoogleAccount {
    const val SOCKET = "pixdroid-google"

    private val SCOPES = mapOf(
        "gmail" to "https://mail.google.com/",
        "drive_read" to "https://www.googleapis.com/auth/drive.readonly",
        "drive_write" to "https://www.googleapis.com/auth/drive.file",
        // The app's own hidden Drive folder: where chats are saved. Asked for at sign-in.
        "appdata" to "https://www.googleapis.com/auth/drive.appdata",
    )

    // No email yet means signing in: Google shows its account picker.
    private fun request(email: String?, services: Collection<String>) = AuthorizationRequest.builder()
        .setRequestedScopes(services.map { Scope(SCOPES.getValue(it)) })
        .apply {
            if (email == null) setPrompt(AuthorizationRequest.Prompt.SELECT_ACCOUNT) else setAccount(Account(email, "com.google"))
        }
        .build()

    /** The consent for [services]. A result with a resolution needs Google's dialog first. */
    fun authorize(context: Context, email: String?, services: Collection<String>): Task<AuthorizationResult> =
        Identity.getAuthorizationClient(context).authorize(request(email, services))

    /** The email behind a token. Blocking. */
    fun whoIs(token: String): String {
        val request = Request.Builder().url("https://www.googleapis.com/drive/v3/about?fields=user(emailAddress)")
            .header("Authorization", "Bearer $token").build()
        OkHttpClient().newCall(request).execute().use { response ->
            val body = response.body.string()
            check(response.isSuccessful) { "Google Drive answered ${response.code}: ${body.take(300)}" }
            return JSONObject(body).getJSONObject("user").getString("emailAddress")
        }
    }

    /** A token without asking the person. Blocking: never call it on the main thread. */
    fun token(context: Context, service: String, refused: String = ""): String {
        val email = UserSpace.of(context).email() ?: error("Not signed in with Google (Preferences, You and accounts)")
        require(service in SCOPES) { "unknown service $service" }
        if (refused.isNotEmpty()) {
            Tasks.await(
                Identity.getAuthorizationClient(context).clearToken(ClearTokenRequest.builder().setToken(refused).build()),
                10, TimeUnit.SECONDS
            )
        }
        val result = Tasks.await(authorize(context, email, listOf(service)), 20, TimeUnit.SECONDS)
        if (result.hasResolution()) error("Google needs your OK again: open PixDroid, Preferences, You and accounts, and turn the switch on again")
        return result.accessToken ?: error("Google gave no token")
    }

    fun serve(context: Context) {
        val app = context.applicationContext
        thread(name = "google-tokens", isDaemon = true) {
            val server = runCatching { LocalServerSocket(SOCKET) }
                .getOrElse { AppLog.add("Google", "no token socket: ${it.message}"); return@thread }
            while (true) {
                runCatching { server.accept().use { answer(app, it) } }
                    .onFailure { AppLog.add("Google", "token request failed: ${it.message}") }
            }
        }
    }

    private fun answer(context: Context, socket: LocalSocket) {
        if (socket.peerCredentials.uid != Process.myUid()) return
        socket.soTimeout = 5000
        val ask = JSONObject(socket.inputStream.bufferedReader().readLine() ?: return)
        val out = JSONObject()
        runCatching { token(context, ask.getString("service"), ask.optString("refused")) }
            .onSuccess { out.put("token", it) }
            // Pass Google's own reason on, never a guess.
            .onFailure { out.put("error", it.cause?.message ?: it.message ?: it.javaClass.simpleName) }
        socket.outputStream.write((out.toString() + "\n").toByteArray())
    }
}
