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
}
