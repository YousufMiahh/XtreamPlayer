package com.xtreamplayer.tv;

import android.content.Context;
import android.content.SharedPreferences;
import android.net.Uri;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * The Movie Database (themoviedb.org): finds a film's or series' TMDB id from its name, and
 * fetches "people who liked this also liked" recommendations. Used for Skip Intro (the intro
 * database is keyed by TMDB id) and for "Because you watched…" on Home.
 */
final class Tmdb {
    private Tmdb() {}

    private static final String KEY = "ec34788e4bc515bbf0c395f7f3441b78";
    private static final String BASE = "https://api.themoviedb.org/3";
    private static final String UA = "YMPlayer/1.0";
    private static final Pattern YEAR = Pattern.compile("[(\\[]((?:19|20)\\d{2})[)\\]]|\\S\\s+((?:19|20)\\d{2})\\s*$");
    /** Set when a lookup on this thread failed because TMDB couldn't be reached (not "not found"). */
    static final ThreadLocal<Boolean> FAILED = new ThreadLocal<>();

    static final String MOVIE = "movie", TV = "tv";

    private static SharedPreferences cache(Context c) { return c.getSharedPreferences("tmdb", Context.MODE_PRIVATE); }

    /** Kept on the quiet thread: whoever asked has the answer already, and a screen being left doesn't wait for the file. */
    private static void remember(final SharedPreferences sp, final String k, final String v) {
        Async.QUIET.execute(new Runnable() { public void run() { sp.edit().putString(k, v).commit(); } });
    }

    private static JSONObject get(String path) throws Exception {
        String url = BASE + path + (path.contains("?") ? "&" : "?") + "api_key=" + KEY + "&language=en-GB";
        return new JSONObject(Http.string(url, UA));
    }

    private static final java.util.Map<String, String> IMDB = new java.util.HashMap<>();

    /** A series' IMDb id ("tt0903747") from its TMDB id, for the skip-intro databases that use it; null if none. */
    static String imdbId(String tvId) {
        synchronized (IMDB) { if (IMDB.containsKey(tvId)) return IMDB.get(tvId); }
        String id = null;
        try {
            String v = get("/tv/" + tvId + "/external_ids").optString("imdb_id", "");
            if (v.startsWith("tt")) id = v;
        } catch (Exception e) {
            return null; // not cached: asked again next time
        }
        synchronized (IMDB) { IMDB.put(tvId, id); }
        return id;
    }

    /**
     * "EN - Breaking Bad (2008) [4K]" → name "Breaking Bad", year "2008". Only a provider's tag is
     * taken off the front ("EN - ", "UK: ", "NF | "), never part of a real title ("CSI: Miami",
     * "24: Legacy", "Thor: Ragnarok"), and a title that is a year ("1917") stays.
     * [2] is the name with an unbracketed trailing number kept ("Blade Runner 2049").
     */
    static String[] cleanName(String raw) {
        String n = raw == null ? "" : raw.trim();
        n = n.replaceFirst("^[^|]{1,8}\\|\\s*", "");                                         // "NF | ", "EN| "
        String tagged = n;
        n = n.replaceFirst("^(?:(?:4K|8K|UHD|FHD|HD|SD)[- ][A-Z0-9+&]{1,8}|[A-Z0-9]{1,8}\\+|TOP|OSN|AMZN|VIP)\\s+-\\s+", ""); // "4K-OSN+ - ", "D+ - ", "TOP - "
        if (n.equals(tagged)) n = n.replaceFirst("^(?:[A-Z]{2}|(?i:ENG|AMZ|DSNP|ATVP|VOD|MULTI|4K|UHD|FHD|HD))\\s*[:\\-]\\s+", ""); // "EN - ", "UK: "
        String year = null;
        Matcher m = YEAR.matcher(n);
        if (m.find()) year = m.group(1) != null ? m.group(1) : m.group(2);
        n = n.replaceAll("\\(.*?\\)|\\[.*?\\]", " ");                                    // "(2008)", "[Multi-Sub]"
        n = n.replaceFirst("(?i)\\s+[-:]?\\s*S\\d{1,2}\\s*E\\d{1,3}\\b.*$", "");          // " - S01E01 …"
        n = n.replaceFirst("\\s+(?:4K|UHD|FHD|HD|SD|MULTI|SUB|DUB|HEVC|H265)\\b.*$", "");    // " 4K", " MULTI SUB"
        n = n.replaceAll("\\s+", " ").trim();
        String withNumber = n;
        if (year != null) n = n.replaceFirst("\\s*" + year + "\\s*$", "").trim();
        if (n.isEmpty()) { n = withNumber.isEmpty() ? (raw == null ? "" : raw.trim()) : withNumber; year = null; }
        return new String[]{n, year, withNumber};
    }

    /**
     * TMDB id for a film or series. Uses the provider's id when it gives one; otherwise looks the
     * name up (remembered, so each title is only searched once). Null if it can't be found.
     */
    static String findId(Context c, String kind, String name, String known) {
        if (known != null && known.matches("\\d+") && !"0".equals(known)) return known;
        String[] cn = cleanName(name);
        if (cn[0].isEmpty()) return null;
        String ck = kind + ":" + cn[0].toLowerCase() + ":" + (cn[1] == null ? "" : cn[1]);
        SharedPreferences sp = cache(c);
        if (sp.contains(ck)) {
            String v = sp.getString(ck, "");
            if (v.matches("\\d+")) return v;
            if (v.startsWith("-") && System.currentTimeMillis() - Long.parseLong(v.substring(1)) < 7L * 86400000L) return null; // not there: asked again next week
        }
        String id = null;
        try {
            String q = "/search/" + kind + "?query=" + Uri.encode(cn[0]);
            if (cn[1] != null) q += (TV.equals(kind) ? "&first_air_date_year=" : "&year=") + cn[1];
            JSONArray r = get(q).optJSONArray("results");
            if ((r == null || r.length() == 0) && cn[1] != null && !cn[2].equals(cn[0])) { // the number is part of the title
                r = get("/search/" + kind + "?query=" + Uri.encode(cn[2])).optJSONArray("results");
            }
            if ((r == null || r.length() == 0) && cn[1] != null) { // wrong year in the name: try without
                r = get("/search/" + kind + "?query=" + Uri.encode(cn[0])).optJSONArray("results");
            }
            String bare = cn[0].replaceFirst("^[A-Z0-9+&]{2,8}\\s+-\\s+", ""); // a provider's tag we don't know: "XYZ - Name"
            if ((r == null || r.length() == 0) && !bare.equals(cn[0]) && !bare.isEmpty()) {
                r = get("/search/" + kind + "?query=" + Uri.encode(bare)
                        + (cn[1] == null ? "" : (TV.equals(kind) ? "&first_air_date_year=" : "&year=") + cn[1])).optJSONArray("results");
            }
            if (r != null && r.length() > 0) id = String.valueOf(r.getJSONObject(0).optLong("id"));
        } catch (Exception e) {
            FAILED.set(true);
            return null; // offline: try again next time
        }
        remember(sp, ck, id == null ? "-" + System.currentTimeMillis() : id);
        return id;
    }

    /** Titles TMDB recommends for people who liked this one (both the English and original titles). */
    static List<String> recommendations(String kind, String id) {
        List<String> out = new ArrayList<>();
        if (id == null) return out;
        try {
            for (int page = 1; page <= 2; page++) {
                JSONArray r = get("/" + kind + "/" + id + "/recommendations?page=" + page).optJSONArray("results");
                if (r == null) break;
                for (int i = 0; i < r.length(); i++) {
                    JSONObject o = r.getJSONObject(i);
                    String t = o.optString(TV.equals(kind) ? "name" : "title", "");
                    String ot = o.optString(TV.equals(kind) ? "original_name" : "original_title", "");
                    if (!t.isEmpty()) out.add(t);
                    if (!ot.isEmpty() && !ot.equals(t)) out.add(ot);
                }
            }
        } catch (Exception e) {
            if (out.isEmpty()) FAILED.set(true);
        }
        return out;
    }

    /**
     * The title's poster (or its wide picture), for when the provider's own won't load. One small
     * request per title, remembered on the device. Null if TMDB has none, or can't be reached.
     */
    static String picture(Context c, String kind, String id, boolean wide) {
        if (id == null || id.isEmpty()) return null;
        SharedPreferences sp = c.getSharedPreferences("tmdb_pictures", Context.MODE_PRIVATE);
        String ck = kind + ":" + id, v = sp.getString(ck, null);
        if (v == null) {
            try {
                JSONObject o = get("/" + kind + "/" + id);
                v = (o.isNull("poster_path") ? "" : o.optString("poster_path", "")) + "|"
                        + (o.isNull("backdrop_path") ? "" : o.optString("backdrop_path", ""));
            } catch (Exception e) {
                return null; // try again next time
            }
            remember(sp, ck, v);
        }
        return pictureUrl(v, wide);
    }

    /** "/poster.jpg|/wide.jpg" → the one asked for, or the other if it's missing. */
    static String pictureUrl(String v, boolean wide) {
        int bar = v.indexOf('|');
        String poster = v.substring(0, bar), back = v.substring(bar + 1);
        if (wide ? !back.isEmpty() : poster.isEmpty() && !back.isEmpty()) return "https://image.tmdb.org/t/p/w780" + back;
        return poster.isEmpty() ? null : "https://image.tmdb.org/t/p/w500" + poster;
    }

    /**
     * The title's logo (the transparent artwork Netflix and Apple TV show instead of the name), as an
     * image URL, or null. English first, then one with no words; remembered per title.
     */
    static String logo(Context c, String kind, String id) { return art(c, kind, id)[0]; }

    /** {logo, backdrop} image URLs (either may be null), from details(). */
    static String[] art(Context c, String kind, String id) {
        Details d = details(c, kind, id);
        return d == null ? new String[]{null, null} : new String[]{d.logo, d.backdrop};
    }

    /** What Home shows under a card you're on, Netflix-style, plus its logo and wide picture. */
    static final class Details {
        String logo, backdrop, overview, year, runtime, cert;
        int seasons;
        final List<String> genres = new ArrayList<>();

        /** "Series · Thriller · 2026 · 2 Seasons" (the age rating is drawn separately). */
        String line(boolean series) {
            List<String> p = new ArrayList<>();
            p.add(series ? "Series" : "Film");
            if (!genres.isEmpty()) p.add(genres.get(0));
            if (year != null) p.add(year);
            if (series && seasons > 0) p.add(seasons + (seasons == 1 ? " Season" : " Seasons"));
            if (!series && runtime != null) p.add(runtime);
            StringBuilder b = new StringBuilder();
            for (String x : p) b.append(b.length() == 0 ? "" : "  ·  ").append(x);
            return b.toString();
        }
    }

    /**
     * The details for a card, from TMDB, or from the provider when TMDB doesn't know the title (or
     * has no summary for it). Always something: at the least "Film · 2022".
     */
    static Details about(Context c, XtreamApi api, Item it) {
        boolean film = Item.MOVIE.equals(it.type), ep = Item.EPISODE.equals(it.type);
        String kind = film ? MOVIE : TV, name = ep && it.parentName != null ? it.parentName : it.name;
        Details d = details(c, kind, findId(c, kind, name, it.tmdb));
        if (d == null && it.tmdb != null) d = details(c, kind, findId(c, kind, name, null)); // the provider's id was wrong
        if (d != null && d.overview != null) return d;
        String own = ep ? it.parentId : it.id, ck = "own:" + kind + ":" + own;
        synchronized (DETAILS) { if (DETAILS.containsKey(ck)) return DETAILS.get(ck); }
        JSONObject info = null;
        try {
            JSONObject r = film ? api.vodInfo(own) : api.seriesInfo(own);
            info = r.optJSONObject("info");
            if (d == null && info != null) d = details(c, kind, MovieActivity.str(info, "tmdb_id", MovieActivity.str(info, "tmdb", null)));
        } catch (Exception ignored) { // the provider can't be reached: what the name says
        }
        Details o = new Details();
        if (d != null) {
            o.logo = d.logo; o.backdrop = d.backdrop; o.overview = d.overview; o.year = d.year;
            o.runtime = d.runtime; o.cert = d.cert; o.seasons = d.seasons; o.genres.addAll(d.genres);
        }
        if (o.year == null) o.year = cleanName(name)[1];
        if (info != null) {
            if (o.overview == null) o.overview = nn(MovieActivity.str(info, "plot", MovieActivity.str(info, "description", "")).trim());
            String date = MovieActivity.str(info, "releasedate", MovieActivity.str(info, "releaseDate", MovieActivity.str(info, "release_date", "")));
            if (o.year == null && date.matches("(?:19|20)\\d{2}.*")) o.year = date.substring(0, 4);
            String genre = MovieActivity.str(info, "genre", "").split("[,/|]")[0].trim();
            if (o.genres.isEmpty() && !genre.isEmpty()) o.genres.add(genre);
            int mins = info.optInt("duration_secs", 0) / 60;
            if (film && o.runtime == null && mins > 0) o.runtime = mins >= 60 ? (mins / 60) + "h " + (mins % 60) + "m" : mins + "m";
            synchronized (DETAILS) { DETAILS.put(ck, o); }
        }
        return o;
    }

    private static final java.util.Map<String, Details> DETAILS = new java.util.HashMap<>();

    /**
     * One request for everything: genres, year, seasons or running time, the UK age rating, the
     * summary, and the logo and wide picture. Remembered (in memory, and on the device for a week).
     */
    static Details details(Context c, String kind, String id) {
        if (id == null || id.isEmpty()) return null;
        String ck = "details:" + kind + ":" + id;
        synchronized (DETAILS) { if (DETAILS.containsKey(ck)) return DETAILS.get(ck); }
        final java.io.File f = new java.io.File(aboutDir(c), kind + "-" + id + ".json");
        JSONObject o = null, before = null;
        try {
            String saved = text(f);
            if (saved == null) saved = cache(c).getString(ck, null); // where earlier versions kept them
            if (saved != null) {
                JSONObject w = new JSONObject(saved);
                before = w.getJSONObject("d");
                if (System.currentTimeMillis() - w.optLong("at") < 7L * 86400000L) o = before;
            }
        } catch (Exception damaged) { /* asked for again */ }
        try {
            if (o == null) {
                boolean tv = TV.equals(kind);
                o = get("/" + kind + "/" + id + "?append_to_response=images," + (tv ? "content_ratings" : "release_dates")
                        + "&include_image_language=en,null");
                JSONObject slim = new JSONObject(); // keep only what's used
                for (String k : new String[]{"genres", "first_air_date", "release_date", "number_of_seasons", "runtime", "overview"}) {
                    if (o.has(k)) slim.put(k, o.get(k));
                }
                JSONObject img = o.optJSONObject("images");
                slim.put("logo", img == null ? "" : String.valueOf(pickLogo(img.optJSONArray("logos"))));
                slim.put("backdrop", img == null ? "" : String.valueOf(pickBackdrop(img.optJSONArray("backdrops"))));
                slim.put("cert", ukRating(o, tv));
                o = slim;
                final String keep = new JSONObject().put("at", System.currentTimeMillis()).put("d", o).toString();
                Async.QUIET.execute(new Runnable() {
                    public void run() {
                        f.getParentFile().mkdirs();
                        try (java.io.FileOutputStream w = new java.io.FileOutputStream(f)) { w.write(keep.getBytes("UTF-8")); } catch (Exception full) { /* asked again next time */ }
                    }
                });
            }
        } catch (Exception e) {
            if (before == null) return null; // offline: try again next time
            o = before; // last week's are better than none
        }
        Details d = new Details();
        d.logo = nn(o.optString("logo", ""));
        d.backdrop = nn(o.optString("backdrop", ""));
        d.overview = nn(o.optString("overview", ""));
        d.cert = nn(o.optString("cert", ""));
        String date = o.optString("first_air_date", o.optString("release_date", ""));
        d.year = date.length() >= 4 ? date.substring(0, 4) : null;
        d.seasons = o.optInt("number_of_seasons", 0);
        int mins = o.optInt("runtime", 0);
        if (mins > 0) d.runtime = mins >= 60 ? (mins / 60) + "h " + (mins % 60) + "m" : mins + "m";
        JSONArray g = o.optJSONArray("genres");
        if (g != null) for (int i = 0; i < g.length(); i++) {
            String n = g.optJSONObject(i) == null ? "" : g.optJSONObject(i).optString("name", "");
            if (!n.isEmpty()) d.genres.add(n.replace("Action & Adventure", "Action").replace("Sci-Fi & Fantasy", "Sci-Fi"));
        }
        synchronized (DETAILS) { DETAILS.put(ck, d); }
        return d;
    }

    private static java.io.File aboutDir(Context c) { return new java.io.File(c.getCacheDir(), "about"); }

    /** A small file's text, or null. */
    private static String text(java.io.File f) {
        try (java.io.FileInputStream in = new java.io.FileInputStream(f)) {
            byte[] b = new byte[(int) f.length()];
            int n = 0, r;
            while (n < b.length && (r = in.read(b, n, b.length - n)) > 0) n += r;
            return new String(b, 0, n, "UTF-8");
        } catch (Exception none) {
            return null;
        }
    }

    /**
     * Quiet thread. Earlier versions kept every title's details in one settings file, all of it in memory and written
     * again for each new title: they come out of it (each has its own file now). Files not fetched for a month go too.
     */
    static void tidy(Context c) {
        SharedPreferences sp = cache(c);
        SharedPreferences.Editor e = sp.edit();
        boolean any = false;
        for (String k : sp.getAll().keySet()) if (k.startsWith("details:")) { e.remove(k); any = true; }
        if (any) e.commit();
        java.io.File[] fs = aboutDir(c).listFiles();
        long old = System.currentTimeMillis() - 30L * 86400000L;
        if (fs != null) for (java.io.File f : fs) if (f.lastModified() < old) f.delete();
    }

    /** What TMDB knows about one episode. Any of them may be null. */
    static final class Ep { String name, overview, still; }

    /** A season's episodes by number, plus its own summary under 0. Empty if TMDB hasn't got it; null if it can't be reached. */
    static java.util.Map<Integer, Ep> season(Context c, String id, int season) {
        java.util.Map<Integer, Ep> out = new java.util.HashMap<>();
        if (id == null || season < 0) return out;
        java.io.File dir = new java.io.File(c.getCacheDir(), "seasons"), f = new java.io.File(dir, id + "-" + season + ".json");
        try {
            JSONObject o = null;
            if (System.currentTimeMillis() - f.lastModified() < 3L * 86400000L) {
                try (java.io.FileInputStream in = new java.io.FileInputStream(f)) {
                    byte[] b = new byte[(int) f.length()];
                    int n = 0, r;
                    while (n < b.length && (r = in.read(b, n, b.length - n)) > 0) n += r;
                    o = new JSONObject(new String(b, 0, n, "UTF-8"));
                } catch (Exception damaged) { o = null; }
            }
            if (o == null) {
                JSONObject r;
                try { r = get("/tv/" + id + "/season/" + season); }
                catch (java.io.IOException e) {
                    if (e.getMessage() == null || !e.getMessage().endsWith("HTTP 404")) throw e;
                    r = new JSONObject(); // no such season there
                }
                o = new JSONObject().put("overview", r.optString("overview", ""));
                JSONArray slim = new JSONArray(), eps = r.optJSONArray("episodes");
                for (int i = 0; eps != null && i < eps.length(); i++) {
                    JSONObject e = eps.getJSONObject(i), k = new JSONObject();
                    for (String x : new String[]{"episode_number", "name", "overview", "still_path"}) if (!e.isNull(x)) k.put(x, e.get(x));
                    slim.put(k);
                }
                o.put("episodes", slim);
                dir.mkdirs();
                try (java.io.FileOutputStream w = new java.io.FileOutputStream(f)) { w.write(o.toString().getBytes("UTF-8")); } catch (Exception full) { /* asked again next time */ }
            }
            Ep whole = new Ep();
            whole.overview = nn(o.optString("overview", "").trim());
            out.put(0, whole);
            JSONArray eps = o.optJSONArray("episodes");
            for (int i = 0; eps != null && i < eps.length(); i++) {
                JSONObject e = eps.getJSONObject(i);
                Ep x = new Ep();
                x.name = nn(e.optString("name", "").trim());
                x.overview = nn(e.optString("overview", "").trim());
                String still = nn(e.optString("still_path", ""));
                x.still = still == null ? null : "https://image.tmdb.org/t/p/w780" + still;
                out.put(e.optInt("episode_number", -1), x);
            }
        } catch (Exception e) {
            return null; // offline: try again next time
        }
        return out;
    }

    private static String nn(String s) { return s == null || s.isEmpty() || "null".equals(s) ? null : s; }

    /** The UK (BBFC) rating: "U", "PG", "12", "12A", "15", "18", or "" if TMDB doesn't have one. */
    static String ukRating(JSONObject o, boolean tv) {
        try {
            if (tv) {
                JSONArray r = o.getJSONObject("content_ratings").getJSONArray("results");
                for (int i = 0; i < r.length(); i++) {
                    JSONObject x = r.getJSONObject(i);
                    if ("GB".equals(x.optString("iso_3166_1"))) return x.optString("rating", "");
                }
            } else {
                JSONArray r = o.getJSONObject("release_dates").getJSONArray("results");
                for (int i = 0; i < r.length(); i++) {
                    JSONObject x = r.getJSONObject(i);
                    if (!"GB".equals(x.optString("iso_3166_1"))) continue;
                    JSONArray rd = x.getJSONArray("release_dates");
                    for (int k = 0; k < rd.length(); k++) {
                        String cert = rd.getJSONObject(k).optString("certification", "");
                        if (!cert.isEmpty()) return cert;
                    }
                }
            }
        } catch (Exception ignored) {
        }
        return "";
    }

    /** A backdrop without words first (the logo goes on top), then an English one; most liked. */
    static String pickBackdrop(JSONArray list) {
        if (list == null) return null;
        JSONObject best = null;
        int bestRank = 9;
        double bestVote = -1;
        for (int i = 0; i < list.length(); i++) {
            JSONObject b = list.optJSONObject(i);
            if (b == null || b.optString("file_path", "").isEmpty()) continue;
            String lang = b.isNull("iso_639_1") ? "" : b.optString("iso_639_1", "");
            int rank = lang.isEmpty() ? 0 : "en".equals(lang) ? 1 : 9;
            if (rank == 9) continue;
            double vote = b.optDouble("vote_average", 0);
            if (rank < bestRank || (rank == bestRank && vote > bestVote)) {
                best = b;
                bestRank = rank;
                bestVote = vote;
            }
        }
        return best == null ? null : "https://image.tmdb.org/t/p/w780" + best.optString("file_path");
    }

    /** Best of TMDB's logos: English (most liked) before language-free; SVGs asked for as PNG. */
    static String pickLogo(JSONArray logos) {
        if (logos == null) return null;
        JSONObject best = null;
        int bestRank = 9;
        double bestVote = -1;
        for (int i = 0; i < logos.length(); i++) {
            JSONObject l = logos.optJSONObject(i);
            if (l == null || l.optString("file_path", "").isEmpty()) continue;
            String lang = l.isNull("iso_639_1") ? "" : l.optString("iso_639_1", "");
            int rank = "en".equals(lang) ? 0 : lang.isEmpty() ? 1 : 9;
            if (rank == 9) continue;
            double vote = l.optDouble("vote_average", 0);
            if (rank < bestRank || (rank == bestRank && vote > bestVote)) {
                best = l;
                bestRank = rank;
                bestVote = vote;
            }
        }
        if (best == null) return null;
        return "https://image.tmdb.org/t/p/w500" + best.optString("file_path").replaceFirst("(?i)\\.svg$", ".png");
    }
}
