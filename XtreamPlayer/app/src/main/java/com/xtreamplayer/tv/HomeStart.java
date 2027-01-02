package com.xtreamplayer.tv;

import android.content.Context;
import android.view.View;
import android.widget.LinearLayout;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.util.ArrayList;
import java.util.List;

/**
 * Home is there at once, as Netflix's is. The rows that have to be worked out (Top 10, Because You Watched,
 * Recently Added) are kept per account as Home last showed them, so it can be built before the library has been
 * read or the network has answered; and while the logo shows, the pictures of its first screens are got ready.
 */
final class HomeStart {
    private HomeStart() {}

    static final class Rows {
        List<Item> newMovies, newSeries, topMovies, topSeries;
        List<Recs.Row> recs;
    }

    /** As last read or kept: whose, which countries and categories were hidden then, and what. */
    private static String who, hid, text;
    private static Rows rows;
    private static boolean warmed;
    private static final java.util.IdentityHashMap<Object, Boolean> STALE = new java.util.IdentityHashMap<>();

    private static String who(XtreamApi api) { return api.base + "|" + api.user; }

    /** What's hidden decides what may be in them. */
    private static String hidden(Prefs p) {
        StringBuilder b = new StringBuilder();
        for (String k : new String[]{"hide_tags", "hide_cat_movie", "hide_cat_series", "show_cat_movie", "show_cat_series"}) {
            java.util.TreeSet<String> s = new java.util.TreeSet<>(p.names(p.ns() + k)); // in any order
            b.append(k).append(s);
        }
        return b.toString();
    }

    // ------------------------------------------------------------ kept

    /** Home's rows as they were last time, or null (a first run). Any left from before you hid something are left out. */
    static synchronized Rows rows(XtreamApi api, Prefs p) {
        String me = who(api), hide = hidden(p);
        if (!me.equals(who)) {
            who = me;
            rows = null;
            text = null;
            File f = Repo.homeFile(api);
            try (FileInputStream in = new FileInputStream(f)) {
                byte[] b = new byte[(int) f.length()];
                int n = 0, r;
                while (n < b.length && (r = in.read(b, n, b.length - n)) > 0) n += r;
                String s = new String(b, 0, n, "UTF-8");
                JSONObject o = new JSONObject(s);
                rows = from(o);
                hid = o.optString("hidden");
                text = s;
            } catch (Exception none) { /* built as they come, this once */ }
        }
        if (rows == null) return null;
        Rows out = new Rows();
        out.topMovies = rows.topMovies;
        out.topSeries = rows.topSeries;
        if (hide.equals(hid)) {
            out.newMovies = rows.newMovies;
            out.newSeries = rows.newSeries;
            out.recs = rows.recs;
        }
        return out;
    }

    /** Main thread: Home's rows have changed. Written in the background, and only if they really have. */
    static void keep(XtreamApi api, Prefs p, List<Item> newMovies, List<Item> newSeries, List<Item> topMovies, List<Item> topSeries, List<Recs.Row> recs) {
        final Rows r = new Rows();
        r.newMovies = newMovies;
        r.newSeries = newSeries;
        r.topMovies = topMovies;
        r.topSeries = topSeries;
        r.recs = recs;
        final String me = who(api), hide = hidden(p);
        final File f = Repo.homeFile(api);
        final String was;
        synchronized (HomeStart.class) {
            was = me.equals(who) ? text : null;
            if (me.equals(who) && rows != null && !hide.equals(hid)) { // you've hidden something since: lists made before that aren't kept
                for (Object o : new Object[]{rows.newMovies, rows.newSeries, rows.recs}) if (o != null) STALE.put(o, true);
            }
            if (STALE.containsKey(newMovies)) r.newMovies = null;
            if (STALE.containsKey(newSeries)) r.newSeries = null;
            if (STALE.containsKey(recs)) r.recs = null;
            who = me;
            rows = r;
            hid = hide;
        }
        if (f == null) return;
        Async.QUIET.execute(new Runnable() {
            public void run() {
                try {
                    String s = to(r).put("hidden", hide).toString();
                    if (s.equals(was)) return;
                    File tmp = new File(f.getPath() + ".tmp");
                    try (FileOutputStream out = new FileOutputStream(tmp)) { out.write(s.getBytes("UTF-8")); }
                    synchronized (HomeStart.class) { // signing out takes it away before this, or after
                        if (rows == r && tmp.renameTo(f)) text = s; // (not if you've signed out, or there's something newer)
                        else tmp.delete();
                    }
                } catch (Exception full) { /* worked out again next time */ }
            }
        });
    }

    /** Signed out, or another account: nothing of the last one's is kept in memory, or written any more. */
    static synchronized void forget() {
        who = null;
        rows = null;
        text = null;
    }

    static JSONObject to(Rows r) throws Exception {
        JSONObject o = new JSONObject().put("newMovies", list(r.newMovies)).put("newSeries", list(r.newSeries))
                .put("topMovies", list(r.topMovies)).put("topSeries", list(r.topSeries));
        if (r.recs == null) return o;
        JSONArray a = new JSONArray();
        for (Recs.Row x : r.recs) a.put(new JSONObject().put("title", x.title).put("key", x.sourceKey).put("name", x.sourceName).put("items", list(x.items)));
        return o.put("recs", a);
    }

    static Rows from(JSONObject o) throws Exception {
        Rows r = new Rows();
        r.newMovies = items(o.optJSONArray("newMovies"));
        r.newSeries = items(o.optJSONArray("newSeries"));
        r.topMovies = items(o.optJSONArray("topMovies"));
        r.topSeries = items(o.optJSONArray("topSeries"));
        JSONArray a = o.optJSONArray("recs");
        if (a == null) return r;
        r.recs = new ArrayList<>();
        for (int i = 0; i < a.length(); i++) {
            JSONObject x = a.getJSONObject(i);
            Recs.Row row = new Recs.Row(x.getString("title"), items(x.getJSONArray("items")));
            row.sourceKey = x.isNull("key") ? null : x.optString("key");
            row.sourceName = x.isNull("name") ? null : x.optString("name");
            r.recs.add(row);
        }
        return r;
    }

    private static JSONArray list(List<Item> l) {
        if (l == null) return null;
        JSONArray a = new JSONArray();
        for (Item it : l) a.put(it.toJson());
        return a;
    }

    private static List<Item> items(JSONArray a) throws Exception {
        if (a == null) return null;
        List<Item> l = new ArrayList<>();
        for (int i = 0; i < a.length(); i++) l.add(Item.fromJson(a.getJSONObject(i)));
        return l;
    }

    // ------------------------------------------------------------ ahead of Home

    /** Once, as the app opens: reads the rows and gets the pictures (and the first cards' details) Home will show first. */
    static synchronized void warm(final Context c) {
        if (warmed) return;
        warmed = true;
        final Context app = c.getApplicationContext() == null ? c : c.getApplicationContext();
        Pictures.init(app);
        Repo.init(app);
        app.registerComponentCallbacks(new android.content.ComponentCallbacks2() {
            public void onTrimMemory(int level) { ImageLoader.trim(level); }
            public void onLowMemory() { ImageLoader.trim(TRIM_MEMORY_RUNNING_CRITICAL); }
            public void onConfigurationChanged(android.content.res.Configuration n) { }
        });
        Async.behind("home-ahead", 2).newThread(new Runnable() {
            public void run() {
                try { ahead(app); } catch (Exception e) { android.util.Log.w("YMHome", "not ready ahead", e); }
            }
        }).start();
        Async.MAIN.postDelayed(new Runnable() { // tidying up, long after everything's in place
            public void run() {
                if (Async.busy()) { Async.MAIN.postDelayed(this, 5000); return; }
                Async.QUIET.execute(new Runnable() { public void run() { Store.of(app).fold(); Pictures.tidy(); Tmdb.tidy(app); } });
            }
        }, 25000);
    }

    private static void ahead(Context app) {
        Prefs p = new Prefs(app);
        if (!p.hasAccount()) return;
        XtreamApi api = new XtreamApi(p);
        ImageLoader.setUserAgent(api.ua);
        List<List<Item>> l = new ArrayList<>(); // in Home's order
        if (p.homeShows("continue")) l.add(p.continueWatching());
        l.add(p.queue());
        int wide = l.size(); // these are landscape cards, the rest posters or channels
        if (p.homeShows("recent")) l.add(p.history(true));
        if (p.homeShows("fav_live")) l.add(p.favs(Item.LIVE));
        if (p.homeShows("fav_movie")) l.add(p.favs(Item.MOVIE));
        if (p.homeShows("fav_series")) l.add(p.favs(Item.SERIES));
        Rows r = rows(api, p);
        if (r != null) {
            if (p.homeShows("top_movies")) l.add(r.topMovies);
            if (p.homeShows("top_series")) l.add(r.topSeries);
            if (p.homeShows("recommended") && r.recs != null) for (Recs.Row x : r.recs) l.add(x.items);
            if (p.homeShows("new_movies")) l.add(r.newMovies);
            if (p.homeShows("new_series")) l.add(r.newSeries);
        }
        final List<Item> land = new ArrayList<>(); // the cards you could be on first
        int shown = 0;
        for (int i = 0; i < l.size() && shown < 6; i++) {
            List<Item> row = l.get(i);
            if (row == null || row.isEmpty()) continue;
            for (int k = 0; k < Math.min(8, row.size()); k++) {
                Item it = row.get(k);
                boolean flat = i < wide || Item.LIVE.equals(it.type); // the sizes Cards asks for
                String img = it.icon == null && Item.EPISODE.equals(it.type) ? it.parentIcon : it.icon;
                ImageLoader.ahead(app, img, it, flat ? 480 : 360, flat ? 270 : 540);
                if (!Item.LIVE.equals(it.type) && (k == 0 && shown < 3 || k == 1 && shown == 0)) land.add(it);
            }
            shown++;
        }
        if (p.homePreviews() == 0) return; // no wide pictures then
        for (Item it : land) {
            Tmdb.Details d = Tmdb.about(app, api, it);
            if (d == null) continue;
            if (d.backdrop != null) ImageLoader.prefetch(d.backdrop, 780, 440, null); // as HomePeek does
            if (d.logo != null) ImageLoader.prefetch(d.logo, 500, 200, null);
        }
    }

    // ------------------------------------------------------------ rows that haven't changed stay

    /**
     * Fills a part of Home with its shelves: one that would look just the same is left exactly where it is, with its
     * pictures, its place and its focus, and only the others are made (or moved, or taken out).
     */
    static final class Keep {
        private final LinearLayout group;
        private final Prefs prefs;
        private final List<View> want = new ArrayList<>();
        private final List<View> had = new ArrayList<>();

        Keep(LinearLayout group, Prefs prefs) {
            this.group = group;
            this.prefs = prefs;
            for (int i = 0; i < group.getChildCount(); i++) had.add(group.getChildAt(i));
        }

        /** The same as Cards.shelf, or the one that's there. Add it with add(). */
        LinearLayout shelf(Context c, String title, List<Item> items, Cards.Shape shape, Prefs p, Cards.OnPick pick, Cards.OnMenu menu) {
            String sig = looks(title, items, shape);
            for (View v : had) if (sig.equals(v.getTag()) && v.getContext() == c) { had.remove(v); return (LinearLayout) v; }
            LinearLayout s = Cards.shelf(c, title, items, shape, p, pick, menu);
            s.setTag(sig);
            return s;
        }

        void add(View shelf) { want.add(shelf); }

        void done() {
            for (View v : had) group.removeView(v);
            for (int i = 0; i < want.size(); i++) {
                View v = want.get(i);
                if (group.getChildAt(i) == v) continue;
                if (v.getParent() == group) group.removeView(v);
                group.addView(v, i);
            }
        }

        /** Everything a shelf shows (see Cards.fillShelf). */
        private String looks(String title, List<Item> items, Cards.Shape shape) {
            StringBuilder b = new StringBuilder(title).append('\n').append(shape);
            for (Item it : items) {
                b.append('\n').append(it.key()).append('\t').append(it.name).append('\t').append(it.icon);
                if (prefs.isWatched(it)) b.append("\tw");
                if (NewEpisodes.has(prefs, it)) b.append("\tn");
                if (shape != Cards.Shape.LANDSCAPE) continue;
                b.append('\t').append(it.parentName).append('\t').append(it.parentIcon).append('\t').append(prefs.position(it)).append('\t').append(prefs.duration(it));
                if (prefs.isUpNext(it)) b.append(NewEpisodes.is(prefs, it) ? "\tue" : "\tu");
            }
            return b.toString();
        }
    }
}
