package io.pixdroid.assistant

import android.content.Context
import android.content.Intent
import android.content.pm.ApplicationInfo
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.Rect
import android.os.Build
import android.util.Base64
import androidx.core.net.toUri
import android.util.Log
import android.view.accessibility.AccessibilityNodeInfo
import io.pixdroid.core.data.remote.dto.ToolRequest
import io.pixdroid.core.data.remote.dto.ToolResponse
import io.pixdroid.feature.chat.voice.ScreenshotSource
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.longOrNull
import io.pixdroid.assistant.actions.*
import java.io.ByteArrayOutputStream

class ToolRequestHandler(
    private val context: Context,
    private val deviceController: DeviceController,
    private val screenshotSource: ScreenshotSource,
    private val setOverlayVisibility: (Boolean) -> Unit,
    private val onAccessibilityNeeded: () -> Unit
) {

    private val actionHandlers: List<ActionHandler> = listOf(
        AlarmActionHandler(),
        CalendarActionHandler(),
        ContactsActionHandler(),
        CommunicationActionHandler(deviceController),
        MediaActionHandler(),
        NavigationActionHandler(),
        DeviceControlActionHandler(),
        SettingsActionHandler(),
        WebActionHandler(),
        ClipboardActionHandler(),
        NotificationsActionHandler(),
    )

    private val handlerMap: Map<String, ActionHandler> = actionHandlers
        .flatMap { handler -> handler.supportedActions.map { it to handler } }
        .toMap()

    private val permissionRequester = PermissionRequester(context)

    suspend fun handle(request: ToolRequest): ToolResponse {
        return try {
            when (request.action) {
                // Core actions handled directly
                "search_apps" -> handleSearchApps(request)
                "app_info" -> handleAppInfo(request)
                "launch_app" -> handleLaunchApp(request)
                "screenshot" -> handleScreenshot(request)
                "get_ui_tree" -> handleGetUiTree(request)
                "read_screen" -> handleReadScreen(request)
                "tap" -> handleTap(request)
                "swipe" -> handleSwipe(request)
                "text" -> handleText(request)
                "keyevent" -> handleKeyEvent(request)
                "broadcast" -> handleBroadcast(request)
                "intent" -> handleIntent(request)
                // Delegate to category handlers
                else -> {
                    val handler = handlerMap[request.action]
                        ?: return ToolResponse(
                            requestId = request.requestId,
                            success = false,
                            error = "Unknown action: ${request.action}"
                        )
                    ensurePermissions(request, handler)?.let { return it }
                    handler.handle(request, context)
                }
            }
        } catch (e: Exception) {
            Log.e(TAG, "Error handling tool request: ${request.action}", e)
            ToolResponse(
                requestId = request.requestId,
                success = false,
                error = "Error: ${e.message}"
            )
        }
    }

    private suspend fun ensurePermissions(
        request: ToolRequest,
        handler: ActionHandler
    ): ToolResponse? {
        val requirements = handler.requiredPermissions(request.action)
        if (requirements.isEmpty()) return null

        for (req in requirements) {
            when (req) {
                is PermissionRequirement.Runtime -> {
                    val granted = permissionRequester.request(req.permission)
                    if (!granted) {
                        return ToolResponse(
                            requestId = request.requestId,
                            success = false,
                            error = "Permission denied: ${req.description}. Please grant the permission and try again."
                        )
                    }
                }
                is PermissionRequirement.Special -> {
                    if (!req.check(context)) {
                        val intent = req.settingsIntent
                            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                        context.startActivity(intent)
                        return ToolResponse(
                            requestId = request.requestId,
                            success = false,
                            error = "${req.description} is not granted. Settings screen has been opened. Please grant the permission and try again."
                        )
                    }
                }
            }
        }
        return null
    }

    private fun requireAccessibility(request: ToolRequest): ToolResponse? {
        if (!deviceController.isAvailable) {
            onAccessibilityNeeded()
            return ToolResponse(
                requestId = request.requestId,
                success = false,
                error = "accessibility_required"
            )
        }
        return null
    }

    private suspend fun <T> withOverlayHidden(block: suspend () -> T): T {
        return try {
            withContext(Dispatchers.Main) { setOverlayVisibility(false) }
            delay(150)
            block()
        } finally {
            withContext(Dispatchers.Main) { setOverlayVisibility(true) }
        }
    }

    private fun handleSearchApps(request: ToolRequest): ToolResponse {
        val query = request.params?.get("query")?.jsonPrimitive?.contentOrNull
            ?: return ToolResponse(request.requestId, false, error = "query required")

        val pm = context.packageManager
        val q = query.lowercase()
        // Apps with an icon first: loading the label of every installed package takes about a second.
        val launcher = pm.queryIntentActivities(Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER), 0)
            .map { it.loadLabel(pm).toString() to it.activityInfo.packageName }
            .filter { (label, pkg) -> label.lowercase().contains(q) || pkg.lowercase().contains(q) }
            .distinctBy { it.second }
            .sortedBy { it.first.lowercase() }
            .map { (label, pkg) -> "$label ($pkg)" }
        val matches = launcher.ifEmpty {
            pm.getInstalledApplications(0)
                .filter { it.packageName.lowercase().contains(q) || pm.getApplicationLabel(it).toString().lowercase().contains(q) }
                .map { "${pm.getApplicationLabel(it)} (${it.packageName}) [no launcher icon]" }
                .sorted()
        }

        return if (matches.isEmpty()) {
            ToolResponse(request.requestId, true, result = "No apps found matching \"$query\"")
        } else {
            ToolResponse(
                requestId = request.requestId,
                success = true,
                result = "Found ${matches.size} app(s) matching \"$query\":\n${matches.take(MAX_APPS).joinToString("\n")}"
            )
        }
    }

    private fun handleAppInfo(request: ToolRequest): ToolResponse {
        val packageName = request.params?.get("package_name")?.jsonPrimitive?.contentOrNull
            ?: return ToolResponse(request.requestId, false, error = "package_name required")

        val pm = context.packageManager
        return try {
            val info = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                pm.getPackageInfo(packageName, PackageManager.PackageInfoFlags.of(0))
            } else {
                @Suppress("DEPRECATION")
                pm.getPackageInfo(packageName, 0)
            }
            val appInfo = info.applicationInfo
            val label = appInfo?.let { pm.getApplicationLabel(it).toString() } ?: packageName
            val isSystem = appInfo?.flags?.and(ApplicationInfo.FLAG_SYSTEM) != 0

            val sb = StringBuilder()
            sb.appendLine("App: $label")
            sb.appendLine("Package: $packageName")
            sb.appendLine("Version: ${info.versionName ?: "unknown"}")
            sb.appendLine("System app: $isSystem")
            sb.appendLine("Version code: ${info.longVersionCode}")

            ToolResponse(request.requestId, true, result = sb.toString())
        } catch (e: PackageManager.NameNotFoundException) {
            ToolResponse(request.requestId, false, error = "Package not found: $packageName")
        }
    }

    private fun handleLaunchApp(request: ToolRequest): ToolResponse {
        val packageName = request.params?.get("package_name")?.jsonPrimitive?.contentOrNull
            ?: return ToolResponse(request.requestId, false, error = "package_name required")

        val intent = context.packageManager.getLaunchIntentForPackage(packageName)
            ?: return ToolResponse(request.requestId, false, error = "No launch intent for $packageName")

        intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        context.startActivity(intent)
        return ToolResponse(request.requestId, true, result = "Launched $packageName")
    }

    private suspend fun handleScreenshot(request: ToolRequest): ToolResponse {
        requireAccessibility(request)?.let { return it }

        return withOverlayHidden {
            val bitmap = screenshotSource.takeScreenshot()
                ?: return@withOverlayHidden ToolResponse(request.requestId, false, error = "Screenshot capture failed")
            try {
                val base64 = withContext(Dispatchers.IO) {
                    // Full screen resolution (tap coordinates): only the JPEG quality is chosen here.
                    val stream = ByteArrayOutputStream()
                    bitmap.compress(Bitmap.CompressFormat.JPEG, 70, stream)
                    Base64.encodeToString(stream.toByteArray(), Base64.NO_WRAP)
                }
                ToolResponse(request.requestId, true, result = base64)
            } finally {
                bitmap.recycle()
            }
        }
    }

    /** Visible text of whatever app is in front, flattened to reading order. */
    private suspend fun handleReadScreen(request: ToolRequest): ToolResponse {
        requireAccessibility(request)?.let { return it }
        val wait = (request.params?.get("after_seconds")?.jsonPrimitive?.intOrNull ?: 0).coerceIn(0, 10)
        if (wait > 0) kotlinx.coroutines.delay(wait * 1000L)
        return withOverlayHidden {
            val root = deviceController.getRootNode()
                ?: return@withOverlayHidden ToolResponse(request.requestId, false, error = "Could not read the screen")
            if (root.packageName?.toString() == context.packageName) {
                return@withOverlayHidden ToolResponse(
                    request.requestId, true,
                    result = ScreenText.OWN_APP_MESSAGE
                )
            }
            val text = ScreenText.collect(root)
            ToolResponse(
                request.requestId, true,
                result = if (text.isBlank()) "The screen has no readable text (it may be an image, a game or a video). Use screenshot if available." else
                    "App: ${root.packageName}\n$text"
            )
        }
    }

    private suspend fun handleGetUiTree(request: ToolRequest): ToolResponse {
        requireAccessibility(request)?.let { return it }

        val resourceId = request.params?.get("resource_id")?.jsonPrimitive?.contentOrNull
        val index = request.params?.get("index")?.jsonPrimitive?.intOrNull ?: 0
        val boundsX = request.params?.get("bounds_x")?.jsonPrimitive?.doubleOrNull
        val boundsY = request.params?.get("bounds_y")?.jsonPrimitive?.doubleOrNull
        val maxDepth = request.params?.get("max_depth")?.jsonPrimitive?.intOrNull ?: 15
        val maxNodes = request.params?.get("max_nodes")?.jsonPrimitive?.intOrNull ?: 300

        return withOverlayHidden {
            val root = deviceController.getRootNode()
                ?: return@withOverlayHidden ToolResponse(request.requestId, false, error = "Could not get UI tree")
            val startNode = resolveStartNode(root, resourceId, index, boundsX, boundsY)
                ?: return@withOverlayHidden ToolResponse(request.requestId, false, error = buildString {
                    if (resourceId != null) append("No node found with resource_id=$resourceId (index=$index)")
                    else append("No node found at bounds ($boundsX, $boundsY)")
                })
            val sb = StringBuilder()
            val nodeCount = intArrayOf(0)
            dumpNode(startNode, sb, 0, 0, maxDepth, maxNodes, nodeCount)
            if (nodeCount[0] >= maxNodes) {
                sb.appendLine("[truncated: max_nodes=$maxNodes reached]")
            }
            ToolResponse(request.requestId, true, result = "@x,y is each element's centre, usable for tap.\n$sb")
        }
    }

    private fun resolveStartNode(
        root: AccessibilityNodeInfo,
        resourceId: String?,
        index: Int,
        boundsX: Double?,
        boundsY: Double?
    ): AccessibilityNodeInfo? {
        if (resourceId != null) {
            val full = if (':' in resourceId) resourceId else "${root.packageName}:id/$resourceId"
            val matches = root.findAccessibilityNodeInfosByViewId(full)
            if (matches.isNullOrEmpty()) return null
            return matches.getOrNull(index)
        }
        if (boundsX != null && boundsY != null) {
            return findNodeAtPoint(root, boundsX.toInt(), boundsY.toInt())
        }
        return root
    }

    private fun findNodeAtPoint(node: AccessibilityNodeInfo, x: Int, y: Int): AccessibilityNodeInfo? {
        val bounds = Rect()
        node.getBoundsInScreen(bounds)
        if (!bounds.contains(x, y)) return null
        // Find the deepest (smallest) child that contains the point
        for (i in 0 until node.childCount) {
            val child = node.getChild(i) ?: continue
            val found = findNodeAtPoint(child, x, y)
            if (found != null) return found
        }
        return node
    }

    /** Only elements with something to read or to press are listed; bare layout containers are walked through. */
    private fun dumpNode(
        node: AccessibilityNodeInfo,
        sb: StringBuilder,
        depth: Int,
        indent: Int,
        maxDepth: Int,
        maxNodes: Int,
        nodeCount: IntArray
    ) {
        if (nodeCount[0] >= maxNodes) return
        // Skip invisible nodes
        if (!node.isVisibleToUser) return
        val text = node.text?.takeIf { it.isNotBlank() }
        val desc = node.contentDescription?.takeIf { it.isNotBlank() }
        val listed = text != null || desc != null || node.isClickable || node.isEditable || node.isScrollable || node.isCheckable
        if (listed) {
            nodeCount[0]++
            val bounds = Rect()
            node.getBoundsInScreen(bounds)
            sb.append("  ".repeat(indent)).append('[').append(node.className?.toString()?.substringAfterLast('.') ?: "View").append(']')
            text?.let { sb.append(" text=").append(it) }
            desc?.let { sb.append(" desc=").append(it) }
            sb.append(" @").append(bounds.centerX()).append(',').append(bounds.centerY())
            if (node.isClickable) sb.append(" clickable")
            if (node.isEditable) sb.append(" editable")
            if (node.isScrollable) sb.append(" scrollable")
            if (node.isCheckable) sb.append(if (node.isChecked) " checked" else " unchecked")
            if (!node.isEnabled) sb.append(" enabled=false")
            node.viewIdResourceName?.let { sb.append(" id=").append(it.substringAfter(":id/")) }
            sb.appendLine()
        }
        if (depth >= maxDepth) return
        for (i in 0 until node.childCount) {
            if (nodeCount[0] >= maxNodes) return
            val child = node.getChild(i) ?: continue
            dumpNode(child, sb, depth + 1, if (listed) indent + 1 else indent, maxDepth, maxNodes, nodeCount)
        }
    }

    private suspend fun handleTap(request: ToolRequest): ToolResponse {
        requireAccessibility(request)?.let { return it }

        val x = request.params?.get("x")?.jsonPrimitive?.doubleOrNull?.toFloat()
            ?: return ToolResponse(request.requestId, false, error = "x coordinate required")
        val y = request.params?.get("y")?.jsonPrimitive?.doubleOrNull?.toFloat()
            ?: return ToolResponse(request.requestId, false, error = "y coordinate required")

        return withOverlayHidden {
            val success = deviceController.tap(x, y)
            ToolResponse(
                request.requestId, success,
                result = if (success) "Tapped at ($x, $y)" else null,
                error = if (!success) "Tap failed" else null
            )
        }
    }

    private suspend fun handleSwipe(request: ToolRequest): ToolResponse {
        requireAccessibility(request)?.let { return it }

        val x = request.params?.get("x")?.jsonPrimitive?.doubleOrNull?.toFloat()
            ?: return ToolResponse(request.requestId, false, error = "x coordinate required")
        val y = request.params?.get("y")?.jsonPrimitive?.doubleOrNull?.toFloat()
            ?: return ToolResponse(request.requestId, false, error = "y coordinate required")
        val x2 = request.params?.get("x2")?.jsonPrimitive?.doubleOrNull?.toFloat()
            ?: return ToolResponse(request.requestId, false, error = "x2 coordinate required")
        val y2 = request.params?.get("y2")?.jsonPrimitive?.doubleOrNull?.toFloat()
            ?: return ToolResponse(request.requestId, false, error = "y2 coordinate required")
        val durationMs = request.params?.get("duration_ms")?.jsonPrimitive?.longOrNull ?: 300L

        return withOverlayHidden {
            val success = deviceController.swipe(x, y, x2, y2, durationMs)
            ToolResponse(
                request.requestId, success,
                result = if (success) "Swiped from ($x,$y) to ($x2,$y2)" else null,
                error = if (!success) "Swipe failed" else null
            )
        }
    }

    private suspend fun handleText(request: ToolRequest): ToolResponse {
        requireAccessibility(request)?.let { return it }

        val text = request.params?.get("text")?.jsonPrimitive?.contentOrNull
            ?: return ToolResponse(request.requestId, false, error = "text required")

        return withOverlayHidden {
            val success = deviceController.inputText(text)
            ToolResponse(
                request.requestId, success,
                result = if (success) "Text input: $text" else null,
                error = if (!success) "Text input failed (no focused input field?)" else null
            )
        }
    }

    private fun handleKeyEvent(request: ToolRequest): ToolResponse {
        if (!deviceController.isAvailable) {
            onAccessibilityNeeded()
            return ToolResponse(request.requestId, false, error = "accessibility_required")
        }

        val key = request.params?.get("key")?.jsonPrimitive?.contentOrNull
            ?: return ToolResponse(request.requestId, false, error = "key required")

        val success = when (key) {
            "back" -> deviceController.pressBack()
            "home" -> deviceController.pressHome()
            "recents" -> deviceController.pressRecents()
            else -> return ToolResponse(request.requestId, false, error = "Unknown key: $key")
        }
        return ToolResponse(
            request.requestId, success,
            result = if (success) "Key pressed: $key" else null,
            error = if (!success) "Key event failed" else null
        )
    }

    private fun handleBroadcast(request: ToolRequest): ToolResponse {
        val action = request.params?.get("intent_action")?.jsonPrimitive?.contentOrNull
            ?: return ToolResponse(request.requestId, false, error = "intent_action required")

        val intent = Intent(action)
        applyExtras(intent, request.params)
        context.sendBroadcast(intent)
        return ToolResponse(request.requestId, true, result = "Broadcast sent: $action")
    }

    private fun handleIntent(request: ToolRequest): ToolResponse {
        val action = request.params?.get("intent_action")?.jsonPrimitive?.contentOrNull
            ?: return ToolResponse(request.requestId, false, error = "intent_action required")

        val intent = Intent(action).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)

        request.params?.get("intent_data")?.jsonPrimitive?.contentOrNull?.let {
            intent.data = it.toUri()
        }
        request.params?.get("intent_package")?.jsonPrimitive?.contentOrNull?.let {
            intent.setPackage(it)
        }
        request.params?.get("intent_type")?.jsonPrimitive?.contentOrNull?.let {
            intent.type = it
        }
        applyExtras(intent, request.params)

        return try {
            context.startActivity(intent)
            ToolResponse(request.requestId, true, result = "Intent started: $action")
        } catch (e: Exception) {
            ToolResponse(request.requestId, false, error = "Failed to start intent: ${e.message}")
        }
    }

    private fun applyExtras(intent: Intent, params: JsonObject?) {
        val extras = params?.get("intent_extras") as? JsonObject ?: return
        for ((key, value) in extras) {
            val prim = value as? JsonPrimitive ?: continue
            when {
                prim.isString -> intent.putExtra(key, prim.content)
                prim.content.toBooleanStrictOrNull() != null ->
                    intent.putExtra(key, prim.content.toBooleanStrict())
                prim.longOrNull != null -> intent.putExtra(key, prim.longOrNull!!)
                prim.doubleOrNull != null -> intent.putExtra(key, prim.doubleOrNull!!)
            }
        }
    }

    companion object {
        private const val TAG = "ToolRequestHandler"
        private const val MAX_APPS = 15
    }
}
