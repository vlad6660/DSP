package app.carsound;

import android.media.AudioTrack;
import android.os.SystemClock;
import java.util.WeakHashMap;

/**
 * Keeps a live (capture -> process -> play) stream free of lasting crackle.
 * A real-time source can never refill the output buffer by itself: after one stall
 * the buffer stays empty and every small hiccup becomes an audible gap. When an
 * underrun is seen, one block of silence is written to rebuild the cushion.
 */
public final class Smooth {
    private static final WeakHashMap<AudioTrack, long[]> st = new WeakHashMap<>();
    private static float[] zeros = new float[0];
    private static volatile int fixes;

    private Smooth() {}

    public static int getFixes() { return fixes; }

    public static void before(AudioTrack at) {
        if (at == null) return;
        try {
            long[] s;
            synchronized (st) {
                s = st.get(at);
                if (s == null) {
                    st.put(at, new long[]{at.getUnderrunCount(), 0L});
                    return;
                }
            }
            int u = at.getUnderrunCount();
            if (u == s[0]) return;
            s[0] = u;
            long now = SystemClock.elapsedRealtime();
            if (now - s[1] < 1500L) return;
            s[1] = now;
            int ch = Math.max(1, at.getChannelCount());
            // rebuild ~50 ms of cushion: enough to ride out the next hiccup, short enough not to sound like a dropout
            int frames = Math.min((int) (at.getBufferSizeInFrames() * 0.4), at.getSampleRate() / 20);
            int min = at.getSampleRate() / 40;
            if (frames < min) frames = min;
            int n = frames * ch;
            float[] z;
            synchronized (st) {
                if (zeros.length < n) zeros = new float[n];
                z = zeros;
            }
            at.write(z, 0, n, AudioTrack.WRITE_BLOCKING);
            s[0] = at.getUnderrunCount();
            fixes++;
        } catch (Throwable ignored) {
        }
    }
}
