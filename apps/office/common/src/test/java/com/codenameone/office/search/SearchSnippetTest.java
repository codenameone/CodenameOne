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
package com.codenameone.office.search;

import com.codename1.testing.junit.CodenameOneTest;
import com.codename1.ui.CN;
import com.codename1.ui.Component;
import com.codename1.ui.Container;
import com.codename1.ui.Label;
import com.codename1.ui.plaf.Style;
import com.codenameone.office.ui.Appearance;
import com.codenameone.office.ui.OfficeScreensTest;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;

/// A content search showed each hit's passage with the matches between asterisks, as
/// literal text, in a label with no style of its own: a white box in dark mode. The match is
/// highlighted now, and the passage takes the dialog's colours.
@CodenameOneTest
public class SearchSnippetTest {
    @BeforeAll
    public static void theme() throws Exception {
        OfficeScreensTest.installTheme();
    }

    @AfterAll
    public static void restore() throws Exception {
        OfficeScreensTest.restoreMode();
    }

    @Test
    public void theMatchIsHighlightedNotMarkedUp() throws Exception {
        final List<String> texts = new ArrayList<String>();
        final List<String> uiids = new ArrayList<String>();
        final int[] colours = new int[4];
        CN.callSeriallyAndWait(() -> {
            Appearance.setMode(Appearance.DARK);
            // "Berr" matched inside "Berry"
            Container c = SearchView.snippet("a Berry plan", new int[]{2, 6});
            for (Component l : c) {
                texts.add(((Label) l).getText());
                uiids.add(l.getUIID());
            }
            Style text = c.getComponentAt(0).getUnselectedStyle();
            Style match = c.getComponentAt(1).getUnselectedStyle();
            colours[0] = text.getBgTransparency() & 0xff;
            colours[1] = c.getUnselectedStyle().getBgTransparency() & 0xff;
            colours[2] = match.getBgColor();
            colours[3] = text.getFgColor();
        });
        assertEquals("[a , Berr, y , plan]", texts.toString(), "no asterisks, and the match stays in its word");
        assertEquals("[SearchResultText, SearchResultMatch, SearchResultText, SearchResultText]",
                uiids.toString());
        assertEquals(0, colours[0], "the passage is drawn on the dialog, not in a box of its own");
        assertEquals(0, colours[1], "and so is the snippet holding it");
        assertNotEquals(0xffffff, colours[2] & 0xffffff, "the match is highlighted");
        assertFalse((colours[3] & 0xffffff) == 0, "the passage is light on dark");
    }
}
