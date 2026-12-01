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
package com.codename1.impl.office;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;

/// The entries of an office package (DOCX, ODT), read whole into memory under a budget.
///
/// The parts of a package can come in any order -- Word writes the body before the styles it
/// uses -- so a reader needs them all before it can interpret any. A compressed entry can
/// unpack to a thousand times its size, so both the total and the number of entries are capped.
public final class ZipParts {
    /// The most bytes a package may unpack to: every part is held in memory at once, and
    /// buffering one briefly needs twice its size, so this has to fit a phone.
    public static final long MAX_TOTAL = 64L * 1024 * 1024;

    /// The most entries a package may have.
    public static final int MAX_ENTRIES = 20000;

    private ZipParts() {
    }

    /// Reads every file entry under the `MAX_TOTAL` budget. Names lose a leading slash.
    public static Map<String, byte[]> read(InputStream in, String kind) throws IOException {
        return read(in, kind, MAX_TOTAL);
    }

    /// Reads every file entry under a budget of the caller's own, for a format whose
    /// packages legitimately carry more, such as design files full of bitmaps. Names lose a
    /// leading slash.
    ///
    /// #### Parameters
    ///
    /// - `in`: the package
    /// - `kind`: what the package is, for error messages
    /// - `maxTotal`: the most bytes the entries may unpack to, together
    public static Map<String, byte[]> read(InputStream in, String kind, long maxTotal) throws IOException {
        ZipInputStream zip = new ZipInputStream(in);
        Map<String, byte[]> parts = new LinkedHashMap<String, byte[]>();
        long left = maxTotal;
        int entries = 0;
        byte[] buffer = new byte[8192];
        try {
            for (ZipEntry e = zip.getNextEntry(); e != null; e = zip.getNextEntry()) {
                if (++entries > MAX_ENTRIES) { //NOPMD AssignmentInOperand - the entry count bounds a hostile archive
                    throw new IOException("The " + kind + " has more than " + MAX_ENTRIES
                            + " entries");
                }
                if (e.isDirectory()) {
                    continue;
                }
                String name = e.getName();
                while (name.startsWith("/")) {
                    name = name.substring(1);
                }
                if (!isSafeName(name)) {
                    // drained through the budget below and dropped: see isSafeName
                    for (int n = zip.read(buffer); n > 0; n = zip.read(buffer)) {
                        left -= n;
                        if (left < 0) {
                            throw new IOException("The " + kind + " unpacks to more than " + maxTotal
                                    + " bytes");
                        }
                    }
                    continue;
                }
                ByteArrayOutputStream out = new ByteArrayOutputStream();
                for (int n = zip.read(buffer); n > 0; n = zip.read(buffer)) {
                    left -= n;
                    if (left < 0) {
                        throw new IOException("The " + kind + " unpacks to more than " + maxTotal
                                + " bytes");
                    }
                    out.write(buffer, 0, n);
                }
                parts.put(name, out.toByteArray());
                zip.closeEntry();
            }
        } catch (IllegalArgumentException e) {
            throw damaged(kind, e);
        } catch (IndexOutOfBoundsException e) {
            throw damaged(kind, e);
        }
        if (parts.isEmpty()) {
            throw new IOException("Not a " + kind + ": the file is not a ZIP package");
        }
        return parts;
    }

    /// Whether an entry name (with any leading slash already removed) is one a package may
    /// carry. A name with a `..` segment, a backslash, a drive or scheme colon or a control
    /// character is the zip-slip shape: harmless while parts live only in memory, but a part
    /// passed through to a saved file, or extracted by any later tool, would land outside
    /// where it belongs. Such entries are dropped on reading, so nothing downstream sees them.
    ///
    /// #### Parameters
    ///
    /// - `name`: the entry name
    ///
    /// #### Returns
    ///
    /// true when the name is a plain relative path
    public static boolean isSafeName(String name) {
        if (name == null || name.length() == 0) {
            return false;
        }
        int segment = 0;
        for (int i = 0; i <= name.length(); i++) {
            char c = i == name.length() ? '/' : name.charAt(i);
            if (c == '/') {
                if (i - segment == 2 && name.charAt(segment) == '.' && name.charAt(segment + 1) == '.') {
                    return false;
                }
                segment = i + 1;
            } else if (c < 0x20 || c == 0x7f || c == '\\' || c == ':') {
                return false;
            }
        }
        return true;
    }

    /// The entries of a package read one at a time, as the streaming readers do, under the
    /// same caps as [#read(InputStream, String)]: no more than `MAX_ENTRIES` entries and
    /// `MAX_TOTAL` bytes unpacked in all. Bytes an entry is skipped over count too, since
    /// skipping an entry still inflates it. Entries whose names fail [#isSafeName(String)] are
    /// never returned. The guard is itself the stream of the current entry; closing it does
    /// nothing.
    public static final class Guard extends InputStream {
        private final ZipInputStream zip;
        private final String kind;
        private final byte[] skip = new byte[8192];
        private long left = MAX_TOTAL;
        private int entries;

        /// Guards a ZIP stream.
        ///
        /// #### Parameters
        ///
        /// - `zip`: the archive
        /// - `kind`: what the package is, for error messages
        public Guard(ZipInputStream zip, String kind) {
            this.zip = zip;
            this.kind = kind;
        }

        /// The next entry with a safe name, after draining what is left of the current one.
        ///
        /// #### Returns
        ///
        /// the entry, or null at the end of the archive
        ///
        /// #### Throws
        ///
        /// - `IOException`: past a cap, or when the archive is damaged
        public ZipEntry next() throws IOException {
            while (true) {
                drain();
                ZipEntry e;
                try {
                    e = zip.getNextEntry();
                } catch (IllegalArgumentException err) {
                    throw damaged(kind, err);
                }
                if (e == null) {
                    return null;
                }
                if (++entries > MAX_ENTRIES) { //NOPMD AssignmentInOperand - the entry count bounds a hostile archive
                    throw new IOException("The " + kind + " has more than " + MAX_ENTRIES + " entries");
                }
                String name = e.getName();
                while (name.startsWith("/")) {
                    name = name.substring(1);
                }
                if (isSafeName(name)) {
                    return e;
                }
            }
        }

        /// Drains the current entry through the budget and closes it.
        ///
        /// #### Throws
        ///
        /// - `IOException`: past the byte cap
        public void closeEntry() throws IOException {
            drain();
            zip.closeEntry();
        }

        private void drain() throws IOException {
            int n = read(skip, 0, skip.length);
            while (n > 0) {
                n = read(skip, 0, skip.length);
            }
        }

        private void count(int n) throws IOException {
            left -= n;
            if (left < 0) {
                throw new IOException("The " + kind + " unpacks to more than " + MAX_TOTAL + " bytes");
            }
        }

        @Override
        public int read() throws IOException {
            int c = zip.read();
            if (c >= 0) {
                count(1);
            }
            return c;
        }

        @Override
        public int read(byte[] b, int off, int len) throws IOException {
            int n;
            try {
                n = zip.read(b, off, len);
            } catch (IllegalArgumentException err) {
                throw damaged(kind, err);
            } catch (IndexOutOfBoundsException err) {
                throw damaged(kind, err);
            }
            if (n > 0) {
                count(n);
            }
            return n;
        }

        @Override
        public void close() {
            // the archive outlives each entry
        }
    }

    private static IOException damaged(String kind, RuntimeException cause) {
        IOException e = new IOException("The " + kind + " is damaged: " + cause.getMessage());
        e.initCause(cause);
        return e;
    }

    /// Resolves a relationship target against the directory of the part that names it.
    public static String resolve(String base, String target) {
        if (target.startsWith("/")) {
            return target.substring(1);
        }
        int slash = base.lastIndexOf('/');
        String dir = slash < 0 ? "" : base.substring(0, slash + 1);
        String path = dir + target;
        StringBuilder out = new StringBuilder();
        String[] segs = split(path);
        java.util.List<String> stack = new java.util.ArrayList<String>();
        for (String s : segs) {
            if ("..".equals(s)) {
                if (!stack.isEmpty()) {
                    stack.remove(stack.size() - 1);
                }
            } else if (s.length() > 0 && !".".equals(s)) {
                stack.add(s);
            }
        }
        for (int i = 0; i < stack.size(); i++) {
            if (i > 0) {
                out.append('/');
            }
            out.append(stack.get(i));
        }
        return out.toString();
    }

    private static String[] split(String path) {
        java.util.List<String> out = new java.util.ArrayList<String>();
        int start = 0;
        for (int i = 0; i <= path.length(); i++) {
            if (i == path.length() || path.charAt(i) == '/') {
                out.add(path.substring(start, i));
                start = i + 1;
            }
        }
        return out.toArray(new String[out.size()]);
    }
}
