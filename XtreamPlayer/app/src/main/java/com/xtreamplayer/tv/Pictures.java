package com.xtreamplayer.tv;

import android.content.Context;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * ImageLoader's copies on the device: every picture as it was downloaded, used straight away the next time
 * whatever its server says about keeping it, network or not. Bounded in number and size, the ones used longest
 * ago going first and Home's last. They're in the app's cache, so a TV that runs out of room can clear them itself.
 * A file is the time it was fetched (8 bytes), then the picture.
 */
final class Pictures {
    private Pictures() {}

    private static final int MOST = 1500, BIGGEST = 3 << 20;
    private static final long ROOM = 64L << 20, TIGHT_ROOM = 20L << 20, TIGHT = 400L << 20;
    private static final long DAY = 86400000L, FRESH = 14 * DAY;
    private static volatile File dir;
    private static long added = -1; // bytes since it was last tidied; -1: not yet, since the app opened
    private static final Set<String> HOME = Collections.synchronizedSet(new HashSet<String>());

    static void init(Context c) {
        if (dir != null) return;
        File d = new File(c.getApplicationContext().getCacheDir(), "pictures");
        d.mkdirs();
        dir = d;
    }

    static final class Copy {
        final byte[] data;
        /** Fetched a while ago: shown all the same, and asked for again when nobody's waiting. */
        final boolean old;
        Copy(byte[] data, boolean old) { this.data = data; this.old = old; }
        /** Where the picture starts in data. */
        static final int FROM = 8;
    }

    private static File file(String url) {
        try {
            byte[] h = java.security.MessageDigest.getInstance("MD5").digest(url.getBytes("UTF-8"));
            char[] c = new char[32];
            for (int i = 0; i < 16; i++) {
                c[i * 2] = Character.forDigit(h[i] >> 4 & 15, 16);
                c[i * 2 + 1] = Character.forDigit(h[i] & 15, 16);
            }
            return new File(dir, new String(c));
        } catch (Exception e) {
            return null;
        }
    }

    /** One that's on Home: the last to go. */
    static void home(String url) {
        if (dir == null || url == null) return;
        if (HOME.size() < 400) HOME.add(url);
    }

    /** Off the screen's thread. Null if there isn't one. */
    static Copy read(String url) {
        if (dir == null) return null;
        File f = file(url);
        if (f == null) return null;
        try (FileInputStream in = new FileInputStream(f)) {
            int n = (int) Math.min(f.length(), BIGGEST + 8), at = 0, r;
            if (n <= 8) return null;
            byte[] b = new byte[n];
            while (at < n && (r = in.read(b, at, n - at)) > 0) at += r;
            if (at < n) return null;
            long then = 0, now = System.currentTimeMillis();
            for (int i = 0; i < 8; i++) then = then << 8 | b[i] & 255;
            if (now - f.lastModified() > DAY / 2) f.setLastModified(now); // when it was last used
            return new Copy(b, now - then > FRESH);
        } catch (Exception none) {
            return null;
        }
    }

    /** @param standIn a backup for a picture that wouldn't load: the real one is asked for again tomorrow */
    static void keep(String url, byte[] data, boolean standIn) {
        if (dir == null || data.length == 0 || data.length > BIGGEST) return;
        File f = file(url), tmp = f == null ? null : new File(f.getPath() + "." + Thread.currentThread().getId() + ".tmp");
        if (f == null) return;
        long t = System.currentTimeMillis() - (standIn ? FRESH - DAY : 0);
        byte[] head = new byte[8];
        for (int i = 0; i < 8; i++) head[i] = (byte) (t >>> 56 - 8 * i);
        try (FileOutputStream out = new FileOutputStream(tmp)) {
            out.write(head);
            out.write(data);
        } catch (Exception full) {
            tmp.delete();
            return;
        }
        if (!tmp.renameTo(f)) { tmp.delete(); return; }
        boolean tidy;
        synchronized (Pictures.class) {
            if (added < 0) return; // it will be, soon
            added += data.length;
            tidy = added > 8 << 20;
            if (tidy) added = 0;
        }
        if (tidy) Async.QUIET.execute(new Runnable() { public void run() { tidy(); } });
    }

    static void drop(String url) {
        File f = dir == null ? null : file(url);
        if (f != null) f.delete();
    }

    /** Back within bounds (a little under, so it isn't needed again straight away). */
    static void tidy() {
        File d = dir;
        File[] all = d == null ? null : d.listFiles();
        if (all == null) return;
        synchronized (Pictures.class) { if (added < 0) added = 0; }
        long room = d.getUsableSpace() < TIGHT ? TIGHT_ROOM : ROOM, now = System.currentTimeMillis();
        Set<String> home = new HashSet<>();
        synchronized (HOME) { for (String u : HOME) { File f = file(u); if (f != null) home.add(f.getName()); } }
        for (File gone : over(all, home, room, MOST, now)) gone.delete();
    }

    /** What has to go: used longest ago first, Home's after all the others. Nothing while it all fits. */
    static List<File> over(File[] all, Set<String> home, long room, int most, long now) {
        final int n = all.length;
        long size = 0;
        List<long[]> by = new ArrayList<>(n); // {Home's, last used, which, its size}
        List<File> out = new ArrayList<>();
        for (int i = 0; i < n; i++) {
            long used = all[i].lastModified(), bytes = all[i].length();
            if (all[i].getName().endsWith(".tmp")) { if (now - used > DAY / 24) out.add(all[i]); continue; } // left by a power cut
            size += bytes;
            by.add(new long[]{home.contains(all[i].getName()) ? 1 : 0, used, i, bytes});
        }
        int count = by.size();
        if (size <= room && count <= most) return out;
        Collections.sort(by, new java.util.Comparator<long[]>() {
            public int compare(long[] a, long[] b) { return a[0] != b[0] ? Long.compare(a[0], b[0]) : Long.compare(a[1], b[1]); }
        });
        for (long[] x : by) {
            if (size <= room * 9 / 10 && count <= most * 9 / 10) break;
            out.add(all[(int) x[2]]);
            size -= x[3];
            count--;
        }
        return out;
    }
}
