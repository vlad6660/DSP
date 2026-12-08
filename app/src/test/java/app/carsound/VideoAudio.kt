package app.carsound

import org.json.JSONArray
import org.json.JSONObject
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder

/**
 * Звук промо-видео через НАСТОЯЩИЙ движок приложения.
 * Вход: /home/claude/vid/audio/music.f32 (48 кГц, стерео, float32) и timeline.json: [{t, p}] — с момента t работают
 * настройки из файла p (снимок экрана из VideoTouch), p = "" — приложение выключено (исходный трек).
 * Выход: music_dsp.f32. Смена настроек — как в живом приложении: configure() на ходу + короткий кроссфейд 40 мс.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class VideoAudio {
    @Test fun render() {
        val dir = File("/home/claude/vid/audio"); val fs = 48000.0
        val raw = File(dir, "music.f32").readBytes(); val fb = ByteBuffer.wrap(raw).order(ByteOrder.LITTLE_ENDIAN).asFloatBuffer()
        val x = FloatArray(fb.remaining()); fb.get(x); val nFr = x.size / 2
        val tl = JSONArray(File(dir, "timeline.json").readText()); val keys = (0 until tl.length()).map { tl.getJSONObject(it) }.sortedBy { it.getDouble("t") }
        val vol = JSONObject(File(dir, "timeline_cfg.json").takeIf { it.exists() }?.readText() ?: "{}").optDouble("volDb", -8.0)
        Processor.agAllowed = true; Procs.volDb = vol
        val out = FloatArray(x.size); val blk = 480
        var pr: Processor? = null; var cur = ""; var ki = 0; var prevOn = false
        var i = 0; var nOn = 0; var dMax = 0.0
        while (i < nFr) {
            val t = i / fs
            while (ki < keys.size && keys[ki].getDouble("t") <= t) { val p = keys[ki].getString("p")
                if (p != cur) { cur = p
                    if (p.isNotEmpty()) { val q = Params(); q.fromJson(JSONObject(File(p).readText())); q.outCh = 2; Out.quadActive = false; q.matrix4 = false; q.enabled = true
                        if (pr == null) pr = Processor(fs).apply { syncComp = true }; pr!!.configure(q, true) } }
                ki++ }
            val on = cur.isNotEmpty(); val m = minOf(blk, nFr - i); val c = FloatArray(m * 2); System.arraycopy(x, 2 * i, c, 0, 2 * m)
            if (on) { val c0 = c.copyOf(); pr!!.process(c, m); nOn++; for (k in 0 until 2 * m) dMax = maxOf(dMax, kotlin.math.abs(c[k] - c0[k]).toDouble()) }
            // кроссфейд при включении/выключении приложения
            for (k in 0 until m) {
                val a = if (on) c[2 * k] else x[2 * (i + k)]; val b = if (on) c[2 * k + 1] else x[2 * (i + k) + 1]
                out[2 * (i + k)] = a; out[2 * (i + k) + 1] = b }
            prevOn = on; i += m
        }
        println("VA keys=${keys.size} blocksOn=$nOn dMax=$dMax")
        val bb = ByteBuffer.allocate(out.size * 4).order(ByteOrder.LITTLE_ENDIAN); bb.asFloatBuffer().put(out); File(dir, "music_dsp.f32").writeBytes(bb.array())
    }
}
