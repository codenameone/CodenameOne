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

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.Iterator;
import java.util.List;
import java.util.Map;

/// Reads the source of legacy macros so they can be reviewed and migrated, never run:
/// VBA projects ([MS-OVBA]) inside `.xlsm`/`.docm`/`.pptm` packages, binary `.xls`/`.doc`/`.ppt`
/// files and bare `vbaProject.bin` streams, and LibreOffice Basic libraries inside ODF
/// packages (`Basic/<library>/<module>.xml`).
///
/// Hostile input only ever yields an `IOException`: every length is checked against the
/// bytes that are really there and decompression is bounded.
public final class LegacyMacros {
    /// The most bytes one module's decompressed source may take.
    public static final int MAX_SOURCE = 4 * 1024 * 1024;
    /// The most modules a project may declare.
    public static final int MAX_MODULES = 2000;
    /// The most bytes all decompressed sources of one file may take together.
    public static final int MAX_TOTAL = 32 * 1024 * 1024;

    /// A standard (procedural) VBA module.
    public static final String STANDARD = "standard";
    /// A VBA class module.
    public static final String CLASS = "class";
    /// A VBA document module: the code behind a workbook, sheet or document.
    public static final String DOCUMENT = "document";
    /// A VBA user form's code.
    public static final String FORM = "form";
    /// A LibreOffice Basic module.
    public static final String BASIC = "basic";

    // Windows-1252 code points for bytes 0x80 to 0x9F; 0xFFFD where the code page has none
    private static final int[] CP1252 = {
        0x20ac, 0xfffd, 0x201a, 0x0192, 0x201e, 0x2026, 0x2020, 0x2021,
        0x02c6, 0x2030, 0x0160, 0x2039, 0x0152, 0xfffd, 0x017d, 0xfffd,
        0xfffd, 0x2018, 0x2019, 0x201c, 0x201d, 0x2022, 0x2013, 0x2014,
        0x02dc, 0x2122, 0x0161, 0x203a, 0x0153, 0xfffd, 0x017e, 0x0178};

    private LegacyMacros() {
    }

    /// One module of legacy macro source.
    public static final class Module {
        private final String name;
        private final String type;
        private final String language;
        private final String source;

        Module(String name, String type, String language, String source) {
            this.name = name;
            this.type = type;
            this.language = language;
            this.source = source;
        }

        /// The module's name, such as `Module1` or `ThisWorkbook`.
        ///
        /// #### Returns
        ///
        /// the name
        public String getName() {
            return name;
        }

        /// What kind of module it is: `STANDARD`, `CLASS`, `DOCUMENT`, `FORM` or `BASIC`.
        ///
        /// #### Returns
        ///
        /// the kind
        public String getType() {
            return type;
        }

        /// The language: `VBA` or `StarBasic`.
        ///
        /// #### Returns
        ///
        /// the language
        public String getLanguage() {
            return language;
        }

        /// The module's source text.
        ///
        /// #### Returns
        ///
        /// the source
        public String getSource() {
            return source;
        }
    }

    /// Reads every legacy macro module of a file, whatever its format.
    ///
    /// #### Parameters
    ///
    /// - `data`: an OOXML or ODF package, a compound file or a bare `vbaProject.bin`
    ///
    /// #### Returns
    ///
    /// the modules, empty when the file has none
    ///
    /// #### Throws
    ///
    /// - `IOException`: when the file or its macro project is malformed
    public static List<Module> read(byte[] data) throws IOException {
        if (data == null || data.length < 4) {
            throw new IOException("Not an office file");
        }
        if (CompoundFile.hasSignature(data)) {
            return readVba(CompoundFile.read(data));
        }
        if (data[0] != 'P' || data[1] != 'K') {
            throw new IOException("Not an office file");
        }
        Map<String, byte[]> parts = ZipParts.read(new ByteArrayInputStream(data), "package");
        List<Module> out = new ArrayList<Module>();
        Iterator<Map.Entry<String, byte[]>> it = parts.entrySet().iterator();
        while (it.hasNext()) {
            Map.Entry<String, byte[]> e = it.next();
            if (e.getKey().endsWith("vbaProject.bin") && CompoundFile.hasSignature(e.getValue())) {
                out.addAll(readVba(CompoundFile.read(e.getValue())));
            }
        }
        out.addAll(readBasic(parts));
        return out;
    }

    /// Reads the modules of a VBA project from the streams of its compound file.
    ///
    /// #### Parameters
    ///
    /// - `streams`: the streams by path, as `CompoundFile.read` returns them
    ///
    /// #### Returns
    ///
    /// the modules, empty when no stream is a VBA `dir`
    ///
    /// #### Throws
    ///
    /// - `IOException`: when the project is malformed
    public static List<Module> readVba(Map<String, byte[]> streams) throws IOException {
        List<Module> out = new ArrayList<Module>();
        int[] total = new int[1];
        List<String> dirs = new ArrayList<String>();
        Iterator<String> it = streams.keySet().iterator();
        while (it.hasNext()) {
            String k = it.next();
            if ("VBA/dir".equals(k) || k.endsWith("/VBA/dir")) {
                dirs.add(k);
            }
        }
        for (String dir : dirs) {
            String vbaPrefix = dir.substring(0, dir.length() - 3);
            String projectPrefix = vbaPrefix.substring(0, vbaPrefix.length() - 4);
            readProject(streams, vbaPrefix, streams.get(projectPrefix + "PROJECT"), total, out);
        }
        return out;
    }

    private static int u16(byte[] b, int o) {
        return (b[o] & 0xff) | ((b[o + 1] & 0xff) << 8);
    }

    private static int u32(byte[] b, int o) {
        return (b[o] & 0xff) | ((b[o + 1] & 0xff) << 8) | ((b[o + 2] & 0xff) << 16) | ((b[o + 3] & 0xff) << 24);
    }

    private static final class Entry {
        String name;
        String unicodeName;
        String stream;
        int offset = -1;
        boolean procedural = true;
    }

    // MS-OVBA 2.3.4.2: the dir stream is a sequence of id/size/data records; the module
    // records come between MODULENAME (0x19) and the module Terminator (0x2B)
    private static void readProject(Map<String, byte[]> streams, String prefix, byte[] project, int[] total,
            List<Module> out) throws IOException {
        byte[] dir = decompress(streams.get(prefix + "dir"), 0, MAX_SOURCE);
        int codePage = 1252;
        List<Entry> mods = new ArrayList<Entry>();
        Entry cur = null;
        int p = 0;
        while (p + 6 <= dir.length) {
            int id = u16(dir, p);
            int size = u32(dir, p + 2);
            p += 6;
            if (id == 0x0009) {
                // PROJECTVERSION: its Reserved field reads 4, but MajorVersion and MinorVersion take 6
                size = 6;
            }
            if (size < 0 || size > dir.length - p) {
                throw new IOException("Malformed VBA dir record " + id);
            }
            if (id == 0x0003 && size >= 2) {
                codePage = u16(dir, p);
            } else if (id == 0x0019) {
                if (mods.size() >= MAX_MODULES) {
                    throw new IOException("Too many VBA modules");
                }
                cur = new Entry();
                cur.name = decode(dir, p, size, codePage);
            } else if (cur != null) {
                if (id == 0x0047) {
                    cur.unicodeName = utf16(dir, p, size);
                } else if (id == 0x001A) {
                    cur.stream = decode(dir, p, size, codePage);
                } else if (id == 0x0032 && size > 0) {
                    cur.stream = utf16(dir, p, size);
                } else if (id == 0x0031 && size >= 4) {
                    cur.offset = u32(dir, p);
                } else if (id == 0x0022) {
                    cur.procedural = false;
                } else if (id == 0x002B) {
                    mods.add(cur);
                    cur = null;
                }
            }
            p += size;
            if (id == 0x0010) {
                break;
            }
        }
        Map<String, String> kinds = projectKinds(project, codePage);
        for (Entry m : mods) {
            String name = m.unicodeName != null && m.unicodeName.length() > 0 ? m.unicodeName : m.name;
            String streamName = m.stream == null ? m.name : m.stream;
            byte[] data = streams.get(prefix + streamName);
            if (data == null || m.offset < 0 || m.offset >= data.length) {
                throw new IOException("Missing or short VBA module stream " + streamName);
            }
            int budget = MAX_TOTAL - total[0];
            byte[] src = decompress(data, m.offset, budget < MAX_SOURCE ? budget : MAX_SOURCE);
            total[0] += src.length;
            String type = kinds.get(name);
            if (type == null) {
                type = m.procedural ? STANDARD : CLASS;
            }
            out.add(new Module(name, type, "VBA", decode(src, 0, src.length, codePage)));
        }
    }

    // The PROJECT stream (MS-OVBA 2.3.1) names each module as Module=, Class=, Document= or
    // BaseClass= (a form); the dir stream only says procedural or not
    private static Map<String, String> projectKinds(byte[] project, int codePage) {
        Map<String, String> kinds = new HashMap<String, String>();
        if (project == null) {
            return kinds;
        }
        String text = decode(project, 0, project.length < MAX_SOURCE ? project.length : MAX_SOURCE, codePage);
        int start = 0;
        while (start < text.length()) {
            int end = start;
            while (end < text.length() && text.charAt(end) != '\r' && text.charAt(end) != '\n') {
                end++;
            }
            String line = text.substring(start, end);
            start = end + 1;
            if (line.startsWith("[")) {
                break;
            }
            int eq = line.indexOf('=');
            if (eq <= 0) {
                continue;
            }
            String key = line.substring(0, eq);
            String value = line.substring(eq + 1);
            if ("Document".equals(key)) {
                int slash = value.indexOf('/');
                kinds.put(slash < 0 ? value : value.substring(0, slash), DOCUMENT);
            } else if ("Class".equals(key)) {
                kinds.put(value, CLASS);
            } else if ("BaseClass".equals(key)) {
                kinds.put(value, FORM);
            } else if ("Module".equals(key)) {
                kinds.put(value, STANDARD);
            }
        }
        return kinds;
    }

    /// Decompresses an [MS-OVBA] 2.4.1 compressed container.
    ///
    /// #### Parameters
    ///
    /// - `data`: the bytes holding the container
    /// - `offset`: where the container's signature byte is
    /// - `max`: the most bytes the result may take
    ///
    /// #### Returns
    ///
    /// the decompressed bytes
    ///
    /// #### Throws
    ///
    /// - `IOException`: when the container is malformed or decompresses past `max`
    public static byte[] decompress(byte[] data, int offset, int max) throws IOException {
        if (data == null || offset < 0 || offset >= data.length || data[offset] != 1) {
            throw new IOException("Not a VBA compressed container");
        }
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        byte[] buf = new byte[4096];
        int p = offset + 1;
        while (p < data.length) {
            if (p + 2 > data.length) {
                throw new IOException("Truncated VBA chunk header");
            }
            int header = u16(data, p);
            if (((header >> 12) & 7) != 3) {
                throw new IOException("Bad VBA chunk signature");
            }
            int chunkEnd = p + (header & 0x0FFF) + 3;
            if (chunkEnd > data.length) {
                chunkEnd = data.length;
            }
            p += 2;
            int n = 0;
            if ((header & 0x8000) == 0) {
                // a raw chunk: 4096 bytes stored as they are
                if (p + 4096 > data.length) {
                    throw new IOException("Truncated raw VBA chunk");
                }
                System.arraycopy(data, p, buf, 0, 4096);
                n = 4096;
                p += 4096;
            } else {
                while (p < chunkEnd && n < 4096) {
                    int flags = data[p++] & 0xff;
                    for (int bit = 0; bit < 8 && p < chunkEnd && n < 4096; bit++) {
                        if ((flags & (1 << bit)) == 0) {
                            buf[n++] = data[p++];
                        } else {
                            if (p + 2 > chunkEnd) {
                                throw new IOException("Truncated VBA copy token");
                            }
                            int token = u16(data, p);
                            p += 2;
                            // the offset field grows with the bytes already in this chunk, 4 to 12 bits
                            int bitCount = 4;
                            while ((1 << bitCount) < n) {
                                bitCount++;
                            }
                            int length = (token & (0xFFFF >> bitCount)) + 3;
                            int distance = (token >> (16 - bitCount)) + 1;
                            if (distance > n || n + length > 4096) {
                                throw new IOException("Bad VBA copy token");
                            }
                            for (int k = 0; k < length; k++) {
                                buf[n] = buf[n - distance];
                                n++;
                            }
                        }
                    }
                }
                p = chunkEnd;
            }
            if (out.size() + n > max) {
                throw new IOException("VBA source too large");
            }
            out.write(buf, 0, n);
        }
        return out.toByteArray();
    }

    // Code page 65001 is UTF-8 and 1252 is Windows Latin; any other single byte code page
    // decodes as Latin-1, which keeps every ASCII keyword and identifier exact
    static String decode(byte[] b, int off, int len, int codePage) {
        if (codePage == 65001) {
            try {
                return new String(b, off, len, "UTF-8");
            } catch (java.io.UnsupportedEncodingException e) {
                // UTF-8 always exists; Latin-1 below is the fallback regardless
                codePage = 28591;
            }
        }
        StringBuilder s = new StringBuilder(len);
        for (int i = 0; i < len; i++) {
            int c = b[off + i] & 0xff;
            if (codePage == 1252 && c >= 0x80 && c < 0xA0) {
                s.append((char) CP1252[c - 0x80]);
            } else {
                s.append((char) c);
            }
        }
        return s.toString();
    }

    private static String utf16(byte[] b, int off, int len) {
        StringBuilder s = new StringBuilder(len / 2);
        for (int i = 0; i + 1 < len; i += 2) {
            s.append((char) u16(b, off + i));
        }
        return s.toString();
    }

    /// Reads the LibreOffice Basic modules of an ODF package.
    ///
    /// #### Parameters
    ///
    /// - `parts`: the package's entries by name
    ///
    /// #### Returns
    ///
    /// the modules, empty when it has none
    ///
    /// #### Throws
    ///
    /// - `IOException`: when a module's XML is malformed
    public static List<Module> readBasic(Map<String, byte[]> parts) throws IOException {
        List<Module> out = new ArrayList<Module>();
        Iterator<Map.Entry<String, byte[]>> it = parts.entrySet().iterator();
        while (it.hasNext()) {
            Map.Entry<String, byte[]> e = it.next();
            String n = e.getKey();
            if (!n.startsWith("Basic/") || !n.endsWith(".xml") || n.endsWith("/script-lb.xml")
                    || n.endsWith("/script-lc.xml")) {
                continue;
            }
            if (out.size() >= MAX_MODULES) {
                throw new IOException("Too many Basic modules");
            }
            Module m = basicModule(e.getValue());
            if (m != null) {
                out.add(m);
            }
        }
        return out;
    }

    /// Reads one `script:module` document of a Basic library.
    ///
    /// #### Parameters
    ///
    /// - `xml`: the module document
    ///
    /// #### Returns
    ///
    /// the module, or null when the document is not one
    ///
    /// #### Throws
    ///
    /// - `IOException`: when it is malformed
    public static Module basicModule(byte[] xml) throws IOException {
        if (xml == null || xml.length > MAX_SOURCE) {
            throw new IOException("Basic module missing or too large");
        }
        String s = new String(xml, "UTF-8");
        int open = s.indexOf("<script:module");
        if (open < 0) {
            return null;
        }
        int tagEnd = s.indexOf('>', open);
        if (tagEnd < 0) {
            throw new IOException("Malformed Basic module");
        }
        String tag = s.substring(open, tagEnd);
        String name = attribute(tag, "script:name");
        if (name == null) {
            name = "Module";
        }
        if (tag.endsWith("/")) {
            return new Module(name, BASIC, "StarBasic", "");
        }
        int close = s.indexOf("</script:module>", tagEnd);
        if (close < 0) {
            throw new IOException("Malformed Basic module");
        }
        return new Module(name, BASIC, "StarBasic", unescape(s.substring(tagEnd + 1, close)));
    }

    private static String attribute(String tag, String name) throws IOException {
        int i = tag.indexOf(name + "=");
        if (i < 0) {
            return null;
        }
        int q = i + name.length() + 1;
        if (q >= tag.length()) {
            throw new IOException("Malformed Basic module");
        }
        char quote = tag.charAt(q);
        int end = tag.indexOf(quote, q + 1);
        if (end < 0 || quote != '"' && quote != '\'') {
            throw new IOException("Malformed Basic module");
        }
        return unescape(tag.substring(q + 1, end));
    }

    static String unescape(String s) throws IOException {
        StringBuilder b = new StringBuilder(s.length());
        int i = 0;
        while (i < s.length()) {
            char c = s.charAt(i);
            if (c == '<' && s.startsWith("<![CDATA[", i)) {
                int end = s.indexOf("]]>", i);
                if (end < 0) {
                    throw new IOException("Unterminated CDATA");
                }
                b.append(s.substring(i + 9, end));
                i = end + 3;
            } else if (c == '&') {
                int semi = s.indexOf(';', i);
                if (semi < 0 || semi - i > 10) {
                    throw new IOException("Bad entity");
                }
                b.append(entity(s.substring(i + 1, semi)));
                i = semi + 1;
            } else {
                b.append(c);
                i++;
            }
        }
        return b.toString();
    }

    private static char entity(String ent) throws IOException {
        if ("lt".equals(ent)) {
            return '<';
        }
        if ("gt".equals(ent)) {
            return '>';
        }
        if ("amp".equals(ent)) {
            return '&';
        }
        if ("quot".equals(ent)) {
            return '"';
        }
        if ("apos".equals(ent)) {
            return '\'';
        }
        if (ent.length() > 1 && ent.charAt(0) == '#') {
            boolean hex = ent.charAt(1) == 'x' || ent.charAt(1) == 'X';
            int radix = hex ? 16 : 10;
            int v = 0;
            int from = hex ? 2 : 1;
            for (int i = from; i < ent.length(); i++) {
                char ch = ent.charAt(i);
                int d = ch >= '0' && ch <= '9' ? ch - '0' : ch >= 'a' && ch <= 'f' ? ch - 'a' + 10
                        : ch >= 'A' && ch <= 'F' ? ch - 'A' + 10 : 99;
                if (d >= radix || v > 0x10000) {
                    throw new IOException("Bad entity");
                }
                v = v * radix + d;
            }
            if (ent.length() > from && v > 0 && v < 0x10000) {
                return (char) v;
            }
        }
        throw new IOException("Bad entity &" + ent + ";");
    }
}
