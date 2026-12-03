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
package com.codename1.impl.office;

import org.junit.jupiter.api.Test;

import java.io.ByteArrayOutputStream;
import java.util.List;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/// Presentation markup a writer may leave out, or that the carry puts back: empty notes pages,
/// slide show settings, foreign elements, ink-stroke paragraphs and shapes of negative size.
class PackagePassthroughOdpMarkupTest {
    private static final String NS = " xmlns:office=\"urn:oasis:names:tc:opendocument:xmlns:office:1.0\""
            + " xmlns:style=\"urn:oasis:names:tc:opendocument:xmlns:style:1.0\""
            + " xmlns:text=\"urn:oasis:names:tc:opendocument:xmlns:text:1.0\""
            + " xmlns:draw=\"urn:oasis:names:tc:opendocument:xmlns:drawing:1.0\""
            + " xmlns:svg=\"urn:oasis:names:tc:opendocument:xmlns:svg-compatible:1.0\""
            + " xmlns:loext=\"urn:org:documentfoundation:names:experimental:office:xmlns:loext:1.0\""
            + " xmlns:presentation=\"urn:oasis:names:tc:opendocument:xmlns:presentation:1.0\"";

    private static String content(String styles, String body) {
        return "<?xml version=\"1.0\" encoding=\"UTF-8\"?><office:document-content" + NS
                + "><office:automatic-styles>" + styles + "</office:automatic-styles>"
                + "<office:body><office:presentation>" + body
                + "</office:presentation></office:body></office:document-content>";
    }

    private static byte[] zip(String content) throws Exception {
        ByteArrayOutputStream bo = new ByteArrayOutputStream();
        ZipOutputStream z = new ZipOutputStream(bo);
        z.putNextEntry(new ZipEntry("mimetype"));
        z.write("application/vnd.oasis.opendocument.presentation".getBytes("US-ASCII"));
        z.putNextEntry(new ZipEntry("META-INF/manifest.xml"));
        z.write(("<manifest:manifest xmlns:manifest=\"urn:oasis:names:tc:opendocument:xmlns:manifest:1.0\">"
                + "<manifest:file-entry manifest:full-path=\"content.xml\" manifest:media-type=\"text/xml\"/>"
                + "</manifest:manifest>").getBytes("UTF-8"));
        z.putNextEntry(new ZipEntry("content.xml"));
        z.write(content.getBytes("UTF-8"));
        z.close();
        return bo.toByteArray();
    }

    @Test
    void selfClosedNotesPageIsCarriedWithItsStyle() {
        String style = "<style:style style:name=\"dp2\" style:family=\"drawing-page\">"
                + "<style:drawing-page-properties presentation:display-footer=\"true\"/></style:style>";
        String src = content(style, "<draw:page draw:name=\"p1\"><draw:frame/>"
                + "<presentation:notes draw:style-name=\"dp2\"/></draw:page>");
        String out = content("", "<draw:page draw:name=\"p1\"><draw:frame/></draw:page>");
        String r = PackagePassthrough.odpNotes(src, out);
        assertTrue(r.contains("<presentation:notes draw:style-name=\"cn1ndp2\"/></draw:page>"), r);
        assertTrue(r.contains("style:name=\"cn1ndp2\""), r);
    }

    @Test
    void slideShowSettingsAreCarriedUnlessTheyNameASlide() {
        String out = content("", "<draw:page draw:name=\"p1\"/>");
        String r = PackagePassthrough.odpSettings(content("", "<draw:page draw:name=\"p1\"/>"
                + "<presentation:settings presentation:mouse-visible=\"false\"/>"), out);
        assertTrue(r.contains("<presentation:settings presentation:mouse-visible=\"false\"/>"
                + "</office:presentation>"), r);
        String named = content("", "<draw:page draw:name=\"p1\"/>"
                + "<presentation:settings presentation:start-page=\"p1\"/>");
        assertEquals(out, PackagePassthrough.odpSettings(named, out));
    }

    @Test
    void inertPresentationMarkupIsNoLoss() throws Exception {
        String src = content("<style:style style:name=\"P1\" style:family=\"paragraph\">"
                + "<loext:graphic-properties draw:fill=\"none\"/></style:style>",
                "<draw:page draw:name=\"p1\" draw:text-style-name=\"P1\">"
                + "<draw:line svg:x1=\"0\" svg:y1=\"0\" svg:x2=\"1cm\" svg:y2=\"1cm\">\n <text:p/>\n</draw:line>"
                + "<draw:custom-shape svg:width=\"1cm\" svg:height=\"-5cm\"><text:p>x</text:p>"
                + "<draw:enhanced-geometry><draw:equation/></draw:enhanced-geometry></draw:custom-shape>"
                + "<draw:frame><draw:text-box><text:p>Slide <foo:element1 xmlns:foo=\"urn://dummy\">"
                + "dummy</foo:element1><test>good</test></text:p></draw:text-box></draw:frame></draw:page>");
        String out = content("<style:style style:name=\"P1\" style:family=\"paragraph\"/>",
                "<draw:page draw:name=\"p1\" draw:text-style-name=\"P1\"><draw:line svg:x1=\"0\"/>"
                + "<draw:frame><draw:text-box><text:p>Slide dummygood</text:p></draw:text-box></draw:frame>"
                + "</draw:page>");
        List<String> losses = PackagePassthrough.losses(zip(src), zip(out));
        assertTrue(losses.isEmpty(), losses.toString());

        // a styled paragraph in a line, or a shape of positive size, is still a loss
        String kept = content("", "<draw:page draw:name=\"p1\"><draw:line svg:x1=\"0\">"
                + "<text:p text:style-name=\"P9\"/></draw:line>"
                + "<draw:custom-shape svg:width=\"1cm\" svg:height=\"5cm\"/></draw:page>");
        String plain = content("", "<draw:page draw:name=\"p1\"><draw:line svg:x1=\"0\"/></draw:page>");
        String label = PackagePassthrough.losses(zip(kept), zip(plain)).toString();
        assertTrue(label.contains("custom-shape") && label.contains("p"), label);
        assertFalse(PackagePassthrough.losses(zip(kept), zip(kept)).toString().contains("markup"));
    }
}
