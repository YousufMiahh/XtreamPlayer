package com.xtreamplayer.tv;

import android.app.Activity;
import android.content.DialogInterface;
import android.content.Intent;
import android.os.Bundle;
import android.text.InputType;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import org.json.JSONObject;

/** Settings: sections on the left, the open one's settings on the right. */
public class SettingsActivity extends Screen {
    static final String[] HOME_PREVIEW = {"Off", "On (muted)", "On with sound"};
    static final String[] SUB_SIZES = {"Small", "Medium", "Large", "Extra Large"};

    private Prefs prefs;
    private LinearLayout list;
    private TextView statusValue;

    interface Action { void run(TextView value); }

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        Ui.init(this);
        prefs = new Prefs(this);

        Ambient.install(this, Ambient.SETTINGS);
        // The sections down the left; the one you're on shows its settings on the right
        LinearLayout page = new LinearLayout(this);
        page.setOrientation(LinearLayout.VERTICAL);
        page.setClipChildren(false);
        page.addView(TopBar.build(this, TopBar.SETTINGS));
        LinearLayout body = new LinearLayout(this);
        body.setClipChildren(false);
        body.setPadding(Ui.dp(this, 64), Ui.dp(this, 14), Ui.dp(this, 48), 0);
        page.addView(body, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1));

        side = new Sections();
        side.setOrientation(LinearLayout.VERTICAL);
        side.setBackground(Ui.glass(this, 23));
        int sp = Ui.dp(this, 10);
        side.setPadding(sp, sp, sp, sp);
        body.addView(side, new LinearLayout.LayoutParams(Ui.dp(this, 310), ViewGroup.LayoutParams.WRAP_CONTENT));

        scroll = new ScrollView(this);
        scroll.setVerticalScrollBarEnabled(false);
        scroll.setClipChildren(false);
        panes = new android.widget.FrameLayout(this);
        panes.setClipChildren(false);
        panes.setPadding(Ui.dp(this, 24), 0, Ui.dp(this, 16), Ui.dp(this, 48));
        scroll.addView(panes);
        body.addView(scroll, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 1));
        setContentView(page);
        TopBar.animateIn(this, side, scroll);
        build();
        open(0);
        TopBar.ready();
        Async.MAIN.postDelayed(new Runnable() { // the others, one at a time, once the page is in place
            int next = 1;
            public void run() {
                if (isFinishing() || next >= side.getChildCount()) return;
                if (Async.busy()) { Async.MAIN.postDelayed(this, 200); return; } // not while you're moving about
                fill(next++);
                Async.MAIN.postDelayed(this, 60);
            }
        }, 900);
        if (getCurrentFocus() == null && !cameByTab()) side.getChildAt(0).requestFocus();
        loadStatus();
    }

    /** Arrived by moving onto the Settings tab: the tab takes the focus itself. */
    private boolean cameByTab() { return TopBar.SETTINGS.equals(getIntent().getStringExtra(TopBar.EXTRA_TAB)); }

    private Sections side;
    private ScrollView scroll;
    private android.widget.FrameLayout panes;
    private int openAt = -1;

    /** Moving back to the sections from a setting lands on the one that's open. */
    private class Sections extends LinearLayout {
        Sections() { super(SettingsActivity.this); }

        @Override
        public void addFocusables(java.util.ArrayList<View> views, int direction, int mode) {
            View f = getRootView().findFocus();
            if (f != null && f.getParent() != this && openAt >= 0 && openAt < getChildCount()) views.add(getChildAt(openAt));
            else super.addFocusables(views, direction, mode);
        }
    }

    /** Which section build() is filling in, and which one it has got to. */
    private int filling, reached = -1;
    private boolean named;
    private final java.util.HashSet<Integer> filled = new java.util.HashSet<>();

    /** Makes one section's rows, if they aren't there yet (all of them at once made Settings slow to open). */
    private void fill(int at) {
        if (filled.contains(at)) return;
        filling = at;
        reached = -1;
        build();
    }

    private boolean skipping() { return reached != filling; }

    private void open(int at) {
        fill(at);
        if (at == openAt) return;
        int was = openAt;
        openAt = at;
        for (int i : was < 0 ? new int[]{at} : new int[]{was, at}) { // only the two that change
            TextView t = (TextView) side.getChildAt(i);
            t.setBackground(Ui.pill(this, i == at ? Ui.tile(this, 15) : null, 15));
            t.setTypeface(i == at ? Ui.semibold() : Ui.medium());
            panes.getChildAt(i).setVisibility(i == at ? View.VISIBLE : View.GONE);
        }
        scroll.scrollTo(0, 0);
        View now = panes.getChildAt(at);
        now.setAlpha(0.3f);
        now.animate().alpha(1f).setDuration(220).start();
    }

    private TextView syncValue;

    /** Goes through every setting; only the rows of the section being filled in are made (the first time, also all the names). */
    private void build() {
        filled.add(filling);
        section("Accounts");
        final Prefs.Account cur = prefs.current();
        for (final Prefs.Account a : prefs.accounts()) {
            boolean isCur = cur != null && cur.id.equals(a.id);
            row(a.label(), isCur ? "✓  In use" : "Switch", isCur ? null : new Action() {
                public void run(TextView v) { switchTo(a.id); }
            });
        }
        TextView st = row("Subscription", "Checking…", null);
        if (st != null) statusValue = st;
        row("Add Account", "", new Action() {
            public void run(TextView v) {
                startActivity(new Intent(SettingsActivity.this, LoginActivity.class).putExtra("add", true));
            }
        });
        row("Edit This Account", "", new Action() {
            public void run(TextView v) {
                startActivity(new Intent(SettingsActivity.this, LoginActivity.class).putExtra("switch", true));
            }
        });
        if (cur != null) {
            row("Remove This Account", "", new Action() {
                public void run(TextView v) { confirmRemove(cur); }
            });
        }

        section("Sync");
        row("Sync With Your Other Devices", prefs.syncEnabled() ? "On" : "Off", new Action() {
            public void run(TextView v) {
                prefs.setSyncEnabled(!prefs.syncEnabled());
                v.setText(prefs.syncEnabled() ? "On" : "Off");
                if (syncValue != null) syncValue.setText(Sync.label(SettingsActivity.this));
                if (prefs.syncEnabled()) Sync.soon(300);
            }
        });
        TextView sy = row("Sync Now", Sync.label(this), new Action() {
            public void run(final TextView v) {
                if (!Sync.configured() || !prefs.syncEnabled()) return;
                v.setText("Syncing…");
                Sync.now(new Runnable() {
                    public void run() { v.setText(Sync.label(SettingsActivity.this)); }
                });
            }
        });
        if (sy != null) syncValue = sy;

        section("Appearance");
        row("Theme", prefs.darkTheme() ? "Dark" : "Light", new Action() {
            public void run(TextView v) {
                prefs.setDarkTheme(!prefs.darkTheme());
                restartHome();
            }
        });
        row("Live TV Preview", PREVIEW[prefs.previewMode()], new Action() {
            public void run(TextView v) {
                prefs.setPreviewMode((prefs.previewMode() + 1) % PREVIEW.length);
                v.setText(PREVIEW[prefs.previewMode()]);
            }
        });
        row("Film & Series Previews", HOME_PREVIEW[prefs.homePreviews()], new Action() {
            public void run(TextView v) {
                prefs.setHomePreviews((prefs.homePreviews() + 1) % HOME_PREVIEW.length);
                v.setText(HOME_PREVIEW[prefs.homePreviews()]);
            }
        });

        section("Hide What You Don't Watch");
        row("Countries & Languages", FilterSettings.countriesLabel(prefs), new Action() {
            public void run(TextView v) { FilterSettings.countries(SettingsActivity.this, prefs, v); }
        });
        row("Rename Categories", "Give categories your own names", new Action() {
            public void run(TextView v) { FilterSettings.rename(SettingsActivity.this, prefs); }
        });
        row("Hidden Categories", FilterSettings.hiddenLabel(prefs), new Action() {
            public void run(TextView v) { FilterSettings.hidden(SettingsActivity.this, prefs, v); }
        });

        section("Customise Home Screen");
        for (int i = 0; i < Prefs.HOME_KEYS.length; i++) {
            final String key = Prefs.HOME_KEYS[i];
            row(Prefs.HOME_NAMES[i], prefs.homeShows(key) ? "On" : "Off", new Action() {
                public void run(TextView v) {
                    prefs.setHomeShows(key, !prefs.homeShows(key));
                    v.setText(prefs.homeShows(key) ? "On" : "Off");
                }
            });
        }

        if (prefs.recBlockedCount() > 0) {
            row("Because You Watched", prefs.recBlockedCount() + " turned off  ·  Bring back", new Action() {
                public void run(TextView v) {
                    prefs.clearRecBlocks();
                    v.setText("All back on");
                }
            });
        }

        section("Subtitles");
        row("Size", SUB_SIZES[prefs.subtitleSize()], new Action() {
            public void run(TextView v) {
                prefs.setSubtitleSize((prefs.subtitleSize() + 1) % SUB_SIZES.length);
                v.setText(SUB_SIZES[prefs.subtitleSize()]);
                updateSample();
            }
        });
        row("Colour", PlayerActivity.SUB_COLOR_NAMES[prefs.subtitleColor()], new Action() {
            public void run(TextView v) {
                prefs.setSubtitleColor((prefs.subtitleColor() + 1) % PlayerActivity.SUB_COLORS.length);
                v.setText(PlayerActivity.SUB_COLOR_NAMES[prefs.subtitleColor()]);
                updateSample();
            }
        });
        row("Background", prefs.subtitleBackground() ? "On" : "Off", new Action() {
            public void run(TextView v) {
                prefs.setSubtitleBackground(!prefs.subtitleBackground());
                v.setText(prefs.subtitleBackground() ? "On" : "Off");
                updateSample();
            }
        });
        row("Background Opacity", PlayerActivity.SUB_OPACITY_NAMES[prefs.subtitleOpacity()], new Action() {
            public void run(TextView v) {
                prefs.setSubtitleOpacity((prefs.subtitleOpacity() + 1) % PlayerActivity.SUB_OPACITY_ALPHA.length);
                v.setText(PlayerActivity.SUB_OPACITY_NAMES[prefs.subtitleOpacity()]);
                if (!prefs.subtitleBackground()) {
                    Toast.makeText(SettingsActivity.this, "Turn Background on to see this", Toast.LENGTH_SHORT).show();
                }
                updateSample();
            }
        });
        addSample();

        section("Playback");
        row("Video Player", prefs.vlcBroken() ? "Android player (VLC crashed — select to retry)" : ENGINES[prefs.engineMode()], new Action() {
            public void run(TextView v) {
                if (prefs.vlcBroken()) {
                    prefs.setVlcBroken(false); // give VLC another go
                    prefs.raw().edit().putInt("vlc_crashes", 0).apply();
                } else {
                    prefs.setEngineMode((prefs.engineMode() + 1) % ENGINES.length);
                }
                v.setText(ENGINES[prefs.engineMode()]);
            }
        });
        final String crash = App.lastCrash(this);
        if (crash != null) {
            row("Last Error Report", "View", new Action() {
                public void run(TextView v) { showCrash(crash); }
            });
        }
        row("Remembered Player Choices", prefs.playerChoiceCount() == 0 ? "None" : prefs.playerChoiceCount() + "  ·  Reset", new Action() {
            public void run(TextView v) {
                prefs.clearPlayerChoices();
                v.setText("None");
                Toast.makeText(SettingsActivity.this, "Everything will use the default player again", Toast.LENGTH_SHORT).show();
            }
        });
        row("Live Stream Format", liveLabel(), new Action() {
            public void run(TextView v) {
                prefs.setLiveFormat("ts".equals(prefs.liveFormat()) ? "m3u8" : "ts");
                v.setText(liveLabel());
            }
        });
        row("Fix Frozen Video Automatically", prefs.autoRecover() ? "On" : "Off", new Action() {
            public void run(TextView v) {
                prefs.setAutoRecover(!prefs.autoRecover());
                v.setText(prefs.autoRecover() ? "On" : "Off");
            }
        });
        row("User Agent", prefs.userAgent(), new Action() {
            public void run(TextView v) { editUserAgent(v); }
        });

        section("Library");
        row("Refresh Automatically", refreshLabel(prefs.refreshHours()), new Action() {
            public void run(TextView v) {
                int i = 0;
                for (int k = 0; k < REFRESH_HOURS.length; k++) if (REFRESH_HOURS[k] == prefs.refreshHours()) i = k;
                prefs.setRefreshHours(REFRESH_HOURS[(i + 1) % REFRESH_HOURS.length]);
                v.setText(refreshLabel(prefs.refreshHours()));
            }
        });
        row("Refresh Now", lastUpdated(), new Action() {
            public void run(final TextView v) { refreshNow(v); }
        });
        row("Clear Watch History", "", new Action() {
            public void run(TextView v) {
                prefs.clearHistory();
                Toast.makeText(SettingsActivity.this, "Watch history cleared", Toast.LENGTH_SHORT).show();
            }
        });

        row("Show Tutorial", "Quick tour of the basics", new Action() {
            public void run(TextView v) {
                Coach.restart(SettingsActivity.this);
                restartHome();
            }
        });

        section("About");
        String ver = "";
        try {
            ver = getPackageManager().getPackageInfo(getPackageName(), 0).versionName;
        } catch (Exception ignored) {
        }
        row("Version", "YM Player " + ver, null);
        row("Pictures", ImageLoader.report(), null); // what went wrong if posters or logos don't show
        row("Previews", Preview.report(), null);
        row("Check for Updates", "Get the latest version", new Action() {
            public void run(TextView v) { Updater.check(SettingsActivity.this, true); }
        });
        row("What's New", "What changed in this version", new Action() {
            public void run(TextView v) { WhatsNew.show(SettingsActivity.this, WhatsNew.notes(SettingsActivity.this)); }
        });
        if (!skipping()) {
            TextView credit = Ui.medium(this, "Developed by Yousuf Miah", 16, Ui.TEXT2);
            credit.setGravity(Gravity.CENTER);
            credit.setPadding(0, Ui.dp(this, 22), 0, Ui.dp(this, 10));
            ((LinearLayout) list.getParent()).addView(credit, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        }
        named = true;
    }

    void showCrash(String text) {
        TextView t = Ui.text(this, text, 12, Ui.TEXT);
        t.setTypeface(android.graphics.Typeface.MONOSPACE);
        int p = Ui.dp(this, 20);
        t.setPadding(p, p, p, p);
        ScrollView sv = new ScrollView(this);
        sv.addView(t);
        new GlassDialog(this)
                .setTitle("Last error report")
                .setView(sv)
                .setPositiveButton("OK", null)
                .setNegativeButton("Delete report", new DialogInterface.OnClickListener() {
                    public void onClick(DialogInterface d, int w) { App.clearCrash(SettingsActivity.this); }
                })
                .show();
    }

    static final String[] ENGINES = {"Automatic — VLC for Live TV", "Android player for everything", "VLC for everything"};
    static final String[] PREVIEW = {"Off", "On (muted)", "On with sound"};
    static final int[] REFRESH_HOURS = {12, 24, 6, 0, -1};

    static String refreshLabel(int h) {
        if (h < 0) return "Only when I ask";
        if (h == 0) return "Every time the app opens";
        if (h == 24) return "Once a day";
        return "Every " + h + " hours";
    }

    private String lastUpdated() {
        long t = prefs.lastRefresh();
        if (t == 0) return "Not yet";
        java.text.SimpleDateFormat f = new java.text.SimpleDateFormat(
                android.text.format.DateUtils.isToday(t) ? "'Updated today at' HH:mm" : "'Updated' d MMM, HH:mm", java.util.Locale.UK);
        return f.format(new java.util.Date(t));
    }

    private void refreshNow(final TextView v) {
        if (Repo.isRefreshing()) return;
        v.setText("Updating…");
        final XtreamApi api = new XtreamApi(prefs);
        Async.run(new Async.Work<Boolean>() {
            public Boolean run() throws Exception {
                Repo.refreshAll(api, prefs);
                return true;
            }
        }, new Async.Done<Boolean>() {
            public void done(Boolean ok, Exception e) {
                if (isFinishing()) return;
                v.setText(e != null ? "Failed — " + Async.message(e) : lastUpdated());
            }
        });
    }

    private void switchTo(String id) {
        prefs.setCurrent(id);
        Repo.clear();
        ImageLoader.setUserAgent(prefs.userAgent());
        restartHome();
    }

    private void restartHome() {
        Intent i = new Intent(this, prefs.hasAccount() ? HomeActivity.class : LoginActivity.class);
        i.addFlags(Intent.FLAG_ACTIVITY_CLEAR_TASK | Intent.FLAG_ACTIVITY_NEW_TASK);
        startActivity(i);
        overridePendingTransition(android.R.anim.fade_in, android.R.anim.fade_out);
    }

    private void confirmRemove(final Prefs.Account a) {
        new GlassDialog(this)
                .setTitle("Remove " + a.label() + "?")
                .setMessage("Its favourites and watch history will be deleted from this device.")
                .setPositiveButton("Remove", new DialogInterface.OnClickListener() {
                    public void onClick(DialogInterface d, int w) {
                        Repo.deleteFiles(a.server, a.user);
                        prefs.removeAccount(a.id);
                        Repo.clear();
                        restartHome();
                    }
                })
                .setNegativeButton("Cancel", null)
                .show();
    }

    private TextView sample;

    /** A mock video frame showing how subtitles will look. */
    private void addSample() {
        if (skipping()) return;
        android.widget.FrameLayout frame = new android.widget.FrameLayout(this);
        frame.setBackground(new android.graphics.drawable.GradientDrawable(
                android.graphics.drawable.GradientDrawable.Orientation.TL_BR, new int[]{0xFF3B5B8C, 0xFF6C4A7E, 0xFFB0705A}));
        frame.setClipToOutline(true);
        frame.setOutlineProvider(android.view.ViewOutlineProvider.BACKGROUND);
        ((android.graphics.drawable.GradientDrawable) frame.getBackground()).setCornerRadius(Ui.dp(this, 12));
        sample = Ui.text(this, "This is how your subtitles will look.", 22, 0xFFFFFFFF);
        sample.setTypeface(Ui.semibold());
        sample.setPadding(Ui.dp(this, 10), Ui.dp(this, 4), Ui.dp(this, 10), Ui.dp(this, 4));
        android.widget.FrameLayout.LayoutParams sp = new android.widget.FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.BOTTOM | Gravity.CENTER_HORIZONTAL);
        sp.bottomMargin = Ui.dp(this, 22);
        frame.addView(sample, sp);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, Ui.dp(this, 170));
        lp.topMargin = Ui.dp(this, 6);
        lp.bottomMargin = Ui.dp(this, 6);
        lp.leftMargin = lp.rightMargin = Ui.dp(this, 6);
        list.addView(frame, lp);
        updateSample();
    }

    private void updateSample() {
        if (sample == null) return;
        float[] sizes = {19, 23, 28, 34};
        sample.setTextSize(android.util.TypedValue.COMPLEX_UNIT_PX, Ui.sp(this, sizes[prefs.subtitleSize()]));
        sample.setTextColor(PlayerActivity.SUB_COLORS[prefs.subtitleColor()]);
        if (prefs.subtitleBackground()) {
            sample.setBackgroundColor(PlayerActivity.SUB_OPACITY_ALPHA[prefs.subtitleOpacity()] << 24);
            sample.setShadowLayer(0, 0, 0, 0);
        } else {
            sample.setBackgroundColor(0);
            sample.setShadowLayer(Ui.dp(this, 4), 0, Ui.dp(this, 1), 0xE6000000);
        }
    }

    private String liveLabel() {
        return "ts".equals(prefs.liveFormat()) ? "MPEG-TS" : "HLS";
    }

    private void section(String name) {
        final int at = ++reached;
        if (named) {
            list = (LinearLayout) ((LinearLayout) panes.getChildAt(at)).getChildAt(1);
            return;
        }
        final TextView t = Ui.oneLine(Ui.medium(this, name, 17, Ui.TEXT));
        t.setTextColor(Ui.focusText(Ui.TEXT));
        t.setPadding(Ui.dp(this, 16), Ui.dp(this, 13), Ui.dp(this, 16), Ui.dp(this, 13));
        t.setFocusable(true);
        t.setId(View.generateViewId());
        t.setOnFocusChangeListener(new View.OnFocusChangeListener() {
            public void onFocusChange(View v, boolean has) { if (has) open(at); }
        });
        t.setOnClickListener(new View.OnClickListener() { // OK: into its settings
            public void onClick(View v) { firstRow(at); }
        });
        t.setOnKeyListener(new View.OnKeyListener() {
            public boolean onKey(View v, int code, android.view.KeyEvent e) {
                if (code != android.view.KeyEvent.KEYCODE_DPAD_RIGHT) return false;
                if (e.getAction() == android.view.KeyEvent.ACTION_DOWN) firstRow(at);
                return true;
            }
        });
        side.addView(t, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        LinearLayout pane = new LinearLayout(this);
        pane.setOrientation(LinearLayout.VERTICAL);
        pane.setClipChildren(false);
        TextView h = Ui.title(this, name, 25);
        h.setPadding(Ui.dp(this, 10), Ui.dp(this, 4), 0, Ui.dp(this, 14));
        pane.addView(h);
        list = new LinearLayout(this);
        list.setOrientation(LinearLayout.VERTICAL);
        list.setClipChildren(false);
        list.setBackground(Ui.glass(this, 22));
        int p = Ui.dp(this, 6);
        list.setPadding(p, p, p, p);
        pane.addView(list, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        pane.setVisibility(View.GONE);
        panes.addView(pane, new android.widget.FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
    }

    private void firstRow(int at) {
        fill(at);
        LinearLayout rows = (LinearLayout) ((LinearLayout) panes.getChildAt(at)).getChildAt(1);
        for (int i = 0; i < rows.getChildCount(); i++) {
            if (rows.getChildAt(i).isFocusable()) { rows.getChildAt(i).requestFocus(); return; }
        }
    }

    /** A line about what a setting does, for the ones whose name doesn't say it all. */
    private static String about(String label) {
        switch (label) {
            case "Sync With Your Other Devices": return "Favourites, history and where you were, encrypted on this device";
            case "Live TV Preview": return "Plays the channel in the panel beside the list";
            case "Film & Series Previews": return "Home cards widen and play as you stop on them";
            case "Countries & Languages": return "Choose which ones you want to see";
            case "Video Player": return "What plays your films, series and channels";
            case "Live Stream Format": return "Try the other one if channels won't start";
            case "Fix Frozen Video Automatically": return "Reconnects when the picture stops";
            case "User Agent": return "How the app introduces itself to your provider";
            case "Refresh Automatically": return "How often new films and series are looked for";
            default: return null;
        }
    }

    /** A setting's value on the right: words, or a switch for things that are simply on or off. */
    static final class Value extends TextView {
        private boolean sw, hot;
        private float at = -1;
        private android.animation.ValueAnimator slide;
        private final android.graphics.Paint paint = new android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG);

        Value(android.content.Context c) { super(c); }

        void asSwitch() { sw = true; at = on() ? 1 : 0; requestLayout(); }

        void setHot(boolean h) { hot = h; invalidate(); }

        private boolean on() { return "On".contentEquals(getText()); }

        @Override
        protected void onTextChanged(CharSequence s, int a, int b, int c) {
            super.onTextChanged(s, a, b, c);
            if (!sw) return;
            if (slide != null) slide.cancel();
            slide = android.animation.ValueAnimator.ofFloat(at, on() ? 1 : 0);
            slide.setDuration(200);
            slide.addUpdateListener(new android.animation.ValueAnimator.AnimatorUpdateListener() {
                public void onAnimationUpdate(android.animation.ValueAnimator v) { at = (Float) v.getAnimatedValue(); invalidate(); }
            });
            slide.start();
        }

        @Override
        protected void onMeasure(int w, int h) {
            if (sw) setMeasuredDimension(Ui.dp(getContext(), 52), Ui.dp(getContext(), 30));
            else super.onMeasure(w, h);
        }

        @Override
        protected void onDraw(android.graphics.Canvas c) {
            if (!sw) { super.onDraw(c); return; }
            float w = getWidth(), h = getHeight(), r = h / 2f, k = r - Ui.dp(getContext(), 3);
            paint.setColor(Ambient.mix(hot ? 0xFFA9A9B4 : Ui.DARK ? 0xFF5A5B70 : 0xFFC2C2CC, 0xFF34C759, at));
            c.drawRoundRect(0, 0, w, h, r, r, paint);
            paint.setColor(0xFFFFFFFF);
            c.drawCircle(r + (w - 2 * r) * at, r, k, paint);
        }
    }

    private TextView row(final String label, String value, final Action action) {
        if (skipping()) return null;
        final LinearLayout r = new LinearLayout(this);
        r.setOrientation(LinearLayout.HORIZONTAL);
        r.setGravity(Gravity.CENTER_VERTICAL);
        int p = Ui.dp(this, 18);
        r.setPadding(p, Ui.dp(this, 15), p, Ui.dp(this, 15));
        LinearLayout names = new LinearLayout(this);
        names.setOrientation(LinearLayout.VERTICAL);
        final TextView l = Ui.medium(this, label, 18, Ui.TEXT);
        names.addView(l);
        String more = about(label);
        final TextView d = more == null ? null : Ui.oneLine(Ui.text(this, more, 13, Ui.TEXT2));
        if (d != null) { d.setPadding(0, Ui.dp(this, 3), 0, 0); names.addView(d); }
        final Value v = new Value(this);
        v.setTextSize(android.util.TypedValue.COMPLEX_UNIT_PX, Ui.sp(this, 16));
        v.setTypeface(Ui.medium());
        v.setIncludeFontPadding(false);
        v.setLineSpacing(0, 1.15f);
        v.setTextColor(Ui.TEXT2);
        v.setGravity(Gravity.END);
        Ui.lines(v, 2);
        v.setText(value);
        boolean onOff = action != null && ("On".equals(value) || "Off".equals(value)) && !label.endsWith("Preview") && !label.endsWith("Previews") && !label.equals("Sync Now");
        r.addView(names, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        if (onOff) {
            r.addView(new View(this), new LinearLayout.LayoutParams(0, 1, 1));
            v.asSwitch();
            r.addView(v, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        } else {
            LinearLayout.LayoutParams vlp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1);
            vlp.leftMargin = Ui.dp(this, 24);
            r.addView(v, vlp);
        }
        final TextView more2 = action == null || onOff ? null : Ui.medium(this, "›", 20, Ui.TEXT2);
        if (more2 != null) { more2.setPadding(Ui.dp(this, 10), 0, 0, Ui.dp(this, 3)); r.addView(more2); }
        if (action != null) {
            r.setFocusable(true);
            r.setBackground(Ui.pill(this, null, 17));
            r.setOnFocusChangeListener(new View.OnFocusChangeListener() {
                public void onFocusChange(View view, boolean has) {
                    l.setTextColor(has ? Ui.ON_FOCUS : Ui.TEXT);
                    if (d != null) d.setTextColor(has ? Ui.ON_FOCUS2 : Ui.TEXT2);
                    v.setTextColor(has ? Ui.ON_FOCUS2 : Ui.TEXT2);
                    v.setHot(has);
                    if (more2 != null) more2.setTextColor(has ? Ui.ON_FOCUS2 : Ui.TEXT2);
                }
            });
            r.setOnClickListener(new View.OnClickListener() {
                public void onClick(View view) { action.run(v); }
            });
            r.setOnKeyListener(new View.OnKeyListener() { // back to the sections
                public boolean onKey(View view, int code, android.view.KeyEvent e) {
                    if (code != android.view.KeyEvent.KEYCODE_DPAD_LEFT) return false;
                    if (e.getAction() == android.view.KeyEvent.ACTION_DOWN) side.getChildAt(openAt).requestFocus();
                    return true;
                }
            });
        }
        list.addView(r, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        return v;
    }

    private void loadStatus() {
        final XtreamApi api = new XtreamApi(prefs);
        Async.run(new Async.Work<JSONObject>() {
            public JSONObject run() throws Exception { return api.login(); }
        }, new Async.Done<JSONObject>() {
            public void done(JSONObject r, Exception e) {
                if (isFinishing()) return;
                statusValue.setText(e != null ? "Offline — " + Async.message(e) : XtreamApi.describeAccount(r).replace("Status: ", ""));
            }
        });
    }

    private void editUserAgent(final TextView value) {
        final EditText e = Ui.input(this, "", InputType.TYPE_CLASS_TEXT);
        e.setText(prefs.userAgent());
        new GlassDialog(this)
                .setTitle("User Agent")
                .setMessage("Some providers only allow certain apps. Try IPTVSmartersPlayer or VLC/3.0.20 if streams fail.")
                .setView(e)
                .setPositiveButton("Save", new DialogInterface.OnClickListener() {
                    public void onClick(DialogInterface d, int w) {
                        prefs.setUserAgent(e.getText().toString().trim());
                        ImageLoader.setUserAgent(prefs.userAgent());
                        value.setText(prefs.userAgent());
                    }
                })
                .setNeutralButton("Default", new DialogInterface.OnClickListener() {
                    public void onClick(DialogInterface d, int w) {
                        prefs.setUserAgent(Prefs.DEFAULT_UA);
                        ImageLoader.setUserAgent(Prefs.DEFAULT_UA);
                        value.setText(prefs.userAgent());
                    }
                })
                .setNegativeButton("Cancel", null)
                .show();
    }

    @Override
    public void onBackPressed() {
        View f = getCurrentFocus();
        if (f != null && f.getParent() instanceof View && ((View) f.getParent()).getParent() instanceof View
                && ((View) ((View) f.getParent()).getParent()).getParent() == panes) { // from a setting: to its section
            side.getChildAt(openAt).requestFocus();
            return;
        }
        TopBar.back(this);
    }
}
