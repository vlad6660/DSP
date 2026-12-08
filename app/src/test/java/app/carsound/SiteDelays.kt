package app.carsound

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/** Задержки с сайта: приходят по мосту и сразу ставятся кнопкой «Цифры с сайта», даже после ручной правки. */
@RunWith(RobolectricTestRunner::class)
class SiteDelays {
    @Test fun pull() {
        val p = Params()
        val push = JSONObject("""{"delays":{"FL":3.28,"FR":2.02,"RL":2.24,"RR":0},"lis":{"x":-0.37,"y":1.12,"z":1.18},"temp":15}""")
        p.applySite(push)
        assertEquals(3.28, p.corners[0].ms, 1e-9); assertEquals(2.24, p.corners[2].ms, 1e-9)
        // пользователь подвинул слушателя / поправил руками — сайт больше не перетирает
        p.delaySrc = "manual"; p.corners[0].ms = 7.0; p.applySite(push)
        assertEquals(7.0, p.corners[0].ms, 1e-9)
        // «Цифры с сайта» — сразу, без нового пакета от сайта
        assertTrue(p.useSiteDelays())
        assertEquals("site", p.delaySrc); assertEquals(3.28, p.corners[0].ms, 1e-9); assertEquals(2.02, p.corners[1].ms, 1e-9); assertEquals(0.0, p.corners[3].ms, 1e-9)
        assertEquals(-0.37, p.head[0], 1e-9)
        // ползунок температуры в приложении не затирается повтором того же значения с сайта
        p.tempC = 30.0; p.applySite(push); assertEquals(30.0, p.tempC, 1e-9)
    }
}
