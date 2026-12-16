package io.pixdroid.assistant.actions

import android.Manifest
import android.content.Context
import android.content.Intent
import android.net.Uri
import io.pixdroid.core.data.remote.dto.ToolRequest
import io.pixdroid.core.data.remote.dto.ToolResponse

class CommunicationActionHandler(private val controller: io.pixdroid.assistant.DeviceController? = null) : ActionHandler {
    companion object {
        private val PHONE_NUMBER_RE = Regex("^[0-9+\\-() #*]+$")
        private val EMAIL_RE = Regex("^[^@\\s]+@[^@\\s]+\\.[^@\\s]+$")
    }

    override val supportedActions = setOf("dial", "call", "compose_sms", "compose_email", "send_whatsapp")

    override fun requiredPermissions(action: String): List<PermissionRequirement> {
        val contacts = PermissionRequirement.Runtime(Manifest.permission.READ_CONTACTS, "Contacts read access")
        return when (action) {
            "call" -> listOf(PermissionRequirement.Runtime(Manifest.permission.CALL_PHONE, "Phone call access"), contacts)
            "dial", "compose_sms", "send_whatsapp" -> listOf(contacts)
            else -> emptyList()
        }
    }

    /**
     * The number to use: the explicit one, or the one found for contact_name.
     * Returns the number and a label for the reply, or an error response.
     */
    private fun numberFor(request: ToolRequest, context: Context): Pair<String, String>? {
        request.stringParam("phone_number")?.takeIf { it.isNotBlank() }?.let { return it to it }
        return null
    }

    private fun resolveNumber(request: ToolRequest, context: Context): Result<Pair<String, String>> {
        numberFor(request, context)?.let { return Result.success(it) }
        val name = request.stringParam("contact_name")?.takeIf { it.isNotBlank() }
            ?: return Result.failure(IllegalArgumentException("phone_number or contact_name required"))
        return try {
            when (val r = ContactResolver.resolve(context, name)) {
                is Resolution.Found -> Result.success(r.number to "${r.name} (${r.number})")
                is Resolution.Ambiguous -> Result.failure(
                    IllegalArgumentException("Several contacts match \"$name\": ${r.names.joinToString("; ")}. Ask the user which one, then call again with that exact name.")
                )
                Resolution.NotFound -> Result.failure(
                    IllegalArgumentException("No contact with a phone number matches \"$name\". Try another spelling or language, or search_contacts.")
                )
            }
        } catch (e: SecurityException) {
            Result.failure(IllegalArgumentException("Contacts permission not granted."))
        }
    }

    override suspend fun handle(request: ToolRequest, context: Context): ToolResponse {
        return when (request.action) {
            "dial" -> handleDial(request, context)
            "call" -> handleCall(request, context)
            "compose_sms" -> handleComposeSms(request, context)
            "compose_email" -> handleComposeEmail(request, context)
            "send_whatsapp" -> handleSendWhatsApp(request, context)
            else -> ToolResponse(request.requestId, false, error = "Unknown communication action")
        }
    }

    private fun handleDial(request: ToolRequest, context: Context): ToolResponse {
        val (phone, label) = resolveNumber(request, context).getOrElse {
            return ToolResponse(request.requestId, false, error = it.message ?: "Could not find the number")
        }
        if (!PHONE_NUMBER_RE.matches(phone)) {
            return ToolResponse(request.requestId, false, error = "Invalid phone number: only digits, +, -, (), spaces, #, * are allowed")
        }

        val intent = Intent(Intent.ACTION_DIAL).apply {
            data = Uri.parse("tel:$phone")
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        return launchActivity(request, context, intent, "Dialer opened with: $label")
    }

    // Places the call immediately (needs CALL_PHONE); "dial" only opens the dialer.
    private fun handleCall(request: ToolRequest, context: Context): ToolResponse {
        val (phone, label) = resolveNumber(request, context).getOrElse {
            return ToolResponse(request.requestId, false, error = it.message ?: "Could not find the number")
        }
        if (!PHONE_NUMBER_RE.matches(phone)) {
            return ToolResponse(request.requestId, false, error = "Invalid phone number: only digits, +, -, (), spaces, #, * are allowed")
        }

        val intent = Intent(Intent.ACTION_CALL).apply {
            data = Uri.parse("tel:" + Uri.encode(phone))
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        return launchActivity(request, context, intent, "Calling: $label")
    }

    private fun handleComposeSms(request: ToolRequest, context: Context): ToolResponse {
        val (phone, label) = resolveNumber(request, context).getOrElse {
            return ToolResponse(request.requestId, false, error = it.message ?: "Could not find the number")
        }
        if (!PHONE_NUMBER_RE.matches(phone)) {
            return ToolResponse(request.requestId, false, error = "Invalid phone number: only digits, +, -, (), spaces, #, * are allowed")
        }

        val intent = Intent(Intent.ACTION_SENDTO).apply {
            data = Uri.parse("smsto:$phone")
            request.stringParam("message")?.let {
                putExtra("sms_body", it)
            }
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        return launchActivity(request, context, intent, "SMS compose opened for: $label")
    }

    private suspend fun handleComposeEmail(request: ToolRequest, context: Context): ToolResponse {
        val to = request.stringParam("to")
            ?: return ToolResponse(request.requestId, false, error = "to required")
        if (!EMAIL_RE.matches(to)) {
            return ToolResponse(request.requestId, false, error = "Invalid email address: $to")
        }

        if (request.boolParam("send") == true) {
            val ctl = controller ?: io.pixdroid.assistant.DeviceController()
            return try {
                when (EmailSender.send(context, ctl, to, request.stringParam("subject"), request.stringParam("body"), request.stringParam("account"))) {
                    EmailSender.Outcome.SENT -> ToolResponse(request.requestId, true, result = "Email sent to $to")
                    EmailSender.Outcome.NEEDS_ACCESSIBILITY -> {
                        val restricted = io.pixdroid.prefs.RestrictedSettings.openFix(context)
                        ToolResponse(
                            request.requestId, false,
                            error = if (restricted) {
                                "Cannot send automatically: Android is blocking PixDroid's accessibility access because the app was installed from a file. " +
                                    "I opened PixDroid's App info. Tell the user: tap the three dots at the top right, choose 'Allow restricted settings', " +
                                    "then turn PixDroid on in Accessibility and ask again. The email was NOT sent."
                            } else {
                                "Cannot send automatically: PixDroid's accessibility service is off. I opened Accessibility settings. " +
                                    "Tell the user in one short sentence to turn on PixDroid there, then ask again. The email was NOT sent."
                            }
                        )
                    }
                    EmailSender.Outcome.OPENED_ONLY -> ToolResponse(
                        request.requestId, true,
                        result = "The email to $to was NOT sent: the mail app did not come to the screen or its Send button could not be pressed. " +
                            "Tell the user it is not sent yet, in one short sentence. For sending silently in the background without the mail app on screen, " +
                            "they can set up their own mail account (Gmail app password) in Preferences, Email."
                    )
                }
            } catch (e: Exception) {
                ToolResponse(request.requestId, false, error = "Could not open the mail app: ${e.message}")
            }
        }

        val intent = Intent(Intent.ACTION_SENDTO).apply {
            data = Uri.parse("mailto:$to")
            request.stringParam("subject")?.let {
                putExtra(Intent.EXTRA_SUBJECT, it)
            }
            request.stringParam("body")?.let {
                putExtra(Intent.EXTRA_TEXT, it)
            }
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        return launchActivity(request, context, intent, "Email compose opened for: $to")
    }

    private suspend fun handleSendWhatsApp(request: ToolRequest, context: Context): ToolResponse {
        val (phone, label) = resolveNumber(request, context).getOrElse {
            return ToolResponse(request.requestId, false, error = it.message ?: "Could not find the number")
        }
        if (!PHONE_NUMBER_RE.matches(phone)) {
            return ToolResponse(request.requestId, false, error = "Invalid phone number: only digits, +, -, (), spaces, #, * are allowed")
        }
        val message = request.stringParam("message")?.takeIf { it.isNotBlank() }
            ?: return ToolResponse(request.requestId, false, error = "message required")
        val ctl = controller ?: io.pixdroid.assistant.DeviceController()
        return try {
            when (WhatsAppSender.send(context, ctl, phone, message)) {
                WhatsAppSender.Outcome.SENT -> ToolResponse(request.requestId, true, result = "WhatsApp message sent to $label")
                WhatsAppSender.Outcome.OPENED_ONLY -> ToolResponse(
                    request.requestId, true,
                    result = "WhatsApp chat with $label opened with the message filled in, but it was NOT sent automatically " +
                        "(turn on PixDroid in Accessibility settings, or press Send). Tell the user it is not sent yet."
                )
                WhatsAppSender.Outcome.NOT_INSTALLED -> ToolResponse(request.requestId, false, error = "WhatsApp is not installed")
            }
        } catch (e: Exception) {
            ToolResponse(request.requestId, false, error = "Could not open WhatsApp: ${e.message}")
        }
    }
}
