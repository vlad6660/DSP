package app.carsound

import org.junit.Test
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/** Плеер: сортировка (А→Я по алфавиту языка, дата добавления, исполнитель), ⏭ по порядку, случайно — каждый трек по разу,
 *  без повтора после последнего — стоп, тест-сигналы не попадают в очередь музыки. */
@RunWith(RobolectricTestRunner::class)
class PlayerOrderTest {
    private fun u(i: Int) = android.net.Uri.parse("content://media/external/audio/media/$i")
    private fun lib() = listOf(
        Track(u(1), "Кукла колдуна", null, "Король и Шут", 200_000, "", 300, "korol-kukla.mp3"),
        Track(u(2), "Numb", null, "Linkin Park", 185_000, "", 100, "lp-numb.mp3"),
        Track(u(3), "Ангел", null, "Ария", 250_000, "", 500, "aria.mp3"),
        Track(u(4), "Яблоко", null, "", 120_000, "", 200, "z.mp3"),
        Track(u(5), "Believer", null, "Imagine Dragons", 204_000, "", 400, "id.mp3"))
    private fun titles(p: Player) = p.order.map { p.queue[it].title }
    private fun pick(p: Player, manual: Boolean): Int { val m = Player::class.java.getDeclaredMethod("pickNext", Boolean::class.javaPrimitiveType); m.isAccessible = true; return m.invoke(p, manual) as Int }

    @Test fun sortAndNext() {
        val app = org.robolectric.RuntimeEnvironment.getApplication(); Engine.app = app
        app.getSharedPreferences("player", 0).edit().clear().commit()
        val p = Player(app); p.queue.addAll(lib()); p.resort()   // Uri в заменителе Android пустой — очередь напрямую
        assertEquals("тест-сигналы не в очереди музыки", 5, p.order.size)
        p.setSort("title", true); val az = titles(p); println("А→Я: $az")
        assertTrue("кириллица по алфавиту: Ангел < Кукла < Яблоко", az.indexOf("Ангел") < az.indexOf("Кукла колдуна") && az.indexOf("Кукла колдуна") < az.indexOf("Яблоко"))
        assertTrue("латиница по алфавиту: Believer < Numb", az.indexOf("Believer") < az.indexOf("Numb"))
        assertTrue("русский интерфейс: сначала кириллица (А–Я), потом латиница (A–Z)", az.indexOf("Яблоко") < az.indexOf("Believer"))
        p.setSort("title", false); assertEquals("Я→А — обратный порядок", az.reversed(), titles(p))
        p.setSort("added", false); assertEquals("сначала новые", listOf("Ангел", "Believer", "Кукла колдуна", "Яблоко", "Numb"), titles(p))
        p.setSort("added", true); assertEquals("сначала старые", listOf("Numb", "Яблоко", "Кукла колдуна", "Believer", "Ангел"), titles(p))
        p.setSort("artist", true); println("исполнитель А→Я: ${p.order.map { p.queue[it].artist }}")
        assertEquals("без исполнителя — в конце", "", p.queue[p.order.last()].artist)
        // ⏭ с тест-сигнала — первый трек; по порядку; после последнего: повтор всех — первый, без повтора — стоп
        p.setSort("title", true); p.index = 0
        assertEquals(p.order[0], pick(p, true))
        p.index = p.order[1]; assertEquals(p.order[2], pick(p, false))
        p.index = p.order.last()
        if (p.repeat != 1) while (p.repeat != 1) p.cycleRepeat()
        assertEquals("повтор всех: после последнего — первый", p.order[0], pick(p, false))
        p.cycleRepeat(); p.cycleRepeat(); assertEquals(0, p.repeat)
        assertEquals("без повтора: после последнего — стоп (не розовый шум)", -1, pick(p, false))
        assertEquals("⏭ вручную на последнем — первый", p.order[0], pick(p, true))
    }

    @Test fun shuffleEachOnce() {
        val app = org.robolectric.RuntimeEnvironment.getApplication(); Engine.app = app
        app.getSharedPreferences("player", 0).edit().clear().commit()
        val p = Player(app); p.queue.addAll(lib()); p.resort(); p.setShuffle(true); while (p.repeat != 0) p.cycleRepeat()   // Uri в заменителе Android пустой — очередь напрямую
        p.index = p.order[2]
        val f = Player::class.java.getDeclaredMethod("reshuffle", Int::class.javaPrimitiveType, Int::class.javaPrimitiveType); f.isAccessible = true; f.invoke(p, p.index, -1)
        val seen = mutableListOf(p.index)
        while (true) { val i = pick(p, false); if (i < 0) break; seen.add(i); p.index = i; if (seen.size > 20) break }
        println("случайно: ${seen.map { p.queue[it].title }}")
        assertEquals("каждый трек по разу", 5, seen.size); assertEquals(5, seen.toSet().size)
        // повтор всех: новый круг, тоже без повторов внутри
        p.cycleRepeat(); val round = (0 until 5).map { val i = pick(p, false); p.index = i; i }
        assertEquals("второй круг — все 5", 5, round.toSet().size)
    }

    @Test fun prevRestartAndSleep() {
        val app = org.robolectric.RuntimeEnvironment.getApplication(); Engine.app = app
        app.getSharedPreferences("player", 0).edit().clear().commit()
        val p = Player(app); p.queue.addAll(lib()); p.resort(); p.setSort("title", true)
        // ⏮ на паузе после 3 с — тот же трек с начала (не предыдущий)
        p.index = p.order[2]; p.posMs = 65_000
        p.prev()
        assertEquals("⏮ после 3 с — тот же трек", p.order[2], p.index); assertEquals("⏮ после 3 с — с начала", 0L, p.posMs)
        val ra = Player::class.java.getDeclaredField("resumeAt").apply { isAccessible = true }
        assertEquals("продолжить — с начала, не с 1:05", -1L, ra.getLong(p))
        // таймер сна: после трека / через 30 мин / выключить
        p.sleep(-1); assertTrue("после этого трека", p.sleepEnd); assertEquals(0L, p.sleepAt)
        p.sleep(30); assertTrue("через 30 мин", p.sleepAt > 0 && !p.sleepEnd)
        p.sleep(0); assertTrue("выключен", p.sleepAt == 0L && !p.sleepEnd)
        // режимы запоминаются
        p.setShuffle(true); p.cycleRepeat(); p.setSort("added", false)
        val q = Player(app); assertTrue("случайно запомнилось", q.shuffle); assertEquals(p.repeat, q.repeat); assertEquals("added", q.sortBy); assertEquals(false, q.sortAsc)
    }
}
