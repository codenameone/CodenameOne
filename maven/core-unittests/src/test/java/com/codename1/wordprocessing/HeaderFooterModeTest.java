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

import com.codename1.junit.FormTest;
import com.codename1.junit.UITestBase;
import com.codename1.ui.Form;
import com.codename1.ui.layouts.BorderLayout;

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

    @FormTest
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

    @FormTest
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

    // a view in header mode on page 0 whose header reads text, caret at its end
    private DocumentView headerWith(String text) {
        DocumentView v = view();
        v.editHeaderFooter(0, true);
        v.typeText(text);
        return v;
    }

    private static String header(DocumentView v) {
        return story(v.getModel().getDocument().headerFooters().header);
    }

    private static void key(DocumentView v, int command, boolean shift) {
        v.onKeyCommand(command, shift ? com.codename1.ui.TextInputClient.MOD_SHIFT : 0);
    }

    @FormTest
    void tapPlacesTheCaretAtTheTappedCharacter() {
        DocumentView v = headerWith("Acme Corporation");
        int[] head = pointAt(v, 0);
        assertTrue(head != null);
        // the header row: scan down until a tap lands mid-text
        int seenZero = 0;
        int seenMiddle = 0;
        int last = -1;
        boolean monotonic = true;
        for (int dy = 0; dy < 60 && seenMiddle == 0; dy += 2) {
            last = -1;
            for (int x = 0; x < v.getWidth(); x += 3) {
                if (v.headerFooterAreaAt(x, head[1] + dy) != 1) {
                    continue;
                }
                v.tapped(x, head[1] + dy, false);
                assertTrue(v.isEditingHeaderFooter());
                int off = v.getHeaderFooterCaret().offset;
                if (off < last) {
                    monotonic = false;
                }
                last = off;
                if (off == 0) {
                    seenZero++;
                }
                if (off > 2 && off < 14) {
                    seenMiddle++;
                }
            }
        }
        assertTrue(seenMiddle > 0, "some tap lands inside the text");
        assertTrue(seenZero > 0, "a tap left of the text lands at its start");
        assertTrue(monotonic, "the caret follows the tap from left to right");
    }

    @FormTest
    void insertBackspaceDeleteAndEnterAtTheCaret() {
        DocumentView v = headerWith("Acme Corp");
        key(v, com.codename1.ui.TextInputClient.KEY_HOME, false);
        assertEquals(0, v.getHeaderFooterCaret().offset);
        for (int i = 0; i < 4; i++) {
            key(v, com.codename1.ui.TextInputClient.KEY_RIGHT, false);
        }
        v.typeText("!");
        assertEquals("Acme! Corp", header(v));
        v.deleteBackward();
        v.deleteBackward();
        assertEquals("Acm Corp", header(v));
        v.deleteForward();
        assertEquals("AcmCorp", header(v));
        v.typeText("e\n");
        assertEquals("Acme|Corp", header(v));
        assertEquals(0, v.getHeaderFooterCaret().offset, "the caret starts the new paragraph");
        v.deleteBackward();
        assertEquals("AcmeCorp", header(v), "Backspace at a paragraph start joins");
        key(v, com.codename1.ui.TextInputClient.KEY_END, false);
        assertEquals(8, v.getHeaderFooterCaret().offset);
        assertEquals("Body text", ((Paragraph) v.getModel().getBlock(0)).text.plainText());
    }

    @FormTest
    void shiftSelectionIsReplacedByTyping() {
        DocumentView v = headerWith("Acme Corp");
        key(v, com.codename1.ui.TextInputClient.KEY_LEFT, true);
        key(v, com.codename1.ui.TextInputClient.KEY_LEFT, true);
        key(v, com.codename1.ui.TextInputClient.KEY_LEFT, true);
        key(v, com.codename1.ui.TextInputClient.KEY_LEFT, true);
        TextPosition[] sel = v.getHeaderFooterSelection();
        assertTrue(sel != null);
        assertEquals(5, sel[0].offset);
        assertEquals(9, sel[1].offset);
        v.typeText("Inc");
        assertEquals("Acme Inc", header(v));
        assertTrue(v.getHeaderFooterSelection() == null);
    }

    @FormTest
    void undoRevertsHeaderEdits() {
        DocumentView v = headerWith("Acme");
        key(v, com.codename1.ui.TextInputClient.KEY_HOME, false);
        v.typeText("X");
        assertEquals("XAcme", header(v));
        key(v, com.codename1.ui.TextInputClient.KEY_UNDO, false);
        assertEquals("Acme", header(v));
        key(v, com.codename1.ui.TextInputClient.KEY_REDO, false);
        assertEquals("XAcme", header(v));
        assertTrue(v.isEditingHeaderFooter());
    }

    @FormTest
    void eachSectionUsesItsOwnMargins() {
        DocumentView v = view();
        PageSpec small = new PageSpec(300, 400, 20, 20, 20, 20);
        PageSpec deep = new PageSpec(300, 400, 120, 20, 20, 20);
        java.util.List<Block> blocks = new java.util.ArrayList<Block>();
        blocks.add(new Paragraph("p1", RichText.of("One")));
        blocks.add(new SectionBreak("s1", deep, true));
        blocks.add(new Paragraph("p2", RichText.of("Two")));
        v.getModel().setDocument(new Document(blocks, small, "t", 10));
        flushSerialCalls();
        assertEquals(2, v.getLayout().getPageCount());
        assertEquals(120f, v.getLayout().getPageSpec(1).top, 0.01f);
        // walk down the middle and measure each page's header band
        int x = v.getWidth() / 2;
        java.util.List<Integer> bands = new java.util.ArrayList<Integer>();
        int run = 0;
        int maxY = (int) (900 * v.getScale()) + 40;
        for (int y = 0; y < maxY; y++) {
            int zone = v.headerFooterAreaAt(x, y);
            if (zone == 1) {
                run++;
            } else if (run > 0) {
                bands.add(run);
                run = 0;
            }
        }
        assertTrue(bands.size() >= 2, "both pages show a header band");
        assertTrue(bands.get(1) > bands.get(0) * 4, "the second section's deeper top margin");
    }

    @FormTest
    void consecutiveTypingIsOneUndoStep() {
        DocumentView v = headerWith("Acme");
        v.typeText(" ");
        v.typeText("I");
        v.typeText("n");
        v.typeText("c");
        assertEquals("Acme Inc", header(v));
        assertTrue(v.getModel().undo());
        assertEquals("Acme ", header(v), "the word typed is one step");
    }

    @FormTest
    void copyCutPasteAndSelectAllInTheHeader() {
        DocumentView v = headerWith("Acme Corp");
        v.selectAll();
        TextPosition[] sel = v.getHeaderFooterSelection();
        assertTrue(sel != null);
        assertEquals(0, sel[0].offset);
        assertEquals(9, sel[1].offset);
        v.copySelection();
        com.codename1.ui.ClipboardContent c = com.codename1.ui.Display.getInstance().getClipboardContent();
        assertEquals("Acme Corp", c.getText(com.codename1.ui.ClipboardContent.MIME_TEXT));
        v.cutSelection();
        assertEquals("", header(v));
        v.pasteClipboard();
        v.pasteClipboard();
        assertEquals("Acme CorpAcme Corp", header(v));
        assertEquals("Body text", ((Paragraph) v.getModel().getBlock(0)).text.plainText(),
                "the body is untouched");
    }

    @FormTest
    void footerSitsWhereThePagePlacesIt() {
        DocumentView v = view();
        java.util.List<Block> foot = new java.util.ArrayList<Block>();
        foot.add(new Paragraph("f1", RichText.of("One")));
        foot.add(new Paragraph("f2", RichText.of("Two")).withSpacing(0, 60, 1));
        HeaderFooters s = v.getModel().getDocument().headerFooters();
        v.getModel().setDocument(v.getModel().getDocument().withHeaderFooters(new HeaderFooters(
                s.header, foot, s.firstHeader, s.firstFooter, s.evenHeader, s.evenFooter)));
        flushSerialCalls();
        LayoutItem two = null;
        for (LayoutItem it : v.getLayout().getPage(0).getItems()) {
            if (it.kind == LayoutItem.TEXT && it.text != null && it.text.indexOf("Two") >= 0) {
                two = it;
            }
        }
        assertTrue(two != null, "the page paints the footer");
        int[] top = pointAt(v, 0);
        int y = top[1] + Math.round((two.y + two.height / 2) * v.getScale());
        v.editHeaderFooter(0, false);
        v.tapped(top[0], y, false);
        assertEquals("f2", v.getHeaderFooterCaret().paragraphId,
                "a tap on the painted second line reaches the second paragraph");
    }
}
