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
}
