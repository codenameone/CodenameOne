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
package com.codenameone.office.edit;

import com.codename1.wordprocessing.Block;
import com.codename1.wordprocessing.Document;
import com.codename1.wordprocessing.DocumentModel;
import com.codename1.wordprocessing.PageSpec;
import com.codename1.wordprocessing.Paragraph;
import com.codename1.wordprocessing.RichText;
import com.codename1.wordprocessing.SectionBreak;
import com.codename1.wordprocessing.TextPosition;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;

/// Odd and even headers, linking a section to the previous one and the watermark run from
/// their commands.
@com.codename1.testing.junit.CodenameOneTest
public class DocSectionsTest {
    @Test
    public void namedSectionsInsertGoToRenameProtectHideRemove() throws Throwable {
        DocCommandsTest.onEdt(() -> {
            DocCommandsTest.Doc d = new DocCommandsTest.Doc();
            DocumentModel m = d.view.getModel();
            List<Block> blocks = new ArrayList<Block>();
            blocks.add(new Paragraph("p1", RichText.of("One")));
            blocks.add(new Paragraph("p2", RichText.of("Two")));
            m.setDocument(new Document(blocks, PageSpec.A4, null, 10));
            d.view.setCaret(new com.codename1.wordprocessing.TextPosition("p2", 0));
            assertNull(d.set.run("section.insert", "Terms"));
            SectionBreak br = (SectionBreak) m.getDocument().blocks.get(1);
            assertEquals("Terms", br.getName());
            assertNotNull(d.set.run("section.insert", "Terms"), "names are unique");
            d.view.setCaret(new com.codename1.wordprocessing.TextPosition("p1", 0));
            assertNull(d.set.run("section.goTo", "Terms"));
            assertEquals("p2", d.view.getCaret().paragraphId);
            assertNull(d.set.run("section.rename", "Clauses"));
            assertNull(d.set.run("section.protect", null));
            assertEquals(true, m.isProtected("p2"));
            m.insertText(new com.codename1.wordprocessing.TextPosition("p2", 0), "X", null);
            assertEquals("Two", m.findParagraph("p2").text.toString());
            assertNull(d.set.run("section.hide", null));
            br = (SectionBreak) m.getDocument().blocks.get(1);
            assertEquals("Clauses", br.getName());
            assertEquals(true, br.isHidden());
            assertNull(d.set.run("section.remove", null));
            assertEquals(false, m.isProtected("p2"));
        });
    }

    @Test
    public void oddEvenLinkAndWatermark() throws Throwable {
        DocCommandsTest.onEdt(() -> {
            DocCommandsTest.Doc d = new DocCommandsTest.Doc();
            DocumentModel m = d.view.getModel();
            List<Block> blocks = new ArrayList<Block>();
            blocks.add(new SectionBreak("s1", PageSpec.A4, true));
            blocks.add(new Paragraph("p1", RichText.of("Body")));
            List<Block> head = new ArrayList<Block>();
            head.add(new Paragraph("h1", RichText.of("Head")));
            m.setDocument(new Document(blocks, PageSpec.A4, null, 10).withHeaders(head, null, null, null));

            assertNull(d.set.run("layout.differentOddEven", null));
            assertNotNull(m.getDocument().evenHeader);
            assertNull(d.set.run("layout.differentOddEven", null));
            assertNull(m.getDocument().evenHeader);

            assertNull(d.set.run("layout.linkToPrevious", null));
            SectionBreak br = (SectionBreak) m.getDocument().blocks.get(0);
            assertNotNull(br.headers, "unlinked: the section has its own copy");
            assertEquals(1, br.headers.header.size());
            assertNull(d.set.run("layout.linkToPrevious", null));
            assertNull(((SectionBreak) m.getDocument().blocks.get(0)).headers);

            assertNull(d.set.run("design.watermark", "DRAFT"));
            assertEquals("DRAFT", m.getDocument().watermark);
            assertNull(d.set.run("design.watermark", "none"));
            assertEquals("", m.getDocument().watermark);
        });
    }

    @Test
    public void headerEditingFollowsTheCaretsSectionAndPage() throws Throwable {
        DocCommandsTest.onEdt(() -> {
            DocCommandsTest.Doc d = new DocCommandsTest.Doc();
            DocumentModel m = d.view.getModel();
            List<Block> blocks = new ArrayList<Block>();
            blocks.add(new Paragraph("p0", RichText.of("First")));
            blocks.add(new SectionBreak("s1", PageSpec.A4, true));
            blocks.add(new Paragraph("p1", RichText.of("Second")));
            List<Block> head = new ArrayList<Block>();
            head.add(new Paragraph("h1", RichText.of("Head")));
            m.setDocument(new Document(blocks, PageSpec.A4, null, 10).withHeaders(head, null, null, null));
            d.view.setCaret(new TextPosition("p0", 0));

            // odd/even on: page 2 edits the even header, page 1 still the odd one
            assertNull(d.set.run("layout.differentOddEven", null));
            assertNull(d.set.run("hf.next", null));
            assertEquals("p1", d.view.getCaret().paragraphId);
            assertNull(d.set.run("insert.header", "Even"));
            assertEquals("Even", text(m.getDocument().evenHeader));
            assertEquals("Head", text(m.getDocument().header));
            assertNull(d.set.run("hf.previous", null));
            assertEquals("p0", d.view.getCaret().paragraphId);
            assertNull(d.set.run("insert.header", "Odd"));
            assertEquals("Odd", text(m.getDocument().header));
            assertEquals("Even", text(m.getDocument().evenHeader));

            // an unlinked section edits its own set and leaves the document's alone
            assertNull(d.set.run("hf.next", null));
            assertNull(d.set.run("layout.linkToPrevious", null));
            assertNull(d.set.run("insert.footer", "Own"));
            SectionBreak br = (SectionBreak) m.getDocument().blocks.get(1);
            assertEquals("Own", text(br.headers.evenFooter));
            assertTrue(m.getDocument().footer.isEmpty());
            assertNull(d.set.run("insert.removeFooter", null));
            assertTrue(((SectionBreak) m.getDocument().blocks.get(1)).headers.evenFooter.isEmpty());
        });
    }

    @Test
    public void viewModes() throws Throwable {
        DocCommandsTest.onEdt(() -> {
            DocCommandsTest.Doc d = new DocCommandsTest.Doc();
            assertNull(d.set.run("view.webLayout", null));
            assertTrue(d.view.isReflow());
            assertNull(d.set.run("view.printLayout", null));
            assertFalse(d.view.isReflow());
            assertNull(d.set.run("view.onePage", null));
            assertFalse(d.view.isFitWidth());
            assertNull(d.set.run("view.fieldCodes", null));
        });
    }

    private static String text(List<Block> blocks) {
        StringBuilder sb = new StringBuilder();
        for (Block b : blocks) {
            if (b instanceof Paragraph) {
                sb.append(((Paragraph) b).text.plainText());
            }
        }
        return sb.toString();
    }
}
