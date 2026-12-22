package android.content;
import java.util.HashMap;
public class Context {
    public static final int MODE_PRIVATE = 0;
    final HashMap<String, Prefs> all = new HashMap<>();
    public SharedPreferences getSharedPreferences(String n, int m) { return all.computeIfAbsent(n, k -> new Prefs()); }
    public android.content.res.Resources getResources() { return android.content.res.Resources.ONE; }
    public Context getApplicationContext() { return this; }
    public static class Prefs implements SharedPreferences, SharedPreferences.Editor {
        public final java.util.TreeMap<String, Object> m = new java.util.TreeMap<>();
        public java.util.Map<String, ?> getAll() { return m; }
        public String getString(String k, String d) { return m.containsKey(k) ? (String) m.get(k) : d; }
        public float getFloat(String k, float d) { return m.containsKey(k) ? (Float) m.get(k) : d; }
        public int getInt(String k, int d) { return m.containsKey(k) ? (Integer) m.get(k) : d; }
        public long getLong(String k, long d) { return m.containsKey(k) ? (Long) m.get(k) : d; }
        public boolean getBoolean(String k, boolean d) { return m.containsKey(k) ? (Boolean) m.get(k) : d; }
        public boolean contains(String k) { return m.containsKey(k); }
        public void registerOnSharedPreferenceChangeListener(OnSharedPreferenceChangeListener l) { }
        public void unregisterOnSharedPreferenceChangeListener(OnSharedPreferenceChangeListener l) { }
        public Editor edit() { return this; }
        public Editor putString(String k, String v) { m.put(k, v); return this; }
        public Editor putFloat(String k, float v) { m.put(k, v); return this; }
        public Editor putInt(String k, int v) { m.put(k, v); return this; }
        public Editor putLong(String k, long v) { m.put(k, v); return this; }
        public Editor putBoolean(String k, boolean v) { m.put(k, v); return this; }
        public Editor remove(String k) { m.remove(k); return this; }
        public Editor clear() { m.clear(); return this; }
        public boolean commit() { return true; }
        public void apply() { }
    }
}
