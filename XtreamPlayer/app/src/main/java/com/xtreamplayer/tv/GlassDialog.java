package com.xtreamplayer.tv;

import android.app.Dialog;
import android.content.Context;
import android.content.DialogInterface;
import android.content.res.ColorStateList;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.GradientDrawable;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
import android.view.WindowManager;
import android.widget.BaseAdapter;
import android.widget.Button;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.ListView;
import android.widget.ScrollView;
import android.widget.TextView;

/**
 * Every pop-up in the app, drawn like the player's own panels: a list of options slides in at the
 * right, a question sits in the middle. All of it is ours, nothing from Android's AlertDialog:
 * Fire OS replaces that one's layout with its own, which fills the whole screen.
 */
final class GlassDialog {
    static final int POSITIVE = DialogInterface.BUTTON_POSITIVE, NEGATIVE = DialogInterface.BUTTON_NEGATIVE, NEUTRAL = DialogInterface.BUTTON_NEUTRAL;

    private final Context c;
    private CharSequence title, message;
    private View header, view;
    private String[] labels;
    private boolean[] ticks;
    private DialogInterface.OnClickListener onItem;
    private DialogInterface.OnMultiChoiceClickListener onTick;
    private final String[] names = new String[3];
    private final DialogInterface.OnClickListener[] clicks = new DialogInterface.OnClickListener[3];
    private DialogInterface.OnDismissListener onDismiss;
    private boolean cancelable = true;

    GlassDialog(Context c) { this.c = c; }

    GlassDialog setTitle(CharSequence t) { title = t; return this; }
    GlassDialog setCustomTitle(View v) { header = v; return this; }
    GlassDialog setMessage(CharSequence m) { message = m; return this; }
    GlassDialog setView(View v) { view = v; return this; }
    GlassDialog setItems(String[] l, DialogInterface.OnClickListener pick) { labels = l; onItem = pick; return this; }
    /** @param on kept up to date as they're ticked */
    GlassDialog setMultiChoiceItems(String[] l, boolean[] on, DialogInterface.OnMultiChoiceClickListener tick) { labels = l; ticks = on; onTick = tick; return this; }
    GlassDialog setPositiveButton(String s, DialogInterface.OnClickListener l) { return button(0, s, l); }
    GlassDialog setNegativeButton(String s, DialogInterface.OnClickListener l) { return button(1, s, l); }
    GlassDialog setNeutralButton(String s, DialogInterface.OnClickListener l) { return button(2, s, l); }
    GlassDialog setOnDismissListener(DialogInterface.OnDismissListener l) { onDismiss = l; return this; }
    GlassDialog setCancelable(boolean b) { cancelable = b; return this; }

    private GlassDialog button(int i, String s, DialogInterface.OnClickListener l) { names[i] = s; clicks[i] = l; return this; }

    /** The pop-up once it's showing. */
    static final class Panel extends Dialog {
        final Button[] buttons = new Button[3];
        ListView list;
        ScrollView text;
        private boolean fresh;

        Panel(Context c) { super(c, android.R.style.Theme_Translucent_NoTitleBar); }

        /** @param which POSITIVE, NEGATIVE or NEUTRAL */
        Button getButton(int which) { return buttons[-1 - which]; }

        /** The ticks were changed from outside. */
        void refresh() { if (list != null) ((BaseAdapter) list.getAdapter()).notifyDataSetChanged(); }

        private Button firstButton() {
            for (int i : ORDER) if (buttons[i] != null) return buttons[i];
            return null;
        }

        @Override
        public boolean dispatchKeyEvent(KeyEvent e) {
            int k = e.getKeyCode();
            boolean down = e.getAction() == KeyEvent.ACTION_DOWN;
            // Opened by holding OK: that press isn't for us, only the next one is
            if (k == KeyEvent.KEYCODE_DPAD_CENTER || k == KeyEvent.KEYCODE_ENTER || k == KeyEvent.KEYCODE_NUMPAD_ENTER || k == KeyEvent.KEYCODE_BUTTON_A) {
                if (down && e.getRepeatCount() == 0) fresh = true;
                if (!fresh) return true;
            }
            if (down && list != null && list.hasFocus() && firstButton() != null) {
                // ▶ straight to Save, however long the list; ▼ at the end of it too
                if (k == KeyEvent.KEYCODE_DPAD_RIGHT || (k == KeyEvent.KEYCODE_DPAD_DOWN && list.getSelectedItemPosition() >= list.getCount() - 1)) {
                    firstButton().requestFocus();
                    return true;
                }
            }
            if (down && list != null && k == KeyEvent.KEYCODE_DPAD_UP && !list.hasFocus()) {
                list.requestFocus();
                return true;
            }
            if (down && text != null && (k == KeyEvent.KEYCODE_DPAD_UP || k == KeyEvent.KEYCODE_DPAD_DOWN)) { // more words than fit
                int by = k == KeyEvent.KEYCODE_DPAD_UP ? -1 : 1;
                if (text.canScrollVertically(by)) {
                    text.smoothScrollBy(0, by * text.getHeight() / 2);
                    return true;
                }
            }
            return super.dispatchKeyEvent(e);
        }
    }

    /** Left to right: the main one, the other way out, and the extra. */
    private static final int[] ORDER = {0, 2, 1};

    Panel show() {
        final Panel d = new Panel(c);
        Ui.init(c);
        final boolean menu = labels != null;
        final int margin = Ui.dp(c, 40), pad = Ui.dp(c, 22), in = Ui.dp(c, 10);
        final int most = c.getResources().getDisplayMetrics().heightPixels - margin * 2;
        LinearLayout box = new LinearLayout(c) {
            @Override
            protected void onMeasure(int w, int h) { // as tall as what's in it, up to the player's panels
                super.onMeasure(w, View.MeasureSpec.makeMeasureSpec(most, View.MeasureSpec.AT_MOST));
            }
        };
        box.setOrientation(LinearLayout.VERTICAL);
        box.setBackground(Ui.sheet(c, 26));
        box.setPadding(pad, pad, pad, pad);
        box.setClipChildren(false);

        if (header != null) {
            header.setPadding(in, Ui.dp(c, 4), in, Ui.dp(c, 16));
            box.addView(header);
        } else if (title != null) {
            TextView t = Ui.lines(Ui.title(c, title.toString(), menu ? 24 : 22), 2);
            t.setPadding(in, Ui.dp(c, 4), in, Ui.dp(c, menu ? 14 : 12));
            box.addView(t);
        }
        if (message != null) {
            TextView t = Ui.text(c, message.toString(), 16, Ui.TEXT);
            t.setLineSpacing(0, 1.18f);
            t.setPadding(in, 0, in, 0);
            if (view == null) {
                d.text = new ScrollView(c);
                d.text.setFocusable(false);
                d.text.setVerticalScrollBarEnabled(false);
                d.text.setVerticalFadingEdgeEnabled(true);
                d.text.setFadingEdgeLength(Ui.dp(c, 24));
                d.text.addView(t);
                box.addView(d.text, shrink());
            } else {
                t.setPadding(in, 0, in, Ui.dp(c, 14));
                box.addView(t);
            }
        }
        if (view != null) {
            if (view instanceof ScrollView) {
                d.text = (ScrollView) view;
                view.setFocusable(false);
            }
            LinearLayout.LayoutParams lp = shrink();
            if (!(view instanceof ScrollView)) lp.weight = 0;
            lp.leftMargin = lp.rightMargin = in;
            box.addView(view, lp);
        }
        if (menu) {
            d.list = list(d);
            box.addView(d.list, shrink());
        }

        LinearLayout row = null;
        for (final int i : ORDER) {
            if (names[i] == null) continue;
            if (row == null) {
                row = new LinearLayout(c);
                row.setPadding(menu ? 0 : in, Ui.dp(c, 18), 0, 0);
                row.setClipChildren(false);
                row.setClipToPadding(false);
                box.addView(row, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
            }
            Button b = Ui.button(c, names[i]);
            b.setTextSize(android.util.TypedValue.COMPLEX_UNIT_PX, Ui.sp(c, 15.5f));
            b.setPadding(Ui.dp(c, 20), Ui.dp(c, 10), Ui.dp(c, 20), Ui.dp(c, 10));
            b.setSingleLine(true);
            b.setEllipsize(android.text.TextUtils.TruncateAt.END);
            b.setMaxWidth(Ui.dp(c, 320));
            b.setOnClickListener(new View.OnClickListener() {
                public void onClick(View v) {
                    if (clicks[i] != null) clicks[i].onClick(d, -1 - i);
                    close(d);
                }
            });
            d.buttons[i] = b;
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            lp.rightMargin = Ui.dp(c, 10);
            row.addView(b, lp);
        }

        FrameLayout screen = new FrameLayout(c);
        screen.setClipChildren(false);
        int wide = menu ? ticks != null ? 560 : 440 : 580;
        FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(Ui.dp(c, wide), ViewGroup.LayoutParams.WRAP_CONTENT,
                menu ? Gravity.END | Gravity.CENTER_VERTICAL : Gravity.CENTER);
        lp.setMargins(margin, 0, margin, 0);
        screen.addView(box, lp);
        d.setContentView(screen);
        d.setCancelable(cancelable);
        d.setCanceledOnTouchOutside(false);
        if (onDismiss != null) d.setOnDismissListener(onDismiss);
        Window w = d.getWindow();
        if (w != null) {
            w.setBackgroundDrawable(new ColorDrawable(0));
            w.setLayout(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT);
            w.addFlags(WindowManager.LayoutParams.FLAG_DIM_BEHIND | WindowManager.LayoutParams.FLAG_FULLSCREEN);
            w.setDimAmount(menu ? 0.35f : 0.5f);
            w.setWindowAnimations(android.R.style.Animation_Toast); // a plain fade
            w.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_PAN);
        }
        d.show();
        if (menu) d.list.requestFocus();
        else if (view != null && !(view instanceof ScrollView) && view.requestFocus()) { /* somewhere to type */ }
        else {
            // The safe one first when it would take something away
            Button b = names[0] != null && names[0].startsWith("Remove") && d.buttons[1] != null ? d.buttons[1] : d.firstButton();
            if (b != null) b.requestFocus();
        }
        if (menu) box.setTranslationX(Ui.dp(c, 28));
        else box.setTranslationY(Ui.dp(c, 14));
        box.animate().translationX(0).translationY(0).setDuration(220).setInterpolator(Ui.EASE).start();
        return d;
    }

    /** Only as tall as it needs, and the one to give way when the panel is full. */
    private static LinearLayout.LayoutParams shrink() {
        return new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT, 1);
    }

    private static void close(Dialog d) {
        try { d.dismiss(); } catch (Exception ignored) { } // the screen under it has gone
    }

    private ListView list(final Panel d) {
        boolean all = ticks == null;
        for (String s : labels) all &= icon(s) != null;
        final boolean icons = all;
        final ListView l = new ListView(c);
        l.setDivider(null);
        l.setDividerHeight(Ui.dp(c, 2));
        l.setVerticalScrollBarEnabled(false);
        l.setItemsCanFocus(false);
        l.setSelector(Ui.focusGlass(c, 15));
        l.setAdapter(new BaseAdapter() {
            public int getCount() { return labels.length; }
            public Object getItem(int i) { return labels[i]; }
            public long getItemId(int i) { return i; }
            public View getView(int i, View old, ViewGroup p) {
                LinearLayout r = old != null ? (LinearLayout) old : row(icons || ticks != null);
                TextView name = (TextView) r.getChildAt(r.getChildCount() - 1);
                String s = labels[i], ic = icon(s);
                boolean away = s.startsWith("✕");
                ColorStateList col = chosen(away ? (Ui.DARK ? 0xFFFF8A95 : 0xFFC4233A) : Ui.TEXT);
                name.setText(icons ? s.substring(ic.length()).trim() : s.trim());
                name.setTextColor(col);
                if (r.getChildCount() > 1) {
                    TextView k = (TextView) r.getChildAt(0);
                    if (ticks != null) {
                        k.setText(ticks[i] ? "✓" : "");
                        GradientDrawable g = Ui.rounded(c, ticks[i] ? 0xFF34C759 : 0, 0, 7);
                        g.setStroke(Ui.dp(c, 1.6f), ticks[i] ? 0xFF34C759 : 0xFF8E8E98);
                        k.setBackground(g);
                    } else {
                        k.setText(ic.trim());
                        k.setTextColor(col);
                    }
                }
                return r;
            }
        });
        l.setOnItemClickListener(new android.widget.AdapterView.OnItemClickListener() {
            public void onItemClick(android.widget.AdapterView<?> p, View v, int i, long id) {
                if (ticks != null) {
                    ticks[i] = !ticks[i];
                    if (onTick != null) onTick.onClick(d, i, ticks[i]);
                    d.refresh();
                    return;
                }
                if (onItem != null) onItem.onClick(d, i);
                close(d);
            }
        });
        return l;
    }

    /** "♡  Add to Favourites" → "♡  ". Blank when it's only spaces (not the chosen one), null if there isn't one. */
    private static String icon(String s) {
        int i = 0;
        while (i < s.length() && s.charAt(i) == ' ') i++;
        if (i >= 3) return s.substring(0, i);
        int gap = s.indexOf("  ");
        return gap > 0 && gap <= 2 ? s.substring(0, gap + 2) : null;
    }

    private LinearLayout row(boolean lead) {
        LinearLayout r = new LinearLayout(c);
        r.setGravity(Gravity.CENTER_VERTICAL);
        r.setPadding(Ui.dp(c, 14), Ui.dp(c, 11), Ui.dp(c, 14), Ui.dp(c, 11));
        if (lead) {
            TextView k = Ui.text(c, "", ticks != null ? 14 : 18, 0xFFFFFFFF);
            k.setGravity(Gravity.CENTER);
            k.setSingleLine(true);
            int size = Ui.dp(c, ticks != null ? 23 : 26);
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(size, ticks != null ? size : ViewGroup.LayoutParams.WRAP_CONTENT);
            lp.rightMargin = Ui.dp(c, ticks != null ? 14 : 11);
            r.addView(k, lp);
        }
        r.addView(Ui.lines(Ui.medium(c, "", 18, Ui.TEXT), 2), new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1));
        return r;
    }

    private static ColorStateList chosen(int normal) {
        return new ColorStateList(new int[][]{{android.R.attr.state_selected}, {android.R.attr.state_pressed}, {}},
                new int[]{Ui.ON_FOCUS, Ui.ON_FOCUS, normal});
    }
}
