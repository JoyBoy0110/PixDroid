package io.pixdroid.wake

import android.annotation.SuppressLint
import android.content.Context
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.MediaRecorder
import io.pixdroid.prefs.PixPrefs
import io.pixdroid.prefs.PixStorage
import java.io.ByteArrayOutputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder

/** Records short voice samples of a wake name and saves them as WAV into the chosen folder. */
object VoiceSampleRecorder {
    private const val RATE = 16000
    const val SUB_DIR = "wake-samples"

    private fun safe(name: String) = name.map { if (it.isLetterOrDigit()) it else '_' }.joinToString("")

    fun prefix(name: String) = safe(name) + "_"

    /** Blocking: records [seconds] seconds and stores a WAV. Returns the saved file name. */
    @SuppressLint("MissingPermission")
    fun record(context: Context, name: String, seconds: Int = 3): String {
        WakeControl.paused = true
        try {
            val minBuf = AudioRecord.getMinBufferSize(RATE, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT)
            val rec = AudioRecord(
                MediaRecorder.AudioSource.MIC, RATE, AudioFormat.CHANNEL_IN_MONO,
                AudioFormat.ENCODING_PCM_16BIT, minBuf * 2
            )
            val pcm = ByteArrayOutputStream()
            val buf = ByteArray(minBuf)
            rec.startRecording()
            val end = System.currentTimeMillis() + seconds * 1000L
            while (System.currentTimeMillis() < end) {
                val n = rec.read(buf, 0, buf.size)
                if (n > 0) pcm.write(buf, 0, n)
            }
            rec.stop()
            rec.release()

            val fileName = "${prefix(name)}${System.currentTimeMillis()}.wav"
            val out = PixStorage.openOutput(context, SUB_DIR, fileName, "audio/wav")
                ?: error("Cannot open storage")
            out.use { it.write(wav(pcm.toByteArray())) }
            return fileName
        } finally {
            WakeControl.paused = false
        }
    }

    /** Samples on this phone plus those already moved to Drive. */
    fun count(context: Context, name: String) =
        (PixStorage.files(context, SUB_DIR).map { it.name } + PixPrefs.from(context).driveSamples)
            .distinct().count { it.startsWith(prefix(name)) }

    private fun wav(pcm: ByteArray): ByteArray {
        val h = ByteBuffer.allocate(44).order(ByteOrder.LITTLE_ENDIAN)
        h.put("RIFF".toByteArray()).putInt(36 + pcm.size).put("WAVE".toByteArray())
        h.put("fmt ".toByteArray()).putInt(16).putShort(1).putShort(1)
            .putInt(RATE).putInt(RATE * 2).putShort(2).putShort(16)
        h.put("data".toByteArray()).putInt(pcm.size)
        return h.array() + pcm
    }
}
