package com.xtreamplayer.tv;

import android.app.Activity;
import android.app.AlertDialog;
import android.widget.Toast;

import java.util.ArrayList;
import java.util.List;

/**
 * Hold OK / ☰ on a film, series or episode: Favourite, Add to Queue, Mark as watched (and for an
 * episode, the whole season), Remove from Continue Watching.
 */
final class ItemMenu {
    private ItemMenu() {}

    /**
     * @param season the episode's season (for "Mark season as watched"), or null
     * @param changed run after anything changed, to refresh the screen
     */
    static void show(final Activity a, final Prefs prefs, final Item it, final List<Item> season, final Runnable changed) {
        final boolean episode = Item.EPISODE.equals(it.type), series = Item.SERIES.equals(it.type), live = Item.LIVE.equals(it.type);
        final List<String> labels = new ArrayList<>();
        final List<Runnable> actions = new ArrayList<>();

        if (!episode) {
            final boolean fav = prefs.isFav(it);
            labels.add(fav ? "♥  Remove from Favourites" : "♡  Add to Favourites");
            actions.add(new Runnable() { public void run() { Open.toggleFav(a, prefs, it); } });
        }
        if (!series && !live) {
            final boolean queued = prefs.inQueue(it);
            labels.add(queued ? "−  Remove from Queue" : "＋  Add to Queue");
            actions.add(new Runnable() {
                public void run() {
                    if (queued) prefs.queueRemove(it); else prefs.queueAdd(it);
                    Toast.makeText(a, (queued ? "Removed from your Queue — " : "Added to your Queue — ") + it.name, Toast.LENGTH_SHORT).show();
                }
            });
            final boolean watched = prefs.isWatched(it);
            labels.add(watched ? "○  Mark as Unwatched" : "✓  Mark as Watched");
            actions.add(new Runnable() { public void run() { prefs.setWatched(it, !watched); } });
        }
        if (episode && season != null && !season.isEmpty()) {
            final boolean all = prefs.watchedCount(season) == season.size();
            labels.add(all ? "○  Mark Season as Unwatched" : "✓  Mark Season as Watched");
            actions.add(new Runnable() { public void run() { prefs.setWatched(season, !all); } });
        }
        if (live && prefs.inHistory(it)) {
            labels.add("✕  Remove from Recent Channels");
            actions.add(new Runnable() { public void run() { prefs.removeHistory(it); } });
        }
        if (!series && !live && (prefs.position(it) > 0 || prefs.isUpNext(it))) {
            labels.add("✕  Remove from Continue Watching");
            actions.add(new Runnable() { public void run() { prefs.setPosition(it, 0); } });
        }
        String title = episode && it.parentName != null ? it.parentName + "  ·  " + it.name : it.name;
        new GlassDialog(a)
                .setCustomTitle(header(a, prefs, it, title))
                .setItems(labels.toArray(new String[0]), new android.content.DialogInterface.OnClickListener() {
                    public void onClick(android.content.DialogInterface d, int which) {
                        actions.get(which).run();
                        if (changed != null) changed.run();
                    }
                })
                .show();
    }

    /** What the options are for: its picture, its name, and "Film · 40:00 left". */
    private static android.view.View header(Activity a, Prefs prefs, Item it, String name) {
        android.widget.LinearLayout h = new android.widget.LinearLayout(a);
        h.setGravity(android.view.Gravity.CENTER_VERTICAL);
        h.setPadding(Ui.dp(a, 24), Ui.dp(a, 22), Ui.dp(a, 24), Ui.dp(a, 14));
        android.widget.FrameLayout art = new android.widget.FrameLayout(a);
        art.setBackground(Ui.glass(a, 10));
        art.setClipToOutline(true);
        android.widget.ImageView img = new android.widget.ImageView(a);
        boolean live = Item.LIVE.equals(it.type);
        img.setScaleType(live ? android.widget.ImageView.ScaleType.FIT_CENTER : android.widget.ImageView.ScaleType.CENTER_CROP);
        if (live) { int p = Ui.dp(a, 7); img.setPadding(p, p, p, p); }
        art.addView(img, new android.widget.FrameLayout.LayoutParams(android.view.ViewGroup.LayoutParams.MATCH_PARENT, android.view.ViewGroup.LayoutParams.MATCH_PARENT));
        ImageLoader.load(img, it.icon != null ? it.icon : it.parentIcon, it, 240, 136);
        android.widget.LinearLayout.LayoutParams al = new android.widget.LinearLayout.LayoutParams(Ui.dp(a, 86), Ui.dp(a, 49));
        al.rightMargin = Ui.dp(a, 15);
        h.addView(art, al);
        android.widget.LinearLayout col = new android.widget.LinearLayout(a);
        col.setOrientation(android.widget.LinearLayout.VERTICAL);
        col.addView(Ui.lines(Ui.title(a, name, 19), 2));
        long pos = prefs.position(it), dur = prefs.duration(it);
        String kind = live ? "Channel" : Item.SERIES.equals(it.type) ? "Series" : Item.EPISODE.equals(it.type) ? "Episode" : "Film";
        android.widget.TextView sub = Ui.oneLine(Ui.text(a, XtreamApi.joinNonEmpty(kind, it.info,
                pos > 0 && dur > 0 ? SeriesActivity.fmt(Math.max(0, dur - pos)) + " left" : null), 13, Ui.TEXT2));
        sub.setPadding(0, Ui.dp(a, 4), 0, 0);
        col.addView(sub);
        h.addView(col, new android.widget.LinearLayout.LayoutParams(0, android.view.ViewGroup.LayoutParams.WRAP_CONTENT, 1));
        return h;
    }
}
