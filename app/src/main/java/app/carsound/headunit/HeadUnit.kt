package app.carsound

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.ServiceConnection
import android.os.Binder
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.Parcel
import java.io.File

/**
 * Железо магнитолы: платформа, прошивка, звуковой чип — и подключение к её встроенному DSP.
 * Сейчас умеет FYT (служба com.syu.ms: модуль SOUND по протоколу IRemoteToolkit/IRemoteModule, как в открытых проектах
 * Dashphonic, FYTCanbusMonitor, ram-phoenix-hu). Остальные платформы (Topway TS, Microntek MTCD/E) — определяются и показываются в отчёте.
 */
object HeadUnit {
    // ---------- отчёт о железе ----------
    private fun prop(k: String): String = runCatching {
        Class.forName("android.os.SystemProperties").getMethod("get", String::class.java).invoke(null, k) as String
    }.getOrDefault("")
    private fun read(path: String, max: Int = 4000): String = runCatching { File(path).readText().take(max).trim() }.getOrDefault("")
    private fun hasClass(n: String) = runCatching { Class.forName(n); true }.getOrDefault(false)
    private fun installed(c: Context, p: String) = runCatching { c.packageManager.getPackageInfo(p, 0); true }.getOrDefault(false)

    /** Платформа прошивки по признакам. Список пакетов читается один раз за запуск. */
    @Volatile private var pkPrefix: List<String>? = null
    private fun anyPrefix(c: Context, vararg pre: String): Boolean { val l = pkPrefix ?: runCatching { c.packageManager.getInstalledPackages(0).map { it.packageName } }.getOrDefault(emptyList()).also { pkPrefix = it }
        return l.any { n -> pre.any { n.startsWith(it) } } }
    private fun brand(vararg w: String) = listOf(Build.MANUFACTURER, Build.BRAND, Build.MODEL).any { b -> w.any { (b ?: "").contains(it, true) } }
    fun platform(c: Context): String = when {
        installed(c, "com.syu.ms") -> "FYT (com.syu.ms)"
        hasClass("android.tw.john.TWUtil") || installed(c, "com.tw.service") -> "Topway TS (TWUtil)"
        installed(c, "android.microntek.service") || installed(c, "com.microntek.controlsettings") -> "Microntek MTCD/MTCE"
        installed(c, "com.hct.service") || installed(c, "com.hct.carsettings") -> "HCT"
        runCatching { Ak7604.present(c) || Ak7604.family(c) }.getOrDefault(false) -> "MTK (служба car, DSP AKM)"
        brand("teyes") || anyPrefix(c, "com.teyes.") -> "Teyes"
        anyPrefix(c, "com.hzbhd.") -> "Hzbhd (MTK)"
        anyPrefix(c, "com.wits.") -> "Wits / KSW"
        anyPrefix(c, "com.szchoiceway.") -> "Choiceway"
        anyPrefix(c, "com.roadrover.") -> "Roadrover"
        anyPrefix(c, "com.zhonghong.") -> "Zhonghong"
        brand("atoto") || anyPrefix(c, "com.atoto.") -> "ATOTO"
        anyPrefix(c, "com.nwd.") -> "NWD"
        anyPrefix(c, "com.softwinner.", "com.allwinnertech.") -> "Allwinner"
        anyPrefix(c, "com.autochips.") -> "Autochips"
        runCatching { c.packageManager.hasSystemFeature(android.content.pm.PackageManager.FEATURE_AUTOMOTIVE) }.getOrDefault(false) -> "Android Automotive"
        else -> "неизвестная"
    }

    fun report(c: Context): String {
        val sb = StringBuilder()
        fun l(k: String, v: String) { if (v.isNotBlank()) sb.append(k).append(": ").append(v).append('\n') }
        l("Устройство", "${Build.MANUFACTURER} ${Build.MODEL} (${Build.DEVICE})")
        l("Android", "${Build.VERSION.RELEASE} (SDK ${Build.VERSION.SDK_INT})")
        l("Платформа", prop("ro.board.platform").ifBlank { Build.BOARD })
        l("Железо", Build.HARDWARE)
        l("Прошивка", platform(c))
        // свойства, по которым видно производителя платы и MCU
        val keys = listOf("ro.build.display.id", "ro.product.board", "ro.fyt.uiid", "ro.lsec.app.version", "persist.lsec.mcu.version", "persist.fyt.mcu", "ro.build.fytmanufacturer",
            "sys.lsec.mcu.version", "persist.sys.mcu_version", "ro.mcu.version", "ro.product.customize", "ro.tw.version", "persist.tw.mcu", "ro.mtc.version")
        for (k in keys) l(k, prop(k))
        // звуковые карты и чипы на шине I²C (DSP/усилитель обычно видно по имени драйвера)
        l("Звуковые карты", read("/proc/asound/cards").lines().filter { it.isNotBlank() }.joinToString(" | ").take(400))
        val i2c = runCatching { File("/sys/bus/i2c/devices").listFiles()?.mapNotNull { d -> read("${d.path}/name").takeIf { it.isNotBlank() }?.let { "${d.name}=$it" } } }.getOrNull().orEmpty()
        l("I²C", i2c.joinToString(", ").take(600).ifBlank { "нет доступа" })
        val pk = runCatching { c.packageManager.getInstalledPackages(0).map { it.packageName } }.getOrDefault(emptyList())
            .filter { n -> listOf("syu", "fyt", "lsec", "dsp", "eq", "sound", "audio", "microntek", "hct", ".tw.", "topway", "teyes").any { n.contains(it, true) } }
        l("Звуковые/системные пакеты", pk.sorted().joinToString(", ").take(700))
        // DSP FYT: модуль SOUND и что он прислал
        val f = Fyt.state
        l("DSP FYT", f.status)
        if (f.values.isNotEmpty()) l("SOUND (коды → значения)", f.values.toSortedMap().entries.joinToString("; ") { (k, v) -> "${Fyt.uName(k)}=${v.joinToString(",")}" })
        if (f.ok) l("Каналы чипа FYT", FytDsp.describe())
        return sb.toString().trim()
    }

    // ---------- FYT: com.syu.ms / app.ToolkitService ----------
    object Fyt {
        private const val TK = "com.syu.ipc.IRemoteToolkit"; private const val RM = "com.syu.ipc.IRemoteModule"; private const val CB = "com.syu.ipc.IModuleCallback"
        const val SOUND = 4
        // команды (C_) и обновления (U_) модуля SOUND — из открытых описаний протокола
        const val C_EQ_POINT = 1; const val C_EQ_MODE = 2; const val C_BAL_FADE = 3; const val C_FIELD_MODE = 4; const val C_LOUD = 5; const val C_SB = 6; const val C_AMP = 7
        const val U_MODULE_ID = 1; const val U_VOL = 2; const val U_MUTE = 3; const val U_BAL_FADE = 8; const val U_EQ_POINT = 9; const val U_EQ_MODE = 10; const val U_LOUD = 11; const val U_SB = 12; const val U_AMP = 13
        private val U_NAMES = mapOf(1 to "чип", 2 to "громкость", 3 to "без звука", 8 to "баланс/фейдер", 9 to "EQ", 10 to "EQ-режим", 11 to "тонкомпенсация", 12 to "саб", 13 to "усилитель")
        fun uName(k: Int) = U_NAMES[k] ?: "U$k"
        private val WATCH = intArrayOf(U_MODULE_ID, U_MUTE, U_BAL_FADE, U_EQ_POINT, U_EQ_MODE, U_LOUD, U_SB, U_AMP)

        class State { @Volatile var status = "не проверялось"; val values = java.util.concurrent.ConcurrentHashMap<Int, IntArray>(); @Volatile var ok = false
            val eq = java.util.concurrent.ConcurrentHashMap<Int, Int>()   // точка EQ → значение (если приходит парами)
        }
        val state = State()
        private var module: IBinder? = null; private var conn: ServiceConnection? = null
        private val h = Handler(Looper.getMainLooper())
        /** Заводские значения на момент подключения — их возвращаем при выключении/закрытии. */
        @Volatile var stock: Map<Int, IntArray> = emptyMap(); private set
        @Volatile var active = false; private set
        var onChange: (() -> Unit)? = null

        private val callback = object : Binder() {
            override fun onTransact(code: Int, data: Parcel, reply: Parcel?, flags: Int): Boolean {
                if (code == 1) {
                    runCatching {
                        data.enforceInterface(CB)
                        val c = data.readInt(); val ints = data.createIntArray() ?: IntArray(0); data.createFloatArray(); data.createStringArray()
                        state.values[c] = ints
                        if (c == U_EQ_POINT && ints.size >= 2) state.eq[ints[0]] = ints[1]
                        FytDsp.onUpdate(c, ints)   // задержки/уровни каналов чипа (эксперимент) — свои значения по каналам
                        state.ok = true; state.status = "подключено — модуль SOUND отвечает"
                        h.post { onChange?.invoke() }
                    }
                    return true
                }
                if (code == INTERFACE_TRANSACTION) { reply?.writeString(CB); return true }
                return super.onTransact(code, data, reply, flags)
            }
        }

        private fun getModule(tk: IBinder, m: Int): IBinder? {
            val d = Parcel.obtain(); val r = Parcel.obtain()
            return try { d.writeInterfaceToken(TK); d.writeInt(m); tk.transact(1, d, r, 0); r.readException(); r.readStrongBinder() } catch (e: Throwable) { null } finally { d.recycle(); r.recycle() }
        }
        private fun register(m: IBinder, code: Int) {
            val d = Parcel.obtain(); val r = Parcel.obtain()
            try { d.writeInterfaceToken(RM); d.writeStrongBinder(callback); d.writeInt(code); d.writeInt(1); m.transact(3, d, r, 0); runCatching { r.readException() } } catch (_: Throwable) { } finally { d.recycle(); r.recycle() }
        }
        private fun unregister(m: IBinder, code: Int) {
            val d = Parcel.obtain(); val r = Parcel.obtain()
            try { d.writeInterfaceToken(RM); d.writeStrongBinder(callback); d.writeInt(code); m.transact(4, d, r, 0) } catch (_: Throwable) { } finally { d.recycle(); r.recycle() }
        }
        /** Команда модулю SOUND (oneway). */
        fun cmd(code: Int, vararg ints: Int): Boolean {
            val m = module ?: return false
            val d = Parcel.obtain()
            return try { d.writeInterfaceToken(RM); d.writeInt(code); d.writeIntArray(ints); d.writeFloatArray(null); d.writeStringArray(null); m.transact(1, d, null, IBinder.FLAG_ONEWAY); true } catch (e: Throwable) { false } finally { d.recycle() }
        }

        /** Подключиться (без изменений в DSP — только чтение). */
        fun connect(c: Context) {
            if (conn != null) return
            if (runCatching { c.packageManager.getPackageInfo("com.syu.ms", 0) }.isFailure) { state.status = "нет службы com.syu.ms (не FYT)"; return }
            state.status = "подключаюсь…"
            val sc = object : ServiceConnection {
                override fun onServiceConnected(n: ComponentName?, b: IBinder?) {
                    Thread {
                        val m = b?.let { getModule(it, SOUND) }
                        if (m == null) { state.status = "служба есть, модуль SOUND не выдан"; h.post { onChange?.invoke() }; return@Thread }
                        module = m; for (u in WATCH) register(m, u)
                        // только чтение: драйвер чипа, задержки и уровни каналов — для «задержек чипом» (FytDsp) и отчёта
                        FytDsp.subscribing(); for (u in FytDsp.WATCH) if (u !in WATCH) register(m, u)
                        h.postDelayed({ if (!state.ok) { state.status = "модуль SOUND молчит"; onChange?.invoke() } else if (stock.isEmpty() && !Guard.recover()) { stock = state.values.mapValues { it.value.clone() }; snapshotEq(); onChange?.invoke() }
                            // включал «Использовать DSP магнитолы» — при каждом запуске включается сам (калибровка этой магнитолы уже в памяти — без паузы звука)
                            if (state.ok && !active && canUse() && c.getSharedPreferences("hudsp", 0).getBoolean("want", false)) { use(true); calibrate(c) { Thread { flat() }.start(); onChange?.invoke() } }
                            // задержки чипом включены — служба подключилась: пересчитать, где что делается, и сверить/дослать в чип
                            if (FytDsp.wanted(c)) runCatching { Engine.chipSync() } }, 2500)
                    }.start()
                }
                // служба com.syu.ms перезапустилась: Android подключит снова сам (onServiceConnected — подписка заново)
                override fun onServiceDisconnected(n: ComponentName?) { module = null; state.ok = false; state.status = "служба отключилась" }
            }
            val ok = runCatching { c.applicationContext.bindService(Intent().setClassName("com.syu.ms", "app.ToolkitService"), sc, Context.BIND_AUTO_CREATE) }.getOrDefault(false)
                || runCatching { c.applicationContext.bindService(Intent("com.syu.ms.toolkit").setPackage("com.syu.ms"), sc, Context.BIND_AUTO_CREATE) }.getOrDefault(false)
            if (ok) conn = sc else state.status = "привязка к com.syu.ms не удалась"
        }
        fun disconnect(c: Context) { module?.let { m -> for (u in WATCH) unregister(m, u) }; conn?.let { runCatching { c.applicationContext.unbindService(it) } }; conn = null; module = null }

        // ---------- автокалибровка: формат команд и диапазоны — сама, без скринов ----------
        /** Одна настройка DSP магнитолы. fmt: 0 — [индекс, значение], 1 — [значение], 2 — [бал, фейд] целиком. */
        class Ctl(val key: String, val title: String, val c: Int, val u: Int, val idx: Int, val point: Int = -1) {
            @Volatile var ok = false; var fmt = 0; var min = 0; var max = 0
            fun cur(): Int? = if (point >= 0) state.eq[point] else state.values[u]?.getOrNull(maxOf(0, idx))
            fun args(v: Int): IntArray = when { point >= 0 -> intArrayOf(point, v); fmt == 1 -> intArrayOf(v)
                fmt == 2 -> { val a = state.values[u] ?: intArrayOf(0, 0); intArrayOf(if (idx == 0) v else a.getOrElse(0) { 0 }, if (idx == 1) v else a.getOrElse(1) { 0 }) }
                else -> intArrayOf(idx, v) }
        }
        val ctls = ArrayList<Ctl>()
        @Volatile var calibrating = false; @Volatile var calibrated = false
        private fun waitVal(ctl: Ctl, want: Int, ms: Long = 450): Int? { val t0 = System.currentTimeMillis(); while (System.currentTimeMillis() - t0 < ms) { if (ctl.cur() == want) return want; Thread.sleep(30) }; return ctl.cur() }

        /** Калибровка (≈ 5–8 с, звук магнитолы на это время выключен). Результат запоминается для этой магнитолы. */
        fun calibrate(c: Context, done: () -> Unit) { if (Remote.isClient()) return
            if (calibrating || !state.ok) return
            val pr = c.getSharedPreferences("hudsp", 0); val fp = Build.FINGERPRINT
            ctls.clear()
            ctls += Ctl("bal", "Баланс Л ↔ П", C_BAL_FADE, U_BAL_FADE, 0); ctls += Ctl("fade", "Фейдер зад ↔ перед", C_BAL_FADE, U_BAL_FADE, 1)
            ctls += Ctl("loud", "Тонкомпенсация", C_LOUD, U_LOUD, -1); ctls += Ctl("sub", "Саб", C_SB, U_SB, -1)
            for (p in state.eq.keys.sorted()) ctls += Ctl("eq$p", "EQ точка ${p + 1}", C_EQ_POINT, U_EQ_POINT, -1, p)
            // уже калибровали эту магнитолу (та же прошивка) — берём из памяти
            if (pr.getString("fp", "") == fp) {
                for (x in ctls) { x.ok = pr.getBoolean(x.key + ".ok", false); x.fmt = pr.getInt(x.key + ".fmt", 0); x.min = pr.getInt(x.key + ".min", 0); x.max = pr.getInt(x.key + ".max", 0) }
                calibrated = true; h.post(done); return
            }
            calibrating = true; state.status = "калибрую DSP магнитолы…"; h.post { onChange?.invoke() }
            Thread {
                val muted = run { cmd(0, -3); Thread.sleep(350); state.values[U_MUTE]?.getOrNull(0) == 1 }
                for (x in ctls) {
                    val s = x.cur() ?: continue
                    // формат: пробуем шаг +1 (или −1 у края), смотрим ответ, возвращаем
                    val fmts = if (x.point >= 0) listOf(0) else if (x.idx >= 0) listOf(0, 2) else listOf(1, 0)
                    for (f in fmts) {
                        x.fmt = f
                        for (d in intArrayOf(1, -1)) { cmd(x.c, *x.args(s + d)); if (waitVal(x, s + d) == s + d) { x.ok = true; break } }
                        if (x.ok) break
                    }
                    if (!x.ok) { cmd(x.c, *x.args(s)); continue }
                    // диапазон: просим заведомо больше/меньше — прошивка ставит край (или игнорирует — тогда шагаем)
                    fun edge(dir: Int): Int {
                        cmd(x.c, *x.args(s + dir * 100)); Thread.sleep(if (muted) 400 else 250)
                        val v = x.cur() ?: s
                        if (v != s && v != s + dir * 100) return v
                        var last = s; var step = 4
                        while (step >= 1) { val t = last + dir * step; cmd(x.c, *x.args(t)); if (waitVal(x, t, 300) == t) last = t else step /= 2; if (kotlin.math.abs(last - s) > 64) break }
                        return last
                    }
                    if (muted) { x.max = edge(1); x.min = edge(-1) } else { x.max = s + 3; x.min = s - 3 }
                    if (x.min > x.max) { val t = x.min; x.min = x.max; x.max = t }
                    cmd(x.c, *x.args(s)); waitVal(x, s, 300)
                }
                if (muted) cmd(0, -4)
                val e = pr.edit().putString("fp", fp)
                for (x in ctls) e.putBoolean(x.key + ".ok", x.ok).putInt(x.key + ".fmt", x.fmt).putInt(x.key + ".min", x.min).putInt(x.key + ".max", x.max)
                e.apply()
                calibrating = false; calibrated = true
                state.status = "подключено, управляется: " + ctls.filter { it.ok }.joinToString(", ") { it.title }.ifEmpty { "ничего (магнитола не принимает команды)" }
                h.post { done(); onChange?.invoke() }
            }.start()
        }
        /** Поставить значение настройки и проверить ответ магнитолы. */
        fun set(x: Ctl, v: Int, done: (Boolean) -> Unit) { if (Remote.isClient()) { done(false); return }
            if (!active || !x.ok) { done(false); return }
            val t = v.coerceIn(x.min, x.max); cmd(x.c, *x.args(t))
            h.postDelayed({ done(x.cur() == t) }, 500)
        }
        /** «Магнитола ровная»: баланс/фейдер по центру, EQ в ноль, тонкомпенсация выкл — всё делает приложение, двойной обработки нет. */
        fun flat() { if (Remote.isClient()) return
            if (!active) return
            for (x in ctls) if (x.ok) {
                val v = when (x.key) { "loud" -> x.min; "sub" -> x.cur() ?: continue; else -> (x.min + x.max + 1) / 2 }
                cmd(x.c, *x.args(v)); Thread.sleep(40)
            }
        }
        // ---------- управление: только после чтения заводских, с проверкой ответа ----------
        fun canUse() = if (Remote.isClient()) Dev.ho("fyt").optBoolean("use") else state.ok && stock.isNotEmpty() && (!calibrated || ctls.any { it.ok })
        fun use(on: Boolean) { if (Remote.isClient()) return; Guard.onUse(on); if (on && !canUse()) return; if (!on && active) restore(); active = on }
        /** Записать значение и проверить, что магнитола его приняла (ответ U_ должен измениться). */
        fun setAndVerify(cmdCode: Int, uCode: Int, args: IntArray, expect: (IntArray) -> Boolean, done: (Boolean) -> Unit) {
            if (!active) { done(false); return }
            cmd(cmdCode, *args)
            h.postDelayed({ done(state.values[uCode]?.let(expect) == true) }, 600)
        }
        fun balFade(which: Int, v: Int, done: (Boolean) -> Unit) = setAndVerify(C_BAL_FADE, U_BAL_FADE, intArrayOf(which, v), { it.getOrNull(which) == v }, done)
        fun eqPoint(point: Int, v: Int, done: (Boolean) -> Unit) = setAndVerify(C_EQ_POINT, U_EQ_POINT, intArrayOf(point, v), { state.eq[point] == v }, done)
        fun loud(v: Int, done: (Boolean) -> Unit) = setAndVerify(C_LOUD, U_LOUD, intArrayOf(v), { it.getOrNull(0) == v }, done)
        fun sub(v: Int, done: (Boolean) -> Unit) = setAndVerify(C_SB, U_SB, intArrayOf(v), { it.getOrNull(0) == v }, done)

        /** Вернуть всё, что было при подключении (заводские настройки). */
        fun restore() { if (Remote.isClient()) return
            val s = stock; if (s.isEmpty() || module == null) return
            s[U_BAL_FADE]?.let { a -> if (a.size >= 2) { cmd(C_BAL_FADE, 0, a[0]); cmd(C_BAL_FADE, 1, a[1]) } }
            s[U_LOUD]?.getOrNull(0)?.let { cmd(C_LOUD, it) }
            s[U_SB]?.getOrNull(0)?.let { cmd(C_SB, it) }
            s[U_EQ_MODE]?.getOrNull(0)?.let { cmd(C_EQ_MODE, it) }
            stockEq.forEach { (p, v) -> cmd(C_EQ_POINT, p, v) }

        }
        private val stockEq: Map<Int, Int> get() = stockEqSnap
        @Volatile private var stockEqSnap: Map<Int, Int> = emptyMap()
        fun snapshotEq() { if (stockEqSnap.isEmpty()) stockEqSnap = HashMap(state.eq) }

    }
}
