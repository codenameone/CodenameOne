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
package com.codename1.io.tar;

import com.codename1.io.FileSystemStorage;
import com.codename1.junit.FormTest;
import com.codename1.junit.UITestBase;
import java.io.IOException;
import static org.junit.jupiter.api.Assertions.*;

class TarStreamTest extends UITestBase {

    @FormTest
    void testTarEntryWriteAndReadRoundTrip() throws Exception {
        byte[] payload = "hello tar".getBytes("UTF-8");
        java.io.ByteArrayOutputStream out = new java.io.ByteArrayOutputStream();
        TarOutputStream tarOut = new TarOutputStream(out);

        TarEntry entry = new TarEntry(new byte[TarConstants.HEADER_BLOCK]);
        entry.setName("sample.txt");
        entry.setSize(payload.length);
        entry.getHeader().linkFlag = TarHeader.LF_NORMAL;

        tarOut.putNextEntry(entry);
        tarOut.write(payload);
        tarOut.close();

        TarInputStream tarIn = new TarInputStream(new java.io.ByteArrayInputStream(out.toByteArray()));
        TarEntry read = tarIn.getNextEntry();
        assertNotNull(read);
        assertEquals("sample.txt", read.getName().trim());

        byte[] buffer = new byte[(int) read.getSize()];
        // cn1-rule: ReadsOnce - what a single read answers is what is tested, over an array in memory
        int len = tarIn.read(buffer, 0, buffer.length);
        assertEquals(buffer.length, len);
        assertEquals("hello tar", new String(buffer, "UTF-8"));
        tarIn.close();
    }

    @FormTest
    void testTarHeaderSerializationWithOctalHelpers() {
        TarEntry folder = new TarEntry(new byte[TarConstants.HEADER_BLOCK]);
        folder.setName("folder/");
        folder.setSize(0);
        folder.getHeader().linkFlag = TarHeader.LF_DIR;
        assertTrue(folder.isDirectory());

        byte[] header = new byte[TarConstants.HEADER_BLOCK];
        folder.writeEntryHeader(header);

        TarEntry parsed = new TarEntry(header);
        assertEquals(folder.getName(), parsed.getName());
        assertEquals(folder.getHeader().linkFlag, parsed.getHeader().linkFlag);

        byte[] octal = new byte[8];
        Octal.getOctalBytes(493, octal, 0, octal.length);
        long parsedValue = Octal.parseOctal(octal, 0, octal.length);
        assertEquals(493, parsedValue);
    }

    @FormTest
    void testTarUtilsSizeCalculation() throws IOException {
        // Setup mock filesystem
        String root = FileSystemStorage.getInstance().getAppHomePath();
        String file = root + "test.txt";
        String dir = root + "subdir";

        FileSystemStorage.getInstance().openOutputStream(file).close();
        FileSystemStorage.getInstance().mkdir(dir);

        // Calculate size
        long size = TarUtils.calculateTarSize(root);
        assertTrue(size > 0);
    }
}
