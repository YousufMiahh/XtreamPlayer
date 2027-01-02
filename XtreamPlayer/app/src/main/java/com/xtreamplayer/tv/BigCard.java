package com.xtreamplayer.tv;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.RectF;
import android.graphics.Shader;
import android.text.TextPaint;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.widget.TextView;

/**
 * Home's big card, Netflix's way: a 16:9 picture with the title's logo over it and its details
 * underneath, standing over the first place of the row you're on. It never changes size or is laid
 * out again. Going along the row fades the next title in over the last one, while the row slides
 * past behind it. Everything in it is made once and drawn from what it's given.
 */
final class BigCard extends FrameLayout {
    /** As quick as Netflix's: most of it at once. */
    static final int FADE_MS = 110;
    /** Room for a line of facts and three of summary under the row. */
    static int detailsRoom(Context c) { return Ui.dp(c, 116); }

    static int height(Context c, Cards.Shape s) { return Ui.dp(c, s == Cards.Shape.HOME_POSTER ? 294 : 169); }

    /** 16:9 at the height of the row, unless the row's cards are that wide already. */
    static int width(Context c, Cards.Shape s) {
        int w = Ui.dp(c, s == Cards.Shape.HOME_POSTER ? 196 : 300), wide = Math.round(height(c, s) * 16f / 9f);
        return wide > w + 4 ? wide : w;
    }

    final Cards.Shape shape;
    final int w, h;
    /** The row it's over, and how far down the page it stands or is on its way to (see HomePeek). */
    Cards.SlotRow row;
    float goesTo = Float.NaN;
    private final Group art;
    private final Back[] back = new Back[2];
    private final Front[] front = new Front[2];
    private final Glass pane;
    private final TextView title, sub, summary;
    private final Facts facts;
    private final Group details;
    /** Which of each pair is the one showing. */
    private int on;
    private Cards.Tile tile;
    private Bitmap picture, logo;
    private long fadeEnds;

    BigCard(Context c, Cards.Shape shape) {
        super(c);
        this.shape = shape;
        w = width(c, shape);
        h = height(c, shape);
        setClipChildren(false);
        setClipToPadding(false);

        art = new Group(c);
        pane = new Glass(c, Glass.Kind.PANE, 14);
        art.setBackground(pane);
        art.setClipToOutline(true);
        art.setForeground(Ui.outline(c, 14));
        for (int i = 0; i < 2; i++) art.addView(back[i] = new Back(c), fill());
        for (int i = 0; i < 2; i++) art.addView(front[i] = new Front(c), fill());
        back[1].setAlpha(0f);
        front[1].setAlpha(0f);
        addView(art, new LayoutParams(w, h));

        // Each of a set size, so new words never lay the page out again
        title = Ui.oneLine(Ui.medium(c, "", 16, Ui.TEXT));
        title.setPadding(Ui.dp(c, 2), Ui.dp(c, 12), 0, 0);
        int y = h;
        y += line(title, y);
        sub = Ui.oneLine(Ui.text(c, "", 14, Ui.TEXT2));
        sub.setPadding(Ui.dp(c, 2), Ui.dp(c, 4), 0, 0);
        line(sub, y);

        details = new Group(c);
        details.setClipChildren(false);
        facts = new Facts(c);
        details.addView(facts, new LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, Ui.dp(c, 30)));
        summary = Ui.lines(Ui.text(c, "", 17, Ui.TEXT), 3);
        summary.setPadding(0, Ui.dp(c, 6), 0, 0);
        details.addView(summary, new LayoutParams(Ui.dp(c, 760), Ui.dp(c, 92)));
        addView(details, new LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, Ui.dp(c, 124)));
    }

    private static LayoutParams fill() { return new LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT); }

    /** Adds a line of text at this height, and says how tall it is. */
    private int line(TextView t, int y) {
        t.setText("Ag");
        t.measure(MeasureSpec.makeMeasureSpec(w, MeasureSpec.EXACTLY), MeasureSpec.makeMeasureSpec(0, MeasureSpec.UNSPECIFIED));
        LayoutParams lp = new LayoutParams(w, t.getMeasuredHeight());
        lp.topMargin = y;
        addView(t, lp);
        t.setText(""); // only now: words can't be changed once measured without a place to be
        return t.getMeasuredHeight();
    }

    /** Fades are drawn straight onto the screen: nothing in it lies over anything else that matters. */
    @Override public boolean hasOverlappingRendering() { return false; }

    private static final class Group extends FrameLayout {
        Group(Context c) { super(c); }
        @Override public boolean hasOverlappingRendering() { return false; }
    }

    // ------------------------------------------------------------ what it shows

    Cards.Tile tile() { return tile; }

    /** Part way through changing from one title to the next. */
    boolean fading() { return android.os.SystemClock.uptimeMillis() < fadeEnds; }

    /**
     * Shows this title: its wide picture, or its poster (or nothing but glass) until that's here.
     * @param ms how long to fade from what's there now; 0 for at once
     */
    void show(Cards.Tile t, Bitmap wide, Bitmap logo, int ms) {
        Bitmap pic = wide != null ? wide : t.picture();
        boolean same = t == tile;
        if (same && pic == picture && logo == this.logo) return;
        int next = 1 - on;
        boolean seen = back[on].bm != null || pic != null;
        back[next].set(pic);
        front[next].set(t, logo);
        pane.setCovered(pic != null);
        if (!same) {
            title.setText(t.name);
            sub.setText(t.sub == null ? "" : t.sub);
        }
        tile = t;
        picture = pic;
        this.logo = logo;
        final View in = back[next], out = back[on];
        final int was = on;
        on = next;
        in.animate().cancel();
        out.animate().cancel();
        front[next].animate().cancel();
        front[was].animate().cancel();
        if (!same) { title.animate().cancel(); sub.animate().cancel(); }
        if (ms <= 0 || !seen) {
            in.setAlpha(1f);
            out.setAlpha(0f);
            front[next].setAlpha(1f);
            front[was].setAlpha(0f);
            title.setAlpha(1f);
            sub.setAlpha(1f);
            fadeEnds = 0;
            return;
        }
        fadeEnds = android.os.SystemClock.uptimeMillis() + ms + 16;
        // The one on top fades in over the other, or out from over it: either way there's always a whole picture there
        if (next > was && pic != null) {
            out.setAlpha(1f);
            in.setAlpha(0f);
            in.animate().alpha(1f).setDuration(ms).setInterpolator(FADE).withEndAction(new Runnable() {
                public void run() { if (on == 1) back[0].setAlpha(0f); } // not drawn where it can't be seen
            }).start();
        } else {
            in.setAlpha(1f);
            out.setAlpha(1f);
            out.animate().alpha(0f).setDuration(ms).setInterpolator(FADE).withEndAction(null).start();
        }
        front[was].animate().alpha(0f).setDuration(ms).setInterpolator(FADE).start();
        front[next].setAlpha(0f);
        front[next].animate().alpha(1f).setDuration(ms).setInterpolator(FADE).start();
        if (same) return;
        title.setAlpha(0f);
        title.animate().alpha(1f).setDuration(ms).setInterpolator(FADE).start();
        sub.setAlpha(0f);
        sub.animate().alpha(1f).setDuration(ms).setInterpolator(FADE).start();
    }

    private static final android.view.animation.Interpolator FADE = new android.view.animation.DecelerateInterpolator();

    // ------------------------------------------------------------ the details under the row

    private Tmdb.Details told;
    private boolean toldFresh;

    /** How far under the top of the card the details go (the row's own height). */
    void detailsAt(int y) { details.setTranslationY(y); }

    /** Under the row, like Netflix: "Series · Thriller · 2026 · 2 Seasons (15)" and the summary. Null for none. */
    void describe(Tmdb.Details d, boolean series, int ms) {
        boolean fresh = tile != null && tile.fresh;
        if (d != null && d == told && toldFresh == fresh) return; // there already
        told = d;
        toldFresh = fresh;
        details.animate().cancel();
        if (d == null) { details.setAlpha(0f); return; }
        facts.set(d.line(series), d.cert, fresh); // New Episode: here instead of on the card, where the logo goes
        summary.setTranslationY(facts.tall());
        summary.setText(d.overview == null ? "" : d.overview);
        if (ms <= 0) { details.setAlpha(1f); return; }
        details.setAlpha(0f);
        details.animate().alpha(1f).setDuration(ms).setInterpolator(FADE).start();
    }

    /** The summary's own style, to get words ready with away from the screen thread. */
    TextPaint summaryPaint() { return new TextPaint(summary.getPaint()); }

    // ------------------------------------------------------------ the preview

    /** The video goes over the picture and under the logo. */
    void addVideo(View v) { art.addView(v, 2, fill()); }

    /** "● Preview" and, when it's muted, a crossed-out speaker, over the card while it plays. */
    private Group chips;
    private View mute;

    void chips(boolean show, boolean muted) {
        if (chips == null) {
            if (!show) return;
            makeChips(getContext());
        }
        chips.animate().cancel();
        if (!show) { chips.setAlpha(0f); return; }
        mute.setVisibility(muted ? VISIBLE : INVISIBLE);
        chips.animate().alpha(1f).setStartDelay(500).setDuration(300).start();
    }

    private void makeChips(Context c) {
        chips = new Group(c);
        int m = Ui.dp(c, 12);
        TextView t = Ui.medium(c, "", 12, Ui.W1);
        android.text.SpannableString s = new android.text.SpannableString("●  Preview");
        s.setSpan(new android.text.style.ForegroundColorSpan(0xFFFF4D5E), 0, 1, 0);
        t.setText(s);
        t.setTypeface(Ui.semibold());
        t.setPadding(Ui.dp(c, 11), Ui.dp(c, 5), Ui.dp(c, 11), Ui.dp(c, 5));
        t.setBackground(Ui.rounded(c, 0x80101224, 0, 20));
        LayoutParams tl = new LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.TOP | Gravity.START);
        tl.setMargins(m, m, 0, 0);
        chips.addView(t, tl);
        mute = new Icon(c, Icon.Kind.MUTE, Ui.W1);
        int p = Ui.dp(c, 7), size = Ui.dp(c, 32);
        mute.setPadding(p, p, p, p);
        mute.setBackground(Ui.rounded(c, 0x80101224, 0, 16));
        LayoutParams ml = new LayoutParams(size, size, Gravity.TOP | Gravity.END);
        ml.setMargins(0, m, m, 0);
        chips.addView(mute, ml);
        chips.setAlpha(0f);
        art.addView(chips, fill());
    }

    // ------------------------------------------------------------ its pieces

    /** A picture filling the card, cut off at the edges where it doesn't fit. */
    private static final class Back extends View {
        private Bitmap bm;
        private final android.graphics.Matrix fit = new android.graphics.Matrix();
        private final Paint paint = new Paint(Paint.FILTER_BITMAP_FLAG);

        Back(Context c) { super(c); }

        void set(Bitmap b) {
            bm = b;
            measureUp();
            invalidate();
        }

        private void measureUp() {
            if (bm == null || getWidth() == 0) return;
            float s = Math.max(getWidth() / (float) bm.getWidth(), getHeight() / (float) bm.getHeight());
            fit.setScale(s, s);
            fit.postTranslate((getWidth() - bm.getWidth() * s) / 2f, (getHeight() - bm.getHeight() * s) / 2f);
        }

        @Override protected void onSizeChanged(int w, int h, int ow, int oh) { measureUp(); }
        @Override protected void onDraw(Canvas c) { if (bm != null) c.drawBitmap(bm, fit, paint); }
        @Override public boolean hasOverlappingRendering() { return false; }
    }

    /** What goes over the picture: how far you've got, the tick, and the logo on a shadow. */
    private static final class Front extends View {
        private Bitmap logo;
        private float progress;
        private boolean watched;
        private final Paint paint = new Paint(Paint.FILTER_BITMAP_FLAG), shade = new Paint(Paint.DITHER_FLAG), line = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final RectF r = new RectF();

        Front(Context c) { super(c); }

        void set(Cards.Tile t, Bitmap logo) {
            this.logo = logo;
            progress = t.progress;
            watched = t.watched;
            invalidate();
        }

        @Override protected void onSizeChanged(int w, int h, int ow, int oh) {
            shade.setShader(new LinearGradient(0, h, 0, 0, 0xB3000000, 0x00000000, Shader.TileMode.CLAMP));
        }

        @Override protected void onDraw(Canvas c) {
            float w = getWidth(), h = getHeight();
            if (progress > 0) {
                float m = Ui.dp(getContext(), 12), tall = Ui.dp(getContext(), 5), rad = Ui.dp(getContext(), 3);
                r.set(m, h - m - tall, w - m, h - m);
                line.setColor(0x59FFFFFF);
                c.drawRoundRect(r, rad, rad, line);
                r.right = m + (w - 2 * m) * Math.max(0.02f, Math.min(1f, progress));
                line.setColor(0xFFFFFFFF);
                c.drawRoundRect(r, rad, rad, line);
            }
            if (watched) {
                Bitmap tick = tick(getContext());
                c.drawBitmap(tick, w - Ui.dp(getContext(), 10) - tick.getWidth(), Ui.dp(getContext(), 10), null);
            }
            if (logo == null) return;
            c.drawRect(0, 0, w, h, shade);
            float m = Ui.dp(getContext(), 14);
            float s = Math.min(1f, Math.min(w * 0.55f / logo.getWidth(), h * 0.38f / logo.getHeight())); // never bigger than it is
            r.set(m, h - m - logo.getHeight() * s, m + logo.getWidth() * s, h - m);
            c.drawBitmap(logo, null, r, paint);
        }

        @Override public boolean hasOverlappingRendering() { return false; }
    }

    /** The line of facts: words, the age rating and "New Episode", one after the other. */
    private static final class Facts extends View {
        private final TextPaint text;
        private final Paint.FontMetricsInt fm;
        private String line = "";
        private Bitmap rating, fresh;
        private float wide;

        Facts(Context c) {
            super(c);
            TextView like = Ui.medium(c, "", 17, Ui.TEXT);
            like.setTypeface(Ui.semibold());
            text = new TextPaint(like.getPaint());
            text.setColor(Ui.TEXT);
            fm = text.getFontMetricsInt();
        }

        void set(String line, String cert, boolean isNew) {
            this.line = line;
            wide = text.measureText(line);
            rating = cert == null ? null : rating(getContext(), cert);
            fresh = isNew ? newEpisode(getContext()) : null;
            invalidate();
        }

        /** As tall as the tallest thing in it. */
        int tall() {
            return Math.max(fm.descent - fm.ascent, Math.max(rating == null ? 0 : rating.getHeight(), fresh == null ? 0 : fresh.getHeight()));
        }

        @Override protected void onDraw(Canvas c) {
            int tall = tall();
            c.drawText(line, 0, (tall - (fm.descent - fm.ascent)) / 2 - fm.ascent, text);
            float x = wide;
            if (rating != null) {
                x += Ui.dp(getContext(), 12);
                c.drawBitmap(rating, Math.round(x), (tall - rating.getHeight()) / 2, null);
                x += rating.getWidth();
            }
            if (fresh != null) c.drawBitmap(fresh, Math.round(x + Ui.dp(getContext(), 14)), (tall - fresh.getHeight()) / 2, null);
        }

        @Override public boolean hasOverlappingRendering() { return false; }
    }

    // Small things drawn once, then kept as pictures
    private static final java.util.HashMap<String, Bitmap> SMALL = new java.util.HashMap<>();

    private static Bitmap rating(Context c, String cert) {
        Bitmap b = SMALL.get("rating " + cert);
        return b != null ? b : keep("rating " + cert, Cards.ratingBadge(c, cert), Ui.dp(c, 26));
    }

    private static Bitmap tick(Context c) {
        Bitmap b = SMALL.get("tick");
        return b != null ? b : keep("tick", Cards.watchedBadge(c), Ui.dp(c, 28));
    }

    private static Bitmap newEpisode(Context c) {
        Bitmap b = SMALL.get("new");
        return b != null ? b : keep("new", Cards.newBadge(c, 13), 0);
    }

    /** @param size its width and height, or 0 for as big as it likes */
    private static Bitmap keep(String name, View v, int size) {
        int spec = size == 0 ? MeasureSpec.makeMeasureSpec(0, MeasureSpec.UNSPECIFIED) : MeasureSpec.makeMeasureSpec(size, MeasureSpec.EXACTLY);
        v.measure(spec, spec);
        v.layout(0, 0, v.getMeasuredWidth(), v.getMeasuredHeight());
        Bitmap b = Bitmap.createBitmap(Math.max(1, v.getWidth()), Math.max(1, v.getHeight()), Bitmap.Config.ARGB_8888);
        v.draw(new Canvas(b));
        SMALL.put(name, b);
        return b;
    }
}
