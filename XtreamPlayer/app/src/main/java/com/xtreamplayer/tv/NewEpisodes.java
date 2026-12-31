package com.xtreamplayer.tv;

import android.content.Context;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * "New Episode": the series you watch or have as a favourite are looked at now and then, and an
 * episode that wasn't there last time puts a badge on the series. If you'd seen everything before
 * it, it goes into Continue Watching too. The badge goes once you've started it, or after two weeks.
 *
 * What's known about each series is kept on this device: b = the last episode known before (its
 * place, see rank), t = the last one there now, n = the new ones' ids, f = when they were found,
 * m = the provider's "last modified" and c = when it was looked at.
 */
final class NewEpisodes {
    private NewEpisodes() {}

    static final long DAY = 86400L, KEEP = 14 * DAY; // seconds
    private static final int MOST = 40;
    private static final java.util.concurrent.ExecutorService WORKER = java.util.concurrent.Executors.newSingleThreadExecutor();
    private static volatile long lastRun;
    private static volatile String lastNs;

    // ------------------------------------------------------------ is there one?

    private static String readFrom;
    private static Map<String, JSONObject> known = new HashMap<>();

    private static synchronized Map<String, JSONObject> known(Prefs p) {
        String s = p.raw().getString(p.ns() + "neweps", "{}");
        if (s.equals(readFrom)) return known;
        Map<String, JSONObject> m = new HashMap<>();
        try {
            JSONObject o = new JSONObject(s);
            for (java.util.Iterator<String> i = o.keys(); i.hasNext(); ) {
                String k = i.next();
                JSONObject r = o.optJSONObject(k);
                if (r != null) m.put(k, r);
            }
        } catch (Exception ignored) {
        }
        readFrom = s;
        return known = m;
    }

    /** True if this series (or this episode's series) has a new episode you haven't started. */
    static boolean has(Prefs p, Item it) {
        if (it == null) return false;
        boolean ep = Item.EPISODE.equals(it.type);
        if (!ep && !Item.SERIES.equals(it.type)) return false;
        JSONObject r = known(p).get(ep ? it.parentId : it.id);
        JSONArray n = fresh(r, System.currentTimeMillis() / 1000);
        for (int i = 0; n != null && i < n.length(); i++) if (unseen(p, n.optString(i))) return true;
        return false;
    }

    /** True if it's this very episode that's new. */
    static boolean is(Prefs p, Item ep) {
        if (ep == null || ep.parentId == null) return false;
        JSONArray n = fresh(known(p).get(ep.parentId), System.currentTimeMillis() / 1000);
        for (int i = 0; n != null && i < n.length(); i++) if (n.optString(i).equals(ep.id)) return unseen(p, ep.id);
        return false;
    }

    private static boolean unseen(Prefs p, String id) {
        Item x = new Item(Item.EPISODE, id, "");
        return !p.isWatched(x) && p.position(x) == 0;
    }

    private static JSONArray fresh(JSONObject r, long now) {
        return r == null || now - r.optLong("f") > KEEP ? null : r.optJSONArray("n");
    }

    // ------------------------------------------------------------ looking

    /** Where an episode comes in its series. */
    static long rank(Item ep) {
        int n;
        try { n = Integer.parseInt(ep.num.trim()); } catch (Exception e) { n = 0; }
        return Math.max(0, ep.season) * 100000L + n;
    }

    /**
     * What to remember about a series after looking at it (eps in order, specials left out).
     * @param was what was remembered before; null the first time, when everything there counts as
     *            known, except episodes that came out by themselves in the last week
     */
    static JSONObject look(JSONObject was, List<Item> eps, long modified, long now) throws Exception {
        long top = rank(eps.get(eps.size() - 1)), base, found;
        if (was == null) {
            int f = eps.size();
            while (f > 0 && eps.get(f - 1).added > now - 7 * DAY) f--;
            boolean apart = f > 0 && f < eps.size() && eps.get(f - 1).added > 0 && eps.get(f).added - eps.get(f - 1).added > DAY / 2;
            base = apart ? rank(eps.get(f - 1)) : top;
            found = apart ? now : 0;
        } else {
            long before = was.optLong("t");
            boolean more = top > before;
            boolean old = now - was.optLong("f") > KEEP;
            base = more && old ? before : was.optLong("b"); // the last new ones have had their time
            found = more ? now : was.optLong("f");
            top = Math.max(top, before); // one that went missing for a day isn't new when it's back
        }
        JSONArray n = new JSONArray();
        for (Item e : eps) if (rank(e) > base && n.length() < 30) n.put(e.id);
        return new JSONObject().put("b", base).put("t", top).put("f", found).put("m", modified).put("c", now).put("n", n);
    }

    /**
     * Looks at the series you follow: ones the provider has changed since last time, and any not
     * looked at for a day. At most every three hours, one at a time, in the background.
     * @param changed on the main thread, if a badge or Continue Watching changed
     */
    static void check(Context c, final XtreamApi api, final Prefs p, final Runnable changed) {
        final String ns = p.ns();
        long t = System.currentTimeMillis();
        if (ns.equals(lastNs) && t - lastRun < 3 * 3600_000L) return;
        lastRun = t;
        lastNs = ns;
        // The ones you follow: what you've watched most recently, then your favourites
        final Map<String, Item> follow = new LinkedHashMap<>();
        for (Item s : p.continueSeries()) follow.put(s.id, s);
        for (Item s : p.favs(Item.SERIES)) if (!follow.containsKey(s.id)) follow.put(s.id, s);
        if (follow.isEmpty()) return;
        WORKER.execute(new Runnable() {
            public void run() {
                android.os.Process.setThreadPriority(android.os.Process.THREAD_PRIORITY_BACKGROUND);
                Map<String, Long> modified = new HashMap<>();
                try {
                    List<Item> all = Repo.cached(Item.SERIES, null);
                    if (all == null && Repo.hasLibrary(api)) all = Repo.streams(api, Item.SERIES, null);
                    if (all != null) for (Item s : all) if (follow.containsKey(s.id)) modified.put(s.id, s.added);
                } catch (Exception ignored) {
                }
                Map<String, JSONObject> seen = new HashMap<>(known(p));
                final List<Item> next = new ArrayList<>();
                boolean any = false;
                int asked = 0;
                for (Item s : follow.values()) {
                    if (asked >= MOST || !p.ns().equals(ns)) break;
                    JSONObject was = seen.get(s.id);
                    long now = System.currentTimeMillis() / 1000, m = modified.containsKey(s.id) ? modified.get(s.id) : 0;
                    if (was != null && now - was.optLong("c") < DAY && was.optLong("m") == m) continue;
                    asked++;
                    Async.giveWay();
                    try {
                        Item like = new Item(Item.EPISODE, "", "");
                        like.parentId = s.id;
                        like.parentName = s.name;
                        like.parentIcon = s.icon;
                        like.tmdb = s.tmdb;
                        like.season = 1;
                        List<Item> eps = Episodes.following(api, like);
                        if (eps == null || eps.isEmpty()) continue;
                        JSONObject r = look(was, eps, m, now);
                        seen.put(s.id, r);
                        if (r.optLong("f") == now) {
                            any = true;
                            Item nx = upNext(p, eps, r.getJSONArray("n"));
                            if (nx != null) next.add(nx);
                        }
                        Thread.sleep(250);
                    } catch (Exception ignored) { // can't be reached just now: next time
                    }
                }
                if (asked == 0 || !p.ns().equals(ns)) return;
                JSONObject out = new JSONObject();
                try { for (String id : seen.keySet()) if (follow.containsKey(id)) out.put(id, seen.get(id)); } catch (Exception ignored) { }
                final String save = out.toString();
                final boolean tell = any;
                Async.MAIN.post(new Runnable() {
                    public void run() {
                        if (!p.ns().equals(ns)) return; // switched account meanwhile
                        p.raw().edit().putString(ns + "neweps", save).apply();
                        for (int i = next.size() - 1; i >= 0; i--) p.markUpNext(next.get(i)); // the one watched last ends up first
                        if (tell && changed != null) changed.run();
                    }
                });
            }
        });
    }

    /** The first new one, if you'd watched the one before it and have nothing of this series on the go. */
    private static Item upNext(Prefs p, List<Item> eps, JSONArray fresh) {
        for (Item cw : p.continueWatching()) if (eps.get(0).parentId.equals(cw.parentId)) return null;
        for (int i = 1; i < eps.size(); i++) {
            if (!eps.get(i).id.equals(fresh.optString(0))) continue;
            return p.isWatched(eps.get(i - 1)) && unseen(p, eps.get(i).id) ? eps.get(i) : null;
        }
        return null;
    }
}
