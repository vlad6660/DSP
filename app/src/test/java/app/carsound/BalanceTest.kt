package app.carsound

import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.shadows.ShadowLooper

/** «⚖ Проверить баланс Л/П»: ровно — так и говорит; уехало — называет причину. Разница правого канала салона в наушниках не работает. */
@RunWith(RobolectricTestRunner::class)
class BalanceTest {
    @Test fun findsCause() {
        val app = org.robolectric.RuntimeEnvironment.getApplication(); app.getSharedPreferences("ui", 0).edit().putString("lang", "ru").commit()
        val a = Robolectric.buildActivity(MainActivity::class.java).setup().get(); ShadowLooper.idleMainLooper()
        val m = MainActivity::class.java.dm("balanceCheck").apply { isAccessible = true }
        val p = Engine.p; p.listen = "hp"; p.enabled = true
        val ok = m.invoke(a) as String; println(ok); assertTrue(ok.contains("ровный"))
        p.hpCorners[1].db = 3.0; p.hpCorners[3].db = 3.0                        // правые виртуальные динамики громче
        val bad = m.invoke(a) as String; println(bad); assertTrue(bad.contains("уровни и задержки виртуальных динамиков"))
        p.hpCorners[1].db = 0.0; p.hpCorners[3].db = 0.0
        p.hpRot = 25.0; val rot = m.invoke(a) as String; println(rot); assertTrue(rot.contains("поворот сцены"))
        p.hpRot = 0.0
    }
}
