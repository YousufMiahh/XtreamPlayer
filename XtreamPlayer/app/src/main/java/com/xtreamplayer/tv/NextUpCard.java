package com.xtreamplayer.tv;

import android.animation.Animator;
import android.animation.AnimatorListenerAdapter;
import android.animation.ValueAnimator;
import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;
import android.graphics.Typeface;
import android.view.Gravity;
import android.view.View;
import android.view.animation.LinearInterpolator;
import android.widget.LinearLayout;
import android.widget.TextView;

/**
 * Netflix-style "Watch credits  |  ▶ Next Episode" near the end of an episode. The Next Episode
 * button fills up like a timer; when it's full the next episode plays. Pressing it plays straight
 * away; Watch credits hides the card and lets this one finish.
 */
public class NextUpCard extends LinearLayout {
    static final long COUNTDOWN_MS = 10_000;

    final TextView credits;
    private final TextView count, name;
    private final android.widget.ImageView art;
    final FillButton next;
    private ValueAnimator timer;
    private Runnable onNext;

    public NextUpCard(Context c) {
        super(c);
        setOrientation(VERTICAL);
        setClipChildren(false);
        setClipToPadding(false); // the button you're on grows a little past the edge
        setBackground(Ui.sheet(c, 24));
        int pad = Ui.dp(c, 16);
        setPadding(pad, pad, pad, pad);

        // Its picture, "NEXT UP IN 10" and its name
        LinearLayout what = new LinearLayout(c);
        what.setGravity(Gravity.CENTER_VERTICAL);
        android.widget.FrameLayout frame = new android.widget.FrameLayout(c);
        frame.setBackground(Ui.glass(c, 10));
        frame.setClipToOutline(true);
        art = new android.widget.ImageView(c);
        art.setScaleType(android.widget.ImageView.ScaleType.CENTER_CROP);
        frame.addView(art, new android.widget.FrameLayout.LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT));
        what.addView(frame, new LayoutParams(Ui.dp(c, 107), Ui.dp(c, 60)));
        LinearLayout words = new LinearLayout(c);
        words.setOrientation(VERTICAL);
        words.setPadding(Ui.dp(c, 14), 0, Ui.dp(c, 4), 0);
        count = Ui.medium(c, "", 12, Ui.TEXT2);
        count.setTypeface(Ui.semibold());
        count.setLetterSpacing(0.08f);
        name = Ui.oneLine(Ui.medium(c, "", 17, Ui.TEXT));
        name.setTypeface(Ui.semibold());
        name.setPadding(0, Ui.dp(c, 4), 0, 0);
        words.addView(count);
        words.addView(name);
        what.addView(words, new LayoutParams(0, LayoutParams.WRAP_CONTENT, 1));
        LinearLayout pair = new LinearLayout(c);
        pair.setClipChildren(false);
        pair.setClipToPadding(false);
        pair.setPadding(0, Ui.dp(c, 14), 0, 0);

        credits = Ui.medium(c, "Watch credits", 17, Ui.TEXT);
        credits.setTypeface(Ui.semibold());
        credits.setGravity(Gravity.CENTER);
        int px = Ui.dp(c, 22);
        credits.setPadding(px, 0, px, 0);
        credits.setFocusable(true);
        paintCredits(false);
        credits.setOnFocusChangeListener(new OnFocusChangeListener() {
            public void onFocusChange(View v, boolean has) { paintCredits(has); }
        });
        pair.addView(credits, new LayoutParams(LayoutParams.WRAP_CONTENT, Ui.dp(c, 48)));

        next = new FillButton(c);
        next.setFocusable(true);
        LayoutParams nl = new LayoutParams(LayoutParams.WRAP_CONTENT, Ui.dp(c, 48));
        nl.leftMargin = Ui.dp(c, 10);
        pair.addView(next, nl);
        // as wide as the buttons: a long name is cut short rather than stretching the pane
        pair.measure(0, 0);
        addView(what, new LayoutParams(Math.max(pair.getMeasuredWidth(), Ui.dp(c, 400)), LayoutParams.WRAP_CONTENT));
        addView(pair);
    }

    void setNext(Item nx) {
        boolean ep = Item.EPISODE.equals(nx.type);
        name.setText(ep ? (nx.season > 0 ? "S" + nx.season + " " : "") + (nx.num == null ? nx.name : "E" + nx.num + (Episodes.unnamed(nx) ? "" : "  ·  " + nx.name)) : nx.name);
        art.setImageDrawable(null);
        ImageLoader.load(art, nx.icon != null ? nx.icon : nx.parentIcon, nx, 320, 180);
    }

    private void paintCredits(boolean focused) {
        credits.setBackground(focused ? Ui.focusGlass(getContext(), 60) : Ui.glass(getContext(), 60));
        credits.setTextColor(focused ? Ui.ON_FOCUS : Ui.TEXT);
    }

    /** Shows the card and starts the countdown (paused while the video is). */
    public void start(Runnable onNext) {
        this.onNext = onNext;
        stopTimer();
        next.fill = 0;
        next.invalidate();
        timer = ValueAnimator.ofFloat(0f, 1f);
        timer.setDuration(COUNTDOWN_MS);
        timer.setInterpolator(new LinearInterpolator());
        timer.addUpdateListener(new ValueAnimator.AnimatorUpdateListener() {
            public void onAnimationUpdate(ValueAnimator a) {
                next.fill = (Float) a.getAnimatedValue();
                String s = "NEXT UP IN " + (int) Math.ceil((1f - next.fill) * COUNTDOWN_MS / 1000f);
                if (!s.contentEquals(count.getText())) count.setText(s);
                next.invalidate();
            }
        });
        timer.addListener(new AnimatorListenerAdapter() {
            private boolean cancelled;
            @Override public void onAnimationCancel(Animator a) { cancelled = true; }
            @Override public void onAnimationEnd(Animator a) {
                if (!cancelled && NextUpCard.this.onNext != null) NextUpCard.this.onNext.run();
            }
        });
        timer.start();
    }

    public void setPaused(boolean paused) {
        if (timer == null) return;
        if (paused && timer.isRunning() && !timer.isPaused()) timer.pause();
        else if (!paused && timer.isPaused()) timer.resume();
    }

    public void stopTimer() {
        if (timer != null) {
            timer.cancel();
            timer = null;
        }
    }

    /** "▶ Next Episode" with a white fill sweeping across it as the timer runs. */
    public static class FillButton extends View {
        float fill;
        private final Paint bg = new Paint(Paint.ANTI_ALIAS_FLAG), white = new Paint(Paint.ANTI_ALIAS_FLAG),
                text = new Paint(Paint.ANTI_ALIAS_FLAG), ring = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final RectF r = new RectF();
        private final Path tri = new Path();
        private String label = "Next Episode";

        /** "Next Episode", or "Next in Queue" when your Queue carries on with something else. */
        public void setLabel(String s) {
            label = s;
            requestLayout();
            invalidate();
        }

        FillButton(Context c) {
            super(c);
            bg.setColor(Ui.DARK ? 0x40FFFFFF : 0x26000000);
            white.setColor(Ui.FOCUS_BG);
            text.setTextSize(Ui.sp(c, 17));
            Typeface t = Ui.semibold();
            if (t != null) text.setTypeface(t);
            ring.setStyle(Paint.Style.STROKE);
            ring.setStrokeWidth(Ui.dp(c, 3));
            ring.setColor(Ui.FOCUS_BG);
            setOnFocusChangeListener(new OnFocusChangeListener() {
                public void onFocusChange(View v, boolean has) {
                    v.animate().scaleX(has ? 1.05f : 1f).scaleY(has ? 1.05f : 1f).setDuration(150).start();
                    v.invalidate();
                }
            });
        }

        /** Wide enough for its label ("Next in Queue" and bigger text sizes too), never narrower than 250. */
        @Override
        protected void onMeasure(int wSpec, int hSpec) {
            int h = MeasureSpec.getSize(hSpec);
            int need = (int) Math.ceil(text.measureText(label) + h * 0.58f + Ui.dp(getContext(), 56));
            setMeasuredDimension(Math.max(Ui.dp(getContext(), 250), need), h);
        }

        @Override
        protected void onDraw(Canvas c) {
            float w = getWidth(), h = getHeight(), rad = getHeight() / 2f;
            r.set(0, 0, w, h);
            c.drawRoundRect(r, rad, rad, bg);
            float fx = w * Math.max(0, Math.min(1, fill));
            c.save();
            c.clipRect(0, 0, fx, h);
            c.drawRoundRect(r, rad, rad, white);
            c.restore();

            // Play triangle + label, black over the filled part and white over the rest
            float tw = text.measureText(label), ts = h * 0.36f, gap = h * 0.22f;
            float total = ts + gap + tw, x0 = (w - total) / 2f, cy = h / 2f;
            tri.reset();
            tri.moveTo(x0, cy - ts / 2f);
            tri.lineTo(x0 + ts * 0.9f, cy);
            tri.lineTo(x0, cy + ts / 2f);
            tri.close();
            float ty = cy - (text.descent() + text.ascent()) / 2f;
            for (int pass = 0; pass < 2; pass++) {
                c.save();
                if (pass == 0) c.clipRect(0, 0, fx, h); else c.clipRect(fx, 0, w, h);
                text.setColor(pass == 0 ? Ui.ON_FOCUS : Ui.TEXT);
                c.drawPath(tri, text);
                c.drawText(label, x0 + ts + gap, ty, text);
                c.restore();
            }
            if (isFocused()) {
                float in = ring.getStrokeWidth() / 2f;
                r.set(in, in, w - in, h - in);
                c.drawRoundRect(r, rad, rad, ring);
            }
        }
    }
}
