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
import java.io.IOException;
import java.io.InputStream;

import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assertions.fail;

/// A push arrives over the network, so the reader must survive any bytes: a
/// truncated, corrupt or hostile bundle ends in an IOException, never in a
/// NegativeArraySizeException, an index out of bounds or an allocation that
/// takes the app down.
class InterpBundleCorruptionTest {

    /// Pushed as the bundle's one class, so the corruption reaches class,
    /// field and method records and not only the header.
    static class Sample {
        int count;
        String name = "x";

        int bump(int by) {
            count += by;
            return count;
        }
    }

    private static byte[] bundle() throws Exception {
        Class<?> writerClass = Class.forName("com.codename1.tools.translator.InterpBundleWriter");
        Object writer = writerClass.getDeclaredConstructor().newInstance();
        String res = "/" + Sample.class.getName().replace('.', '/') + ".class";
        InputStream in = Sample.class.getResourceAsStream(res);
        ByteArrayOutputStream cls = new ByteArrayOutputStream();
        byte[] buf = new byte[4096];
        for (int n; (n = in.read(buf)) > 0; ) {
            cls.write(buf, 0, n);
        }
        in.close();
        writerClass.getMethod("addClass", byte[].class).invoke(writer, (Object) cls.toByteArray());
        writerClass.getMethod("addSource", String.class, String.class).invoke(writer,
                "com/codename1/impl/interp/InterpBundleCorruptionTest.java",
                "package com.codename1.impl.interp;\nclass InterpBundleCorruptionTest {}\n");
        writerClass.getMethod("setMainClass", String.class).invoke(writer, "");
        ByteArrayOutputStream bos = new ByteArrayOutputStream();
        writerClass.getMethod("write", java.io.OutputStream.class).invoke(writer, bos);
        return bos.toByteArray();
    }

    private static void readOrIOException(byte[] data, String what) {
        try {
            InterpBundleReader.read(new ByteArrayInputStream(data));
        } catch (IOException expected) {
            // The one acceptable failure.
        } catch (Throwable t) {
            fail(what + " threw " + t);
        }
    }

    @Test
    @DisplayName("the uncorrupted bundle reads")
    void cleanBundleReads() throws Exception {
        InterpBundle b = InterpBundleReader.read(new ByteArrayInputStream(bundle()));
        assertTrue(b.findClass(Sample.class.getName().replace('.', '/')) != null);
    }

    @Test
    @DisplayName("a bundle cut short anywhere is an IOException")
    void truncatedAnywhere() throws Exception {
        byte[] full = bundle();
        for (int len = 0; len < full.length; len++) {
            byte[] cut = new byte[len];
            System.arraycopy(full, 0, cut, 0, len);
            readOrIOException(cut, "truncated to " + len);
        }
    }

    @Test
    @DisplayName("a huge, negative or out-of-range int anywhere is an IOException")
    void corruptIntAnywhere() throws Exception {
        byte[] full = bundle();
        int[] poison = {-1, Integer.MIN_VALUE, Integer.MAX_VALUE, 0x10000000, 0x7fff};
        for (int at = 8; at + 4 <= full.length; at++) {
            for (int v : poison) {
                byte[] bad = full.clone();
                bad[at] = (byte) (v >>> 24);
                bad[at + 1] = (byte) (v >>> 16);
                bad[at + 2] = (byte) (v >>> 8);
                bad[at + 3] = (byte) v;
                readOrIOException(bad, "int " + v + " at " + at);
            }
        }
    }
}
