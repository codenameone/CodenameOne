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

import com.codename1.junit.UITestBase;
import com.codename1.ui.DisplayTest;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class BroadcastScannerTest extends UITestBase {
    @Test
    void sunmiListensForItsBroadcastAndDeliversOnTheEdt() {
        FakePosBridge b = new FakePosBridge();
        List<String> seen = new ArrayList<>();
        SunmiScanner s = new SunmiScanner(b);
        assertTrue(s.isSupported());
        s.start(seen::add);
        assertEquals("com.sunmi.scanner.ACTION_DATA_CODE_RECEIVED", b.action);
        assertEquals("data", b.extraKey);
        b.scanCallback.onScan("4006381333931");
        assertTrue(seen.isEmpty(), "delivered through callSerially");
        DisplayTest.flushEdt();
        assertEquals("4006381333931", seen.get(0));
        s.stop();
        assertEquals(1, b.unregistrations);
    }

    @Test
    void dataWedgeUsesTheConfiguredAction() {
        FakePosBridge b = new FakePosBridge();
        new DataWedgeScanner(b, DataWedgeScanner.DEFAULT_ACTION).start(x -> { });
        assertEquals("com.codename1.pos.SCAN", b.action);
        assertEquals("com.symbol.datawedge.data_string", b.extraKey);
        new DataWedgeScanner(b, "com.shop.SCAN").start(x -> { });
        assertEquals("com.shop.SCAN", b.action);
    }

    @Test
    void restartingReplacesTheListener() {
        FakePosBridge b = new FakePosBridge();
        SunmiScanner s = new SunmiScanner(b);
        s.start(x -> { });
        s.start(x -> { });
        assertEquals(2, b.registrations);
        assertEquals(1, b.unregistrations);
        s.stop();
        s.stop();
        assertEquals(2, b.unregistrations);
    }

    @Test
    void withoutABridgeNothingHappens() {
        SunmiScanner s = new SunmiScanner(null);
        assertFalse(s.isSupported());
        s.start(x -> fail("no scans"));
        s.stop();
    }
}
