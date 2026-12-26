package com.xtreamplayer.tv;

import android.content.Context;

import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.util.HashMap;
import java.util.Map;

/**
 * Where to get a picture when the provider's own won't load (its picture server is down, or says
 * "not found"): films and series from TMDB, channels from the open tv-logo collection
 * (github.com/tv-logo/tv-logos), matched by name. Runs on ImageLoader's threads.
 */
final class Backup {
    private Backup() {}

    /** The collection as it was when assets/channel_logos.txt was made from it, so the names always match. */
    private static final String LOGOS = "https://raw.githubusercontent.com/tv-logo/tv-logos/d32e347bb7c4c640dceec23957802ad9182f58a6/countries/";

    /** @param wide a landscape card: the wide picture rather than the poster. Null if there's nothing. */
    static String url(Context c, Item it, boolean wide) {
        if (it == null || it.type == null) return null;
        if (Item.LIVE.equals(it.type)) {
            String p = logoPath(index(c), it.name);
            return p == null ? null : LOGOS + p + ".png";
        }
        boolean film = Item.MOVIE.equals(it.type), episode = Item.EPISODE.equals(it.type);
        if (!film && !episode && !Item.SERIES.equals(it.type)) return null;
        String name = episode ? it.parentName : it.name;
        if (name == null || name.isEmpty()) return null;
        String kind = film ? Tmdb.MOVIE : Tmdb.TV;
        return Tmdb.picture(c, kind, Tmdb.findId(c, kind, name, it.tmdb), wide);
    }

    // ------------------------------------------------------------ channel logos

    private static Map<String, String> index;

    /** "united-kingdom/bbc1" → "united-kingdom/bbc-one-uk". Read once, the first time it's needed. */
    private static synchronized Map<String, String> index(Context c) {
        if (index != null) return index;
        try (BufferedReader r = new BufferedReader(new InputStreamReader(c.getAssets().open("channel_logos.txt"), "UTF-8"))) {
            index = parse(r);
        } catch (Exception e) {
            index = new HashMap<>();
        }
        return index;
    }

    static Map<String, String> parse(BufferedReader r) throws java.io.IOException {
        Map<String, String> m = new HashMap<>();
        String country = "", l;
        while ((l = r.readLine()) != null) {
            if (l.startsWith("#")) { country = l.substring(1); continue; }
            int t = l.indexOf('\t');
            if (t > 0) m.put(country + "/" + l.substring(0, t), country + "/" + l.substring(t + 1));
        }
        return m;
    }

    private static final String[][] COUNTRIES = {
            {"UK", "united-kingdom"}, {"GB", "united-kingdom"}, {"EN", "united-kingdom"}, {"ENG", "united-kingdom"},
            {"IE", "ireland"}, {"IRE", "ireland"}, {"US", "united-states"}, {"USA", "united-states"}, {"CA", "canada"},
            {"AU", "australia"}, {"NZ", "new-zealand"}, {"DE", "germany"}, {"AT", "austria"}, {"CH", "switzerland"},
            {"FR", "france"}, {"IT", "italy"}, {"ES", "spain"}, {"PT", "portugal"}, {"NL", "netherlands"}, {"BE", "belgium"},
            {"PL", "poland"}, {"TR", "turkey"}, {"GR", "greece"}, {"RO", "romania"}, {"BG", "bulgaria"}, {"HU", "hungary"},
            {"CZ", "czech-republic"}, {"SK", "slovakia"}, {"HR", "croatia"}, {"RS", "serbia"}, {"SI", "slovenia"}, {"AL", "albania"},
            {"SE", "nordic"}, {"NO", "nordic"}, {"DK", "nordic"}, {"FI", "nordic"}, {"UA", "ukraine"}, {"RU", "russia"},
            {"IN", "india"}, {"AE", "united-arab-emirates"}, {"ZA", "south-africa"}, {"BR", "brazil"}, {"MX", "mexico"}, {"AR", "argentina"},
    };

    private static final java.util.regex.Pattern PREFIX = java.util.regex.Pattern.compile("^\\W*([A-Za-z]{2,3})\\W*?\\s*[:|\\-\\u2022]\\W*(.+)$");

    /** The logo for a provider's channel name ("UK: BBC One FHD 50FPS"), or null. Only a whole-name match counts. */
    static String logoPath(Map<String, String> m, String raw) {
        if (raw == null) return null;
        String name = raw.trim(), country = null;
        java.util.regex.Matcher p = PREFIX.matcher(name);
        if (p.matches()) {
            for (String[] c : COUNTRIES) if (c[0].equalsIgnoreCase(p.group(1))) { country = c[1]; name = p.group(2); break; }
        }
        String k = key(name);
        if (k.length() < 2) return null;
        if (country == null) country = "united-kingdom"; // no country on the name
        String hit = m.get(country + "/" + k);
        if (hit == null && country.equals("ireland")) hit = m.get("united-kingdom/" + k); // UK channels in an Irish list
        if (hit == null && k.endsWith("plus1")) hit = m.get(country + "/" + k.substring(0, k.length() - 5)); // no "+1" logo: the channel's own
        // "BBC One London", "ITV1 Granada": the regions share the channel's logo
        if (hit == null && country.equals("united-kingdom")) {
            for (String s : new String[]{"bbc1", "bbc2", "itv1"}) if (k.startsWith(s) && k.length() > 4 && Character.isLetter(k.charAt(4))) return m.get(country + "/" + s);
        }
        return hit;
    }

    /** "BBC One FHD 50FPS" → "bbc1", "Channel 4 +1" → "channel4plus1": quality and server notes off, numbers as digits. */
    static String key(String name) {
        String n = name.toLowerCase(java.util.Locale.UK).replaceAll("\\(.*?\\)|\\[.*?\\]", " ")
                .replace("&", " and ").replaceAll("\\+\\s*1\\b", " plus1 ").replace("+", " plus ");
        n = java.text.Normalizer.normalize(n, java.text.Normalizer.Form.NFKD); // small raised "ᴴᴰ" → "hd"
        StringBuilder b = new StringBuilder();
        for (String w : n.split("[^\\p{L}\\p{N}]+")) {
            if (w.toLowerCase(java.util.Locale.UK).matches("hd|fhd|uhd|sd|hq|lq|4k|8k|hdr|hdr10|hevc|h26[45]|x26[45]|raw|vip|backup|bk|\\d{2,3}fps|fps|(?:480|540|576|720|1080|2160)[pi]?")) continue;
            switch (w) {
                case "one": b.append('1'); break;
                case "two": b.append('2'); break;
                case "three": b.append('3'); break;
                case "four": b.append('4'); break;
                case "five": b.append('5'); break;
                default: b.append(w.toLowerCase(java.util.Locale.UK));
            }
        }
        return b.toString();
    }
}
