package app.carsound

import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack
import kotlin.math.*

/** Тестовый тон для подгонки слуха: синус в одно ухо, ровно целое число периодов в петле (без щелчков), плавное вкл/выкл. */
object HearTone {
    private var at: AudioTrack? = null
    fun play(freq: Double, db: Double, left: Boolean) {
        stop()
        val sr = 48000; val per = (sr / freq); val cycles = max(1, (sr * 0.5 / per).roundToInt()); val n = (per * cycles).roundToInt()
        val a = 10.0.pow(db / 20).coerceAtMost(0.5)
        val pcm = ShortArray(n * 2); for (i in 0 until n) { val v = (a * sin(2 * PI * freq * i / sr) * 32767).toInt().toShort(); if (left) pcm[2 * i] = v else pcm[2 * i + 1] = v }
        runCatching {
            val t = AudioTrack.Builder().setAudioAttributes(AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_ASSISTANCE_SONIFICATION).setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION).build())
                .setAudioFormat(AudioFormat.Builder().setSampleRate(sr).setEncoding(AudioFormat.ENCODING_PCM_16BIT).setChannelMask(AudioFormat.CHANNEL_OUT_STEREO).build())
                .setTransferMode(AudioTrack.MODE_STATIC).setBufferSizeInBytes(pcm.size * 2).build()
            t.write(pcm, 0, pcm.size); t.setLoopPoints(0, n, -1); t.setVolume(0f); t.play(); at = t
            Thread { for (k in 1..10) { Thread.sleep(8); runCatching { t.setVolume(k / 10f) } } }.start() }
    }
    fun stop() { val t = at ?: return; at = null; Thread { runCatching { for (k in 9 downTo 0) { t.setVolume(k / 10f); Thread.sleep(6) }; t.stop(); t.release() } }.start() }
}
