package app.carsound;

/**
 * Loudness compensation for the capture loop, without waiting for the user to
 * move the volume slider.
 *
 * In the loop the system may hand us audio that is already reduced by the media
 * volume, and then reduce our output by the same amount again ("twice as quiet").
 * A signal that was already reduced can never peak above the volume ceiling, so:
 *  - a peak far above the ceiling proves the signal arrives at full level
 *    (nothing is added);
 *  - a few seconds of music that never crosses the ceiling means it arrives
 *    reduced, and exactly the lost amount is added back.
 * The added gain is also capped by the measured headroom, so it cannot clip.
 */
public final class VolCore {
    public double gainDb;          // gain currently applied
    public double pMax = -140.0;   // loudest input peak since the last volume change, dBFS
    public double active;          // seconds of non-silent input since the last volume change
    public boolean veto;           // proven: input arrives at full level
    public boolean post;           // established: input arrives reduced by the volume
    public boolean learned;        // "post" was found in this session (to be remembered)
    private double lastA = Double.NaN;
    private long settleUntil;
    private float lastLin = 1f;
    private int loudBlocks;
    private double pDec = -140.0;  // пик входа с медленным спадом (3 дБ/с): потолок возврата — по нему, а не по самому громкому за всё время        // блоков, где пик явно выше потолка громкости (с последней смены громкости)
    // замер «по делу»: при смене громкости уровень входа петли меняется на те же дБ — звук приходит убавленным; не меняется —
    // приходит полным (громкость делает кто-то после нас, например чип магнитолы). Раньше «Авто» решало только по пикам —
    // и на магнитоле с громкостью в чипе добавляло по шкале Android, у которой свой скачок (между 15 и 16 делением)
    private final double[] hT = new double[64]; private final double[] hDb = new double[64]; private int hN, hW;
    private double accE; private int accN; private long accT;
    private long pendT = -1L; private double pendBefore, pendDv, pendA0; public int votes; public String measured = "";

    public void reset(boolean knownPost) {
        gainDb = 0.0;
        pMax = -140.0;
        active = 0.0;
        veto = false;
        post = knownPost;
        learned = false;
        lastA = Double.NaN;
        settleUntil = 0L;
        lastLin = 1f;
        loudBlocks = 0;
        pDec = -140.0;
        hN = 0; hW = 0; accE = 0.0; accN = 0; accT = 0L; pendT = -1L; votes = 0; measured = "";
    }
    private double median(long now, long from, long to, boolean sinceT, long t0) {
        double[] v = new double[64]; int k = 0;
        for (int i = 0; i < hN; i++) { long t = (long) hT[i]; long d = sinceT ? t - t0 : now - t; if (d >= from && d <= to) v[k++] = hDb[i]; }
        if (k == 0) return -140.0;
        java.util.Arrays.sort(v, 0, k); return v[k / 2];
    }

    /** mode: "auto" | "on" | "off"; volDb: attenuation of the media volume (<= 0). */
    public float step(float[] buf, int n, double fs, String mode, double volDb, long nowMs) {
        return step(buf, n, fs, mode, volDb, nowMs, 0.0);
    }

    /** keepDb: headroom to leave un-restored (used by the bass lift of loudness compensation). */
    public float step(float[] buf, int n, double fs, String mode, double volDb, long nowMs, double keepDb) {
        float pk = 0f;
        for (int i = 0; i < n * 2; i++) {
            float a = Math.abs(buf[i]);
            if (a > pk) pk = a;
        }
        double pkDb = pk < 1e-7f ? -140.0 : 20.0 * Math.log10(pk);
        double a = Math.min(0.0, volDb);
        // уровень входа по 100 мс (до возврата) — для замера при смене громкости
        { double e = 0.0; for (int i = 0; i < n * 2; i++) e += (double) buf[i] * buf[i]; accE += e; accN += n * 2;
          if (nowMs - accT >= 100L) { double db = accE <= 1e-14 * accN ? -140.0 : 10.0 * Math.log10(accE / accN);
              if (hN < 64) hN++; hT[hW] = nowMs; hDb[hW] = db; hW = (hW + 1) % 64; accE = 0.0; accN = 0; accT = nowMs; } }
        pDec = Math.max(pkDb, pDec - 10.0 * n / fs);
        boolean first = Double.isNaN(lastA);
        if (first) lastA = a;
        boolean jump = false;
        if (Math.abs(a - lastA) > 0.2) {
            // замер — по всей серии нажатий: у телефона шаг кнопки 1,5–3 дБ, и раньше одно деление (< 2,5 дБ) замер не начинало,
            // а следующие нажатия в серии не учитывались — «Авто» так и не узнавало, убавлен ли звук. Теперь: уровень до первого
            // нажатия, общий сдвиг громкости за серию, уровень после последнего нажатия
            if (pendT < 0) { pendBefore = median(nowMs, 300L, 1500L, false, 0L); pendA0 = lastA; }
            pendDv = a - pendA0; pendT = nowMs;
            lastA = a; jump = true;
            settleUntil = nowMs + 1500L;
            pMax = -140.0;
            active = 0.0;
            loudBlocks = 0;
        }
        if (nowMs >= settleUntil && pkDb > -60.0) {
            active += n / fs;
            if (pkDb > pMax) pMax = pkDb;
            if (pkDb > a + 6.0) loudBlocks++;
        }
        if (pendT >= 0 && nowMs - pendT > 1500L) {
            double after = median(nowMs, 300L, 1500L, true, pendT);
            if (pendBefore > -60.0 && after > -70.0 && Math.abs(pendDv) >= 2.5) {
                double r = (after - pendBefore) / pendDv;
                if (r > 0.6) votes = Math.min(3, votes + 1); else if (Math.abs(r) < 0.3) votes = Math.max(-3, votes - 1);
                measured = String.format(java.util.Locale.US, "%+.1f/%+.1f", pendDv, after - pendBefore);
                // уровень входа не пошёл за громкостью — звук приходит полным: не добавлять (сразу, по первому же чистому замеру)
                if (r > -0.3 && r < 0.3 && Math.abs(pendDv) >= 4.0) { veto = true; votes = Math.min(votes, -2); }
                if (votes <= -2) veto = true;
                // уровень входа пошёл за громкостью (2 замера подряд или один чистый на ≥ 4 дБ) — звук приходит уже убавленным: возвращать
                if (r > 0.75 && r < 1.3 && Math.abs(pendDv) >= 4.0) votes = Math.max(votes, 2);
                if (votes >= 2) { veto = false; if (!post) { post = true; learned = true; } }
            }
            pendT = -1L;
        }
        double target;
        if ("off".equals(mode)) {
            target = 0.0;
        } else if ("on".equals(mode)) {
            target = Math.max(0.0, Math.min(36.0, -a));
        } else {
            // «приходит полным» — только по устойчивому признаку: много блоков выше потолка за ≥ 1 с музыки. Один громкий щелчок,
            // подсказка навигатора или звук уведомления больше не выключают возврат посреди песни (было: громкость падала вдвое и ниже)
            if (a <= -9.0 && loudBlocks >= 24 && active >= 1.0) veto = true;
            if (veto) {
                post = false;
                target = 0.0;
            } else if (a > -3.0) {
                target = 0.0;
            } else {
                if (!post && active >= 4.0 && a <= -12.0) {
                    post = true;
                    learned = true;
                }
                target = post ? Math.max(0.0, Math.min(36.0, -a) - Math.max(0.0, keepDb)) : 0.0;
                // потолок возврата — по недавним пикам (спад 10 дБ/с) и с запасом +6 дБ: дальше лимитер с просмотром вперёд. Раньше — по самому
                // громкому пику с последней смены громкости: одно уведомление на полной громкости обнуляло возврат до конца песни
                if (pDec > -139.0) target = Math.min(target, Math.max(0.0, -pDec + 6.0));
            }
        }
        // шаг громкости в звуке мгновенный — возврат тоже меняется сразу (громкость приходит с той же задержкой, что звук); остальное — плавно
        // старт и шаг громкости: сразу на месте (выход и так плавно нарастает). Иначе — плавно к цели.
        // (раньше «иначе» оказалось внутри комментария: после страховки от пика возврат уже не поднимался до следующей смены громкости —
        //  звук «проседал» до конца песни)
        if (first || (jump && (post || "on".equals(mode)))) gainDb = target;
        else gainDb += (target - gainDb) * 0.08;
        if (Math.abs(target - gainDb) < 0.01) gainDb = target;
        // дальше по цепочке звук в плавающей точке и с лимитером (просмотр вперёд): пик чуть выше 0 дБ ему не страшен.
        // Мгновенно убавлять возврат на каждом громком пике нельзя — громкость «дрожала» и рывками возвращалась. Страховка — только от явного перебора (+6 дБ)
        if (!"on".equals(mode) && pk > 1e-6f) {
            double room = 20.0 * Math.log10(1.995 / pk);
            if (gainDb > room) {
                gainDb = Math.max(0.0, room);
                float safe = (float) Math.pow(10.0, gainDb / 20.0);
                if (lastLin > safe) lastLin = safe;
            }
        }
        float lin = (float) Math.pow(10.0, gainDb / 20.0);
        if (lastLin != 1f || lin != 1f) {
            for (int i = 0; i < n; i++) {
                float g = lastLin + (lin - lastLin) * (i + 1) / n;
                buf[i * 2] *= g;
                buf[i * 2 + 1] *= g;
            }
        }
        lastLin = lin;
        return lin;
    }
}
