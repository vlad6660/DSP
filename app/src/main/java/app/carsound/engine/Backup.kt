package app.carsound

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

/**
 * Резервная копия всех настроек в один файл (.json): звук машины и наушников, вид, пресеты, обученные регуляторы магнитолы,
 * свои профили AutoEQ. Нужна при переустановке (например, при смене подписи) и при переносе на другую магнитолу.
 * Скачанные базы (OPRA, наборы комнат) не входят — они качаются заново; свои файлы комнат — входят, если небольшие.
 */
object Backup {
    private const val MAGIC = "DSP-backup"
    // вход YouTube (куки) — только на этом устройстве: в файл настроек не попадает
    private val skipPrefs = setOf("WebViewChromiumPrefs", "Crash", "ytm_auth")
    fun export(c: Context): String {
        val o = JSONObject().put("app", MAGIC).put("v", 1).put("ver", runCatching { c.packageManager.getPackageInfo(c.packageName, 0).versionName }.getOrNull() ?: "")
            .put("time", System.currentTimeMillis())
        val prefs = JSONObject()
        val dir = File(c.applicationInfo.dataDir, "shared_prefs")
        for (f in dir.listFiles()?.filter { it.name.endsWith(".xml") } ?: emptyList()) {
            val name = f.name.removeSuffix(".xml"); if (name in skipPrefs || name.startsWith("com.google") || name.startsWith("androidx")) continue
            val m = JSONObject()
            for ((k, v) in c.getSharedPreferences(name, 0).all) when (v) {
                is String -> m.put(k, JSONObject().put("t", "s").put("v", v)); is Boolean -> m.put(k, JSONObject().put("t", "b").put("v", v))
                is Int -> m.put(k, JSONObject().put("t", "i").put("v", v)); is Long -> m.put(k, JSONObject().put("t", "l").put("v", v))
                is Float -> m.put(k, JSONObject().put("t", "f").put("v", v.toDouble())); is Set<*> -> m.put(k, JSONObject().put("t", "ss").put("v", JSONArray(v.map { it.toString() }))) }
            prefs.put(name, m)
        }
        o.put("prefs", prefs)
        val files = JSONObject()
        File(c.filesDir, "autoeq_user.txt").takeIf { it.exists() && it.length() < 2_000_000 }?.let { files.put("autoeq_user.txt", it.readText()) }
        // свои комнаты (до 8 МБ вместе) — base64
        val user = File(RoomLib.dir(c), "user"); var total = 0L; val rooms = JSONObject()
        user.listFiles()?.sortedBy { it.length() }?.forEach { f -> if (total + f.length() < 8_000_000) { total += f.length(); rooms.put(f.name, android.util.Base64.encodeToString(f.readBytes(), android.util.Base64.NO_WRAP)) } }
        files.put("rooms_user", rooms)
        o.put("files", files)
        return o.toString()
    }
    /** Проверить файл: null — подходит, иначе — что не так. */
    fun check(txt: String): String? = runCatching { val o = JSONObject(txt); if (o.optString("app") != MAGIC) L.t("Это не резервная копия DSP") else if (!o.has("prefs")) L.t("В файле нет настроек") else null }.getOrElse { L.t("Файл повреждён") }
    /** Восстановить: настройки заменяются целиком. Возвращает число восстановленных групп. */
    fun import(c: Context, txt: String): Int {
        val o = JSONObject(txt); val prefs = o.getJSONObject("prefs"); var n = 0
        for (name in prefs.keys()) { if (name in skipPrefs) continue
            val m = prefs.getJSONObject(name); val e = c.getSharedPreferences(name, 0).edit().clear()
            for (k in m.keys()) { val it = m.getJSONObject(k)
                when (it.optString("t")) { "s" -> e.putString(k, it.optString("v")); "b" -> e.putBoolean(k, it.optBoolean("v")); "i" -> e.putInt(k, it.optInt("v")); "l" -> e.putLong(k, it.optLong("v"))
                    "f" -> e.putFloat(k, it.optDouble("v", 0.0).toFloat()); "ss" -> e.putStringSet(k, it.optJSONArray("v")?.let { a -> (0 until a.length()).map { a.optString(it) }.toSet() } ?: emptySet()) } }
            e.commit(); n++ }
        o.optJSONObject("files")?.let { f ->
            f.optString("autoeq_user.txt").takeIf { it.isNotEmpty() }?.let { File(c.filesDir, "autoeq_user.txt").writeText(it) }
            f.optJSONObject("rooms_user")?.let { r -> val d = File(RoomLib.dir(c), "user").apply { mkdirs() }; for (k in r.keys()) runCatching { File(d, k.replace('/', '_')).writeBytes(android.util.Base64.decode(r.getString(k), 0)) } } }
        // звук — сразу в работающий движок (тот же объект: ссылки на него остаются верными)
        runCatching { Params.load(c).let { q -> Engine.p.fromJson(q.toJson()) } }
        RoomLib.rescan(c)
        return n
    }
}
