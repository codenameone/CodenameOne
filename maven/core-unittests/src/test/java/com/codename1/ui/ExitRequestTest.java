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
import com.codename1.ui.events.ActionEvent;
import com.codename1.ui.events.ActionListener;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/// The question a quit asks before it is carried out.
class ExitRequestTest extends UITestBase {
    @FormTest
    void aListenerThatConsumesKeepsTheApplication() {
        final Display d = Display.getInstance();
        final int[] asked = new int[2];
        final boolean[] again = new boolean[1];
        final boolean[] keep = {true};
        ActionListener first = new ActionListener() {
            public void actionPerformed(ActionEvent evt) {
                asked[0]++;
                // a second Cmd+Q over the first one's dialog
                again[0] = d.requestExit();
                if (keep[0]) {
                    evt.consume();
                }
            }
        };
        ActionListener second = new ActionListener() {
            public void actionPerformed(ActionEvent evt) {
                asked[1]++;
            }
        };
        assertTrue(d.requestExit(), "nobody objects");
        d.addExitRequestListener(first);
        d.addExitRequestListener(first);
        d.addExitRequestListener(second);
        try {
            assertTrue(d.hasExitRequestListeners());
            assertFalse(d.requestExit());
            assertEquals(1, asked[0], "asked once, though added twice and requested again meanwhile");
            assertFalse(again[0]);
            assertEquals(0, asked[1], "the answer is known");
            keep[0] = false;
            assertTrue(d.requestExit());
            assertEquals(1, asked[1]);
        } finally {
            d.removeExitRequestListener(first);
            d.removeExitRequestListener(second);
        }
        assertFalse(d.hasExitRequestListeners());
    }
}
