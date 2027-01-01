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
package com.codename1.impl.interp;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.lang.reflect.Method;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * The framework version a bundle carries, which the device compares with its
 * own before it runs a pushed program. Driven through the real writer, loaded
 * reflectively like the harness does, so both halves of the format are held.
 */
class InterpBundleVersionTest {

    private static InterpBundle roundTrip(String version) throws Exception {
        Class<?> writerClass = Class.forName("com.codename1.tools.translator.InterpBundleWriter");
        Object writer = writerClass.getDeclaredConstructor().newInstance();
        writerClass.getMethod("setMainClass", String.class).invoke(writer, "com/example/Main");
        Method setVersion = writerClass.getMethod("setFrameworkVersion", String.class);
        setVersion.invoke(writer, version);
        ByteArrayOutputStream bos = new ByteArrayOutputStream();
        writerClass.getMethod("write", java.io.OutputStream.class).invoke(writer, bos);
        return InterpBundleReader.read(new ByteArrayInputStream(bos.toByteArray()));
    }

    @Test
    @DisplayName("the framework version survives the bundle round trip")
    void versionRoundTrips() throws Exception {
        InterpBundle b = roundTrip("7.0.284");
        assertEquals("7.0.284", b.getFrameworkVersion());
        assertEquals("com/example/Main", b.getMainClass(), "the field after it still reads");
    }

    @Test
    @DisplayName("a bundle that names no version reads as unknown")
    void missingVersionIsUnknown() throws Exception {
        assertNull(roundTrip(null).getFrameworkVersion());
        assertNull(roundTrip("").getFrameworkVersion());
    }

    private static byte[] bundleOf(boolean localNames) throws Exception {
        Class<?> writerClass = Class.forName("com.codename1.tools.translator.InterpBundleWriter");
        Object writer = writerClass.getDeclaredConstructor().newInstance();
        writerClass.getMethod("setMainClass", String.class).invoke(writer, "com/example/Main");
        if (localNames) {
            writerClass.getMethod("setLocalNames", boolean.class).invoke(writer, Boolean.TRUE);
        }
        java.io.InputStream in = InterpBundleVersionTest.class.getResourceAsStream("InterpBundleVersionTest.class");
        ByteArrayOutputStream cls = new ByteArrayOutputStream();
        byte[] buf = new byte[4096];
        for (int n = in.read(buf); n > 0; n = in.read(buf)) {
            cls.write(buf, 0, n);
        }
        in.close();
        writerClass.getMethod("addClass", byte[].class).invoke(writer, cls.toByteArray());
        String src = new String(java.nio.file.Files.readAllBytes(java.nio.file.Paths.get(
                "src/test/java/com/codename1/impl/interp/InterpBundleVersionTest.java")), "UTF-8");
        Object key = writerClass.getMethod("sourceKey", String.class, String.class)
                .invoke(null, "com.codename1.impl.interp", "InterpBundleVersionTest.java");
        writerClass.getMethod("addSource", String.class, String.class).invoke(writer, key, src);
        ByteArrayOutputStream bos = new ByteArrayOutputStream();
        writerClass.getMethod("write", java.io.OutputStream.class).invoke(writer, bos);
        return bos.toByteArray();
    }

    private static int formatOf(byte[] b) {
        return ((b[4] & 0xff) << 24) | ((b[5] & 0xff) << 16) | ((b[6] & 0xff) << 8) | (b[7] & 0xff);
    }

    @Test
    @DisplayName("a default bundle is version 7 so runtimes installed before 8 accept it")
    void defaultBundleIsVersion7() throws Exception {
        byte[] plain = bundleOf(false);
        assertEquals(7, formatOf(plain));
        byte[] named = bundleOf(true);
        assertEquals(8, formatOf(named));
        // Version 7 is version 8 minus the per-method local table: the named
        // bundle is strictly larger, and the plain one carries no locals.
        assertTrue(named.length > plain.length);
        InterpBundle p = InterpBundleReader.read(new ByteArrayInputStream(plain));
        InterpBundle n = InterpBundleReader.read(new ByteArrayInputStream(named));
        boolean anyNames = false;
        for (InterpClass c : n.classes) {
            for (InterpMethod m : c.methods) {
                anyNames |= m.localNames.length > 0;
            }
        }
        assertTrue(anyNames, "version 8 carries local names");
        for (InterpClass c : p.classes) {
            for (InterpMethod m : c.methods) {
                assertEquals(0, m.localNames.length);
            }
        }
        assertNotNull(p.getMainClass());
    }

    /// A fixed class file (an abstract class with an abstract and a native
    /// method, a loop, a try/catch and string concatenation), compiled once so
    /// the golden below does not move with the test compiler.
    private static final String GOLDEN_CLASS = ""
            + "cafebabe00000045004b0a000200030700040c000500060100106a6176612f6c616e672f4f626a6563740100063c696e"
            + "69743e010003282956090008000907000a0c000b000c01000a4472762453616d706c65010001780100014907000e0100"
            + "1d6a6176612f6c616e672f41726974686d65746963457863657074696f6e12000000100c001100120100176d616b6543"
            + "6f6e63617457697468436f6e7374616e74730100152849294c6a6176612f6c616e672f537472696e673b090014001507"
            + "00160c001700180100106a6176612f6c616e672f53797374656d0100036f75740100154c6a6176612f696f2f5072696e"
            + "7453747265616d3b0a001a001b07001c0c001d001e0100136a6176612f696f2f5072696e7453747265616d0100077072"
            + "696e746c6e010015284c6a6176612f6c616e672f537472696e673b29560700200100126a6176612f6c616e672f52756e"
            + "6e61626c65010004436f646501000f4c696e654e756d6265725461626c650100124c6f63616c5661726961626c655461"
            + "626c650100047468697301000c4c4472762453616d706c653b0100036162730100036e61740100032829490100036164"
            + "6401000528494a2949010001690100016501001f4c6a6176612f6c616e672f41726974686d6574696345786365707469"
            + "6f6e3b01000161010001620100014a0100017401000d537461636b4d61705461626c6501000372756e01000173010012"
            + "4c6a6176612f6c616e672f537472696e673b01000a536f7572636546696c650100084472762e6a6176610100084e6573"
            + "74486f737407003a010003447276010010426f6f7473747261704d6574686f647308003d0100036869010f06003f0a00"
            + "4000410700420c001100430100246a6176612f6c616e672f696e766f6b652f537472696e67436f6e636174466163746f"
            + "7279010098284c6a6176612f6c616e672f696e766f6b652f4d6574686f6448616e646c6573244c6f6f6b75703b4c6a61"
            + "76612f6c616e672f537472696e673b4c6a6176612f6c616e672f696e766f6b652f4d6574686f64547970653b4c6a6176"
            + "612f6c616e672f537472696e673b5b4c6a6176612f6c616e672f4f626a6563743b294c6a6176612f6c616e672f696e76"
            + "6f6b652f43616c6c536974653b01000c496e6e6572436c617373657301000653616d706c650700470100256a6176612f"
            + "6c616e672f696e766f6b652f4d6574686f6448616e646c6573244c6f6f6b757007004901001e6a6176612f6c616e672f"
            + "696e766f6b652f4d6574686f6448616e646c65730100064c6f6f6b75700421000800020001001f00010000000b000c00"
            + "000005000100050006000100210000002f00010001000000052ab70001b1000000020022000000060001000000040023"
            + "0000000c0001000000050024002500000401002600060000010100270028000000010029002a00010021000000a90003"
            + "0006000000301b3604033605150506a2001015041505603604840501a7fff015042ab400076c3604a700083a05023604"
            + "1504208860ac0001001900220025000d000300220000000600010000000400230000003e000600060013002b000c0005"
            + "00270003002c002d00050000003000240025000000000030002e000c000100000030002f003000020003002d0031000c"
            + "000400320000000f0004fd00060101fa00124b07000d04000100330006000100210000004600020002000000122ab400"
            + "07ba000f00004cb200132bb60019b1000000020022000000060001000000040023000000160002000000120024002500"
            + "00000a0008003400350001000400360000000200370038000000020039003b000000080001003e0001003c0044000000"
            + "120002000800390045040900460048004a0019";

    /// SHA-256 and length of the bundle the writer produced for GOLDEN_CLASS
    /// before version 8 existed (the writer at 00c226ea81's parent).
    private static final String GOLDEN_SHA256 =
            "5cac121883080c6b86ad1d6be262b960260207e6f0ee60dd0cb9dfeaaf7f6c00";
    private static final int GOLDEN_LENGTH = 1564;

    @Test
    @DisplayName("a default bundle is byte identical to the pre-version-8 writer's")
    void defaultBundleMatchesVersion7Golden() throws Exception {
        byte[] cls = new byte[GOLDEN_CLASS.length() / 2];
        for (int i = 0; i < cls.length; i++) {
            cls[i] = (byte) Integer.parseInt(GOLDEN_CLASS.substring(i * 2, i * 2 + 2), 16);
        }
        Class<?> writerClass = Class.forName("com.codename1.tools.translator.InterpBundleWriter");
        Object writer = writerClass.getDeclaredConstructor().newInstance();
        writerClass.getMethod("setMainClass", String.class).invoke(writer, "Drv");
        writerClass.getMethod("setFrameworkVersion", String.class).invoke(writer, "7.0.1");
        writerClass.getMethod("addClass", byte[].class).invoke(writer, cls);
        writerClass.getMethod("addSource", String.class, String.class).invoke(writer, "Drv.java", "class Drv {}\n");
        writerClass.getMethod("addResource", String.class, byte[].class).invoke(writer, "r.txt", new byte[] {1, 2, 3});
        ByteArrayOutputStream bos = new ByteArrayOutputStream();
        writerClass.getMethod("write", java.io.OutputStream.class).invoke(writer, bos);
        byte[] bundle = bos.toByteArray();
        byte[] d = java.security.MessageDigest.getInstance("SHA-256").digest(bundle);
        StringBuilder hex = new StringBuilder();
        for (byte x : d) {
            hex.append(Integer.toHexString((x & 0xff) | 0x100).substring(1));
        }
        assertEquals(GOLDEN_LENGTH, bundle.length, "bundle length");
        assertEquals(GOLDEN_SHA256, hex.toString(), "bundle bytes");
        InterpBundle b = InterpBundleReader.read(new ByteArrayInputStream(bundle));
        assertEquals("7.0.1", b.getFrameworkVersion(), "the reader stays aligned past bodyless methods");
    }
}
