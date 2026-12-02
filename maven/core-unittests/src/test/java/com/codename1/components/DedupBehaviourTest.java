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
package com.codename1.components;

import com.codename1.io.Util;
import com.codename1.junit.FormTest;
import com.codename1.junit.UITestBase;
import com.codename1.ui.Sheet;
import com.codename1.ui.accessibility.AccessibilityAction;
import com.codename1.ui.accessibility.AccessibilityRole;
import com.codename1.ui.events.ActionEvent;
import com.codename1.ui.events.ActionListener;
import com.codename1.ui.plaf.UIManager;

import java.util.HashMap;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

class DedupBehaviourTest extends UITestBase {

    @FormTest
    void ratingBarIsAnAdjustableControlToScreenReaders() {
        RatingBar bar = new RatingBar(5);
        bar.setValue(2f);
        assertEquals(AccessibilityRole.SLIDER, bar.getSemantics().getRole());
        final int[] fired = new int[1];
        bar.addActionListener(new ActionListener() {
            @Override
            public void actionPerformed(ActionEvent evt) {
                fired[0]++;
            }
        });
        AccessibilityAction inc = null;
        for (AccessibilityAction a : bar.getSemantics().getActions()) {
            if (AccessibilityAction.INCREMENT.equals(a.getId())) {
                inc = a;
            }
        }
        assertNotNull(inc);
        assertTrue(inc.perform(bar, null));
        assertEquals(3f, bar.getValue(), 0.001f);
        assertEquals(1, fired[0]);
        assertEquals("3 of 5 stars", bar.getAccessibilityText());
        bar.setEditable(false);
        assertEquals(AccessibilityRole.PROGRESS_BAR, bar.getSemantics().getRole());
    }

    @FormTest
    void sheetCancelTextIsLocalized() {
        Map<String, String> bundle = new HashMap<String, String>();
        bundle.put("cancel", "Abbrechen");
        UIManager.getInstance().setBundle(bundle);
        try {
            Sheet sheet = new Sheet(null, "t");
            assertEquals("Abbrechen", sheet.getCancelText());
            sheet.setCancelText(null);
            assertNull(sheet.getCancelText());
        } finally {
            UIManager.getInstance().setBundle(null);
        }
        assertEquals("Cancel", new Sheet(null, "t").getCancelText());
    }

    @FormTest
    void encodeUriComponentEncodesASupplementaryCharacterAsOneCodePoint() {
        assertEquals("%F0%9F%98%80", Util.encodeUriComponent("\uD83D\uDE00"));
        assertEquals("a%21%2A", Util.encodeUriComponent("a!*"));
    }
}
