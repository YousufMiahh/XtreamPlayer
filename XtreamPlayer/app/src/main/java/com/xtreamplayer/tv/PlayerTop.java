package com.xtreamplayer.tv;

import android.content.Context;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.TextView;

import java.util.ArrayList;
import java.util.List;

/**
 * The player's title (this view, a pane at the top left) and its row of buttons (row(), under the
 * progress bar) for films and episodes: Audio & Subtitles and Play From Beginning on the left,
 * back / pause / forward in the middle, Episodes and Next Episode on the right. ▼ goes to the
 * buttons, ◀ ▶ move, OK chooses.
 */
final class PlayerTop extends FrameLayout {
    static final int RESTART = 1, NEXT = 2, EPISODES = 3, SETTINGS = 4, REWIND = 5, PLAY = 6, FORWARD = 7;

    interface Listener { void onTopAction(int which); }

    private final Listener listener;
    private final FrameLayout row;
    private final LinearLayout left, middle, right;
    private final TextView title, sub;
    private final List<Integer> shown = new ArrayList<>();
    private final List<View> buttons = new ArrayList<>();
    private PlayerActivity.PlayPauseIcon playIcon;
    private int focus = -1;
    private String nextName = "Next Episode";
    private boolean hasNext, episode, paused;

    PlayerTop(Context c, Listener l) {
        super(c);
        listener = l;
        setPadding(Ui.dp(c, 51), Ui.dp(c, 40), Ui.dp(c, 51), 0);
        setVisibility(GONE);
        LinearLayout info = new LinearLayout(c);
        info.setOrientation(LinearLayout.VERTICAL);
        info.setBackground(Ui.sheet(c, 20));
        info.setPadding(Ui.dp(c, 21), Ui.dp(c, 13), Ui.dp(c, 21), Ui.dp(c, 14));
        title = Ui.oneLine(Ui.title(c, "", 21));
        title.setMaxWidth(Ui.dp(c, 760));
        sub = Ui.oneLine(Ui.medium(c, "", 14, Ui.TEXT2));
        sub.setMaxWidth(Ui.dp(c, 760));
        sub.setPadding(0, Ui.dp(c, 3), 0, 0);
        info.addView(title);
        info.addView(sub);
        addView(info, new LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.START | Gravity.TOP));

        row = new FrameLayout(c);
        row.setClipChildren(false); // a highlighted button grows a little: never cut it off
        left = group(c, Gravity.START);
        middle = group(c, Gravity.CENTER);
        right = group(c, Gravity.END);
        setButtons(false, false);
    }

    private LinearLayout group(Context c, int side) {
        LinearLayout g = new LinearLayout(c);
        g.setGravity(Gravity.CENTER_VERTICAL);
        g.setClipChildren(false);
        row.addView(g, new LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT, side | Gravity.CENTER_VERTICAL));
        return g;
    }

    /** The buttons, to put under the progress bar. */
    View row() { return row; }

    /** Which buttons this film / episode gets. */
    void setButtons(boolean hasNext, boolean isEpisode) {
        this.hasNext = hasNext;
        episode = isEpisode;
        int on = focus >= 0 && focus < shown.size() ? shown.get(focus) : -1;
        shown.clear();
        buttons.clear();
        left.removeAllViews();
        middle.removeAllViews();
        right.removeAllViews();
        words(left, SETTINGS, "Audio & Subtitles");
        words(left, RESTART, "Play From Beginning");
        icon(middle, REWIND, "−5");
        play();
        icon(middle, FORWARD, "+10");
        if (episode) words(right, EPISODES, "Episodes");
        if (hasNext) words(right, NEXT, nextName + "  ▸");
        if (on >= 0) focus = Math.max(0, shown.indexOf(on));
        paint();
    }

    private void put(LinearLayout g, int which, View b, int w, int h) {
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(w, h);
        if (g.getChildCount() > 0) lp.leftMargin = Ui.dp(getContext(), g == middle ? 13 : 10);
        g.addView(b, lp);
        shown.add(which);
        buttons.add(b);
    }

    private void words(LinearLayout g, int which, String s) {
        TextView t = Ui.oneLine(Ui.medium(getContext(), s, 15, Ui.TEXT));
        t.setTypeface(Ui.semibold());
        t.setGravity(Gravity.CENTER);
        t.setPadding(Ui.dp(getContext(), 17), 0, Ui.dp(getContext(), 17), 0);
        put(g, which, t, ViewGroup.LayoutParams.WRAP_CONTENT, Ui.dp(getContext(), 42));
    }

    private void icon(LinearLayout g, int which, String seconds) {
        TextView t = Ui.medium(getContext(), seconds, 15, Ui.TEXT);
        t.setTypeface(Ui.bold());
        t.setGravity(Gravity.CENTER);
        put(g, which, t, Ui.dp(getContext(), 46), Ui.dp(getContext(), 46));
    }

    private void play() {
        playIcon = new PlayerActivity.PlayPauseIcon(getContext());
        playIcon.size = 0.2f;
        playIcon.setPaused(paused);
        put(middle, PLAY, playIcon, Ui.dp(getContext(), 58), Ui.dp(getContext(), 58));
    }

    void setNextName(String s) {
        if (s.equals(nextName)) return;
        nextName = s;
        setButtons(hasNext, episode);
    }

    void setInfo(String t, String s) {
        title.setText(t);
        sub.setText(s == null ? "" : s);
        sub.setVisibility(s == null || s.isEmpty() ? GONE : VISIBLE);
        for (View v = sub; v != this; v = (View) v.getParent()) v.forceLayout(); // measured afresh, or a longer name is cut to the last one's width
        requestLayout();
    }

    /** The middle button shows what OK would do. */
    void setPaused(boolean p) {
        paused = p;
        playIcon.setPaused(p);
    }

    boolean focused() { return focus >= 0; }

    /** ▼ from the progress bar: onto Play / Pause. */
    void focusDefault() {
        focus = Math.max(0, shown.indexOf(PLAY));
        paint();
    }

    void leave() {
        if (focus < 0) return;
        focus = -1;
        paint();
    }

    void move(int dir) {
        if (focus < 0) return;
        focus = Math.max(0, Math.min(shown.size() - 1, focus + dir));
        paint();
    }

    void activate() {
        if (focus >= 0 && focus < shown.size() && listener != null) listener.onTopAction(shown.get(focus));
    }

    private void paint() {
        Context c = getContext();
        for (int i = 0; i < buttons.size(); i++) {
            boolean on = i == focus;
            View b = buttons.get(i);
            b.setBackground(on ? Ui.focusGlass(c, 60) : Ui.glass(c, 60));
            if (b instanceof TextView) ((TextView) b).setTextColor(on ? Ui.ON_FOCUS : Ui.TEXT);
            else playIcon.setColor(on ? Ui.ON_FOCUS : Ui.TEXT);
            b.animate().scaleX(on ? 1.07f : 1f).scaleY(on ? 1.07f : 1f).setDuration(150).start();
        }
    }
}
