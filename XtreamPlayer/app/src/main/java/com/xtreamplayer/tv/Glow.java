package com.xtreamplayer.tv;

import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.ColorFilter;
import android.graphics.Paint;
import android.graphics.PixelFormat;
import android.graphics.drawable.Drawable;

/**
 * The background: two soft pools of light, the screen's colour at the top left and a neighbouring
 * one at the bottom right, over near-black (or near-white). Worked out on a tiny picture and
 * stretched, so fading from one colour to another costs a Fire TV Stick next to nothing.
 */
final class Glow extends Drawable {
    private static final int W = 64, H = 36;
    private static float[] first, second;
    private final int[] px = new int[W * H];
    private final Bitmap bm = Bitmap.createBitmap(W, H, Bitmap.Config.ARGB_8888);
    private final Paint paint = new Paint(Paint.FILTER_BITMAP_FLAG | Paint.DITHER_FLAG);

    Glow(int color) { setColor(color); }

    private static float[] pool(float cx, float cy, float rx, float ry) {
        float[] f = new float[W * H];
        for (int y = 0; y < H; y++) for (int x = 0; x < W; x++) {
            float dx = ((x + 0.5f) / W - cx) / rx, dy = ((y + 0.5f) / H - cy) / ry;
            float t = Math.max(0f, 1f - (float) Math.sqrt(dx * dx + dy * dy));
            f[y * W + x] = t * t * (3 - 2 * t); // no visible edge
        }
        return f;
    }

    /** The second pool's colour: further round the wheel, and quieter. */
    static int partner(int c) {
        float[] hsv = new float[3];
        Color.colorToHSV(c, hsv);
        hsv[0] = (hsv[0] + (hsv[0] < 80f ? 302f : 58f)) % 360f; // warm colours go towards rose, not green
        if (Ui.DARK) hsv[2] *= 0.86f; else hsv[1] *= 0.8f;
        return Color.HSVToColor(hsv);
    }

    void setColor(int color) {
        if (first == null) {
            first = pool(0.14f, 0.06f, 0.80f, 1.00f);
            second = pool(0.90f, 0.74f, 0.62f, 0.80f);
        }
        int two = partner(color), bg = Ui.BG;
        float br = Color.red(bg), bgG = Color.green(bg), bb = Color.blue(bg);
        float r1 = Color.red(color) - br, g1 = Color.green(color) - bgG, b1 = Color.blue(color) - bb;
        float r2 = Color.red(two) - br, g2 = Color.green(two) - bgG, b2 = Color.blue(two) - bb;
        for (int i = 0; i < px.length; i++) {
            float a = first[i], b = second[i] * (1f - 0.5f * a);
            int r = Math.max(0, Math.min(255, Math.round(br + r1 * a + r2 * b)));
            int g = Math.max(0, Math.min(255, Math.round(bgG + g1 * a + g2 * b)));
            int bl = Math.max(0, Math.min(255, Math.round(bb + b1 * a + b2 * b)));
            px[i] = 0xFF000000 | r << 16 | g << 8 | bl;
        }
        bm.setPixels(px, 0, W, 0, 0, W, H);
        invalidateSelf();
    }

    @Override public void draw(Canvas c) { c.drawBitmap(bm, null, getBounds(), paint); }
    @Override public void setAlpha(int a) { paint.setAlpha(a); }
    @Override public void setColorFilter(ColorFilter f) { paint.setColorFilter(f); }
    @Override public int getOpacity() { return PixelFormat.OPAQUE; }
}
