/*
 * Copyright (c) 2012, Codename One and/or its affiliates. All rights reserved.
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
package com.codename1.impl.office;

import java.util.ArrayList;
import java.util.Iterator;
import java.util.List;
import java.util.Map;

/// Writer for the Compound File Binary format (MS-CFB version 3, 512 byte sectors): the
/// inverse of [CompoundFile#read(byte[])]. Streams are named by `/`-separated paths and the
/// storages between are created as needed; streams under 4096 bytes go to the mini stream,
/// as the format requires, and the DIFAT is chained past its 109 header slots.
public final class CompoundFileWriter {
    private static final int SECTOR = 512;
    private static final int MINI = 64;
    private static final int CUTOFF = 4096;
    private static final int FREE = -1;
    private static final int END = -2;
    private static final int FATSECT = -3;
    private static final int DIFSECT = -4;
    private static final int NOSTREAM = -1;

    private CompoundFileWriter() {
    }

    private static final class Node {
        final String name;
        final int type;
        byte[] data;
        final List<Node> children = new ArrayList<Node>();
        int id;
        int left = NOSTREAM;
        int right = NOSTREAM;
        int child = NOSTREAM;
        int start = END;

        Node(String name, int type) {
            this.name = name;
            this.type = type;
        }
    }

    /// Writes the streams as a compound file.
    ///
    /// #### Parameters
    ///
    /// - `streams`: each stream's bytes by its path, such as `EncryptionInfo` or
    ///   `DataSpaces/Version` behind the 0x06 character the format puts before it
    ///
    /// #### Returns
    ///
    /// the compound file
    public static byte[] write(Map<String, byte[]> streams) {
        Node root = new Node("Root Entry", 5);
        for (Iterator<Map.Entry<String, byte[]>> it = streams.entrySet().iterator(); it.hasNext();) {
            Map.Entry<String, byte[]> e = it.next();
            add(root, e.getKey(), e.getValue());
        }
        List<Node> all = new ArrayList<Node>();
        number(root, all);
        // the mini stream holds the small streams, 64 byte sectors chained in the mini FAT
        List<Integer> miniFat = new ArrayList<Integer>();
        java.io.ByteArrayOutputStream mini = new java.io.ByteArrayOutputStream();
        for (int i = 0; i < all.size(); i++) {
            Node n = all.get(i);
            if (n.type == 2 && n.data.length > 0 && n.data.length < CUTOFF) {
                int count = (n.data.length + MINI - 1) / MINI;
                n.start = miniFat.size();
                for (int s = 0; s < count; s++) {
                    miniFat.add(Integer.valueOf(s == count - 1 ? END : n.start + s + 1));
                }
                mini.write(n.data, 0, n.data.length);
                pad(mini, MINI);
            }
        }
        byte[] miniBytes = mini.toByteArray();
        List<Integer> fat = new ArrayList<Integer>();
        java.io.ByteArrayOutputStream body = new java.io.ByteArrayOutputStream();
        root.start = miniBytes.length == 0 ? END : chain(fat, body, miniBytes);
        root.data = miniBytes;
        for (int i = 0; i < all.size(); i++) {
            Node n = all.get(i);
            if (n.type == 2 && n.data.length >= CUTOFF) {
                n.start = chain(fat, body, n.data);
            } else if (n.type == 2 && n.data.length == 0) {
                n.start = END;
            }
        }
        int miniFatStart = END;
        int miniFatSectors = 0;
        if (!miniFat.isEmpty()) {
            byte[] mf = new byte[(miniFat.size() * 4 + SECTOR - 1) / SECTOR * SECTOR];
            fill(mf, FREE);
            for (int i = 0; i < miniFat.size(); i++) {
                put32(mf, i * 4, miniFat.get(i).intValue());
            }
            miniFatSectors = mf.length / SECTOR;
            miniFatStart = chain(fat, body, mf);
        }
        byte[] dir = new byte[(all.size() * 128 + SECTOR - 1) / SECTOR * SECTOR];
        for (int i = 0; i < dir.length / 128; i++) {
            if (i < all.size()) {
                entry(dir, i * 128, all.get(i));
            } else {
                put32(dir, i * 128 + 68, NOSTREAM);
                put32(dir, i * 128 + 72, NOSTREAM);
                put32(dir, i * 128 + 76, NOSTREAM);
            }
        }
        int dirStart = chain(fat, body, dir);
        // size the FAT and the DIFAT together: each counts sectors that include itself
        int used = fat.size();
        int fatSectors = 1;
        int difatSectors = 0;
        while (true) {
            difatSectors = fatSectors > 109 ? (fatSectors - 109 + 126) / 127 : 0;
            if (fatSectors * 128 >= used + fatSectors + difatSectors) {
                break;
            }
            fatSectors++;
        }
        int fatFirst = used;
        for (int i = 0; i < fatSectors; i++) {
            fat.add(Integer.valueOf(FATSECT));
        }
        int difatFirst = fat.size();
        for (int i = 0; i < difatSectors; i++) {
            fat.add(Integer.valueOf(DIFSECT));
        }
        byte[] fatBytes = new byte[fatSectors * SECTOR];
        fill(fatBytes, FREE);
        for (int i = 0; i < fat.size(); i++) {
            put32(fatBytes, i * 4, fat.get(i).intValue());
        }
        byte[] difat = new byte[difatSectors * SECTOR];
        fill(difat, FREE);
        for (int i = 109; i < fatSectors; i++) {
            int k = i - 109;
            put32(difat, (k / 127) * SECTOR + (k % 127) * 4, fatFirst + i);
        }
        for (int s = 0; s < difatSectors; s++) {
            put32(difat, s * SECTOR + 508, s == difatSectors - 1 ? END : difatFirst + s + 1);
        }
        byte[] header = new byte[SECTOR];
        byte[] magic = {(byte) 0xD0, (byte) 0xCF, 0x11, (byte) 0xE0, (byte) 0xA1, (byte) 0xB1, 0x1A,
            (byte) 0xE1};
        System.arraycopy(magic, 0, header, 0, 8);
        put16(header, 24, 0x3E);
        put16(header, 26, 3);
        put16(header, 28, 0xFFFE);
        put16(header, 30, 9);
        put16(header, 32, 6);
        put32(header, 44, fatSectors);
        put32(header, 48, dirStart);
        put32(header, 56, CUTOFF);
        put32(header, 60, miniFatStart);
        put32(header, 64, miniFatSectors);
        put32(header, 68, difatSectors == 0 ? END : difatFirst);
        put32(header, 72, difatSectors);
        for (int i = 0; i < 109; i++) {
            put32(header, 76 + i * 4, i < fatSectors ? fatFirst + i : FREE);
        }
        java.io.ByteArrayOutputStream out = new java.io.ByteArrayOutputStream();
        out.write(header, 0, header.length);
        byte[] b = body.toByteArray();
        out.write(b, 0, b.length);
        out.write(fatBytes, 0, fatBytes.length);
        out.write(difat, 0, difat.length);
        return out.toByteArray();
    }

    private static void add(Node root, String path, byte[] data) {
        Node parent = root;
        int from = 0;
        while (true) {
            int slash = path.indexOf('/', from);
            String part = slash < 0 ? path.substring(from) : path.substring(from, slash);
            if (part.length() == 0 || part.length() > 31) {
                throw new IllegalArgumentException("Bad compound file name: " + path);
            }
            Node found = null;
            for (int i = 0; i < parent.children.size(); i++) {
                if (parent.children.get(i).name.equals(part)) {
                    found = parent.children.get(i);
                }
            }
            if (slash < 0) {
                if (found != null) {
                    throw new IllegalArgumentException("Duplicate compound file name: " + path);
                }
                Node n = new Node(part, 2);
                n.data = data == null ? new byte[0] : data;
                parent.children.add(n);
                return;
            }
            if (found == null) {
                found = new Node(part, 1);
                parent.children.add(found);
            } else if (found.type != 1) {
                throw new IllegalArgumentException("A stream is also a storage: " + path);
            }
            parent = found;
            from = slash + 1;
        }
    }

    private static void number(Node n, List<Node> all) {
        n.id = all.size();
        all.add(n);
        List<Node> kids = n.children;
        // the siblings form a binary search tree ordered by name length, then by the
        // upper-cased names; a balanced tree coloured all black is what writers produce
        for (int i = 1; i < kids.size(); i++) {
            Node k = kids.get(i);
            int j = i - 1;
            while (j >= 0 && compare(kids.get(j).name, k.name) > 0) {
                kids.set(j + 1, kids.get(j));
                j--;
            }
            kids.set(j + 1, k);
        }
        for (int i = 0; i < kids.size(); i++) {
            number(kids.get(i), all);
        }
        n.child = tree(kids, 0, kids.size() - 1);
    }

    private static int tree(List<Node> kids, int lo, int hi) {
        if (lo > hi) {
            return NOSTREAM;
        }
        int mid = (lo + hi) / 2;
        Node m = kids.get(mid);
        m.left = tree(kids, lo, mid - 1);
        m.right = tree(kids, mid + 1, hi);
        return m.id;
    }

    private static int compare(String a, String b) {
        if (a.length() != b.length()) {
            return a.length() - b.length();
        }
        for (int i = 0; i < a.length(); i++) {
            int d = upper(a.charAt(i)) - upper(b.charAt(i));
            if (d != 0) {
                return d;
            }
        }
        return 0;
    }

    private static int upper(char c) {
        return c >= 'a' && c <= 'z' ? c - 32 : c;
    }

    private static void entry(byte[] dir, int o, Node n) {
        for (int i = 0; i < n.name.length(); i++) {
            put16(dir, o + i * 2, n.name.charAt(i));
        }
        put16(dir, o + 64, (n.name.length() + 1) * 2);
        dir[o + 66] = (byte) n.type;
        dir[o + 67] = 1;
        put32(dir, o + 68, n.left);
        put32(dir, o + 72, n.right);
        put32(dir, o + 76, n.child);
        if (n.type != 1) {
            put32(dir, o + 116, n.start);
            put32(dir, o + 120, n.data == null ? 0 : n.data.length);
        }
    }

    private static int chain(List<Integer> fat, java.io.ByteArrayOutputStream body, byte[] data) {
        int first = fat.size();
        int count = Math.max(1, (data.length + SECTOR - 1) / SECTOR);
        for (int i = 0; i < count; i++) {
            fat.add(Integer.valueOf(i == count - 1 ? END : first + i + 1));
        }
        body.write(data, 0, data.length);
        int rest = count * SECTOR - data.length;
        for (int i = 0; i < rest; i++) {
            body.write(0);
        }
        return first;
    }

    private static void pad(java.io.ByteArrayOutputStream out, int unit) {
        while (out.size() % unit != 0) {
            out.write(0);
        }
    }

    private static void fill(byte[] b, int v) {
        for (int i = 0; i + 3 < b.length; i += 4) {
            put32(b, i, v);
        }
    }

    private static void put16(byte[] b, int o, int v) {
        b[o] = (byte) v;
        b[o + 1] = (byte) (v >> 8);
    }

    private static void put32(byte[] b, int o, int v) {
        b[o] = (byte) v;
        b[o + 1] = (byte) (v >> 8);
        b[o + 2] = (byte) (v >> 16);
        b[o + 3] = (byte) (v >> 24);
    }
}
