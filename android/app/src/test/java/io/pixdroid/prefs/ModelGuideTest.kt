package io.pixdroid.prefs

import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class ModelGuideTest {
    @Test fun everyProviderHasAKeyLinkAndModel() {
        MODEL_PROVIDERS.forEach {
            assertTrue(it.keyUrl.startsWith("https://"), it.name)
            assertTrue(it.model.isNotBlank(), it.name)
            assertTrue(it.baseUrl.isEmpty() || it.baseUrl.startsWith("https://"), it.name)
        }
    }

    @Test fun namesAreUnique() {
        assertTrue(MODEL_PROVIDERS.map { it.name }.toSet().size == MODEL_PROVIDERS.size)
    }
}
