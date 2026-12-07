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
import com.codename1.ui.DisplayTest;
import com.codename1.util.AsyncResource;
import java.io.IOException;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class SunmiPrinterTest extends UITestBase {
    private static Throwable failure(AsyncResource<?> r) {
        Throwable[] seen = new Throwable[1];
        r.except(e -> seen[0] = e);
        return seen[0];
    }

    @Test
    void unsupportedWithoutABridge() {
        SunmiPrinter p = new SunmiPrinter(null);
        assertFalse(p.isSupported());
        AsyncResource<Boolean> r = p.print(new ReceiptDocument().line("x"));
        assertTrue(failure(r) instanceof IOException);
    }

    @Test
    void unsupportedWhenTheServiceIsMissing() {
        FakePosBridge b = new FakePosBridge();
        b.printerAvailable = false;
        SunmiPrinter p = new SunmiPrinter(b);
        assertFalse(p.isSupported());
        assertTrue(failure(p.print(new ReceiptDocument().line("x"))) instanceof IOException);
        assertTrue(b.printed.isEmpty());
    }

    @Test
    void printsTheSameEscPosAsEscPosPrinter() {
        FakePosBridge b = new FakePosBridge();
        ReceiptDocument receipt = new ReceiptDocument().bold(true).line("Total").cut();
        AsyncResource<Boolean> r = new SunmiPrinter(b).print(receipt);
        byte[] expected = new EscPosPrinter(MemoryLink.pair()[0]).render(receipt).getJob();
        assertArrayEquals(expected, b.printed.get(0));
        assertFalse(r.isDone());
        b.printCallback.onResult(true, null);
        DisplayTest.flushEdt();
        assertTrue(r.isDone());
        assertTrue(r.get());
    }

    @Test
    void aRefusedJobFails() {
        FakePosBridge b = new FakePosBridge();
        AsyncResource<Boolean> r = new SunmiPrinter(b).printRaw(new byte[]{1, 2});
        b.printCallback.onResult(false, "out of paper");
        DisplayTest.flushEdt();
        assertEquals("out of paper", failure(r).getMessage());
    }
}
