package com.xtreamplayer.tv;

import java.io.EOFException;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * How a library is kept on the device: every entry's fields one after another, each text with its length in front.
 * Read several times quicker than JSON, and with far less left over for the garbage collector. Texts that come up over
 * and over (type, file kind, category, rating) are written once and pointed to after that, so they're in memory once too.
 */
final class Shelf {
    private Shelf() {}

    private static final int START = 0x594D4C31, END = 0x454E4421; // "YML1", "END!"

    // ------------------------------------------------------------ writing

    static void write(OutputStream out, List<Item> list) throws IOException {
        Map<String, Integer> seen = new HashMap<>();
        fixed(out, START);
        number(out, list.size());
        for (Item it : list) {
            shared(out, seen, it.type);
            text(out, it.id);
            text(out, it.name);
            text(out, it.icon);
            shared(out, seen, it.ext);
            text(out, it.num);
            text(out, it.plot);
            shared(out, seen, it.info);
            shared(out, seen, it.categoryId);
            fixed(out, (int) (it.added >>> 32));
            fixed(out, (int) it.added);
        }
        fixed(out, END);
    }

    private static void fixed(OutputStream out, int v) throws IOException {
        out.write(v >>> 24);
        out.write(v >>> 16);
        out.write(v >>> 8);
        out.write(v);
    }

    private static void number(OutputStream out, int v) throws IOException {
        while (v > 127 || v < 0) { out.write(v & 127 | 128); v >>>= 7; }
        out.write(v);
    }

    /** 0: none; otherwise 1 + twice the length, one more if it's all plain letters (they're read quicker). */
    private static void text(OutputStream out, String s) throws IOException {
        if (s == null) { out.write(0); return; }
        boolean plain = true;
        for (int i = 0; i < s.length() && plain; i++) plain = s.charAt(i) < 128;
        byte[] b = s.getBytes(plain ? StandardCharsets.ISO_8859_1 : StandardCharsets.UTF_8);
        number(out, 1 + (b.length << 1 | (plain ? 1 : 0)));
        out.write(b);
    }

    /** 0: none; 1: one not seen before, which follows; otherwise 2 + its place among those seen. */
    private static void shared(OutputStream out, Map<String, Integer> seen, String s) throws IOException {
        if (s == null) { out.write(0); return; }
        Integer at = seen.get(s);
        if (at != null) { number(out, at + 2); return; }
        out.write(1);
        text(out, s);
        seen.put(s, seen.size());
    }

    // ------------------------------------------------------------ reading

    static List<Item> read(InputStream in) throws IOException {
        From f = new From(in);
        if (f.fixed() != START) throw new IOException("not a library");
        int n = f.number();
        List<Item> out = new ArrayList<>(Math.min(Math.max(n, 0), 200000));
        for (int i = 0; i < n; i++) {
            Item it = new Item();
            it.type = f.shared();
            it.id = f.text();
            String name = f.text();
            if (name != null) it.name = name;
            it.icon = f.text();
            it.ext = f.shared();
            it.num = f.text();
            it.plot = f.text();
            it.info = f.shared();
            it.categoryId = f.shared();
            it.added = (long) f.fixed() << 32 | f.fixed() & 0xFFFFFFFFL;
            if (it.id != null) out.add(it);
        }
        if (f.fixed() != END) throw new IOException("cut short");
        return out;
    }

    private static final class From {
        private final InputStream in;
        private byte[] buf = new byte[65536];
        private int at, end;
        private final List<String> seen = new ArrayList<>();

        From(InputStream in) { this.in = in; }

        /** At least n more bytes in buf, from `at`. */
        private void need(int n) throws IOException {
            if (end - at >= n) return;
            if (n < 0 || n > 16 << 20) throw new IOException("damaged");
            byte[] to = n > buf.length ? new byte[n] : buf;
            System.arraycopy(buf, at, to, 0, end - at);
            end -= at;
            at = 0;
            buf = to;
            while (end < n) {
                int r = in.read(buf, end, buf.length - end);
                if (r < 0) throw new EOFException();
                end += r;
            }
        }

        int fixed() throws IOException {
            need(4);
            at += 4;
            return (buf[at - 4] & 255) << 24 | (buf[at - 3] & 255) << 16 | (buf[at - 2] & 255) << 8 | buf[at - 1] & 255;
        }

        int number() throws IOException {
            int v = 0;
            for (int shift = 0; shift < 35; shift += 7) {
                need(1);
                int b = buf[at++];
                v |= (b & 127) << shift;
                if (b >= 0) return v;
            }
            throw new IOException("damaged");
        }

        String text() throws IOException {
            int v = number();
            if (v == 0) return null;
            int n = (v - 1) >>> 1;
            need(n);
            String s = new String(buf, at, n, (v - 1 & 1) == 1 ? StandardCharsets.ISO_8859_1 : StandardCharsets.UTF_8);
            at += n;
            return s;
        }

        String shared() throws IOException {
            int v = number();
            if (v == 0) return null;
            if (v > 1) {
                if (v - 2 >= seen.size()) throw new IOException("damaged");
                return seen.get(v - 2);
            }
            String s = text();
            if (s == null) throw new IOException("damaged");
            seen.add(s);
            return s;
        }
    }
}
