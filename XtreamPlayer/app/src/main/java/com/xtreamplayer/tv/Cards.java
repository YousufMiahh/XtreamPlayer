package com.xtreamplayer.tv;

import android.content.Context;
import android.graphics.Color;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.widget.HorizontalScrollView;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;

import java.util.List;

/** Focusable cards and horizontal shelves for the home, search and detail screens. */
public final class Cards {
    private Cards() {}

    public enum Shape { POSTER, LANDSCAPE, CHANNEL, HOME_POSTER }

    /** Posters, including Home's bigger ones. */
    static boolean poster(Shape s) { return s == Shape.POSTER || s == Shape.HOME_POSTER; }

    public interface OnPick {
        void pick(Item item, View card);
    }

    public interface OnMenu {
        void menu(Item item, View card);
    }

    /** One card: rounded artwork + title (+ optional subtitle and progress). */
    public static LinearLayout card(Context c, Shape shape, String image, String title, String subtitle, float progress) {
        return card(c, shape, image, title, subtitle, progress, null);
    }

    /** @param what the channel, film or series, so a picture can be found if the provider's won't load */
    public static LinearLayout card(Context c, Shape shape, String image, String title, String subtitle, float progress, Item what) {
        int w, h;
        switch (shape) {
            case POSTER: w = Ui.dp(c, 160); h = Ui.dp(c, 240); break;
            case HOME_POSTER: w = Ui.dp(c, 196); h = Ui.dp(c, 294); break; // Home: big, like Netflix
            case CHANNEL: w = Ui.dp(c, 220); h = Ui.dp(c, 124); break;
            default: w = Ui.dp(c, 300); h = Ui.dp(c, 169); break;
        }
        final Tile card = new Tile(c);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setFocusable(true);
        card.setClipChildren(false);

        FrameLayout art = new FrameLayout(c);
        Glass pane = new Glass(c, Glass.Kind.PANE, 14);
        art.setBackground(pane);
        art.setClipToOutline(true);
        final Picture img = new Picture(c, shape == Shape.CHANNEL ? null : pane);
        if (shape == Shape.CHANNEL) {
            img.setScaleType(ImageView.ScaleType.FIT_CENTER);
            int p = Ui.dp(c, 22);
            img.setPadding(p, p, p, p);
        } else {
            img.setScaleType(ImageView.ScaleType.CENTER_CROP);
        }
        art.addView(img, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        TextView ph = null;
        if (image == null && !poster(shape)) {
            ph = Ui.title(c, initials(title), 30);
            ph.setTextColor(Ui.TEXT3);
            ph.setGravity(Gravity.CENTER);
            art.addView(ph, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        }
        if (progress > 0) {
            FrameLayout.LayoutParams bp = new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, Ui.dp(c, 5), Gravity.BOTTOM);
            int m = Ui.dp(c, 12);
            bp.setMargins(m, 0, m, m);
            art.addView(progressBar(c, progress), bp);
        }
        card.addView(art, new LinearLayout.LayoutParams(w, h));
        card.img = img;
        card.name = title;
        card.sub = subtitle;
        card.progress = progress;
        final FrameLayout artF = art;
        final String imageF = image;
        ImageLoader.load(img, image, what, poster(shape) ? 360 : 480, poster(shape) ? 540 : 270, ph);

        final TextView t = Ui.oneLine(Ui.medium(c, title, 16, Ui.TEXT2));
        t.setPadding(Ui.dp(c, 2), Ui.dp(c, 12), 0, 0);
        card.addView(t, new LinearLayout.LayoutParams(w, ViewGroup.LayoutParams.WRAP_CONTENT));
        final TextView s = subtitle == null || subtitle.isEmpty() ? null : Ui.oneLine(Ui.text(c, subtitle, 14, Ui.TEXT3));
        if (s != null) {
            s.setPadding(Ui.dp(c, 2), Ui.dp(c, 4), 0, 0);
            card.addView(s, new LinearLayout.LayoutParams(w, ViewGroup.LayoutParams.WRAP_CONTENT));
        }

        card.setOnFocusChangeListener(new View.OnFocusChangeListener() {
            public void onFocusChange(View v, boolean has) {
                if (has) Ambient.tint(v.getContext(), imageF);
                if (card.big) return; // Home: the big card is what shows where you are (see HomePeek)
                if (!(v.getContext() instanceof HomeActivity)) Ui.animateFocus(v, has, 1.08f);
                artF.setForeground(has ? Ui.outline(v.getContext(), 14) : null);
                t.setTextColor(has ? Ui.TEXT : Ui.TEXT2);
                if (s != null) s.setTextColor(has ? Ui.TEXT2 : Ui.TEXT3);
            }
        });
        return card;
    }

    /** A card, and what Home's big card needs to know to stand in for it. */
    static final class Tile extends LinearLayout {
        Picture img;
        String name, sub;
        float progress;
        boolean watched, fresh;
        /** On Home: the big card covers this one while you're on it. */
        boolean big;
        /** Told when the picture comes in (only the one you're on is listened to). */
        Runnable arrived;

        Tile(Context c) { super(c); }

        Item item() { return getTag() instanceof Item ? (Item) getTag() : null; }

        /** The artwork as it is now, or null if it hasn't come yet. */
        android.graphics.Bitmap picture() {
            android.graphics.drawable.Drawable d = img.getDrawable();
            return d instanceof android.graphics.drawable.BitmapDrawable ? ((android.graphics.drawable.BitmapDrawable) d).getBitmap() : null;
        }

        /** Fades are drawn straight onto the screen, not by way of a picture of the card first. */
        @Override public boolean hasOverlappingRendering() { return false; }
    }

    /** Artwork that fills its card: the glass behind it isn't drawn once it's in (it couldn't be seen). */
    static final class Picture extends ImageView {
        private final Glass behind;
        private boolean changing;
        Picture(Context c, Glass behind) { super(c); this.behind = behind; }
        /** Its place is always a set size, so a picture coming in needn't lay the whole screen out again. */
        @Override public void requestLayout() { if (!changing || getWidth() == 0) super.requestLayout(); }
        @Override public void setImageDrawable(android.graphics.drawable.Drawable d) {
            changing = true;
            super.setImageDrawable(d);
            changing = false;
            if (behind != null) behind.setCovered(d != null && d.getOpacity() == android.graphics.PixelFormat.OPAQUE);
            if (d != null && getParent() != null && getParent().getParent() instanceof Tile) {
                Tile t = (Tile) getParent().getParent();
                if (t.arrived != null) t.arrived.run();
            }
        }
    }

    /** Small "✓" in the corner of a card you've already watched. */
    public static TextView watchedBadge(Context c) {
        TextView b = Ui.medium(c, "✓", 15, 0xFF000000);
        b.setTypeface(Ui.semibold());
        b.setGravity(Gravity.CENTER);
        b.setBackground(Ui.rounded(c, 0xF2FFFFFF, 0, 14));
        return b;
    }

    /** "New Episode", for a series that has one you haven't started. */
    static TextView newBadge(Context c, float size) {
        TextView b = Ui.medium(c, "New Episode", size, Color.WHITE);
        b.setTypeface(Ui.semibold());
        b.setSingleLine(true);
        b.setPadding(Ui.dp(c, size * 0.75f), Ui.dp(c, size * 0.3f), Ui.dp(c, size * 0.75f), Ui.dp(c, size * 0.3f));
        b.setBackground(Ui.rounded(c, 0xF2E03A4E, 0, 8));
        b.setTag("new");
        return b;
    }

    /** On a poster: at the foot of it, like Netflix. On a wide card, where the progress line is there: in the corner. */
    static void markNew(LinearLayout card, boolean wide) {
        if (!(card.getChildAt(0) instanceof FrameLayout)) return;
        if (card instanceof Tile) ((Tile) card).fresh = true;
        Context c = card.getContext();
        FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT,
                wide ? Gravity.TOP | Gravity.START : Gravity.BOTTOM | Gravity.CENTER_HORIZONTAL);
        int m = Ui.dp(c, 12);
        lp.setMargins(wide ? m : 0, wide ? m : 0, 0, wide ? 0 : m);
        ((FrameLayout) card.getChildAt(0)).addView(newBadge(c, 13), lp);
    }

    static void markWatched(LinearLayout card) {
        if (!(card.getChildAt(0) instanceof FrameLayout)) return;
        if (card instanceof Tile) ((Tile) card).watched = true;
        Context c = card.getContext();
        FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(Ui.dp(c, 28), Ui.dp(c, 28), Gravity.TOP | Gravity.END);
        lp.topMargin = lp.rightMargin = Ui.dp(c, 10);
        ((FrameLayout) card.getChildAt(0)).addView(watchedBadge(c), lp);
    }

    public static View progressBar(Context c, float progress) {
        LinearLayout bar = new LinearLayout(c);
        bar.setOrientation(LinearLayout.HORIZONTAL);
        bar.setBackground(Ui.rounded(c, 0x59FFFFFF, 0, 3));
        bar.setClipToOutline(true);
        View fill = new View(c);
        fill.setBackground(Ui.rounded(c, Color.WHITE, 0, 3));
        float p = Math.max(0.02f, Math.min(1f, progress));
        bar.addView(fill, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, p));
        View rest = new View(c);
        bar.addView(rest, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 1f - p + 0.0001f));
        return bar;
    }

    /** The same line on a pane (over artwork it's always white; a light pane needs a dark one). */
    static View panelProgress(Context c, float progress) {
        LinearLayout bar = (LinearLayout) progressBar(c, progress);
        if (!Ui.DARK) {
            bar.setBackground(Ui.rounded(c, 0x26000000, 0, 3));
            bar.getChildAt(0).setBackground(Ui.rounded(c, 0xFF1D1D1F, 0, 3));
        }
        return bar;
    }

    /** A titled grid of cards that fills the width of the screen (search filtered to one type). */
    public static LinearLayout grid(final Context c, String title, final List<Item> items, final Shape shape,
                                    final Prefs prefs, final OnPick pick, final OnMenu menu) {
        return grid(c, title, items, shape, prefs, pick, menu, c.getResources().getDisplayMetrics().widthPixels - Ui.dp(c, 128));
    }

    /** @param usable the width the cards can use (Search keeps its keyboard on the left) */
    public static LinearLayout grid(final Context c, String title, final List<Item> items, final Shape shape,
                                    final Prefs prefs, final OnPick pick, final OnMenu menu, int usable) {
        LinearLayout box = new LinearLayout(c);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setClipChildren(false);
        box.setClipToPadding(false);
        TextView h = Ui.text(c, title, 22, Ui.TEXT);
        h.setTypeface(Ui.semibold());
        h.setPadding(Ui.dp(c, 64), Ui.dp(c, 18), 0, Ui.dp(c, 6));
        box.addView(h);
        int cardW = shape == Shape.HOME_POSTER ? Ui.dp(c, 196) : shape == Shape.POSTER ? Ui.dp(c, 160) : shape == Shape.CHANNEL ? Ui.dp(c, 220) : Ui.dp(c, 300);
        int cols = Math.max(1, (usable + Ui.dp(c, 32)) / (cardW + Ui.dp(c, 32)));
        box.setTag(cols);
        fillGrid(box, items, shape, prefs, pick, menu);
        return box;
    }

    /** Adds these cards to the end of a grid (whole rows at a time, except the last lot). */
    static void fillGrid(LinearLayout box, List<Item> items, Shape shape, Prefs prefs, OnPick pick, OnMenu menu) {
        Context c = box.getContext();
        int cols = (Integer) box.getTag(), gap = Ui.dp(c, 32);
        LinearLayout row = null;
        for (int i = 0; i < items.size(); i++) {
            if (i % cols == 0) {
                row = new LinearLayout(c);
                row.setOrientation(LinearLayout.HORIZONTAL);
                row.setClipChildren(false);
                row.setClipToPadding(false);
                row.setPadding(Ui.dp(c, 64), Ui.dp(c, 16), Ui.dp(c, 64), Ui.dp(c, 4));
                box.addView(row);
            }
            final Item it = items.get(i);
            LinearLayout card = card(c, shape, it.icon, it.name, null, 0, it);
            if (prefs != null && prefs.isWatched(it)) markWatched(card);
            if (prefs != null && NewEpisodes.has(prefs, it)) markNew(card, shape == Shape.LANDSCAPE);
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            lp.rightMargin = gap;
            row.addView(card, lp);
            wire(card, it, pick, menu);
        }
    }

    private static void wire(View card, final Item it, final OnPick pick, final OnMenu menu) {
        card.setOnClickListener(new View.OnClickListener() {
            public void onClick(View v) { pick.pick(it, v); }
        });
        if (menu == null) return;
        card.setOnLongClickListener(new View.OnLongClickListener() {
            public boolean onLongClick(View v) {
                menu.menu(it, v);
                return true;
            }
        });
        card.setOnKeyListener(new View.OnKeyListener() {
            public boolean onKey(View v, int code, KeyEvent e) {
                if (code == KeyEvent.KEYCODE_MENU && e.getAction() == KeyEvent.ACTION_DOWN) {
                    menu.menu(it, v);
                    return true;
                }
                return false;
            }
        });
    }

    /** A titled horizontal shelf of cards. */
    public static LinearLayout shelf(final Context c, String title, final List<Item> items, final Shape shape,
                                     final Prefs prefs, final OnPick pick, final OnMenu menu) {
        LinearLayout box = new LinearLayout(c);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setClipChildren(false);
        box.setClipToPadding(false);
        TextView h = Ui.text(c, title, 22, Ui.TEXT);
        h.setTypeface(Ui.semibold());
        h.setPadding(Ui.dp(c, 64), Ui.dp(c, 18), 0, Ui.dp(c, 6));
        box.addView(h);

        if (c instanceof HomeActivity) { // it slides as one piece (see SlotRow), so there's nothing to scroll
            SlotRow row = new SlotRow(c);
            row.setPadding(Ui.dp(c, 64), Ui.dp(c, 22), 0, Ui.dp(c, 22));
            row.hold(items, shape, prefs, pick, menu);
            box.addView(new Stage(c, row));
            return box;
        }
        HorizontalScrollView sv = new HorizontalScrollView(c);
        sv.setHorizontalScrollBarEnabled(false);
        sv.setClipChildren(false);
        sv.setClipToPadding(false);
        sv.setFillViewport(false);
        LinearLayout row = new LinearLayout(c);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setClipChildren(false);
        row.setClipToPadding(false);
        int vp = Ui.dp(c, 22), end = Ui.dp(c, 64);
        row.setPadding(Ui.dp(c, 64), vp, end, vp);
        fillShelf(row, items, shape, prefs, pick, menu);
        sv.addView(row);
        box.addView(sv);
        return box;
    }

    /** Adds these cards to the end of a shelf's row. */
    static void fillShelf(LinearLayout row, List<Item> items, Shape shape, final Prefs prefs, final OnPick pick, final OnMenu menu) {
        Context c = row.getContext();
        boolean home = c instanceof HomeActivity;
        for (final Item it : items) {
            String sub = null;
            String img = it.icon;
            float progress = 0;
            if (shape == Shape.LANDSCAPE) {
                long pos = prefs.position(it), dur = prefs.duration(it);
                if (dur > 0) progress = pos / (float) dur;
                if (Item.EPISODE.equals(it.type)) {
                    String left = pos > 0 && dur > 0 ? SeriesActivity.fmt(Math.max(0, dur - pos)) + " left"
                            : prefs.isUpNext(it) ? NewEpisodes.is(prefs, it) ? "New episode" : "Next episode" : null;
                    sub = XtreamApi.joinNonEmpty(it.parentName, left);
                    if (img == null) img = it.parentIcon;
                } else {
                    sub = dur > 0 ? SeriesActivity.fmt(Math.max(0, dur - pos)) + " left" : null;
                }
            }
            LinearLayout card = card(c, shape, img, it.name, sub, progress, it);
            card.setTag(it); // Home's previews know what it is
            if (prefs != null && prefs.isWatched(it)) markWatched(card);
            if (prefs != null && NewEpisodes.has(prefs, it)) markNew(card, shape == Shape.LANDSCAPE);
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            lp.rightMargin = Ui.dp(c, home ? 18 : 32);
            row.addView(card, lp);
            wire(card, it, pick, menu);
        }
    }

    /** Holds a row on Home: as wide as the screen, with the row itself as wide as it likes. */
    private static final class Stage extends FrameLayout {
        Stage(Context c, SlotRow row) {
            super(c);
            setClipChildren(false);
            setClipToPadding(false);
            addView(row, new LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        }

        @Override protected void measureChildWithMargins(View child, int w, int usedW, int h, int usedH) {
            child.measure(MeasureSpec.makeMeasureSpec(0, MeasureSpec.UNSPECIFIED), MeasureSpec.makeMeasureSpec(0, MeasureSpec.UNSPECIFIED));
        }
    }

    /**
     * A row on Home, Netflix's way. The card you're on is always in the first place, where the big
     * card (see BigCard) covers it: it's hidden, and the ones after it stand further along to make
     * room. Moving along slides the whole row by one place, as one piece; only the card you've left
     * and the one you're on change, both out of sight under the big card. Nothing is laid out again.
     * Its cards are only made as they're needed: a screenful to start with, then a few ahead of
     * wherever you are along it.
     */
    static final class SlotRow extends LinearLayout {
        /** Quick at once, then easing off. */
        static final android.view.animation.Interpolator SLIDE = new android.view.animation.DecelerateInterpolator(2f);
        static final int SLIDE_MS = 260, OUT_MS = 50, IN_MS = 90;
        /**
         * While a key is held: an even pace for the first third (until the next press comes), then
         * slowing down, so the row runs along at one speed and glides to a stop.
         */
        private static final android.view.animation.Interpolator RUN = new android.view.animation.Interpolator() {
            public float getInterpolation(float t) {
                if (t < 1f / 3f) return t * 1.5f;
                float left = (1f - t) * 1.5f;
                return 1f - 0.5f * left * left;
            }
        };

        private java.util.List<Item> items = java.util.Collections.emptyList();
        private int made, screenful;
        private Shape shape;
        private Prefs prefs;
        private OnPick pick;
        private OnMenu menu;

        /** The one in the first place, one place's width, and how much wider the big card is than a poster. */
        private int at, pitch, extra;
        /** The cards here have the big card over them (films and series, with previews on). */
        boolean big;
        /** How far the cards after the chosen one have made room: 0 not at all, 1 as far as they go. */
        private float open;
        private boolean covered;
        private android.animation.ValueAnimator opening;
        /** How far down the page its shelf has moved, or is on its way to, for the details of the row above. */
        int shift;

        SlotRow(Context c) {
            super(c);
            setOrientation(HORIZONTAL);
            setBaselineAligned(false);
            setClipChildren(false);
            setClipToPadding(false);
        }

        void hold(List<Item> all, Shape shape, Prefs prefs, OnPick pick, OnMenu menu) {
            items = new java.util.ArrayList<>(all);
            this.shape = shape; this.prefs = prefs; this.pick = pick; this.menu = menu;
            Context c = getContext();
            int w = shape == Shape.HOME_POSTER ? 196 : shape == Shape.CHANNEL ? 220 : 300, h = shape == Shape.HOME_POSTER ? 294 : shape == Shape.CHANNEL ? 124 : 169;
            screenful = c.getResources().getDisplayMetrics().widthPixels / Ui.dp(c, w + 18) + 2;
            setMinimumHeight(Ui.dp(c, h + (shape == Shape.LANDSCAPE ? 54 : 32)) + getPaddingTop() + getPaddingBottom()); // about what it will be
            pitch = Ui.dp(c, w) + Ui.dp(c, 18);
            big = shape != Shape.CHANNEL && prefs.homePreviews() != 0;
            extra = big ? BigCard.width(c, shape) - Ui.dp(c, w) : 0;
        }

        Shape shape() { return shape; }

        /** The first screenful is there. */
        boolean started() { return made >= Math.min(screenful, items.size()); }

        void start() { upTo(screenful); }

        void more(int n) { upTo(made + n); }

        void upTo(int n) {
            n = Math.min(n, items.size());
            if (n <= made) return;
            List<Item> next = items.subList(made, n);
            int from = made;
            made = n;
            fillShelf(this, next, shape, prefs, pick, menu);
            for (int i = from; i < getChildCount(); i++) {
                ((Tile) getChildAt(i)).big = big;
                if (i > at) getChildAt(i).setTranslationX(extra * open);
            }
        }

        private final Runnable ahead = new Runnable() {
            public void run() {
                int want = Math.min(items.size(), at + 1 + screenful);
                if (made >= want) return;
                more(1);
                postDelayed(this, Async.busy() ? 32 : 16);
            }
        };

        Tile chosen() { return tile(at); }

        Tile tile(int i) { return i >= 0 && i < getChildCount() ? (Tile) getChildAt(i) : null; }

        /** What's at this place, made or not. */
        Item item(int i) { return i >= 0 && i < items.size() ? items.get(i) : null; }

        int at() { return at; }

        // ------------------------------------------------------------ moving

        /**
         * This one comes to the first place.
         * @param every while a key is held: how long between presses; otherwise 0
         */
        void slide(int to, boolean now, long every) {
            int was = at;
            at = to;
            // The cards between the two change sides. They're under the big card, or still going under it.
            if (extra > 0) for (int i = Math.min(was, to); i <= Math.max(was, to); i++) if (i != to) getChildAt(i).setTranslationX(i > to ? extra * open : 0);
            if (covered && was != to) {
                cover(getChildAt(was), false, now);
                cover(getChildAt(to), true, now);
            }
            animate().cancel();
            float x = -pitch * (float) to;
            if (now) { setTranslationX(x); return; }
            if (x == getTranslationX()) return;
            animate().translationX(x).setDuration(every > 0 ? 3 * every : SLIDE_MS).setInterpolator(every > 0 ? RUN : SLIDE).start();
        }

        /** Under the big card (gone almost at once), or an ordinary poster again. */
        private void cover(View card, boolean on, boolean now) {
            card.animate().cancel();
            if (now) card.setAlpha(on ? 0f : 1f);
            else card.animate().alpha(on ? 0f : 1f).setStartDelay(on ? 0 : 40).setDuration(on ? OUT_MS : IN_MS).start();
        }

        /** The big card is over the chosen one: hide it. Or it's about to go: show it again. */
        void covered(boolean on) {
            if (covered == on) return;
            covered = on;
            View card = getChildAt(at);
            if (card != null) cover(card, on, true);
        }

        /** Makes room for the big card, or closes up again. */
        void open(boolean on, boolean now) {
            float to = on ? 1f : 0f;
            if (opening != null) opening.cancel();
            opening = null;
            if (open == to) return;
            if (now || extra == 0) { spread(to, true); return; }
            opening = android.animation.ValueAnimator.ofFloat(open, to);
            opening.setDuration(SLIDE_MS);
            opening.setInterpolator(SLIDE);
            opening.addUpdateListener(new android.animation.ValueAnimator.AnimatorUpdateListener() {
                public void onAnimationUpdate(android.animation.ValueAnimator v) { spread((Float) v.getAnimatedValue(), v.getAnimatedFraction() >= 1f); }
            });
            opening.start();
        }

        /** @param all the ones off the side of the screen too, not only those you can see */
        private void spread(float f, boolean all) {
            open = f;
            int end = all ? getChildCount() : Math.min(getChildCount(), at + 1 + screenful);
            for (int i = at + 1; i < end; i++) getChildAt(i).setTranslationX(extra * f);
        }

        // ------------------------------------------------------------ the remote

        @Override public void requestChildFocus(View child, View focused) {
            super.requestChildFocus(child, focused);
            int i = indexOfChild(child);
            if (made < i + 3) upTo(i + 3); // never at the end of what's there, however quickly you move
            removeCallbacks(ahead);
            postDelayed(ahead, 16);
        }

        /**
         * Left and right: the next card. Up and down: the next row, on the card in its first place,
         * whatever the widths of the cards. (Android's own way is to measure up every card on the page.)
         */
        @Override public View focusSearch(View from, int direction) {
            int i = indexOfChild(from);
            if (direction == View.FOCUS_LEFT || direction == View.FOCUS_RIGHT) {
                View next = getChildAt(direction == View.FOCUS_LEFT ? i - 1 : i + 1);
                return next != null ? next : from;
            }
            if (direction == View.FOCUS_DOWN || direction == View.FOCUS_UP) {
                SlotRow row = beside(this, direction == View.FOCUS_DOWN ? 1 : -1);
                if (row != null) return row.chosen();
                if (direction == View.FOCUS_DOWN) return from;
            }
            return super.focusSearch(from, direction);
        }

        /** From outside (the top bar), only the one in the first place can be gone to. */
        @Override public void addFocusables(java.util.ArrayList<View> views, int direction, int mode) {
            if (hasFocus() || direction == View.FOCUS_FORWARD || direction == View.FOCUS_BACKWARD) super.addFocusables(views, direction, mode);
            else if (chosen() != null && (direction == View.FOCUS_UP || direction == View.FOCUS_DOWN)) chosen().addFocusables(views, direction, mode);
        }
    }

    /** The row on Home above (-1) or below (1) this one, or null. */
    static SlotRow beside(SlotRow row, int step) {
        View shelf = shelfOf(row);
        if (shelf == null || !(shelf.getParent() instanceof ViewGroup)) return null;
        ViewGroup group = (ViewGroup) shelf.getParent();
        SlotRow r = next(group, group.indexOfChild(shelf) + step, step);
        if (r != null || !(group.getParent() instanceof ViewGroup)) return r;
        ViewGroup page = (ViewGroup) group.getParent(); // your own rows are one group, the rest another
        for (int i = page.indexOfChild(group) + step; i >= 0 && i < page.getChildCount(); i += step) {
            if (!(page.getChildAt(i) instanceof ViewGroup)) continue;
            ViewGroup g = (ViewGroup) page.getChildAt(i);
            r = next(g, step > 0 ? 0 : g.getChildCount() - 1, step);
            if (r != null) return r;
        }
        return null;
    }

    private static SlotRow next(ViewGroup group, int from, int step) {
        for (int i = from; i >= 0 && i < group.getChildCount(); i += step) {
            SlotRow r = rowOf(group.getChildAt(i));
            if (r != null && r.getChildCount() == 0) r.start(); // not got to yet
            if (r != null && r.getChildCount() > 0) return r;
        }
        return null;
    }

    /** The row of cards in one of Home's shelves. */
    static SlotRow rowOf(View shelf) {
        View stage = shelf instanceof ViewGroup ? ((ViewGroup) shelf).getChildAt(1) : null;
        return stage instanceof Stage ? (SlotRow) ((ViewGroup) stage).getChildAt(0) : null;
    }

    /** The shelf a row is in. */
    static View shelfOf(SlotRow row) {
        return row.getParent() instanceof Stage && row.getParent().getParent() instanceof View ? (View) row.getParent().getParent() : null;
    }

    /** Makes sure a row's cards are there as far as this one (if it's in the row), and at least this many. */
    static void fillTo(View row, String key, int atLeast) {
        if (!(row instanceof SlotRow)) return;
        SlotRow r = (SlotRow) row;
        for (int i = 0; key != null && i < r.items.size(); i++) if (r.items.get(i).key().equals(key)) { atLeast = Math.max(atLeast, i + 1); break; }
        r.upTo(Math.max(atLeast, r.screenful));
    }

    /** The UK age rating as a round badge in the BBFC's colours ("15" pink, "18" red…). */
    static TextView ratingBadge(Context c, String cert) {
        TextView t = Ui.title(c, cert, cert.length() > 2 ? 11 : 13);
        t.setGravity(Gravity.CENTER);
        int bg, fg = Color.WHITE;
        switch (cert.toUpperCase(java.util.Locale.UK)) {
            case "U": bg = 0xFF00A651; break;
            case "PG": bg = 0xFFFDB913; fg = 0xFF111111; break;
            case "12": case "12A": bg = 0xFFF7941D; break;
            case "15": bg = 0xFFE7378F; break;
            case "18": case "R18": bg = 0xFFE21D2B; break;
            default: bg = 0xFF555560; break;
        }
        t.setTextColor(fg);
        android.graphics.drawable.GradientDrawable d = new android.graphics.drawable.GradientDrawable();
        d.setShape(android.graphics.drawable.GradientDrawable.OVAL);
        d.setColor(bg);
        t.setBackground(d);
        return t;
    }

    /**
     * Shelf title followed by a small hint with the remote's Menu (three lines) button drawn in,
     * e.g. "Continue Watching    ☰ to remove from list".
     */
    public static CharSequence titleWithMenuHint(Context c, String title, String hint) {
        if (!Ui.hasMenuKey()) { // no ☰ on this remote: "Hold OK to remove from list"
            android.text.SpannableStringBuilder b = new android.text.SpannableStringBuilder(title).append("      ");
            int start = b.length();
            b.append("Hold OK ").append(hint);
            b.setSpan(new android.text.style.RelativeSizeSpan(15f / 22f), start, b.length(), 0);
            b.setSpan(new android.text.style.ForegroundColorSpan(Ui.TEXT3), start, b.length(), 0);
            b.setSpan(new android.text.style.TypefaceSpan("sans-serif"), start, b.length(), 0);
            return b;
        }
        String gap = "      ";
        android.text.SpannableStringBuilder b = new android.text.SpannableStringBuilder(title).append(gap);
        int start = b.length();
        b.append("\u2630").append("  ").append(hint);
        int end = b.length();
        float scale = 15f / 22f;
        b.setSpan(new android.text.style.RelativeSizeSpan(scale), start, end, 0);
        b.setSpan(new android.text.style.ForegroundColorSpan(Ui.TEXT3), start, end, 0);
        b.setSpan(new android.text.style.TypefaceSpan("sans-serif"), start, end, 0);
        int gw = Math.round(Ui.sp(c, 14)), gh = Math.round(Ui.sp(c, 11)); // about the height of the hint's capitals
        android.graphics.drawable.Drawable d = new MenuGlyph(Ui.TEXT3);
        d.setBounds(0, 0, gw, gh);
        b.setSpan(new android.text.style.ImageSpan(d, android.text.style.DynamicDrawableSpan.ALIGN_BASELINE),
                start, start + 1, 0);
        return b;
    }

    /** The remote's Menu button: three short rounded lines. */
    static final class MenuGlyph extends android.graphics.drawable.Drawable {
        private final android.graphics.Paint paint = new android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG);
        MenuGlyph(int color) { paint.setColor(color); }
        @Override public void draw(android.graphics.Canvas cv) {
            android.graphics.Rect r = getBounds();
            float w = r.width(), h = r.height(), t = Math.max(2f, h * 0.14f), rad = t / 2f;
            for (int i = 0; i < 3; i++) {
                float y = r.top + t / 2f + (h - t) * 0.5f * i - t / 2f;
                cv.drawRoundRect(new android.graphics.RectF(r.left, y, r.left + w, y + t), rad, rad, paint);
            }
        }
        @Override public void setAlpha(int a) { paint.setAlpha(a); }
        @Override public void setColorFilter(android.graphics.ColorFilter f) { paint.setColorFilter(f); }
        @Override public int getOpacity() { return android.graphics.PixelFormat.TRANSLUCENT; }
    }

    static String initials(String s) {
        if (s == null) return "";
        s = s.replaceAll("[^\\p{L}\\p{N} ]", " ").trim();
        if (s.isEmpty()) return "";
        String[] w = s.split("\\s+");
        String r = w[0].substring(0, 1);
        if (w.length > 1) r += w[1].substring(0, 1);
        return r.toUpperCase(java.util.Locale.UK);
    }
}
