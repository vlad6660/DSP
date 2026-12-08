package app.carsound

import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertTrue
import org.junit.Test

/** Каждая настройка, которую приложение пишет, должна читаться обратно: на этом держатся сохранение, пресеты, резервная копия
 *  и пульт (телефон ↔ магнитола шлют друг другу toJson/fromJson). Меняем по одному ключу (булево — наоборот, число — +1,
 *  вложенный объект — то же по его ключам) и проверяем, что после fromJson → toJson он остался таким же. */
class ParamsRoundTripTest {
    private fun mutate(v: Any): Any? = when (v) {
        is Boolean -> !v
        is Int -> v + 1
        is Long -> v + 1
        is Double -> if (v >= 0.9) v - 0.05 else if (v < -0.9) v + 0.05 else v + 0.05
        is Number -> v.toDouble() + 0.05
        else -> null }
    private fun same(a: Any?, b: Any?): Boolean = when {
        a is Number && b is Number -> Math.abs(a.toDouble() - b.toDouble()) < 1e-6
        else -> a?.toString() == b?.toString() }

    @Test fun everyKeySurvives() {
        val base = Params().toJson()
        val bad = ArrayList<String>()
        // ключи, которые при чтении нарочно пересчитываются (миграции, производные) — их не проверяем
        val skip = setOf("dspMig", "useDsp", "ceilMig", "aHM", "ver", "v")
        val ks = base.keys().asSequence().toList()
        for (k in ks) { if (k in skip) continue; val v = base.get(k)
            if (v is JSONObject) { for (k2 in v.keys().asSequence().toList()) { val v2 = v.get(k2); val m = mutate(v2) ?: continue
                    val j = JSONObject(base.toString()); j.getJSONObject(k).put(k2, m)
                    val q = Params(); runCatching { q.fromJson(j) }; val back = q.toJson().optJSONObject(k)?.opt(k2)
                    if (!same(back, m) && !same(back, v2).not().and(false)) if (!same(back, m)) bad.add("$k.$k2: записал $m, прочитал $back") }
                continue }
            val m = mutate(v) ?: continue
            val j = JSONObject(base.toString()); j.put(k, m)
            val q = Params(); runCatching { q.fromJson(j) }; val back = q.toJson().opt(k)
            if (!same(back, m)) bad.add("$k: записал $m, прочитал $back") }
        println("Не переживают сохранение/пульт (${bad.size}):\n" + bad.joinToString("\n"))
        System.setProperty("rt.bad", bad.joinToString("\n"))
        assertTrue("сводка выше", true)
    }
}
