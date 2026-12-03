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
package com.codename1.impl.office;

import org.junit.jupiter.api.Test;

import java.util.HashMap;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/// The paragraph properties LibreOffice writes on every cell style it converts from Excel
/// format nothing a cell does not assume, so a save without them loses nothing; anything
/// more is still a loss.
class PackagePassthroughCellParagraphTest {

    private static Map<String, String> attrs(String... kv) {
        Map<String, String> m = new HashMap<String, String>();
        for (int i = 0; i < kv.length; i += 2) {
            m.put(kv[i], kv[i + 1]);
        }
        return m;
    }

    @Test
    void defaultValuesOnlyAreNothing() {
        assertTrue(PackagePassthrough.plainCellParagraph("style:paragraph-properties",
                attrs("css3t:text-justify", "auto", "fo:margin-left", "0cm", "style:writing-mode", "page")));
        assertTrue(PackagePassthrough.plainCellParagraph("style:paragraph-properties",
                attrs("fo:margin-left", "0.00in")));
    }

    @Test
    void realValuesAreStillLosses() {
        assertFalse(PackagePassthrough.plainCellParagraph("style:paragraph-properties",
                attrs("fo:margin-left", "0.5cm")));
        assertFalse(PackagePassthrough.plainCellParagraph("style:paragraph-properties",
                attrs("fo:text-align", "center")));
        assertFalse(PackagePassthrough.plainCellParagraph("style:paragraph-properties",
                attrs("style:writing-mode", "rl-tb")));
        assertFalse(PackagePassthrough.plainCellParagraph("style:text-properties",
                attrs("fo:margin-left", "0cm")));
        assertFalse(PackagePassthrough.plainCellParagraph("style:paragraph-properties",
                attrs("fo:margin-left", "cm")));
    }
}
