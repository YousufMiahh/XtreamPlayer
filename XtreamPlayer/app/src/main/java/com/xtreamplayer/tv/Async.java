package com.xtreamplayer.tv;

import android.os.Handler;
import android.os.Looper;

import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/** Run work off the UI thread and deliver the result back on it. */
public final class Async {
    private Async() {}

    public interface Work<T> { T run() throws Exception; }
    public interface Done<T> { void done(T result, Exception error); }

    private static final ExecutorService POOL = Executors.newFixedThreadPool(6, behind("work", 2));
    public static final Handler MAIN = new Handler(Looper.getMainLooper());

    /** When a key was last pressed. */
    private static volatile long lastKey;

    static void keyPressed() { lastKey = android.os.SystemClock.uptimeMillis(); }

    /** The remote is being used right now. */
    static boolean busy() { return android.os.SystemClock.uptimeMillis() - lastKey < 500; }

    /** For work nobody is waiting for, on its own thread: sits out while the remote is being used (ten seconds at most). */
    static void giveWay() {
        try { for (int i = 0; i < 100 && busy(); i++) Thread.sleep(100); } catch (InterruptedException e) { Thread.currentThread().interrupt(); }
    }

    /** On the main thread, once the remote has been left alone for a moment (five seconds at most). */
    static void whenQuiet(final Runnable r) {
        MAIN.post(new Runnable() {
            int tries;
            public void run() { if (busy() && tries++ < 25) MAIN.postDelayed(this, 200); else r.run(); }
        });
    }

    /** For things nobody is waiting for (keeping copies on the device, tidying up): one at a time, last in line. */
    static final ExecutorService QUIET = Executors.newSingleThreadExecutor(behind("quiet", android.os.Process.THREAD_PRIORITY_BACKGROUND));

    /** Threads that come after the screen's own when the processor is full. */
    static java.util.concurrent.ThreadFactory behind(String name) { return behind(name, 6); }

    /** @param nice how far behind: 0 is level with the screen, 10 and over only gets a sliver of the processor */
    static java.util.concurrent.ThreadFactory behind(final String name, final int nice) {
        return new java.util.concurrent.ThreadFactory() {
            public Thread newThread(final Runnable r) {
                return new Thread(new Runnable() {
                    public void run() { android.os.Process.setThreadPriority(nice); r.run(); }
                }, name);
            }
        };
    }

    /** Until when results wait, so nothing gets in the way of a page sliding in (uptime, main thread). */
    private static volatile long quietUntil;

    static void quiet(long ms) { quietUntil = android.os.SystemClock.uptimeMillis() + ms; }

    /** On the main thread, now or, if a page is sliding in, as soon as it has. */
    static void deliver(final Runnable r) {
        MAIN.post(new Runnable() {
            public void run() {
                long wait = quietUntil - android.os.SystemClock.uptimeMillis();
                if (wait > 0) MAIN.postDelayed(this, wait); else r.run();
            }
        });
    }

    public static <T> void run(final Work<T> work, final Done<T> done) {
        runOn(POOL, work, done);
    }

    /** Same as run, but on a specific executor (e.g. search gets its own so it can't block screens). */
    public static <T> void runOn(java.util.concurrent.Executor ex, final Work<T> work, final Done<T> done) {
        ex.execute(new Runnable() {
            public void run() {
                T r = null;
                Exception ex = null;
                try {
                    r = work.run();
                } catch (Exception e) {
                    ex = e;
                } catch (OutOfMemoryError oom) {
                    ex = new Exception("Not enough memory for this list");
                }
                final T fr = r;
                final Exception fe = ex;
                deliver(new Runnable() {
                    public void run() { done.done(fr, fe); }
                });
            }
        });
    }

    public static String message(Exception e) {
        if (e == null) return "";
        if (e instanceof java.net.UnknownHostException) return "Can't find that server — check the URL";
        if (e instanceof java.net.SocketTimeoutException) return "The server took too long to answer";
        if (e instanceof java.net.ConnectException) return "Couldn't connect to the server";
        String m = e.getMessage();
        return m == null ? e.getClass().getSimpleName() : m;
    }
}
