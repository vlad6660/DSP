package app.carsound

import org.junit.Assert.assertEquals
import org.junit.Test

/** Внештатные ситуации пути звука: когда шапка говорит «звук мимо DSP», а когда это не поломка; что делает автозащита петли. */
class RouteTest {
    private fun c(en: Boolean = true, eng: Boolean = true, quiet: Long = 10_000, own: Boolean = false, act: Map<String, Boolean?> = emptyMap(), music: Boolean = false, mode: String = "loop") =
        SoundRoute.classify(en, eng, quiet, own, act, music, mode).code

    @Test fun nothingToJudge() {
        assertEquals("", c(en = false)); assertEquals("", c(eng = false, act = mapOf("x" to true)))
    }
    @Test fun soundFlows() {
        assertEquals("ok", c(quiet = 200, act = mapOf("ya" to true)))
        // тишина в треке (переход, тихое вступление) короче порога — не беда
        assertEquals("ok", c(quiet = SoundRoute.QUIET_MS - 1, act = mapOf("ya" to true)))
        // наш плеер играет — он и есть вход
        assertEquals("ok", c(own = true, act = mapOf("ya" to true)))
    }
    @Test fun idle() { assertEquals("idle", c()); assertEquals("idle", c(music = true, mode = "loop")) }
    @Test fun missed() {
        assertEquals("miss", c(act = mapOf("ya" to true)))
        assertEquals("miss", c(act = mapOf("ya" to true, "spotify" to false)))
        // submix ловит всё: музыка играет, а тишина — мимо, даже если плеер не назвался
        assertEquals("miss", c(music = true, mode = "submix"))
        assertEquals("miss", c(act = mapOf("spotify" to false), mode = "submix"))
        assertEquals("miss", c(act = mapOf("ya" to true), mode = "cap"))
    }
    @Test fun denyIsNotBreakage() {
        assertEquals("deny", c(act = mapOf("spotify" to false)))
        // ещё не известно, разрешает ли приложение перехват — не судить
        assertEquals("", c(act = mapOf("spotify" to null)))
    }
    @Test fun guardDecisions() {
        // способ уже работал на этом устройстве: первая тишина — перезапуск, дальше — ждать паузы/трека
        assertEquals("again", ShizukuBridge.silenceAction(true, 1)); assertEquals("hold", ShizukuBridge.silenceAction(true, 2))
        // ни разу не дал звука: первая тишина — ждать (плеер мог заиграть раньше петли), вторая — способ здесь не работает
        assertEquals("hold", ShizukuBridge.silenceAction(false, 1)); assertEquals("bad", ShizukuBridge.silenceAction(false, 2))
    }
}
