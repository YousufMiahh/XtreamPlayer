package com.xtreamplayer.tv;

import android.app.AlertDialog;
import android.content.Context;
import android.content.res.ColorStateList;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.InsetDrawable;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
import android.widget.Button;
import android.widget.CheckedTextView;
import android.widget.ListView;
import android.widget.TextView;

/** Every pop-up in the app: Android's own dialog (so it behaves the same), on a pane of glass. */
final class GlassDialog extends AlertDialog.Builder {
    GlassDialog(Context c) {
        super(c, Ui.DARK ? android.R.style.Theme_Material_Dialog_Alert : android.R.style.Theme_Material_Light_Dialog_Alert);
    }

    @Override
    public AlertDialog show() {
        AlertDialog d = super.show();
        style(d);
        return d;
    }

    /** Also for dialogs made with create(): call it straight after show(). */
    static void style(AlertDialog d) {
        final Context c = d.getContext();
        Window w = d.getWindow();
        if (w == null) return;
        int m = Ui.dp(c, 20);
        w.setBackgroundDrawable(new InsetDrawable(Ui.sheet(c, 28), m, m, m, m));
        w.setDimAmount(0.55f);
        int title = c.getResources().getIdentifier("alertTitle", "id", "android");
        View t = title == 0 ? null : d.findViewById(title);
        if (t instanceof TextView) font((TextView) t, Ui.bold(), Ui.TEXT);
        View msg = d.findViewById(android.R.id.message);
        if (msg instanceof TextView) {
            font((TextView) msg, Ui.regular(), Ui.TEXT);
            ((TextView) msg).setLineSpacing(0, 1.15f);
        }
        for (int which : new int[]{AlertDialog.BUTTON_POSITIVE, AlertDialog.BUTTON_NEGATIVE, AlertDialog.BUTTON_NEUTRAL}) button(d.getButton(which));
        final ListView list = d.getListView();
        if (list == null) return;
        list.setDivider(null);
        list.setDividerHeight(Ui.dp(c, 4));
        list.setVerticalScrollBarEnabled(false);
        int side = Ui.dp(c, 12);
        list.setPadding(side, list.getPaddingTop(), side, list.getPaddingBottom() + Ui.dp(c, 8));
        list.setClipToPadding(false);
        list.setSelector(Ui.focusGlass(c, 15));
        for (int i = 0; i < list.getChildCount(); i++) row(list.getChildAt(i));
        list.setOnHierarchyChangeListener(new ViewGroup.OnHierarchyChangeListener() {
            public void onChildViewAdded(View p, View ch) { row(ch); }
            public void onChildViewRemoved(View p, View ch) {}
        });
        list.invalidateViews();
    }

    private static void font(TextView t, android.graphics.Typeface f, int color) {
        t.setTypeface(f);
        t.setTextColor(color);
    }

    private static ColorStateList chosen(int normal) {
        return new ColorStateList(new int[][]{{android.R.attr.state_selected, android.R.attr.state_window_focused}, {android.R.attr.state_pressed}, {}},
                new int[]{Ui.ON_FOCUS, Ui.ON_FOCUS, normal});
    }

    private static void row(View v) {
        if (!(v instanceof TextView)) return;
        TextView t = (TextView) v;
        t.setTypeface(Ui.medium());
        CharSequence s = t.getText();
        boolean away = s != null && s.length() > 0 && s.charAt(0) == '✕'; // Remove…
        if (android.os.Build.VERSION.SDK_INT >= 23) t.setCompoundDrawableTintList(chosen(Ui.DARK ? 0xFFB9BCFF : 0xFF4346D8)); // tick boxes
        t.setTextColor(chosen(away ? (Ui.DARK ? 0xFFFF8A95 : 0xFFC4233A) : Ui.TEXT));
        if (t instanceof CheckedTextView) ((CheckedTextView) t).setCheckMarkTintList(chosen(Ui.TEXT));
    }

    private static void button(Button b) {
        if (b == null || b.getVisibility() != View.VISIBLE) return;
        Context c = b.getContext();
        b.setAllCaps(false);
        b.setTypeface(Ui.semibold());
        b.setTextColor(Ui.focusText(Ui.TEXT));
        Drawable bg = Ui.pill(c, Ui.glass(c, 40), 40);
        b.setBackgroundTintList(null);
        b.setBackground(bg);
        b.setStateListAnimator(null);
        int px = Ui.dp(c, 22), py = Ui.dp(c, 9);
        b.setPadding(px, py, px, py);
        ViewGroup.LayoutParams lp = b.getLayoutParams();
        if (lp instanceof ViewGroup.MarginLayoutParams) {
            ViewGroup.MarginLayoutParams ml = (ViewGroup.MarginLayoutParams) lp;
            ml.setMargins(Ui.dp(c, 5), 0, Ui.dp(c, 5), 0);
            ml.height = Ui.dp(c, 44);
            b.setLayoutParams(ml);
        }
        b.setMinimumHeight(0);
        b.setMinHeight(0);
        b.setGravity(android.view.Gravity.CENTER);
        // Android's button bar is made for plain text buttons and trims anything taller
        if (b.getParent() instanceof ViewGroup) {
            ViewGroup bar = (ViewGroup) b.getParent();
            bar.setPadding(Ui.dp(c, 14), Ui.dp(c, 10), Ui.dp(c, 14), Ui.dp(c, 14));
            for (Object v = bar; v instanceof ViewGroup; v = ((ViewGroup) v).getParent()) {
                ((ViewGroup) v).setClipChildren(false);
                ((ViewGroup) v).setClipToPadding(false);
            }
        }
    }
}
