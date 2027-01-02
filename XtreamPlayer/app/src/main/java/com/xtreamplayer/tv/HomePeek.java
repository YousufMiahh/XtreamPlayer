package com.xtreamplayer.tv;

import android.app.Activity;
import android.graphics.Bitmap;
import android.text.TextPaint;
import android.view.View;
import android.view.ViewGroup;
import android.view.ViewTreeObserver;
import android.widget.FrameLayout;
import android.widget.LinearLayout;

import java.util.List;

/**
 * Home, Netflix-style: one big 16:9 card stands over the first place of the row you're on, with the
 * title's wide picture (TMDB's), its logo and its details, and starts playing (muted) once you've
 * stopped on it. Along a row, the next title fades in while the row slides past behind it. Up or
 * down, the page slides and the next row gets the big card. Settings → Film & Series Previews
 * turns it off.
 *
 * Everything here moves by sliding and fading what's already laid out. What you've moved to is
 * looked at once a frame, just before drawing, however many presses came in.
 */
final class HomePeek {
    private static final long PLAY_AFTER_MS = 450; // play once you've stopped on it
    private static final long FILM_START_MS = 5 * 60_000L, EPISODE_START_MS = 3 * 60_000L;
    private static final int PAGE_MS = Ui.ANIM_MS + 60;
    /** Presses closer together than this are a key being held. */
    private static final long HELD_MS = 150;

    /** The screen, with everything on Home in one tall piece that slides up and down in it. */
    static final class Page extends FrameLayout {
        final FrameLayout all, over;
        final LinearLayout col;

        Page(Activity a, LinearLayout col) {
            super(a);
            this.col = col;
            all = new FrameLayout(a);
            all.setClipChildren(false);
            all.addView(col, new LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
            over = new FrameLayout(a); // the big cards, over the rows
            over.setClipChildren(false);
            all.addView(over, new LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
            addView(all, new LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        }

        @Override protected void measureChildWithMargins(View child, int w, int usedW, int h, int usedH) {
            super.measureChildWithMargins(child, w, usedW, MeasureSpec.makeMeasureSpec(0, MeasureSpec.UNSPECIFIED), 0);
        }
    }

    private final Activity a;
    private final Prefs prefs;
    private final XtreamApi api;
    private final Preview preview;
    private final Page page;
    private final View topBar;
    private boolean active = true;

    /** The row you're on, and the big card when it's over it. */
    private Cards.SlotRow row;
    private BigCard big;
    private final java.util.ArrayList<BigCard> cards = new java.util.ArrayList<>();

    HomePeek(Activity a, Prefs prefs, XtreamApi api, Page page, View topBar) {
        this.a = a;
        this.prefs = prefs;
        this.api = api;
        this.page = page;
        this.topBar = topBar;
        preview = new Preview(a, prefs, api, new FrameLayout(a), null);
        preview.setPicture(Engine.PIC_FILL);
        page.getViewTreeObserver().addOnGlobalFocusChangeListener(new ViewTreeObserver.OnGlobalFocusChangeListener() {
            public void onGlobalFocusChanged(View old, View now) { look(); }
        });
        if (prefs.homePreviews() != 0) Async.whenQuiet(new Runnable() { // ready for the first move down
            public void run() {
                if (HomePeek.this.a.isFinishing()) return;
                while (count(Cards.Shape.HOME_POSTER) < 2) make(Cards.Shape.HOME_POSTER);
            }
        });
    }

    void pause() {
        active = false;
        quiet();
        dropSpent();
    }

    void resume() { active = true; }

    /** Home is on screen (just opened, or back from a film): the card you're on plays again. */
    void wake() {
        if (!active) return;
        look();
        if (big != null && host == null && !over) playSoon();
    }

    void release() {
        active = false;
        quiet();
        dropSpent();
        preview.release();
        for (Runnable r : new Runnable[]{rest, landing, describe, around, redress}) Async.MAIN.removeCallbacks(r);
        wanted = java.util.Collections.emptySet();
    }

    // ------------------------------------------------------------ where you are

    private boolean looking;

    /** Looks at where you are once the rows are laid out, just before they're next drawn. Also when the rows have changed. */
    void look() {
        if (looking) return;
        looking = true;
        page.getViewTreeObserver().addOnPreDrawListener(new ViewTreeObserver.OnPreDrawListener() {
            public boolean onPreDraw() {
                page.getViewTreeObserver().removeOnPreDrawListener(this);
                looking = false;
                int had = cards.size();
                if (!a.isFinishing()) settle();
                return cards.size() == had; // a new big card is laid out first
            }
        });
        page.invalidate();
    }

    private long lastMove;
    private boolean shown; // the first time, everything's simply there

    private void settle() {
        View f = a.getCurrentFocus();
        Cards.SlotRow to = f != null && f.getParent() instanceof Cards.SlotRow ? (Cards.SlotRow) f.getParent() : null;
        int at = to == null ? -1 : to.indexOfChild(f);
        long now = android.os.SystemClock.uptimeMillis(), every = now - lastMove;
        if (to == row && (to == null || at == to.at())) { // only the page around you can have changed
            place(to == null);
            return;
        }
        lastMove = now;
        if (to == row) {
            along(at, every < HELD_MS ? Math.max(40, every) : 0);
            place(true);
            return;
        }
        Cards.SlotRow was = row;
        BigCard had = big;
        boolean gone = was != null && !was.isAttachedToWindow(); // the rows were made again
        row = to;
        if (to != null) to.slide(at, true, 0);
        if (gone && had != null && to != null && to.big && to.shape() == had.shape && key(had.tile()).equals(key(to.chosen()))) { // on the same title: nothing to see
            listen(had.tile(), false);
            had.row = to;
            to.open(true, true);
            to.covered(true);
            dress(0);
            place(false);
            settled();
            return;
        }
        quiet();
        for (Runnable r : new Runnable[]{rest, landing, describe}) Async.MAIN.removeCallbacks(r);
        big = null;
        if (had != null) {
            listen(had.tile(), false);
            had.describe(null, false, 0);
            had.animate().cancel();
            if (gone) had.setAlpha(0f);
            else had.animate().alpha(0f).setDuration(BigCard.FADE_MS).setInterpolator(Ui.EASE).withEndAction(null).start();
        }
        if (was != null && !gone) { // its poster's back in its place, and the ones after it close up
            was.covered(false);
            was.open(false, false);
        }
        if (to != null && to.big) {
            if (every < HELD_MS && shown) Async.MAIN.postDelayed(landing, 120); // rows going by: once you've stopped on one
            else land();
        } else if (to != null) aroundSoon();
        place(shown && !gone);
        if (to != null) shown = true;
    }

    private final Runnable landing = new Runnable() {
        public void run() {
            if (row == null || !row.big || big != null || !row.isAttachedToWindow()) return;
            land();
            place(true);
        }
    };

    /** The big card comes in over the first place of this row, and the row makes room for it. */
    private void land() {
        if (row.chosen() == null) return;
        final BigCard b = spare(row.shape());
        final Cards.SlotRow r = row;
        b.animate().cancel();
        b.row = r;
        b.detailsAt(r.getHeight() - r.getPaddingTop());
        b.setTranslationY(yOf(r) + r.getPaddingTop() + Cards.shelfOf(r).getTranslationY()); // the shelf may be on its way somewhere
        b.goesTo = Float.NaN;
        b.describe(null, false, 0);
        big = b;
        dress(0);
        r.open(true, !shown);
        if (!shown) {
            b.setAlpha(1f);
            r.covered(true);
        } else {
            b.setAlpha(0f);
            b.animate().alpha(1f).setDuration(BigCard.FADE_MS).setInterpolator(Ui.EASE).withEndAction(new Runnable() {
                public void run() { if (big == b && row == r) r.covered(true); } // the poster it has come in over
            }).start();
        }
        settled();
    }

    /** Another title in the same row: it fades in while the row slides by. */
    private void along(int at, long every) {
        quiet();
        if (big == null) { // a channel, or the big card hasn't landed yet
            row.slide(at, false, every);
            if (row.big) { Async.MAIN.removeCallbacks(landing); Async.MAIN.postDelayed(landing, 120); } else aroundSoon();
            return;
        }
        listen(big.tile(), false);
        row.covered(true);
        row.slide(at, false, every);
        big.describe(null, false, 0); // the last one's details go at once
        Async.MAIN.removeCallbacks(rest);
        Async.MAIN.removeCallbacks(describe);
        if (every > 0) { // held: it keeps up as well as it can, one whole fade at a time
            if (!big.fading()) dress(BigCard.FADE_MS);
            Async.MAIN.postDelayed(rest, 130);
            return;
        }
        dress(BigCard.FADE_MS);
        settled();
    }

    /** You've stopped after running along the row. */
    private final Runnable rest = new Runnable() {
        public void run() {
            if (row == null || big == null) return;
            dress(BigCard.FADE_MS);
            settled();
        }
    };

    /** On this title for now: its details next, then a preview, and the ones around it are got ready. */
    private void settled() {
        Cards.Tile t = row.chosen();
        listen(t, true);
        Async.MAIN.removeCallbacks(describe);
        if (big.getAlpha() < 1f) Async.MAIN.postDelayed(describe, 90); // just landed: once there's room for them
        else page.postOnAnimation(describe); // the frame after: the words take a moment to set out
        java.util.Set<String> one = new java.util.HashSet<>(wanted);
        one.add(key(t));
        wanted = one;
        ask(t.item(), true);
        aroundSoon();
        over = false;
        if (host == null) playSoon();
    }

    private void aroundSoon() {
        Async.MAIN.removeCallbacks(around);
        Async.MAIN.postDelayed(around, 150);
    }

    private void playSoon() {
        Async.MAIN.removeCallbacks(play);
        Async.MAIN.postDelayed(play, PLAY_AFTER_MS);
    }

    private static String key(Cards.Tile t) { return t == null || t.item() == null ? "" : t.item().key(); }

    // ------------------------------------------------------------ up and down

    /** Where this is on Home's one tall page, as laid out. */
    private int yOf(View v) {
        int y = 0;
        for (Object p = v; p instanceof View && p != page.all; p = ((View) p).getParent()) y += ((View) p).getTop();
        return y;
    }

    /** Where the page is, or is on its way to. */
    private int pageAt;

    /**
     * Everything up and down the page: room under the row you're on for its details (the shelves
     * after it stand lower), and the page slid so that row is always in the same place, at the top.
     * The first one keeps the bar above it.
     */
    private void place(boolean move) {
        int gap = row != null && row.big ? BigCard.detailsRoom(a) : 0, after = -1;
        for (int g = 0; g < page.col.getChildCount(); g++) {
            if (!(page.col.getChildAt(g) instanceof ViewGroup)) continue;
            ViewGroup group = (ViewGroup) page.col.getChildAt(g);
            for (int i = 0; i < group.getChildCount(); i++) {
                View shelf = group.getChildAt(i);
                Cards.SlotRow r = Cards.rowOf(shelf);
                if (r == null) continue;
                if (after >= 0) after++;
                int want = after > 0 ? gap : 0;
                if (r.shift != want) {
                    boolean room = want > r.shift; // room is made quickly: the details are on their way in
                    r.shift = want;
                    slideTo(shelf, want, move && yOf(shelf) < pageAt + 2 * page.getHeight(), room); // not the ones a long way down
                    for (BigCard b : cards) if (b.row == r && b != big) slideTo(b, b.goesTo = yOf(r) + r.getPaddingTop() + want, move, room); // as it fades
                }
                if (r == row) after = 0;
            }
        }
        if (big != null) {
            float y = yOf(row) + row.getPaddingTop() + row.shift;
            if (big.goesTo != y) slideTo(big, big.goesTo = y, move, false);
        }
        int to = pageAt;
        if (row != null) {
            int top = yOf(Cards.shelfOf(row));
            to = top < Ui.dp(a, 200) ? 0 : top - Ui.dp(a, 12);
            to = Math.max(0, Math.min(to, page.col.getHeight() + gap - page.getHeight()));
        } else if (topBar.hasFocus()) to = 0;
        if (to != pageAt) slideTo(page.all, -(pageAt = to), move, false);
    }

    private static void slideTo(View v, float y, boolean move, boolean quick) {
        if (v.getTranslationY() == y && !move) return;
        v.animate().translationY(y).setDuration(!move ? 0 : quick ? Cards.SlotRow.SLIDE_MS : PAGE_MS).setInterpolator(quick ? Cards.SlotRow.SLIDE : Ui.EASE).start();
        if (!move) v.setTranslationY(y); // now, not in the next frame
    }

    // ------------------------------------------------------------ the big cards

    /** One that isn't in use: there are two of each shape, so one can go as the other comes. */
    private BigCard spare(Cards.Shape shape) {
        BigCard best = null;
        for (BigCard b : cards) if (b.shape == shape && (best == null || b.getAlpha() < best.getAlpha())) best = b;
        return best == null || best.getAlpha() > 0 && count(shape) < 2 ? make(shape) : best;
    }

    private int count(Cards.Shape shape) {
        int n = 0;
        for (BigCard b : cards) if (b.shape == shape) n++;
        return n;
    }

    private BigCard make(Cards.Shape shape) {
        BigCard b = new BigCard(a, shape);
        b.setAlpha(0f);
        FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.leftMargin = Ui.dp(a, 64);
        page.over.addView(b, lp);
        cards.add(b);
        return b;
    }

    /** The chosen card's own picture stands in until its wide one is here: if that comes in late, it's shown. */
    private void listen(Cards.Tile t, boolean on) { if (t != null) t.arrived = on ? redress : null; }

    private String dressed = "";
    private Bitmap wide, logo;

    /** The title you're on, in the big card: as much of it as there is so far. */
    private void dress(int ms) {
        Cards.Tile t = row == null ? null : row.chosen();
        if (big == null || t == null) return;
        String k = key(t);
        if (!k.equals(dressed)) { dressed = k; wide = logo = null; }
        Tmdb.Details d = looks.get(k);
        if (d != null) {
            Bitmap b = ImageLoader.cached(d.backdrop), l = ImageLoader.cached(d.logo);
            if (b != null) wide = b;
            if (l != null) logo = l;
        }
        big.show(t, wide, logo, ms);
    }

    /** More of it has come: after the fade that's going on, if there is one. */
    private final Runnable redress = new Runnable() {
        public void run() {
            Async.MAIN.removeCallbacks(this);
            if (big == null || row == null || row.chosen() == null || big.tile() != row.chosen()) return;
            if (big.fading()) Async.MAIN.postDelayed(this, 30); else dress(220);
        }
    };

    private final Runnable describe = new Runnable() {
        public void run() { describe(90); }
    };

    private void describe(int ms) {
        Cards.Tile t = row == null ? null : row.chosen();
        if (big == null || t == null || big.tile() != t || t.item() == null) return;
        big.describe(looks.get(key(t)), !Item.MOVIE.equals(t.item().type), ms);
    }

    // ------------------------------------------------------------ pictures and details (TMDB), ahead of time

    private final android.util.LruCache<String, Tmdb.Details> looks = new android.util.LruCache<>(300);
    /** The titles worth looking up now: the one you're on and those a press away. Any others still waiting are dropped. */
    private volatile java.util.Set<String> wanted = java.util.Collections.emptySet();
    private final java.util.HashSet<String> asking = new java.util.HashSet<>();
    private static final java.util.concurrent.ExecutorService AHEAD = java.util.concurrent.Executors.newSingleThreadExecutor(Async.behind("ahead"));

    private final Runnable around = new Runnable() {
        public void run() {
            if (row == null) return;
            java.util.List<Item> next = new java.util.ArrayList<>();
            for (int by : new int[]{0, 1, -1, 2}) next.add(row.big ? row.item(row.at() + by) : null);
            for (int step : new int[]{1, -1}) {
                Cards.SlotRow r = Cards.beside(row, step);
                if (r != null && r.big) next.add(r.item(r.at()));
            }
            java.util.Set<String> keys = new java.util.HashSet<>();
            for (Item it : next) if (it != null) keys.add(it.key());
            wanted = keys;
            for (int i = 1; i < next.size(); i++) if (next.get(i) != null) ask(next.get(i), false);
        }
    };

    private void ask(final Item it, final boolean now) {
        if (it == null) return;
        final String k = it.key();
        Tmdb.Details have = looks.get(k);
        if (have != null) { fetch(k, have); return; }
        if (!asking.add(k + now)) return;
        final TextPaint style = big == null ? null : big.summaryPaint();
        Async.Work<Tmdb.Details> work = new Async.Work<Tmdb.Details>() {
            public Tmdb.Details run() {
                if (!wanted.contains(k)) return null; // moved on already: nothing to look up
                Tmdb.Details d = Tmdb.about(a, api, it);
                if (d != null && d.overview != null && style != null) { // the letters are measured here, so setting the words out later is quick
                    new android.text.StaticLayout(d.overview, style, Ui.dp(a, 760), android.text.Layout.Alignment.ALIGN_NORMAL, 1.15f, 0, false);
                }
                return d;
            }
        };
        Async.Done<Tmdb.Details> done = new Async.Done<Tmdb.Details>() {
            public void done(Tmdb.Details d, Exception e) {
                asking.remove(k + now);
                if (d == null || a.isFinishing()) return;
                looks.put(k, d);
                fetch(k, d);
                if (row != null && k.equals(key(row.chosen())) && big != null && big.tile() == row.chosen()) describe(220);
            }
        };
        if (now) Async.run(work, done); else Async.runOn(AHEAD, work, done);
    }

    private void fetch(String k, Tmdb.Details d) {
        picture(k, d.backdrop, 780, 440);
        picture(k, d.logo, 500, 200);
    }

    private void picture(final String k, final String url, int w, int h) {
        if (url == null) return;
        if (ImageLoader.cached(url) == null) ImageLoader.prefetch(url, w, h, new Runnable() { public void run() { came(k, url); } });
        else came(k, url);
    }

    private void came(String k, String url) {
        if (row != null && k.equals(key(row.chosen()))) { redress.run(); return; }
        Bitmap b = ImageLoader.cached(url);
        if (b != null && wanted.contains(k)) b.prepareToDraw(); // handed to the graphics chip before it's needed
    }

    // ------------------------------------------------------------ the preview

    private FrameLayout host, spent;
    private boolean over; // it has played to its end: once is enough

    private final Runnable play = new Runnable() {
        public void run() {
            final Cards.Tile t = row == null ? null : row.chosen();
            if (t == null || big == null || !active || !t.isFocused()) return;
            final Item it = t.item();
            if (Item.MOVIE.equals(it.type) || Item.EPISODE.equals(it.type)) {
                long pos = prefs.position(it);
                start(t, it, pos > 0 ? pos : Item.MOVIE.equals(it.type) ? FILM_START_MS : EPISODE_START_MS);
                return;
            }
            if (!Item.SERIES.equals(it.type)) return;
            Async.run(new Async.Work<Item>() { // the episode you were on, or the first one
                public Item run() throws Exception {
                    for (Item h : prefs.history(false)) if (Item.EPISODE.equals(h.type) && it.id.equals(h.parentId)) return h;
                    Item probe = new Item(Item.EPISODE, "peek", it.name);
                    probe.parentId = it.id;
                    probe.parentName = it.name;
                    probe.parentIcon = it.icon;
                    probe.season = 1;
                    List<Item> eps = Episodes.following(api, probe);
                    return eps == null || eps.isEmpty() ? null : eps.get(0);
                }
            }, new Async.Done<Item>() {
                public void done(Item ep, Exception e) {
                    if (ep == null || row == null || row.chosen() != t || big == null || !active || !t.isFocused()) return;
                    long pos = prefs.position(ep);
                    start(t, ep, pos > 0 ? pos : EPISODE_START_MS);
                }
            });
        }
    };

    private void start(Cards.Tile t, Item what, long fromMs) {
        if (host != null || big.tile() != t) return;
        dropSpent();
        final BigCard b = big;
        final FrameLayout h = host = new FrameLayout(a);
        h.setAlpha(0.01f); // not quite 0: the video's surface is only made once it's drawn
        b.addVideo(h);
        preview.moveTo(h, null);
        preview.setOnReady(new Runnable() {
            public void run() {
                if (host != h) return;
                h.animate().alpha(1f).setStartDelay(250).setDuration(450).start();
                b.chips(true, prefs.homePreviews() == 1);
            }
        });
        preview.setOnOver(new Runnable() { // finished, or the stream dropped: back to the picture, still on this card
            public void run() {
                over = true;
                b.chips(false, false);
                if (host != h) return;
                h.animate().cancel();
                h.animate().alpha(0f).setStartDelay(0).setDuration(400).start();
            }
        });
        preview.play(what, fromMs);
    }

    /** No preview from here on: its picture goes at once, and the title's own is there underneath. */
    private void quiet() {
        Async.MAIN.removeCallbacks(play);
        if (host == null) return;
        preview.setOnReady(null);
        preview.setOnOver(null);
        preview.stop();
        host.animate().cancel();
        host.setAlpha(0f);
        spent = host; // taken out later: doing that lays the page out again, and you're moving
        host = null;
        for (BigCard b : cards) b.chips(false, false);
    }

    private void dropSpent() {
        if (spent != null && spent.getParent() instanceof ViewGroup) ((ViewGroup) spent.getParent()).removeView(spent);
        spent = null;
    }
}
