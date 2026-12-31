package com.xtreamplayer.tv;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;

/**
 * A series' episodes in order, for the player: so an episode started on its own (from Continue
 * Watching, the Queue, or the last of a season) still knows what comes next.
 */
final class Episodes {
    private Episodes() {}

    private static final java.util.regex.Pattern CODE = java.util.regex.Pattern.compile("(?i)^(.*?)\\bS(\\d{1,3})\\s*[.x-]?\\s*E(?:P)?\\s*(\\d{1,4})\\b[\\s\\-–—:._|]*");

    /**
     * The episode's own title: "Gangs of London - S03E05 - Homecoming" → "Homecoming". When the
     * provider's says nothing but the number ("Episode 5", "S03E05"), "Episode 5".
     */
    static String title(String raw, String num, String series) {
        String n = raw == null ? "" : raw.trim();
        java.util.regex.Matcher m = CODE.matcher(n);
        if (m.find()) n = n.substring(m.end()).trim();
        if (n.isEmpty() || n.equalsIgnoreCase(series == null ? "" : series.trim()) || justNumber(n, num)) return num == null ? n.isEmpty() ? "Episode" : n : "Episode " + num;
        return n;
    }

    private static final java.util.regex.Pattern NUMBER = java.util.regex.Pattern.compile("(?i)^(?:episode|ep|e)?\\s*[.#]?\\s*(\\d+)$");

    /** "Episode 5", "E5", "05" when it is number 5 (another number is worth keeping: some count on through the seasons). */
    private static boolean justNumber(String n, String num) {
        java.util.regex.Matcher m = NUMBER.matcher(n);
        if (!m.find()) return false;
        if (num == null) return !n.matches("\\d+");
        return bare(m.group(1)).equals(bare(num));
    }

    private static String bare(String n) { return n.trim().replaceFirst("^0+(?=\\d)", ""); }

    /** True if all there is to call it is its number. */
    static boolean unnamed(Item ep) { return ep.name == null || ep.name.isEmpty() || justNumber(ep.name.trim(), ep.num); }

    /** "5.  Homecoming", or just "Episode 5". */
    static String listed(Item ep) { return ep.num == null || unnamed(ep) ? ep.name : ep.num + ".  " + ep.name; }

    /** "Episode 5  ·  Homecoming", or just "Episode 5". */
    static String heading(Item ep) { return ep.num == null || unnamed(ep) ? ep.name : "Episode " + ep.num + "  ·  " + ep.name; }

    /** "S3: E5 “Homecoming”" for the player; leaves out whatever isn't known. */
    static String playing(Item ep) {
        String code = (ep.season >= 0 ? "S" + ep.season : "") + (ep.num == null ? "" : (ep.season >= 0 ? ": " : "") + "E" + ep.num);
        if (ep.num != null && unnamed(ep)) return code;
        return code.isEmpty() ? ep.name : code + (ep.num == null ? ": " : " ") + "“" + ep.name + "”";
    }

    /** Fills in what the provider left out (summary, name, picture) from TMDB. True if anything was. */
    static boolean fill(List<Item> eps, java.util.Map<Integer, Tmdb.Ep> from) {
        boolean any = false;
        if (eps == null || from == null) return false;
        for (Item ep : eps) {
            int n;
            try { n = Integer.parseInt(ep.num.trim()); } catch (Exception e) { continue; }
            Tmdb.Ep x = n < 1 ? null : from.get(n);
            if (x == null) continue;
            if (x.overview != null && (ep.plot == null || ep.plot.trim().isEmpty())) { ep.plot = x.overview; any = true; }
            if (x.name != null && unnamed(ep) && !justNumber(x.name, ep.num)) { ep.name = x.name; any = true; }
            if (x.still != null && ep.icon == null) { ep.icon = x.still; any = true; }
        }
        return any;
    }

    /** Background thread. All the episodes after-and-including this one's season, in order; or null. */
    static List<Item> following(XtreamApi api, Item ep) throws Exception {
        if (ep.parentId == null) return null;
        JSONObject r = api.seriesInfo(ep.parentId);
        if (r == null) return null;
        JSONObject info = r.optJSONObject("info");
        String tmdb = info == null ? null : MovieActivity.str(info, "tmdb", MovieActivity.str(info, "tmdb_id", null));
        TreeMap<Integer, List<Item>> seasons = new TreeMap<>();
        Object eps = r.opt("episodes");
        if (eps instanceof JSONObject) {
            JSONObject o = (JSONObject) eps;
            Iterator<String> keys = o.keys();
            while (keys.hasNext()) {
                String k = keys.next();
                int n;
                try { n = Integer.parseInt(k.trim()); } catch (Exception e) { n = 0; }
                add(seasons, o.optJSONArray(k), n, ep, tmdb);
            }
        } else if (eps instanceof JSONArray) {
            JSONArray a = (JSONArray) eps;
            for (int i = 0; i < a.length(); i++) {
                Object x = a.opt(i);
                if (x instanceof JSONArray) add(seasons, (JSONArray) x, i + 1, ep, tmdb);
            }
        }
        List<Item> out = new ArrayList<>();
        boolean special = ep.season == 0;
        for (Map.Entry<Integer, List<Item>> s : seasons.entrySet()) {
            if ((s.getKey() == 0) != special) continue; // Specials don't run into the main seasons
            out.addAll(s.getValue());
        }
        return out;
    }

    private static void add(TreeMap<Integer, List<Item>> seasons, JSONArray arr, int fallbackSeason, Item like, String tmdb) {
        if (arr == null) return;
        for (int i = 0; i < arr.length(); i++) {
            JSONObject e = arr.optJSONObject(i);
            if (e == null) continue;
            int season = e.has("season") ? e.optInt("season", fallbackSeason) : fallbackSeason;
            Item it = new Item(Item.EPISODE, e.optString("id"), "");
            if (it.id.isEmpty()) continue;
            it.num = MovieActivity.str(e, "episode_num", String.valueOf(i + 1));
            it.name = title(MovieActivity.str(e, "title", null), it.num, like.parentName);
            it.ext = MovieActivity.str(e, "container_extension", "mp4");
            it.parentId = like.parentId;
            it.parentName = like.parentName;
            it.parentIcon = like.parentIcon;
            it.season = season;
            it.added = e.optLong("added", 0);
            it.tmdb = tmdb != null ? tmdb : like.tmdb;
            JSONObject ei = e.optJSONObject("info");
            if (ei != null) {
                it.plot = MovieActivity.str(ei, "plot", null);
                it.icon = MovieActivity.str(ei, "movie_image", null);
            }
            List<Item> list = seasons.get(season);
            if (list == null) seasons.put(season, list = new ArrayList<>());
            list.add(it);
        }
    }
}
