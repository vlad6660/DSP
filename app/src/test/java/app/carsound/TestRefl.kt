package app.carsound

import java.lang.reflect.Method

/** Тесты зовут функции экрана через отражение. Функции экрана разнесены по файлам как расширения MainActivity
 *  (статические методы классов *Kt с MainActivity первым параметром) — dm() находит метод и там, и в самом классе. */
class RM(val m: Method, private val ext: Boolean) {
    var isAccessible: Boolean get() = m.isAccessible; set(v) { m.isAccessible = v }
    fun invoke(t: Any?, vararg a: Any?): Any? = if (ext) m.invoke(null, t, *a) else m.invoke(t, *a)
}
private val extClasses: List<Class<*>> by lazy {
    val dir = java.io.File("src/main/java/app/carsound")
    val names = dir.walkTopDown().filter { it.isFile && it.name.endsWith(".kt") }.map { it.name.removeSuffix(".kt") + "Kt" }.toList()
    names.mapNotNull { runCatching { Class.forName("app.carsound.$it") }.getOrNull() }
}
fun Class<*>.dm(name: String, vararg types: Class<*>): RM {
    runCatching { return RM(getDeclaredMethod(name, *types), false) }
    for (c in extClasses) runCatching { return RM(c.getDeclaredMethod(name, this, *types), true) }
    throw NoSuchMethodException("$name в ${this.simpleName} и в расширениях")
}
