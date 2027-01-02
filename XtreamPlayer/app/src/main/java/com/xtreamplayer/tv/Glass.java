package com.xtreamplayer.tv;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.ColorFilter;
import android.graphics.LinearGradient;
import android.graphics.Outline;
import android.graphics.Paint;
import android.graphics.PixelFormat;
import android.graphics.Rect;
import android.graphics.RectF;
import android.graphics.Shader;
import android.graphics.drawable.Drawable;

/**
 * The app's one material: a pane of glass. A soft diagonal sheen, a bright edge where the light
 * catches the top, and see-through enough for the coloured background to come through. There's no
 * live blur (a Fire TV Stick can't blur a moving screen): the backgrounds behind it are smooth
 * glows already, and panes over video or artwork are tinted dark enough to read on.
 */
final class Glass extends Drawable {
    /** PANE: panels. TILE: the chosen one of several. FOCUS: where you are. SHEET: over video, and pop-ups. RIM: round artwork you're on. */
    enum Kind { PANE, TILE, FOCUS, SHEET, RIM }

    private final Kind kind;
    private final float radius, line;
    private final Paint base = new Paint(Paint.ANTI_ALIAS_FLAG), sheen = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.DITHER_FLAG),
            edge = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final RectF r = new RectF(), e = new RectF();
    private int alpha = 255;

    Glass(Context c, Kind kind, float radiusUnits) {
        this.kind = kind;
        radius = Ui.dp(c, radiusUnits);
        line = kind == Kind.RIM ? Ui.dp(c, 4) : Math.max(1f, Ui.unit(c) * 0.9f);
        edge.setStyle(Paint.Style.STROKE);
        edge.setStrokeWidth(line);
        base.setColor(kind == Kind.SHEET ? (Ui.DARK ? 0xE8171930 : 0xF2F4F4FA) : 0);
    }

    private static int[] sheen(Kind k) {
        if (Ui.DARK) switch (k) {
            case FOCUS: return new int[]{0xFAFFFFFF, 0xE6FFFFFF, 0xD9FFFFFF};
            case TILE: return new int[]{0x4DFFFFFF, 0x33FFFFFF, 0x3BFFFFFF};
            case SHEET: return new int[]{0x2EFFFFFF, 0x0DFFFFFF, 0x1AFFFFFF};
            default: return new int[]{0x30FFFFFF, 0x10FFFFFF, 0x1CFFFFFF};
        }
        switch (k) {
            case FOCUS: return new int[]{0xFF34343A, 0xFF1D1D1F, 0xFF26262A};
            case TILE: return new int[]{0xF2FFFFFF, 0xD9FFFFFF, 0xE6FFFFFF};
            case SHEET: return new int[]{0x80FFFFFF, 0x26FFFFFF, 0x40FFFFFF};
            default: return new int[]{0xB3FFFFFF, 0x66FFFFFF, 0x8CFFFFFF};
        }
    }

    private static int[] edge(Kind k) {
        if (k == Kind.RIM) return Ui.DARK ? new int[]{0xFFFFFFFF, 0xB3FFFFFF, 0xF2FFFFFF} : new int[]{0xFF1D1D1F, 0xCC1D1D1F, 0xFF1D1D1F};
        if (k == Kind.FOCUS) return Ui.DARK ? new int[]{0xFFFFFFFF, 0xE6FFFFFF, 0xCCFFFFFF} : new int[]{0x66FFFFFF, 0x1AFFFFFF, 0x26FFFFFF};
        return Ui.DARK ? new int[]{0x80FFFFFF, 0x26FFFFFF, 0x33FFFFFF} : new int[]{0xFFFFFFFF, 0x66FFFFFF, 0x26000000};
    }

    @Override
    protected void onBoundsChange(Rect b) {
        drawn = null;
        if (!r.isEmpty()) moving = android.os.SystemClock.uptimeMillis() + 150;
        r.set(b);
        e.set(r);
        e.inset(line / 2f, line / 2f);
        shaded = false;
    }

    private boolean shaded;

    /** Its colours, worked out only if it's drawn in layers (most are covered by a picture, or a picture themselves). */
    private void shade() {
        if (shaded) return;
        shaded = true;
        float w = r.width(), h = r.height();
        if (w <= 0 || h <= 0) return;
        float dx = 0.643f, dy = 0.766f, len = (w * dx + h * dy) / 2f, cx = r.centerX(), cy = r.centerY(); // 140 degrees, corner to corner
        float[] at = {0f, 0.45f, 1f};
        sheen.setShader(new LinearGradient(cx - dx * len, cy - dy * len, cx + dx * len, cy + dy * len, sheen(kind), at, Shader.TileMode.CLAMP));
        edge.setShader(new LinearGradient(cx, r.top, cx, r.bottom, edge(kind), at, Shader.TileMode.CLAMP));
    }

    /** Panes and buttons already drawn, by kind and size: from then on each is one picture, not two or three layers. */
    private static final android.util.LruCache<Long, android.graphics.Bitmap> DRAWN = new android.util.LruCache<Long, android.graphics.Bitmap>(10 * 1024) {
        @Override protected int sizeOf(Long k, android.graphics.Bitmap b) { return Math.max(1, b.getByteCount() / 1024); }
    };
    private static final int BIGGEST = 500_000; // pixels
    private final Paint whole = new Paint(Paint.FILTER_BITMAP_FLAG);
    private android.graphics.Bitmap drawn;
    private long moving; // until when its size is taken to be changing
    private boolean covered;

    /** Something it can't be seen through is on top of it. */
    void setCovered(boolean on) {
        if (covered == on) return;
        covered = on;
        invalidateSelf();
    }

    /** This one as a picture, or null: not while its size is changing, and not the highlights, which are drawn enlarged. */
    private android.graphics.Bitmap picture() {
        if (drawn != null) return drawn;
        int w = Math.round(r.width()), h = Math.round(r.height());
        if (kind == Kind.FOCUS || kind == Kind.RIM || w <= 0 || h <= 0 || w * h > BIGGEST) return null;
        Long k = (long) kind.ordinal() << 60 | (Ui.DARK ? 1L << 59 : 0) | (long) radius << 40 | (long) w << 20 | h;
        drawn = DRAWN.get(k);
        if (drawn == null && android.os.SystemClock.uptimeMillis() < moving) { // drawn in layers until it settles
            if (!waiting) {
                waiting = true;
                scheduleSelf(settled, moving + 50);
            }
            return null;
        }
        if (drawn == null) {
            drawn = android.graphics.Bitmap.createBitmap(w, h, android.graphics.Bitmap.Config.ARGB_8888);
            Canvas c = new Canvas(drawn);
            c.translate(-r.left, -r.top);
            int was = alpha;
            paintAlpha(255);
            layers(c);
            paintAlpha(was);
            DRAWN.put(k, drawn);
        }
        return drawn;
    }

    private boolean waiting;
    private final Runnable settled = new Runnable() { public void run() { waiting = false; invalidateSelf(); } };

    private void paintAlpha(int a) {
        sheen.setAlpha(a);
        edge.setAlpha(a);
        if (kind == Kind.SHEET) base.setAlpha((Ui.DARK ? 0xE8 : 0xF2) * a / 255);
    }

    @Override
    public void draw(Canvas c) {
        if (covered) return;
        android.graphics.Bitmap b = c.isHardwareAccelerated() ? picture() : null;
        if (b == null) { layers(c); return; }
        whole.setAlpha(alpha);
        c.drawBitmap(b, r.left, r.top, whole);
    }

    private void layers(Canvas c) {
        shade();
        float rad = Math.min(radius, Math.min(r.width(), r.height()) / 2f);
        if (kind != Kind.RIM) {
            if (kind == Kind.SHEET) c.drawRoundRect(r, rad, rad, base);
            c.drawRoundRect(r, rad, rad, sheen);
        }
        float er = Math.max(0, rad - line / 2f);
        c.drawRoundRect(e, er, er, edge);
    }

    /** Rounded clipping (artwork, the preview) follows the pane's shape; glass casts no shadow of its own. */
    @Override
    public void getOutline(Outline o) {
        Rect b = getBounds();
        if (b.isEmpty()) { o.setEmpty(); return; }
        o.setRoundRect(b, Math.min(radius, Math.min(b.width(), b.height()) / 2f));
        o.setAlpha(0f);
    }

    @Override
    public void setAlpha(int a) {
        if (a == alpha) return;
        alpha = a;
        paintAlpha(a);
        invalidateSelf();
    }

    @Override public int getAlpha() { return alpha; }
    @Override public void setColorFilter(ColorFilter f) { sheen.setColorFilter(f); edge.setColorFilter(f); whole.setColorFilter(f); }
    @Override public int getOpacity() { return PixelFormat.TRANSLUCENT; }
}
