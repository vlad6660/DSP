package app.carsound;

/**
 * Stereo-safe "four speakers in two wires" renderer (replaces the soft matrix).
 * Each side's wire carries a blend of its front and rear copies. Both copies stay
 * in phase and share one delay, so there is no antiphase and no comb filtering.
 * Each copy keeps its own level, mute, EQ and filters, and the fader crossfades
 * between them without dropping the overall level.
 */
public final class Virt {
    /** Share of the rear copy in the wire at full "front/rear separation"; the slider scales it down to 0. */
    public static final double REAR_MAX = 0.5;

    private Virt() {}

    public static double[] newState() {
        return new double[]{1.0, 1.0, 0.4};
    }

    public static boolean is(Params p) {
        try {
            if (!p.getSceneOn() || !p.getMatrix4() || p.hp()) return false;
            if (Out.INSTANCE.getQuadActive()) return false;
            if ("classic".equals(p.getMatrixKind())) return false;
            String pos = p.getMatrixPos();
            return !("car".equals(pos) || "cal".equals(pos));
        } catch (Throwable t) {
            return false;
        }
    }

    /** Returns the fader value the engine may use and stores the level normaliser. */
    public static double fader(Params p, double f, double[] st) {
        try {
            if (Out.INSTANCE.getQuadActive() && !p.hp()) {
                st[0] = 1.0;
                return f;
            }
            if (is(p)) {
                double gF = f < 0 ? Math.max(0.001, 1.0 + f) : 1.0;
                double gR = f > 0 ? Math.max(0.001, 1.0 - f) : 1.0;
                double wr = REAR_MAX * Math.max(0.0, Math.min(1.0, p.getSeparation())), wf = 1.0 - wr;
                st[2] = wr;
                st[0] = 1.0 / Math.max(1e-6, wf * gF + wr * gR);
                // AI: the split is amplitude-complementary (front + rear = the song), so the wire is their plain sum
                if (p.getAi()) { st[2] = 0.5; st[0] = 2.0; }
                return f;
            }
            // the other matrix kinds are meant for head units that decode the rear: the fader stays as it was
            if (p.getMatrix4() && p.getSceneOn() && !p.hp()) {
                st[0] = 1.0;
                return f;
            }
        } catch (Throwable ignored) {
        }
        // plain two-channel output: nothing to fade between
        st[0] = 1.0;
        return 0.0;
    }

    public static void enc(double[] f0, int tc, double[] st, double[] o) {
        if (tc >= 0) {
            o[0] = f0[0] + f0[2];
            o[1] = f0[1] + f0[3];
            return;
        }
        double n = st[1] + (st[0] - st[1]) * 0.002;
        st[1] = n;
        double wr = st[2], wf = 1.0 - wr;
        o[0] = (wf * f0[0] + wr * f0[2]) * n;
        o[1] = (wf * f0[1] + wr * f0[3]) * n;
    }
}
