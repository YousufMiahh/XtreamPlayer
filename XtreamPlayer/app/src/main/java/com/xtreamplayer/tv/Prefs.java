package com.xtreamplayer.tv;

import android.content.Context;
import android.content.SharedPreferences;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Saved accounts, settings, favourites, resume positions and watch history.
 * Favourites/history/positions are kept per account (each provider has its own IDs).
 */
public class Prefs {
    public static final String DEFAULT_UA = "XtreamPlayer/1.0 (Linux; Android; Fire TV)";

    private final Store sp;

    public Prefs(Context c) {
        sp = Store.of(c);
    }

    // ================================================================ lists, read once

    /**
     * A saved list as it was last read. Good for as long as the saved text is the very same one, so anything
     * that writes it (this app, sync, another account's key) makes it be read again. Never handed out itself.
     */
    private static final class Read {
        final String text;
        final List<Item> items = new ArrayList<>();
        private Set<String> keys;

        Read(String text) { this.text = text; }

        synchronized Set<String> keys() {
            if (keys == null) { keys = new HashSet<>(); for (Item it : items) keys.add(it.key()); }
            return keys;
        }
    }

    private static final Map<String, Read> READ = new HashMap<>();

    private Read read(String key) {
        String text = sp.getString(key, null);
        synchronized (READ) {
            Read r = READ.get(key);
            if (r != null && r.text == text) return r;
        }
        Read r = new Read(text);
        try {
            JSONArray a = new JSONArray(text == null ? "[]" : text);
            for (int i = 0; i < a.length(); i++) r.items.add(Item.fromJson(a.getJSONObject(i)));
        } catch (Exception ignored) {
        }
        synchronized (READ) { READ.put(key, r); }
        return r;
    }

    private static List<Item> copies(List<Item> l) {
        List<Item> out = new ArrayList<>(l.size());
        for (Item it : l) out.add(new Item(it));
        return out;
    }

    /** The same for lists of plain names: {the text, what's in it}. */
    private static final Map<String, Object[]> NAMES = new HashMap<>();

    /** A saved JSON list of strings (a copy). */
    @SuppressWarnings("unchecked")
    List<String> names(String key) {
        String text = sp.getString(key, null);
        synchronized (NAMES) {
            Object[] r = NAMES.get(key);
            if (r != null && r[0] == text) return new ArrayList<>((List<String>) r[1]);
        }
        List<String> out = new ArrayList<>();
        try {
            JSONArray a = new JSONArray(text == null ? "[]" : text);
            for (int i = 0; i < a.length(); i++) out.add(a.getString(i));
        } catch (Exception ignored) {
        }
        synchronized (NAMES) { NAMES.put(key, new Object[]{text, new ArrayList<>(out)}); }
        return out;
    }

    /** "a1234_…": an account's own data, other than the first one's (the same as the pattern ^a\\d+_.*). */
    static boolean prefixed(String k) {
        int i = 1, n = k.length();
        if (n < 3 || k.charAt(0) != 'a') return false;
        while (i < n && k.charAt(i) >= '0' && k.charAt(i) <= '9') i++;
        return i > 1 && i < n && k.charAt(i) == '_';
    }

    /** The same number while everything saved is the same (cheap: kept up to date as things change). */
    int contents() { return sp.contents(); }

    // ================================================================ accounts

    public static class Account {
        public String id = "", name = "", server = "", user = "", pass = "", ua = "";
        public boolean ok;

        public String label() {
            if (name != null && !name.trim().isEmpty()) return name.trim();
            String host = server.replaceFirst("^https?://", "");
            return user + " @ " + host;
        }

        JSONObject toJson() {
            JSONObject o = new JSONObject();
            try {
                o.put("id", id).put("name", name).put("server", server).put("user", user)
                        .put("pass", pass).put("ua", ua).put("ok", ok);
            } catch (Exception ignored) {
            }
            return o;
        }

        static Account fromJson(JSONObject o) {
            Account a = new Account();
            a.id = o.optString("id", "");
            a.name = o.optString("name", "");
            a.server = o.optString("server", "");
            a.user = o.optString("user", "");
            a.pass = o.optString("pass", "");
            a.ua = o.optString("ua", "");
            a.ok = o.optBoolean("ok", false);
            return a;
        }
    }

    private static String accountsText; // what accountsRead came from
    private static JSONObject[] accountsRead;

    public List<Account> accounts() {
        List<Account> out = new ArrayList<>();
        String text = sp.getString("accounts", "[]");
        synchronized (Prefs.class) {
            if (accountsRead == null || accountsText != text) {
                List<JSONObject> l = new ArrayList<>();
                try {
                    JSONArray a = new JSONArray(text);
                    for (int i = 0; i < a.length(); i++) l.add(a.getJSONObject(i));
                } catch (Exception ignored) {
                }
                accountsText = text;
                accountsRead = l.toArray(new JSONObject[0]);
            }
            for (JSONObject o : accountsRead) out.add(Account.fromJson(o)); // new ones: callers change them
        }
        if (out.isEmpty() && !sp.getString("server", "").isEmpty()) {
            // First run after the multi-account update: adopt the old single login.
            Account legacy = new Account();
            legacy.server = sp.getString("server", "");
            legacy.user = sp.getString("user", "");
            legacy.pass = sp.getString("pass", "");
            legacy.ua = sp.getString("ua", "");
            legacy.ok = sp.getBoolean("ok", false);
            out.add(legacy);
            writeAccounts(out);
            sp.edit().putString("current", "").apply();
        }
        return out;
    }

    private void writeAccounts(List<Account> list) {
        JSONArray a = new JSONArray();
        for (Account x : list) a.put(x.toJson());
        sp.edit().putString("accounts", a.toString()).apply();
    }

    /** The account in use, or null if none. */
    public Account current() {
        List<Account> l = accounts();
        String id = sp.getString("current", null);
        for (Account a : l) if (a.id.equals(id)) return a;
        return l.isEmpty() ? null : l.get(0);
    }

    public void setCurrent(String id) {
        sp.edit().putString("current", id).apply();
    }

    public Account newAccount() {
        Account a = new Account();
        a.id = accounts().isEmpty() ? "" : "a" + System.currentTimeMillis();
        return a;
    }

    public void saveAccount(Account acc) {
        List<Account> l = accounts();
        boolean found = false;
        for (int i = 0; i < l.size(); i++) {
            if (l.get(i).id.equals(acc.id)) {
                l.set(i, acc);
                found = true;
            }
        }
        if (!found) {
            l.add(acc);
            Sync.forget(acc.id.isEmpty() ? "" : acc.id + "_");
        }
        writeAccounts(l);
    }

    public void removeAccount(String id) {
        Sync.forget(id.isEmpty() ? "" : id + "_");
        List<Account> l = accounts();
        for (int i = l.size() - 1; i >= 0; i--) if (l.get(i).id.equals(id)) l.remove(i);
        writeAccounts(l);
        String prefix = id.isEmpty() ? null : id + "_";
        SharedPreferences.Editor e = sp.edit();
        for (String k : sp.getAll().keySet()) {
            if (prefix != null && k.startsWith(prefix)) e.remove(k);
            if (prefix == null && isAccountData(k)) e.remove(k);
        }
        e.putString("current", l.isEmpty() ? "" : l.get(0).id).apply();
    }

    private static boolean isAccountData(String k) {
        return k.startsWith("fav_") || k.startsWith("pos_") || k.startsWith("dur_") || k.startsWith("hist_") || k.startsWith("lib_time")
                || k.equals("watched") || k.equals("queue") || k.equals("upnext") || k.startsWith("catname_") || k.startsWith("pic_")
                || k.startsWith("favcat_") || k.startsWith("hide_") || k.startsWith("show_cat_") || k.equals("rec_block") || k.startsWith("adelay_")
                || k.equals("neweps");
    }

    /** Key prefix for the current account's data ("" for the original account, so old data keeps working). */
    String ns() {
        String id = sp.getString("current", null); // fast path: called for every list row
        if (id != null) return id.isEmpty() ? "" : id + "_";
        Account a = current();
        return a == null || a.id.isEmpty() ? "" : a.id + "_";
    }

    /** True once a login has succeeded with the current account. */
    public boolean hasAccount() {
        Account a = current();
        return a != null && a.ok && !a.server.isEmpty() && !a.user.isEmpty();
    }

    public String server() { Account a = current(); return a == null ? "" : a.server; }
    public String user() { Account a = current(); return a == null ? "" : a.user; }
    public String pass() { Account a = current(); return a == null ? "" : a.pass; }

    public String userAgent() {
        Account a = current();
        String ua = a == null ? null : a.ua;
        return ua == null || ua.trim().isEmpty() ? DEFAULT_UA : ua;
    }

    public void setUserAgent(String ua) {
        Account a = current();
        if (a == null) return;
        a.ua = ua == null || ua.equals(DEFAULT_UA) ? "" : ua;
        saveAccount(a);
    }

    // ================================================================ settings (all accounts)

    /** "ts" or "m3u8". */
    public String liveFormat() { return sp.getString("live_format", "ts"); }
    public void setLiveFormat(String f) { sp.edit().putString("live_format", f).apply(); }

    /** 0 small, 1 medium, 2 large, 3 extra large. */
    /**
     * Audio sync in ms (negative = sound brought earlier), per account: per channel, per movie,
     * and for the whole series for episodes (they're almost always encoded the same way).
     */
    public int audioDelay(Item it) { return it == null ? 0 : sp.getInt(syncKey(it), 0); }

    public void setAudioDelay(Item it, int ms) {
        if (it == null) return;
        if (ms == 0) sp.edit().remove(syncKey(it)).apply();
        else sp.edit().putInt(syncKey(it), ms).apply();
    }

    private String syncKey(Item it) {
        if (Item.EPISODE.equals(it.type) && it.parentId != null) return ns() + "adelay_series_" + it.parentId;
        return ns() + "adelay_" + it.type + "_" + it.id;
    }

    public int subtitleSize() { return sp.getInt("sub_size", 1); }
    public void setSubtitleSize(int s) { sp.edit().putInt("sub_size", s).apply(); }

    public int subtitleColor() { return Math.min(sp.getInt("sub_color", 0), 5); }
    public void setSubtitleColor(int i) { sp.edit().putInt("sub_color", i).apply(); }

    public boolean subtitleBackground() { return sp.getBoolean("sub_bg", false); }
    public void setSubtitleBackground(boolean b) { sp.edit().putBoolean("sub_bg", b).apply(); }

    /** 0 = 25%, 1 = 50%, 2 = 75%, 3 = 100%. */
    public int subtitleOpacity() { return Math.min(sp.getInt("sub_bg_opacity", 2), 3); }
    public void setSubtitleOpacity(int i) { sp.edit().putInt("sub_bg_opacity", i).apply(); }

    /** Preferred subtitle language; "" = provider default, "off" = no subtitles. */
    public String subtitleLanguage() { return sp.getString("sub_lang", ""); }
    public void setSubtitleLanguage(String l) { sp.edit().putString("sub_lang", l == null ? "" : l).apply(); }

    public String audioLanguage() { return sp.getString("audio_lang", ""); }
    public void setAudioLanguage(String l) { sp.edit().putString("audio_lang", l == null ? "" : l).apply(); }

    public boolean autoRecover() { return sp.getBoolean("auto_recover", true); }
    public void setAutoRecover(boolean b) { sp.edit().putBoolean("auto_recover", b).apply(); }

    /** 0 Automatic (VLC for Live TV, Android player for Movies & Series), 1 Android player only, 2 VLC only. */
    public int engineMode() { return Math.min(sp.getInt("engine", 0), 2); }
    public void setEngineMode(int m) { sp.edit().putInt("engine", m).apply(); }

    /**
     * A player picked for one channel/video, either by you in the player menu or automatically
     * after a freeze: Boolean.TRUE = VLC, Boolean.FALSE = Android player, null = use the default.
     */
    public Boolean playerChoice(Item it) {
        if (set("vlc_items").contains(it.key())) return Boolean.TRUE;
        if (set("exo_items").contains(it.key())) return Boolean.FALSE;
        // Every episode of a series whose audio needed VLC
        if (Item.EPISODE.equals(it.type) && it.parentId != null && set("vlc_items").contains("series:" + it.parentId)) return Boolean.TRUE;
        return null;
    }

    /** Remember VLC for this title, and for the whole series if it's an episode (the other episodes are almost always the same format). */
    public void rememberVlc(Item it) {
        setPlayerChoice(it, true);
        if (Item.EPISODE.equals(it.type) && it.parentId != null) {
            Set<String> v = new HashSet<>(set("vlc_items"));
            v.add("series:" + it.parentId);
            sp.edit().putStringSet(ns() + "vlc_items", v).apply();
        }
    }

    public void setPlayerChoice(Item it, boolean vlc) {
        Set<String> v = new HashSet<>(set("vlc_items")), x = new HashSet<>(set("exo_items"));
        v.remove(it.key());
        x.remove(it.key());
        (vlc ? v : x).add(it.key());
        sp.edit().putStringSet(ns() + "vlc_items", v).putStringSet(ns() + "exo_items", x).apply();
    }

    public int playerChoiceCount() { return set("vlc_items").size() + set("exo_items").size(); }

    public void clearPlayerChoices() { sp.edit().remove(ns() + "vlc_items").remove(ns() + "exo_items").apply(); }

    /** "Don't recommend based on this": films / series kept out of Because you watched. */
    public boolean recBlocked(String key) { return set("rec_block").contains(key); }
    public void blockRec(String key) {
        Set<String> s = new HashSet<>(set("rec_block"));
        s.add(key);
        sp.edit().putStringSet(ns() + "rec_block", s).apply();
    }
    public int recBlockedCount() { return set("rec_block").size(); }
    public void clearRecBlocks() { sp.edit().remove(ns() + "rec_block").apply(); }

    private Set<String> set(String k) { return sp.getStringSet(ns() + k, java.util.Collections.<String>emptySet()); }

    Store raw() { return sp; }

    /** True if VLC crashed the app on this device; we then use the Android player. */
    public boolean vlcBroken() { return sp.getBoolean("vlc_broken", false); }
    public void setVlcBroken(boolean b) { sp.edit().putBoolean("vlc_broken", b).apply(); }

    /** One-time notice to show after VLC crashed. */
    public boolean takeVlcBrokenNotice() {
        boolean b = sp.getBoolean("vlc_broken_notice", false);
        if (b) sp.edit().putBoolean("vlc_broken_notice", false).apply();
        return b;
    }

    public boolean darkTheme() { return sp.getBoolean("dark", true); }
    public void setDarkTheme(boolean b) { sp.edit().putBoolean("dark", b).apply(); }

    /** 0 off, 1 on (muted), 2 on with sound. */
    public int previewMode() { return sp.getInt("preview", 2); } // on with sound unless changed in Settings
    public void setPreviewMode(int m) { sp.edit().putInt("preview", m).apply(); }
    /** Film / series previews (Home cards and the page behind Resume): 1 on, 0 off. */
    /** Sync watch data with your other devices (on unless turned off in Settings). */
    public boolean syncEnabled() { return sp.getBoolean("cloud_sync", true); }
    public void setSyncEnabled(boolean b) { sp.edit().putBoolean("cloud_sync", b).apply(); }

    /** Film / series previews: 0 off, 1 on (muted), 2 on with sound. */
    public int homePreviews() { return Math.max(0, Math.min(2, sp.getInt("home_previews", 1))); }
    public void setHomePreviews(int m) { sp.edit().putInt("home_previews", m).apply(); }

    /** Hours between automatic library refreshes: 0 = every launch, -1 = manual only. */
    public int refreshHours() { return sp.getInt("refresh_hours", 12); }
    public void setRefreshHours(int h) { sp.edit().putInt("refresh_hours", h).apply(); }

    public long lastRefresh() { return sp.getLong(ns() + "lib_time", 0); }
    public void setLastRefresh(long t) { sp.edit().putLong(ns() + "lib_time", t).apply(); }

    // ================================================================ favourites (per account)

    /** In your order. (The list is a copy; what's in it is the same each time, so a screen can tell nothing has changed.) */
    public List<Item> favs(String type) {
        return new ArrayList<>(read(ns() + "fav_" + type).items);
    }

    public boolean isFav(Item it) {
        return read(ns() + "fav_" + it.type).keys().contains(it.key());
    }

    /** @return true if the item is now a favourite. */
    public boolean toggleFav(Item it) {
        String key = ns() + "fav_" + it.type;
        List<Item> list = favs(it.type);
        boolean removed = false;
        for (int i = list.size() - 1; i >= 0; i--) {
            if (list.get(i).id.equals(it.id)) {
                list.remove(i);
                removed = true;
            }
        }
        if (!removed) list.add(it);
        JSONArray a = new JSONArray();
        for (Item f : list) a.put(f.toJson());
        Read now = new Read(a.toString());
        now.items.addAll(list);
        synchronized (READ) { READ.put(key, now); }
        sp.edit().putString(key, now.text).apply();
        return !removed;
    }

    // ================================================================ favourite categories (per account and section)

    public List<String> favCategories(String type) {
        return names(ns() + "favcat_" + type);
    }

    public boolean isFavCategory(String type, String id) { return favCategories(type).contains(id); }

    /** @return true if the category is now a favourite. */
    public boolean toggleFavCategory(String type, String id) {
        List<String> l = favCategories(type);
        boolean now = !l.remove(id);
        if (now) l.add(id);
        sp.edit().putString(ns() + "favcat_" + type, new JSONArray(l).toString()).apply();
        return now;
    }

    // ================================================================ customise the home screen

    /** Rows that can be switched on or off in Settings → Customise Home Screen (all on by default). */
    public static final String[] HOME_KEYS = {"continue", "recent", "fav_live", "fav_movie", "fav_series",
            "top_movies", "top_series", "recommended", "new_movies", "new_series"};
    public static final String[] HOME_NAMES = {"Continue Watching", "Recent Channels", "Favourite Channels",
            "Favourite Movies", "Favourite Series", "Top 10 Movies in the UK", "Top 10 Series in the UK", "Because You Watched…",
            "Recently Added Movies", "Recently Added Series"};

    public boolean homeShows(String key) { return sp.getBoolean("home_" + key, true); }

    public void setHomeShows(String key, boolean on) { sp.edit().putBoolean("home_" + key, on).apply(); }

    // ================================================================ resume positions (per account, ms)

    public long position(Item it) { return sp.getLong(ns() + "pos_" + it.key(), 0); }

    // ================================================================ up next (Continue Watching)

    /** The next episode after one you finished: shown in Continue Watching at the start. */
    public void markUpNext(Item it) {
        addHistory(it);
        Set<String> s = new HashSet<>(set("upnext"));
        if (s.add(it.key())) sp.edit().putStringSet(ns() + "upnext", s).apply();
    }

    public boolean isUpNext(Item it) { return it != null && set("upnext").contains(it.key()); }

    private void clearUpNext(Item it) {
        Set<String> s = set("upnext");
        if (!s.contains(it.key())) return;
        s = new HashSet<>(s);
        s.remove(it.key());
        sp.edit().putStringSet(ns() + "upnext", s).apply();
    }

    // ================================================================ picture shape (per channel / film / series)

    /** 0 Fit, 1 Fill, 2 Stretch, 3 16:9, 4 4:3. Episodes share their series' setting. */
    public int picture(Item it) { return it == null ? 0 : sp.getInt(ns() + "pic_" + pictureKey(it), 0); }

    public void setPicture(Item it, int mode) {
        if (mode <= 0) sp.edit().remove(ns() + "pic_" + pictureKey(it)).apply();
        else sp.edit().putInt(ns() + "pic_" + pictureKey(it), mode).apply();
    }

    private static String pictureKey(Item it) {
        return Item.EPISODE.equals(it.type) && it.parentId != null ? "series_" + it.parentId : it.key();
    }

    public void setPosition(Item it, long ms) {
        clearUpNext(it); // started (or removed): an ordinary entry from now on
        if (ms <= 0) sp.edit().remove(ns() + "pos_" + it.key()).apply();
        else sp.edit().putLong(ns() + "pos_" + it.key(), ms).apply();
    }

    public long duration(Item it) { return sp.getLong(ns() + "dur_" + it.key(), 0); }

    public void setDuration(Item it, long ms) {
        if (ms > 0) sp.edit().putLong(ns() + "dur_" + it.key(), ms).apply();
    }

    // ================================================================ already watched (per account)

    public boolean isWatched(Item it) { return it != null && set("watched").contains(it.key()); }

    /** Watched: off Continue Watching and out of the queue; unwatched: shows as new again. */
    public void setWatched(Item it, boolean watched) {
        if (it == null) return;
        Set<String> s = new HashSet<>(set("watched"));
        if (watched) s.add(it.key()); else s.remove(it.key());
        sp.edit().putStringSet(ns() + "watched", s).apply();
        if (watched) {
            setPosition(it, 0);
            queueRemove(it);
        }
    }

    public void setWatched(List<Item> items, boolean watched) {
        Set<String> s = new HashSet<>(set("watched")), up = new HashSet<>(set("upnext"));
        SharedPreferences.Editor e = sp.edit(); // all in one go: a season can be thirty episodes
        for (Item it : items) {
            if (watched) s.add(it.key()); else s.remove(it.key());
            if (watched && up.remove(it.key())) e.putStringSet(ns() + "upnext", up);
            if (watched) e.remove(ns() + "pos_" + it.key());
        }
        e.putStringSet(ns() + "watched", s).apply();
        if (watched) {
            List<Item> q = queue();
            Set<String> keys = new HashSet<>();
            for (Item it : items) keys.add(it.key());
            boolean changed = false;
            for (java.util.Iterator<Item> i = q.iterator(); i.hasNext(); ) if (keys.contains(i.next().key())) { i.remove(); changed = true; }
            if (changed) saveQueue(q);
        }
    }

    public int watchedCount(List<Item> items) {
        Set<String> s = set("watched");
        int n = 0;
        for (Item it : items) if (s.contains(it.key())) n++;
        return n;
    }

    // ================================================================ playback queue (per account, in order)

    public List<Item> queue() { return copies(read(ns() + "queue").items); }

    private void saveQueue(List<Item> l) {
        JSONArray a = new JSONArray();
        for (Item it : l) a.put(it.toJson());
        sp.edit().putString(ns() + "queue", a.toString()).apply();
    }

    public boolean inQueue(Item it) {
        if (it == null) return false;
        return read(ns() + "queue").keys().contains(it.key());
    }

    public void queueAdd(Item it) {
        List<Item> l = queue();
        for (Item q : l) if (q.key().equals(it.key())) return;
        l.add(it);
        saveQueue(l);
    }

    public void queueRemove(Item it) {
        if (it == null) return;
        List<Item> l = queue();
        for (int i = l.size() - 1; i >= 0; i--) if (l.get(i).key().equals(it.key())) l.remove(i);
        saveQueue(l);
    }

    /** What plays after this (the first queued item that isn't this one), or null. */
    public Item queueNextAfter(Item current) {
        for (Item q : queue()) if (current == null || !q.key().equals(current.key())) return q;
        return null;
    }

    // ================================================================ your own category names (per account)

    public String catName(String type, String id) { return sp.getString(ns() + "catname_" + type + "_" + id, null); }

    public void setCatName(String type, String id, String name) {
        if (name == null || name.trim().isEmpty()) sp.edit().remove(ns() + "catname_" + type + "_" + id).apply();
        else sp.edit().putString(ns() + "catname_" + type + "_" + id, name.trim()).apply();
    }

    // ================================================================ watch history (per account, newest first)

    public void addHistory(Item it) {
        boolean live = Item.LIVE.equals(it.type);
        List<Item> list = history(live);
        for (int i = list.size() - 1; i >= 0; i--) if (list.get(i).key().equals(it.key())) list.remove(i);
        list.add(0, it);
        while (list.size() > 40) list.remove(list.size() - 1);
        JSONArray a = new JSONArray();
        for (Item h : list) a.put(h.toJson());
        sp.edit().putString(ns() + "hist_" + (live ? "live" : "vod"), a.toString()).apply();
    }

    /** True if it's in Recent Channels (or recently played films / episodes). */
    public boolean inHistory(Item it) {
        if (it == null) return false;
        return past(Item.LIVE.equals(it.type)).keys().contains(it.key());
    }

    /** Takes one channel (or film / episode) off the recently watched list (synced to your other devices). */
    public void removeHistory(Item it) {
        boolean live = Item.LIVE.equals(it.type);
        List<Item> list = history(live);
        JSONArray a = new JSONArray();
        for (Item h : list) if (!h.key().equals(it.key())) a.put(h.toJson());
        sp.edit().putString(ns() + "hist_" + (live ? "live" : "vod"), a.toString()).apply();
    }

    private Read past(boolean live) { return read(ns() + "hist_" + (live ? "live" : "vod")); }

    public List<Item> history(boolean live) { return copies(past(live).items); }

    /** Movies and episodes started but not finished. */
    public List<Item> continueWatching() {
        List<Item> out = new ArrayList<>();
        Set<String> up = set("upnext");
        for (Item it : past(false).items) if (position(it) > 0 || up.contains(it.key())) out.add(new Item(it));
        return out;
    }

    public List<Item> continueMovies() {
        List<Item> out = new ArrayList<>();
        for (Item it : continueWatching()) if (Item.MOVIE.equals(it.type)) out.add(it);
        return out;
    }

    /** Series you've been watching, most recent first (one entry per series). */
    public List<Item> continueSeries() {
        Map<String, Item> m = new LinkedHashMap<>();
        for (Item ep : past(false).items) {
            if (!Item.EPISODE.equals(ep.type) || ep.parentId == null || m.containsKey(ep.parentId)) continue;
            Item s = new Item(Item.SERIES, ep.parentId, ep.parentName == null ? "" : ep.parentName);
            s.icon = ep.parentIcon;
            m.put(ep.parentId, s);
        }
        return new ArrayList<>(m.values());
    }

    public void clearHistory() {
        String ns = ns();
        SharedPreferences.Editor e = sp.edit();
        for (String k : sp.getAll().keySet()) {
            String rest = ns.isEmpty() ? k : (k.startsWith(ns) ? k.substring(ns.length()) : null);
            if (rest == null) continue;
            if (ns.isEmpty() && prefixed(rest)) continue; // another account's data
            if (rest.startsWith("pos_") || rest.startsWith("dur_") || rest.startsWith("hist_") || rest.equals("upnext")) e.remove(k);
        }
        e.apply();
    }
}
