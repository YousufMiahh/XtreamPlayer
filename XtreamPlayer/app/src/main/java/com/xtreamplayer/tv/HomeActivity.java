package com.xtreamplayer.tv;

import android.app.Activity;
import android.os.Bundle;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import java.util.List;

/** Home: shelves of Continue Watching, recent and favourite channels, favourites and new arrivals. */
public class HomeActivity extends Screen {
    private Prefs prefs;
    private XtreamApi api;
    private LinearLayout localRows, remoteRows;
    private TextView empty;
    private boolean resumedOnce;
    private List<Item> newMovies, newSeries, topMovies, topSeries;
    private List<Recs.Row> recRows;
    private String topSig = "";
    private static final long TOP10_EVERY = 60 * 60_000L;
    private final Runnable top10Tick = new Runnable() {
        public void run() {
            loadTop10();
            Async.MAIN.postDelayed(this, TOP10_EVERY);
        }
    };

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        Ui.init(this);
        prefs = new Prefs(this);
        api = new XtreamApi(prefs);
        ImageLoader.setUserAgent(prefs.userAgent());

        FrameLayout root = new FrameLayout(this);
        Ambient.install(this, Ambient.HOME);
        LinearLayout col = new LinearLayout(this);
        col.setOrientation(LinearLayout.VERTICAL);
        col.setClipChildren(false);
        col.setPadding(0, 0, 0, Ui.dp(this, 48));
        topBar = TopBar.build(this, TopBar.HOME);
        col.addView(topBar);

        localRows = new LinearLayout(this);
        localRows.setOrientation(LinearLayout.VERTICAL);
        localRows.setClipChildren(false);
        remoteRows = new LinearLayout(this);
        remoteRows.setOrientation(LinearLayout.VERTICAL);
        remoteRows.setClipChildren(false);
        col.addView(localRows);
        col.addView(remoteRows);

        empty = Ui.text(this, "", 18, Ui.TEXT2);
        empty.setGravity(Gravity.CENTER);
        empty.setPadding(0, Ui.dp(this, 80), 0, 0);
        col.addView(empty, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        HomePeek.Page page = new HomePeek.Page(this, col); // slides up and down in one piece, as the rows do sideways
        big = page.over;
        root.addView(page, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        setContentView(root);
        peek = new HomePeek(this, prefs, api, page, topBar);
        root.getViewTreeObserver().addOnGlobalFocusChangeListener(new android.view.ViewTreeObserver.OnGlobalFocusChangeListener() {
            public void onGlobalFocusChanged(View old, View now) {
                fillRows();
                if (!remoteWaiting || now == null || isInside(now, remoteRows)) return;
                Async.MAIN.post(new Runnable() { public void run() { if (remoteWaiting && !isFinishing()) rowsArrived(); } });
            }
        });

        buildLocalRows();
        Async.whenQuiet(new Runnable() { public void run() { if (!isFinishing()) Ui.warm(HomeActivity.this); } });
        startLibrary();
        showCrashNotice();
        focusFirstCard();
        Async.MAIN.postDelayed(new Runnable() { // once the rows have filled in
            public void run() {
                if (isFinishing()) return;
                Coach.offer(HomeActivity.this, true, new Runnable() { public void run() { homeTour(); } });
            }
        }, 1500);
        // What's New after an update, then a check for a newer version on GitHub (every launch;
        // after the What's New is closed, and never over the tutorial)
        final Runnable checkUpdate = new Runnable() {
            int tries;
            public void run() {
                if (isFinishing()) return;
                if (Coach.showing(HomeActivity.this) && tries++ < 60) { Async.MAIN.postDelayed(this, 5000); return; }
                Updater.check(HomeActivity.this, false);
            }
        };
        Async.MAIN.postDelayed(new Runnable() {
            public void run() {
                if (isFinishing()) return;
                if (Coach.showing(HomeActivity.this)) { checkUpdate.run(); return; }
                if (!WhatsNew.maybeShow(HomeActivity.this, checkUpdate)) checkUpdate.run();
            }
        }, 3000);
    }

    private View topBar, big;

    /** ▼ from the top bar: the first row, on the card in its first place. */
    @Override
    public boolean dispatchKeyEvent(android.view.KeyEvent e) {
        if (e.getAction() == android.view.KeyEvent.ACTION_DOWN && e.getKeyCode() == android.view.KeyEvent.KEYCODE_DPAD_DOWN && TopBar.tabFocused(this)) {
            java.util.List<Cards.SlotRow> l = allRows();
            if (!l.isEmpty()) {
                Async.keyPressed();
                l.get(0).start();
                if (l.get(0).chosen() != null) l.get(0).chosen().requestFocus();
                return true;
            }
        }
        return super.dispatchKeyEvent(e);
    }
    private HomePeek peek;

    /** However Home comes up, something is always highlighted. */
    @Override
    public void onWindowFocusChanged(boolean has) {
        super.onWindowFocusChanged(has);
        if (has && getCurrentFocus() == null) focusFirstCard();
        if (has && peek != null) peek.wake();
    }

    @Override
    protected void onPause() {
        Sync.removeListener(synced);
        super.onPause();
        if (peek != null) peek.pause();
    }

    @Override
    protected void onDestroy() {
        if (peek != null) peek.release();
        super.onDestroy();
    }

    /** Quick-start tips for Home (Settings → Show Tutorial runs them again). */
    private void homeTour() {
        View rows = localRows.getChildCount() > 0 ? localRows.getChildAt(0) : remoteRows.getChildCount() > 0 ? remoteRows.getChildAt(0) : null;
        Coach.show(this, "home", true,
                new Coach.Step(topBar, "Getting around",
                        "Move along the top bar to switch between Home, Live TV, Movies, Series, Search and Settings. Just pause on one and it opens."),
                new Coach.Step(rows, "Your Home screen",
                        "Continue Watching, Recent Channels, your favourites and the UK Top 10 all live here. "
                                + (Ui.hasMenuKey() ? "Press ☰ (or hold OK)" : "Hold OK") + " on a card to favourite it, or to remove it from Continue Watching."),
                new Coach.Step(null, "Make it yours",
                        "In Settings you can choose which rows Home shows, hide countries and categories you never watch, "
                                + "change subtitle style and switch accounts. You can watch this tour again from Settings too."));
    }

    /** After a crash: explain what happened and show the report (so it can be photographed and sent). */
    private void showCrashNotice() {
        boolean vlc = prefs.takeVlcBrokenNotice();
        boolean fresh = App.crashIsNew(this);
        final String crash = fresh || vlc ? App.lastCrash(this) : null;
        if (!vlc && crash == null) return;
        String msg = vlc
                ? "The VLC player stopped the app on this TV, so YM Player has switched to the Android player for now. "
                  + "You can try VLC again in Settings → Playback → Video Player."
                : "YM Player closed unexpectedly last time. Here's the error report — a photo of it helps fix the problem.";
        GlassDialog b = new GlassDialog(this)
                .setTitle(vlc ? "Switched to the Android player" : "Sorry about that")
                .setMessage(msg)
                .setPositiveButton("OK", null);
        if (crash != null) {
            b.setNeutralButton("Show error report", new android.content.DialogInterface.OnClickListener() {
                public void onClick(android.content.DialogInterface d, int w) {
                    TextView t = Ui.text(HomeActivity.this, crash, 12, Ui.TEXT);
                    t.setTypeface(android.graphics.Typeface.MONOSPACE);
                    int p = Ui.dp(HomeActivity.this, 20);
                    t.setPadding(p, p, p, p);
                    ScrollView sv = new ScrollView(HomeActivity.this);
                    sv.addView(t);
                    new GlassDialog(HomeActivity.this)
                            .setTitle("Error report").setView(sv).setPositiveButton("OK", null).show();
                }
            });
        }
        b.show();
    }

    /** Loads the saved library (instant) and refreshes it in the background when it's due. */
    private void startLibrary() {
        Repo.onUpdated = new Runnable() { // Movies/Series finished in the background: refresh the rows
            public void run() { if (!isFinishing()) { loadNewArrivals(); loadTop10(); loadRecs(); } }
        };
        if (Repo.isRefreshing()) { // setup is still finishing Movies & Series
            loadNewArrivals();
            return;
        }
        if (Repo.isDue(prefs) && !Repo.hasLibrary(api)) {
            // First run for this account: download everything once, then fill the rows.
            if (localRows.getChildCount() == 0) {
                empty.setText("Getting your channels, movies and series ready…\nThis only takes a while the first time.");
                empty.setVisibility(View.VISIBLE);
            }
            Async.run(new Async.Work<Boolean>() {
                public Boolean run() throws Exception {
                    Repo.refreshAll(api, prefs);
                    return true;
                }
            }, new Async.Done<Boolean>() {
                public void done(Boolean ok, Exception e) {
                    if (isFinishing()) return;
                    loadNewArrivals();
                }
            });
        } else {
            loadNewArrivals();
            Repo.preload(api);
            Repo.refreshIfDue(api, prefs, new Runnable() {
                public void run() {
                    if (!isFinishing()) loadNewArrivals();
                }
            });
        }
    }

    @Override
    protected void onResume() {
        super.onResume();
        if (peek != null) peek.resume();
        if (resumedOnce) {
            View f = getCurrentFocus();
            boolean inLocal = f != null && isInside(f, localRows);
            // Only if something has changed: making a couple of hundred cards again each time you
            // came back to Home is what made it land with a stutter
            String now = shownSig();
            if (remoteWaiting || !now.equals(remoteSig)) rebuildRemoteKeepingPlace();
            if (now.equals(localSig)) inLocal = false; // still there, and still focused
            else buildLocalRows();
            if (inLocal || getCurrentFocus() == null) focusFirstCard();
        }
        resumedOnce = true;
        TopBar.onHomeResumed(this, localRows, remoteRows, empty, big);
        Sync.addListener(synced);
    }

    /** Another device changed something (Continue Watching, favourites…): show it, keeping your place. */
    private final Sync.Listener synced = new Sync.Listener() {
        public void changed() {
            if (isFinishing()) return;
            refreshKeepingPlace(getCurrentFocus());
            if (peek != null) peek.look();
        }
    };

    private boolean isInside(View v, View parent) {
        for (Object p = v; p instanceof View; p = ((View) p).getParent()) if (p == parent) return true;
        return false;
    }

    private final Cards.OnPick pick = new Cards.OnPick() {
        public void pick(Item it, View card) {
            List<Item> siblings = null;
            if (Item.LIVE.equals(it.type)) {
                for (List<Item> l : new List[]{prefs.history(true), prefs.favs(Item.LIVE)}) {
                    for (Item x : l) if (x.key().equals(it.key())) { siblings = l; break; }
                    if (siblings != null) break;
                }
            }
            Open.item(HomeActivity.this, it, siblings);
        }
    };

    private final Cards.OnMenu favMenu = new Cards.OnMenu() {
        public void menu(Item it, final View card) {
            if (Item.LIVE.equals(it.type)) { // channels: straight in / out of favourites
                Open.toggleFav(HomeActivity.this, prefs, it);
                refreshKeepingPlace(card);
                return;
            }
            ItemMenu.show(HomeActivity.this, prefs, it, null, new Runnable() {
                public void run() { refreshKeepingPlace(card); }
            });
        }
    };

    /** Menu (☰ / hold OK) on a Continue Watching or Queue card: the options for it. */
    private final Cards.OnMenu removeMenu = new Cards.OnMenu() {
        public void menu(final Item it, final View card) {
            ItemMenu.show(HomeActivity.this, prefs, it, null, new Runnable() {
                public void run() { refreshKeepingPlace(card); }
            });
        }
    };

    /** Rebuild the rows straight away (e.g. a favourite was removed) and keep focus near where it was. */
    private void refreshKeepingPlace(View card) {
        String shelfTitle = null;
        int shelfIndex = -1, cardIndex = 0;
        if (card != null && card.getParent() instanceof ViewGroup) {
            ViewGroup row = (ViewGroup) card.getParent();
            cardIndex = row.indexOfChild(card);
            View box = row.getParent() instanceof View ? (View) ((View) row.getParent()).getParent() : null;
            if (box instanceof ViewGroup && box.getParent() == localRows) {
                shelfIndex = localRows.indexOfChild(box);
                View t = ((ViewGroup) box).getChildAt(0);
                if (t instanceof TextView) shelfTitle = ((TextView) t).getText().toString();
            }
        }
        buildLocalRows();
        if (shelfIndex < 0) return;
        // Same shelf if it still exists, otherwise the one that moved into its place
        ViewGroup target = null;
        for (int i = 0; i < localRows.getChildCount(); i++) {
            View t = ((ViewGroup) localRows.getChildAt(i)).getChildAt(0);
            if (t instanceof TextView && ((TextView) t).getText().toString().equals(shelfTitle)) target = (ViewGroup) localRows.getChildAt(i);
        }
        if (target == null && localRows.getChildCount() > 0) {
            target = (ViewGroup) localRows.getChildAt(Math.min(shelfIndex, localRows.getChildCount() - 1));
            cardIndex = 0;
        }
        if (target == null) {
            focusFirstCard();
            return;
        }
        ViewGroup row = (ViewGroup) ((ViewGroup) target.getChildAt(1)).getChildAt(0);
        Cards.fillTo(row, card != null && card.getTag() instanceof Item ? ((Item) card.getTag()).key() : null, cardIndex + 1);
        if (row.getChildCount() == 0) return;
        View same = null;
        if (card != null && card.getTag() instanceof Item) same = cardFor(row, ((Item) card.getTag()).key());
        (same != null ? same : row.getChildAt(Math.min(cardIndex, row.getChildCount() - 1))).requestFocus();
    }

    private static View cardFor(ViewGroup row, String key) {
        for (int i = 0; i < row.getChildCount(); i++) {
            Object t = row.getChildAt(i).getTag();
            if (t instanceof Item && ((Item) t).key().equals(key)) return row.getChildAt(i);
        }
        return null;
    }

    private boolean remoteWaiting, arriving;

    /**
     * New rows have arrived in the background. Never swapped while you're on one of them (that lost
     * your place and stopped the preview): they go in as soon as you leave those rows.
     */
    private void rowsArrived() {
        if (Async.busy()) { // not while you're moving about
            if (arriving) return;
            arriving = true;
            Async.whenQuiet(new Runnable() { public void run() { arriving = false; if (!isFinishing()) rowsArrived(); } });
            return;
        }
        View f = getCurrentFocus();
        if (f != null && isInside(f, remoteRows)) { remoteWaiting = true; return; }
        remoteWaiting = false;
        buildRemoteRows();
        if (getCurrentFocus() == null) focusFirstCard();
    }

    /** Rebuilds the rows below your own (coming back to Home), staying on the same card. */
    private void rebuildRemoteKeepingPlace() {
        View f = getCurrentFocus();
        String title = null, key = null;
        if (f != null && isInside(f, remoteRows) && f.getTag() instanceof Item) {
            key = ((Item) f.getTag()).key();
            for (int i = 0; i < remoteRows.getChildCount(); i++) {
                if (isInside(f, remoteRows.getChildAt(i))) title = shelfTitle(remoteRows.getChildAt(i));
            }
        }
        remoteWaiting = false;
        buildRemoteRows();
        if (key == null) return;
        for (int i = 0; i < remoteRows.getChildCount(); i++) {
            ViewGroup shelf = (ViewGroup) remoteRows.getChildAt(i);
            if (!shelfTitle(shelf).equals(title)) continue;
            ViewGroup row = (ViewGroup) ((ViewGroup) shelf.getChildAt(1)).getChildAt(0);
            Cards.fillTo(row, key, 1);
            View same = cardFor(row, key);
            if (same != null) { same.requestFocus(); return; }
        }
        focusFirstCard();
    }

    private static String shelfTitle(View shelf) {
        View t = ((ViewGroup) shelf).getChildAt(0);
        return t instanceof TextView ? ((TextView) t).getText().toString() : "";
    }

    // The rows' titles and places come first, then the cards: straight away for the first rows, then
    // for the ones next to the row you're on, then the rest whenever the remote is left alone

    private java.util.List<Cards.SlotRow> allRows() {
        java.util.List<Cards.SlotRow> l = new java.util.ArrayList<>();
        for (LinearLayout g : new LinearLayout[]{localRows, remoteRows}) for (int i = 0; i < g.getChildCount(); i++) {
            Cards.SlotRow r = Cards.rowOf(g.getChildAt(i));
            if (r != null) l.add(r);
        }
        return l;
    }

    private void startRows() {
        java.util.List<Cards.SlotRow> l = allRows();
        for (int i = 0; i < Math.min(3, l.size()); i++) l.get(i).start();
        fillRows();
    }

    private void fillRows() {
        Async.MAIN.removeCallbacks(filler);
        Async.MAIN.post(filler);
    }

    private final Runnable filler = new Runnable() {
        public void run() {
            if (isFinishing()) return;
            java.util.List<Cards.SlotRow> l = allRows();
            int at = 0, best = -1;
            for (int i = 0; i < l.size(); i++) if (l.get(i).hasFocus()) at = i;
            for (int i = 0; i < l.size(); i++) if (!l.get(i).started() && (best < 0 || Math.abs(i - at) < Math.abs(best - at))) best = i;
            if (best < 0) return;
            boolean near = Math.abs(best - at) <= 2;
            if (near || !Async.busy()) l.get(best).more(near ? 4 : 2);
            Async.MAIN.postDelayed(this, near ? 16 : Async.busy() ? 200 : 40);
        }
    };

    private String localSig, remoteSig;

    /** Everything the rows depend on besides the lists themselves: history, favourites, settings, what's hidden. */
    private String shownSig() { return prefs.raw().getAll().hashCode() + ":" + Filters.version(); }

    private void buildLocalRows() {
        localSig = shownSig();
        localRows.removeAllViews();
        List<Item> cw = prefs.homeShows("continue") ? prefs.continueWatching() : new java.util.ArrayList<Item>();
        if (!cw.isEmpty()) {
            LinearLayout shelf = Cards.shelf(this, "Continue Watching", cw, Cards.Shape.LANDSCAPE, prefs, pick, removeMenu);
            ((TextView) shelf.getChildAt(0)).setText(Cards.titleWithMenuHint(this, "Continue Watching", "for options"));
            localRows.addView(shelf);
        }
        List<Item> q = prefs.queue();
        if (!q.isEmpty()) {
            LinearLayout shelf = Cards.shelf(this, "Your Queue", q, Cards.Shape.LANDSCAPE, prefs, pick, removeMenu);
            ((TextView) shelf.getChildAt(0)).setText(Cards.titleWithMenuHint(this, "Your Queue", "for options"));
            localRows.addView(shelf);
        }
        List<Item> recent = prefs.homeShows("recent") ? limit(prefs.history(true), 20) : null;
        if (recent != null && !recent.isEmpty()) { // ☰ / hold OK: favourite, or take it off the list
            LinearLayout shelf = Cards.shelf(this, "Recent Channels", recent, Cards.Shape.CHANNEL, prefs, pick, removeMenu);
            ((TextView) shelf.getChildAt(0)).setText(Cards.titleWithMenuHint(this, "Recent Channels", "for options"));
            localRows.addView(shelf);
        }
        if (prefs.homeShows("fav_live")) add(localRows, "Favourite Channels", prefs.favs(Item.LIVE), Cards.Shape.CHANNEL);
        if (prefs.homeShows("fav_movie")) add(localRows, "Favourite Movies", prefs.favs(Item.MOVIE), Cards.Shape.POSTER);
        if (prefs.homeShows("fav_series")) add(localRows, "Favourite Series", prefs.favs(Item.SERIES), Cards.Shape.POSTER);
        startRows();
        updateEmpty();
        if (peek != null) peek.look();
    }

    private void buildRemoteRows() {
        remoteSig = shownSig();
        remoteRows.removeAllViews();
        if (prefs.homeShows("top_movies")) add(remoteRows, "Top 10 Movies on Netflix UK", topMovies, Cards.Shape.POSTER);
        if (prefs.homeShows("top_series")) add(remoteRows, "Top 10 Series on Netflix UK", topSeries, Cards.Shape.POSTER);
        if (recRows != null && prefs.homeShows("recommended")) for (final Recs.Row r : recRows) {
            if (r.items == null || r.items.isEmpty()) continue;
            if (r.sourceKey != null && prefs.recBlocked(r.sourceKey)) continue;
            Cards.OnMenu m = r.sourceKey == null ? favMenu : new Cards.OnMenu() {
                public void menu(Item it, View card) { recMenu(r, it, card); }
            };
            LinearLayout shelf = Cards.shelf(this, r.title, r.items, Cards.Shape.HOME_POSTER, prefs, pick, m);
            if (r.sourceKey != null) ((TextView) shelf.getChildAt(0)).setText(Cards.titleWithMenuHint(this, r.title, "for options"));
            remoteRows.addView(shelf);
        }
        if (newMovies != null && prefs.homeShows("new_movies")) add(remoteRows, "Recently Added Movies", newMovies, Cards.Shape.POSTER);
        if (newSeries != null && prefs.homeShows("new_series")) add(remoteRows, "Recently Added Series", newSeries, Cards.Shape.POSTER);
        startRows();
        updateEmpty();
        if (peek != null) peek.look();
    }

    /** Hold OK on a "Because you watched" card: this title's options, or stop basing rows on that one. */
    private void recMenu(final Recs.Row r, final Item it, final View card) {
        String[] opts = {"Options for " + it.name + "…", "Don't recommend based on " + r.sourceName};
        new GlassDialog(this)
                .setTitle(r.title)
                .setItems(opts, new android.content.DialogInterface.OnClickListener() {
                    public void onClick(android.content.DialogInterface d, int which) {
                        if (which == 0) { favMenu.menu(it, card); return; }
                        prefs.blockRec(r.sourceKey);
                        android.widget.Toast.makeText(HomeActivity.this, "You won't see recommendations based on " + r.sourceName, android.widget.Toast.LENGTH_SHORT).show();
                        boolean inRemote = isInside(card, remoteRows);
                        buildRemoteRows();
                        if (inRemote) focusFirstCard();
                        recSig = null;
                        loadRecs(); // the next thing you watched takes its place
                    }
                })
                .show();
    }

    private void add(LinearLayout parent, String title, List<Item> items, Cards.Shape shape) {
        if (items == null || items.isEmpty()) return;
        if (shape == Cards.Shape.POSTER) shape = Cards.Shape.HOME_POSTER; // Home's posters are big, like Netflix
        parent.addView(Cards.shelf(this, title, items, shape, prefs, pick, favMenu));
    }

    private void updateEmpty() {
        boolean none = localRows.getChildCount() == 0 && remoteRows.getChildCount() == 0;
        empty.setText(none ? "Welcome to YM Player\nPick Live TV, Movies or Series above to get started." : "");
        empty.setVisibility(none ? View.VISIBLE : View.GONE);
    }

    private static List<Item> limit(List<Item> l, int n) {
        return l.size() > n ? l.subList(0, n) : l;
    }

    /** Newest 24, leaving out hidden categories and countries. */
    private List<Item> recent(String type) throws java.io.IOException {
        List<Item> l = Filters.items(api, prefs, type, Repo.recentlyAdded(api, type, 300));
        return l.size() > 24 ? new java.util.ArrayList<>(l.subList(0, 24)) : l;
    }

    private void loadNewArrivals() {
        Async.run(new Async.Work<List<Item>>() {
            public List<Item> run() throws Exception { return recent(Item.MOVIE); }
        }, new Async.Done<List<Item>>() {
            public void done(List<Item> r, Exception e) {
                if (isFinishing()) return;
                if (r != null) newMovies = r;
                rowsArrived();
                Async.run(new Async.Work<List<Item>>() {
                    public List<Item> run() throws Exception { return recent(Item.SERIES); }
                }, new Async.Done<List<Item>>() {
                    public void done(List<Item> r2, Exception e2) {
                        if (isFinishing()) return;
                        if (r2 != null) newSeries = r2;
                        rowsArrived();
                    }
                });
            }
        });
    }

    /** Netflix UK Top 10, matched to this provider's library. Checked hourly; only rebuilds the rows if it changed. */
    private void loadTop10() {
        Async.runOn(Top10.WORKER, new Async.Work<List<Item>[]>() {
            @SuppressWarnings("unchecked")
            public List<Item>[] run() throws Exception {
                Async.giveWay();
                Top10.Data d = Top10.refresh(getApplicationContext());
                if (d == null) return null;
                List<Item> movies = Repo.cached(Item.MOVIE, null), series = Repo.cached(Item.SERIES, null);
                if (movies == null && Repo.hasLibrary(api)) movies = Repo.streams(api, Item.MOVIE, null);
                if (series == null && Repo.hasLibrary(api)) series = Repo.streams(api, Item.SERIES, null);
                return new List[]{Top10.match(d.films, movies), Top10.match(d.tv, series)};
            }
        }, new Async.Done<List<Item>[]>() {
            public void done(List<Item>[] r, Exception e) {
                if (isFinishing() || r == null) return;
                String sig = sig(r[0]) + "|" + sig(r[1]);
                if (sig.equals(topSig)) return;
                topSig = sig;
                topMovies = r[0];
                topSeries = r[1];
                rowsArrived();
            }
        });
    }

    /** "Because you watched …" rows (TMDB recommendations that your provider has). */
    private void loadRecs() {
        if (!prefs.homeShows("recommended")) return;
        Async.runOn(Top10.WORKER, new Async.Work<List<Recs.Row>>() {
            public List<Recs.Row> run() throws Exception { Async.giveWay(); return Recs.rows(getApplicationContext(), api, prefs); }
        }, new Async.Done<List<Recs.Row>>() {
            public void done(List<Recs.Row> r, Exception e) {
                if (isFinishing() || r == null) return;
                StringBuilder b = new StringBuilder();
                for (Recs.Row row : r) b.append(row.title).append(sig(row.items));
                String s = b.toString();
                if (s.equals(recSig)) return;
                recSig = s;
                recRows = r;
                rowsArrived();
            }
        });
    }

    private String recSig;

    private static String sig(List<Item> l) {
        StringBuilder b = new StringBuilder();
        if (l != null) for (Item it : l) b.append(it.key()).append(',');
        return b.toString();
    }

    @Override
    protected void onStart() {
        super.onStart();
        Async.MAIN.removeCallbacks(top10Tick);
        Async.MAIN.post(top10Tick); // check now (cheap if not due), then every hour while Home is open
        loadRecs(); // "Because you watched…" (cached for a few hours)
        Async.MAIN.removeCallbacks(newEpisodes);
        Async.MAIN.postDelayed(newEpisodes, 6000); // once Home has settled
    }

    private final Runnable newEpisodes = new Runnable() {
        public void run() {
            if (isFinishing()) return;
            NewEpisodes.check(HomeActivity.this, api, prefs, new Runnable() {
                public void run() { if (!isFinishing()) { synced.changed(); rowsArrived(); } }
            });
        }
    };

    @Override
    protected void onStop() {
        Async.MAIN.removeCallbacks(top10Tick);
        Async.MAIN.removeCallbacks(newEpisodes);
        super.onStop();
    }

    private void focusFirstCard() {
        LinearLayout[] groups = {localRows, remoteRows};
        for (LinearLayout g : groups) {
            if (g.getChildCount() > 0) {
                View first = firstFocusable(g.getChildAt(0));
                if (first != null) {
                    first.requestFocus();
                    return;
                }
            }
        }
    }

    private View firstFocusable(View v) {
        if (v.isFocusable() && v.getVisibility() == View.VISIBLE) return v;
        if (v instanceof ViewGroup) {
            ViewGroup g = (ViewGroup) v;
            for (int i = 0; i < g.getChildCount(); i++) {
                View f = firstFocusable(g.getChildAt(i));
                if (f != null) return f;
            }
        }
        return null;
    }
}
