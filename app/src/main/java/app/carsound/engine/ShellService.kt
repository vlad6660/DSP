package app.carsound

import android.content.Context
import android.content.ContextWrapper
import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioManager
import android.media.AudioRecord
import android.os.Binder
import android.os.Build
import android.os.Parcel
import android.os.ParcelFileDescriptor
import java.io.FileOutputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder

/**
 * Работает в отдельном процессе с правами оболочки (uid 2000) через Shizuku — как scrcpy и Castla.
 * У оболочки есть CAPTURE_AUDIO_OUTPUT и MODIFY_AUDIO_ROUTING, поэтому можно:
 *  1) выполнять команды (выдать DUMP, PROJECT_MEDIA — без компьютера);
 *  2) зарегистрировать «петлю» (AudioPolicy, LOOP_BACK) на весь медиа-звук телефона, кроме нашего приложения:
 *     звук приложений (включая Spotify — системное право обходит их запрет) уходит к нам, а НЕ в динамики.
 *     Оригинал не играет вообще — клона быть не может. Мы обрабатываем и играем сами.
 * Если наше приложение закрылось (труба оборвалась) — петля снимается немедленно, звук возвращается как был.
 */
class ShellService() : Binder() {
    private var base: Context? = null
    constructor(ctx: Context) : this() { base = ctx }

    @Volatile private var running = false
    private var th: Thread? = null
    private var loop: LoopCore? = null
    @Volatile private var last = ""

    companion object {
        const val T_EXEC = 1; const val T_START = 2; const val T_STOP = 3; const val T_STATUS = 4
        const val SHELL = "com.android.shell"
    }


    override fun onTransact(code: Int, data: Parcel, reply: Parcel?, flags: Int): Boolean {
        if (code == INTERFACE_TRANSACTION) { reply?.writeString("app.carsound.Shell"); return true }
        try {
            when (code) {
                T_EXEC -> { val cmd = data.readString() ?: ""; reply?.writeString(exec(cmd)) }
                T_START -> {
                    val pfd = data.readParcelable<ParcelFileDescriptor>(ParcelFileDescriptor::class.java.classLoader)
                    val uid = data.readInt(); val rate = data.readInt(); val frames = data.readInt()
                    reply?.writeString(start(pfd!!, uid, rate, frames))
                }
                T_STOP -> { stop(); reply?.writeString("ok") }
                T_STATUS -> reply?.writeString((if (running) "run " else "idle ") + last)
                else -> return super.onTransact(code, data, reply, flags)
            }
        } catch (e: Throwable) { reply?.writeString("ERR ${e.javaClass.simpleName}: ${e.message}") }
        return true
    }

    private fun exec(cmd: String): String = try {
        val p = ProcessBuilder("sh", "-c", cmd).redirectErrorStream(true).start()
        val s = p.inputStream.bufferedReader().readText(); p.waitFor(); s.ifBlank { "ok" }.take(2000)
    } catch (e: Throwable) { "ERR ${e.message}" }

    private fun ctx(): Context = base?.let { ShellCtx(it) } ?: shellContext()

    private fun start(pfd: ParcelFileDescriptor, excludeUid: Int, rate: Int, frames: Int): String {
        stop()
        val core = LoopCore(ctx(), excludeUid, rate, frames)
        val r = core.open(); if (r != "ok") return r
        loop = core; running = true; last = "петля на весь звук, кроме uid $excludeUid"
        th = Thread({
            val out = FileOutputStream(pfd.fileDescriptor)
            try { core.pump(out) { running } } catch (e: Throwable) { last = "поток: ${e.message}" }
            finally { core.close(); runCatching { out.close(); pfd.close() }; running = false }
        }, "cs-loop").also { it.start() }
        return "ok"
    }

    private fun stop() { running = false; th?.join(800); th = null; loop?.close(); loop = null }
}

/** Контекст «от имени оболочки»: пакет com.android.shell, uid 2000 — иначе AudioFlinger отклонит запись. */
class ShellCtx(b: Context) : ContextWrapper(b) {
    override fun getPackageName() = ShellService.SHELL
    override fun getOpPackageName() = ShellService.SHELL
    override fun getApplicationContext(): Context = this
    override fun getAttributionSource(): android.content.AttributionSource =
        if (Build.VERSION.SDK_INT >= 31) android.content.AttributionSource.Builder(android.os.Process.myUid()).setPackageName(ShellService.SHELL).build() else super.getAttributionSource()
}

/** Системный контекст без приложения (как в scrcpy): для процесса, запущенного через app_process. */
fun shellContext(): Context {
    if (android.os.Looper.getMainLooper() == null) runCatching { android.os.Looper.prepareMainLooper() }
    val at = Class.forName("android.app.ActivityThread")
    var cur = runCatching { at.getMethod("currentActivityThread").invoke(null) }.getOrNull()
    if (cur == null) {
        cur = at.getDeclaredConstructor().apply { isAccessible = true }.newInstance()
        at.getDeclaredField("sCurrentActivityThread").apply { isAccessible = true }.set(null, cur)
        runCatching { at.getDeclaredField("mSystemThread").apply { isAccessible = true }.setBoolean(cur, true) }
    }
    val sys = at.getMethod("getSystemContext").invoke(cur) as Context
    return ShellCtx(sys)
}

/**
 * Петля на весь медиа-звук (AudioPolicy LOOP_BACK) — общая часть для службы Shizuku и для запуска через app_process.
 */
class LoopCore(private val c: Context, private val excludeUid: Int, private val rate: Int, private val frames: Int, private val mode: String = "loop") {
    private var policy: Any? = null; private var am: AudioManager? = null; private var rec: AudioRecord? = null; private var pcm16 = false
    fun open(): String {
        if (mode == "submix") {
            // как scrcpy «output»: весь звук телефона в 48 кГц стерео (и Spotify), система сама выключает его на устройстве
            val f16 = AudioFormat.Builder().setEncoding(AudioFormat.ENCODING_PCM_16BIT).setSampleRate(rate).setChannelMask(AudioFormat.CHANNEL_IN_STEREO).build()
            val min = AudioRecord.getMinBufferSize(rate, AudioFormat.CHANNEL_IN_STEREO, AudioFormat.ENCODING_PCM_16BIT)
            val b = AudioRecord.Builder().setAudioSource(android.media.MediaRecorder.AudioSource.REMOTE_SUBMIX).setAudioFormat(f16).setBufferSizeInBytes(maxOf(min * 4, frames * 16))
            if (Build.VERSION.SDK_INT >= 31) runCatching { b.setContext(c) }
            rec = b.build(); pcm16 = true
            if (rec!!.state != AudioRecord.STATE_INITIALIZED) return "ERR submix не инициализировался"
            return "ok"
        }
        val fmt = AudioFormat.Builder().setEncoding(AudioFormat.ENCODING_PCM_FLOAT).setSampleRate(rate).setChannelMask(AudioFormat.CHANNEL_OUT_STEREO).build()
        val rb = Class.forName("android.media.audiopolicy.AudioMixingRule\$Builder").getConstructor().newInstance()
        val addRule = rb.javaClass.getMethod("addRule", AudioAttributes::class.java, Int::class.javaPrimitiveType)
        for (u in intArrayOf(AudioAttributes.USAGE_MEDIA, AudioAttributes.USAGE_GAME, AudioAttributes.USAGE_UNKNOWN))
            addRule.invoke(rb, AudioAttributes.Builder().setUsage(u).build(), 1 /* RULE_MATCH_ATTRIBUTE_USAGE */)
        rb.javaClass.getMethod("excludeMixRule", Int::class.javaPrimitiveType, Any::class.java).invoke(rb, 4 /* RULE_MATCH_UID */, Integer.valueOf(excludeUid))
        // без «привилегированного» захвата: он ограничен 16 кГц моно. Запретившие перехват приложения (Spotify) просто играют как обычно — без клона
        val rule = rb.javaClass.getMethod("build").invoke(rb)
        val mb = Class.forName("android.media.audiopolicy.AudioMix\$Builder").getConstructor(rule.javaClass).newInstance(rule)
        mb.javaClass.getMethod("setFormat", AudioFormat::class.java).invoke(mb, fmt)
        mb.javaClass.getMethod("setRouteFlags", Int::class.javaPrimitiveType).invoke(mb, 2 /* ROUTE_FLAG_LOOP_BACK */)
        val mix = mb.javaClass.getMethod("build").invoke(mb)
        val pb = Class.forName("android.media.audiopolicy.AudioPolicy\$Builder").getConstructor(Context::class.java).newInstance(c)
        pb.javaClass.getMethod("addMix", mix.javaClass).invoke(pb, mix)
        val pol = pb.javaClass.getMethod("build").invoke(pb)
        val amgr = runCatching { AudioManager::class.java.getDeclaredConstructor(Context::class.java).apply { isAccessible = true }.newInstance(c) }.getOrNull()
            ?: (c.getSystemService(Context.AUDIO_SERVICE) as AudioManager)
        val res = amgr.javaClass.getMethod("registerAudioPolicy", pol.javaClass).invoke(amgr, pol) as Int
        if (res != 0) return "ERR registerAudioPolicy=$res"
        policy = pol; am = amgr
        rec = pol.javaClass.getMethod("createAudioRecordSink", mix.javaClass).invoke(pol, mix) as AudioRecord
        return "ok"
    }
    /** Запись вернула 0 или ошибку. Раньше цикл крутился вхолостую на 100 % процессора, если запись умерла (перезапуск звуковой
     *  службы, ERROR_DEAD_OBJECT): петля молчала, а процесс оболочки грел магнитолу, пока его не убьют. Теперь — короткая пауза,
     *  а при стойкой ошибке (~1 с подряд) петля завершается: приложение увидит обрыв и перезапустит её как обычно. */
    private var errs = 0
    private fun idle(n: Int): Boolean { errs++; runCatching { Thread.sleep(if (n < 0) 20L else 2L) }; return n < 0 && errs > 50 }
    fun pump(out: java.io.OutputStream, alive: () -> Boolean) {
        val r = rec ?: return
        val buf = FloatArray(frames * 2); val bb = ByteBuffer.allocate(frames * 8).order(ByteOrder.LITTLE_ENDIAN)
        r.startRecording()
        if (pcm16) {
            val sb = ShortArray(frames * 2)
            while (alive()) {
                val n = r.read(sb, 0, sb.size, AudioRecord.READ_BLOCKING)
                if (n <= 0) { if (idle(n)) break; continue }; errs = 0
                for (k in 0 until n) buf[k] = sb[k] / 32768f
                bb.clear(); bb.asFloatBuffer().put(buf, 0, n); out.write(bb.array(), 0, n * 4); out.flush()
            }
            return
        }
        while (alive()) {
            val n = r.read(buf, 0, buf.size, AudioRecord.READ_BLOCKING)
            if (n <= 0) { if (idle(n)) break; continue }; errs = 0
            bb.clear(); bb.asFloatBuffer().put(buf, 0, n); out.write(bb.array(), 0, n * 4); out.flush()
        }
    }
    fun close() {
        runCatching { rec?.stop(); rec?.release() }; rec = null
        val p = policy ?: return; policy = null
        runCatching { am!!.javaClass.getMethod("unregisterAudioPolicy", p.javaClass).invoke(am, p) }
            .onFailure { runCatching { am!!.javaClass.getMethod("unregisterAudioPolicyAsync", p.javaClass).invoke(am, p) } }
    }
}

/**
 * Запасной путь без службы Shizuku: `app_process` с правами оболочки (как scrcpy). Звук — в stdout, сообщения — в stderr.
 * Аргументы: uid_исключения частота кадров. Процесс убили/труба оборвалась → петля снимается (система чистит политику при смерти процесса).
 */
object ShellMain {
    @JvmStatic fun main(args: Array<String>) {
        val uid = args.getOrNull(0)?.toIntOrNull() ?: -1; val rate = args.getOrNull(1)?.toIntOrNull() ?: 48000; val frames = args.getOrNull(2)?.toIntOrNull() ?: 512; val mode = args.getOrNull(3) ?: "loop"
        val err = System.err
        try {
            val core = LoopCore(shellContext(), uid, rate, frames, mode)
            val r = core.open(); err.println("OPEN $r $mode"); err.flush()
            if (r != "ok") { System.exit(2) }
            val out = java.io.FileOutputStream(java.io.FileDescriptor.out)
            try { core.pump(out) { true } } catch (e: Throwable) { err.println("END ${e.message}") } finally { core.close() }
        } catch (e: Throwable) { err.println("ERR ${e.javaClass.simpleName}: ${e.cause?.message ?: e.message}"); err.flush() }
        System.exit(0)
    }
}

