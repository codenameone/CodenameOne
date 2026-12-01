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
package com.codename1.wordprocessing;

import com.codename1.pdf.PdfDocument;
import org.junit.jupiter.api.Test;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class PrintMarkupTest {
    @Test
    void commentsPrintInAPanelBesideThePage() throws IOException {
        DocumentModel m = new DocumentModel();
        Paragraph p = (Paragraph) m.getBlock(0);
        m.replaceParagraph(p.withText(RichText.of("Commented text here")));
        List<Comment> comments = new ArrayList<Comment>();
        comments.add(new Comment("c1", "Ann", null, "Please check this sentence", false, p.id, 0, p.id, 9));
        Document d = m.getDocument().withComments(comments);
        PdfMeasurer fonts = new PdfMeasurer();
        DocumentLayout layout = new DocumentLayout(d, fonts);
        PdfDocument pdf = PdfExport.toPdfWithMarkup(layout, fonts, d.comments);
        assertEquals(layout.getPageCount(), pdf.getPageCount());
        assertTrue(pdf.getPage(0).getWidth() > layout.getPage(0).getWidth() + 100);
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        PdfExport.writeWithMarkup(d, out);
        ByteArrayOutputStream plain = new ByteArrayOutputStream();
        PdfExport.write(d, plain);
        assertTrue(out.size() > plain.size(), "the balloon adds drawing to the page");
    }
}
