package com.xtreamplayer.tv;

import android.app.Activity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;

/**
 * A preview (muted, or with sound: Settings) playing behind a page (Netflix-style): a film or episode from where you
 * left it, or a highlighted card on Home. The picture underneath (the artwork) fades away
 * once the video has started, and comes back when it stops.
 */
final class Preview implements Engine.Listener {
    private final Activity a;
    private final Prefs prefs;
    private final XtreamApi api;
    private FrameLayout host;
    private View cover;
    private int picture = -1;
    private Runnable onReady;

    void setOnReady(Runnable r) { onReady = r; }

    private Runnable onOver;
    /** It finished or failed by itself: the artwork should come back. */
    void setOnOver(Runnable r) { onOver = r; }
    private Engine engine;
    private Item item;
    private boolean playing, counted;

    Preview(Activity a, Prefs prefs, XtreamApi api, FrameLayout host, View cover) {
        this.a = a;
        this.prefs = prefs;
        this.api = api;
        this.host = host;
        this.cover = cover;
    }

    /** Plays somewhere else from now on (Home: the highlighted card). */
    void moveTo(FrameLayout newHost, View newCover) {
        stop();
        if (engine != null && newHost != host) {
            ((ViewGroup) engine.view().getParent()).removeView(engine.view());
            newHost.addView(engine.view(), 0, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        }
        host = newHost;
        cover = newCover;
    }

    /** Engine.PIC_FILL to fill a small frame. */
    void setPicture(int mode) {
        picture = mode;
        if (engine != null) engine.setPicture(mode);
    }

    boolean isPlaying(Item it) { return playing && item != null && it != null && item.key().equals(it.key()); }

    /** Plays this from startMs, with sound if Settings says so. */
    void play(Item it, long startMs) {
        if (it == null || a.isFinishing()) return;
        if (isPlaying(it)) return;
        try {
            if (engine == null) {
                boolean vlc = prefs.engineMode() != 1 && !prefs.vlcBroken();
                try {
                    engine = vlc ? new VlcEngine(a, prefs, this) : new ExoEngine(a, prefs, this);
                } catch (Throwable t) {
                    engine = new ExoEngine(a, prefs, this);
                }
                if (engine instanceof VlcEngine) ((VlcEngine) engine).setPreview();
                if (picture >= 0) engine.setPicture(picture);
                host.addView(engine.view(), 0, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
            }
            item = it;
            playing = true;
            counted = false;
            Async.MAIN.removeCallbacks(slow);
            Async.MAIN.postDelayed(slow, SLOW_MS);
            engine.setVolume(prefs.homePreviews() == 2 ? 1f : 0f);
            engine.load(api.playUrl(it, prefs.liveFormat()), Math.max(0, startMs));
        } catch (Throwable t) {
            stop();
        }
    }

    /** Still no picture after this long: noted for Settings (the artwork stays up meanwhile). */
    private static final long SLOW_MS = 15000;
    private final Runnable slow = new Runnable() {
        public void run() {
            if (!playing) return;
            failed++;
            lastProblem = "no picture after " + SLOW_MS / 1000 + " seconds";
        }
    };

    void stop() {
        Async.MAIN.removeCallbacks(slow);
        playing = false;
        item = null;
        if (engine != null) {
            engine.setVolume(0f); // quiet at once: stopping can take a moment
            engine.stopPlayback();
        }
        if (cover != null) {
            cover.animate().cancel();
            cover.animate().alpha(1f).setDuration(300).start();
        }
    }

    void release() {
        stop();
        if (engine != null) {
            if (engine.view().getParent() instanceof ViewGroup) ((ViewGroup) engine.view().getParent()).removeView(engine.view());
            engine.release();
            engine = null;
        }
    }

    // Engine.Listener

    public void onReady() {
        // A moment for the first picture, then uncover it
        Async.MAIN.removeCallbacks(slow);
        if (playing && !counted) { counted = true; started++; }
        if (playing && onReady != null) onReady.run();
        if (playing && cover != null) cover.animate().alpha(0f).setStartDelay(300).setDuration(500).start();
    }

    public void onEnded() { over(); }

    private void over() {
        boolean was = playing;
        stop();
        if (was && onOver != null) onOver.run();
    }

    public void onError(String what, boolean behindLiveWindow) {
        if (playing) { failed++; lastProblem = what; }
        over();
    }

    // How previews are getting on (Settings › About › Previews): they fail quietly on screen
    private static volatile int started, failed;
    private static volatile String lastProblem;

    static String report() {
        return started + " played, " + failed + " failed" + (lastProblem == null ? "" : ". Last problem: " + lastProblem);
    }

    public void onPlayingChanged(boolean p) {}

    public void onBuffering(boolean buffering) {}

    public void onTracksChanged() {}
}
