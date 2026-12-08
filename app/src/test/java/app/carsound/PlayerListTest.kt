package app.carsound

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/** Плеер: список (папка, альбом, радио) — его порядок, ⏭ по нему, «следующим», «в очередь», радио дописывается,
 *  «Вся музыка» — назад к сортировке; после перезапуска список и онлайн-треки на месте. */
@RunWith(RobolectricTestRunner::class)
class PlayerListTest {
    private fun u(i: Int) = android.net.Uri.parse("content://media/external/audio/media/$i")
    private fun yt(id: String, t: String) = Track(android.net.Uri.parse("ytm:$id"), t, null, "YT", 200_000, "", 0, "", "", "https://i.ytimg.com/vi/$id/hq.jpg")
    private fun lib() = listOf(Track(u(1), "Кукла колдуна", null, "КиШ", 200_000, "", 300, "a.mp3", "Music/КиШ"), Track(u(2), "Numb", null, "LP", 185_000, "", 100, "b.mp3", "Music/LP"),
        Track(u(3), "Ангел", null, "Ария", 250_000, "", 500, "c.mp3", "Music/КиШ"), Track(u(4), "Яблоко", null, "", 120_000, "", 200, "d.mp3", "Download"))
    private fun titles(p: Player) = p.order.map { p.queue[it].title }
    private fun pick(p: Player, manual: Boolean): Int { val m = Player::class.java.getDeclaredMethod("pickNext", Boolean::class.javaPrimitiveType); m.isAccessible = true; return m.invoke(p, manual) as Int }

    @Test fun listMode() {
        val app = org.robolectric.RuntimeEnvironment.getApplication(); Engine.app = app
        app.getSharedPreferences("player", 0).edit().clear().commit()
        val p = Player(app); p.queue.addAll(lib()); p.resort(); p.setSort("title", true)
        val all = titles(p); assertEquals(4, all.size)
        // папка: порядок файлов, ⏭ по ней
        val folder = lib().filter { it.folder == "Music/КиШ" }.sortedBy { it.file }
        p.playList(folder, 0, "📂 КиШ", autoplay = false)
        assertTrue(p.listOn); assertEquals(listOf("Кукла колдуна", "Ангел"), titles(p)); assertEquals("Кукла колдуна", p.current()!!.title)
        assertEquals(p.order[1], pick(p, true))
        // онлайн: альбом из сети встаёт списком, треки добавлены в очередь
        val alb = listOf(yt("aaaaaaaaaaa", "Один"), yt("bbbbbbbbbbb", "Два"), yt("ccccccccccc", "Три"))
        p.playList(alb, 1, "💿 Альбом", autoplay = false)
        assertEquals(listOf("Один", "Два", "Три"), titles(p)); assertEquals("Два", p.current()!!.title); assertEquals("bbbbbbbbbbb", p.current()!!.yt)
        // радио догрузилось — в конец, без повторов
        p.appendList(listOf(yt("ccccccccccc", "Три"), yt("ddddddddddd", "Четыре")))
        assertEquals(listOf("Один", "Два", "Три", "Четыре"), titles(p))
        // «следующим» — сразу после текущего; «в очередь» — в конец
        p.playNext(yt("eeeeeeeeeee", "Пять")); assertEquals(listOf("Один", "Два", "Пять", "Три", "Четыре"), titles(p))
        p.enqueue(lib()[1]); assertEquals("Numb", p.queue[p.order.last()].title)
        // перезапуск: список и онлайн-треки на месте (без библиотеки — только свои)
        val p2 = Player(app); assertTrue(p2.listOn); assertEquals("💿 Альбом", p2.listName)
        p2.queue.addAll(lib()); p2.resort()
        assertEquals(listOf("Один", "Два", "Пять", "Три", "Четыре", "Numb"), titles(p2))
        assertEquals("обложка из сети сохранилась", "https://i.ytimg.com/vi/aaaaaaaaaaa/hq.jpg", p2.queue[p2.order[0]].art)
        // «Вся музыка» — назад к сортировке, онлайн-треки в неё не попадают
        p.clearList(); assertFalse(p.listOn); assertTrue(titles(p).containsAll(all)); assertTrue("онлайн — не во «Всей музыке»", titles(p).none { it in setOf("Один", "Два", "Пять") })
        assertFalse(Player(app).listOn)
    }
}
