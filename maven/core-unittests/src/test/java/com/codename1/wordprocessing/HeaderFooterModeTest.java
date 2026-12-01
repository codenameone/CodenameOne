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

import com.codename1.junit.UITestBase;
import com.codename1.ui.Form;
import com.codename1.ui.layouts.BorderLayout;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/// The in-place header and footer mode: a double tap on a page's margin enters it, typing edits
/// the story, and Escape or a double tap on the body leaves it.
class HeaderFooterModeTest extends UITestBase {
    private DocumentView view() {
        DocumentView view = new DocumentView();
        Form form = new Form("doc", new BorderLayout());
        form.add(BorderLayout.CENTER, view);
        form.show();
        flushSerialCalls();
        Paragraph first = (Paragraph) view.getModel().getBlock(0);
        view.getModel().replaceParagraph(first.withText(RichText.of("Body text", TextStyle.DEFAULT)));
        view.setCaret(new TextPosition(first.id, 0));
        flushSerialCalls();
        return view;
    }

    private static String story(List<Block> blocks) {
        StringBuilder sb = new StringBuilder();
        if (blocks == null) {
            return "";
        }
        for (Block b : blocks) {
            if (b instanceof Paragraph) {
                if (sb.length() > 0) {
                    sb.append('|');
                }
                sb.append(((Paragraph) b).text.plainText());
            }
        }
        return sb.toString();
    }

    // a point over the first page, at a page-relative height in points
    private static int[] pointAt(DocumentView v, float pageY) {
        int x = v.getWidth() / 2;
        for (int y = 0; y < v.getHeight(); y++) {
            int zone = v.headerFooterAreaAt(x, y);
            if (pageY < 0 && zone == 2) {
                return new int[] {x, y};
            }
            if (pageY >= 0 && zone == 1) {
                return new int[] {x, y + (int) (pageY * v.getScale())};
            }
        }
        return null;
    }

    @Test
    void doubleTapTypingAndEscape() {
        DocumentView v = view();
        int[] head = pointAt(v, 2);
        assertTrue(head != null, "the page shows a header area");
        assertEquals(1, v.headerFooterAreaAt(head[0], head[1]));
        v.tapped(head[0], head[1], false);
        assertFalse(v.isEditingHeaderFooter(), "a single tap does not enter the mode");
        v.tapped(head[0], head[1], true);
        assertTrue(v.isEditingHeaderFooter());
        assertTrue(v.isEditingHeader());
        assertEquals(0, v.getHeaderFooterPage());

        v.typeText("Acme");
        v.keyPressed('!');
        v.typeText("\nDraft");
        v.deleteBackward();
        assertEquals("Acme!|Draf", story(v.getModel().getDocument().headerFooters().header));
        assertEquals("Body text", ((Paragraph) v.getModel().getBlock(0)).text.plainText(),
                "the body is untouched");

        v.keyPressed(27);
        assertFalse(v.isEditingHeaderFooter(), "Escape leaves the mode");
        v.setCaret(new TextPosition(v.getModel().getBlock(0).id(), 0));
        v.typeText("X");
        assertEquals("Acme!|Draf", story(v.getModel().getDocument().headerFooters().header));
        assertEquals("XBody text", ((Paragraph) v.getModel().getBlock(0)).text.plainText());
    }

    @Test
    void footerEditorAndBodyDoubleTapClose() {
        DocumentView v = view();
        final boolean[] wrote = new boolean[1];
        final DocumentModel m = v.getModel();
        v.setHeaderFooterEditor(new DocumentView.HeaderFooterEditor() {
            @Override
            public List<Block> read(int page, boolean header) {
                assertFalse(header);
                return m.getDocument().headerFooters().footer;
            }

            @Override
            public void write(int page, boolean header, List<Block> blocks) {
                wrote[0] = true;
                HeaderFooters s = m.getDocument().headerFooters();
                m.setDocument(m.getDocument().withHeaderFooters(new HeaderFooters(s.header, blocks,
                        s.firstHeader, s.firstFooter, s.evenHeader, s.evenFooter)));
            }
        });
        int[] foot = pointAt(v, -1);
        assertTrue(foot != null, "the page shows a footer area");
        v.tapped(foot[0], foot[1], true);
        assertTrue(v.isEditingHeaderFooter());
        assertFalse(v.isEditingHeader());
        v.typeText("Page");
        assertTrue(wrote[0], "the installed editor writes the story");
        assertEquals("Page", story(m.getDocument().headerFooters().footer));

        int[] body = pointAt(v, 200);
        assertEquals(0, v.headerFooterAreaAt(body[0], body[1]));
        v.tapped(body[0], body[1], false);
        assertTrue(v.isEditingHeaderFooter(), "a single tap on the body keeps the mode");
        v.tapped(body[0], body[1], true);
        assertFalse(v.isEditingHeaderFooter(), "a double tap on the body leaves the mode");

        v.editHeaderFooter(0, false);
        assertTrue(v.isEditingHeaderFooter());
        v.closeHeaderFooter();
        assertFalse(v.isEditingHeaderFooter(), "the close command leaves the mode");
    }
}
