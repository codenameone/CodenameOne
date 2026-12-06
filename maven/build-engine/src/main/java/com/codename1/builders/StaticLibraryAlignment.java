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
package com.codename1.builders;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.List;

/**
 * Repairs static libraries whose 64-bit object members are not 8-byte aligned.
 *
 * <p>Old archives -- the ZBar {@code libzbar.a} shipped by the codescan and QR scanner
 * cn1libs is the known case -- were written by tools that padded members to 2 bytes only.
 * Some are misaligned inside the archive; the ZBar one is misaligned because its fat header
 * places the 64-bit slices at offsets that are not multiples of 8. Xcode up to 26.3 linked them. The linker in Xcode 26.6 refuses them outright
 * ("64-bit mach-o member 'codabar.o' not 8-byte aligned") and 27.x skips every such member,
 * so the archive contributes nothing and the link fails on its symbols. The build server
 * carries 26.6, 27.0 and 27.1 only, so no {@code ios.xcode_version} can avoid it, and the
 * developer usually cannot rebuild a library that came inside someone else's cn1lib.
 *
 * <p>Detection is plain Java over the archive bytes. The repair extracts every member of
 * every slice itself (unique file names, because an archive may hold two members of one
 * name and {@code ar -x} would let one overwrite the other), rebuilds each slice with
 * {@code libtool -static}, which aligns members and writes a fresh symbol table, and joins
 * the slices again with {@code lipo}. Slices are cut out by offset rather than with
 * {@code lipo -thin}, which reports a misaligned 64-bit slice as an empty archive.
 */
final class StaticLibraryAlignment {
    private static final byte[] AR_MAGIC = "!<arch>\n".getBytes(StandardCharsets.US_ASCII);
    private static final int AR_HEADER = 60;

    private StaticLibraryAlignment() {
    }

    /** One architecture slice: where it starts in the file and how long it is. */
    static final class Slice {
        final String label;
        final int offset;
        final int size;

        Slice(String label, int offset, int size) {
            this.label = label;
            this.offset = offset;
            this.size = size;
        }
    }

    /** One archive member's name and data, relative to the whole file. */
    static final class Member {
        final String name;
        final int dataOffset;
        final int dataSize;

        Member(String name, int dataOffset, int dataSize) {
            this.name = name;
            this.dataOffset = dataOffset;
            this.dataSize = dataSize;
        }
    }

    /** The slices of a fat or thin static library, or null if it is not one we understand. */
    static List<Slice> slices(byte[] b) {
        List<Slice> out = new ArrayList<Slice>();
        if (startsWith(b, 0, AR_MAGIC)) {
            out.add(new Slice("thin", 0, b.length));
            return out;
        }
        if (b.length < 8) {
            return null;
        }
        long magic = be32(b, 0);
        boolean fat64;
        if (magic == 0xCAFEBABEL) {
            fat64 = false;
        } else if (magic == 0xCAFEBABFL) {
            fat64 = true;
        } else {
            return null;
        }
        long n = be32(b, 4);
        int entry = fat64 ? 32 : 20;
        if (n <= 0 || n > 64 || 8 + n * entry > b.length) {
            return null;
        }
        for (int i = 0; i < n; i++) {
            int p = 8 + i * entry;
            long off = fat64 ? be64(b, p + 8) : be32(b, p + 8);
            long size = fat64 ? be64(b, p + 16) : be32(b, p + 12);
            if (off < 0 || size <= 0 || off + size > b.length) {
                return null;
            }
            out.add(new Slice("slice" + i, (int) off, (int) size));
        }
        return out;
    }

    /** The members of the archive in one slice, symbol tables excluded; null if malformed. */
    static List<Member> members(byte[] b, Slice s) {
        if (!startsWith(b, s.offset, AR_MAGIC)) {
            return null;
        }
        List<Member> out = new ArrayList<Member>();
        int end = s.offset + s.size;
        int p = s.offset + AR_MAGIC.length;
        while (p + AR_HEADER <= end) {
            String rawName = new String(b, p, 16, StandardCharsets.US_ASCII).trim();
            long size;
            try {
                size = Long.parseLong(new String(b, p + 48, 10, StandardCharsets.US_ASCII).trim());
            } catch (NumberFormatException ex) {
                return null;
            }
            int data = p + AR_HEADER;
            if (size < 0 || data + size > end) {
                return null;
            }
            String name = rawName;
            int nameLen = 0;
            if (rawName.startsWith("#1/")) {
                try {
                    nameLen = Integer.parseInt(rawName.substring(3).trim());
                } catch (NumberFormatException ex) {
                    return null;
                }
                if (nameLen < 0 || nameLen > size) {
                    return null;
                }
                name = new String(b, data, nameLen, StandardCharsets.US_ASCII);
                int nul = name.indexOf('\0');
                if (nul >= 0) {
                    name = name.substring(0, nul);
                }
            } else if (name.endsWith("/")) {
                name = name.substring(0, name.length() - 1);
            }
            if (!name.startsWith("__.SYMDEF") && !name.equals("") && !name.equals("/") && !name.equals("//")) {
                out.add(new Member(name, data + nameLen, (int) (size - nameLen)));
            }
            p = data + (int) size;
            if ((p & 1) != 0) {
                p++;
            }
        }
        return out;
    }

    /**
     * True if any 64-bit Mach-O member does not start on an 8-byte boundary OF THE FILE.
     *
     * <p>The file offset is what the linker checks, not the offset within the slice: the
     * ZBar library's members are aligned inside their slice, but its fat header puts the
     * arm64 slice at byte 2575268, four bytes off, which misaligns every member in it.
     */
    static boolean hasMisalignedMembers(byte[] b) {
        List<Slice> slices = slices(b);
        if (slices == null) {
            return false;
        }
        for (Slice s : slices) {
            List<Member> members = members(b, s);
            if (members == null) {
                continue;
            }
            for (Member m : members) {
                if (isMachO64(b, m.dataOffset, m.dataSize) && (m.dataOffset & 7) != 0) {
                    return true;
                }
            }
        }
        return false;
    }

    private static boolean isMachO64(byte[] b, int p, int size) {
        if (size < 4) {
            return false;
        }
        // MH_MAGIC_64 is 0xfeedfacf; little-endian objects store it as cf fa ed fe.
        return (b[p] & 0xff) == 0xcf && (b[p + 1] & 0xff) == 0xfa
                && (b[p + 2] & 0xff) == 0xed && (b[p + 3] & 0xff) == 0xfe;
    }

    /**
     * Rewrites {@code lib} in place when it has misaligned 64-bit members.
     *
     * @return true if the library was rewritten
     */
    static boolean realignIfNeeded(File lib, File workRoot, Executor ex) throws Exception {
        byte[] b = Files.readAllBytes(lib.toPath());
        if (!hasMisalignedMembers(b)) {
            return false;
        }
        List<Slice> slices = slices(b);
        File work = new File(workRoot, "realign-" + lib.getName() + "-" + System.nanoTime());
        if (!work.mkdirs()) {
            throw new IOException("Could not create " + work);
        }
        List<String> rebuilt = new ArrayList<String>();
        for (Slice s : slices) {
            List<Member> members = members(b, s);
            if (members == null || members.isEmpty()) {
                throw new IOException("Cannot read slice " + s.label + " of " + lib.getName());
            }
            File dir = new File(work, s.label);
            if (!dir.mkdirs()) {
                throw new IOException("Could not create " + dir);
            }
            List<String> cmd = new ArrayList<String>();
            cmd.add("xcrun");
            cmd.add("libtool");
            cmd.add("-static");
            cmd.add("-no_warning_for_no_symbols");
            cmd.add("-o");
            File out = new File(work, s.label + ".a");
            cmd.add(out.getAbsolutePath());
            int i = 0;
            for (Member m : members) {
                // Index prefix keeps two members of one name apart and keeps the order.
                File f = new File(dir, String.format("%04d_%s", i++, safeName(m.name)));
                try (OutputStream os = new FileOutputStream(f)) {
                    os.write(b, m.dataOffset, m.dataSize);
                }
                cmd.add(f.getAbsolutePath());
            }
            if (!ex.exec(work, cmd.toArray(new String[0])) || !out.isFile()) {
                throw new IOException("libtool could not rebuild slice " + s.label + " of " + lib.getName());
            }
            rebuilt.add(out.getAbsolutePath());
        }
        File result = new File(work, "result.a");
        if (rebuilt.size() == 1 && "thin".equals(slices.get(0).label)) {
            Files.copy(new File(rebuilt.get(0)).toPath(), result.toPath());
        } else {
            List<String> cmd = new ArrayList<String>();
            cmd.add("xcrun");
            cmd.add("lipo");
            cmd.add("-create");
            cmd.addAll(rebuilt);
            cmd.add("-output");
            cmd.add(result.getAbsolutePath());
            if (!ex.exec(work, cmd.toArray(new String[0])) || !result.isFile()) {
                throw new IOException("lipo could not join the rebuilt slices of " + lib.getName());
            }
        }
        if (hasMisalignedMembers(Files.readAllBytes(result.toPath()))) {
            throw new IOException("The rebuilt " + lib.getName() + " is still misaligned");
        }
        Files.copy(result.toPath(), lib.toPath(), java.nio.file.StandardCopyOption.REPLACE_EXISTING);
        return true;
    }

    private static String safeName(String name) {
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < name.length(); i++) {
            char c = name.charAt(i);
            sb.append(Character.isLetterOrDigit(c) || c == '.' || c == '_' || c == '-' ? c : '_');
        }
        return sb.length() == 0 ? "member.o" : sb.toString();
    }

    private static boolean startsWith(byte[] b, int p, byte[] prefix) {
        if (p < 0 || p + prefix.length > b.length) {
            return false;
        }
        for (int i = 0; i < prefix.length; i++) {
            if (b[p + i] != prefix[i]) {
                return false;
            }
        }
        return true;
    }

    private static long be32(byte[] b, int p) {
        return ((long) (b[p] & 0xff) << 24) | ((b[p + 1] & 0xff) << 16) | ((b[p + 2] & 0xff) << 8) | (b[p + 3] & 0xff);
    }

    private static long be64(byte[] b, int p) {
        return (be32(b, p) << 32) | be32(b, p + 4);
    }
}
