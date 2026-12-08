package app.carsound;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.media.AudioDeviceInfo;
import android.media.AudioManager;
import android.media.AudioTrack;
import android.os.SystemClock;

/**
 * Android side of VolCore: reads the media volume and reports to the UI.
 *
 * The volume is read by a separate low-priority thread ("cs-vol"), never by the audio thread:
 * getStreamVolume / getStreamVolumeDb / getRoutedDevice are binder calls into audioserver, and exactly while the
 * volume is being changed audioserver is busy — a call from the audio thread could stall it for tens of ms and the
 * output ran dry (short dropouts on volume change, most often in «auto»). The audio thread only reads volatile fields.
 * A VOLUME_CHANGED broadcast wakes the reader at once, so the restored gain follows the slider without lag.
 */
public final class VolFix {
    private static final VolCore core = new VolCore();
    private static volatile double volDb = Double.NaN;
    private static volatile AudioManager amRef;
    private static volatile AudioTrack atRef;
    private static volatile int devType = AudioDeviceInfo.TYPE_BUILTIN_SPEAKER;
    private static volatile long devT;
    private static volatile Thread reader;
    private static final Object wake = new Object();
    private static boolean told;
    private static final long LAG_MS = 140L;
    private static final java.util.ArrayDeque<double[]> hist = new java.util.ArrayDeque<>();
    private static double lastSeen = Double.NaN, applied = Double.NaN;
    private static String lastMeasured = "";

    private VolFix() {}

    public static synchronized void reset(LoopVol lv) {
        try { lv.reset(); } catch (Throwable ignored) {}
        boolean known = false;
        try { known = Engine.INSTANCE.getP().getLoopVolPost() == 1; } catch (Throwable ignored) {}
        core.reset(known);
        hist.clear(); lastSeen = Double.NaN; applied = Double.NaN; lastMeasured = "";
        told = false;
        devT = 0L;
        poke();
    }

    /** До старта звука: запустить чтение громкости и прочитать её сразу — первый блок уже с верной громкостью,
     *  без вызова в службу из звукового потока (он на старте давал рывок/треск). */
    public static void prime(AudioManager am, AudioTrack at) { try { if (am != null) { ensureReader(am, at); readOnce(); } } catch (Throwable ignored) {} }

    /** Wake the reader now (volume or output changed). */
    public static void poke() { synchronized (wake) { wake.notifyAll(); } }

    private static void readOnce() {
        AudioManager am = amRef; if (am == null) return;
        long now = SystemClock.elapsedRealtime();
        if (now - devT > 2000L) {           // the output device changes rarely — ask every 2 s
            devT = now;
            try { AudioTrack at = atRef; AudioDeviceInfo d = at == null ? null : at.getRoutedDevice(); if (d != null) devType = d.getType(); } catch (Throwable ignored) {}
        }
        try { volDb = LoopVol.INSTANCE.idxDb(am, am.getStreamVolume(AudioManager.STREAM_MUSIC), devType); LoopVol.INSTANCE.setVolDb(volDb); } catch (Throwable ignored) {}
    }

    private static synchronized void ensureReader(AudioManager am, AudioTrack at) {
        amRef = am; atRef = at;
        if (reader != null && reader.isAlive()) return;
        Thread t = new Thread(() -> {
            BroadcastReceiver rc = null;
            try {
                Context c = Engine.INSTANCE.getApp();
                rc = new BroadcastReceiver() { @Override public void onReceive(Context x, Intent i) { poke(); } };
                IntentFilter f = new IntentFilter("android.media.VOLUME_CHANGED_ACTION");
                f.addAction(AudioManager.ACTION_HEADSET_PLUG);
                // system broadcasts reach NOT_EXPORTED receivers too
                if (android.os.Build.VERSION.SDK_INT >= 33) c.registerReceiver(rc, f, Context.RECEIVER_NOT_EXPORTED);
                else c.registerReceiver(rc, f);
            } catch (Throwable ignored) { rc = null; }
            try {
                while (true) {
                    readOnce();
                    synchronized (wake) { try { wake.wait(150L); } catch (InterruptedException e) { break; } }
                }
            } finally {
                if (rc != null) try { Engine.INSTANCE.getApp().unregisterReceiver(rc); } catch (Throwable ignored) {}
            }
        }, "cs-vol");
        t.setDaemon(true);
        t.setPriority(Thread.NORM_PRIORITY - 1);
        reader = t;
        t.start();
    }

    public static synchronized float block(LoopVol lv, float[] buf, int n, AudioManager am, AudioTrack at) {
        try {
            long now = SystemClock.elapsedRealtime();
            Params p = Engine.INSTANCE.getP();
            if (am != null && (amRef != am || atRef != at || reader == null)) ensureReader(am, at);
            double vNow = volDb;
            // самый первый блок после старта: громкость читаем сразу (один раз), иначе первые доли секунды
            // звук идёт без «возврата», а потом прыгает на другую громкость
            if (Double.isNaN(vNow)) { poke(); return 1f; }   // ещё не прочитана — не дёргаем службу из звукового потока
            if (Double.isNaN(vNow)) return 1f;
            // Звук в петле идёт с задержкой (захват + буферы), а громкость узнаём сразу: если сразу менять «возврат»,
            // на шаге громкости звук на долю секунды прыгает (будто через пару делений). Новую громкость применяем
            // с той же задержкой, что у звука, — шаг слышен ровно на одно деление.
            if (vNow != lastSeen) { lastSeen = vNow; if (hist.size() > 32) hist.removeFirst(); hist.addLast(new double[]{now, vNow}); }
            double v = applied;
            while (!hist.isEmpty() && now - (long) hist.peekFirst()[0] >= LAG_MS) v = hist.removeFirst()[1];
            if (Double.isNaN(v)) v = vNow;
            applied = v;
            double fs = 48000.0;
            try { if (at != null) fs = at.getSampleRate(); } catch (Throwable ignored) {}
            boolean wasPost = core.post, wasVeto = core.veto;
            // the bass lift of volume-linked loudness needs room, or it runs into the limiter
            double keep = 0.0;
            try {
                keep = p.keepVolDb(v);   // только под рост Loudness на тихой — шкала громкости остаётся ровной
            } catch (Throwable ignored) {
            }
            // громкость делает чип магнитолы после приложения — «Авто» = не добавлять (звук в петлю приходит полным)
            String mode = p.getLoopVolMode();
            if ("auto".equals(mode) && Procs.INSTANCE.getChipVol()) mode = "off";
            float lin = core.step(buf, n, fs, mode, v, now, keep);
            // сколько места реально дала громкость (столько петля не вернула) — обработке столько запаса на входе уже не нужно
            Procs.INSTANCE.setKeepDb(core.post ? Math.max(0.0, Math.min(keep, Math.min(36.0, -v))) : 0.0);
            lv.setGainDb(core.gainDb);
            if (core.learned && p.getLoopVolPost() != 1) p.setLoopVolPost(1);
            // каждый замер при смене громкости — в строку «Последний замер», даже если пока не решено (видно, что приложение слышит кнопки)
            String m = core.measured;
            if (m != null && !m.isEmpty() && !m.equals(lastMeasured)) { lastMeasured = m; String[] q = m.split("/");
                if (q.length == 2) lv.setNote("громкость " + q[0] + " дБ → в петле " + q[1] + " дБ"); }
            if (core.veto && !wasVeto) {
                // решено «приходит полным» — и в настройках «Определено» (раньше оставалось «Ещё не определено», если до этого не было «добавлять»)
                if (p.getLoopVolPost() != 0) p.setLoopVolPost(0);
                lv.setNote("звук приходит в петлю на полной громкости — ничего не добавляю");
            } else if (core.post && (!wasPost || !told)) {
                told = true;
                lv.setNote("звук приходит в петлю уже убавленным — возвращаю срезанное");
            }
            return lin;
        } catch (Throwable t) {
            return 1f;
        }
    }
}
