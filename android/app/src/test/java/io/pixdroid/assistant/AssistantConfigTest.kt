package io.pixdroid.assistant

import java.io.File
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class AssistantConfigTest {
    // Android rejects the whole assistant service when either is missing, without any error in the app.
    @Test
    fun `the assistant service names its session and speech services`() {
        val xml = File("src/main/res/xml/voice_interaction_service.xml").readText()
        val manifest = File("src/main/AndroidManifest.xml").readText()
        for (attr in listOf("sessionService", "recognitionService")) {
            val name = Regex("android:$attr=\"io\\.pixdroid(\\.[\\w.]+)\"").find(xml)?.groupValues?.get(1)
            assertTrue(name != null && "android:name=\"$name\"" in manifest, "$attr is missing or not declared")
        }
    }

    // The background service looks the assistant up by name; a rename would bring its notification back.
    @Test
    fun `the background service asks for the declared assistant`() {
        val name = io.pixdroid.backend.api.BackendNotificationPrefs.ASSISTANT_SERVICE.removePrefix("io.pixdroid")
        assertTrue("android:name=\"$name\"" in File("src/main/AndroidManifest.xml").readText())
    }
}
