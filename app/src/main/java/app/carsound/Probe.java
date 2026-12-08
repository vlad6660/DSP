package app.carsound;

import android.content.Context;
import android.media.AudioDeviceInfo;
import android.media.AudioManager;
import java.io.File;
import java.io.FileInputStream;
import java.util.Arrays;
import java.util.LinkedHashSet;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Extra lines for the head unit report: how many real channels each output accepts. */
public final class Probe {
    private Probe() {}

    public static String report(HeadUnit hu, Context c) {
        String base;
        try { base = hu.report(c); } catch (Throwable t) { base = "report: " + t; }
        try { return base + "\n" + extra(c); } catch (Throwable t) { return base + "\nprobe: " + t; }
    }

    private static String read(File f, int max) {
        try (FileInputStream in = new FileInputStream(f)) {
            byte[] b = new byte[max];
            int n = 0, r;
            while (n < max && (r = in.read(b, n, max - n)) > 0) n += r;
            return new String(b, 0, n, "UTF-8");
        } catch (Throwable t) {
            return "";
        }
    }

    private static String hex(int[] a) {
        if (a == null || a.length == 0) return "-";
        StringBuilder s = new StringBuilder();
        for (int v : a) { if (s.length() > 0) s.append(','); s.append("0x").append(Integer.toHexString(v)); }
        return s.toString();
    }

    private static String ints(int[] a) {
        return a == null || a.length == 0 ? "-" : Arrays.toString(a).replace(" ", "");
    }

    static String extra(Context c) {
        StringBuilder sb = new StringBuilder();
        sb.append("— Выходы звука —\n");
        try {
            AudioManager am = c.getSystemService(AudioManager.class);
            for (AudioDeviceInfo d : am.getDevices(AudioManager.GET_DEVICES_OUTPUTS)) {
                sb.append("выход тип ").append(d.getType()).append(" «").append(d.getProductName()).append("»: каналов ")
                        .append(ints(d.getChannelCounts())).append(", маски ").append(hex(d.getChannelMasks()))
                        .append(", индекс-маски ").append(hex(d.getChannelIndexMasks())).append(", Гц ")
                        .append(ints(d.getSampleRates())).append(", форматы ").append(ints(d.getEncodings())).append('\n');
            }
            sb.append("Макс. каналов реального выхода: ").append(Out.INSTANCE.maxChannels(c)).append('\n');
            sb.append("Громкость медиа Android: ").append(am.getStreamVolume(AudioManager.STREAM_MUSIC)).append('/')
                    .append(am.getStreamMaxVolume(AudioManager.STREAM_MUSIC)).append(", фикс.: ").append(am.isVolumeFixed()).append('\n');
        } catch (Throwable t) {
            sb.append("выходы: ").append(t).append('\n');
        }
        try {
            String pcm = read(new File("/proc/asound/pcm"), 3000).trim();
            if (!pcm.isEmpty()) sb.append("ALSA pcm: ").append(pcm.replace("\n", " | ")).append('\n');
        } catch (Throwable ignored) {
        }
        try {
            LinkedHashSet<String> seen = new LinkedHashSet<>();
            Pattern port = Pattern.compile("<mixPort\\b[^>]*name=\"([^\"]+)\"[^>]*role=\"source\"[^>]*>(.*?)</mixPort>", Pattern.DOTALL);
            Pattern mask = Pattern.compile("AUDIO_CHANNEL_OUT_[A-Z0-9_]+|AUDIO_CHANNEL_INDEX_MASK_[0-9]+");
            for (String dir : new String[]{"/vendor/etc", "/vendor/etc/audio", "/odm/etc", "/system/etc", "/product/etc"}) {
                File[] fs = new File(dir).listFiles();
                if (fs == null) continue;
                for (File f : fs) {
                    String n = f.getName();
                    if (!n.endsWith(".xml") || !n.contains("audio_policy")) continue;
                    String x = read(f, 300000);
                    Matcher m = port.matcher(x);
                    while (m.find()) {
                        LinkedHashSet<String> ms = new LinkedHashSet<>();
                        Matcher k = mask.matcher(m.group(2));
                        while (k.find()) ms.add(k.group().replace("AUDIO_CHANNEL_OUT_", "").replace("AUDIO_CHANNEL_INDEX_MASK_", "IDX"));
                        seen.add(m.group(1) + "=" + ms);
                    }
                }
            }
            if (!seen.isEmpty()) {
                String s = seen.toString();
                sb.append("Порты HAL (выход): ").append(s.length() > 900 ? s.substring(0, 900) : s).append('\n');
            } else {
                sb.append("Порты HAL: файл audio_policy не прочитан\n");
            }
        } catch (Throwable ignored) {
        }
        try {
            StringBuilder su = new StringBuilder();
            for (String p : new String[]{"/system/xbin/su", "/system/bin/su", "/sbin/su", "/su/bin/su", "/vendor/bin/su"})
                if (new File(p).exists()) su.append(p).append(' ');
            sb.append("su: ").append(su.length() == 0 ? "не найден" : su.toString().trim()).append('\n');
        } catch (Throwable ignored) {
        }
        try {
            if (ShizukuBridge.INSTANCE.granted()) {
                final String[] out = {""};
                Thread t = new Thread(new Runnable() {
                    @Override public void run() {
                        try {
                            out[0] = ShizukuBridge.INSTANCE.exec("id; dumpsys media.audio_flinger 2>/dev/null | grep -iE 'Output thread|Thread name|Channel count|Channel mask|Sample rate|HAL format|HAL channel|Output devices?:' | head -48");
                        } catch (Throwable e) {
                            out[0] = "ERR " + e;
                        }
                    }
                }, "cs-probe");
                t.setDaemon(true);
                t.start();
                t.join(2500);
                String s = out[0] == null ? "" : out[0].trim().replaceAll("\\s*\\n\\s*", " | ");
                sb.append("Shizuku: ").append(s.isEmpty() ? "нет ответа за 2,5 с" : (s.length() > 1800 ? s.substring(0, 1800) : s)).append('\n');
            } else {
                sb.append("Shizuku: нет разрешения — строки AudioFlinger не собраны\n");
            }
        } catch (Throwable ignored) {
        }
        return sb.toString().trim();
    }
}
