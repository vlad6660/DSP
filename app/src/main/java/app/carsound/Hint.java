package app.carsound;

import android.content.Context;
import java.util.Locale;

/** Short on-screen feedback for switches whose effect is otherwise invisible. */
public final class Hint {
    private Hint() {}

    /** Hook: the "Precise Volume" chip was tapped (called before the flag flips). */
    public static void pv(Context c) {
        try {
            Params p = Engine.INSTANCE.getP();
            double[] pv = p.getSitePv();
            double max = 0.0;
            for (int i = 0; i < pv.length; i++) max = Math.max(max, Math.abs(pv[i]));
            String s;
            if (max < 1e-6) {
                s = "Кривая Precise Volume с сайта не получена — переключатель пока ничего не меняет. Открой вкладку сайта, раздел EQ → Precise Volume, и загрузи/сбрось кривую.";
            } else {
                boolean willBeOn = !p.getUsePv();
                double lo = 1e9, hi = -1e9, sh = p.getPvNorm() ? shift(pv) : 0.0;
                for (int i = 0; i < pv.length; i++) { lo = Math.min(lo, pv[i] + sh); hi = Math.max(hi, pv[i] + sh); }
                s = String.format(Locale.US, "Precise Volume %s: вклад кривой от %+.1f до %+.1f дБ %s", willBeOn ? "включён" : "выключен", lo, hi, willBeOn ? "добавлен к эквалайзеру" : "убран из эквалайзера");
            }
            Tip.show(c, L.INSTANCE.t(s), true);
        } catch (Throwable ignored) {
        }
    }

    private static double shift(double[] pv) {
        double[] m = new double[16];
        System.arraycopy(pv, 11, m, 0, 16);
        java.util.Arrays.sort(m);
        return 0.5 - m[8];
    }
}
