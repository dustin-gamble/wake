package android.content;
public interface SharedPreferences {
    java.util.Map<String, ?> getAll(); String getString(String k, String d); float getFloat(String k, float d); int getInt(String k, int d); long getLong(String k, long d);
    boolean getBoolean(String k, boolean d); boolean contains(String k); Editor edit();
    interface OnSharedPreferenceChangeListener { void onSharedPreferenceChanged(SharedPreferences p, String k); }
    void registerOnSharedPreferenceChangeListener(OnSharedPreferenceChangeListener l);
    void unregisterOnSharedPreferenceChangeListener(OnSharedPreferenceChangeListener l);
    interface Editor { Editor putString(String k, String v); Editor putFloat(String k, float v); Editor putInt(String k, int v); Editor putLong(String k, long v); Editor putBoolean(String k, boolean v); Editor remove(String k); Editor clear(); boolean commit(); void apply(); }
}
