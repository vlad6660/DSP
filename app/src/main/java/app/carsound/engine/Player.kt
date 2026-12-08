package app.carsound

import android.content.Context
import android.media.*
import android.net.Uri
import java.nio.ByteOrder
import kotlin.math.PI
import kotlin.math.sin
import kotlin.random.Random

/** Выход приложения: наш звук никогда не попадает в собственный перехват (иначе будет эхо/клон). */
object Out {
    /** 4 настоящих канала (FL FR RL RR) — только если выбрано в настройках: на стерео-выходе Android сам смешал бы их обратно (гребёнка). */
    @Volatile var quadActive = false
    /** Меняется, когда выход надо переоткрыть (2 ↔ 4 канала, другой способ квадро). Петля и плеер сами переоткрывают свой выход на ходу — захват звука не останавливается, музыка не встаёт на паузу. */
    @Volatile var gen = 0
    /** Открыть новый выход взамен старого, не прерывая поток: старый тихо закрывается, новый начинает с короткой тишины. */
    fun swap(old: AudioTrack, rate: Int, frames: Int, usage: Int): AudioTrack {
        runCatching { old.setVolume(0f); old.pause(); old.flush() }; release(old)
        val t = track(rate, frames, usage); t.play(); return t
    }
    /**
     * Способ отдать 4 канала. Прошивки магнитол принимают многоканальный звук по-разному, поэтому способов несколько —
     * вкладка «4 канала» перебирает их и по тесту «играет только сзади слева?» находит тот, что работает на этой магнитоле.
     * map: для каждого канала выхода — какой угол в него идёт (0 ПЛ, 1 ПП, 2 ЗЛ, 3 ЗП, −1 тишина).
     */
    class Way(val id: String, val name: String, val mask: Int, val index: Boolean, val map: IntArray, val about: String)
    val ways = listOf(
        Way("quad", "Квадро (тыл сзади)", AudioFormat.CHANNEL_OUT_QUAD, false, intArrayOf(0, 1, 2, 3), "Обычный способ: перед Л/П + зад Л/П. Работает на большинстве магнитол с 4 выходами."),
        Way("side", "Квадро (тыл по бокам)", AudioFormat.CHANNEL_OUT_FRONT_LEFT or AudioFormat.CHANNEL_OUT_FRONT_RIGHT or AudioFormat.CHANNEL_OUT_SIDE_LEFT or AudioFormat.CHANNEL_OUT_SIDE_RIGHT, false, intArrayOf(0, 1, 2, 3), "Некоторые прошивки называют задние каналы «боковыми»."),
        Way("51", "5.1 (тыл в задних)", AudioFormat.CHANNEL_OUT_5POINT1, false, intArrayOf(0, 1, -1, -1, 2, 3), "Магнитола открывает только выход 5.1: центр и саб молчат, тыл идёт в задние каналы."),
        Way("51s", "5.1 (тыл в боковых)", AudioFormat.CHANNEL_OUT_FRONT_LEFT or AudioFormat.CHANNEL_OUT_FRONT_RIGHT or AudioFormat.CHANNEL_OUT_FRONT_CENTER or AudioFormat.CHANNEL_OUT_LOW_FREQUENCY or AudioFormat.CHANNEL_OUT_SIDE_LEFT or AudioFormat.CHANNEL_OUT_SIDE_RIGHT, false, intArrayOf(0, 1, -1, -1, 2, 3), "То же, но тыл назван боковыми каналами."),
        Way("71", "7.1 (тыл в задних и боковых)", AudioFormat.CHANNEL_OUT_7POINT1_SURROUND, false, intArrayOf(0, 1, -1, -1, 2, 3, 2, 3), "Выход 7.1: тыл дублируется в задние и боковые — куда бы магнитола их ни вывела."),
        Way("idx4", "Каналы по номерам 1–4", 0xF, true, intArrayOf(0, 1, 2, 3), "Без названий: каналы 1–2 — перед, 3–4 — зад. Для прошивок, которые не понимают «квадро», но имеют 4 выхода."),
        Way("idx6", "Каналы по номерам 1–6 (тыл в 5–6)", 0x3F, true, intArrayOf(0, 1, -1, -1, 2, 3), "6 выходов по номерам: перед в 1–2, тыл в 5–6."),
        Way("idx6b", "Каналы по номерам 1–6 (тыл в 3–4)", 0x3F, true, intArrayOf(0, 1, 2, 3, -1, -1), "6 выходов по номерам: перед в 1–2, тыл в 3–4."))
    @Volatile var wayId = "quad"
    /** Как этот способ называется в описании звуковой платы магнитолы (audio_policy) — чтобы понять, заявляет ли она его. */
    private val halNames = mapOf("quad" to listOf("QUAD", "QUAD_BACK"), "side" to listOf("QUAD_SIDE"), "51" to listOf("5POINT1", "5POINT1_BACK"), "51s" to listOf("5POINT1_SIDE"),
        "71" to listOf("7POINT1"), "idx4" to listOf("IDX4", "IDX15", "INDEX_MASK_4"), "idx6" to listOf("IDX6", "IDX63", "INDEX_MASK_6"), "idx6b" to listOf("IDX6", "IDX63", "INDEX_MASK_6"))
    class Claim(val hal: Boolean, val device: Boolean, val direct: Boolean, val opens: Boolean, val err: String) { val any get() = hal || device || direct }
    @Volatile private var halPorts: Set<String>? = null
    /** Все многоканальные форматы, которые заявляет звуковая плата (файлы audio_policy*.xml прошивки). */
    fun halMasks(): Set<String> {
        halPorts?.let { return it }
        val seen = LinkedHashSet<String>(); val rx = Regex("AUDIO_CHANNEL_OUT_([A-Z0-9_]+)|AUDIO_CHANNEL_INDEX_MASK_([0-9]+)")
        for (dir in listOf("/vendor/etc", "/vendor/etc/audio", "/odm/etc", "/system/etc", "/product/etc")) runCatching {
            java.io.File(dir).listFiles()?.filter { it.name.endsWith(".xml") && it.name.contains("audio_policy") }?.forEach { f ->
                val x = runCatching { f.readText().take(400000) }.getOrDefault("")
                for (m in rx.findAll(x)) seen.add(if (m.groupValues[1].isNotEmpty()) m.groupValues[1] else "INDEX_MASK_" + m.groupValues[2]) } }
        halPorts = seen; return seen
    }
    /** Глубокая проверка способа без звука: заявляет ли его плата, само устройство вывода, есть ли прямой (несмешанный) путь, открывается ли выход. */
    fun claim(ctx: android.content.Context, w: Way): Claim {
        val hal = halMasks().let { hm -> halNames[w.id]?.any { it in hm } ?: false }
        val d = realOutput(ctx)
        val dev = runCatching { if (w.index) (d?.channelIndexMasks?.any { it == w.mask } == true) else (d?.channelMasks?.any { it == w.mask } == true) || (d?.channelCounts?.any { it >= w.map.size } == true) }.getOrDefault(false)
        val fb = AudioFormat.Builder().setEncoding(AudioFormat.ENCODING_PCM_16BIT).setSampleRate(48000); if (w.index) fb.setChannelIndexMask(w.mask) else fb.setChannelMask(w.mask)
        val attr = AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA).setContentType(AudioAttributes.CONTENT_TYPE_MUSIC).build()
        val direct = runCatching { AudioTrack.isDirectPlaybackSupported(fb.build(), attr) }.getOrDefault(false)
        var err = ""; val opens = runCatching { val t = AudioTrack.Builder().setAudioAttributes(attr).setAudioFormat(fb.build()).setBufferSizeInBytes(48000 / 5 * w.map.size * 2).setTransferMode(AudioTrack.MODE_STREAM).build(); val ok = t.state == AudioTrack.STATE_INITIALIZED; t.release(); ok }.getOrElse { err = it.message ?: it.javaClass.simpleName; false }
        return Claim(hal, dev, direct, opens, err)
    }
    fun way() = ways.firstOrNull { it.id == wayId } ?: ways[0]
    private val made = java.util.Collections.synchronizedMap(java.util.WeakHashMap<AudioTrack, String>())
    private fun key() = if (quadActive) wayId else "2"
    /** Выход открыт под другой способ/число каналов, чем выбрано сейчас — его надо переоткрыть. */
    /** Выходы, запись в которые вернула ошибку (аудиосервер перезапустился, устройство вывода пропало): раньше петля писала в «мёртвый»
     *  выход дальше — обработка шла, а звука не было до перезапуска. Теперь такой выход считается устаревшим и переоткрывается. */
    private val dead = java.util.Collections.synchronizedSet(java.util.Collections.newSetFromMap(java.util.WeakHashMap<AudioTrack, Boolean>()))
    private fun wr(at: AudioTrack, b: FloatArray, len: Int) { val r = at.write(b, 0, len, AudioTrack.WRITE_BLOCKING)
        if (r < 0 && dead.add(at)) Engine.note("Выход звука ответил ошибкой ($r) — переоткрываю")
        if (r > 0) runCatching { lag(at, r / maxOf(1, at.channelCount)) } }
    /** Сколько звука стоит в выходе перед только что записанным блоком: записано − проиграно (после сброса буфера счёт выравнивается). */
    private val wrote = java.util.Collections.synchronizedMap(java.util.WeakHashMap<AudioTrack, LongArray>())
    private fun lag(at: AudioTrack, frames: Int) {
        val w = wrote.getOrPut(at) { LongArray(2) }; val head = at.playbackHeadPosition.toLong() and 0xFFFFFFFFL
        var q = w[0] + frames - head; val cap = (at.bufferSizeInFrames + frames).toLong()
        if (q < 0 || q > cap) q = minOf(cap, at.bufferSizeInFrames.toLong())   // сброс буфера (перемотка, новый выход) — считаем, что буфер полон
        w[0] = head + q
        // позиция воспроизведения у магнитол идёт ступеньками (период звуковой карты 10–40 мс): задержка «прыгала» на эти ступеньки,
        // и ореолы во встроенном плеере дёргались. Сглаживаем (~0,3 с): задержка выхода почти постоянна
        val lag = q * 1_000_000_000L / maxOf(1, at.sampleRate)
        w[1] = if (w[1] <= 0L) lag else w[1] + (lag - w[1]) / 24
        Procs.bandLag(w[1])
    }
    fun stale(at: AudioTrack) = dead.contains(at) || made[at] != key()
    fun track(rate: Int, frames: Int, usage: Int = AudioAttributes.USAGE_MEDIA): AudioTrack {
        val attr = AudioAttributes.Builder().setUsage(usage).setContentType(AudioAttributes.CONTENT_TYPE_MUSIC)
            .setAllowedCapturePolicy(AudioAttributes.ALLOW_CAPTURE_BY_NONE).build()
        val q = quadActive; val w = way(); val k = key()
        fun build(quad: Boolean): AudioTrack {
            val fb = AudioFormat.Builder().setEncoding(AudioFormat.ENCODING_PCM_FLOAT).setSampleRate(rate)
            val nch: Int
            if (!quad) { fb.setChannelMask(AudioFormat.CHANNEL_OUT_STEREO); nch = 2 } else if (w.index) { fb.setChannelIndexMask(w.mask); nch = w.map.size } else { fb.setChannelMask(w.mask); nch = w.map.size }
            val fmt = fb.build()
            val min = runCatching { AudioTrack.getMinBufferSize(rate, if (!quad) AudioFormat.CHANNEL_OUT_STEREO else if (w.index) AudioFormat.CHANNEL_OUT_STEREO else w.mask, AudioFormat.ENCODING_PCM_FLOAT) }.getOrDefault(0).coerceAtLeast(0) * (if (quad && w.index) nch / 2 else 1)
            // обычный (не «быстрый») путь и запас ~120 мс: когда приложение уходит в фон, а ты печатаешь сообщение, система режет
            // процессор фоновым — «быстрый» поток с маленьким буфером тогда не успевает и хрипит/щёлкает
            val bpf = nch * 4
            return AudioTrack.Builder().setAudioAttributes(attr).setAudioFormat(fmt).setBufferSizeInBytes(maxOf(min * 4, frames * bpf * 4, (rate * 0.2).toInt() * bpf))
                .setTransferMode(AudioTrack.MODE_STREAM).build().also { if (it.state != AudioTrack.STATE_INITIALIZED) { runCatching { it.release() }; throw IllegalStateException("выход не открылся") } }
        }
        // выбранный способ магнитола не открыла — играем в 2 канала (звук не пропадает), вкладка «4 канала» покажет ошибку
        val t = if (!q) build(false) else try { build(true).also { lastErr = "" } } catch (e: Throwable) { lastErr = "${w.name}: ${e.message ?: e.javaClass.simpleName}"; build(false) }
        made[t] = if (q && lastErr.isNotEmpty()) "fail:$k" else k
        if (q && lastErr.isNotEmpty()) made[t] = k   // не переоткрывать по кругу: способ не работает, пока его не сменят
        pinned?.let { d -> runCatching { t.setPreferredDevice(d) } }; announce(t, true)
        // запас ~60 мс тишины до старта: живой звук (петля, перехват) сам буфер не наполняет — без запаса любая заминка
        // в доли миллисекунды опустошала выход, и звук на миг пропадал
        runCatching { val z = FloatArray((rate * 0.06).toInt() * t.channelCount); t.write(z, 0, z.size, AudioTrack.WRITE_NON_BLOCKING) }
        opened = if (q && lastErr.isEmpty()) t.channelCount else 2
        return t
    }
    /** Почему выбранный способ 4 каналов не открылся (пусто — открылся) и сколько каналов у открытого выхода. */
    @Volatile var lastErr = ""; @Volatile var opened = 2
    /** Сообщить системе «это музыкальный плеер» (как делает Spotify): тогда звуковые эффекты телефона/магнитолы — Dolby, Mi Sound,
     *  «улучшение динамиков» — цепляются и к нашему выходу. Без этого петля звучала тише и «как дешёвые наушники»: улучшайзер телефона
     *  работал только на Spotify, а Spotify в петле молчит — играет наш выход. */
    fun announce(at: AudioTrack, open: Boolean) {
        runCatching {
            val c = Engine.app
            c.sendBroadcast(android.content.Intent(if (open) android.media.audiofx.AudioEffect.ACTION_OPEN_AUDIO_EFFECT_CONTROL_SESSION else android.media.audiofx.AudioEffect.ACTION_CLOSE_AUDIO_EFFECT_CONTROL_SESSION)
                .putExtra(android.media.audiofx.AudioEffect.EXTRA_AUDIO_SESSION, at.audioSessionId)
                .putExtra(android.media.audiofx.AudioEffect.EXTRA_PACKAGE_NAME, c.packageName)
                .putExtra(android.media.audiofx.AudioEffect.EXTRA_CONTENT_TYPE, android.media.audiofx.AudioEffect.CONTENT_TYPE_MUSIC))
        }
    }
    fun release(at: AudioTrack?) { if (at == null) return; announce(at, false); runCatching { at.release() } }
    private val q4 = ThreadLocal<FloatArray>(); private val qo = ThreadLocal<FloatArray>(); private val bk = ThreadLocal<FloatArray>()
    /** Обработка блока с подстраховкой: ошибка внутри обработки не обрывает звук (раньше петля закрывалась и перезапускалась —
     *  дырка в музыке на секунды). Блок уходит как пришёл (с мягким ограничением пиков), обработка перестраивается на следующем блоке. */
    private fun processSafe(pr: Processor, buf: FloatArray, n: Int, q: FloatArray?) {
        var b = bk.get(); if (b == null || b.size < n * 2) { b = FloatArray(n * 2); bk.set(b) }
        // «не число» на входе (сбой захвата/декодера) — в тишину: иначе оно навсегда портит фильтры и звук пропадает
        for (i in 0 until n * 2) { val x = buf[i]; if (x != x || x == Float.POSITIVE_INFINITY || x == Float.NEGATIVE_INFINITY) { buf[i] = 0f; b[i] = 0f } else b[i] = x }
        fun dry() { for (i in 0 until n * 2) { val x = b[i]; buf[i] = if (x > 0.98f) 0.98f else if (x < -0.98f) -0.98f else x }
            if (q != null) for (i in 0 until n) { val l = buf[2 * i]; val r = buf[2 * i + 1]; q[4 * i] = l; q[4 * i + 1] = r; q[4 * i + 2] = l; q[4 * i + 3] = r } }
        try { val t0 = System.nanoTime(); pr.process(buf, n, q); Procs.load(System.nanoTime() - t0, n, pr.fs) } catch (e: Throwable) {
            if (e is OutOfMemoryError) throw e
            Engine.audioError("обработка", e); pr.ver = -1; dry(); return
        }
        // на выходе «не число» (неустойчивый фильтр на крайних настройках): блок — как пришёл, обработка создаётся заново
        // (раньше NaN оставался в фильтрах навсегда — звук пропадал до перезапуска петли)
        var bad = false; for (i in 0 until n * 2) { val x = buf[i]; if (x != x || x > 1e4f || x < -1e4f) { bad = true; break } }
        if (!bad && q != null) for (i in 0 until n * 4) { val x = q[i]; if (x != x || x > 1e4f || x < -1e4f) { bad = true; break } }
        if (bad) { Engine.audioError("обработка", IllegalStateException("не число на выходе обработки")); pr.poisoned = true; pr.ver = -1; dry() }
    }
    /** Обработать стерео-блок и отдать в выход: 2 канала или 4 настоящих (каждый угол — свой динамик), разложенных по каналам выхода выбранным способом. */
    fun emit(at: AudioTrack, pr: Processor, buf: FloatArray, n: Int) {
        val cc = at.channelCount
        if (cc >= 4) {
            var q = q4.get(); if (q == null || q.size < n * 4) { q = FloatArray(n * 4); q4.set(q) }
            processSafe(pr, buf, n, q)
            val m = way().map
            if (cc == 4 && m.size == 4) { wr(at, q, n * 4); return }
            var o = qo.get(); if (o == null || o.size < n * cc) { o = FloatArray(n * cc); qo.set(o) }
            for (i in 0 until n) for (c in 0 until cc) { val src = if (c < m.size) m[c] else -1; o[i * cc + c] = if (src >= 0) q[i * 4 + src] else 0f }
            wr(at, o, n * cc)
        } else { processSafe(pr, buf, n, null); wr(at, buf, n * 2) }
    }
    // ---------- DSP выкл во встроенном плеере: звук как есть ----------
    private val dk = ThreadLocal<FloatArray>()
    private fun dryCopy(buf: FloatArray, n: Int): FloatArray { var d = dk.get(); if (d == null || d.size < n * 2) { d = FloatArray(n * 2); dk.set(d) }
        for (i in 0 until n * 2) { val x = buf[i]; d[i] = if (x != x) 0f else if (x > 1f) 1f else if (x < -1f) -1f else x }; return d }
    /** Углы (ЛП, ПП, ЛЗ, ПЗ) → каналы выхода выбранным способом (как в emit). */
    private fun writeQuad(at: AudioTrack, q: FloatArray, n: Int) { val cc = at.channelCount; val m = way().map
        if (cc == 4 && m.size == 4) { wr(at, q, n * 4); return }
        var o = qo.get(); if (o == null || o.size < n * cc) { o = FloatArray(n * cc); qo.set(o) }
        for (i in 0 until n) for (c in 0 until cc) { val src = if (c < m.size) m[c] else -1; o[i * cc + c] = if (src >= 0) q[i * 4 + src] else 0f }
        wr(at, o, n * cc) }
    private fun quadOf(n: Int): FloatArray { var q = q4.get(); if (q == null || q.size < n * 4) { q = FloatArray(n * 4); q4.set(q) }; return q }
    /** DSP выкл: блок как есть, без обработки. На 4-канальном выходе Л и П — и спереди, и сзади (как играет магнитола без приложения). */
    fun emitDry(at: AudioTrack, buf: FloatArray, n: Int) {
        val d = dryCopy(buf, n)
        if (at.channelCount >= 4) { val q = quadOf(n); for (i in 0 until n) { val l = d[2 * i]; val r = d[2 * i + 1]; q[4 * i] = l; q[4 * i + 1] = r; q[4 * i + 2] = l; q[4 * i + 3] = r }; writeQuad(at, q, n) }
        else wr(at, d, n * 2) }
    /** Включили DSP: обработка «прогревается» на этом же звуке (фильтры, задержки, просмотр вперёд, огибающие), а слышно пока «как есть». */
    fun warm(at: AudioTrack, pr: Processor, buf: FloatArray, n: Int) {
        var t = bk2.get(); if (t == null || t.size < n * 2) { t = FloatArray(n * 2); bk2.set(t) }
        System.arraycopy(buf, 0, t, 0, n * 2)
        if (at.channelCount >= 4) { var q = qw.get(); if (q == null || q.size < n * 4) { q = FloatArray(n * 4); qw.set(q) }; processSafe(pr, t, n, q) } else processSafe(pr, t, n, null) }
    private val bk2 = ThreadLocal<FloatArray>(); private val qw = ThreadLocal<FloatArray>()
    /** Переход обработка ↔ как есть: S-кривая длиной len кадров, этот блок — с кадра pos. toDry — в «как есть». Без щелчка и без провала. */
    fun emitCross(at: AudioTrack, pr: Processor, buf: FloatArray, n: Int, pos: Int, len: Int, toDry: Boolean) {
        val d = dryCopy(buf, n)
        fun w(i: Int): Float { val x = ((pos + i + 1).toFloat() / len).coerceIn(0f, 1f); val s = x * x * (3 - 2 * x); return if (toDry) s else 1f - s }
        if (at.channelCount >= 4) { val q = quadOf(n); processSafe(pr, buf, n, q)
            for (i in 0 until n) { val g = w(i); val k = 1f - g; val l = d[2 * i] * g; val r = d[2 * i + 1] * g
                q[4 * i] = q[4 * i] * k + l; q[4 * i + 1] = q[4 * i + 1] * k + r; q[4 * i + 2] = q[4 * i + 2] * k + l; q[4 * i + 3] = q[4 * i + 3] * k + r }
            writeQuad(at, q, n) }
        else { processSafe(pr, buf, n, null); for (i in 0 until n) { val g = w(i); val k = 1f - g; buf[2 * i] = buf[2 * i] * k + d[2 * i] * g; buf[2 * i + 1] = buf[2 * i + 1] * k + d[2 * i + 1] * g }; wr(at, buf, n * 2) } }

    /** Сколько каналов умеет выход (по словам самого устройства). 0 — не сообщает. */
    fun maxChannels(ctx: android.content.Context): Int {
        val d = realOutput(ctx) ?: return 0
        val cc = runCatching { d.channelCounts }.getOrNull() ?: IntArray(0)
        val fromMasks = runCatching { d.channelMasks.maxOfOrNull { Integer.bitCount(it) } }.getOrNull() ?: 0
        return maxOf(cc.maxOrNull() ?: 0, fromMasks)
    }

    /** Пока система уводит весь звук в «submix», наш звук жёстко направляем на реальный выход (магнитола), иначе он ушёл бы обратно в петлю. */
    @Volatile var pinned: AudioDeviceInfo? = null
    fun realOutput(ctx: android.content.Context): AudioDeviceInfo? {
        val am = ctx.getSystemService(AudioManager::class.java); val ds = am.getDevices(AudioManager.GET_DEVICES_OUTPUTS)
        // телефон → магнитола по Bluetooth; на самой магнитоле — её выход (BUS у автомобильного Android, линейный, встроенный)
        val order = intArrayOf(AudioDeviceInfo.TYPE_BUS, AudioDeviceInfo.TYPE_BLUETOOTH_A2DP, AudioDeviceInfo.TYPE_BLE_HEADSET, AudioDeviceInfo.TYPE_BLE_SPEAKER, AudioDeviceInfo.TYPE_USB_DEVICE, AudioDeviceInfo.TYPE_USB_HEADSET,
            AudioDeviceInfo.TYPE_WIRED_HEADPHONES, AudioDeviceInfo.TYPE_WIRED_HEADSET, AudioDeviceInfo.TYPE_AUX_LINE, AudioDeviceInfo.TYPE_LINE_ANALOG, AudioDeviceInfo.TYPE_LINE_DIGITAL, AudioDeviceInfo.TYPE_HDMI, AudioDeviceInfo.TYPE_BUILTIN_SPEAKER)
        for (t in order) ds.firstOrNull { it.type == t }?.let { return it }
        return null
    }
}

/**
 * DSP вкл/выкл во встроенном плеере. Раньше плеер обрабатывал звук всегда — кнопка «DSP выкл» на него не действовала.
 * Теперь выкл — звук как есть (обработка не идёт). Переходы — S-кривой за 20 мс, без щелчка; включили — новая обработка
 * сначала прогревается на этом же звуке (фильтры, задержки, просмотр вперёд, огибающие; смена режима с её тишиной — тоже),
 * а слышно пока «как есть»; потом тот же переход. Провала (паузы) нет ни в одну сторону.
 * Режимы: 0 — обработка, 1 — переход в «как есть», 2 — как есть, 3 — прогрев, 4 — переход в обработку.
 */
class DspGate {
    var mode = 0; private set
    private var xPos = 0; private var warmN = 0
    /** Новый выход (трек, смена выхода): сразу в нужном состоянии, без перехода. */
    fun reset(on: Boolean) { mode = if (on) 0 else 2; xPos = 0; warmN = 0 }
    /** Блок m кадров в выход. Возвращает обработку, которой играть дальше (при включении — новую, от fresh()). */
    fun send(a: AudioTrack, proc: Processor, b: FloatArray, m: Int, rate: Int, on: Boolean, fresh: () -> Processor): Processor {
        val xLen = maxOf(256, rate / 50); val warmMin = rate * 3 / 10   // переход 20 мс, прогрев от 0,3 с
        var pr = proc
        when (mode) {
            0 -> if (!on) { mode = 1; xPos = 0 }
            1 -> if (on) { mode = 4; xPos = maxOf(0, xLen - xPos) }   // передумал посреди перехода — обратно с той же точки
            2 -> if (on) { mode = 3; warmN = 0; pr = fresh() }
            3 -> if (!on) mode = 2
            4 -> if (!on) { mode = 1; xPos = maxOf(0, xLen - xPos) } }
        when (mode) {
            0 -> Out.emit(a, pr, b, m)
            1 -> { Out.emitCross(a, pr, b, m, xPos, xLen, true); xPos += m; if (xPos >= xLen) { mode = 2; Engine.note("Плеер: DSP выкл — звук как есть, без обработки") } }
            2 -> Out.emitDry(a, b, m)
            3 -> { Engine.refreshProcessor(pr, true); Out.warm(a, pr, b, m); Out.emitDry(a, b, m); warmN += m
                // прогрет и не посреди смены режима (её тишина проходит, пока слышно «как есть»)
                if (warmN >= warmMin && !pr.switching) { mode = 4; xPos = 0 } }
            4 -> { Out.emitCross(a, pr, b, m, xPos, xLen, false); xPos += m; if (xPos >= xLen) { mode = 0; Engine.note("Плеер: DSP вкл — обработка") } } }
        return pr
    }
}

/** Трек плеера. title — правильное название (TrackName), artist — исполнитель (строка под названием), added — когда добавлен (секунды), file — имя файла. */
class Track(val uri: Uri?, val title: String, val test: String? = null, val artist: String = "", val dur: Long = 0,
            val album: String = "", val added: Long = 0, val file: String = "", val folder: String = "", val art: String = "") {
    /** Онлайн-трек (YouTube Music): uri ytm:VIDEOID. */
    val yt: String? get() = if (uri?.scheme == "ytm") uri.schemeSpecificPart else null
    /** Строка под названием. */
    val sub: String get() = artist
    /** Ключи сортировки (TrackSort): считаются один раз в фоне при поиске музыки, а не в главном потоке при каждой сортировке. */
    @Volatile var kLang = ""; var kT: TrackSort.K? = null; var kA: TrackSort.K? = null; var kF: TrackSort.K? = null
}

/** Сортировка как в проводнике: цифры, потом алфавит языка приложения (ru/uk — сначала кириллица А–Я, потом латиница A–Z; en — наоборот),
 *  потом прочее; пустое (нет исполнителя) — в конце. Collator не потокобезопасен — всё под одной блокировкой. */
object TrackSort {
    class K(val g: Int, val k: java.text.CollationKey) : Comparable<K> { override fun compareTo(other: K) = if (g != other.g) g.compareTo(other.g) else k.compareTo(other.k) }
    private var lang = ""; private var col: java.text.Collator? = null
    fun lang() = runCatching { L.lang }.getOrDefault("ru")
    /** Сравнение строк для экрана (папки, имена файлов) — свой экземпляр: Collator не потокобезопасен. */
    fun collator(): java.text.Collator = java.text.Collator.getInstance(java.util.Locale(if (lang() == "en") "en" else lang())).apply { strength = java.text.Collator.SECONDARY }
    private fun grp(s: String, cyrFirst: Boolean): Int { val c = s.firstOrNull { it.isLetterOrDigit() } ?: return 4
        return when { c.isDigit() -> 0; c in '\u0400'..'\u04FF' -> if (cyrFirst) 1 else 2; c.code < 0x250 -> if (cyrFirst) 2 else 1; else -> 3 } }
    private fun key(v: String, c: java.text.Collator, cyrFirst: Boolean) = K(if (v.isEmpty()) 9 else grp(v, cyrFirst), c.getCollationKey(v))
    @Synchronized fun prep(list: Collection<Track>, l: String = lang()) {
        if (l != lang || col == null) { lang = l; col = java.text.Collator.getInstance(java.util.Locale(l)).apply { strength = java.text.Collator.SECONDARY } }
        val c = col!!; val cf = l != "en"
        for (t in list) if (t.kLang != l || t.kT == null) { t.kT = key(t.title, c, cf); t.kA = key(t.artist, c, cf); t.kF = key(t.file.ifEmpty { t.title }, c, cf); t.kLang = l }
    }
}

/** Вся музыка из памяти телефона/магнитолы (MediaStore): mp3, flac, m4a, ogg, wav… */
object Library {
    /** Имя файла без расширения — так трек виден в папке. */
    fun fileTitle(name: String?): String? = TrackName.base(name).ifEmpty { null }
    fun perm() = if (android.os.Build.VERSION.SDK_INT >= 33) android.Manifest.permission.READ_MEDIA_AUDIO else android.Manifest.permission.READ_EXTERNAL_STORAGE
    /** Словари для перевода транслита — из assets/names (загружаются, только если встретилось имя латиницей). */
    fun names(ctx: Context) { if (TrackName.source == null) { val a = ctx.applicationContext.assets; TrackName.source = { l -> runCatching { a.open("names/$l.txt.gz") }.getOrNull() } } }
    fun scan(ctx: Context): List<Track> {
        names(ctx)
        val out = ArrayList<Track>()
        val uri = android.provider.MediaStore.Audio.Media.EXTERNAL_CONTENT_URI
        val proj = arrayOf(android.provider.MediaStore.Audio.Media._ID, android.provider.MediaStore.Audio.Media.TITLE, android.provider.MediaStore.Audio.Media.ARTIST,
            android.provider.MediaStore.Audio.Media.DURATION, android.provider.MediaStore.Audio.Media.DISPLAY_NAME, android.provider.MediaStore.Audio.Media.ALBUM,
            android.provider.MediaStore.Audio.Media.DATE_ADDED, android.provider.MediaStore.Audio.Media.RELATIVE_PATH)
        // без рингтонов и коротких звуков уведомлений
        val sel = "${android.provider.MediaStore.Audio.Media.DURATION} >= 20000"
        try {
            ctx.contentResolver.query(uri, proj, sel, null, "${android.provider.MediaStore.Audio.Media.DISPLAY_NAME} COLLATE NOCASE")?.use { c ->
                while (c.moveToNext()) {
                    // название — из тегов файла (там оно правильное); нет тегов — из имени файла; транслит — обратно в кириллицу (TrackName)
                    val id = c.getLong(0); val file = c.getString(4) ?: ""
                    val rel = c.getString(7)?.trimEnd('/') ?: ""; val folder = rel.substringAfterLast('/')
                    // без тега альбома MediaStore пишет вместо него имя папки («Download», «Music») — это не альбом
                    val alb = c.getString(5)?.takeIf { it != "<unknown>" && !it.equals(folder, true) }
                    val r = runCatching { TrackName.resolve(file, c.getString(1), c.getString(2)?.takeIf { it != "<unknown>" }, alb) }.getOrNull()
                    out.add(Track(android.content.ContentUris.withAppendedId(uri, id), r?.title ?: fileTitle(file) ?: c.getString(1) ?: "Трек", null, r?.artist ?: "",
                        c.getLong(3), r?.album ?: "", c.getLong(6), file, rel))
                }
            }
        } catch (e: Throwable) { }
        TrackName.release()   // словари (~14 МБ) больше не нужны
        runCatching { TrackSort.prep(out) }   // ключи сортировки — здесь, в фоне
        return out
    }
    /** Файл, выбранный вручную (📁): теги читаются из самого файла. */
    fun one(ctx: Context, u: Uri, name: String, folder: String = ""): Track {
        names(ctx)
        var t: String? = null; var a: String? = null; var al: String? = null; var dur = 0L
        val r = android.media.MediaMetadataRetriever()
        try { r.setDataSource(ctx, u); t = r.extractMetadata(android.media.MediaMetadataRetriever.METADATA_KEY_TITLE); a = r.extractMetadata(android.media.MediaMetadataRetriever.METADATA_KEY_ARTIST)
            al = r.extractMetadata(android.media.MediaMetadataRetriever.METADATA_KEY_ALBUM); dur = r.extractMetadata(android.media.MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull() ?: 0L }
        catch (e: Throwable) { } finally { runCatching { r.release() } }
        val n = runCatching { TrackName.resolve(name, t, a, al) }.getOrNull()
        return Track(u, n?.title ?: fileTitle(name) ?: name, null, n?.artist ?: "", dur, n?.album ?: "", System.currentTimeMillis() / 1000, name, folder)
    }
}

/** Встроенный плеер: файлы и тест-сигналы, всегда через полный движок. */
class Player(private val ctx: Context) {
    val queue = ArrayList<Track>()
    @Volatile var index = 0
    @Volatile var playing = false
    @Volatile var posMs = 0L
    @Volatile var durMs = 0L
    @Volatile var status = ""
    private var th: Thread? = null
    @Volatile private var stopFlag = false
    @Volatile private var seekTo = -1L
    var onChange: (() -> Unit)? = null
    /** Шторка и кнопки руля (медиасессия) — отдельно от экрана плеера. */
    var onMedia: (() -> Unit)? = null
    private fun changed() { onChange?.invoke(); onMedia?.invoke() }
    @Volatile private var resumeAt = -1L

    init {
        queue.add(Track(null, "Тест: розовый шум (замер)", "pink"))
        queue.add(Track(null, "Тест: развёртка 20–200 Гц (низ, призвуки)", "sweep"))
        queue.add(Track(null, "Тест: голос по центру (1 кГц пачки)", "center"))
    }

    @Volatile var libLoaded = false
    fun loadLibrary(list: List<Track>) {
        val keepOwn = queue.filter { it.test != null || it.uri?.authority != "media" }   // тест-сигналы, свои файлы, файлы папок, онлайн
        val cur = current()
        queue.clear(); queue.addAll(keepOwn); queue.addAll(list.filter { t -> keepOwn.none { it.uri == t.uri } })
        index = cur?.let { c -> queue.indexOfFirst { it.uri == c.uri && it.test == c.test } }?.takeIf { it >= 0 } ?: index.coerceIn(0, maxOf(0, queue.size - 1))
        // первый запуск: встать на трек и место, где плеер остановился в прошлый раз (играть само не начинает)
        if (!libLoaded && !playing && cur?.test != null && posMs == 0L) pr.getString("last", null)?.let { u ->
            val i = queue.indexOfFirst { it.uri?.toString() == u }; if (i >= 0) { index = i; resumeAt = pr.getLong("lastPos", 0L).takeIf { it > 3000 } ?: -1L } }
        libLoaded = true; resort(); changed()
    }
    /** Добавить свои файлы (📁) — в конец очереди, порядок пересчитывается. */
    fun add(list: List<Track>) { for (t in list) if (queue.none { it.uri == t.uri }) queue.add(t); resort(); changed() }
    fun current(): Track? = queue.getOrNull(index)

    // ---------------- порядок, случайно, повтор, таймер сна ----------------
    private val pr = ctx.getSharedPreferences("player", 0)
    private val h = android.os.Handler(ctx.mainLooper)
    /** title — название, artist — исполнитель, added — дата добавления, dur — длительность, file — имя файла. */
    @Volatile var sortBy = pr.getString("sort", "title") ?: "title"; private set
    @Volatile var sortAsc = pr.getBoolean("asc", true); private set
    @Volatile var shuffle = pr.getBoolean("shuffle", false); private set
    /** 0 — без повтора (после последнего трека стоп), 1 — все по кругу, 2 — один трек. */
    @Volatile var repeat = pr.getInt("repeat", 1); private set
    /** Музыка (без тест-сигналов) в порядке сортировки — индексы queue. По нему идут ⏭/⏮ и следующий трек. */
    @Volatile var order: IntArray = IntArray(0); private set
    private var shuf = IntArray(0); private var shufPos = 0
    fun setSort(by: String, asc: Boolean) { sortBy = by; sortAsc = asc; pr.edit().putString("sort", by).putBoolean("asc", asc).apply(); resort(); changed() }
    fun setShuffle(on: Boolean) { shuffle = on; pr.edit().putBoolean("shuffle", on).apply(); if (on) reshuffle(if (current()?.test == null) index else -1); changed() }
    fun cycleRepeat() { repeat = (repeat + 1) % 3; pr.edit().putInt("repeat", repeat).apply(); changed() }
    /** Порядок по сортировке: названия — по алфавиту языка приложения (русский/украинский — кириллица первой, как в проводнике). */
    fun resort() {
        listUris?.let { lu -> val m = HashMap<String, Int>(); queue.forEachIndexed { i, t -> t.uri?.let { m[it.toString()] = i } }
            order = lu.mapNotNull { m[it] }.toIntArray(); if (shuffle) reshuffle(if (current()?.test == null) index else -1); return }
        val idx = queue.indices.filter { queue[it].test == null && queue[it].yt == null }   // онлайн-треки — только в своих списках, не во «Всей музыке»
        TrackSort.prep(idx.map { queue[it] })   // обычно уже посчитано в фоне при поиске музыки — здесь только сравнение
        val byTitle = Comparator<Int> { x, y -> queue[x].kT!!.compareTo(queue[y].kT!!) }
        val byArtist = Comparator<Int> { x, y -> queue[x].kA!!.compareTo(queue[y].kA!!) }
        val cmp: Comparator<Int> = when (sortBy) {
            "artist" -> (if (sortAsc) byArtist else byArtist.reversed()).then(byTitle)
            "added" -> compareBy<Int> { queue[it].added }.let { if (sortAsc) it else it.reversed() }.then(byTitle)
            "dur" -> compareBy<Int> { queue[it].dur }.let { if (sortAsc) it else it.reversed() }.then(byTitle)
            "file" -> Comparator<Int> { x, y -> queue[x].kF!!.compareTo(queue[y].kF!!) }.let { if (sortAsc) it else it.reversed() }
            else -> (if (sortAsc) byTitle else byTitle.reversed()).then(byArtist)
        }
        order = idx.sortedWith(cmp).toIntArray()
        if (shuffle) reshuffle(if (current()?.test == null) index else -1)
    }
    /** Случайный порядок: каждый трек по разу, пока не сыграют все; first — встаёт первым (трек, который выбрали или играет). */
    private fun reshuffle(first: Int, avoid: Int = -1) {
        val l = order.toMutableList(); l.shuffle()
        if (first >= 0 && l.remove(first)) l.add(0, first)
        else if (avoid >= 0 && l.size > 1 && l[0] == avoid) { l.removeAt(0); l.add(avoid) }   // новый круг начинается не с того, что только что играл
        shuf = l.toIntArray(); shufPos = 0
    }
    private fun ensureShuf() { if (shuf.size != order.size) reshuffle(if (current()?.test == null) index else -1)
        val p = shuf.indexOf(index); if (p >= 0) shufPos = p }
    /** Следующий трек: manual — нажали ⏭ (по кругу всегда); иначе трек доиграл (без повтора после последнего — −1, стоп). */
    private fun pickNext(manual: Boolean): Int {
        if (order.isEmpty()) return -1
        if (shuffle) { ensureShuf(); var p = shufPos + 1
            if (p >= shuf.size) { if (!manual && repeat == 0) return -1; reshuffle(-1, index); p = 0 }
            shufPos = p; return shuf[p] }
        val p = order.indexOf(index)
        if (p < 0) return order[0]
        if (p + 1 >= order.size) return if (!manual && repeat == 0) -1 else order[0]
        return order[p + 1]
    }
    /** Выбрали трек в списке: при «Случайно» круг начинается с него. */
    fun pick(i: Int) { if (shuffle && queue.getOrNull(i)?.test == null) reshuffle(i); play(i) }

    // ---------------- список: папка, альбом, плейлист, радио ----------------
    /** Играет список: ⏭/⏮ и «дальше» идут по нему, в его порядке (папка — по именам файлов). Нет списка — вся музыка по сортировке. */
    @Volatile var listName = ""; private set
    @Volatile private var listUris: List<String>? = null
    val listOn get() = listUris != null
    /** Радио: список кончается (осталось ≤ 3) — подгрузить ещё. Ставит онлайн-плеер. */
    var onNearEnd: (() -> Unit)? = null
    /** Онлайн: следующий трек скачать заранее. */
    var onAhead: ((Track) -> Unit)? = null
    private fun indexMap(): HashMap<String, Int> { val m = HashMap<String, Int>(); queue.forEachIndexed { i, t -> t.uri?.let { m[it.toString()] = i } }; return m }
    fun playList(list: List<Track>, start: Int, name: String, shuffleIt: Boolean = false, autoplay: Boolean = true) {
        if (list.isEmpty()) return
        val m = indexMap()
        for (t in list) { val k = t.uri?.toString() ?: continue; if (!m.containsKey(k)) { queue.add(t); m[k] = queue.size - 1 } }
        runCatching { TrackSort.prep(list) }
        listUris = list.mapNotNull { it.uri?.toString() }.distinct(); listName = name; saveList()
        if (shuffleIt && !shuffle) { shuffle = true; pr.edit().putBoolean("shuffle", true).apply() }
        resort()
        if (order.isEmpty()) return
        val first = list.getOrNull(start)?.uri?.toString()?.let { m[it] } ?: order[0]
        if (!autoplay) { index = first; if (shuffleIt) reshuffle(first); changed(); return }
        if (shuffleIt) { reshuffle(-1); play(shuf.firstOrNull() ?: first) } else pick(first)
    }
    /** Дописать в конец списка (радио подгрузилось) — порядок и «случайно» того, что уже есть, не трогаются. */
    fun appendList(list: List<Track>) {
        val lu = listUris ?: return; val m = indexMap(); val add = ArrayList<String>()
        for (t in list) { val k = t.uri?.toString() ?: continue; if (k in lu || k in add) continue; if (!m.containsKey(k)) { queue.add(t); m[k] = queue.size - 1 }; add.add(k) }
        if (add.isEmpty()) return
        runCatching { TrackSort.prep(list) }
        listUris = lu + add; saveList()
        val newIdx = add.mapNotNull { m[it] }; order = order + newIdx.toIntArray()
        if (shuffle && shuf.isNotEmpty()) shuf = shuf + newIdx.shuffled().toIntArray()
        changed()
    }
    /** «Играть следующим»: сразу после текущего (в списке; без списка — список из текущего и этого). */
    fun playNext(t: Track) {
        val k = t.uri?.toString() ?: return; val m = indexMap(); if (!m.containsKey(k)) { queue.add(t); m[k] = queue.size - 1; runCatching { TrackSort.prep(listOf(t)) } }
        val curK = current()?.takeIf { it.test == null }?.uri?.toString()
        val lu = (listUris ?: listOfNotNull(curK)).filter { it != k }.toMutableList()
        val at = curK?.let { lu.indexOf(it) } ?: -1; lu.add(if (at >= 0) at + 1 else 0, k)
        if (listUris == null) listName = L.t("Очередь")
        listUris = lu; saveList()
        val ti = m[k]!!; val o = lu.mapNotNull { m[it] }; order = o.toIntArray()
        if (shuffle) { val l = shuf.filter { it != ti }.toMutableList(); val p = l.indexOf(index); l.add(if (p >= 0) p + 1 else 0, ti); shuf = l.toIntArray(); shufPos = shuf.indexOf(index).coerceAtLeast(0) }
        changed()
    }
    /** «В конец очереди». */
    fun enqueue(t: Track) { if (listUris == null) { val cur = current()?.takeIf { it.test == null }; listUris = listOfNotNull(cur?.uri?.toString()); listName = L.t("Очередь") }; appendList(listOf(t)) }
    /** Назад ко всей музыке (по сортировке). Играющий трек доигрывает. */
    fun clearList() { if (listUris == null) return; listUris = null; listName = ""; saveList(); resort(); changed() }
    /** Список и его онлайн-треки/файлы из папок — после перезапуска на месте (сам играть не начинает). */
    private fun saveList() {
        val lu = listUris; if (lu == null) { pr.edit().remove("list").apply(); return }
        val m = indexMap(); val own = org.json.JSONArray()
        for (k in lu.take(1000)) { val t = queue.getOrNull(m[k] ?: -1) ?: continue; if (t.uri?.authority == "media") continue
            own.put(org.json.JSONObject().put("u", k).put("t", t.title).put("a", t.artist).put("d", t.dur).put("al", t.album).put("f", t.file).put("fo", t.folder).put("art", t.art)) }
        pr.edit().putString("list", org.json.JSONObject().put("n", listName).put("u", org.json.JSONArray(lu.take(1000))).put("own", own).toString()).apply()
    }
    private fun restoreList() { runCatching {
        val o = org.json.JSONObject(pr.getString("list", null) ?: return)
        val own = o.getJSONArray("own"); for (i in 0 until own.length()) { val x = own.getJSONObject(i)
            queue.add(Track(Uri.parse(x.getString("u")), x.optString("t"), null, x.optString("a"), x.optLong("d"), x.optString("al"), 0, x.optString("f"), x.optString("fo"), x.optString("art"))) }
        val u = o.getJSONArray("u"); listUris = (0 until u.length()).map { u.getString(it) }; listName = o.optString("n")
    } }
    init { restoreList() }   // после всех полей (pr, listUris): init-блоки идут по порядку объявления

    @Volatile var sleepAt = 0L; private set
    private var savedAt = 0L
    @Volatile private var fails = 0
    @Volatile var sleepEnd = false; private set
    private val sleepR = Runnable { sleepAt = 0L; if (playing) pause() else changed() }
    /** Таймер сна: min > 0 — через столько минут пауза (громкость плавно в ноль); −1 — после этого трека; 0 — выключить. */
    fun sleep(min: Int) { h.removeCallbacks(sleepR); sleepAt = 0L; sleepEnd = false
        if (min > 0) { sleepAt = android.os.SystemClock.elapsedRealtime() + min * 60_000L; h.postDelayed(sleepR, min * 60_000L) } else if (min == -1) sleepEnd = true
        changed() }
    /** Запомнить трек и место — после перезапуска плеер встанет туда же. */
    private fun save() { val t = current(); if (t?.uri != null) pr.edit().putString("last", t.uri.toString()).putLong("lastPos", posMs).apply() }

    fun play(i: Int = index) {
        if (queue.isEmpty()) { playing = false; changed(); return }   // пустой список: раньше плеер «играл» ничего — кнопка и шторка показывали игру
        // плеер в шторке и островке: служба с медиауведомлением поднимается всегда, даже когда DSP выключен
        runCatching { ctx.startForegroundService(android.content.Intent(ctx, EngineService::class.java).setAction("player")) }
        stop(); index = i.coerceIn(0, maxOf(0, queue.size - 1)); stopFlag = false; playing = true; posMs = 0; playGen++
        if (shuffle && current()?.test == null) { val p = shuf.indexOf(index); if (p >= 0) shufPos = p }
        if (Engine.p.normOn) { LoudScan.want(ctx, current()?.uri); val nx = peekNext(); if (nx >= 0) LoudScan.want(ctx, queue[nx].uri) }
        th = Thread({ runTrack() }, "cs-player").also { it.start() }; save(); changed()
        if (listUris != null) { val p = order.indexOf(index); if (p >= 0 && order.size - p <= 3) onNearEnd?.invoke() }
        val nx = peekNext(); if (nx >= 0) queue.getOrNull(nx)?.takeIf { it.yt != null }?.let { onAhead?.invoke(it) } }
    /** Какой трек будет следующим (для заранее замеренной громкости), не сдвигая очередь. */
    private fun peekNext(): Int { if (order.isEmpty()) return -1; if (shuffle) return shuf.getOrNull(shufPos + 1) ?: -1
        val p = order.indexOf(index); return order.getOrNull(if (p < 0) 0 else p + 1) ?: order[0] }
    /** Пауза с запоминанием места; повторное нажатие — продолжить оттуда же. */
    fun pause() { if (playing) { resumeAt = if (current()?.uri != null) posMs else -1L; stop() } else resume() }
    fun resume() { val at = resumeAt; play(index); if (at > 0) seek(at); resumeAt = -1L }
    fun stop() { if (playing && current()?.uri != null) save(); stopFlag = true; ytSrc?.cancel = true; th?.join(800); th = null; playing = false; changed() }
    /** Номер запуска: поток трека, который долго ждал сеть, видит, что уже играет другой, — и ничего не трогает. */
    @Volatile private var playGen = 0
    @Volatile private var ytSrc: YtSource? = null
    /** ⏭: следующий по сортировке или случайному порядку (тест-сигналы не в очереди музыки). */
    fun next() { val i = pickNext(true); if (i >= 0) play(i) }
    /** Перезапуск выхода (сменилось число каналов и т.п.) — трек продолжает с того же места, а не сначала. */
    fun restart() { val at = if (current()?.uri != null) posMs else -1L; play(index); if (at > 0) seek(at) }
    /** ⏮ как в обычных плеерах: трек играет дольше 3 с — сначала; иначе — предыдущий. */
    fun prev() {
        val t = current()
        if (t?.test == null && posMs > 3000) { if (playing) { seek(0); posMs = 0 } else { resumeAt = -1L; posMs = 0 }; changed(); return }
        if (order.isEmpty()) return
        if (shuffle) { ensureShuf(); if (shufPos > 0) shufPos--; play(shuf[shufPos]); return }
        val p = order.indexOf(index); play(order[if (p <= 0) order.size - 1 else p - 1])
    }
    fun seek(ms: Long) { seekTo = ms }

    private fun runTrack() {
        val my = playGen
        runCatching { android.os.Process.setThreadPriority(android.os.Process.THREAD_PRIORITY_URGENT_AUDIO) }
        val t = current() ?: run { playing = false; changed(); return }
        var ok = true
        try { if (t.test != null) runTest(t.test) else runFile(t.uri!!, my) }
        catch (e: Throwable) { if (my == playGen) status = "Не смог проиграть: ${e.message}"; ok = false }
        if (my != playGen) return   // пока этот трек ждал сеть, включили другой — его не трогаем
        // файл не играет (удалён, не тот формат) — дальше, но не по кругу бесконечно: подряд не сыграли все — стоп
        if (ok && posMs > 0) { fails = 0; status = "" } else if (t.test == null) fails++
        val natural = !stopFlag && fails <= minOf(order.size, 30)
        playing = false; changed()
        // трек доиграл: таймер «после этого трека» — стоп; повтор одного — снова он; дальше — по порядку/случайно;
        // без повтора после последнего — стоп (раньше шёл по кругу на тест-сигнал «розовый шум» — он первый в списке)
        if (natural && t.test == null) h.post {
            if (sleepEnd) { sleepEnd = false; posMs = 0; resumeAt = -1L; save(); changed(); return@post }
            if (repeat == 2) { play(index); return@post }
            val i = pickNext(false); if (i >= 0) play(i) else { posMs = 0; resumeAt = -1L; save(); changed() } }
    }

    /** Петля «весь звук» включилась на ходу — сразу направить плеер мимо неё на реальный выход (иначе его звук уйдёт в петлю второй раз и станет тихим/кашей). */
    private var lastPin: AudioDeviceInfo? = null
    private fun pinNow(at: AudioTrack) { val p = Out.pinned; if (p !== lastPin) { lastPin = p; runCatching { at.setPreferredDevice(p) } } }

    private fun runTest(kind: String) {
        val rate = 48000; val n = 512
        val proc = Engine.newProcessor(rate.toDouble(), true).also { it.allowTest = true }
        var at = Out.track(rate, n); at.play()
        val buf = FloatArray(n * 2); var ph = 0.0; var t = 0L
        var b0 = 0.0; var b1 = 0.0; var b2 = 0.0; var b3 = 0.0; var b4 = 0.0; var b5 = 0.0; var b6 = 0.0
        durMs = if (kind == "sweep") 20000 else 60000
        while (!stopFlag) {
            Engine.refreshProcessor(proc, true)
            for (i in 0 until n) {
                var s: Double
                when (kind) {
                    "pink" -> { val w = Random.nextDouble(-1.0, 1.0); b0 = 0.99886 * b0 + w * 0.0555179; b1 = 0.99332 * b1 + w * 0.0750759; b2 = 0.96900 * b2 + w * 0.1538520; b3 = 0.86650 * b3 + w * 0.3104856; b4 = 0.55000 * b4 + w * 0.5329522; b5 = -0.7616 * b5 - w * 0.0168980; s = (b0 + b1 + b2 + b3 + b4 + b5 + b6 + w * 0.5362) * 0.06; b6 = w * 0.115926 }
                    "sweep" -> { val sec = (t % (rate * 20L)).toDouble() / rate; val f = 20.0 * Math.pow(10.0, sec / 20.0); ph += 2 * PI * f / rate; s = 0.3 * sin(ph) }
                    else -> { val on = (t % (rate * 0.6).toLong()) < rate * 0.35; ph += 2 * PI * 1000 / rate; s = if (on) 0.25 * sin(ph) else 0.0 }
                }
                buf[2 * i] = s.toFloat(); buf[2 * i + 1] = s.toFloat(); t++
            }
            posMs = t * 1000 / rate
            // выход 2 ↔ 4 канала сменился на ходу — новый выход, сигнал идёт дальше
            if (Out.stale(at)) { quietStop(at, false); at = Out.track(rate, n); at.play(); lastPin = null }
            pinNow(at)
            Out.emit(at, proc, buf, n)
        }
        quietStop(at, false)
    }
    /** Остановить без щелчка: при ручной остановке/переключении — громкость плавно в ноль (система ведёт её ступенями ~10 мс),
     *  в конце трека — дать доиграть то, что уже в буфере (раньше хвост обрывался на полуслове). */
    private fun quietStop(at: AudioTrack, natural: Boolean) {
        runCatching {
            if (natural) { at.stop(); val t0 = System.currentTimeMillis(); var last = -1; while (System.currentTimeMillis() - t0 < 400) { val p = at.playbackHeadPosition; if (p == last) break; last = p; Thread.sleep(40) } }
            else { for (k in 1..6) { at.setVolume(1f - k / 6f); Thread.sleep(6) }; Thread.sleep(25); at.pause(); at.flush() }
        }
        Out.release(at)
    }

    private fun runFile(uri: Uri, my: Int = playGen) {
        val ex = MediaExtractor()
        try {
            if (uri.scheme == "ytm") {
                // онлайн: из кэша — файлом (без сети), иначе — качается кусками; первые ~256 КБ — и играет
                status = L.t("Загружаю…"); changed()
                when (val src = YtStream.source(uri.schemeSpecificPart)) { is java.io.File -> ex.setDataSource(src.absolutePath); is YtStream.Chunked -> ex.setDataSource(YtSource(src).also { ytSrc = it }) }
                if (my != playGen) { ex.release(); return }   // пока ждали сеть, включили другой трек
                status = ""; changed(); YtStream.loud[uri.schemeSpecificPart]?.let { LoudScan.put(ctx, uri, it) }
            } else ex.setDataSource(ctx, uri, null)
        } catch (e: Throwable) { runCatching { ex.release() }; throw e }
        var ti = -1
        for (i in 0 until ex.trackCount) if (ex.getTrackFormat(i).getString(MediaFormat.KEY_MIME)?.startsWith("audio/") == true) { ti = i; break }
        if (ti < 0) { status = "В файле нет звука"; ex.release(); return }
        ex.selectTrack(ti)
        val fmt = ex.getTrackFormat(ti)
        val mime = fmt.getString(MediaFormat.KEY_MIME)!!
        durMs = if (fmt.containsKey(MediaFormat.KEY_DURATION)) fmt.getLong(MediaFormat.KEY_DURATION) / 1000 else 0
        // формат, который телефон не декодирует (или файл без частоты/каналов): освободить извлекатель и декодер — раньше они утекали на каждом таком файле
        var rate = 0; var ch = 0
        val dec = try { rate = fmt.getInteger(MediaFormat.KEY_SAMPLE_RATE); ch = fmt.getInteger(MediaFormat.KEY_CHANNEL_COUNT)
            MediaCodec.createDecoderByType(mime) } catch (e: Throwable) { runCatching { ex.release() }; throw e }
        try { dec.configure(fmt, null, null, 0); dec.start() } catch (e: Throwable) { runCatching { dec.release() }; runCatching { ex.release() }; throw e }
        var enc = AudioFormat.ENCODING_PCM_16BIT
        var at: AudioTrack? = null; var proc: Processor? = null; var fadeIn = 0; var normSet = false
        // DSP выкл/вкл во встроенном плеере (DspGate): выкл — звук как есть, переходы без щелчков и провалов
        val gate = DspGate(); fun dspOn() = Engine.p.enabled && !Remote.isClient()
        fun send(a: AudioTrack, b: FloatArray, m: Int) {
            val np = gate.send(a, proc!!, b, m, rate, dspOn()) { Engine.newProcessor(rate.toDouble(), true).also { it.allowTest = true } }
            // включили обратно — новая обработка (без старого звука в линиях задержки); громкость трека — сразу замеренная
            if (np !== proc) { proc = np; if (Engine.p.normOn) LoudScan.get(ctx, uri)?.let { np.presetNorm(it, false) }; normSet = true } }
        val info = MediaCodec.BufferInfo(); var inEos = false; var fbuf = FloatArray(0); var cbuf = FloatArray(1024); var idleAfterEos = 0
        try {
            while (!stopFlag && my == playGen) {
                if (seekTo >= 0) {
                    // перемотка: короткое затухание, сброс буфера, звук с нового места нарастает — без треска на стыке
                    at?.let { a -> runCatching { for (k in 1..4) { a.setVolume(1f - k / 4f); Thread.sleep(5) }; Thread.sleep(20); a.pause(); a.flush(); a.play() } }
                    ex.seekTo(seekTo * 1000, MediaExtractor.SEEK_TO_CLOSEST_SYNC); dec.flush(); inEos = false; seekTo = -1; fadeIn = 0 }
                if (!inEos) {
                    val ii = dec.dequeueInputBuffer(5000)
                    if (ii >= 0) {
                        val ib = dec.getInputBuffer(ii)!!; val sz = ex.readSampleData(ib, 0)
                        if (sz < 0) { dec.queueInputBuffer(ii, 0, 0, 0, MediaCodec.BUFFER_FLAG_END_OF_STREAM); inEos = true }
                        else { dec.queueInputBuffer(ii, 0, sz, ex.sampleTime, 0); ex.advance() }
                    }
                }
                val oi = dec.dequeueOutputBuffer(info, 5000)
                // файл кончился, а декодер не отдал «конец» (бывает на битых файлах и некоторых прошивках) — через ~3 с идём дальше, а не висим
                if (inEos && oi < 0 && oi != MediaCodec.INFO_OUTPUT_FORMAT_CHANGED) { if (++idleAfterEos > 600) break } else idleAfterEos = 0
                if (oi == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED) {
                    val of = dec.outputFormat; rate = of.getInteger(MediaFormat.KEY_SAMPLE_RATE); ch = of.getInteger(MediaFormat.KEY_CHANNEL_COUNT)
                    enc = if (of.containsKey(MediaFormat.KEY_PCM_ENCODING)) of.getInteger(MediaFormat.KEY_PCM_ENCODING) else AudioFormat.ENCODING_PCM_16BIT
                    Out.release(at); at = null
                } else if (oi >= 0) {
                    val ob = dec.getOutputBuffer(oi)!!.order(ByteOrder.nativeOrder())
                    // выход 2 ↔ 4 канала сменился на ходу — открываем новый выход, трек играет дальше с того же места
                    val cur = at; if (cur != null && Out.stale(cur)) { quietStop(cur, false); at = null; lastPin = null }
                    if (at == null) { at = Out.track(rate, 1024); runCatching { at.setVolume(0f) }; fadeIn = 0; at.play(); proc = Engine.newProcessor(rate.toDouble(), true).also { it.allowTest = true }; normSet = false
                        gate.reset(dspOn()) }   // новый выход: DSP выкл — сразу «как есть», без перехода
                    // громкость трека уже замерена — ставим сразу; замер закончился в первые секунды — тоже берём (дальше подводка не нужна)
                    if (!normSet && Engine.p.normOn && posMs < 2500) LoudScan.get(ctx, uri)?.let { proc!!.presetNorm(it, posMs < 300); normSet = true }
                    val frames = if (enc == AudioFormat.ENCODING_PCM_FLOAT) info.size / 4 / ch else info.size / 2 / ch
                    if (fbuf.size < frames * 2) fbuf = FloatArray(frames * 2)
                    ob.position(info.offset)
                    for (f in 0 until frames) {
                        var l: Float; var r: Float
                        if (enc == AudioFormat.ENCODING_PCM_FLOAT) { l = ob.float; r = if (ch > 1) ob.float else l; for (k in 2 until ch) ob.float }
                        else { l = ob.short / 32768f; r = if (ch > 1) ob.short / 32768f else l; for (k in 2 until ch) ob.short }
                        fbuf[2 * f] = l; fbuf[2 * f + 1] = r
                    }
                    if (fadeIn < 4) { fadeIn++; runCatching { at!!.setVolume(fadeIn / 4f) } }
                    Engine.refreshProcessor(proc!!, true)
                    pinNow(at!!)
                    // кусками по 512 кадров (~11 мс), как идёт звук в петле: декодер отдаёт по 1–8 тыс. кадров разом, и уровни для ореолов
                    // и приборов приходили пачками — ореолы во встроенном плеере мигали, а с обработкой Spotify шли ровно
                    var o = 0; while (o < frames) { val m = minOf(512, frames - o)
                        if (o == 0 && m == frames) send(at!!, fbuf, frames)
                        else { if (cbuf.size < m * 2) cbuf = FloatArray(m * 2); System.arraycopy(fbuf, o * 2, cbuf, 0, m * 2); send(at!!, cbuf, m) }
                        if (proc!!.poisoned) proc = Engine.newProcessor(rate.toDouble(), true).also { it.allowTest = true }
                        o += m; if (stopFlag || seekTo >= 0) break }
                    posMs = info.presentationTimeUs / 1000
                    if (posMs - savedAt > 10_000 || posMs < savedAt) { savedAt = posMs; save() }   // место — раз в 10 с (после перезапуска — туда же)
                    dec.releaseOutputBuffer(oi, false)
                    if (info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0) break
                }
            }
        } finally {
            runCatching { dec.stop(); dec.release() }; ex.release(); at?.let { quietStop(it, !stopFlag) }
        }
    }
}


/** Встроенный плеер: громкость трека замеряется заранее, целиком (в фоне — текущий и следующий трек), и запоминается.
 *  «Одинаковая громкость» тогда ставит нужный уровень с первой секунды — без замера 3 с и подводки на каждом треке. */
object LoudScan {
    private val pool = java.util.concurrent.Executors.newSingleThreadExecutor { r -> Thread(r, "cs-loud").apply { priority = Thread.MIN_PRIORITY; isDaemon = true } }
    private val busy = java.util.Collections.synchronizedSet(HashSet<String>())
    private fun pr(c: Context) = c.getSharedPreferences("loud", 0)
    fun get(c: Context, uri: Uri): Double? = (if (uri.scheme == "ytm") YtStream.loud[uri.schemeSpecificPart] else null) ?: pr(c).getFloat(uri.toString(), Float.NaN).toDouble().takeIf { !it.isNaN() }
    /** Громкость онлайн-трека — от YouTube (измерена им по всему треку тем же методом), запоминается для кэша. */
    fun put(c: Context, uri: Uri, v: Double) { val e = pr(c).edit(); if (pr(c).all.size > 800) e.clear(); e.putFloat(uri.toString(), v.toFloat()).apply() }
    fun want(c: Context, uri: Uri?) { if (uri == null || uri.scheme == "ytm") return; val k = uri.toString(); if (get(c, uri) != null || !busy.add(k)) return
        pool.execute { try { runCatching { measure(c, uri) }.getOrNull()?.let { v -> val e = pr(c).edit(); if (pr(c).all.size > 800) e.clear(); e.putFloat(k, v.toFloat()).apply() } } finally { busy.remove(k) } } }
    /** Та же мера, что у «одинаковой громкости» (K-взвешивание, блоки 0,4 с, тихие места не считаются), только по всему треку. */
    fun measure(c: Context, uri: Uri): Double? {
        val ex = MediaExtractor(); ex.setDataSource(c, uri, null)
        var ti = -1; for (i in 0 until ex.trackCount) if (ex.getTrackFormat(i).getString(MediaFormat.KEY_MIME)?.startsWith("audio/") == true) { ti = i; break }
        if (ti < 0) { ex.release(); return null }
        ex.selectTrack(ti); val fmt = ex.getTrackFormat(ti); val dec = MediaCodec.createDecoderByType(fmt.getString(MediaFormat.KEY_MIME)!!); dec.configure(fmt, null, null, 0); dec.start()
        var fs = fmt.getInteger(MediaFormat.KEY_SAMPLE_RATE).toDouble(); var ch = fmt.getInteger(MediaFormat.KEY_CHANNEL_COUNT); var enc = AudioFormat.ENCODING_PCM_16BIT
        fun kw() = Array(2) { arrayOf(Biquad().apply { pass(fs, 38.0, 0.5, true) }, Biquad().apply { highShelf(fs, 1500.0, 4.0) }) }
        var k = kw(); var blkE = 0.0; var blkN = 0; var blk = (0.4 * fs).toInt(); var tE = 0.0; var tN = 0; var frames = 0L
        val info = MediaCodec.BufferInfo(); var inEos = false
        try {
            while (frames < fs * 600) {   // до 10 минут звука
                if (!inEos) { val ii = dec.dequeueInputBuffer(5000); if (ii >= 0) { val sz = ex.readSampleData(dec.getInputBuffer(ii)!!, 0)
                    if (sz < 0) { dec.queueInputBuffer(ii, 0, 0, 0, MediaCodec.BUFFER_FLAG_END_OF_STREAM); inEos = true } else { dec.queueInputBuffer(ii, 0, sz, ex.sampleTime, 0); ex.advance() } } }
                val oi = dec.dequeueOutputBuffer(info, 5000)
                if (oi == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED) { val of = dec.outputFormat; fs = of.getInteger(MediaFormat.KEY_SAMPLE_RATE).toDouble(); ch = of.getInteger(MediaFormat.KEY_CHANNEL_COUNT)
                    enc = if (of.containsKey(MediaFormat.KEY_PCM_ENCODING)) of.getInteger(MediaFormat.KEY_PCM_ENCODING) else AudioFormat.ENCODING_PCM_16BIT; k = kw(); blk = (0.4 * fs).toInt() }
                else if (oi >= 0) { val ob = dec.getOutputBuffer(oi)!!.order(ByteOrder.nativeOrder()); ob.position(info.offset)
                    val n = if (enc == AudioFormat.ENCODING_PCM_FLOAT) info.size / 4 / ch else info.size / 2 / ch
                    for (f in 0 until n) { val l: Double; val r: Double
                        if (enc == AudioFormat.ENCODING_PCM_FLOAT) { l = ob.float.toDouble(); r = if (ch > 1) ob.float.toDouble() else l; for (q in 2 until ch) ob.float }
                        else { l = ob.short / 32768.0; r = if (ch > 1) ob.short / 32768.0 else l; for (q in 2 until ch) ob.short }
                        val a = k[0][1].process(k[0][0].process(l)); val b = k[1][1].process(k[1][0].process(r)); blkE += a * a + b * b; blkN++
                        if (blkN >= blk) { val ms = blkE / blkN; blkE = 0.0; blkN = 0; if (10 * Math.log10(ms + 1e-20) - 0.69 > -50) { tE += ms; tN++ } } }
                    frames += n; dec.releaseOutputBuffer(oi, false); if (info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0) break }
            }
        } finally { runCatching { dec.stop(); dec.release() }; ex.release() }
        return if (tN < 3) null else 10 * Math.log10(tE / tN + 1e-20) - 0.69
    }
}
