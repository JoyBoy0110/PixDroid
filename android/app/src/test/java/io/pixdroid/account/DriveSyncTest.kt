package io.pixdroid.account

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Test

class DriveSyncTest {
    @Test
    fun onlyAPlainRecordingNameComesBackFromDrive() {
        assertEquals("Pix_1.wav", DriveSync.safeName("wake-sample_Pix_1.wav"))
        assertNull(DriveSync.safeName("wake-sample_../x.wav"))
        assertNull(DriveSync.safeName("pixdroid.json.gz"))
    }
}
