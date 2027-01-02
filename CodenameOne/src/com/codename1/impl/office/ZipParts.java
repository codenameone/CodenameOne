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

import com.codename1.io.FileSystemStorage;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.zip.CRC32;
import java.util.zip.DataFormatException;
import java.util.zip.Inflater;
import java.util.zip.ZipEntry;
import java.util.zip.ZipException;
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

    /// How many times its own size a package may unpack to beyond `MAX_TOTAL`. A bomb
    /// relies on deflate's ratio of about a thousand; a real package of text compresses
    /// twenty to thirty times, so a large document passes while a bomb still stops early.
    public static final int MAX_RATIO = 32;

    /// The most bytes any package may unpack to, whatever its size.
    public static final long MAX_SCALED = 1024L * 1024 * 1024;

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
        return read(in, kind, maxTotal, MAX_SCALED);
    }

    /// Reads every file entry under a budget of the caller's own and a ceiling of its own, for
    /// a format whose packages carry media that is already compressed, such as presentations
    /// with movies. The package may be up to half the ceiling, and its entries may unpack to
    /// `MAX_RATIO` times its size, never past the ceiling. Names lose a leading slash.
    ///
    /// #### Parameters
    ///
    /// - `in`: the package
    /// - `kind`: what the package is, for error messages
    /// - `maxTotal`: the most bytes the entries may unpack to, together, whatever the package's size
    /// - `ceiling`: the most the budget grows to with a large package
    public static Map<String, byte[]> read(InputStream in, String kind, long maxTotal, long ceiling)
            throws IOException {
        // Buffered whole so a package the sequential reader refuses can be read again from
        // its central directory. LibreOffice writes the entries of a password-protected ODF
        // package STORED with a data descriptor (sizes after the data), which a sequential
        // reader cannot delimit and java.util.zip.ZipInputStream rejects on every platform.
        ByteArrayOutputStream raw = new ByteArrayOutputStream();
        byte[] chunk = new byte[8192];
        // the package itself is already in the caller's memory, so its own size is bounded by
        // what the device could load rather than by the unpack budget
        long rawCap = Math.min(Integer.MAX_VALUE - 16, Math.max(maxTotal, ceiling / 2));
        long rawLeft = rawCap;
        for (int n = in.read(chunk); n > 0; n = in.read(chunk)) {
            rawLeft -= n;
            if (rawLeft < 0) {
                throw new IOException("The " + kind + " is larger than " + rawCap + " bytes");
            }
            raw.write(chunk, 0, n);
        }
        byte[] data = raw.toByteArray();
        // a flat budget refused a 45 MB text file, whose 11 MB package unpacks to 250 MB;
        // the budget grows with the package, at a ratio no bomb stays under
        maxTotal = Math.max(maxTotal, Math.min(ceiling, (long) data.length * MAX_RATIO));
        Map<String, byte[]> parts;
        try {
            parts = readSequential(new ByteArrayInputStream(data), kind, maxTotal);
        } catch (ZipException e) {
            if (findEndOfCentralDirectory(data) < 0) {
                throw e;
            }
            // also a valid package whose deflate stream a sequential reader misreads past a
            // data descriptor ("invalid stored block lengths"): the central directory has the
            // sizes, and every entry is still checked against its CRC
            parts = readCentral(data, kind, maxTotal);
        }
        return canonicalCase(parts);
    }

    /// Renames entries to the spelling the package itself uses for them. OPC part names are
    /// case-insensitive, and some writers store `[content_types].xml` or
    /// `xl/sharedstrings.xml` while the relationships say `xl/sharedStrings.xml`; Excel and
    /// Word open those. The spellings come from every relationship target and content-type
    /// override; an entry is renamed only when it differs from one of them in case alone and
    /// the exact name is not also present. Package-private for the regression test.
    static Map<String, byte[]> canonicalCase(Map<String, byte[]> parts) {
        Map<String, String> wanted = new HashMap<String, String>();
        wanted.put(asciiLower("[Content_Types].xml"), "[Content_Types].xml");
        List<String> right = new ArrayList<String>();
        for (Map.Entry<String, byte[]> e : parts.entrySet()) {
            String key = e.getKey();
            String lower = asciiLower(key);
            boolean rels = lower.endsWith(".rels");
            if (!rels && !"[content_types].xml".equals(lower)) {
                continue;
            }
            String source = "";
            int at = lower.lastIndexOf("_rels/");
            if (rels && at >= 0) {
                source = key.substring(0, at) + key.substring(at + 6, key.length() - 5);
            }
            String xml = latin1(e.getValue());
            collect(xml, rels ? "Target=" : "PartName=", source, parts, wanted, right);
        }
        // one reference may spell a part as it is stored and another not: the first resolves
        // already, and keeps doing so
        for (String exact : right) {
            wanted.put(asciiLower(exact), exact);
        }
        boolean any = false;
        for (String key : parts.keySet()) {
            String c = wanted.get(asciiLower(key));
            if (c != null && !c.equals(key) && !parts.containsKey(c)) {
                any = true;
                break;
            }
        }
        if (!any) {
            return parts;
        }
        Map<String, byte[]> out = new LinkedHashMap<String, byte[]>();
        for (Map.Entry<String, byte[]> e : parts.entrySet()) {
            String key = e.getKey();
            String c = wanted.get(asciiLower(key));
            if (c != null && !c.equals(key) && !parts.containsKey(c) && !out.containsKey(c)) {
                key = c;
            }
            out.put(key, e.getValue());
        }
        return out;
    }

    /// Adds every value of `attribute` in `xml`, resolved against `source`, with the
    /// relationships part that would belong to it.
    private static void collect(String xml, String attribute, String source, Map<String, byte[]> parts,
            Map<String, String> wanted, List<String> right) {
        for (int i = xml.indexOf(attribute); i >= 0; i = xml.indexOf(attribute, i + 1)) {
            int q = i + attribute.length();
            if (q >= xml.length() || xml.charAt(q) != '"' && xml.charAt(q) != '\'') {
                continue;
            }
            int end = xml.indexOf(xml.charAt(q), q + 1);
            if (end < 0) {
                return;
            }
            String target = xml.substring(q + 1, end);
            if (target.indexOf(':') >= 0 || target.indexOf('&') >= 0) {
                // an external target, or one spelled with an entity: not a part name here
                continue;
            }
            String path = resolve(source, target);
            wanted.put(asciiLower(path), path);
            if (parts.containsKey(path)) {
                right.add(path);
            }
            int slash = path.lastIndexOf('/');
            String relsPart = path.substring(0, slash + 1) + "_rels/" + path.substring(slash + 1) + ".rels";
            wanted.put(asciiLower(relsPart), relsPart);
            if (parts.containsKey(relsPart)) {
                right.add(relsPart);
            }
        }
    }

    private static String latin1(byte[] b) {
        StringBuilder sb = new StringBuilder(b.length);
        for (byte c : b) {
            sb.append((char) (c & 0xff));
        }
        return sb.toString();
    }

    /// "an " before a kind that starts with a vowel ("an Excel workbook"), "a " otherwise.
    private static String article(String kind) {
        return kind.length() > 0 && "AEIOUaeiou".indexOf(kind.charAt(0)) >= 0 ? "an " : "a ";
    }

    /// Folds ASCII letters only: part names are compared without the device's locale.
    static String asciiLower(String s) {
        StringBuilder sb = new StringBuilder(s.length());
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            sb.append(c >= 'A' && c <= 'Z' ? (char) (c + 32) : c);
        }
        return sb.toString();
    }

    /// The offset of the end-of-central-directory record, or -1 when there is none.
    static int findEndOfCentralDirectory(byte[] d) {
        int stop = Math.max(0, d.length - 22 - 65535);
        for (int p = d.length - 22; p >= stop; p--) {
            if (u32(d, p) == 0x06054b50L) {
                return p;
            }
        }
        return -1;
    }

    static int u16(byte[] d, int p) {
        return (d[p] & 0xff) | ((d[p + 1] & 0xff) << 8);
    }

    static long u32(byte[] d, int p) {
        return (u16(d, p) | ((long) u16(d, p + 2) << 16)) & 0xffffffffL;
    }

    /// The entry names a ZIP package's central directory lists, without reading any entry.
    ///
    /// #### Parameters
    ///
    /// - `d`: the whole package
    ///
    /// #### Returns
    ///
    /// the names, or null when the bytes are not a readable ZIP package
    public static List<String> entryNames(byte[] d) {
        List<String> names = new ArrayList<String>();
        if (d == null || d.length < 22) {
            return null;
        }
        int end = findEndOfCentralDirectory(d);
        if (end < 0) {
            return null;
        }
        int count = u16(d, end + 10);
        long offset = u32(d, end + 16);
        if (count > MAX_ENTRIES || offset > d.length) {
            return null;
        }
        int p = (int) offset;
        try {
            for (int i = 0; i < count; i++) {
                if (p + 46 > d.length || u32(d, p) != 0x02014b50L) {
                    return null;
                }
                int nameLen = u16(d, p + 28);
                if (p + 46 + nameLen > d.length) {
                    return null;
                }
                names.add(new String(d, p + 46, nameLen, "UTF-8"));
                p += 46 + nameLen + u16(d, p + 30) + u16(d, p + 32);
            }
        } catch (IOException e) {
            return null;
        }
        return names;
    }

    /// Reads the entries through the central directory, which records every size up front.
    /// Package-private for the regression test.
    static Map<String, byte[]> readCentral(byte[] d, String kind, long maxTotal) throws IOException {
        Map<String, byte[]> parts = new LinkedHashMap<String, byte[]>();
        try {
            int end = findEndOfCentralDirectory(d);
            if (end < 0) {
                throw new IOException("Not " + article(kind) + kind + ": the file is not a ZIP package");
            }
            int count = u16(d, end + 10);
            long offset = u32(d, end + 16);
            if (count > MAX_ENTRIES) {
                throw new IOException("The " + kind + " has more than " + MAX_ENTRIES + " entries");
            }
            if (offset > d.length) {
                throw new IOException("The " + kind + " is damaged: bad central directory");
            }
            int p = (int) offset;
            long left = maxTotal;
            byte[] buffer = new byte[8192];
            for (int i = 0; i < count; i++) {
                // every field is read from inside the file: a damaged count or length is
                // refused here, not met as an index past the end of the array
                if (p + 46 > d.length || u32(d, p) != 0x02014b50L) {
                    throw new IOException("The " + kind + " is damaged: bad central directory");
                }
                int p0 = p;
                int flags = u16(d, p + 8);
                int method = u16(d, p + 10);
                long csize = u32(d, p + 20);
                int nameLen = u16(d, p + 28);
                int next = p + 46 + nameLen + u16(d, p + 30) + u16(d, p + 32);
                if (next > d.length) {
                    throw new IOException("The " + kind + " is damaged: bad central directory");
                }
                long local = u32(d, p + 42);
                String name = new String(d, p + 46, nameLen, "UTF-8");
                p = next;
                if (name.endsWith("/")) {
                    continue;
                }
                if ((flags & 1) != 0) {
                    throw new IOException("The " + kind + " uses ZIP encryption, which is not supported");
                }
                if (local + 30 > d.length || u32(d, (int) local) != 0x04034b50L) {
                    throw new IOException("The " + kind + " is damaged: bad local header");
                }
                // Only an entry that defers its sizes to a data descriptor may leave them out
                // of its local header; any other disagreement is a lying archive.
                if ((u16(d, (int) local + 6) & 8) == 0 && (u32(d, (int) local + 18) != csize
                        || u32(d, (int) local + 22) != u32(d, p0 + 24))) {
                    throw new IOException("The " + kind + " is damaged: local and central sizes differ");
                }
                long start = local + 30 + u16(d, (int) local + 26) + u16(d, (int) local + 28);
                if (start + csize > d.length) {
                    throw new IOException("The " + kind + " is damaged: truncated entry");
                }
                // Some writers store Windows separators (xl\\workbook.xml); read them as the
                // ZIP separator, so the traversal check below still sees every segment
                name = name.replace('\\', '/');
                while (name.startsWith("/")) {
                    name = name.substring(1);
                }
                ByteArrayOutputStream out = new ByteArrayOutputStream();
                if (method == 0) {
                    left -= csize;
                    if (left < 0) {
                        throw new IOException("The " + kind + " unpacks to more than " + maxTotal + " bytes");
                    }
                    out.write(d, (int) start, (int) csize);
                } else if (method == 8) {
                    Inflater inf = new Inflater(true);
                    try {
                        inf.setInput(d, (int) start, (int) csize);
                        while (!inf.finished()) {
                            int n = inf.inflate(buffer);
                            if (n == 0 && (inf.needsInput() || inf.needsDictionary())) {
                                break;
                            }
                            left -= n;
                            if (left < 0) {
                                throw new IOException("The " + kind + " unpacks to more than " + maxTotal
                                        + " bytes");
                            }
                            out.write(buffer, 0, n);
                        }
                    } catch (DataFormatException e) {
                        IOException io = new IOException("The " + kind + " is damaged: " + e.getMessage());
                        io.initCause(e);
                        throw io;
                    } finally {
                        inf.end();
                    }
                } else {
                    throw new IOException("The " + kind + " uses an unsupported ZIP compression method");
                }
                byte[] bytes = out.toByteArray();
                if (bytes.length != u32(d, p0 + 24)) {
                    throw new IOException("The " + kind + " is damaged: " + name + " is not the size it is said to be");
                }
                CRC32 crc = new CRC32();
                crc.update(bytes, 0, bytes.length);
                if (crc.getValue() != u32(d, p0 + 16)) {
                    throw new IOException("The " + kind + " is damaged: " + name + " fails its CRC");
                }
                if (isSafeName(name)) {
                    parts.put(name, bytes);
                }
            }
        } catch (IndexOutOfBoundsException e) {
            throw damaged(kind, e);
        }
        if (parts.isEmpty()) {
            throw new IOException("Not " + article(kind) + kind + ": the file is not a ZIP package");
        }
        return parts;
    }

    /// Reads a ZIP package on disk through its central directory, leaving every sound and
    /// movie ([ClipSource#isMedia(String)]) in the file. Each such entry is a key of the
    /// result with an empty array, and its [ClipSource] is put in `media`; every other entry
    /// is read and checked against its CRC as [#read(InputStream, String, long, long)] would.
    /// The unpack budget covers only the entries that are read.
    ///
    /// #### Parameters
    ///
    /// - `path`: the package, as `FileSystemStorage` names it
    /// - `kind`: what the package is, for error messages
    /// - `maxTotal`: the most bytes the read entries may unpack to
    /// - `ceiling`: the most the budget grows to with a large package
    /// - `media`: receives the entries left in the file
    ///
    /// #### Returns
    ///
    /// the entries by name
    ///
    /// #### Throws
    ///
    /// - `IOException`: when the file cannot be read or is not a ZIP package
    public static Map<String, byte[]> readFile(String path, String kind, long maxTotal, long ceiling,
            Map<String, ClipSource> media) throws IOException {
        return readFile(path, null, kind, maxTotal, ceiling, media);
    }

    /// Reads a password protected ZIP package as [#readFile(String, String, long, long, Map)]
    /// reads a plain one: only the parts read are decrypted, and each sound or movie stays
    /// in the encrypted file, decrypted when it is played or saved.
    ///
    /// #### Parameters
    ///
    /// - `pkg`: the opened encrypted file
    /// - `kind`: what the package is, for messages
    /// - `maxTotal`: the decompressed budget for a small package
    /// - `ceiling`: the most any package may decompress to
    /// - `media`: receives a [ClipSource] per sound or movie
    ///
    /// #### Returns
    ///
    /// the entries by name
    ///
    /// #### Throws
    ///
    /// - `IOException`: when the package cannot be read
    public static Map<String, byte[]> readFile(EncryptedPackageFile pkg, String kind, long maxTotal, long ceiling,
            Map<String, ClipSource> media) throws IOException {
        return readFile(pkg.path(), pkg, kind, maxTotal, ceiling, media);
    }

    @SuppressWarnings("PMD.ExcessiveParameterList")
    private static Map<String, byte[]> readFile(String path, EncryptedPackageFile pkg, String kind, long maxTotal,
            long ceiling, Map<String, ClipSource> media) throws IOException {
        FileSystemStorage fs = FileSystemStorage.getInstance();
        long length = pkg != null ? pkg.length() : fs.getLength(path);
        long modified = fs.getLastModified(path);
        int tailLength = (int) Math.min(length, 22 + 65535);
        byte[] tail = readAt(path, pkg, length - tailLength, tailLength);
        int end = findEndOfCentralDirectory(tail);
        if (end < 0) {
            throw new IOException("Not " + article(kind) + kind + ": the file is not a ZIP package");
        }
        int count = u16(tail, end + 10);
        long cdSize = u32(tail, end + 12);
        long cdOffset = u32(tail, end + 16);
        if (count == 0xffff || cdSize == 0xffffffffL || cdOffset == 0xffffffffL) {
            throw new IOException("The " + kind + " is larger than 4 GB, which is not supported");
        }
        if (count > MAX_ENTRIES) {
            throw new IOException("The " + kind + " has more than " + MAX_ENTRIES + " entries");
        }
        if (cdOffset + cdSize > length || cdSize > Integer.MAX_VALUE) {
            throw new IOException("The " + kind + " is damaged: bad central directory");
        }
        byte[] d = readAt(path, pkg, cdOffset, (int) cdSize);
        List<long[]> wanted = new ArrayList<long[]>();
        List<String> wantedNames = new ArrayList<String>();
        long packed = 0;
        try {
            int p = 0;
            for (int i = 0; i < count; i++) {
                if (u32(d, p) != 0x02014b50L) {
                    throw new IOException("The " + kind + " is damaged: bad central directory");
                }
                int flags = u16(d, p + 8);
                int method = u16(d, p + 10);
                long crc = u32(d, p + 16);
                long csize = u32(d, p + 20);
                long size = u32(d, p + 24);
                int nameLen = u16(d, p + 28);
                long local = u32(d, p + 42);
                String name = new String(d, p + 46, nameLen, "UTF-8");
                p += 46 + nameLen + u16(d, p + 30) + u16(d, p + 32);
                name = name.replace('\\', '/');
                while (name.startsWith("/")) {
                    name = name.substring(1);
                }
                if (name.endsWith("/") || !isSafeName(name)) {
                    continue;
                }
                if ((flags & 1) != 0) {
                    throw new IOException("The " + kind + " uses ZIP encryption, which is not supported");
                }
                if (method != 0 && method != 8) {
                    throw new IOException("The " + kind + " uses an unsupported ZIP compression method");
                }
                if (local + 30 + csize > length) {
                    throw new IOException("The " + kind + " is damaged: truncated entry");
                }
                if (ClipSource.isMedia(name)) {
                    media.put(name, pkg != null ? new ClipSource(pkg, name, local, method, csize, size, crc)
                            : new ClipSource(path, name, local, method, csize, size, crc, length, modified));
                } else {
                    wanted.add(new long[] {local, method, csize, size, crc});
                    wantedNames.add(name);
                    packed += csize;
                }
            }
        } catch (IndexOutOfBoundsException e) {
            throw damaged(kind, e);
        }
        long left = Math.max(maxTotal, Math.min(ceiling, packed * MAX_RATIO));
        Map<String, byte[]> parts = new LinkedHashMap<String, byte[]>();
        InputStream in = pkg != null ? pkg.openAt(0) : fs.openInputStream(path);
        try {
            long at = 0;
            int done = 0;
            // the entries in file order, so one pass over the file reads them all
            boolean[] read = new boolean[wanted.size()];
            while (done < read.length) {
                int next = -1;
                for (int i = 0; i < read.length; i++) {
                    if (!read[i] && (next < 0 || wanted.get(i)[0] < wanted.get(next)[0])) {
                        next = i;
                    }
                }
                read[next] = true;
                done++;
                long[] e = wanted.get(next);
                if (e[0] < at) {
                    throw new IOException("The " + kind + " is damaged: overlapping entries");
                }
                skip(in, e[0] - at);
                byte[] h = new byte[30];
                ClipSource.readFully(in, h);
                if (u32(h, 0) != 0x04034b50L) {
                    throw new IOException("The " + kind + " is damaged: bad local header");
                }
                int extra = u16(h, 26) + u16(h, 28);
                skip(in, extra);
                if (e[2] > left || e[2] > Integer.MAX_VALUE - 16) {
                    throw new IOException("The " + kind + " unpacks to more than " + maxTotal + " bytes");
                }
                byte[] c = new byte[(int) e[2]];
                ClipSource.readFully(in, c);
                at = e[0] + 30 + extra + e[2];
                byte[] bytes = c;
                if (e[1] == 8) {
                    bytes = inflate(c, left, kind, maxTotal);
                }
                left -= bytes.length;
                CRC32 crc = new CRC32();
                crc.update(bytes, 0, bytes.length);
                if (crc.getValue() != e[4] || bytes.length != e[3]) {
                    throw new IOException("The " + kind + " is damaged: " + wantedNames.get(next)
                            + " fails its CRC");
                }
                parts.put(wantedNames.get(next), bytes);
            }
        } finally {
            in.close();
        }
        for (String n : media.keySet()) {
            parts.put(n, new byte[0]);
        }
        return canonicalCase(parts);
    }

    private static byte[] inflate(byte[] c, long left, String kind, long maxTotal) throws IOException {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        byte[] buffer = new byte[8192];
        Inflater inf = new Inflater(true);
        try {
            inf.setInput(c, 0, c.length);
            while (!inf.finished()) {
                int n = inf.inflate(buffer);
                if (n == 0 && (inf.needsInput() || inf.needsDictionary())) {
                    break;
                }
                left -= n;
                if (left < 0) {
                    throw new IOException("The " + kind + " unpacks to more than " + maxTotal + " bytes");
                }
                out.write(buffer, 0, n);
            }
        } catch (DataFormatException e) {
            IOException io = new IOException("The " + kind + " is damaged: " + e.getMessage());
            io.initCause(e);
            throw io;
        } finally {
            inf.end();
        }
        return out.toByteArray();
    }

    private static byte[] readAt(String path, EncryptedPackageFile pkg, long offset, int length) throws IOException {
        InputStream in = pkg != null ? pkg.openAt(offset) : FileSystemStorage.getInstance().openInputStream(path);
        try {
            if (pkg == null) {
                skip(in, offset);
            }
            byte[] b = new byte[length];
            ClipSource.readFully(in, b);
            return b;
        } finally {
            in.close();
        }
    }

    private static void skip(InputStream in, long n) throws IOException {
        while (n > 0) {
            long s = in.skip(n);
            if (s <= 0) {
                if (in.read() < 0) {
                    throw new IOException("Unexpected end of file");
                }
                s = 1;
            }
            n -= s;
        }
    }

    private static Map<String, byte[]> readSequential(InputStream in, String kind, long maxTotal) throws IOException {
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
                // Some writers store Windows separators (xl\\workbook.xml); read them as the
                // ZIP separator, so the traversal check below still sees every segment
                name = name.replace('\\', '/');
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
            throw new IOException("Not " + article(kind) + kind + ": the file is not a ZIP package");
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

    // counts the bytes a ZIP stream takes from its source
    private static final class Counted extends java.io.FilterInputStream {
        long count;

        Counted(InputStream in) {
            super(in);
        }

        @Override
        public int read() throws IOException {
            int c = super.read();
            if (c >= 0) {
                count++;
            }
            return c;
        }

        @Override
        public int read(byte[] b, int off, int len) throws IOException {
            int n = super.read(b, off, len);
            if (n > 0) {
                count += n;
            }
            return n;
        }

        @Override
        public long skip(long n) throws IOException {
            long k = super.skip(n);
            count += k;
            return k;
        }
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
        private final Counted packed;
        private long unpacked;
        private int entries;

        /// Guards a ZIP stream under the flat `MAX_TOTAL` budget.
        ///
        /// #### Parameters
        ///
        /// - `zip`: the archive
        /// - `kind`: what the package is, for error messages
        public Guard(ZipInputStream zip, String kind) {
            this.zip = zip;
            this.kind = kind;
            this.packed = null;
        }

        /// Guards a package read from a stream. Past `MAX_TOTAL`, the budget grows with the
        /// compressed bytes read so far, at `MAX_RATIO` times them and to `MAX_SCALED` at
        /// most, as [#read(InputStream, String)] does for a package it has whole.
        ///
        /// #### Parameters
        ///
        /// - `in`: the package's bytes
        /// - `kind`: what the package is, for error messages
        public Guard(InputStream in, String kind) {
            this.packed = new Counted(in);
            this.zip = new ZipInputStream(packed);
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
            unpacked += n;
            long budget = MAX_TOTAL;
            if (packed != null) {
                budget = Math.max(budget, Math.min(MAX_SCALED, packed.count * MAX_RATIO));
            }
            if (unpacked > budget) {
                throw new IOException("The " + kind + " unpacks to more than " + budget + " bytes");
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
        List<String> stack = new ArrayList<String>();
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
        List<String> out = new ArrayList<String>();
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
