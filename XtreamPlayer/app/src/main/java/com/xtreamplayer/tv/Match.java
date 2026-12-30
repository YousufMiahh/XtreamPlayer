package com.xtreamplayer.tv;

import java.util.ArrayList;
import java.util.List;

/**
 * Search ranking. Every result gets a score, best first:
 *   exact name  >  name starts with it  >  your words together and in order
 *   >  all your words at the start of words  >  contained somewhere.
 * Provider tags in front of names ("UK:", "4K |", "EN -") are ignored, and shorter names win
 * ties, so "premier sports" finds "UK: Premier Sports 1" before "Sky Sports Premier League".
 */
public final class Match {
    private Match() {}

    /** A search, prepared once and used against every title. */
    public static final class Query {
        final String whole;      // "premiersports"
        final String[] words;    // ["premier", "sports"]

        public Query(String text) {
            List<String> w = new ArrayList<>();
            for (String part : Item.fold(text == null ? "" : text).split("[^\\p{L}\\p{N}]+")) {
                String s = Item.squash(part);
                if (!s.isEmpty()) w.add(s);
            }
            words = w.toArray(new String[0]);
            StringBuilder b = new StringBuilder();
            for (String s : words) b.append(s);
            whole = b.toString();
        }

        public boolean usable() { return whole.length() >= 2; }
    }

    /** @return 0 for no match, higher is better. */
    public static int score(Item it, Query q) {
        if (!q.usable()) return 0;
        String c = it.compact();
        // Quick rejection: every word must appear somewhere
        for (String w : q.words) if (!c.contains(w)) return 0;
        String[] t = it.words();
        int start = tagLength(t), tag = 0; // c is the words joined up; the name proper starts at `tag`
        for (int i = 0; i < start; i++) tag += t[i].length();
        boolean core = c.startsWith(q.whole, tag), full = c.startsWith(q.whole);
        if (core && c.length() - tag == q.whole.length() || full && c.length() == q.whole.length()) return 1000;
        if (core || full) return 900; // with or without the "UK:" tag
        int phrase = phraseAt(c, t, start, q.words);
        if (phrase < 0 && start > 0) phrase = phraseAt(c, t, 0, q.words);
        if (phrase >= 0) return 800 - Math.min(phrase, 50); // earlier in the name is better
        if (allWordStarts(t, q.words)) return 600;
        if (c.contains(q.whole)) return 400;
        return 200;
    }

    /** Set when a newer search makes this one pointless. */
    public interface Stale { boolean stale(); }

    /** Sorts by score (best first), then shorter names, keeping the provider's order otherwise. */
    public static List<Item> rank(List<Item> all, String text, int max, java.util.concurrent.atomic.AtomicBoolean cancelled) {
        return rank(all, text, max, (Stale) null, null);
    }

    /**
     * @param keep if given, filled with everything that matched, in the list's own order: what you
     *             type next can only be in there, so the next letter needn't look through it all
     * @return null if it went stale part way
     */
    static List<Item> rank(List<Item> all, String text, int max, Stale s, List<Item> keep) {
        Query q = new Query(text);
        if (!q.usable() || all == null) return new ArrayList<>();
        // Each match as one number that sorts the right way: score, then length, then place in the list
        long[] keys = new long[256];
        int n = 0, i = 0;
        for (Item it : all) {
            if ((i & 1023) == 0 && s != null && s.stale()) return null;
            int score = score(it, q);
            if (score > 0) {
                if (n == keys.length) keys = java.util.Arrays.copyOf(keys, n * 2);
                keys[n++] = (long) (1000 - score) << 48 | (long) Math.min(0xFFFF, it.compact().length()) << 32 | i;
                if (keep != null) keep.add(it);
            }
            i++;
        }
        java.util.Arrays.sort(keys, 0, n);
        List<Item> hits = new ArrayList<>(Math.min(n, max));
        for (int k = 0; k < n && k < max; k++) hits.add(all.get((int) keys[k]));
        return hits;
    }

    /** Whether everything `next` finds was also found by `before` ("doct" after "doc", "doctor s" after "doctor"). */
    static boolean narrows(String before, String next) {
        Query a = new Query(before), b = new Query(next);
        if (!a.usable()) return false;
        for (String w : a.words) {
            boolean in = false;
            for (String x : b.words) if (x.contains(w)) { in = true; break; }
            if (!in) return false;
        }
        return true;
    }

    /** Leading provider tags: "UK", "4K", "EN", "HD"… (short tokens before the real name, max 2). */
    static int tagLength(String[] t) {
        int i = 0;
        while (i < t.length - 1 && i < 2 && t[i].length() <= 3 && isTag(t[i])) i++;
        return i;
    }

    private static boolean isTag(String w) {
        switch (w) {
            case "uk": case "us": case "usa": case "ca": case "au": case "ie": case "en": case "fr": case "de":
            case "es": case "it": case "nl": case "pl": case "pt": case "tr": case "ar": case "in": case "4k":
            case "8k": case "hd": case "fhd": case "uhd": case "sd": case "vip": case "eu": case "nz": case "za":
            case "multi": case "sub": case "dub":
                return true;
            default:
                return false;
        }
    }

    /** Index of the first word where the query's words appear together, in order (last may be partial). */
    private static int phraseAt(String c, String[] t, int from, String[] q) {
        outer:
        for (int i = from; i + q.length <= t.length; i++) {
            for (int k = 0; k < q.length; k++) {
                boolean last = k == q.length - 1;
                if (last ? !t[i + k].startsWith(q[k]) : !t[i + k].equals(q[k])) continue outer;
            }
            return i - from;
        }
        // "spiderman" typed as one word for "Spider-Man"
        if (q.length == 1) {
            int at = 0;
            for (int i = 0; i < t.length; i++) {
                if (i >= from && c.startsWith(q[0], at)) return i - from;
                at += t[i].length();
            }
        }
        return -1;
    }

    private static boolean allWordStarts(String[] t, String[] q) {
        for (String w : q) {
            boolean found = false;
            for (String x : t) if (x.startsWith(w)) { found = true; break; }
            if (!found) return false;
        }
        return true;
    }
}
