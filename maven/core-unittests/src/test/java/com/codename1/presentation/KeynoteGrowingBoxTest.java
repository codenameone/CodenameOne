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
package com.codename1.presentation;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/// A Keynote text box that grows to fit its text grows away from its stored y the way its
/// text anchors. Every box used to grow upward, which put a title slide's top-anchored author
/// line a box higher than Keynote shows it, over the title.
class KeynoteGrowingBoxTest {

    private static float[] grown(String anchor) {
        // the author block of a 2021 title slide: width real (flag 1), height grown to 36.55
        float[] g = new float[] {29.7f, 334.2f, 202.5f, 0, 0, 1};
        KeynoteReader.autoSize(g, new float[] {202.5f, 36.55f}, anchor);
        return g;
    }

    @Test
    void topAnchoredGrowsDown() {
        float[] g = grown(TextFrame.TOP);
        assertEquals(334.2f, g[1], 0.01f);
        assertEquals(36.55f, g[3], 0.01f);
    }

    @Test
    void middleAnchoredGrowsBothWays() {
        assertEquals(334.2f - 36.55f / 2, grown(TextFrame.MIDDLE)[1], 0.01f);
    }

    @Test
    void bottomAnchoredAndUnknownGrowUp() {
        assertEquals(334.2f - 36.55f, grown(TextFrame.BOTTOM)[1], 0.01f);
        assertEquals(334.2f - 36.55f, grown(null)[1], 0.01f);
    }

    @Test
    void pdfDataIsNotAPicture() {
        assertTrue(KeynoteReader.isPdf("Data/Clean BQ-1725.pdf"));
        assertFalse(KeynoteReader.isPdf("Data/Clean BQ-small-1726.png"));
    }
}
