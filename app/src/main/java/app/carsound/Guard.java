package app.carsound;

import android.content.Context;
import android.content.SharedPreferences;
import android.os.Build;
import java.lang.reflect.Field;
import java.util.HashMap;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.Map;
import org.json.JSONArray;
import org.json.JSONObject;

/**
 * Keeps the head unit's own sound settings safe.
 * The original values are written to disk BEFORE the app changes anything in the
 * head unit. If the app is killed without restoring them (ignition off, crash),
 * the next start puts the saved originals back instead of treating the changed
 * state as "factory".
 */
public final class Guard {
    private static final String PREF = "hudsp_guard";

    private Guard() {}

    private static Context ctx() {
        try { return Engine.INSTANCE.getApp(); } catch (Throwable t) { return null; }
    }

    private static Object get(String name) throws Exception {
        Field f = HeadUnit.Fyt.class.getDeclaredField(name);
        f.setAccessible(true);
        return f.get(null);
    }

    private static void set(String name, Object v) throws Exception {
        Field f = HeadUnit.Fyt.class.getDeclaredField(name);
        f.setAccessible(true);
        f.set(null, v);
    }

    /** Hook: first line of HeadUnit.Fyt.use(on). */
    @SuppressWarnings("unchecked")
    public static void onUse(boolean on) {
        try {
            Context c = ctx();
            if (c == null) return;
            HeadUnit.Fyt f = HeadUnit.Fyt.INSTANCE;
            SharedPreferences sp = c.getSharedPreferences(PREF, 0);
            Map<Integer, int[]> stock = f.getStock();
            if (on) {
                if (f.getActive() || !f.canUse()) return;
                if (stock == null || stock.isEmpty()) return;
                JSONObject js = new JSONObject();
                for (Map.Entry<Integer, int[]> e : stock.entrySet()) {
                    JSONArray a = new JSONArray();
                    for (int v : e.getValue()) a.put(v);
                    js.put(String.valueOf(e.getKey()), a);
                }
                JSONObject je = new JSONObject();
                Map<Integer, Integer> eq = (Map<Integer, Integer>) get("stockEqSnap");
                if (eq != null) for (Map.Entry<Integer, Integer> e : eq.entrySet()) je.put(String.valueOf(e.getKey()), e.getValue().intValue());
                sp.edit().putString("stock", js.toString()).putString("eq", je.toString())
                        .putString("fp", Build.FINGERPRINT).putBoolean("dirty", true).commit();
            } else {
                if (!f.getActive()) return;
                // restore() silently does nothing without the service; stay "dirty" then
                if (get("module") == null || stock == null || stock.isEmpty()) return;
                sp.edit().putBoolean("dirty", false).commit();
            }
        } catch (Throwable ignored) {
        }
    }

    /** Hook: called when the app is about to take a fresh "factory" snapshot. */
    public static boolean recover() {
        try {
            Context c = ctx();
            if (c == null) return false;
            SharedPreferences sp = c.getSharedPreferences(PREF, 0);
            if (!sp.getBoolean("dirty", false)) return false;
            if (!Build.FINGERPRINT.equals(sp.getString("fp", ""))) {
                sp.edit().clear().commit();
                return false;
            }
            JSONObject js = new JSONObject(sp.getString("stock", "{}"));
            JSONObject je = new JSONObject(sp.getString("eq", "{}"));
            LinkedHashMap<Integer, int[]> stock = new LinkedHashMap<>();
            for (Iterator<String> it = js.keys(); it.hasNext(); ) {
                String k = it.next();
                JSONArray a = js.getJSONArray(k);
                int[] v = new int[a.length()];
                for (int i = 0; i < v.length; i++) v[i] = a.getInt(i);
                stock.put(Integer.valueOf(k), v);
            }
            HashMap<Integer, Integer> eq = new HashMap<>();
            for (Iterator<String> it = je.keys(); it.hasNext(); ) {
                String k = it.next();
                eq.put(Integer.valueOf(k), je.getInt(k));
            }
            if (stock.isEmpty()) {
                sp.edit().clear().commit();
                return false;
            }
            set("stock", stock);
            set("stockEqSnap", eq);
            HeadUnit.Fyt f = HeadUnit.Fyt.INSTANCE;
            f.restore();
            sp.edit().putBoolean("dirty", false).commit();
            try {
                Engine.INSTANCE.note("Настройки магнитолы возвращены к исходным: в прошлый раз приложение закрылось, не успев их вернуть");
            } catch (Throwable ignored) {
            }
            try {
                kotlin.jvm.functions.Function0<kotlin.Unit> cb = f.getOnChange();
                if (cb != null) cb.invoke();
            } catch (Throwable ignored) {
            }
            return true;
        } catch (Throwable t) {
            return false;
        }
    }
}
