package com.xtreamplayer.tv;

import android.content.Context;
import android.content.SharedPreferences;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.WeakHashMap;

/**
 * The app's settings, favourites, history and resume points ("xtream"). Android writes a settings file again
 * from the start for every change, and makes the screen wait for that when you leave it: with years of history
 * in it that took far too long on a stick. So changes go into a small file of their own ("xtream_new"), as
 * promptly as ever, and are put into the big one in the background once you've left the app (see fold).
 *
 * Nothing is moved: what's in the big file stays there, and the small one only has what's newer. In it,
 * "-key" means the key has been removed. Everything is read from memory.
 */
final class Store implements SharedPreferences {
    private static final String GONE = "-";
    private static Store one;

    static synchronized Store of(Context c) {
        if (one == null) {
            Context app = c.getApplicationContext() == null ? c : c.getApplicationContext();
            one = new Store(app.getSharedPreferences("xtream", Context.MODE_PRIVATE), app.getSharedPreferences("xtream_new", Context.MODE_PRIVATE));
        }
        return one;
    }

    private final SharedPreferences whole, recent;
    private final HashMap<String, Object> map;
    private final WeakHashMap<OnSharedPreferenceChangeListener, Boolean> listeners = new WeakHashMap<>();
    private long changes;
    private int hash; // the same as map.hashCode(), kept up to date
    private boolean folding;

    Store(SharedPreferences whole, SharedPreferences recent) {
        this.whole = whole;
        this.recent = recent;
        map = new HashMap<>(whole.getAll());
        for (Map.Entry<String, ?> e : recent.getAll().entrySet()) {
            if (e.getKey().startsWith(GONE)) map.remove(e.getKey().substring(1));
            else map.put(e.getKey(), e.getValue());
        }
        hash = map.hashCode();
    }

    /** Goes up with every change. */
    synchronized long changes() { return changes; }

    /** The same number while the contents are the same. */
    synchronized int contents() { return hash; }

    // ------------------------------------------------------------ reading

    @Override public synchronized Map<String, ?> getAll() { return new HashMap<>(map); }
    @Override public synchronized String getString(String k, String d) { String v = (String) map.get(k); return v != null ? v : d; }
    @SuppressWarnings("unchecked")
    @Override public synchronized Set<String> getStringSet(String k, Set<String> d) { Set<String> v = (Set<String>) map.get(k); return v != null ? v : d; }
    @Override public synchronized int getInt(String k, int d) { Integer v = (Integer) map.get(k); return v != null ? v : d; }
    @Override public synchronized long getLong(String k, long d) { Long v = (Long) map.get(k); return v != null ? v : d; }
    @Override public synchronized float getFloat(String k, float d) { Float v = (Float) map.get(k); return v != null ? v : d; }
    @Override public synchronized boolean getBoolean(String k, boolean d) { Boolean v = (Boolean) map.get(k); return v != null ? v : d; }
    @Override public synchronized boolean contains(String k) { return map.containsKey(k); }

    /** (Held weakly, as Android's own are.) */
    @Override public void registerOnSharedPreferenceChangeListener(OnSharedPreferenceChangeListener l) { synchronized (this) { listeners.put(l, true); } }
    @Override public void unregisterOnSharedPreferenceChangeListener(OnSharedPreferenceChangeListener l) { synchronized (this) { listeners.remove(l); } }

    // ------------------------------------------------------------ writing

    @Override public Edit edit() { return new Edit(); }

    final class Edit implements Editor {
        private final Map<String, Object> mine = new HashMap<>(); // null: remove
        private boolean clear;

        @Override public Edit putString(String k, String v) { mine.put(k, v); return this; }
        @Override public Edit putStringSet(String k, Set<String> v) { mine.put(k, v == null ? null : new HashSet<>(v)); return this; }
        @Override public Edit putInt(String k, int v) { mine.put(k, v); return this; }
        @Override public Edit putLong(String k, long v) { mine.put(k, v); return this; }
        @Override public Edit putFloat(String k, float v) { mine.put(k, v); return this; }
        @Override public Edit putBoolean(String k, boolean v) { mine.put(k, v); return this; }
        @Override public Edit remove(String k) { mine.put(k, null); return this; }
        @Override public Edit clear() { clear = true; return this; }

        /** In memory now, on its way to the device straight after. */
        @Override public void apply() { tell(change(-1, false)); }

        /** The same, and waits until it's on the device. */
        @Override public boolean commit() { return commitIf(-1); }

        /** Only if nothing has changed since changes() gave this. Null if something has; otherwise whether it's on the device. */
        Boolean commitIf(long since) {
            boolean here = android.os.Looper.myLooper() == android.os.Looper.getMainLooper(); // the screen's thread writes it itself, rather than wait for another to; others never make it wait
            List<String> keys = change(since, here);
            if (keys == null) return null;
            boolean ok = recent.edit().commit(); // empty, but it waits for any before
            tell(keys);
            return ok;
        }

        private List<String> change(long since, boolean now) {
            synchronized (Store.this) {
                if (since >= 0 && since != changes) return null;
                if (clear) for (String k : map.keySet()) if (!mine.containsKey(k)) mine.put(k, null);
                List<String> keys = new ArrayList<>();
                Editor e = recent.edit();
                for (Map.Entry<String, Object> m : mine.entrySet()) {
                    String k = m.getKey();
                    Object v = m.getValue(), was = map.get(k);
                    if (v == null ? was == null : v.equals(was)) continue;
                    if (was != null) hash -= k.hashCode() ^ was.hashCode();
                    if (v == null) {
                        map.remove(k);
                        e.remove(k);
                        if (folding || whole.contains(k)) e.putBoolean(GONE + k, true);
                    } else {
                        map.put(k, v);
                        hash += k.hashCode() ^ v.hashCode();
                        put(e, k, v);
                        e.remove(GONE + k);
                    }
                    keys.add(k);
                }
                mine.clear();
                clear = false;
                if (!keys.isEmpty()) {
                    changes++;
                    if (now) e.commit(); else e.apply();
                }
                return keys;
            }
        }
    }

    @SuppressWarnings("unchecked")
    private static void put(Editor e, String k, Object v) {
        if (v instanceof String) e.putString(k, (String) v);
        else if (v instanceof Long) e.putLong(k, (Long) v);
        else if (v instanceof Integer) e.putInt(k, (Integer) v);
        else if (v instanceof Boolean) e.putBoolean(k, (Boolean) v);
        else if (v instanceof Float) e.putFloat(k, (Float) v);
        else e.putStringSet(k, (Set<String>) v);
    }

    private void tell(final List<String> keys) {
        if (keys == null || keys.isEmpty()) return;
        if (android.os.Looper.myLooper() != android.os.Looper.getMainLooper()) {
            Async.MAIN.post(new Runnable() { public void run() { tell(keys); } });
            return;
        }
        List<OnSharedPreferenceChangeListener> l;
        synchronized (this) { l = new ArrayList<>(listeners.keySet()); }
        for (String k : keys) for (OnSharedPreferenceChangeListener x : l) if (x != null) x.onSharedPreferenceChanged(this, k);
    }

    // ------------------------------------------------------------ putting the small file into the big one

    /**
     * Background thread. The big file is on the device, with everything in it, before anything is taken out of
     * the small one, so stopping anywhere in between loses nothing: the small one just says the same again.
     */
    void fold() {
        Map<String, ?> was;
        synchronized (this) {
            if (folding) return;
            was = recent.getAll();
            if (was.isEmpty()) return;
            folding = true;
        }
        try {
            Editor e = whole.edit();
            for (Map.Entry<String, ?> x : was.entrySet()) {
                if (x.getKey().startsWith(GONE)) e.remove(x.getKey().substring(1)); else put(e, x.getKey(), x.getValue());
            }
            if (!e.commit()) return;
            synchronized (this) { // what's changed again meanwhile stays
                Map<String, ?> now = recent.getAll();
                Editor r = recent.edit();
                for (Map.Entry<String, ?> x : was.entrySet()) if (x.getValue().equals(now.get(x.getKey()))) r.remove(x.getKey());
                r.apply();
            }
        } finally {
            synchronized (this) { folding = false; }
        }
    }
}
