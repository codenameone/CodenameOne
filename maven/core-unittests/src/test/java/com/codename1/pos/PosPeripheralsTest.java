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
package com.codename1.pos;

import com.codename1.io.link.MemoryLink;
import com.codename1.junit.UITestBase;
import com.codename1.ui.Image;
import java.io.IOException;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class PosPeripheralsTest extends UITestBase {

    static byte[] b(int... v) {
        byte[] out = new byte[v.length];
        for (int i = 0; i < v.length; i++) {
            out[i] = (byte) v[i];
        }
        return out;
    }

    static byte[] drain(MemoryLink l) throws IOException {
        byte[] buf = new byte[4096];
        // cn1-rule: ReadsOnce - the link is a queue in memory and answers all that was written
        int n = l.read(buf, 0, buf.length, 200);
        byte[] out = new byte[n];
        System.arraycopy(buf, 0, out, 0, n);
        return out;
    }

    @Test
    void printerBuildsEscPos() throws IOException {
        MemoryLink[] p = MemoryLink.pair();
        EscPosPrinter pr = new EscPosPrinter(p[0]);
        pr.bold(true).align(EscPosPrinter.CENTER).size(2, 3).line("Hi").feed(2).cut().openDrawer();
        assertArrayEquals(b(0x1b, 0x40, 0x1b, 0x45, 1, 0x1b, 0x61, 1, 0x1d, 0x21, 0x12, 'H', 'i', 0x0a,
                0x1b, 0x64, 2, 0x1d, 0x56, 1, 0x1b, 0x70, 0, 25, 250), pr.getJob());
        pr.send();
        assertEquals(25, drain(p[1]).length);
        assertEquals(0, pr.getJob().length, "a new job starts empty");
    }

    @Test
    void qrStoresDataWithLengthPlusThree() {
        byte[] job = new EscPosPrinter(MemoryLink.pair()[0]).qr("ABC").getJob();
        String s = new String(job, java.nio.charset.StandardCharsets.ISO_8859_1);
        int store = s.indexOf("1P0ABC");
        assertTrue(store > 0);
        assertEquals(6, job[store - 2]);
        assertEquals(0, job[store - 1]);
    }

    @Test
    void imageRastersDarkPixels() {
        int[] rgb = new int[10 * 2];
        java.util.Arrays.fill(rgb, 0xffffffff);
        rgb[0] = 0xff000000;
        rgb[10 + 9] = 0xff000000;
        byte[] job = new EscPosPrinter(MemoryLink.pair()[0]).image(Image.createImage(rgb, 10, 2)).getJob();
        // ESC @ then GS v 0 m xL xH yL yH: two bytes per row, two rows
        assertArrayEquals(b(0x1d, 0x76, 0x30, 0, 2, 0, 2, 0, 0x80, 0, 0, 0x40),
                java.util.Arrays.copyOfRange(job, 2, job.length));
    }

    @Test
    void displayPadsLines() throws IOException {
        MemoryLink[] p = MemoryLink.pair();
        CustomerDisplay d = new CustomerDisplay(p[0]);
        d.setWidth(4);
        d.showAmount("TOTAL", "3.5");
        assertArrayEquals(b(0x1b, 0x40, 0x0c, 'T', 'O', 'T', 'A', ' ', '3', '.', '5'), drain(p[1]));
    }
}
