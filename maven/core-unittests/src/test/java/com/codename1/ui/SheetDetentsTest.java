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
package com.codename1.ui;

import com.codename1.junit.FormTest;
import com.codename1.junit.UITestBase;
import com.codename1.ui.layouts.BorderLayout;

import static org.junit.jupiter.api.Assertions.*;

class SheetDetentsTest extends UITestBase {

    @FormTest
    void rejectsUnorderedOrOutOfRangeDetents() {
        Sheet s = new Sheet(null, "t");
        assertThrows(IllegalArgumentException.class, () -> s.setDetents(0.6f, 0.3f));
        assertThrows(IllegalArgumentException.class, () -> s.setDetents(0f, 0.5f));
        assertThrows(IllegalArgumentException.class, () -> s.setDetents(0.5f, 1.5f));
        s.setDetents(0.25f, 0.5f, 1f);
        assertEquals(3, s.getDetents().length);
        s.setDetents();
        assertEquals(0, s.getDetents().length);
    }

    @FormTest
    void preferredHeightFollowsDetentAndListenerFires() {
        Form f = new Form("f", new BorderLayout());
        f.show();
        Sheet s = new Sheet(null, "t");
        s.setDetents(0.3f, 0.6f);
        s.show(0);
        Container host = s.getParent();
        assertNotNull(host);
        assertEquals(Math.round(0.3f * host.getHeight()), s.getPreferredH());
        final int[] changes = {0};
        s.addDetentListener(e -> changes[0]++);
        s.setDetentIndex(1);
        assertEquals(1, s.getDetentIndex());
        assertEquals(Math.round(0.6f * host.getHeight()), s.getPreferredH());
        assertEquals(1, changes[0]);
        assertThrows(IndexOutOfBoundsException.class, () -> s.setDetentIndex(2));
    }

    @FormTest
    void withoutDetentsKeepsPreferredSize() {
        Sheet s = new Sheet(null, "t");
        s.getContentPane().add(new Label("x"));
        int before = s.getPreferredH();
        assertTrue(before > 0);
        s.setDetents();
        assertEquals(before, s.getPreferredH());
    }
}
