package com.xtreamplayer.tv;

import android.content.Context;
import android.content.SharedPreferences;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * Cross-device sync: favourites, resume points, Continue Watching, watched, queue, hidden and
 * renamed categories, picture shape and audio sync, shared with your other YM Player devices
 * that use the same login. Format and encryption: SyncCore. Server: Supabase (two functions).
 *
 * Runs after a change (a few seconds later, so many changes become one), while playing (every
 * 20 seconds at most), whenever the app comes to the front, and every 30 seconds while it's open.
 */
final class Sync {
    private Sync() {}

    static final String URL = "https://lqvwqqfdolxkthdqsnct.supabase.co";
    /** The public ("publishable") key: it can only call the two sync functions. */
    static final String KEY = "sb_publishable_PiM4D3uKIbWhVDd4AzL5Vw_QX8f9J8u";

    /** The maps this app keeps (all of them on the TV). */
    static final List<String> MAPS = Arrays.asList(SyncCore.MAPS);
    private static final String[] TYPES = {Item.LIVE, Item.MOVIE, Item.SERIES};

    interface Listener { void changed(); }

    private static final ExecutorService ONE = Executors.newSingleThreadExecutor(Async.behind("sync"));
    private static final Set<Listener> LISTENERS = new HashSet<>();
    private static Context app;
    private static boolean running, again;
    private static Runnable pending;
    private static long pendingAt;
    private static volatile long quietUntil; // our own writes don't count as changes
    private static SharedPreferences.OnSharedPreferenceChangeListener watcher; // kept: prefs only hold it weakly

    static boolean configured() { return !URL.isEmpty() && !KEY.isEmpty(); }

    // ================================================================ starting, scheduling

    /** Once, at launch: syncs after this device's own changes. */
    static void start(Context c) {
        if (app != null) return;
        app = c.getApplicationContext();
        final Prefs p = new Prefs(app);
        watcher = new SharedPreferences.OnSharedPreferenceChangeListener() {
            public void onSharedPreferenceChanged(SharedPreferences sp, String k) {
                if (k == null || System.currentTimeMillis() < quietUntil) return;
                if (isSetting(k)) { soon(4000); return; } // subtitle style, languages, Home rows
                String n = p.ns(), rest;
                if (!n.isEmpty()) {
                    if (!k.startsWith(n)) return;
                    rest = k.substring(n.length());
                } else {
                    if (Prefs.prefixed(k)) return;
                    rest = k;
                }
                if (rest.startsWith("pos_") && !sp.contains(k)) soon(4000); // removed from Continue Watching
                else if (rest.startsWith("pos_") || rest.startsWith("dur_")) later();
                else if (isSynced(rest)) soon(4000);
            }
        };
        p.raw().registerOnSharedPreferenceChangeListener(watcher);
        Async.MAIN.postDelayed(new Runnable() {
            public void run() {
                if (foreground && !holdingOff()) now(); // another device's changes show within half a minute
                Async.MAIN.postDelayed(this, 30000);
            }
        }, 30000);
    }

    // ================================================================ settings shared too (not per account)

    private static final String[] INT_SETTINGS = {"sub_size", "sub_color", "sub_bg_opacity"};
    private static final String[] STR_SETTINGS = {"sub_lang", "audio_lang"};

    private static boolean isSetting(String k) {
        if (!k.startsWith("sub_") && !k.startsWith("home_") && !k.equals("audio_lang")) return false; // (asked about every change)
        return Arrays.asList(INT_SETTINGS).contains(k) || Arrays.asList(STR_SETTINGS).contains(k) || k.equals("sub_bg")
                || (k.startsWith("home_") && Arrays.asList(Prefs.HOME_KEYS).contains(k.substring(5)));
    }

    /** Only ones set on this device (a default here mustn't replace a choice made on another device). */
    private static JSONObject readSettings(Map<String, ?> all) throws Exception {
        JSONObject out = new JSONObject();
        List<String> names = new ArrayList<>(Arrays.asList(INT_SETTINGS));
        names.addAll(Arrays.asList(STR_SETTINGS));
        names.add("sub_bg");
        for (String h : Prefs.HOME_KEYS) names.add("home_" + h);
        for (String k : names) if (all.get(k) != null) out.put(k, new JSONObject().put("v", all.get(k)));
        return out;
    }

    private static void writeSettings(SharedPreferences.Editor e, JSONObject next, JSONObject prev) {
        if (next == null) return;
        for (String k : SyncCore.keys(next)) {
            if (!isSetting(k)) continue;
            Object v = next.optJSONObject(k) == null ? null : next.optJSONObject(k).opt("v");
            if (v == null) continue;
            JSONObject p = prev == null ? null : prev.optJSONObject(k);
            if (p != null && String.valueOf(p.opt("v")).equals(String.valueOf(v))) continue;
            if (v instanceof Boolean) e.putBoolean(k, (Boolean) v);
            else if (v instanceof Number) e.putInt(k, ((Number) v).intValue());
            else e.putString(k, String.valueOf(v));
        }
    }

    private static boolean isSynced(String k) {
        return k.startsWith("fav_") || k.startsWith("favcat_") || k.startsWith("hide_") || k.startsWith("show_cat_")
                || k.startsWith("catname_") || k.startsWith("pic_") || k.startsWith("adelay_") || k.startsWith("hist_")
                || k.equals("watched") || k.equals("queue") || k.equals("upnext") || k.equals("rec_block");
    }

    /** A sync in a few seconds (replacing one already waiting). */
    static void soon(long ms) {
        if (app == null) return;
        if (pending != null) Async.MAIN.removeCallbacks(pending);
        pending = new Runnable() { public void run() { pending = null; if (!holdingOff()) now(); } };
        pendingAt = System.currentTimeMillis() + ms;
        Async.MAIN.postDelayed(pending, ms);
    }

    /** Within 20 seconds, without putting off a sync already waiting (resume points while playing). */
    static void later() {
        if (pending != null) return;
        soon(20000);
    }

    private static volatile boolean foreground;

    /** The app came to the front: get what other devices changed straight away. */
    static void resumed() {
        foreground = true;
        soon(300);
    }

    /** The app went to the back: send what's changed here now. */
    static void left() {
        foreground = false;
        now();
        Async.QUIET.execute(new Runnable() { public void run() { Store.of(app).fold(); } }); // nobody's waiting for the big file now
    }

    static void addListener(Listener l) { LISTENERS.add(l); }
    static void removeListener(Listener l) { LISTENERS.remove(l); }

    /** After a failure, automatic syncs wait longer each time (a minute, two… up to ten): a server in trouble isn't helped by being asked over and over. */
    private static volatile int fails;
    private static volatile long failedAt;
    private static volatile boolean serverTrouble;
    private static boolean holdingOff() {
        return fails > 0 && System.currentTimeMillis() - failedAt < Math.min(600_000L, 30_000L << Math.min(5, fails));
    }

    /** Sync now (or straight after the one running). Main thread. */
    static void now() {
        now(null);
    }

    static void now(final Runnable done) {
        if (app == null) return;
        if (pending != null) { Async.MAIN.removeCallbacks(pending); pending = null; }
        if (running) { again = true; if (done != null) Async.MAIN.postDelayed(done, 3000); return; }
        running = true;
        Async.runOn(ONE, new Async.Work<Boolean>() {
            public Boolean run() throws Exception { return once(app); }
        }, new Async.Done<Boolean>() {
            public void done(Boolean changed, Exception e) {
                running = false;
                if (changed != null && changed) {
                    for (Listener l : new ArrayList<>(LISTENERS)) {
                        try { l.changed(); } catch (Exception ignored) {}
                    }
                }
                if (done != null) done.run();
                if (again) { again = false; now(); }
            }
        });
    }

    // ================================================================ status (Settings)

    private static SharedPreferences store(Context c) { return c.getSharedPreferences("sync", Context.MODE_PRIVATE); }

    /** When it last went well or didn't: a small file of its own, as the other one holds everything last synced. */
    private static SharedPreferences times(Context c) { return c.getSharedPreferences("sync_at", Context.MODE_PRIVATE); }

    private static volatile String okFor; // the last time it went well, for whom, and when that was last written down
    private static volatile long okAt, okSaved;

    private static void went(Context c, String n, boolean did) {
        long t = System.currentTimeMillis();
        boolean note = did || !n.equals(okFor) || !foreground || t - okSaved > 10 * 60_000L; // not every half a minute
        okFor = n;
        okAt = t;
        fails = 0;
        if (!note) return;
        okSaved = t;
        times(c).edit().putLong(n + "ok_at", t).commit();
    }

    private static long okAt(Context c, String n) {
        long t = Math.max(times(c).getLong(n + "ok_at", 0), store(c).getLong(n + "ok_at", 0)); // (the second: as earlier versions kept it)
        return n.equals(okFor) ? Math.max(t, okAt) : t;
    }

    static Long lastOk() {
        if (app == null) return null;
        long t = okAt(app, new Prefs(app).ns());
        return t == 0 ? null : t;
    }

    /** "Synced 2 min ago", or why it isn't. */
    static String label(Context c) {
        Prefs p = new Prefs(c);
        if (!configured()) return "Not set up in this version";
        if (!p.syncEnabled()) return "Off";
        long ok = okAt(c, p.ns()), fail = Math.max(times(c).getLong(p.ns() + "fail_at", 0), store(c).getLong(p.ns() + "fail_at", 0));
        if (fail > ok) return serverTrouble ? "The sync server is having trouble. Trying again soon" : "Couldn't reach the sync server";
        if (ok == 0) return "Not synced yet";
        long min = (System.currentTimeMillis() - ok) / 60000;
        if (min < 1) return "Synced just now";
        if (min < 60) return "Synced " + min + " min ago";
        return "Synced " + (min / 60) + " h ago";
    }

    /** Goes up when an account is added or removed: a sync running meanwhile writes nothing more. */
    private static int forgotten;

    /**
     * An account has been removed, or added: what was last synced under this prefix isn't its own. (The first
     * account always has the same one: signed out and in again, everything would count as taken off, and go
     * online and on every other device too.)
     */
    static void forget(String n) {
        synchronized (Sync.class) {
            forgotten++;
            settled = null;
            okFor = null;
            if (app != null) times(app).edit().remove(n + "ok_at").remove(n + "fail_at").apply();
            if (app != null) store(app).edit().remove(n + "shadow").remove(n + "keys").remove(n + "ok_at").remove(n + "fail_at").apply();
        }
    }

    private static boolean gone(Prefs p, String n, int since) {
        return forgotten != since || !p.ns().equals(n) || !p.hasAccount();
    }

    // ================================================================ one sync

    /**
     * A sync that found nothing to do, here or online. The second time in a row, with the same things here, the same
     * answer from the server and no removal's time up yet, it's settled: the next wouldn't find anything either.
     */
    private static final class Settled {
        final String n, id;
        final long changes, at, until;
        final int length, hash;
        boolean sure;

        Settled(String n, String id, long changes, String answer, long at, long until) {
            this.n = n; this.id = id; this.changes = changes; this.at = at; this.until = until;
            length = answer.length();
            hash = answer.hashCode();
        }

        boolean still(String n, String id, long changes, String answer, long now) {
            return this.n.equals(n) && this.id.equals(id) && this.changes == changes && now >= at && now <= until
                    && length == answer.length() && hash == answer.hashCode();
        }
    }
    private static volatile Settled settled;

    private static boolean once(Context c) throws Exception {
        Prefs p = new Prefs(c);
        final int since;
        synchronized (Sync.class) { since = forgotten; }
        if (!configured() || !p.syncEnabled() || !p.hasAccount()) return false;
        String n = p.ns();
        SharedPreferences s = store(c);
        Store mine = p.raw();
        try {
            String[] keys = keysFor(p, s, n, since);
            byte[] key = SyncCore.unhex(keys[1]);
            int conflicts = 0;
            for (int attempt = 0; attempt < 6 && conflicts < 3; attempt++) {
                if (gone(p, n, since)) return false; // switched account or signed out meanwhile
                String answer = rpc("ym_sync_get", new JSONObject().put("p_id", keys[0]));
                if (gone(p, n, since)) return false;
                Settled was = settled;
                if (was != null && was.sure && was.still(n, keys[0], mine.changes(), answer, System.currentTimeMillis())) { went(c, n, false); return false; }
                String sh = s.getString(n + "shadow", null);
                JSONObject shadow = sh == null ? null : new JSONObject(sh);
                long at;
                Map<String, ?> all;
                synchronized (mine) { at = mine.changes(); all = mine.getAll(); } // everything here as of one moment
                JSONObject prev = readLocal(n, all);
                long now = System.currentTimeMillis();
                JSONObject local = SyncCore.stamp(prev, shadow, now, MAPS);
                JSONArray rows = new JSONArray(answer);
                JSONObject row = rows.length() > 0 ? rows.getJSONObject(0) : null;
                JSONObject remote = null;
                if (row != null) {
                    try {
                        remote = new JSONObject(SyncCore.decrypt(key, row.getString("data")));
                    } catch (Exception ignored) {
                        remote = null; // not readable with this key: replaced
                    }
                }
                Object[] m = SyncCore.merge(local, remote == null ? SyncCore.emptyDoc() : remote, now);
                JSONObject doc = (JSONObject) m[0];
                boolean dirty = remote == null || (Boolean) m[1];
                if (gone(p, n, since)) return false;
                if (dirty) {
                    JSONObject body = new JSONObject().put("p_id", keys[0]).put("p_data", SyncCore.encrypt(key, doc.toString(), null))
                            .put("p_version", row == null ? 0 : row.optLong("version"));
                    String v = rpc("ym_sync_put", body).trim();
                    if (v.isEmpty() || v.equals("null")) { conflicts++; continue; } // another device saved first: merge with theirs
                }
                JSONObject next = SyncCore.toState(doc);
                Boolean changed;
                synchronized (Sync.class) { // signing out comes before all of this, or after it
                    if (gone(p, n, since)) return false;
                    changed = writeLocal(p, n, next, prev, all, at);
                    if (changed != null) {
                        String text = doc.toString();
                        // (commit: a screen being left would otherwise wait for this big file)
                        if (!text.equals(sh)) s.edit().putString(n + "shadow", text).commit();
                    }
                }
                if (changed == null) continue; // you changed something while this was going on: again, with that in it
                boolean quiet = !dirty && !changed;
                if (quiet) {
                    Settled x = new Settled(n, keys[0], at, answer, now, SyncCore.keepsUntil(doc));
                    x.sure = was != null && was.still(n, keys[0], at, answer, now);
                    settled = x;
                } else settled = null;
                went(c, n, !quiet);
                return changed;
            }
            if (conflicts < 3) { // you're still changing things: once you've finished
                Async.MAIN.post(new Runnable() { public void run() { soon(4000); } });
                return false;
            }
        } catch (Exception e) {
            android.util.Log.w("YMSync", "sync failed", e);
            serverTrouble = String.valueOf(e.getMessage()).contains("HTTP 5") || e instanceof java.net.SocketTimeoutException;
        }
        fails++;
        failedAt = System.currentTimeMillis();
        times(c).edit().putLong(n + "fail_at", System.currentTimeMillis()).commit();
        return false;
    }

    private static String[] keysFor(Prefs p, SharedPreferences s, String n, int since) throws Exception {
        String fp = SyncCore.sha256Hex(p.server() + "\n" + p.user() + "\n" + p.pass());
        String saved = s.getString(n + "keys", null);
        if (saved != null) {
            String[] parts = saved.split(",");
            if (parts.length == 3 && parts[0].equals(fp)) return new String[]{parts[1], parts[2]};
        }
        String[] k = SyncCore.deriveKeys(p.server(), p.user(), p.pass());
        synchronized (Sync.class) { if (!gone(p, n, since)) s.edit().putString(n + "keys", fp + "," + k[0] + "," + k[1]).commit(); }
        return k;
    }

    private static String rpc(String fn, JSONObject body) throws Exception {
        HttpURLConnection c = (HttpURLConnection) new URL(URL + "/rest/v1/rpc/" + fn).openConnection();
        boolean read = false;
        try {
            c.setConnectTimeout(15000);
            c.setReadTimeout(30000);
            c.setRequestMethod("POST");
            c.setDoOutput(true);
            c.setRequestProperty("apikey", KEY);
            if (KEY.startsWith("eyJ")) c.setRequestProperty("Authorization", "Bearer " + KEY);
            c.setRequestProperty("Content-Type", "application/json");
            byte[] out = body.toString().getBytes("UTF-8");
            try (OutputStream os = c.getOutputStream()) { os.write(out); }
            int code = c.getResponseCode();
            if (code >= 400) throw new java.io.IOException("sync " + fn + ": HTTP " + code);
            try (InputStream in = c.getInputStream()) {
                ByteArrayOutputStream b = new ByteArrayOutputStream();
                byte[] buf = new byte[16384];
                int r;
                while ((r = in.read(buf)) > 0) b.write(buf, 0, r);
                read = true;
                return b.toString("UTF-8");
            }
        } finally {
            if (!read) c.disconnect(); // otherwise it's left open for the next one: setting up a secure connection is most of the work
        }
    }

    // ================================================================ this device's data <-> the shared format

    /** Keys of the current account without its prefix (the first account's have none: skip others' "a123_…"). */
    private static List<String> accountKeys(String n, Map<String, ?> all) {
        List<String> out = new ArrayList<>();
        for (String k : all.keySet()) {
            if (n.isEmpty()) { if (!Prefs.prefixed(k)) out.add(k); }
            else if (k.startsWith(n)) out.add(k.substring(n.length()));
        }
        return out;
    }

    private static Set<String> strSet(Object v) {
        Set<String> out = new HashSet<>();
        if (v instanceof Set) for (Object x : (Set<?>) v) out.add(String.valueOf(x));
        else {
            JSONArray a = SyncCore.arr(v == null ? "[]" : String.valueOf(v));
            for (int i = 0; i < a.length(); i++) out.add(a.optString(i));
        }
        return out;
    }

    private static JSONArray arr(Map<String, ?> all, String k) {
        Object v = all.get(k);
        return SyncCore.arr(v == null ? "[]" : (String) v);
    }

    private static long num(Object v) {
        if (v instanceof Number) return ((Number) v).longValue();
        try { return Long.parseLong(String.valueOf(v)); } catch (Exception e) { return 0; }
    }

    /** @param all everything saved, as of one moment */
    static JSONObject readLocal(String n, Map<String, ?> all) throws Exception {
        JSONObject st = new JSONObject();
        for (String m : MAPS) st.put(m, new JSONObject());
        JSONObject hist = new JSONObject();
        st.put("hist", hist);
        JSONObject items = new JSONObject();
        for (String kind : new String[]{"live", "vod"}) {
            JSONArray a = arr(all, n + "hist_" + kind);
            for (int i = 0; i < a.length(); i++) {
                JSONObject it = a.optJSONObject(i);
                if (it == null) continue;
                String k = it.optString("type") + ":" + it.optString("id");
                hist.put(k, new JSONObject().put("o", i).put("i", it));
                items.put(k, it);
            }
        }
        for (String k : accountKeys(n, all)) {
            Object v = all.get(n + k);
            if (k.startsWith("pos_")) {
                String ik = k.substring(4);
                long pos = num(v);
                if (pos <= 0) continue;
                JSONObject e = new JSONObject().put("p", pos).put("d", num(all.get(n + "dur_" + ik)));
                if (items.has(ik)) e.put("i", items.get(ik));
                st.getJSONObject("pos").put(ik, e);
            } else if (k.startsWith("catname_")) {
                String rest = k.substring(8);
                int u = rest.indexOf('_');
                String name = v == null ? "" : String.valueOf(v);
                if (u > 0 && !name.isEmpty()) st.getJSONObject("catname").put(rest.substring(0, u) + ":" + rest.substring(u + 1), new JSONObject().put("n", name));
            } else if (k.startsWith("pic_")) {
                long mode = num(v);
                if (mode > 0) st.getJSONObject("pic").put(k.substring(4), new JSONObject().put("m", mode));
            } else if (k.startsWith("adelay_")) {
                long ms = num(v);
                if (ms == 0) continue;
                String rest = k.substring(7);
                String ck;
                if (rest.startsWith("series_")) ck = rest; // a whole series ("series_<id>")
                else {
                    int u = rest.indexOf('_');
                    if (u <= 0) continue;
                    ck = rest.substring(0, u) + ":" + rest.substring(u + 1);
                }
                st.getJSONObject("adelay").put(ck, new JSONObject().put("ms", ms));
            }
        }
        for (String k : strSet(all.get(n + "upnext"))) st.getJSONObject("up").put(k, items.has(k) ? new JSONObject().put("i", items.get(k)) : new JSONObject());
        for (String k : strSet(all.get(n + "watched"))) st.getJSONObject("watched").put(k, new JSONObject());
        for (String k : strSet(all.get(n + "rec_block"))) st.getJSONObject("recblock").put(k, new JSONObject());
        JSONArray tags = arr(all, n + "hide_tags");
        for (int i = 0; i < tags.length(); i++) st.getJSONObject("hidetag").put(tags.optString(i), new JSONObject());
        for (String type : TYPES) {
            JSONArray f = arr(all, n + "fav_" + type);
            for (int i = 0; i < f.length(); i++) {
                JSONObject it = f.optJSONObject(i);
                if (it == null) continue;
                it.put("type", type);
                st.getJSONObject("fav").put(type + ":" + it.optString("id"), new JSONObject().put("o", i).put("i", it));
            }
            String[][] lists = {{"favcat", "favcat_"}, {"hidecat", "hide_cat_"}, {"showcat", "show_cat_"}};
            for (String[] l : lists) {
                JSONArray a = arr(all, n + l[1] + type);
                for (int i = 0; i < a.length(); i++) st.getJSONObject(l[0]).put(type + ":" + a.optString(i), new JSONObject());
            }
        }
        JSONArray q = arr(all, n + "queue");
        for (int i = 0; i < q.length(); i++) {
            JSONObject it = q.optJSONObject(i);
            if (it != null) st.getJSONObject("queue").put(it.optString("type") + ":" + it.optString("id"), new JSONObject().put("o", i).put("i", it));
        }
        st.put("settings", readSettings(all));
        return st;
    }

    private static List<String> sortedKeys(final JSONObject m) {
        List<String> ks = SyncCore.keys(m);
        java.util.Collections.sort(ks, (a, b) -> Long.compare(m.optJSONObject(a).optLong("o"), m.optJSONObject(b).optLong("o")));
        return ks;
    }

    private static String typeOf(String k) { int i = k.indexOf(':'); return i < 0 ? "" : k.substring(0, i); }
    private static String idOf(String k) { return k.substring(k.indexOf(':') + 1); }

    /** The favourites of one type as they're saved. */
    private static String favText(JSONObject favs, String type) throws Exception {
        JSONArray a = new JSONArray();
        for (String k : sortedKeys(favs)) if (typeOf(k).equals(type)) a.put(favs.getJSONObject(k).opt("i"));
        return a.toString();
    }

    /**
     * Writes what differs between next and prev (what readLocal gave of `all`). True if anything changed; null, and
     * nothing written, if something here has changed since (at: Store.changes() then), or that would be lost.
     */
    static Boolean writeLocal(Prefs p, String n, JSONObject next, JSONObject prev, Map<String, ?> all, long at) throws Exception {
        Store.Edit e = p.raw().edit();
        boolean filters = false;
        List<String> diff = new ArrayList<>();
        for (String m : MAPS) if (!SyncCore.sameMap(m, next.optJSONObject(m), prev.optJSONObject(m))) diff.add(m);
        if (!SyncCore.sameMap("hist", next.optJSONObject("hist"), prev.optJSONObject("hist"))) diff.add("hist");
        // Favourites are numbered per type here and all together online, so their numbers say little: the lists
        // themselves do. (Taken as changed, they were written again, and Home made again, at every sync.)
        if (diff.contains("fav")) {
            boolean same = true;
            JSONObject f = next.optJSONObject("fav") == null ? new JSONObject() : next.optJSONObject("fav");
            for (String type : TYPES) same &= favText(f, type).equals(all.get(n + "fav_" + type) == null ? "[]" : all.get(n + "fav_" + type));
            if (same) diff.remove("fav");
        }
        if (diff.isEmpty()) return p.raw().changes() == at ? Boolean.FALSE : null;
        for (String m : diff) {
            JSONObject nx = next.optJSONObject(m), pv = prev.optJSONObject(m);
            if (nx == null) nx = new JSONObject();
            if (pv == null) pv = new JSONObject();
            switch (m) {
                case "pos":
                    for (String k : SyncCore.keys(pv)) if (!nx.has(k)) e.remove(n + "pos_" + k);
                    for (String k : SyncCore.keys(nx)) {
                        JSONObject x = nx.getJSONObject(k);
                        e.putLong(n + "pos_" + k, x.optLong("p"));
                        if (x.optLong("d") > 0) e.putLong(n + "dur_" + k, x.optLong("d"));
                    }
                    break;
                case "up": e.putStringSet(n + "upnext", new HashSet<>(SyncCore.keys(nx))); break;
                case "watched": e.putStringSet(n + "watched", new HashSet<>(SyncCore.keys(nx))); break;
                case "recblock": e.putStringSet(n + "rec_block", new HashSet<>(SyncCore.keys(nx))); break;
                case "hidetag": e.putString(n + "hide_tags", new JSONArray(SyncCore.keys(nx)).toString()); filters = true; break;
                case "fav":
                    for (String type : TYPES) e.putString(n + "fav_" + type, favText(nx, type));
                    break;
                case "favcat": case "hidecat": case "showcat": {
                    String pre = m.equals("favcat") ? "favcat_" : m.equals("hidecat") ? "hide_cat_" : "show_cat_";
                    if (!m.equals("favcat")) filters = true;
                    for (String type : TYPES) {
                        JSONArray a = new JSONArray();
                        for (String k : SyncCore.keys(nx)) if (typeOf(k).equals(type)) a.put(idOf(k));
                        e.putString(n + pre + type, a.toString());
                    }
                    break;
                }
                case "catname":
                    filters = true;
                    for (String k : SyncCore.keys(pv)) if (!nx.has(k)) e.remove(n + "catname_" + typeOf(k) + "_" + idOf(k));
                    for (String k : SyncCore.keys(nx)) e.putString(n + "catname_" + typeOf(k) + "_" + idOf(k), nx.getJSONObject(k).optString("n"));
                    break;
                case "queue": {
                    JSONArray a = new JSONArray();
                    for (String k : sortedKeys(nx)) a.put(nx.getJSONObject(k).opt("i"));
                    e.putString(n + "queue", a.toString());
                    break;
                }
                case "pic":
                    for (String k : SyncCore.keys(pv)) if (!nx.has(k)) e.remove(n + "pic_" + k);
                    for (String k : SyncCore.keys(nx)) e.putInt(n + "pic_" + k, (int) nx.getJSONObject(k).optLong("m"));
                    break;
                case "adelay":
                    for (String k : SyncCore.keys(pv)) if (!nx.has(k)) e.remove(n + "adelay_" + adelayKey(k));
                    for (String k : SyncCore.keys(nx)) e.putInt(n + "adelay_" + adelayKey(k), (int) nx.getJSONObject(k).optLong("ms"));
                    break;
                case "settings":
                    writeSettings(e, nx, pv);
                    break;
                case "hist":
                    for (String kind : new String[]{"live", "vod"}) {
                        JSONArray a = new JSONArray();
                        for (String k : sortedKeys(nx)) if (typeOf(k).equals(Item.LIVE) == kind.equals("live")) a.put(nx.getJSONObject(k).opt("i"));
                        e.putString(n + "hist_" + kind, a.toString());
                    }
                    break;
            }
        }
        quietUntil = System.currentTimeMillis() + 2000;
        if (e.commitIf(at) == null) { quietUntil = 0; return null; }
        if (filters) Filters.changed();
        return true;
    }

    /** "series_12" → "series_12"; "movie:5" → "movie_5" (Prefs' audio sync keys). */
    private static String adelayKey(String k) {
        return k.startsWith("series_") ? k : typeOf(k) + "_" + idOf(k);
    }
}
