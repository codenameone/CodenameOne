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
package com.codename1.presentation;

import com.codename1.junit.FormTest;
import com.codename1.junit.UITestBase;
import com.codename1.ui.Form;
import com.codename1.ui.layouts.BorderLayout;

import com.codename1.wordprocessing.DocumentView;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/// The slide editor's commands and geometry.
///
/// A test that shows a form is a `@FormTest`, never a plain `@Test`: a plain one runs on
/// the test runner's thread, where `Form.show()` only queues the show for the EDT, and the
/// EDT then initializes, lays out and animates the form while the test is still changing it.
class SlideViewEditingTest extends UITestBase {
    private static SlideView shown(PresentationModel m) {
        SlideView v = new SlideView(m);
        Form f = new Form("Edit", new BorderLayout());
        f.add(BorderLayout.CENTER, v);
        f.show();
        return v;
    }

    @FormTest
    void resizingKeepsTheOppositeCornerUnderRotation() {
        SlideElement e = new ShapeElement("e", "rect", 100, 100, 200, 100, Fill.solid(0),
                LineStyle.NONE, null).withRotation(90);
        float[][] before = SlideView.handles(e, 0);
        // drag the bottom right handle (index 4) outward
        float[] b = SlideView.resize(e, 4, 10, 20);
        SlideElement after = e.withBounds(b[0], b[1], b[2], b[3]);
        float[][] h = SlideView.handles(after, 0);
        assertEquals(before[0][0], h[0][0], 0.01f, "top left stays");
        assertEquals(before[0][1], h[0][1], 0.01f, "top left stays");
    }

    @FormTest
    void rotationSnaps() {
        ShapeElement e = new ShapeElement("e", "rect", 0, 0, 100, 100, Fill.solid(0),
                LineStyle.NONE, null);
        // straight to the right of the centre is 90 degrees
        assertEquals(90, SlideView.rotationTo(e, 200, 51), 0.01f);
        assertEquals(0, SlideView.rotationTo(e, 50, -100), 0.01f);
    }

    @FormTest
    void commandsGoThroughTheModel() {
        PresentationModel m = new PresentationModel(Decks.everything());
        SlideView v = shown(m);
        String id = v.addShape("ellipse");
        assertEquals(id, v.getSelection());
        assertNotNull(m.getSlide(0).find(id));
        v.sendToBack();
        assertEquals(id, m.getSlide(0).elements.get(0).id);
        assertTrue(v.deleteSelection());
        assertNull(m.getSlide(0).find(id));
        assertTrue(m.undo());
        assertNotNull(m.getSlide(0).find(id));
        v.setSlideIndex(1);
        assertNull(v.getSelection());
    }

    @FormTest
    void inPlaceTextEditingIsOneUndoStep() {
        PresentationModel m = new PresentationModel(Decks.everything());
        SlideView v = shown(m);
        assertTrue(v.beginTextEdit("e1"));
        assertNotNull(v.getTextEditor());
        v.getTextEditor().selectAll();
        v.getTextEditor().typeText("Hel");
        v.getTextEditor().typeText("lo");
        v.endTextEdit();
        assertEquals("Hello", m.getSlide(0).title());
        assertTrue(m.undo());
        assertEquals("Quarterly review", m.getSlide(0).title());
        assertFalse(v.beginTextEdit("e4"), "a picture has no text");
    }

    @FormTest
    void typingIntoANewTextBoxReplacesItsPlaceholder() {
        PresentationModel m = new PresentationModel(Decks.everything());
        SlideView v = shown(m);
        String id = v.addTextBox();
        assertNotNull(v.getTextEditor(), "a new text box opens for typing");
        v.getTextEditor().typeText("Agenda");
        v.endTextEdit();
        ShapeElement box = (ShapeElement) m.getSlide(0).find(id);
        assertEquals("Agenda", box.text.plainText(), "the first keystroke replaces the box's placeholder text");
    }

    // In the browser, the first key typed straight after Text box was lost: "one two three"
    // became "ne two three". The key went down before the box was there, so the browser sent
    // it to the key pipeline; by the time it was handled the box had bound its text input
    // session, and the view took text from the session alone.
    @FormTest
    void aKeyTypedAsTheTextBoxOpensIsKept() {
        implementation.setTextInputSessions(true);
        implementation.setHardwareGameKeysSupported(false);
        try {
            PresentationModel m = new PresentationModel(Decks.everything());
            SlideView v = shown(m);
            String id = v.addTextBox();
            for (int i = 0; i < 4; i++) {
                flushSerialCalls();
            }
            com.codename1.ui.TextInputClient session = implementation.getTextInputClient();
            assertNotNull(session, "the box bound a session");
            Form form = com.codename1.ui.Display.getInstance().getCurrent();
            form.keyPressed('o');
            form.keyReleased('o');
            assertEquals("o", v.getTextEditor().getModel().getDocument().plainText(),
                    "the key queued before the session replaced the placeholder");
            assertEquals("o", implementation.getTextInputState().getText(),
                    "and the platform is told, so its copy agrees");
            // what the session delivers from then on is typed once
            session.commitText("n");
            session.commitText("e");
            v.endTextEdit();
            assertEquals("one", ((ShapeElement) m.getSlide(0).find(id)).text.plainText());
        } finally {
            implementation.setTextInputSessions(false);
            implementation.setHardwareGameKeysSupported(true);
        }
    }

    // A theme that colours DocumentView (the office's, light and dark) painted that colour
    // over the slide while a box's text was edited: grey in light mode, black in dark mode,
    // so dark text sat on a black box. The editor is transparent over the slide.
    @FormTest
    void theTextEditorIsTransparentUnderAThemedDocumentView() {
        java.util.Hashtable<String, Object> theme = new java.util.Hashtable<String, Object>();
        theme.put("DocumentView.bgColor", "0b0d10");
        theme.put("DocumentView.transparency", "255");
        com.codename1.ui.plaf.UIManager.getInstance().setThemeProps(theme);
        try {
            PresentationModel m = new PresentationModel(Decks.everything());
            SlideView v = shown(m);
            v.addTextBox();
            flushSerialCalls();
            DocumentView ed = v.getTextEditor();
            assertNotNull(ed);
            ed.setFocusable(true);
            ed.requestFocus();
            // as the app does when the mode switches
            ed.getComponentForm().refreshTheme(false);
            flushSerialCalls();
            assertEquals(0, ed.getStyle().getBgTransparency() & 0xff, "the editor stays transparent");
            assertEquals(0, ed.getSelectedStyle().getBgTransparency() & 0xff, "focused too");
            assertEquals(0, ed.getUnselectedStyle().getBgTransparency() & 0xff, "and unfocused");
        } finally {
            com.codename1.ui.plaf.UIManager.getInstance().setThemeProps(new java.util.Hashtable<String, Object>());
        }
    }

    // The editor is transparent, so a repaint of it alone was filled in behind with the
    // canvas's style colour - the desk, black in dark mode - and not the slide the canvas
    // paints: dark text on a black box. It paints the slide under itself.
    @FormTest
    void theTextEditorRepaintedAloneShowsTheSlideUnderIt() {
        java.util.Hashtable<String, Object> theme = new java.util.Hashtable<String, Object>();
        theme.put("SlideViewCanvas.bgColor", "0b0d10");
        theme.put("SlideViewCanvas.transparency", "255");
        com.codename1.ui.plaf.UIManager.getInstance().setThemeProps(theme);
        try {
            PresentationModel m = new PresentationModel(Decks.everything());
            SlideView v = shown(m);
            v.getComponentForm().refreshTheme(false);
            v.addTextBox();
            flushSerialCalls();
            DocumentView ed = v.getTextEditor();
            assertNotNull(ed);
            com.codename1.ui.Form f = ed.getComponentForm();
            com.codename1.ui.Image whole = com.codename1.ui.Image.createImage(f.getWidth(), f.getHeight(), 0xff00ff00);
            f.paintComponent(whole.getGraphics(), true);
            com.codename1.ui.Image alone = com.codename1.ui.Image.createImage(f.getWidth(), f.getHeight(), 0xff00ff00);
            ed.paintComponent(alone.getGraphics(), true);
            // a point inside the box, clear of its text
            int px = ed.getAbsoluteX() + ed.getWidth() - 3;
            int py = ed.getAbsoluteY() + ed.getHeight() - 3;
            int w = f.getWidth();
            int a = whole.getRGB()[py * w + px] & 0xffffff;
            int b = alone.getRGB()[py * w + px] & 0xffffff;
            assertTrue(a != 0x0b0d10, "the slide is under the box when everything paints");
            assertEquals(Integer.toHexString(a), Integer.toHexString(b), "and when the editor repaints alone");
        } finally {
            com.codename1.ui.plaf.UIManager.getInstance().setThemeProps(new java.util.Hashtable<String, Object>());
        }
    }

    // QA saw text put in a new box in one insert, as a paste delivers it, come out much smaller
    // than typed text. One commit and a paste over the selected placeholder both keep the
    // box's 24 points.
    @FormTest
    void textPutInANewBoxInOneInsertKeepsItsSize() {
        implementation.setTextInputSessions(true);
        try {
            PresentationModel m = new PresentationModel(Decks.everything());
            SlideView v = shown(m);
            String a = v.addTextBox();
            for (int i = 0; i < 4; i++) {
                flushSerialCalls();
            }
            com.codename1.ui.TextInputClient session = implementation.getTextInputClient();
            assertNotNull(session);
            session.commitText("Pasted words");
            v.endTextEdit();
            flushSerialCalls();
            assertSize24(m, a, "Pasted words");
            String b = v.addTextBox();
            for (int i = 0; i < 4; i++) {
                flushSerialCalls();
            }
            com.codename1.ui.Display.getInstance().copyToClipboard("Pasted again");
            session = implementation.getTextInputClient();
            assertNotNull(session);
            session.onKeyCommand(com.codename1.ui.TextInputClient.KEY_PASTE, 0);
            v.endTextEdit();
            flushSerialCalls();
            assertSize24(m, b, "Pasted again");
        } finally {
            implementation.setTextInputSessions(false);
        }
    }

    private static void assertSize24(PresentationModel m, String id, String text) {
        ShapeElement e = (ShapeElement) m.getSlide(0).find(id);
        assertEquals(text, e.text.plainText());
        com.codename1.wordprocessing.Paragraph para = (com.codename1.wordprocessing.Paragraph) e.text.blocks.get(0);
        for (int i = 0; i < text.length(); i++) {
            assertEquals(24f, para.text.styleAt(i).size, 0.01f, "character " + i + " of " + text);
        }
    }

    // A second text box went exactly over the first, so it looked as if nothing was added.
    @FormTest
    void aSecondTextBoxIsNotPutOverTheFirst() {
        PresentationModel m = new PresentationModel(Decks.everything());
        SlideView v = shown(m);
        String a = v.addTextBox();
        v.endTextEdit();
        String b = v.addTextBox();
        v.endTextEdit();
        String c = v.addTextBox();
        v.endTextEdit();
        SlideElement ea = m.getSlide(0).find(a);
        SlideElement eb = m.getSlide(0).find(b);
        SlideElement ec = m.getSlide(0).find(c);
        assertTrue(ea.x != eb.x || ea.y != eb.y, "the second box is not over the first");
        assertTrue((ec.x != eb.x || ec.y != eb.y) && (ec.x != ea.x || ec.y != ea.y), "nor the third over either");
        com.codename1.presentation.Presentation p = m.getPresentation();
        for (SlideElement e : new SlideElement[]{ea, eb, ec}) {
            assertTrue(e.x >= 0 && e.y >= 0 && e.x + e.width <= p.width && e.y + e.height <= p.height,
                    "on the slide: " + e.x + "," + e.y);
        }
    }

    // Escape did nothing while a box's text was being edited: the edit stayed open, so Delete
    // went into the text instead of removing the box, and every key after it was typed.
    // Escape ends the edit and leaves the box selected.
    @FormTest
    void escapeEndsTheTextEditAndKeepsTheBoxSelected() {
        implementation.setTextInputSessions(true);
        try {
            PresentationModel m = new PresentationModel(Decks.everything());
            SlideView v = shown(m);
            int before = m.getSlide(0).elements.size();
            String id = v.addTextBox();
            for (int i = 0; i < 4; i++) {
                flushSerialCalls();
            }
            com.codename1.ui.TextInputClient session = implementation.getTextInputClient();
            assertNotNull(session, "the box bound a session");
            session.commitText("Gone");
            session.onKeyCommand(com.codename1.ui.TextInputClient.KEY_ESCAPE, 0);
            for (int i = 0; i < 4; i++) {
                flushSerialCalls();
            }
            assertNull(v.getTextEditor(), "Escape ended the edit");
            assertTrue(v.getSelectedIds().contains(id), "and the box stays selected");
            assertEquals("Gone", ((ShapeElement) m.getSlide(0).find(id)).text.plainText(), "with its text");
            // so Delete now removes the box
            com.codename1.ui.Display.getInstance().getCurrent().keyPressed(127);
            com.codename1.ui.Display.getInstance().getCurrent().keyReleased(127);
            flushSerialCalls();
            assertNull(m.getSlide(0).find(id), "Delete removed it");
            assertEquals(before, m.getSlide(0).elements.size());
        } finally {
            implementation.setTextInputSessions(false);
        }
    }

    // Typed a key at a time, as a person types, into a new box: the placeholder has to go with
    // the first key, or it is kept after the words ("Alpha BetaText").
    @FormTest
    void theFirstWordTypedIntoANewTextBoxIsKept() {
        PresentationModel m = new PresentationModel(Decks.everything());
        SlideView v = shown(m);
        String id = v.addTextBox();
        String typed = "Alpha Beta";
        for (int i = 0; i < typed.length(); i++) {
            v.getTextEditor().typeText(typed.substring(i, i + 1));
        }
        assertEquals(typed, ((ShapeElement) m.getSlide(0).find(id)).text.plainText(), "while typing");
        assertEquals(typed, v.getTextEditor().getModel().getDocument().plainText(), "in the editor");
        v.endTextEdit();
        assertEquals(typed, ((ShapeElement) m.getSlide(0).find(id)).text.plainText());
    }
}
