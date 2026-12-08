package app.carsound

import android.content.Context

/**
 * Видит ли приложение громкость, которую ставят кнопками или крутилкой (громкость музыки Android, STREAM_MUSIC).
 * На магнитолах с чипом AK7604 крутилка меняет и деление Android (0…40), а сам звук убавляет чип после приложения — дБ берутся
 * из таблицы громкости чипа. Бывают магнитолы, где крутилка крутит только чип, а деление Android стоит на месте: тогда приложение
 * громкость не видит, и всё, что от неё зависит (тонкомпенсация, «Динамика от громкости»), работать не может.
 * Поэтому «видит» — только после того, как деление хоть раз поменялось у нас на глазах (запоминается).
 */
object VolWatch {
    @Volatile var idx = -1; @Volatile var max = 0
    /** Когда деление последний раз менялось (мс, elapsedRealtime); 0 — в этом запуске не менялось. */
    @Volatile var changedAt = 0L
    /** Деление хоть раз поменялось на этом устройстве (запоминается). */
    @Volatile var seen = false
    private var loaded = false
    fun load(c: Context) { if (loaded) return; loaded = true; seen = c.getSharedPreferences("ui", 0).getBoolean("volSeen", false) }
    /** Раз в 0,4 с из главного потока: текущее деление и максимум. */
    fun poll(c: Context, i: Int, m: Int) {
        load(c)
        if (idx >= 0 && i != idx) { changedAt = android.os.SystemClock.elapsedRealtime()
            if (!seen) { seen = true; runCatching { c.getSharedPreferences("ui", 0).edit().putBoolean("volSeen", true).apply() }; Engine.note("Громкость видна приложению: деление $idx → $i из $m") } }
        idx = i; max = m }
}

/**
 * «Динамика от громкости» (выключатель в настройках). Громкость — та, что ставят кнопками или крутилкой ([VolWatch]).
 *  • Громче порога, где усилитель магнитолы начинает хрипеть, — потолок звука опускается на столько же дБ, на сколько громкость выше
 *    порога: пики в усилитель не растут, а звук становится плотнее (громкие места чуть громче, хрипа нет). Без выключателя — прежний
 *    «Запас под усилитель»: до −3,5 дБ только у самого верха.
 *  • Тише −24 дБ — плотнее: вход лимитера чуть выше (до +3 дБ к −40 дБ), тихие места не тонут в шуме дороги.
 */
object VolDyn {
    /** Насколько опустить потолок, дБ (0…9): громкость v выше порога amp (оба — дБ громкости). Запас 1 дБ уже на самом пороге. */
    fun cut(v: Double, amp: Double): Double = if (v.isNaN()) 0.0 else (v - amp + 1.0).coerceIn(0.0, 9.0)
    /** Плотность на тихой: подъём входа лимитера, дБ (0…3). */
    fun dense(v: Double): Double = if (v.isNaN()) 0.0 else ((-24.0 - v) / 16.0 * 3.0).coerceIn(0.0, 3.0)
}

/**
 * Сбои вывода (буфер звука опустел — процессор не успел): каждый слышен щелчком или треском. [Smooth] их чинит (пишет
 * короткую тишину, чтобы снова был запас) и считает; здесь — сколько было за последнюю минуту, для шапки, «Проверки» и пульта.
 * Раньше счёт нигде не показывался: треск от нехватки процессора нельзя было отличить от перегруза.
 */
object Xrun {
    private val times = ArrayDeque<Long>(); private var last = 0
    val total: Int get() = Smooth.getFixes()
    fun perMin(): Int { val f = Smooth.getFixes(); val now = android.os.SystemClock.elapsedRealtime()
        synchronized(times) { if (f > last) { repeat((f - last).coerceAtMost(100)) { times.addLast(now) }; last = f }
            while (times.isNotEmpty() && now - times.first() > 60_000) times.removeFirst(); return times.size } }
}
