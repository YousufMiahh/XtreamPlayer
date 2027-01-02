package com.xtreamplayer.tv;

import android.app.Activity;
import android.os.Bundle;
import android.text.Editable;
import android.text.InputType;
import android.text.TextWatcher;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.inputmethod.EditorInfo;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * Search channels, movies and series at once.
 * Fast because: the library comes from the on-device copy, each section shows as soon as it's
 * ready, names are pre-lower-cased, and matching runs off the UI thread.
 */
public class SearchActivity extends Screen implements TopBar.Reselect {
    private static final String[] TYPES = {Item.LIVE, Item.MOVIE, Item.SERIES};
    private static final String[] TITLES = {"Channels", "Movies", "Series"};
    private static final int MAX = 40;

    private Prefs prefs;
    private XtreamApi api;
    private EditText box;
    private KeyPad keys;
    private int gridWidth;
    private final LinearLayout[] slots = new LinearLayout[3];
    private TextView status;
    private final boolean[] ready = new boolean[3];
    private final int[] found = new int[3];
    private volatile int token;
    private final Runnable pending = new Runnable() { public void run() { search(); } };
    /** 0 = All, 1 = Live TV, 2 = Movies, 3 = Series. */
    private int filter;
    private final TextView[] chips = new TextView[4];
    private static final String[] CHIP_NAMES = {"All", "Live TV", "Movies", "Series"};
    private static final int GRID_MAX = 120;

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        Ui.init(this);
        prefs = new Prefs(this);
        api = new XtreamApi(prefs);

        // Netflix-style: the search box and its own keyboard on the left, results on the right
        LinearLayout page = new LinearLayout(this);
        page.setOrientation(LinearLayout.VERTICAL);
        page.setClipChildren(false);
        Ambient.install(this, Ambient.SEARCH);
        page.addView(TopBar.build(this, TopBar.SEARCH));
        LinearLayout body = new LinearLayout(this);
        body.setClipChildren(true); // results scroll away under the top bar, not over it
        page.addView(body, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1));

        int leftW = Ui.dp(this, 470);
        LinearLayout left = new LinearLayout(this);
        left.setOrientation(LinearLayout.VERTICAL);
        left.setClipChildren(false);
        left.setClipToPadding(false);
        left.setBackground(Ui.glass(this, 26));
        left.setPadding(Ui.dp(this, 16), Ui.dp(this, 18), Ui.dp(this, 16), Ui.dp(this, 12));
        LinearLayout.LayoutParams leftLp = new LinearLayout.LayoutParams(leftW - Ui.dp(this, 64), ViewGroup.LayoutParams.WRAP_CONTENT);
        leftLp.leftMargin = Ui.dp(this, 64);
        leftLp.topMargin = Ui.dp(this, 14);
        body.addView(left, leftLp);

        box = Ui.input(this, "Search", InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS);
        box.setTextSize(android.util.TypedValue.COMPLEX_UNIT_PX, Ui.sp(this, 22));
        box.setSingleLine(true);
        box.setTextColor(Ui.TEXT); // its background stays dark, whether or not it has the focus
        box.setBackground(Ui.rounded(this, Ui.DARK ? 0x47000000 : 0x14000000, 0, 15)); // sunk into the pane: it only shows what you type
        LinearLayout.LayoutParams blp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        blp.bottomMargin = Ui.dp(this, 14);
        left.addView(box, blp);
        keys = new KeyPad(this, box, 7);
        left.addView(keys, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        LinearLayout voice = new LinearLayout(this);
        voice.addView(voiceKey("Speak to search", new Runnable() { public void run() { speak(); } }), voiceLp(2));
        voice.addView(voiceKey("Use phone", new Runnable() { public void run() { phoneUsed = true; linkPhone(true); } }), voiceLp(1));
        LinearLayout.LayoutParams mlp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        mlp.topMargin = Ui.dp(this, 4);
        mlp.bottomMargin = Ui.dp(this, 6);
        left.addView(voice, mlp);
        gridWidth = getResources().getDisplayMetrics().widthPixels - leftW - Ui.dp(this, 128);

        ScrollView scroll = new ScrollView(this);
        scroll.setVerticalScrollBarEnabled(false);
        scroll.setClipChildren(false);
        LinearLayout col = new LinearLayout(this);
        col.setOrientation(LinearLayout.VERTICAL);
        col.setClipChildren(false);
        col.setPadding(0, 0, 0, Ui.dp(this, 48));
        scroll.addView(col);
        body.addView(scroll, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 1));

        // All | Live TV | Movies | Series
        final LinearLayout chipRow = new LinearLayout(this);
        chipRow.setGravity(Gravity.START);
        chipRow.setClipChildren(false);
        chipRow.setClipToPadding(false);
        chipRow.setPadding(Ui.dp(this, 58), Ui.dp(this, 18), 0, Ui.dp(this, 4));
        for (int i = 0; i < 4; i++) {
            final int f = i;
            chips[i] = Ui.medium(this, CHIP_NAMES[i], 18, Ui.TEXT);
            chips[i].setFocusable(true);
            int px = Ui.dp(this, 24), py = Ui.dp(this, 11);
            chips[i].setPadding(px, py, px, py);
            chips[i].setOnFocusChangeListener(new View.OnFocusChangeListener() {
                public void onFocusChange(View v, boolean has) { Ui.animateFocus(v, has, 1.06f); }
            });
            chips[i].setOnClickListener(new View.OnClickListener() {
                public void onClick(View v) { setFilter(f); }
            });
            LinearLayout.LayoutParams clp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            clp.leftMargin = clp.rightMargin = Ui.dp(this, 6);
            chipRow.addView(chips[i], clp);
        }
        col.addView(chipRow, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        paintChips();

        status = Ui.text(this, "", 17, Ui.TEXT2);
        status.setGravity(Gravity.CENTER_HORIZONTAL); // centred over the results
        status.setPadding(Ui.dp(this, 64), Ui.dp(this, 18), Ui.dp(this, 64), 0);
        col.addView(status, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        for (int i = 0; i < 3; i++) {
            slots[i] = new LinearLayout(this);
            slots[i].setOrientation(LinearLayout.VERTICAL);
            slots[i].setClipChildren(false);
            col.addView(slots[i]);
        }
        setContentView(page);
        TopBar.animateIn(this, box, keys, chipRow, status, slots[0], slots[1], slots[2]);
        TopBar.ready();

        box.addTextChangedListener(new TextWatcher() {
            public void beforeTextChanged(CharSequence s, int a, int b, int c) {}
            public void onTextChanged(CharSequence s, int a, int b, int c) {}
            public void afterTextChanged(Editable s) {
                Async.MAIN.removeCallbacks(pending);
                Async.MAIN.postDelayed(pending, 120);
                dictated(s.length());
            }
        });
        box.setOnFocusChangeListener(new View.OnFocusChangeListener() {
            public void onFocusChange(View v, boolean has) { if (!has) v.post(new Runnable() { public void run() { if (!box.hasFocus()) endDictation(); } }); }
        });
        // The keyboard's action button says "Search" and, whatever it's labelled, searches and closes the keyboard.
        box.setImeOptions(EditorInfo.IME_ACTION_SEARCH | EditorInfo.IME_FLAG_NO_EXTRACT_UI);
        box.setImeActionLabel("Search", EditorInfo.IME_ACTION_SEARCH);
        box.setOnEditorActionListener(new TextView.OnEditorActionListener() {
            public boolean onEditorAction(TextView v, int action, KeyEvent e) {
                if (e != null && e.getAction() != KeyEvent.ACTION_DOWN) return true;
                Async.MAIN.removeCallbacks(pending);
                search();
                showFound();
                return true;
            }
        });
        keys.focusFirst();
        loadLibrary();
        Coach.show(this, "search", true,
                new Coach.Step(keys, "Search everything", "Type a channel, film or series with the keyboard. Spaces, dashes and accents don't matter, and the best matches come first. Hold OK on Delete to clear."),
                new Coach.Step(chipRow, "Narrow it down", "Choose Live TV, Movies or Series to see only those, laid out across the whole screen."));
    }

    /**
     * Search has its own background workers (one for loading lists, one for matching) so it can
     * never hold up Live TV, Movies or Series loading elsewhere in the app.
     */
    private static final java.util.concurrent.ExecutorService LOADER = workers("search-load", 1);
    private static final java.util.concurrent.ExecutorService MATCHER = workers("search-match", 2);
    private static final java.util.concurrent.ExecutorService WARMER = workers("search-warm", 1); // never in front of a search

    private static java.util.concurrent.ExecutorService workers(final String name, int n) {
        return java.util.concurrent.Executors.newFixedThreadPool(n, new java.util.concurrent.ThreadFactory() {
            public Thread newThread(final Runnable r) {
                Thread t = new Thread(new Runnable() {
                    public void run() {
                        // Just behind the screen. Not "background": that shares a sliver of the
                        // processor on a Fire Stick, and someone is waiting for this.
                        android.os.Process.setThreadPriority(android.os.Process.THREAD_PRIORITY_DEFAULT + 2 * android.os.Process.THREAD_PRIORITY_LESS_FAVORABLE);
                        r.run();
                    }
                }, name);
                t.setDaemon(true);
                return t;
            }
        });
    }

    private void loadLibrary() {
        boolean all = true;
        for (int i = 0; i < 3; i++) {
            ready[i] = Repo.cached(TYPES[i], null) != null;
            all &= ready[i];
        }
        status.setText(all ? "Type to search everything" : "Getting your library ready…");
        for (int i = 0; i < 3; i++) {
            if (ready[i]) { warm(Repo.cached(TYPES[i], null)); continue; }
            final int slot = i;
            Async.runOn(LOADER, new Async.Work<List<Item>>() {
                public List<Item> run() throws Exception {
                    List<Item> l = Repo.streams(api, TYPES[slot], null);
                    warm(l);
                    return l;
                }
            }, new Async.Done<List<Item>>() {
                public void done(List<Item> r, Exception e) {
                    if (isFinishing()) return;
                    ready[slot] = true;
                    searchSlot(slot, query(), token); // fill this section as soon as it arrives
                    updateStatus();
                }
            });
        }
    }

    /** Gets every name ready to be searched while you're still finding the first letters. */
    private static void warm(final List<Item> all) {
        if (all == null) return;
        WARMER.execute(new Runnable() {
            public void run() { for (Item it : all) it.compact(); }
        });
    }

    /** What each section's last finished search matched, so the next letter only looks through that. */
    private static final class Last {
        final List<Item> all, matched;
        final String q;
        Last(List<Item> all, String q, List<Item> matched) { this.all = all; this.q = q; this.matched = matched; }
    }
    private final Last[] last = new Last[3];

    private String query() {
        return box.getText().toString().trim().toLowerCase(Locale.UK);
    }

    private void paintChips() {
        for (int i = 0; i < 4; i++) {
            boolean on = i == filter;
            chips[i].setBackground(Ui.pill(this, on ? Ui.tile(this, 40) : Ui.glass(this, 40), 40));
            chips[i].setTextColor(Ui.focusText(on ? Ui.TEXT : Ui.TEXT2));
            chips[i].setTypeface(on ? Ui.semibold() : Ui.medium());
        }
    }

    /** Pick All / Live TV / Movies / Series. One type shows its results as a full-width grid. */
    private void setFilter(int f) {
        if (f == filter) return;
        filter = f;
        paintChips();
        search();
    }

    private boolean shows(int slot) { return filter == 0 || filter == slot + 1; }

    /** Which sections have finished for the current search, and which found something. */
    private int doneMask, hitMask;

    private void search() {
        token++;
        doneMask = 0;
        hitMask = 0;
        for (int i = 0; i < 3; i++) {
            found[i] = 0;
            if (query().length() < 2 || !shows(i)) clear(i);
            else if (ready[i]) searchSlot(i, query(), token);
        }
        updateStatus();
    }

    private void clear(int slot) {
        ImageLoader.forget(slots[slot]);
        slots[slot].removeAllViews();
    }

    private void updateStatus() {
        boolean all = ready[0] && ready[1] && ready[2];
        String q = query();
        if (q.length() < 2) {
            status.setText(dictating ? "Hold the microphone button on your remote and say what to find" : all ? "Type to search everything" : "Getting your library ready…");
            return;
        }
        int total = found[0] + found[1] + found[2];
        if (!all) status.setText(total == 0 ? "Searching…" : "");
        else {
            boolean looking = false, cards = false;
            for (int i = 0; i < 3; i++) {
                looking |= shows(i) && (doneMask & (1 << i)) == 0;
                cards |= slots[i].getChildCount() > 0;
            }
            status.setText(total > 0 ? "" : !looking ? "No results for \"" + q + "\"" : cards ? "" : "Searching…");
        }
    }

    /** Matches in the background, then swaps that section's row. Stale results are dropped. */
    private void searchSlot(final int slot, final String q, final int t) { searchSlot(slot, q, t, false); }

    /** @param forceGrid "All" found results in only this section: show them as a full grid. */
    private void searchSlot(final int slot, final String q, final int t, final boolean forceGrid) {
        if (q.length() < 2 || !shows(slot)) return;
        final boolean asGrid = filter != 0 || forceGrid;
        final int max = asGrid ? GRID_MAX : MAX;
        final List<Item> all = Repo.cached(TYPES[slot], null);
        if (all == null) return;
        Async.runOn(MATCHER, new Async.Work<List<Item>>() {
            public List<Item> run() {
                // Ignore punctuation, spaces and accents: "spiderman", "spider man" and "spiderm"
                // all find "Spider-Man". Several words match in any order ("man spider").
                if (t != token) return null; // you've typed more since: skip this one
                List<Item> from = Filters.searchItems(api, prefs, TYPES[slot], all), matched = new ArrayList<>();
                Last l;
                synchronized (last) { l = last[slot]; }
                List<Item> hits = Match.rank(l != null && l.all == from && Match.narrows(l.q, q) ? l.matched : from, q, max, new Match.Stale() {
                    public boolean stale() { return t != token; }
                }, matched);
                if (hits != null) synchronized (last) { last[slot] = new Last(from, q, matched); }
                return hits; // best matches first (see Match); hidden countries / languages left out
            }
        }, new Async.Done<List<Item>>() {
            public void done(final List<Item> hits, Exception e) {
                if (isFinishing() || t != token || hits == null) return;
                doneMask |= 1 << slot;
                boolean focusInside = slots[slot].findFocus() != null;
                clear(slot);
                found[slot] = hits.size();
                if (!hits.isEmpty()) {
                    Cards.Shape shape = slot == 0 ? Cards.Shape.CHANNEL : Cards.Shape.POSTER;
                    String heading = TITLES[slot] + "  ·  " + hits.size() + (hits.size() >= max ? "+" : "");
                    Cards.OnPick onPick = new Cards.OnPick() {
                        public void pick(Item it, View card) { Open.item(SearchActivity.this, it, hits); }
                    };
                    Cards.OnMenu onMenu = new Cards.OnMenu() {
                        public void menu(Item it, View card) { Open.toggleFav(SearchActivity.this, prefs, it); }
                    };
                    // What fits on the screen now; the rest a few at a time once you've stopped typing
                    LinearLayout box;
                    int first;
                    if (asGrid) {
                        box = Cards.grid(SearchActivity.this, heading, new ArrayList<Item>(), shape, prefs, onPick, onMenu, gridWidth);
                        first = Math.min(hits.size(), (Integer) box.getTag() * (slot == 0 ? 4 : 3));
                        Cards.fillGrid(box, hits.subList(0, first), shape, prefs, onPick, onMenu);
                    } else {
                        first = Math.min(hits.size(), 6);
                        box = Cards.shelf(SearchActivity.this, heading, hits.subList(0, first), shape, prefs, onPick, onMenu);
                    }
                    slots[slot].addView(box);
                    more(box, asGrid, hits, first, shape, onPick, onMenu, t, 350);
                }
                if (focusInside) keys.focusFirst();
                updateStatus();
                if (filter == 0 && !forceGrid) {
                    if (!hits.isEmpty()) hitMask |= 1 << slot;
                    boolean allDone = true;
                    for (int k = 0; k < 3; k++) if (ready[k] && (doneMask & (1 << k)) == 0) allDone = false;
                    if (allDone && ready[0] && ready[1] && ready[2] && Integer.bitCount(hitMask) == 1) {
                        // Only one section had anything: lay it out as the full grid, like picking that section
                        searchSlot(Integer.numberOfTrailingZeros(hitMask), q, t, true);
                    }
                }
            }
        });
    }

    private void more(final LinearLayout box, final boolean grid, final List<Item> hits, final int from, final Cards.Shape shape,
                      final Cards.OnPick pick, final Cards.OnMenu menu, final int t, long wait) {
        if (from >= hits.size()) return;
        Async.MAIN.postDelayed(new Runnable() {
            public void run() {
                if (isFinishing() || t != token || box.getParent() == null) return;
                int to = Math.min(hits.size(), from + (grid ? (Integer) box.getTag() : 4));
                if (grid) Cards.fillGrid(box, hits.subList(from, to), shape, prefs, pick, menu);
                else Cards.fillShelf((LinearLayout) ((ViewGroup) box.getChildAt(1)).getChildAt(0), hits.subList(from, to), shape, prefs, pick, menu);
                more(box, grid, hits, to, shape, pick, menu, t, 30);
            }
        }, wait);
    }

    @Override
    public void onBackPressed() {
        if (Coach.back(this)) return;
        View f = getCurrentFocus();
        boolean onTab = f != null && f.getTag() instanceof String && ((String) f.getTag()).startsWith("tab:");
        if (f != null && !onTab && keys.findFocus() != f) {
            keys.focusFirst(); // Back from the results or the filters: to the keyboard again
            return;
        }
        TopBar.back(this);
    }

    private View findFirstFocusable(View v) {
        if (v.isFocusable() && v.getVisibility() == View.VISIBLE && !(v instanceof android.widget.EditText)) return v;
        if (v instanceof android.view.ViewGroup) {
            android.view.ViewGroup g = (android.view.ViewGroup) v;
            for (int i = 0; i < g.getChildCount(); i++) {
                View f = findFirstFocusable(g.getChildAt(i));
                if (f != null) return f;
            }
        }
        return null;
    }

    // ------------------------------------------------------------ searching by voice

    private static final int LISTEN = 7;
    private static boolean phoneUsed; // once a phone has been linked it stays linked while the app is open
    private PhoneLink phone;
    private GlassDialog.Panel phoneCode;

    private TextView voiceKey(String label, final Runnable r) {
        TextView k = Ui.medium(this, label, 17, Ui.TEXT);
        k.setTypeface(Ui.semibold());
        k.setGravity(Gravity.CENTER);
        k.setTextColor(Ui.focusText(Ui.TEXT));
        k.setBackground(Ui.pill(this, Ui.SURFACE, 12));
        k.setFocusable(true);
        k.setMinHeight(Ui.dp(this, 44));
        k.setOnClickListener(new View.OnClickListener() { public void onClick(View v) { r.run(); } });
        return k;
    }

    private LinearLayout.LayoutParams voiceLp(float weight) {
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, weight);
        lp.leftMargin = lp.rightMargin = Ui.dp(this, 3);
        return lp;
    }

    private boolean dictating;
    private int lengthBefore;

    /**
     * A Fire TV gives apps no microphone, but its own keyboard takes dictation: with that open, holding the
     * remote's microphone button types what you say. So this opens it on the search box, once.
     */
    private void dictate() {
        dictating = true;
        lengthBefore = 0;
        box.setText("");
        box.setInputType(InputType.TYPE_CLASS_TEXT); // dictation can be off for boxes that turn suggestions down
        box.setFocusable(true);
        box.setFocusableInTouchMode(true);
        box.setShowSoftInputOnFocus(true);
        box.setCursorVisible(true);
        box.requestFocus();
        updateStatus();
        box.post(new Runnable() {
            public void run() {
                android.view.inputmethod.InputMethodManager imm = (android.view.inputmethod.InputMethodManager) getSystemService(INPUT_METHOD_SERVICE);
                if (dictating && imm != null) imm.showSoftInput(box, 0);
            }
        });
    }

    /** The box only shows what's typed again, as KeyPad has it. */
    private void endDictation() {
        if (!dictating) return;
        dictating = false;
        Async.MAIN.removeCallbacks(said);
        box.setFocusable(false);
        box.setFocusableInTouchMode(false);
        box.setShowSoftInputOnFocus(false);
        box.setCursorVisible(false);
        updateStatus();
    }

    /** Several letters at once were spoken, not typed: when no more come, put the keyboard away and show what was found. */
    private final Runnable said = new Runnable() {
        public void run() {
            if (!dictating || query().length() < 2) return;
            search();
            showFound();
        }
    };

    /** Puts the TV's keyboard away and goes to the first result, as soon as there is one. */
    private void showFound() {
        Async.MAIN.removeCallbacks(said);
        final android.view.inputmethod.InputMethodManager imm = (android.view.inputmethod.InputMethodManager) getSystemService(INPUT_METHOD_SERVICE);
        if (imm != null) imm.hideSoftInputFromWindow(box.getWindowToken(), 0);
        Async.MAIN.postDelayed(new Runnable() {
            int tries;
            public void run() {
                if (isFinishing() || !box.hasFocus()) return; // you've moved on already
                View first = null;
                for (LinearLayout s : slots) if (first == null && s.getChildCount() > 0) first = findFirstFocusable(s);
                if (first != null) first.requestFocus();
                else if (++tries < 15) Async.MAIN.postDelayed(this, 100);
                else keys.focusFirst();
            }
        }, 200);
    }

    private void dictated(int length) {
        if (!dictating) return;
        if (length - lengthBefore >= 3) heard = true;
        lengthBefore = length;
        if (length == 0) heard = false;
        Async.MAIN.removeCallbacks(said);
        if (heard) Async.MAIN.postDelayed(said, 1800);
    }

    private boolean heard;

    /** Where the TV lets apps listen (Android TV, Google TV), its own voice box; on a Fire TV, its keyboard's dictation. */
    private void speak() {
        android.content.Intent i = new android.content.Intent(android.speech.RecognizerIntent.ACTION_RECOGNIZE_SPEECH)
                .putExtra(android.speech.RecognizerIntent.EXTRA_LANGUAGE_MODEL, android.speech.RecognizerIntent.LANGUAGE_MODEL_WEB_SEARCH)
                .putExtra(android.speech.RecognizerIntent.EXTRA_PROMPT, "Say a channel, film or series");
        if (!Ui.hasMenuKey() && i.resolveActivity(getPackageManager()) != null) {
            try {
                startActivityForResult(i, LISTEN);
                return;
            } catch (Exception cannot) { /* the keyboard's, then */ }
        }
        dictate();
    }

    @Override
    protected void onActivityResult(int request, int result, android.content.Intent data) {
        super.onActivityResult(request, result, data);
        java.util.List<String> said = request != LISTEN || result != RESULT_OK || data == null ? null
                : data.getStringArrayListExtra(android.speech.RecognizerIntent.EXTRA_RESULTS);
        if (said != null && !said.isEmpty()) box.setText(said.get(0));
    }

    private void linkPhone(final boolean show) {
        if (phone != null) {
            if (show && phone.url() != null) showCode(phone.url());
            return;
        }
        final PhoneLink starting = phone = new PhoneLink(new PhoneLink.Words() {
            public void onWords(String text) {
                if (phoneCode != null) { phoneCode.dismiss(); phoneCode = null; }
                box.setText(text);
            }
        });
        Async.run(new Async.Work<String>() {
            public String run() { return starting.start(); }
        }, new Async.Done<String>() {
            public void done(String url, Exception e) {
                if (phone != starting) { starting.stop(); return; } // left Search meanwhile
                if (url == null) phone = null;
                if (!show) return;
                if (url != null) showCode(url);
                else new GlassDialog(SearchActivity.this).setTitle("Speak with your phone").setMessage("Connect this TV to your home network to use this.").setPositiveButton("OK", null).show();
            }
        });
    }

    private void showCode(String url) {
        LinearLayout v = new LinearLayout(this);
        v.setOrientation(LinearLayout.VERTICAL);
        v.setGravity(Gravity.CENTER_HORIZONTAL);
        TextView how = Ui.text(this, "Scan this with your phone, tap the box, then tap the microphone on your phone's keyboard and say what you're looking for.\n\n"
                + "You only need to scan it once. Your phone has to be on the same Wi-Fi as this TV.", 16, Ui.TEXT2);
        how.setGravity(Gravity.CENTER);
        v.addView(how);
        android.widget.ImageView qr = new android.widget.ImageView(this);
        qr.setImageBitmap(PhoneLink.qr(url, 600));
        int p = Ui.dp(this, 12), size = Ui.dp(this, 240);
        qr.setPadding(p, p, p, p);
        qr.setBackground(Ui.rounded(this, 0xFFFFFFFF, 0, 20));
        LinearLayout.LayoutParams q = new LinearLayout.LayoutParams(size, size);
        q.topMargin = Ui.dp(this, 18);
        q.bottomMargin = Ui.dp(this, 10);
        v.addView(qr, q);
        TextView or = Ui.text(this, "Or open  " + url, 14, Ui.TEXT3);
        or.setGravity(Gravity.CENTER);
        v.addView(or);
        phoneCode = new GlassDialog(this).setTitle("Speak with your phone").setView(v).setPositiveButton("Done", null).show();
    }

    @Override
    protected void onResume() {
        super.onResume();
        if (phoneUsed) linkPhone(false);
    }

    @Override
    protected void onPause() {
        if (phone != null) phone.stop();
        phone = null;
        super.onPause();
    }

    /** OK on the Search tab: down onto the keyboard. */
    public void onTabReselected() { keys.focusFirst(); }

    @Override
    protected void onDestroy() {
        Async.MAIN.removeCallbacks(pending);
        super.onDestroy();
    }
}
