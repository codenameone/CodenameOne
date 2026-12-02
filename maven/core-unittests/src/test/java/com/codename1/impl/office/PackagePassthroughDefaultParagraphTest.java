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

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/// The source's default paragraph style attributes come back beside the writer's, and the
/// writer's widow control wins only where it disagrees with the source.
class PackagePassthroughDefaultParagraphTest {
    private static String doc(String props) {
        return "<office:document-styles><office:styles><style:default-style style:family=\"paragraph\">"
                + props + "</style:default-style></office:styles></office:document-styles>";
    }

    private static final String MINE_ON = "<style:paragraph-properties fo:widows=\"2\" fo:orphans=\"2\">"
            + "</style:paragraph-properties>";
    private static final String MINE_OFF = "<style:paragraph-properties fo:widows=\"0\" fo:orphans=\"0\">"
            + "</style:paragraph-properties>";

    @Test
    void sourceAttributesTheWriterLacksAreAdded() {
        String src = doc("<style:paragraph-properties style:tab-stop-distance=\"1.25cm\" "
                + "style:writing-mode=\"page\"><style:tab-stops/></style:paragraph-properties>");
        String r = PackagePassthrough.defaultParagraphAttributes(src, doc(MINE_ON));
        assertTrue(r.indexOf("style:tab-stop-distance=\"1.25cm\"") >= 0, r);
        assertTrue(r.indexOf("style:writing-mode=\"page\"") >= 0, r);
        assertTrue(r.indexOf("fo:widows=\"2\"") >= 0, r);
    }

    @Test
    void sourceCountMeaningTheSameIsKept() {
        String src = doc("<style:paragraph-properties fo:widows=\"3\" fo:orphans=\"4\"/>");
        String r = PackagePassthrough.defaultParagraphAttributes(src, doc(MINE_ON));
        assertTrue(r.indexOf("fo:widows=\"3\" fo:orphans=\"4\"") >= 0, r);
        String off = doc("<style:paragraph-properties fo:widows=\"0\" fo:orphans=\"0\"/>");
        assertEquals(doc(MINE_OFF), PackagePassthrough.defaultParagraphAttributes(off, doc(MINE_OFF)));
    }

    @Test
    void writerWinsWhereTheModelDisagrees() {
        String src = doc("<style:paragraph-properties fo:widows=\"3\" fo:orphans=\"3\"/>");
        assertEquals(doc(MINE_OFF), PackagePassthrough.defaultParagraphAttributes(src, doc(MINE_OFF)));
        String off = doc("<style:paragraph-properties fo:widows=\"0\" fo:orphans=\"0\"/>");
        assertEquals(doc(MINE_ON), PackagePassthrough.defaultParagraphAttributes(off, doc(MINE_ON)));
    }

    @Test
    void missingPiecesLeaveTheWriterAlone() {
        assertEquals(doc(MINE_ON), PackagePassthrough.defaultParagraphAttributes("<a/>", doc(MINE_ON)));
        assertEquals("<a/>", PackagePassthrough.defaultParagraphAttributes(doc(MINE_ON), "<a/>"));
    }
}
