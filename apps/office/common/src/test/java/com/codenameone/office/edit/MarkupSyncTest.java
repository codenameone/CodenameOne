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

import com.codename1.testing.junit.CodenameOneTest;
import com.codename1.ui.CN;
import com.codename1.ui.Form;
import com.codename1.ui.layouts.BorderLayout;
import com.codename1.wordprocessing.Document;
import com.codename1.wordprocessing.DocumentModel;
import com.codename1.wordprocessing.DocumentView;
import com.codename1.wordprocessing.MarkupProfile;
import com.codename1.wordprocessing.Paragraph;
import com.codename1.wordprocessing.TextPosition;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/// The source and page panes of a markup document stay in step.
@CodenameOneTest
public class MarkupSyncTest {
    static void pump(int ms) throws Exception {
        long end = System.currentTimeMillis() + ms;
        while (System.currentTimeMillis() < end) {
            CN.callSeriallyAndWait(() -> { });
            Thread.sleep(20);
        }
    }

    static final class Rig {
        DocumentModel model;
        DocumentView view;
        MarkupPane pane;
        Form form;
    }

    static Rig open(String text, Document.Format format, MarkupPane.Mode mode) throws Throwable {
        final Rig r = new Rig();
        DocCommandsTest.onEdt(() -> {
            // the app builds the editor while the previous screen is still the one showing
            Form home = new Form("home", new BorderLayout());
            home.show();
            r.model = new DocumentModel(Document.fromString(text, format));
            r.view = new DocumentView(r.model);
            r.model.setBlockFilter(MarkupProfile.forFormat(format));
            r.pane = new MarkupPane(r.model, r.view, format);
            if (mode != null) {
                r.pane.setMode(mode);
            }
        });
        // the source editor's backend comes up on the next EDT cycle, before the new form shows
        pump(60);
        DocCommandsTest.onEdt(() -> {
            r.form = new Form("doc", new BorderLayout());
            r.form.add(BorderLayout.CENTER, r.pane);
            r.form.show();
        });
        pump(100);
        return r;
    }

    static String source(Rig r) throws Throwable {
        final String[] out = new String[1];
        DocCommandsTest.onEdt(() -> r.pane.getSource().getText(t -> out[0] = t));
        return out[0];
    }

    static String md(Rig r) {
        return r.model.getDocument().toString(Document.Format.MARKDOWN);
    }

    static void typeOnPage(Rig r, char c, boolean click) throws Throwable {
        DocCommandsTest.onEdt(() -> {
            Form f = r.form;
            int x = r.view.getAbsoluteX() + r.view.getWidth() / 2;
            int y = r.view.getAbsoluteY() + r.view.getHeight() / 4;
            if (click) {
                f.pointerPressed(x, y);
                f.pointerReleased(x, y);
            }
            f.keyPressed(c);
            f.keyReleased(c);
        });
    }

    /// Item 3 of the review: the first edits made on the page never reached the source, and
    /// the next keystroke in the source parsed them away again.
    @Test
    public void firstPageEditsReachTheSourceAndSurviveASourceEdit() throws Throwable {
        Rig r = open("# Title\n\nHello world\n", Document.Format.MARKDOWN, MarkupPane.Mode.SPLIT);
        typeOnPage(r, 'Q', true);
        assertTrue(md(r).indexOf("Q") >= 0, md(r));
        pump(450);
        String src = source(r);
        assertTrue(src.indexOf('Q') >= 0, "the source follows the page: " + src);
        // now a keystroke in the source; the page edit must survive the reparse
        DocCommandsTest.onEdt(() -> {
            r.pane.getSource().setCursorPosition(0);
            r.pane.getSource().insertAtCursor("Z");
        });
        pump(450);
        assertTrue(md(r).indexOf("Q") >= 0, "page edit kept: " + md(r));
        assertTrue(md(r).indexOf("Z") >= 0, "source edit applied: " + md(r));
        assertEquals(md(r), source(r));
    }

    @Test
    public void markupOpensSideBySideWhereThereIsRoom() {
        assertEquals(MarkupPane.Mode.SPLIT, MarkupPane.defaultMode(Document.Format.MARKDOWN, true));
        assertEquals(MarkupPane.Mode.SPLIT, MarkupPane.defaultMode(Document.Format.ASCIIDOC, true));
        assertEquals(MarkupPane.Mode.SPLIT, MarkupPane.defaultMode(Document.Format.TEX, true));
        assertEquals(MarkupPane.Mode.PAGE, MarkupPane.defaultMode(Document.Format.MARKDOWN, false));
        assertEquals(MarkupPane.Mode.PAGE, MarkupPane.defaultMode(Document.Format.TEX, false));
    }

    static final String MD = "# Heading One\n\n- first item\n- second *em* item\n\n"
            + "Some **bold** and `code` text.\n\n```\nint x = 1;\n```\n";
    static final String ADOC = "= Title\n\n== Section\n\n* one\n* two _em_\n\nSome *bold* text.\n\n"
            + "----\nint y = 2;\n----\n";
    static final String TEX = "\\documentclass{article}\n\\begin{document}\n\\section{Intro}\n\n"
            + "Some \\textbf{bold} and \\emph{em} text.\n\n\\begin{itemize}\n\\item first\n\\item second\n"
            + "\\end{itemize}\n\n\\begin{verbatim}\nint z = 3;\n\\end{verbatim}\n\\end{document}\n";

    // every character of every paragraph maps onto the same character of the source, and back
    private static int checkMap(String text, Document.Format f) throws java.io.IOException {
        DocumentModel model = new DocumentModel(Document.fromString(text, f));
        String src = model.getDocument().toString(f);
        MarkupPositions map = MarkupPositions.build(model, src, f);
        int checked = 0;
        for (int b = 0; b < model.size(); b++) {
            if (!(model.getBlock(b) instanceof Paragraph)) {
                continue;
            }
            Paragraph p = (Paragraph) model.getBlock(b);
            String t = p.plainText();
            for (int k = 0; k < t.length(); k++) {
                int at = map.toSource(new TextPosition(p.id, k));
                char want = t.charAt(k);
                char got = src.charAt(at);
                assertTrue(got == want || Character.isWhitespace(want) && Character.isWhitespace(got),
                        f + " '" + t + "'[" + k + "] -> " + at + " '" + got + "' in " + src);
                assertEquals(new TextPosition(p.id, k), map.toDocument(at), f + " back from " + at);
                checked++;
            }
        }
        return checked;
    }

    @Test
    public void positionsMapBothWaysInEveryMarkup() throws java.io.IOException {
        assertTrue(checkMap(MD, Document.Format.MARKDOWN) > 40);
        assertTrue(checkMap(ADOC, Document.Format.ASCIIDOC) > 25);
        assertTrue(checkMap(TEX, Document.Format.TEX) > 30);
        // the specific constructs land where a reader expects
        DocumentModel model = new DocumentModel(Document.fromString(MD, Document.Format.MARKDOWN));
        String src = model.getDocument().toString(Document.Format.MARKDOWN);
        MarkupPositions map = MarkupPositions.build(model, src, Document.Format.MARKDOWN);
        Paragraph heading = (Paragraph) model.getBlock(0);
        assertEquals(src.indexOf("Heading"), map.toSource(new TextPosition(heading.id, 0)));
        // a caret on the heading's marker belongs to the heading's start
        assertEquals(new TextPosition(heading.id, 0), map.toDocument(0));
        int bold = src.indexOf("bold");
        TextPosition inBold = map.toDocument(bold + 2);
        assertEquals("Some bold and code text.".indexOf("bold") + 2, inBold.offset);
        int code = src.indexOf("int x");
        TextPosition inCode = map.toDocument(code + 4);
        assertEquals(4, inCode.offset);
        assertEquals(code + 4, map.toSource(inCode));
    }

    private static int sourceGhost(Rig r) throws Throwable {
        final int[] out = new int[1];
        DocCommandsTest.onEdt(() -> r.pane.getSource().getGhostCaret(v -> out[0] = v.intValue()));
        return out[0];
    }

    private static int sourceScroll(Rig r) throws Throwable {
        final int[] out = new int[1];
        DocCommandsTest.onEdt(() -> r.pane.getSource().getEditorScrollY(v -> out[0] = v.intValue()));
        return out[0];
    }

    private static void clickSource(Rig r) throws Throwable {
        DocCommandsTest.onEdt(() -> {
            com.codename1.ui.CodeEditor s = r.pane.getSource();
            int x = s.getAbsoluteX() + s.getWidth() / 2;
            int y = s.getAbsoluteY() + 5;
            r.form.pointerPressed(x, y);
            r.form.pointerReleased(x, y);
        });
    }

    @Test
    public void ghostCaretsMirrorTheLeadingSide() throws Throwable {
        Rig r = open(MD, Document.Format.MARKDOWN, MarkupPane.Mode.SPLIT);
        typeOnPage(r, 'Q', true);
        pump(450);
        // the page leads: the source shows a ghost at the page caret's character
        DocCommandsTest.onEdt(() -> r.view.setCaret(new TextPosition(((Paragraph) r.model.getBlock(0)).id, 3)));
        pump(60);
        String src = source(r);
        int ghost = sourceGhost(r);
        assertEquals(src.indexOf("Heading") + 3, ghost, src);
        assertEquals(null, r.view.getGhostCaret());
        // the source leads: the page shows a ghost where the source caret is
        clickSource(r);
        pump(60);
        final int at = src.indexOf("second") + 2;
        DocCommandsTest.onEdt(() -> r.pane.getSource().setCursorPosition(at));
        pump(60);
        TextPosition pg = r.view.getGhostCaret();
        assertNotNull(pg);
        Paragraph item = r.model.findParagraph(pg.paragraphId);
        assertEquals("second em item", item.plainText());
        assertEquals(2, pg.offset);
        assertEquals(-1, sourceGhost(r));
        // the ghosts go with the side by side view
        DocCommandsTest.onEdt(() -> r.pane.setMode(MarkupPane.Mode.PAGE));
        assertEquals(null, r.view.getGhostCaret());
        assertEquals(-1, sourceGhost(r));
    }

    @Test
    public void passiveSideScrollsOnlyWhenTheGhostLeavesIt() throws Throwable {
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < 200; i++) {
            sb.append("Paragraph number ").append(i).append(" with some words.\n\n");
        }
        Rig r = open(sb.toString(), Document.Format.MARKDOWN, MarkupPane.Mode.SPLIT);
        typeOnPage(r, 'Q', true);
        pump(450);
        assertEquals(0, sourceScroll(r));
        // a caret still in the source's view: no scrolling
        DocCommandsTest.onEdt(() -> r.view.setCaret(new TextPosition(((Paragraph) r.model.getBlock(2)).id, 0)));
        pump(60);
        assertEquals(0, sourceScroll(r));
        // far below it: the source scrolls just enough
        DocCommandsTest.onEdt(() -> r.view.setCaret(new TextPosition(((Paragraph) r.model.getBlock(150)).id, 0)));
        pump(60);
        int s1 = sourceScroll(r);
        assertTrue(s1 > 0);
        // a paragraph a few above is still in view: the source stays put
        DocCommandsTest.onEdt(() -> r.view.setCaret(new TextPosition(((Paragraph) r.model.getBlock(146)).id, 0)));
        pump(60);
        assertEquals(s1, sourceScroll(r));
        // typing on the page rewrites the source; the source must not jump
        typeOnPage(r, 'W', false);
        pump(450);
        assertTrue(source(r).indexOf('W') >= 0);
        assertEquals(s1, sourceScroll(r));
    }
}
