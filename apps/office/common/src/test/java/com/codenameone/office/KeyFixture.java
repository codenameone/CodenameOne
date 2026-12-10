/*
 * Copyright (c) 2026, Codename One and/or its affiliates. All rights reserved.
 * DO NOT ALTER OR REMOVE COPYRIGHT NOTICES OR THIS FILE HEADER.
 * This code is free software; you can redistribute it and/or modify it
 * under the terms of the GNU General Public License version 2 only, as
 * published by the Free Software Foundation.  Codename One designates this
 * particular file as subject to the "Classpath" exception as provided
 * by Oracle in the LICENSE file that accompanied this code.
 *
 * This code is distributed in the hope that it will be useful, but WITHOUT
 * ANY WARRANTY; without even the implied warranty of MERCHANTABILITY or
 * FITNESS FOR A PARTICULAR PURPOSE.  See the GNU General Public License
 * version 2 for more details (a copy is included in the LICENSE file that
 * accompanied this code).
 *
 * You should have received a copy of the GNU General Public License version
 * 2 along with this work; if not, write to the Free Software Foundation,
 * Inc., 51 Franklin St, Fifth Floor, Boston, MA 02110-1301 USA.
 *
 * Please contact Codename One through http://www.codenameone.com/ if you
 * need additional information or have any questions.
 */
package com.codenameone.office;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

/// Writes a synthetic Keynote file by hand -- protobuf, literal-only Snappy, IWA chunks, zip
/// -- the way core's Keynote reader tests do, since no real deck may be shipped. The deck is
/// what a Keynote of 2017-2018 saved: a title in a box that grows to fit its text (its size
/// left at zero, the grown size in its path), a movie on the second slide, and a narration
/// recorded over the show.
final class KeyFixture {
    private KeyFixture() {
    }

    /// A minimal protobuf writer.
    static final class Pb {
        final ByteArrayOutputStream out = new ByteArrayOutputStream();

        static void varint(ByteArrayOutputStream o, long v) {
            while ((v & ~0x7fL) != 0) {
                o.write((int) (v & 0x7f) | 0x80);
                v >>>= 7;
            }
            o.write((int) v);
        }

        Pb v(int field, long value) {
            varint(out, field << 3);
            varint(out, value);
            return this;
        }

        Pb b(int field, byte[] value) {
            varint(out, field << 3 | 2);
            varint(out, value.length);
            out.write(value, 0, value.length);
            return this;
        }

        Pb s(int field, String value) {
            try {
                return b(field, value.getBytes("UTF-8"));
            } catch (IOException e) {
                throw new RuntimeException(e);
            }
        }

        Pb m(int field, Pb value) {
            return b(field, value.bytes());
        }

        Pb f(int field, float value) {
            varint(out, field << 3 | 5);
            int bits = Float.floatToIntBits(value);
            for (int i = 0; i < 4; i++) {
                out.write(bits >>> (8 * i) & 0xff);
            }
            return this;
        }

        Pb d(int field, double value) {
            varint(out, field << 3 | 1);
            long bits = Double.doubleToLongBits(value);
            for (int i = 0; i < 8; i++) {
                out.write((int) (bits >>> (8 * i)) & 0xff);
            }
            return this;
        }

        Pb ref(int field, long id) {
            return m(field, new Pb().v(1, id));
        }

        byte[] bytes() {
            return out.toByteArray();
        }
    }

    /// Objects of one archive file, in order: id, type, payload.
    static final class Archive {
        final List<Object[]> objects = new ArrayList<Object[]>();

        Archive add(long id, int type, Pb payload) {
            objects.add(new Object[] {Long.valueOf(id), Integer.valueOf(type),
                payload.bytes()});
            return this;
        }

        byte[] raw() {
            ByteArrayOutputStream o = new ByteArrayOutputStream();
            for (Object[] obj : objects) {
                byte[] p = (byte[]) obj[2];
                byte[] info = new Pb().v(1, (Long) obj[0])
                        .m(2, new Pb().v(1, (Integer) obj[1]).v(3, p.length)).bytes();
                Pb.varint(o, info.length);
                o.write(info, 0, info.length);
                o.write(p, 0, p.length);
            }
            return o.toByteArray();
        }
    }

    /// Valid Snappy using only literals, in IWA chunk framing.
    static byte[] iwa(byte[] raw) {
        ByteArrayOutputStream s = new ByteArrayOutputStream();
        Pb.varint(s, raw.length);
        int pos = 0;
        while (pos < raw.length) {
            int n = Math.min(60, raw.length - pos);
            s.write((n - 1) << 2);
            s.write(raw, pos, n);
            pos += n;
        }
        byte[] block = s.toByteArray();
        ByteArrayOutputStream o = new ByteArrayOutputStream();
        o.write(0);
        o.write(block.length & 0xff);
        o.write(block.length >> 8 & 0xff);
        o.write(block.length >> 16 & 0xff);
        o.write(block, 0, block.length);
        return o.toByteArray();
    }

    static byte[] zip(Map<String, byte[]> entries) throws IOException {
        ByteArrayOutputStream o = new ByteArrayOutputStream();
        ZipOutputStream z = new ZipOutputStream(o);
        for (Map.Entry<String, byte[]> e : entries.entrySet()) {
            z.putNextEntry(new ZipEntry(e.getKey()));
            z.write(e.getValue());
            z.closeEntry();
        }
        z.close();
        return o.toByteArray();
    }


    static Pb pair(float a, float b) {
        return new Pb().f(1, a).f(2, b);
    }

    // a TSWP.ShapeInfoArchive (2011) for a box that grew to fit its text: geometry flags 0
    // (neither width nor height stored), its centre-x and bottom at (cx, bottom), the grown
    // size in the path's bezier source
    static Pb grownText(float cx, float bottom, float w, float h, long storage) {
        Pb geo = new Pb().m(1, pair(cx, bottom)).m(2, pair(0, 0)).v(3, 0);
        Pb shape = new Pb().m(1, new Pb().m(1, geo)).m(3, new Pb().m(5, new Pb().m(2, pair(w, h))));
        return new Pb().m(1, shape).ref(2, storage);
    }

    static final byte[] MOVIE = new byte[] {0, 0, 0, 20, 'f', 't', 'y', 'p', 'q', 't', ' ', ' ', 1, 2};
    static final byte[] SOUND = new byte[] {0, 0, 0, 8, 'f', 't', 'y', 'p'};

    // navigation event: at `t` seconds, slide node `node`, phase `phase`
    private static Pb nav(double t, long node, int phase) {
        return new Pb().d(1, t).m(1000, new Pb().ref(1, node).v(2, 0).v(3, phase));
    }

    /// Two slides: the first titled `title` in a grown box, the second carrying a 320x180
    /// movie (trimmed to start at 1 s) at 100,100. A 60 s narration goes over both, the
    /// second slide arriving at 30 s.
    static byte[] deck(String title) throws IOException {
        Archive a = new Archive();
        a.add(1, 1, new Pb().ref(2, 2));
        a.add(2, 2, new Pb().m(3, new Pb().ref(2, 11).ref(2, 12)).m(4, pair(1920, 1080)).ref(7, 60));
        a.add(11, 4, new Pb().ref(2, 21));
        a.add(12, 4, new Pb().ref(2, 22));
        a.add(21, 5, new Pb().ref(7, 31));
        a.add(31, 2011, grownText(960, 200, 1200, 150, 41));
        a.add(41, 2001, new Pb().s(3, title));
        a.add(22, 5, new Pb().ref(7, 32));
        Pb drawable = new Pb().m(1, new Pb().m(1, pair(100, 100)).m(2, pair(320, 180)).v(3, 3));
        a.add(32, 3007, new Pb().m(1, drawable).f(3, 1f).ref(14, 901));
        a.add(60, 16, new Pb().ref(1, 61).ref(2, 63).d(3, 60.0));
        a.add(61, 17, new Pb().m(2, nav(0, 11, 0)).m(2, nav(30, 12, 1)));
        a.add(63, 18, new Pb().m(1, new Pb().d(2, 0).ref(3, 903)).v(2, 1));
        a.add(80, 11006, new Pb().m(3, new Pb().v(1, 901).s(3, "clip.mov"))
                .m(3, new Pb().v(1, 903).s(3, "narration.m4a")));
        Map<String, byte[]> e = new LinkedHashMap<String, byte[]>();
        e.put("Index/Document.iwa", iwa(a.raw()));
        e.put("Data/clip.mov", MOVIE);
        e.put("Data/narration.m4a", SOUND);
        return zip(e);
    }

    /// Writes the deck to a file and answers its `file://` path, as the Open dialog does.
    static String write(String name, String title) throws IOException {
        File dir = new File("target/journey").getAbsoluteFile();
        dir.mkdirs();
        File f = new File(dir, name);
        FileOutputStream out = new FileOutputStream(f);
        try {
            out.write(deck(title));
        } finally {
            out.close();
        }
        return "file://" + f.getAbsolutePath();
    }
}
