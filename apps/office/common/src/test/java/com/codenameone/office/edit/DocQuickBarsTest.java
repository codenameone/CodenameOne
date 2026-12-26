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
import com.codename1.ui.Component;
import com.codename1.ui.Form;
import com.codename1.ui.layouts.BorderLayout;
import com.codename1.wordprocessing.DocumentView;
import com.codename1.wordprocessing.Paragraph;
import com.codename1.wordprocessing.TextPosition;
import com.codenameone.office.model.PartKind;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/// The format bar over a selection and the slash that opens the insert menu.
@CodenameOneTest
public class DocQuickBarsTest {
    private static DocQuickBars open(DocumentView[] out) throws Exception {
        PartEditors.DocEditor editor =
                (PartEditors.DocEditor) PartEditors.open(PartKind.DOCUMENT, PartKind.DOCUMENT.empty());
        ToolStrips s = new ToolStrips(editor);
        s.build(editor::undo, editor::redo, k -> { });
        DocumentView view = editor.getView();
        Form f = new Form(new BorderLayout());
        f.add(BorderLayout.CENTER, view);
        f.show();
        f.revalidate();
        out[0] = view;
        return s.getQuickBars();
    }

    /// Caret listeners fire on the EDT; a test thread waits for them.
    private static void settle() {
        com.codename1.ui.Display.getInstance().callSeriallyAndWait(() -> { });
    }

    @Test
    void aSelectionShowsTheBarAndClearingItTakesItAway() throws Exception {
        DocumentView[] v = new DocumentView[1];
        DocQuickBars q = open(v);
        DocumentView view = v[0];
        Paragraph p = (Paragraph) view.getModel().getBlock(0);
        view.setCaret(view.getModel().insertText(new TextPosition(p.id, 0), "Quarterly report",
                DocFormat.caretStyle(view)));
        assertFalse(q.isSelectionBarShowing());

        view.setSelection(new TextPosition(p.id, 0), new TextPosition(p.id, 9));
        settle();
        assertTrue(q.isSelectionBarShowing());
        Component bold = null;
        for (int i = 0; i < q.getSelectionBar().getComponentCount(); i++) {
            Component c = q.getSelectionBar().getComponentAt(i);
            if ("selection:format.bold".equals(c.getName())) {
                bold = c;
            }
        }
        assertNotNull(bold, "the bar offers bold");
        assertTrue(q.getSelectionBar().getComponentCount() >= 5);

        view.setCaret(new TextPosition(p.id, 3));
        settle();
        assertFalse(q.isSelectionBarShowing());
    }

    /// A finger on the bar's Bold formats the selection. The form runs its press listeners
    /// before it asks whether a layer has a button under the press, and a key button refused
    /// to be focusable while a press was under way: the layer answered that nothing there
    /// responded, the press went to the document under the bar, and the tap put the caret
    /// there instead, losing the selection it was meant to format.
    @Test
    void pressingTheBarFormatsTheSelectionInsteadOfTheTextUnderIt() throws Exception {
        DocumentView[] v = new DocumentView[1];
        DocQuickBars q = open(v);
        DocumentView view = v[0];
        Paragraph p = (Paragraph) view.getModel().getBlock(0);
        view.setCaret(view.getModel().insertText(new TextPosition(p.id, 0), "Quarterly report",
                DocFormat.caretStyle(view)));
        view.setSelection(new TextPosition(p.id, 0), new TextPosition(p.id, 9));
        settle();
        assertTrue(q.isSelectionBarShowing());
        Component bold = null;
        for (int i = 0; i < q.getSelectionBar().getComponentCount(); i++) {
            Component c = q.getSelectionBar().getComponentAt(i);
            if ("selection:format.bold".equals(c.getName())) {
                bold = c;
            }
        }
        assertNotNull(bold);
        final Form f = view.getComponentForm();
        final int x = bold.getAbsoluteX() + bold.getWidth() / 2;
        final int y = bold.getAbsoluteY() + bold.getHeight() / 2;
        assertTrue(bold.getWidth() > 0 && view.contains(x, y), "the bar floats over the document");
        com.codename1.ui.Display.getInstance().callSeriallyAndWait(() -> {
            f.pointerPressed(x, y);
            f.pointerReleased(x, y);
        });
        settle();
        TextPosition[] sel = view.getSelection();
        assertNotNull(sel, "the press on the bar must not move the caret into the text");
        assertEquals(0, sel[0].offset);
        assertEquals(9, sel[1].offset);
        Paragraph after = (Paragraph) view.getModel().getBlock(0);
        assertTrue(after.text.styleAt(0).bold, "Bold formatted the selection");
        assertFalse(after.text.styleAt(12).bold, "and nothing past it");
    }

    /// Under a finger the document painted its own Copy/Cut/Paste toolbar under this bar, each
    /// covering the other, so a phone had no clipboard by touch. The bar carries it instead,
    /// and only under a finger: a mouse has its shortcuts and its menus.
    @Test
    void underAFingerTheBarCarriesTheClipboard() throws Exception {
        DocumentView[] v = new DocumentView[1];
        DocQuickBars q = open(v);
        DocumentView view = v[0];
        assertFalse(view.isTouchToolbarEnabled(), "the document's own toolbar would sit under the bar");
        Paragraph p = (Paragraph) view.getModel().getBlock(0);
        view.setCaret(view.getModel().insertText(new TextPosition(p.id, 0), "Quarterly report",
                DocFormat.caretStyle(view)));
        view.setDragEdits(false);
        view.setSelection(new TextPosition(p.id, 0), new TextPosition(p.id, 9));
        settle();
        assertTrue(q.isSelectionBarShowing());
        assertNotNull(q.getClipboardRow().getParent(), "a finger gets the clipboard on the bar");
        Component cut = null;
        StringBuilder names = new StringBuilder();
        for (int i = 0; i < q.getClipboardRow().getComponentCount(); i++) {
            Component c = q.getClipboardRow().getComponentAt(i);
            names.append(c.getName()).append(' ');
            if ("selection:edit.cut".equals(c.getName())) {
                cut = c;
            }
        }
        assertEquals("selection:edit.cut selection:edit.copy selection:edit.paste selection:edit.selectAll ",
                names.toString());
        final Form f = view.getComponentForm();
        final int x = cut.getAbsoluteX() + cut.getWidth() / 2;
        final int y = cut.getAbsoluteY() + cut.getHeight() / 2;
        assertTrue(cut.getWidth() > 0 && view.contains(x, y), "the bar floats over the document");
        com.codename1.ui.Display.getInstance().callSeriallyAndWait(() -> {
            f.pointerPressed(x, y);
            f.pointerReleased(x, y);
        });
        settle();
        assertEquals(" report", ((Paragraph) view.getModel().getBlock(0)).text.plainText(), "Cut took the selection");

        view.setDragEdits(true);
        view.setSelection(new TextPosition(p.id, 1), new TextPosition(p.id, 7));
        settle();
        assertTrue(q.isSelectionBarShowing());
        assertNull(q.getClipboardRow().getParent(), "a mouse does not get the clipboard row");
    }

    @Test
    void onlyALoneSlashAsksForTheMenu() throws Exception {
        DocumentView[] v = new DocumentView[1];
        DocQuickBars q = open(v);
        DocumentView view = v[0];
        Paragraph p = (Paragraph) view.getModel().getBlock(0);
        view.setCaret(view.getModel().insertText(new TextPosition(p.id, 0), "/", DocFormat.caretStyle(view)));
        assertTrue(q.slashTyped());
        view.setCaret(view.getModel().insertText(view.getCaret(), "2", DocFormat.caretStyle(view)));
        assertFalse(q.slashTyped(), "a/2 is text, not a request");
        assertEquals("/2", ((Paragraph) view.getModel().getBlock(0)).text.plainText());
    }

    /// The bar was placed against the caret's line, which ends a selection made downward: it
    /// covered the selected lines above it. It stands above the selection's first line now.
    @Test
    void theBarCoversNoneOfTheSelectedLines() throws Exception {
        DocumentView[] v = new DocumentView[1];
        DocQuickBars q = open(v);
        DocumentView view = v[0];
        com.codename1.wordprocessing.DocumentModel m = view.getModel();
        Paragraph first = (Paragraph) m.getBlock(0);
        m.insertText(new TextPosition(first.id, 0), "Line one alpha bravo", DocFormat.caretStyle(view));
        String[] ids = new String[4];
        ids[0] = first.id;
        for (int i = 1; i < 4; i++) {
            Paragraph last = (Paragraph) m.getBlock(m.getDocument().blocks.size() - 1);
            TextPosition end = new TextPosition(last.id, last.text.length());
            TextPosition next = m.splitParagraph(end);
            m.insertText(next, "Line " + (i + 1) + " charlie delta", DocFormat.caretStyle(view));
            ids[i] = next.paragraphId;
        }
        settle();
        final TextPosition from = new TextPosition(ids[1], 0);
        final TextPosition to = new TextPosition(ids[3], 6);
        final int[] g = new int[4];
        com.codename1.ui.Display.getInstance().callSeriallyAndWait(() -> {
            view.setCaret(from);
            int[] a = view.getCaretRect();
            view.setCaret(to);
            int[] b = view.getCaretRect();
            g[0] = a[1];
            g[1] = b[1] + b[3];
        });
        view.setSelection(from, to);
        settle();
        assertTrue(q.isSelectionBarShowing());
        com.codename1.ui.Display.getInstance().callSeriallyAndWait(() -> {
            Component bar = q.getSelectionBar();
            bar.getComponentForm().revalidate();
            g[2] = bar.getAbsoluteY();
            g[3] = bar.getAbsoluteY() + bar.getHeight();
        });
        assertTrue(g[3] <= g[0] || g[2] >= g[1], "the bar, " + g[2] + " to " + g[3]
                + ", lies over the selected lines, " + g[0] + " to " + g[1]);
    }

    /// The bar over a word on one line stands over that word, not over the caret at its end.
    @Test
    void theBarOverOneWordIsCentredOnIt() throws Exception {
        DocumentView[] v = new DocumentView[1];
        DocQuickBars q = open(v);
        DocumentView view = v[0];
        Paragraph p = (Paragraph) view.getModel().getBlock(0);
        view.getModel().insertText(new TextPosition(p.id, 0), "Line two alpha bravo charlie delta echo foxtrot",
                DocFormat.caretStyle(view));
        settle();
        final TextPosition from = new TextPosition(p.id, 29);
        final TextPosition to = new TextPosition(p.id, 34);
        final int[] g = new int[4];
        com.codename1.ui.Display.getInstance().callSeriallyAndWait(() -> {
            view.setCaret(from);
            g[0] = view.getCaretRect()[0];
            view.setCaret(to);
            g[1] = view.getCaretRect()[0];
        });
        view.setSelection(from, to);
        settle();
        com.codename1.ui.Display.getInstance().callSeriallyAndWait(() -> {
            Component bar = q.getSelectionBar();
            bar.getComponentForm().revalidate();
            g[2] = bar.getAbsoluteX() + bar.getWidth() / 2;
            g[3] = bar.getAbsoluteX();
        });
        int word = (g[0] + g[1]) / 2;
        assertTrue(Math.abs(g[2] - word) <= 2, "the bar is centred at " + g[2]
                + ", the word at " + word + " (" + g[0] + " to " + g[1] + ")");
    }
}
