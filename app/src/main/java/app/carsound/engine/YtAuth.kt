package app.carsound

/**
 * Вход в YouTube Music: пароль вводится на странице самого Google (во встроенном окне), приложение получает только куки music.youtube.com.
 * Куки лежат в настройках приложения на этом устройстве: не уходят в резервную копию, пульт и на сайт; «Выйти» стирает их.
 * Запросы с куками подписываются, как в браузере (SAPISIDHASH).
 */
object YtAuth {
    @Volatile var cookie = ""; private set
    @Volatile var name = ""; @Volatile var photo = ""
    val on get() = sapisid() != null
    private const val PREF = "ytm_auth"
    fun load(c: android.content.Context) { val p = c.getSharedPreferences(PREF, 0); cookie = p.getString("c", "") ?: ""; name = p.getString("n", "") ?: ""; photo = p.getString("ph", "") ?: "" }
    fun save(c: android.content.Context, ck: String) { cookie = ck; c.getSharedPreferences(PREF, 0).edit().putString("c", ck).apply() }
    fun saveName(c: android.content.Context, n: String, ph: String) { name = n; photo = ph; c.getSharedPreferences(PREF, 0).edit().putString("n", n).putString("ph", ph).apply() }
    fun clear(c: android.content.Context) { cookie = ""; name = ""; photo = ""; c.getSharedPreferences(PREF, 0).edit().clear().apply() }
    @Volatile var dirty = false
    /** Обновлённые куки из ответа (Set-Cookie) — в общую строку. */
    fun merge(set: List<String>) { if (cookie.isEmpty()) return
        val m = LinkedHashMap<String, String>(); cookie.split(';').map { it.trim() }.filter { it.contains('=') }.forEach { m[it.substringBefore('=')] = it.substringAfter('=') }
        var ch = false
        for (h in set) { val kv = h.substringBefore(';').trim(); if (!kv.contains('=')) continue; val k = kv.substringBefore('='); val v = kv.substringAfter('=')
            if (h.contains("Max-Age=0", true) || v.isEmpty() || v == "EXPIRED") continue   // выход/стирание — не принимаем: только «Выйти» в приложении
            if (m[k] != v && m.containsKey(k)) { m[k] = v; ch = true } }
        if (ch) { cookie = m.entries.joinToString("; ") { "${it.key}=${it.value}" }; dirty = true } }
    fun persist(c: android.content.Context) { if (dirty) { dirty = false; c.getSharedPreferences(PREF, 0).edit().putString("c", cookie).apply() } }
    /** Для тестов. */
    fun set(ck: String) { cookie = ck }

    fun value(k: String): String? = cookie.split(';').map { it.trim() }.firstOrNull { it.startsWith("$k=") }?.substringAfter('=')?.takeIf { it.isNotEmpty() }
    fun sapisid(): String? = value("SAPISID") ?: value("__Secure-3PAPISID")
    fun hash(ts: Long, sid: String, origin: String): String {
        val d = java.security.MessageDigest.getInstance("SHA-1").digest("$ts $sid $origin".toByteArray())
        return d.joinToString("") { "%02x".format(it) }
    }
    /** Заголовки запроса с входом (как у music.youtube.com в браузере). */
    fun headers(origin: String): List<Pair<String, String>> {
        val sid = sapisid() ?: return emptyList(); val ts = System.currentTimeMillis() / 1000
        return listOf("Cookie" to cookie, "Authorization" to "SAPISIDHASH ${ts}_${hash(ts, sid, origin)}", "X-Goog-AuthUser" to "0", "X-Origin" to origin)
    }
    /** Куки из окна входа годятся: есть подпись SAPISID. */
    fun good(ck: String?) = ck != null && (ck.contains("SAPISID=") || ck.contains("__Secure-3PAPISID="))
}
