package app.carsound;

/**
 * Per-channel compressor and limiter for the headphones renderer.
 * The renderer works on spectra, so there is no per-channel waveform to feed the
 * usual sample-by-sample dynamics. Instead each virtual speaker's level is read
 * once per analysis frame (about 5 ms) and its weight is scaled by a gain that
 * follows the same threshold/ratio/ceiling rules as the speaker modes.
 */
public final class HpDyn {
    /** Meter reading -> level of a sine with the same energy, dBFS peak. */
    private static final double CAL = 28.9;
    private final double hop;      // seconds per frame
    private final double glide;    // the renderer's own weight smoothing per frame
    private final boolean[] cOn = new boolean[4], lOn = new boolean[4];
    private final double[] thr = new double[4], rat = new double[4], ceil = new double[4];
    private final double[] aA = new double[4], aR = new double[4];
    private final double[] post = new double[4];           // make-up gain of the channel compressor, dB
    private final double[] gr = new double[4];             // gain reduction now, dB (<= 0)
    private final double[] act = {1.0, 1.0, 1.0, 1.0};     // gain the renderer has actually reached
    private final double[] g = {1.0, 1.0, 1.0, 1.0};       // gain handed to the renderer

    private HpDyn(double fs) {
        hop = 256.0 / fs;
        glide = 1.0 - Math.exp(-256.0 / (fs * 0.09));
        for (int i = 0; i < 4; i++) { rat[i] = 1.0; aA[i] = 1.0; aR[i] = 0.1; }
    }

    public static HpDyn create(double fs) {
        return new HpDyn(fs);
    }

    public double[] gains() {
        return g;
    }

    public void set(Params p) {
        try {
            Corner[] cs = p.getHpCorners();
            for (int i = 0; i < 4; i++) {
                Corner c = cs[i];
                cOn[i] = c.getCOn();
                thr[i] = c.getCThr();
                rat[i] = Math.max(1.0, c.getCRat());
                post[i] = c.getCOn() ? Math.max(0.0, Math.min(12.0, c.getCPost())) : 0.0;
                lOn[i] = c.getLOn();
                ceil[i] = Math.max(-24.0, Math.min(0.0, c.getLCeil()));
                aA[i] = 1.0 - Math.exp(-hop / (Math.max(5.0, c.getCAtt()) * 0.001));
                aR[i] = 1.0 - Math.exp(-hop / (Math.max(20.0, c.getCRel()) * 0.001));
            }
        } catch (Throwable ignored) {
        }
    }

    /** Called once per frame after the channel meters are updated. */
    public void frame(double[] lev, double[] dg) {
        for (int i = 0; i < 4; i++) {
            act[i] += (g[i] - act[i]) * glide;
            double want = 0.0;
            if ((cOn[i] || lOn[i]) && lev[i] > -110.0) {
                double in = lev[i] + CAL - 20.0 * Math.log10(Math.max(1e-6, act[i]));
                if (cOn[i]) {
                    double over = in - thr[i], k = 1.0 - 1.0 / rat[i];
                    if (over >= 3.0) want = -over * k;
                    else if (over > -3.0) want = -k * (over + 3.0) * (over + 3.0) / 12.0;
                }
                if (lOn[i]) {
                    double out = in + want;
                    if (out > ceil[i]) want -= out - ceil[i];
                }
            }
            gr[i] += (want - gr[i]) * (want < gr[i] ? aA[i] : aR[i]);
            if (gr[i] > -0.005) gr[i] = 0.0;
            g[i] = Math.pow(10.0, (gr[i] + post[i]) / 20.0);
            dg[i] = g[i];
        }
    }
}
