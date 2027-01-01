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
package com.codename1.ui.html;

import com.codename1.junit.UITestBase;
import java.io.ByteArrayInputStream;
import java.io.InputStreamReader;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

/// What a backslash does in a CSS string, from the style sheet to the text that is shown.
class CSSEscapeTest extends UITestBase {
    private static InputStreamReader css(String s) throws Exception {
        return new InputStreamReader(new ByteArrayInputStream(s.getBytes("UTF-8")), "UTF-8");
    }

    @Test
    void anEscapedQuoteDoesNotEndTheText() throws Exception {
        CSSElement style = CSSParser.getInstance().parseCSS(css("p { content: \"a\\\"bc\"; color: red; }"));
        assertEquals("\"a\\\"bc\"", style.getCSSChildAt(0).getAttributeById(CSSElement.CSS_CONTENT));
    }

    @Test
    void anEscapeIsTheCharacterItStandsFor() {
        assertEquals("a\"b", CSSEngine.unescape("a\\\"b"));
        assertEquals("\u201cAb", CSSEngine.unescape("\\201C \\41 b"));
        assertEquals("A1", CSSEngine.unescape("\\0000411"));
        assertEquals("\ufffd", CSSEngine.unescape("\\ffffff"));
        assertEquals("plain\\", CSSEngine.unescape("plain\\"));
    }

    @Test
    void anEmptyStyleSheetHasNoRules() throws Exception {
        assertEquals(0, CSSParser.getInstance().parseCSSSegment(css(" "), null, new HTMLComponent(), null).getNumChildren());
    }
}
