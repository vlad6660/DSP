package app.carsound

import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** Наушники — без следов машины: все пресеты, которые видны в наушниках, их названия, описания и разделы. */
@RunWith(RobolectricTestRunner::class) @Config(sdk = [34])
class HpTextAudit {
    @Test fun texts() {
        Engine.init(org.robolectric.RuntimeEnvironment.getApplication()); Engine.p.setListen("hp")
        val bad = Regex("салон|двер|дребез|трасс|дорог|стоянк|машин|магнитол|пищалк|сабвуф|\\bсаб[ауоы]?\\b|багаж|кузов|\\bезд[аеуы]|пассаж|водител|авто(?!eq|EQ|мат|ном|р)", RegexOption.IGNORE_CASE)
        val out = ArrayList<String>()
        fun chk(w: String, t: String) { if (bad.containsMatchIn(t)) out.add("$w → $t") }
        for (q in AiPresets.list + AiPresets.hpList) if (q.id !in AiPresets.HP_HIDDEN) { chk("ai:${q.id}", AiPresets.title(q.id, true)); chk("ai:${q.id}", AiPresets.about(q.id, true)); chk("aicat", AiPresets.catTitle(q.cat, true)) }
        for (st in AiPresets.eqList) if (st.id !in AiPresets.EQ_HP_HIDDEN) { chk("eq:${st.id}", st.name); chk("eq:${st.id}", AiPresets.eqAbout(st, true)) }
        for (q in MasterPresets.list) if (q.id !in MasterPresets.HP_HIDDEN) { chk("m:${q.id}", MasterPresets.title(q.id, true)); chk("m:${q.id}", MasterPresets.about(q.id, true)); chk("mcat", MasterPresets.catTitle(q.cat, true)) }
        for (q in DynEqPresets.list) if (q.id !in DynEqPresets.HP_HIDDEN) { chk("dq:${q.id}", DynEqPresets.title(q.id, true)); chk("dq:${q.id}", DynEqPresets.about(q.id, true)); chk("dqcat", DynEqPresets.catTitle(q.cat, true)) }
        for (q in BassPresets.list + BassPresets.ai) if (HpLabels.shown("bass", q.id)) { chk("bass:${q.id}", q.name); chk("bass:${q.id}", HpLabels.about("bass", q.id, q.about)) }
        for (a in TonePresets.ai) { chk("tone:${a.id}", HpLabels.name("tone", a.id, a.name)); chk("tone:${a.id}", HpLabels.about("tone", a.id, a.about)) }
        for (w in CompPresets.places) { chk("place:${w.id}", HpLabels.name("place", w.id, w.name)); chk("place:${w.id}", HpLabels.about("place", w.id, w.about)) }
        for (w in CompPresets.music) { chk("music:${w.id}", w.name); chk("music:${w.id}", w.about) }
        for (q in LimPresets.list) { chk("lim:${q.id}", HpLabels.name("lim", q.id, q.name)); chk("lim:${q.id}", HpLabels.about("lim", q.id, q.about)) }
        for (q in RevPresets.list) if (HpLabels.shown("rev", q.id)) { chk("rev:${q.id}", q.name); chk("rev:${q.id}", q.about) }
        for (q in DlPresets.list) { chk("dl:${q.id}", q.name); chk("dl:${q.id}", q.about) }
        for (q in BassSoftPresets.list) { chk("bsoft:${q.id}", HpLabels.name("bsoft", q.id, q.name)); chk("bsoft:${q.id}", HpLabels.about("bsoft", q.id, q.about)) }
        for (q in BassCompPresets.list) { chk("bcomp:${q.id}", HpLabels.name("bcomp", q.id, q.name)); chk("bcomp:${q.id}", HpLabels.about("bcomp", q.id, q.about)) }
        for (q in BassLimPresets.list) { chk("blim:${q.id}", HpLabels.name("blim", q.id, q.name)); chk("blim:${q.id}", HpLabels.about("blim", q.id, q.about)) }
        for (q in DynEqPresets.list) chk("dqsel:${q.id}", DynEqPresets.title(DynEqPresets.hpSwap(q.id), true))
        // окно канала: пресеты динамики канала и готовые пресеты канала — без динамиков машины
        val car = Regex("динамик|твитер|мидбас|овал|коаксиал|\\bсаб", RegexOption.IGNORE_CASE)
        for (q in ChanDynPresets.list) if (HpLabels.shown("chdyn", q.id)) { val n = HpLabels.name("chdyn", q.id, q.name); if (car.containsMatchIn(n) || bad.containsMatchIn(n)) out.add("chdyn:${q.id} → $n") }
        for (q in ChPresets.all) if (HpLabels.shown("chpr", q.id)) { if (car.containsMatchIn(q.title) || bad.containsMatchIn(q.title)) out.add("chpr:${q.id} → ${q.title}") }
        java.io.File("/tmp/hptext.txt").writeText(out.joinToString("\n")); println(out.joinToString("\n"))
        assertTrue(out.joinToString("\n"), out.isEmpty())
    }
}
