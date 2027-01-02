package com.xtreamplayer.tv;

import android.app.Activity;
import android.app.Application;
import android.content.BroadcastReceiver;
import android.content.ContentProvider;
import android.content.ContentValues;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.database.Cursor;
import android.net.Uri;
import android.os.Bundle;
import android.os.Debug;
import android.os.Handler;
import android.os.HandlerThread;
import android.os.Looper;
import android.os.Message;
import android.os.SystemClock;
import android.util.Log;
import android.view.FrameMetrics;
import android.view.View;
import android.view.ViewGroup;
import android.view.ViewTreeObserver;
import android.view.Window;
import android.widget.ImageView;

import java.util.HashMap;
import java.util.Map;
import java.util.WeakHashMap;

/**
 * Only for the smoothness bench: the workflow puts this into the debug build of the old app and the new one
 * (it isn't in the app's own sources, so it can't be released). Writes to the log, tag YMWATCH:
 *   held 45ms 5/7 <app code it was in> ...   one piece of work kept the main thread that long, and what it was
 *   home ...                                 how many of the pictures on Home's screen are there, each time that changes
 *   frames / stats                           at the end of a scene: main thread's ms for each frame; memory and garbage collection
 */
@android.annotation.SuppressLint("NewApi") // the virtual TV is newer than the oldest stick
public final class Watch extends ContentProvider {
    private static final String TAG = "YMWATCH", ACTION = "ym.watch";
    private static final int HELD_MS = 16;

    private final Thread main = Looper.getMainLooper().getThread();
    private final Object lock = new Object();
    private boolean beaten;
    private final StringBuilder frames = new StringBuilder();
    private final WeakHashMap<Activity, Window.OnFrameMetricsAvailableListener> listening = new WeakHashMap<>();

    @Override public boolean onCreate() {
        Application app = (Application) getContext().getApplicationContext();
        Thread t = new Thread(new Runnable() { public void run() { beat(); } }, "ym-watch");
        t.setPriority(Thread.MAX_PRIORITY);
        t.start();
        final HandlerThread ht = new HandlerThread("ym-frames");
        ht.start();
        final Handler fh = new Handler(ht.getLooper());
        app.registerActivityLifecycleCallbacks(new Application.ActivityLifecycleCallbacks() {
            public void onActivityCreated(Activity a, Bundle b) {}
            public void onActivityStarted(Activity a) {
                if (listening.containsKey(a)) return;
                Window.OnFrameMetricsAvailableListener l = new Window.OnFrameMetricsAvailableListener() {
                    public void onFrameMetricsAvailable(Window w, FrameMetrics m, int dropped) { frame(m); }
                };
                listening.put(a, l);
                a.getWindow().addOnFrameMetricsAvailableListener(l, fh);
            }
            public void onActivityResumed(Activity a) { if (a.getClass().getSimpleName().equals("HomeActivity")) home(a); }
            public void onActivityPaused(Activity a) {}
            public void onActivityStopped(Activity a) {}
            public void onActivitySaveInstanceState(Activity a, Bundle b) {}
            public void onActivityDestroyed(Activity a) {}
        });
        app.registerReceiver(new BroadcastReceiver() {
            public void onReceive(Context c, Intent i) { dump(i.getStringExtra("scene")); }
        }, new IntentFilter(ACTION), null, fh);
        return true;
    }

    // ------------------------------------------------------------ what holds the main thread

    /**
     * A message to the front of the main thread's queue every few ms. Not answered soon: something has hold of
     * the thread (a frame, a key press, a result), so its stack is looked at until it is.
     */
    private void beat() {
        final Handler h = new Handler(Looper.getMainLooper()) {
            @Override public void handleMessage(Message m) { synchronized (lock) { beaten = true; lock.notifyAll(); } }
        };
        Map<String, Integer> seen = new HashMap<>();
        while (true) {
            long began = System.nanoTime();
            synchronized (lock) { beaten = false; }
            Message m = h.obtainMessage(0);
            m.setAsynchronous(true); // not held back by a frame that's waiting for the screen
            h.sendMessageAtFrontOfQueue(m);
            if (!answered(10)) {
                seen.clear();
                int n = 0;
                do {
                    String k = where(main.getStackTrace());
                    Integer c = seen.get(k);
                    seen.put(k, c == null ? 1 : c + 1);
                    n++;
                } while (!answered(5));
                long ms = (System.nanoTime() - began) / 1000000;
                if (ms >= HELD_MS) {
                    StringBuilder b = new StringBuilder("held ").append(ms).append("ms");
                    for (Map.Entry<String, Integer> e : seen.entrySet()) if (b.length() < 3500) b.append(" ;; ").append(e.getValue()).append('/').append(n).append(' ').append(e.getKey());
                    Log.i(TAG, b.toString());
                }
            }
            SystemClock.sleep(5);
        }
    }

    private boolean answered(long ms) {
        long until = SystemClock.uptimeMillis() + ms;
        synchronized (lock) {
            while (!beaten) {
                long left = until - SystemClock.uptimeMillis();
                if (left <= 0) return false;
                try { lock.wait(left); } catch (InterruptedException e) { return true; }
            }
            return true;
        }
    }

    /** "Prefs.history < HomeActivity.onResume [JSONTokener.nextValue]": the app's code it's in, who called for it, and the very top. */
    private static String where(StackTraceElement[] s) {
        if (s.length > 0 && s[0].getMethodName().equals("nativePollOnce")) return "drawing"; // has nothing to do: only waiting its turn on a busy processor
        String top = s.length == 0 ? "?" : name(s[0]), inner = null, outer = null, phase = null;
        for (StackTraceElement e : s) {
            String c = e.getClassName(), m = e.getMethodName();
            if (c.startsWith("com.xtreamplayer.tv.")) { if (inner == null) inner = name(e) + ":" + e.getLineNumber(); outer = name(e); }
            // waits for the thread that draws, which does it in software here
            if (m.contains("syncAndDrawFrame") || m.equals("nSyncAndDrawFrame") || m.equals("nSetStopped") || m.equals("nDestroyHardwareResources") || m.equals("nDestroy") || m.equals("nBuildLayer")) return "drawing";
            if (phase == null && (m.equals("performMeasure") || m.equals("performLayout") || m.equals("performDraw") || m.equals("handleBindApplication")
                    || m.equals("handleLaunchActivity") || m.equals("handleResumeActivity") || m.equals("handleStopActivity") || m.equals("handlePauseActivity")
                    || m.equals("onInputEvent") || m.equals("waitToFinish"))) phase = m;
        }
        return (inner == null ? "" : inner) + (outer == null || inner.startsWith(outer + ":") ? "" : " < " + outer) + (phase == null ? "" : " (" + phase + ")") + " [" + top + "]";
    }

    private static String name(StackTraceElement e) {
        String c = e.getClassName();
        return c.substring(c.lastIndexOf('.') + 1) + "." + e.getMethodName();
    }

    // ------------------------------------------------------------ Home with its pictures

    private static long processStart() { return android.os.Process.getStartElapsedRealtime(); }

    private void home(final Activity a) {
        final View top = a.getWindow().getDecorView();
        final long began = SystemClock.elapsedRealtime();
        top.getViewTreeObserver().addOnPreDrawListener(new ViewTreeObserver.OnPreDrawListener() {
            String last = "";
            public boolean onPreDraw() {
                long now = SystemClock.elapsedRealtime();
                if (now - began > 15000) { top.getViewTreeObserver().removeOnPreDrawListener(this); return true; }
                int[] n = new int[4];
                count(top, n, new android.graphics.Rect());
                String s = n[0] + "/" + n[1] + " of all " + n[2] + "/" + n[3];
                if (!s.equals(last)) Log.i(TAG, "home " + (now - processStart()) + " +" + (now - began) + " " + s);
                last = s;
                return true;
            }
        });
    }

    /** {there, wanted} on the screen, then on the whole page. ImageLoader leaves the address in the view's tag. */
    private static void count(View v, int[] n, android.graphics.Rect r) {
        if (v.getVisibility() != View.VISIBLE) return;
        if (v instanceof ImageView) {
            if (!(v.getTag() instanceof String) || ((String) v.getTag()).startsWith("backup:")) return; // none to be had
            boolean there = ((ImageView) v).getDrawable() != null, seen = v.getGlobalVisibleRect(r) && r.width() > 8 && r.height() > 8;
            if (seen) { n[1]++; if (there) n[0]++; }
            n[3]++;
            if (there) n[2]++;
        } else if (v instanceof ViewGroup) {
            ViewGroup g = (ViewGroup) v;
            for (int i = 0; i < g.getChildCount(); i++) count(g.getChildAt(i), n, r);
        }
    }

    // ------------------------------------------------------------ frames, memory

    private void frame(FrameMetrics m) {
        long ns = m.getMetric(FrameMetrics.INPUT_HANDLING_DURATION) + m.getMetric(FrameMetrics.ANIMATION_DURATION)
                + m.getMetric(FrameMetrics.LAYOUT_MEASURE_DURATION) + m.getMetric(FrameMetrics.DRAW_DURATION);
        synchronized (frames) {
            frames.append(' ').append(Math.round(ns / 1e5) / 10.0);
            if (frames.length() > 3000) flush();
        }
    }

    private void flush() {
        if (frames.length() > 0) Log.i(TAG, "frames" + frames);
        frames.setLength(0);
    }

    /** Ends one scene (and so begins the next). */
    private void dump(String scene) {
        synchronized (frames) { flush(); }
        Runtime r = Runtime.getRuntime();
        Log.i(TAG, "stats java=" + (r.totalMemory() - r.freeMemory()) / 1024 + " native=" + Debug.getNativeHeapAllocatedSize() / 1024
                + " gc=" + Debug.getRuntimeStat("art.gc.gc-count") + " gcms=" + Debug.getRuntimeStat("art.gc.gc-time")
                + " blocked=" + Debug.getRuntimeStat("art.gc.blocking-gc-time") + " allocated=" + Debug.getRuntimeStat("art.gc.bytes-allocated") + " scene=" + scene);
    }

    @Override public Cursor query(Uri u, String[] p, String s, String[] a, String o) { return null; }
    @Override public String getType(Uri u) { return null; }
    @Override public Uri insert(Uri u, ContentValues v) { return null; }
    @Override public int delete(Uri u, String s, String[] a) { return 0; }
    @Override public int update(Uri u, ContentValues v, String s, String[] a) { return 0; }
}
