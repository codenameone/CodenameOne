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
package com.codename1.wordprocessing;

import com.codename1.junit.UITestBase;
import org.junit.jupiter.api.Test;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;

/// A comment anchored in a header paragraph survives a Word round trip: the writer keeps its
/// range in the header part and the reader, which reads headers after the body, adds it.
class DocxHeaderCommentTest extends UITestBase {
    @Test
    void headerCommentRoundTrips() throws Exception {
        List<Block> body = new ArrayList<Block>();
        body.add(new Paragraph("p1", RichText.of("Body")));
        List<Block> header = new ArrayList<Block>();
        header.add(new Paragraph("h1", RichText.of("Head")));
        List<Comment> comments = new ArrayList<Comment>();
        comments.add(new Comment("c1", "A", null, "in body", false, "p1", 0, "p1", 4));
        comments.add(new Comment("c2", "A", null, "in header", false, "h1", 0, "h1", 4));
        Document d = new Document(body, PageSpec.LETTER, "t", 10, comments, false)
                .withHeaders(header, null, null, null);
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        d.write(out, Document.Format.DOCX);
        Document back = Document.read(new ByteArrayInputStream(out.toByteArray()), Document.Format.DOCX);
        assertEquals(2, back.comments.size());
        assertEquals("in header", back.comments.get(1).text);
    }
}
