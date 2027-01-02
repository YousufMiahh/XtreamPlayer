package com.xtreamplayer.tv;

import android.content.Context;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.StateListDrawable;
import android.text.TextUtils;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.animation.DecelerateInterpolator;
import android.widget.Button;
import android.widget.EditText;
import android.widget.TextView;

/**
 * Design tokens and helpers — panes of glass (see Glass) over softly glowing
 * backgrounds (see Glow), white glass for where you are, gentle lift on focus.
 */
public final class Ui {
    private Ui() {}

    // Colours — set by applyTheme(); dark is the default.
    public static boolean DARK = true;
    public static int BG, BG_TOP, SURFACE, SURFACE_HI, SURFACE_LO, SHEET, TEXT, TEXT2, TEXT3, FOCUS_BG, ON_FOCUS, ON_FOCUS2;
    public static final int ACCENT = 0xFF0A84FF;        // system blue
    public static final int RED = 0xFFFF453A;
    // Always-light text for overlays drawn over video.
    public static final int W1 = 0xFFFFFFFF, W2 = 0x99EBEBF5, W3 = 0x66EBEBF5;

    // Legacy aliases
    public static int MUTED, PANEL, CARD;

    static { applyTheme(true); }

    public static void applyTheme(boolean dark) {
        DARK = dark;
        if (dark) {
            BG = 0xFF0A0B12; BG_TOP = 0xFF1C2040;
            SURFACE = 0x1AFFFFFF; SURFACE_HI = 0x2EFFFFFF; SURFACE_LO = 0x12FFFFFF;
            SHEET = 0xF21C1C22;
            TEXT = 0xFFFFFFFF; TEXT2 = 0x99EBEBF5; TEXT3 = 0x4DEBEBF5;
            FOCUS_BG = 0xFFFFFFFF; ON_FOCUS = 0xFF0B0B0F; ON_FOCUS2 = 0xB30B0B0F;
        } else {
            BG = 0xFFF2F2F7; BG_TOP = 0xFFFFFFFF;
            SURFACE = 0x12000000; SURFACE_HI = 0x21000000; SURFACE_LO = 0x0A000000;
            SHEET = 0xF5F7F7FA;
            TEXT = 0xFF000000; TEXT2 = 0x993C3C43; TEXT3 = 0x5C3C3C43;
            FOCUS_BG = 0xFF1D1D1F; ON_FOCUS = 0xFFFFFFFF; ON_FOCUS2 = 0xB3FFFFFF;
        }
        MUTED = TEXT2; PANEL = SURFACE; CARD = SURFACE;
    }

    private static Boolean menuKey;

    /**
     * Is this a Fire TV? Its remotes always have a Menu (☰) button. Google TV / Android TV remotes
     * usually don't (and the system's "has a menu key" check can't be trusted there), so on those
     * holding OK does the job instead and the hints say so. Goes by the device, not the remote.
     */
    public static boolean hasMenuKey() {
        if (menuKey == null) {
            String m = android.os.Build.MANUFACTURER, model = android.os.Build.MODEL;
            menuKey = (m != null && m.equalsIgnoreCase("Amazon")) || (model != null && model.startsWith("AFT"));
        }
        return menuKey;
    }

    private static Typeface regular, medium, semibold, bold;

    public static void init(Context c) {
        applyTheme(new Prefs(c).darkTheme());
        Repo.init(c);
        if (regular != null) return;
        try {
            regular = Typeface.createFromAsset(c.getAssets(), "fonts/Inter-Regular.ttf");
            medium = Typeface.createFromAsset(c.getAssets(), "fonts/Inter-Medium.ttf");
            semibold = Typeface.createFromAsset(c.getAssets(), "fonts/Inter-SemiBold.ttf");
            bold = Typeface.createFromAsset(c.getAssets(), "fonts/Inter-Bold.ttf");
        } catch (Exception e) {
            regular = Typeface.DEFAULT;
            medium = Typeface.create("sans-serif-medium", Typeface.NORMAL);
            semibold = medium;
            bold = Typeface.DEFAULT_BOLD;
        }
    }

    public static Typeface regular() { return regular == null ? Typeface.DEFAULT : regular; }
    public static Typeface medium() { return medium == null ? Typeface.DEFAULT : medium; }
    public static Typeface semibold() { return semibold == null ? Typeface.DEFAULT_BOLD : semibold; }
    public static Typeface bold() { return bold == null ? Typeface.DEFAULT_BOLD : bold; }

    private static float unit = -1;

    /**
     * Layout unit in pixels. Sizes in this app are designed for a 1920×1080 screen at 1.4 px per unit
     * and scale to whatever the TV really reports (Fire TV lays out at 960×540 "dp", which made
     * everything twice the intended size before).
     */
    public static float unit(Context c) {
        if (unit < 0) {
            android.util.DisplayMetrics m = c.getResources().getDisplayMetrics();
            float w = Math.max(m.widthPixels, m.heightPixels), h = Math.min(m.widthPixels, m.heightPixels);
            unit = Math.min(w / 1920f, h / 1080f) * 1.4f;
        }
        return unit;
    }

    public static int dp(Context c, float v) {
        int px = Math.round(v * unit(c));
        return px == 0 && v > 0 ? 1 : px;
    }

    /** Text size in pixels for a design size. */
    public static float sp(Context c, float v) {
        return v * unit(c);
    }

    public static GradientDrawable rounded(Context c, int fill, int stroke, float radiusDp) {
        GradientDrawable g = new GradientDrawable();
        g.setColor(fill);
        g.setCornerRadius(dp(c, radiusDp));
        if (stroke != 0) g.setStroke(dp(c, 2), stroke);
        return g;
    }

    /** A pane of glass: panels, cards' frames, buttons. */
    static Drawable glass(Context c, float radiusDp) { return new Glass(c, Glass.Kind.PANE, radiusDp); }

    /** Brighter glass: the chosen tab, chip or row while you're somewhere else. */
    static Drawable tile(Context c, float radiusDp) { return new Glass(c, Glass.Kind.TILE, radiusDp); }

    /** White glass: where you are. */
    static Drawable focusGlass(Context c, float radiusDp) { return new Glass(c, Glass.Kind.FOCUS, radiusDp); }

    /** Dark glass over video and for pop-ups. */
    static Drawable sheet(Context c, float radiusDp) { return new Glass(c, Glass.Kind.SHEET, radiusDp); }

    /** Focus ring drawn over artwork. */
    public static Drawable outline(Context c, float radiusDp) {
        return new Glass(c, Glass.Kind.RIM, radiusDp);
    }

    /** `normal` (or nothing), turning to white glass when focused. */
    static Drawable pill(Context c, Drawable normal, float radiusDp) {
        StateListDrawable s = new StateListDrawable();
        s.addState(new int[]{android.R.attr.state_focused}, focusGlass(c, radiusDp));
        s.addState(new int[]{android.R.attr.state_pressed}, focusGlass(c, radiusDp));
        s.addState(new int[]{}, normal == null ? new ColorDrawable(Color.TRANSPARENT) : normal);
        return s;
    }

    public static Drawable screenBackground() {
        return new GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM, new int[]{BG_TOP, BG, BG});
    }

    /** Dark gradient for overlays on top of video (always dark). */
    public static Drawable scrimBottom() {
        return new GradientDrawable(GradientDrawable.Orientation.BOTTOM_TOP, new int[]{0xF0000000, 0x99000000, 0x00000000});
    }

    /** Page-coloured gradients for backdrops behind text on detail pages. */
    public static Drawable pageScrimBottom() {
        int c = BG & 0x00FFFFFF;
        return new GradientDrawable(GradientDrawable.Orientation.BOTTOM_TOP, new int[]{0xF5000000 | c, 0x99000000 | c, c});
    }

    public static Drawable scrimLeft() {
        int c = BG & 0x00FFFFFF;
        return new GradientDrawable(GradientDrawable.Orientation.LEFT_RIGHT, new int[]{0xFA000000 | c, 0xCC000000 | c, c});
    }

    /** White when focused (tvOS style), translucent otherwise. */
    public static Drawable pill(Context c, int normalFill, float radiusDp) {
        return pill(c, normalFill == 0 ? null : rounded(c, normalFill, 0, radiusDp), radiusDp);
    }

    /** Text colour that flips to dark when the view is focused. */
    public static android.content.res.ColorStateList focusText(int normal) {
        return new android.content.res.ColorStateList(
                new int[][]{{android.R.attr.state_focused}, {android.R.attr.state_pressed}, {}},
                new int[]{ON_FOCUS, ON_FOCUS, normal});
    }

    public static TextView text(Context c, String s, float sp, int color) {
        if (regular == null) init(c); // each screen has done this already: not again for every word on it
        TextView t = new TextView(c);
        t.setText(s);
        t.setTextSize(TypedValue.COMPLEX_UNIT_PX, sp(c, sp));
        t.setTextColor(color);
        t.setTypeface(regular());
        t.setIncludeFontPadding(false);
        t.setLineSpacing(0, 1.15f);
        return t;
    }

    /** Words that turn bolder when you're on them, without the whole list being laid out again each time. */
    static final class Label extends TextView {
        private boolean quiet;

        Label(Context c) { super(c); }

        @Override public void requestLayout() { if (!quiet) super.requestLayout(); }

        void weight(Typeface f) {
            if (f == getTypeface()) return;
            int w = getWidth(), h = getHeight();
            if (w == 0 || isLayoutRequested()) { setTypeface(f); return; } // about to be laid out anyway
            quiet = true;
            setTypeface(f);
            forceLayout();
            measure(MeasureSpec.makeMeasureSpec(w, MeasureSpec.EXACTLY), MeasureSpec.makeMeasureSpec(0, MeasureSpec.UNSPECIFIED));
            quiet = false;
            if (getMeasuredHeight() != h) requestLayout(); // it takes another line like this
            else layout(getLeft(), getTop(), getRight(), getBottom());
        }
    }

    static Label label(Context c, float sp, int color, Typeface f) {
        Label t = new Label(c);
        t.setTextSize(TypedValue.COMPLEX_UNIT_PX, sp(c, sp));
        t.setTextColor(color);
        t.setTypeface(f);
        t.setIncludeFontPadding(false);
        t.setLineSpacing(0, 1.15f);
        return t;
    }

    /**
     * What Android's own text box, lists and spinner are drawn with is read from files the first time one is made.
     * Done ahead, away from the screen, that isn't part of opening the first section.
     */
    static void warm(Context c) {
        final android.content.res.Resources.Theme theme = c.getTheme();
        new Thread(new Runnable() {
            public void run() {
                android.os.Process.setThreadPriority(android.os.Process.THREAD_PRIORITY_BACKGROUND);
                int[] styles = {android.R.attr.editTextStyle, android.R.attr.listViewStyle, android.R.attr.gridViewStyle,
                        android.R.attr.progressBarStyle, android.R.attr.buttonStyle};
                int[] parts = {android.R.attr.background, android.R.attr.textCursorDrawable, android.R.attr.textSelectHandle,
                        android.R.attr.textSelectHandleLeft, android.R.attr.textSelectHandleRight, android.R.attr.listSelector,
                        android.R.attr.divider, android.R.attr.indeterminateDrawable};
                for (int s : styles) for (int p : parts) try { // one at a time: an array of them has to be in order
                    android.content.res.TypedArray t = theme.obtainStyledAttributes(null, new int[]{p}, s, 0);
                    t.getDrawable(0);
                    t.recycle();
                } catch (Throwable none) { /* not one of its parts on this Android */ }
            }
        }, "warm").start();
    }

    public static TextView medium(Context c, String s, float sp, int color) {
        TextView t = text(c, s, sp, color);
        t.setTypeface(medium());
        return t;
    }

    public static TextView title(Context c, String s, float sp) {
        TextView t = text(c, s, sp, TEXT);
        t.setTypeface(bold());
        t.setLetterSpacing(-0.02f);
        return t;
    }

    public static TextView oneLine(TextView t) {
        t.setSingleLine(true);
        t.setEllipsize(TextUtils.TruncateAt.END);
        return t;
    }

    public static TextView lines(TextView t, int n) {
        t.setMaxLines(n);
        t.setEllipsize(TextUtils.TruncateAt.END);
        return t;
    }

    /** tvOS button: translucent pill, white with dark text when focused, lifts slightly. */
    public static Button button(Context c, String s) {
        if (regular == null) init(c);
        Button b = new Button(c);
        b.setText(s);
        b.setAllCaps(false);
        b.setTextColor(focusText(TEXT));
        b.setTextSize(TypedValue.COMPLEX_UNIT_PX, sp(c, 18));
        b.setTypeface(semibold());
        b.setBackground(pill(c, glass(c, 40), 40));
        b.setStateListAnimator(null);
        b.setFocusable(true);
        b.setGravity(Gravity.CENTER);
        int p = dp(c, 14);
        b.setPadding(p * 2, p, p * 2, p);
        b.setMinHeight(0);
        b.setMinimumHeight(0);
        lift(b, 1.06f);
        return b;
    }

    public static EditText input(Context c, String hint, int inputType) {
        if (regular == null) init(c);
        EditText e = new EditText(c);
        e.setHint(hint);
        e.setInputType(inputType);
        e.setSingleLine(true);
        e.setTextColor(focusText(TEXT));
        e.setHintTextColor(TEXT3);
        e.setTextSize(TypedValue.COMPLEX_UNIT_PX, sp(c, 19));
        e.setTypeface(medium());
        e.setBackground(pill(c, glass(c, 18), 18));
        int p = dp(c, 16);
        e.setPadding(p + dp(c, 4), p, p, p);
        return e;
    }

    // ------------------------------------------------------------ focus motion

    /** Netflix-paced motion: a touch slower and softer than Android's defaults. */
    public static final DecelerateInterpolator EASE = new DecelerateInterpolator(1.6f);
    public static final int ANIM_MS = 320;

    /** Smoothly scale/raise a view when it gains focus, like tvOS cards. */
    public static void lift(final View v, final float scale) {
        final View.OnFocusChangeListener prev = v.getOnFocusChangeListener();
        v.setOnFocusChangeListener(new View.OnFocusChangeListener() {
            public void onFocusChange(View view, boolean has) {
                animateFocus(view, has, scale);
                if (prev != null) prev.onFocusChange(view, has);
            }
        });
    }

    public static void animateFocus(View v, boolean on, float scale) {
        float s = on ? scale : 1f;
        v.animate().scaleX(s).scaleY(s).translationZ(on ? dp(v.getContext(), 14) : 0)
                .setDuration(230).setInterpolator(EASE).start();
    }
}
