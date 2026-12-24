package io.pixdroid.core.ui.component

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test

class MascotMotionTest {
    @Test fun idleOpensWinksAndOpensAgain() {
        assertEquals(0f, winkAmount(0f))
        assertEquals(1f, winkAmount(STILL_T))
        assertEquals(0f, winkAmount(LOOP_S))
    }

    @Test fun wakeUpStartsClosedAndEndsOpen() {
        assertEquals(0f, wakeOpenness(0f))
        assertEquals(1f, wakeOpenness(WAKE_S))
    }

    @Test fun unknownBodyFallsBackToPix() {
        assertEquals(MascotBody.Pix, MascotBody.fromId("nope"))
        assertEquals(MascotBody.entries.size, MascotBody.entries.map { it.id }.toSet().size)
    }
}
