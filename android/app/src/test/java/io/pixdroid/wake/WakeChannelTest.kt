package io.pixdroid.wake

import org.junit.jupiter.api.Assertions.assertNotEquals
import org.junit.jupiter.api.Test

class WakeChannelTest {
    @Test
    fun `hiding the listening notification does not hide the heard alert`() {
        assertNotEquals(WakeWordService.CHANNEL, WakeWordService.HEARD_CHANNEL)
    }
}
