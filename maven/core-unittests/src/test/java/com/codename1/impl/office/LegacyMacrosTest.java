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

import org.junit.jupiter.api.Test;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Paths;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assertions.fail;

/// The legacy macro reader against a VBA project built in the test from [MS-OVBA], with a
/// compressor of the test's own, an ODF Basic library, and mangled copies of both.
class LegacyMacrosTest {
    private static final String MODULE1 = "Attribute VB_Name = \"Module1\"\r\nSub Hello()\r\n"
            + "    MsgBox \"Hello\" & \" \" & \"Hello\" & \" \" & \"Hello\"\r\nEnd Sub\r\n";
    private static final String BOOK = "Attribute VB_Name = \"ThisWorkbook\"\r\n"
            + "Private Sub Workbook_Open()\r\n    Shell \"calc.exe\"\r\nEnd Sub\r\n";

    // MS-OVBA 2.4.1.3.6 compression, greedy longest match within each 4096 byte chunk
    static byte[] compress(byte[] in) {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        out.write(1);
        for (int start = 0; start < in.length || start == 0 && in.length == 0; start += 4096) {
            int len = Math.min(4096, in.length - start);
            ByteArrayOutputStream c = new ByteArrayOutputStream();
            int pos = 0;
            while (pos < len) {
                int flagAt = c.size();
                c.write(0);
                byte[] tokens = new byte[17];
                int tn = 0;
                int flags = 0;
                for (int bit = 0; bit < 8 && pos < len; bit++) {
                    int bitCount = 4;
                    while ((1 << bitCount) < pos) {
                        bitCount++;
                    }
                    int maxLen = (0xFFFF >> bitCount) + 3;
                    int maxDist = 1 << (16 - bitCount);
                    int bestLen = 0;
                    int bestDist = 0;
                    for (int d = 1; d <= Math.min(pos, maxDist); d++) {
                        int l = 0;
                        while (l < maxLen && pos + l < len && in[start + pos + l] == in[start + pos + l - d]) {
                            l++;
                        }
                        if (l > bestLen) {
                            bestLen = l;
                            bestDist = d;
                        }
                    }
                    if (bestLen >= 3) {
                        int token = ((bestDist - 1) << (16 - bitCount)) | (bestLen - 3);
                        tokens[tn++] = (byte) token;
                        tokens[tn++] = (byte) (token >> 8);
                        flags |= 1 << bit;
                        pos += bestLen;
                    } else {
                        tokens[tn++] = in[start + pos];
                        pos++;
                    }
                }
                c.write(tokens, 0, tn);
                byte[] sofar = c.toByteArray();
                sofar[flagAt] = (byte) flags;
                c.reset();
                c.write(sofar, 0, sofar.length);
            }
            byte[] chunk = c.toByteArray();
            if (chunk.length > 4096 && len == 4096) {
                out.write(0xFF);
                out.write(0x3F);
                out.write(in, start, 4096);
            } else {
                int header = 0x8000 | 0x3000 | (chunk.length + 2 - 3);
                out.write(header & 0xff);
                out.write(header >> 8);
                out.write(chunk, 0, chunk.length);
            }
            if (in.length == 0) {
                break;
            }
        }
        return out.toByteArray();
    }

    private static void rec(ByteArrayOutputStream o, int id, byte[] data) {
        o.write(id & 0xff);
        o.write(id >> 8);
        int n = data.length;
        o.write(n & 0xff);
        o.write((n >> 8) & 0xff);
        o.write((n >> 16) & 0xff);
        o.write(n >>> 24);
        o.write(data, 0, data.length);
    }

    private static byte[] le(int v, int bytes) {
        byte[] b = new byte[bytes];
        for (int i = 0; i < bytes; i++) {
            b[i] = (byte) (v >> (8 * i));
        }
        return b;
    }

    private static void module(ByteArrayOutputStream dir, String name, int offset, boolean procedural) {
        byte[] ascii = name.getBytes(StandardCharsets.ISO_8859_1);
        rec(dir, 0x19, ascii);
        rec(dir, 0x47, name.getBytes(StandardCharsets.UTF_16LE));
        rec(dir, 0x1A, ascii);
        rec(dir, 0x32, name.getBytes(StandardCharsets.UTF_16LE));
        rec(dir, 0x1C, new byte[0]);
        rec(dir, 0x48, new byte[0]);
        rec(dir, 0x31, le(offset, 4));
        rec(dir, 0x1E, le(0, 4));
        rec(dir, 0x2C, le(0xFFFF, 2));
        rec(dir, procedural ? 0x21 : 0x22, new byte[0]);
        rec(dir, 0x2B, new byte[0]);
    }

    static Map<String, byte[]> project(Map<String, String> modules) {
        ByteArrayOutputStream dir = new ByteArrayOutputStream();
        rec(dir, 0x01, le(1, 4));
        rec(dir, 0x02, le(0x409, 4));
        rec(dir, 0x14, le(0x409, 4));
        rec(dir, 0x03, le(1252, 2));
        rec(dir, 0x04, "VBAProject".getBytes(StandardCharsets.ISO_8859_1));
        rec(dir, 0x05, new byte[0]);
        rec(dir, 0x40, new byte[0]);
        // PROJECTVERSION: the size field says 4 and six bytes follow
        byte[] version = {9, 0, 4, 0, 0, 0, 1, 2, 3, 4, 5, 6};
        dir.write(version, 0, version.length);
        rec(dir, 0x0F, le(modules.size(), 2));
        rec(dir, 0x13, le(0xFFFF, 2));
        Map<String, byte[]> streams = new LinkedHashMap<String, byte[]>();
        StringBuilder proj = new StringBuilder("ID=\"{00000000-0000-0000-0000-000000000000}\"\r\n");
        for (Map.Entry<String, String> m : modules.entrySet()) {
            String name = m.getKey();
            boolean doc = name.startsWith("This");
            boolean cls = name.startsWith("Class");
            proj.append(doc ? "Document=" + name + "/&H00000000" : cls ? "Class=" + name : "Module=" + name).append("\r\n");
            byte[] cache = new byte[37];
            module(dir, name, cache.length, !(doc || cls));
            byte[] src = compress(m.getValue().getBytes(StandardCharsets.ISO_8859_1));
            byte[] stream = new byte[cache.length + src.length];
            System.arraycopy(src, 0, stream, cache.length, src.length);
            streams.put("VBA/" + name, stream);
        }
        proj.append("[Host Extender Info]\r\nModule=Bogus\r\n");
        rec(dir, 0x10, new byte[0]);
        dir.write(0);
        dir.write(0);
        dir.write(0);
        dir.write(0);
        streams.put("VBA/dir", compress(dir.toByteArray()));
        streams.put("VBA/_VBA_PROJECT", new byte[] {(byte) 0xCC, 0x61, (byte) 0xFF, (byte) 0xFF, 0, 0, 0});
        streams.put("PROJECT", proj.toString().getBytes(StandardCharsets.ISO_8859_1));
        return streams;
    }

    static byte[] vbaProjectBin() {
        Map<String, String> m = new LinkedHashMap<String, String>();
        m.put("ThisWorkbook", BOOK);
        m.put("Module1", MODULE1);
        m.put("Class1", "Attribute VB_Name = \"Class1\"\r\nPublic Value As Long\r\n");
        return CompoundFileWriter.write(project(m));
    }

    static byte[] zip(Map<String, byte[]> entries) throws IOException {
        ByteArrayOutputStream bo = new ByteArrayOutputStream();
        ZipOutputStream z = new ZipOutputStream(bo);
        for (Map.Entry<String, byte[]> e : entries.entrySet()) {
            z.putNextEntry(new ZipEntry(e.getKey()));
            z.write(e.getValue());
            z.closeEntry();
        }
        z.close();
        return bo.toByteArray();
    }

    @Test
    void roundTripsTheCompressor() throws IOException {
        Random r = new Random(5);
        byte[] text = new byte[20000];
        for (int i = 0; i < text.length; i++) {
            text[i] = (byte) ("Sub Foo()\r\n End Sub ".charAt(i % 20) + (i % 997 == 0 ? 1 : 0));
        }
        assertArrayEquals(text, LegacyMacros.decompress(compress(text), 0, 1 << 20));
        byte[] noise = new byte[8192];
        r.nextBytes(noise);
        byte[] packed = compress(noise);
        assertEquals(0x3F, packed[2] & 0xff, "random bytes go into raw chunks");
        assertArrayEquals(noise, LegacyMacros.decompress(packed, 0, 1 << 20));
        assertThrows(IOException.class, () -> LegacyMacros.decompress(compress(text), 0, 1000));
    }

    @Test
    void readsModulesOfAVbaProject() throws IOException {
        List<LegacyMacros.Module> mods = LegacyMacros.read(vbaProjectBin());
        assertEquals(3, mods.size());
        assertEquals("ThisWorkbook", mods.get(0).getName());
        assertEquals(LegacyMacros.DOCUMENT, mods.get(0).getType());
        assertEquals(BOOK, mods.get(0).getSource());
        assertEquals(LegacyMacros.STANDARD, mods.get(1).getType());
        assertEquals(MODULE1, mods.get(1).getSource());
        assertEquals(LegacyMacros.CLASS, mods.get(2).getType());
        assertEquals("VBA", mods.get(2).getLanguage());
    }

    @Test
    void readsAMacroEnabledPackage() throws IOException {
        Map<String, byte[]> e = new LinkedHashMap<String, byte[]>();
        e.put("[Content_Types].xml", "<Types/>".getBytes(StandardCharsets.UTF_8));
        e.put("xl/vbaProject.bin", vbaProjectBin());
        assertEquals(3, LegacyMacros.read(zip(e)).size());
    }

    @Test
    void readsOdfBasicLibraries() throws IOException {
        Map<String, byte[]> e = new LinkedHashMap<String, byte[]>();
        e.put("mimetype", "application/vnd.oasis.opendocument.spreadsheet".getBytes(StandardCharsets.UTF_8));
        e.put("Basic/Standard/script-lb.xml", "<library:library/>".getBytes(StandardCharsets.UTF_8));
        e.put("Basic/Standard/Module1.xml", ("<?xml version=\"1.0\" encoding=\"UTF-8\"?>\n"
                + "<script:module xmlns:script=\"http://openoffice.org/2000/script\" script:name=\"Module1\" "
                + "script:language=\"StarBasic\">Sub Main\nIf a &lt; b &amp;&amp; c &gt; 1 Then MsgBox &quot;x&#65;&#x42;&quot;\n"
                + "End Sub\n</script:module>").getBytes(StandardCharsets.UTF_8));
        List<LegacyMacros.Module> mods = LegacyMacros.read(zip(e));
        assertEquals(1, mods.size());
        assertEquals("Module1", mods.get(0).getName());
        assertEquals(LegacyMacros.BASIC, mods.get(0).getType());
        assertEquals("Sub Main\nIf a < b && c > 1 Then MsgBox \"xAB\"\nEnd Sub\n", mods.get(0).getSource());
        assertThrows(IOException.class, () -> LegacyMacros.basicModule(
                "<script:module script:name=\"M\">&bogus;</script:module>".getBytes(StandardCharsets.UTF_8)));
    }

    @Test
    void malformedInputOnlyEverThrowsIOException() {
        assertThrows(IOException.class, () -> LegacyMacros.read(new byte[] {1, 2, 3, 4, 5}));
        assertThrows(IOException.class, () -> LegacyMacros.decompress(new byte[] {1, 0x05, (byte) 0xB0, 1, 0x10, 0}, 0, 100));
        byte[] good = vbaProjectBin();
        Map<String, byte[]> streams = new LinkedHashMap<String, byte[]>();
        streams.put("VBA/dir", compress(new byte[] {0x19, 0, (byte) 0xFF, (byte) 0xFF, (byte) 0xFF, 0x7F}));
        assertThrows(IOException.class, () -> LegacyMacros.readVba(streams));
        Random r = new Random(42);
        for (int round = 0; round < 3000; round++) {
            byte[] bad = good.clone();
            if (round % 3 == 0) {
                bad = java.util.Arrays.copyOf(bad, 512 + r.nextInt(bad.length - 512));
            }
            int flips = 1 + r.nextInt(8);
            for (int i = 0; i < flips; i++) {
                bad[512 + r.nextInt(bad.length - 512)] = (byte) r.nextInt(256);
            }
            try {
                LegacyMacros.read(bad);
            } catch (IOException expected) {
                // a clean refusal
            } catch (RuntimeException ex) {
                fail("round " + round + " threw " + ex);
            }
        }
        for (int round = 0; round < 3000; round++) {
            byte[] junk = new byte[1 + r.nextInt(300)];
            r.nextBytes(junk);
            junk[0] = 1;
            try {
                LegacyMacros.decompress(junk, 0, 1 << 16);
            } catch (IOException expected) {
                // a clean refusal
            } catch (RuntimeException ex) {
                fail("decompress round " + round + " threw " + ex);
            }
        }
    }

    // A corpus read check, run by hand: -Dcn1.office.vbaCorpus=<file listing paths, one per line>
    @Test
    void readsACorpusWhenOneIsNamed() throws IOException {
        String list = System.getProperty("cn1.office.vbaCorpus");
        if (list == null || !Files.exists(Paths.get(list))) {
            return;
        }
        int files = 0;
        int withMacros = 0;
        int modules = 0;
        int refused = 0;
        for (String path : Files.readAllLines(Paths.get(list), StandardCharsets.UTF_8)) {
            if (path.length() == 0 || !Files.exists(Paths.get(path))) {
                continue;
            }
            files++;
            try {
                int n = LegacyMacros.read(Files.readAllBytes(Paths.get(path))).size();
                modules += n;
                withMacros += n > 0 ? 1 : 0;
            } catch (IOException e) {
                refused++;
            }
        }
        System.out.println("VBA corpus: files=" + files + " withMacros=" + withMacros + " modules=" + modules
                + " refused=" + refused);
        assertTrue(files > 0);
    }
}
