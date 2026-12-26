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
import com.codename1.ui.ClipboardContent;
import com.codename1.ui.Display;
import com.codename1.ui.Form;
import com.codename1.ui.TextInputState;
import com.codename1.ui.geom.Dimension;
import com.codename1.ui.layouts.BorderLayout;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/// Every text container the document view edits, against every editing feature. The
/// features were once tested in body paragraphs only, and a table cell that painted its
/// words run together, or a text box where a double click, Copy and Cut did nothing,
/// passed every test. Each container is a right-to-left Hebrew phrase of three words; a
/// cell of the matrix is one container and one feature, and the test reports every cell
/// that fails rather than stopping at the first.
class TextContainerFeatureMatrixTest extends UITestBase {
    // three placeholder Hebrew words
    private static final String TEXT = "\u05d0\u05d1\u05d2 \u05d3\u05d4\u05d5 \u05d6\u05d7";

    private static final String[] CONTAINERS = {"body", "cell", "box"};

    private static final String[] FEATURES = {"tap", "doubleClick", "tripleClick", "drag", "copy", "cut",
        "paste", "type", "delete", "rtlRoundTrip", "direction", "spaces"};

    /// One container's text, reached through the view the way a user reaches it.
    private abstract static class Target {
        final DocumentView v;
        final Form f;

        Target(DocumentView v, Form f) {
            this.v = v;
            this.f = f;
        }

        // starts editing the container's text, the caret at its end
        abstract void enter();

        abstract String text();

        abstract int caret();

        // {start, end}, or null with nothing selected
        abstract int[] selection();

        // the absolute screen point where the caret before offset k is drawn
        abstract int[] point(int k);

        // whether the painted gap at every space is at least a space wide
        abstract boolean spacesPainted();

        void tap(int k) {
            int[] p = point(k);
            f.pointerPressed(p[0], p[1]);
            f.pointerReleased(p[0], p[1]);
        }
    }

    private static final class ParagraphTarget extends Target {
        final String id;

        ParagraphTarget(DocumentView v, Form f, String id) {
            super(v, f);
            this.id = id;
        }

        @Override
        void enter() {
            v.setCaret(new TextPosition(id, text().length()));
        }

        @Override
        String text() {
            return v.getModel().findParagraph(id).text.plainText();
        }

        @Override
        int caret() {
            TextPosition c = v.getCaret();
            return c != null && id.equals(c.paragraphId) ? c.offset : -1;
        }

        @Override
        int[] selection() {
            TextPosition[] s = v.getSelection();
            if (s == null || !id.equals(s[0].paragraphId) || !id.equals(s[1].paragraphId)) {
                return null;
            }
            return new int[] {s[0].offset, s[1].offset};
        }

        @Override
        int[] point(int k) {
            int[] r = v.rectForPosition(new TextPosition(id, k));
            return new int[] {r[0], r[1] + r[3] / 2};
        }

        @Override
        boolean spacesPainted() {
            PdfMeasurer m = new PdfMeasurer();
            List<LayoutItem> items = new ArrayList<LayoutItem>();
            for (LayoutItem it : v.getLayout().getPage(0).getItems()) {
                if (it.kind == LayoutItem.TEXT && id.equals(it.paragraphId) && it.text.length() > 0) {
                    items.add(it);
                }
            }
            if (items.size() < 2) {
                return false;
            }
            float space = m.width(" ", items.get(0).style);
            for (LayoutItem a : items) {
                if (!a.text.endsWith(" ")) {
                    continue;
                }
                // the word read next stands to the left of this one in a right-to-left line
                LayoutItem next = null;
                for (LayoutItem b : items) {
                    if (b.start == a.start + a.text.length()) {
                        next = b;
                    }
                }
                if (next == null) {
                    continue;
                }
                float nextGlyphsEnd = next.x + m.width(LayoutPainter.rtrim(next.text), next.style);
                if (a.x - nextGlyphsEnd < space - 0.01f) {
                    return false;
                }
            }
            return true;
        }
    }

    private static final class BoxTarget extends Target {
        BoxTarget(DocumentView v, Form f) {
            super(v, f);
        }

        @Override
        void enter() {
            v.editShapeText("tb");
        }

        @Override
        String text() {
            Inline o = v.getModel().findParagraph("anchor").text.objectAt(0);
            return ((Picture) o).shape.text;
        }

        @Override
        int caret() {
            return "tb".equals(v.getEditedShapeId()) ? v.getShapeTextCaret() : -1;
        }

        @Override
        int[] selection() {
            return v.getShapeTextSelection();
        }

        @Override
        int[] point(int k) {
            int keep = v.getShapeTextCaret();
            v.setShapeTextCaret(k);
            float[] c = v.getShapeCaretLine();
            v.setShapeTextCaret(keep);
            return new int[] {v.getAbsoluteX() + Math.round(c[0]),
                v.getAbsoluteY() + Math.round((c[1] + c[3]) / 2)};
        }

        @Override
        boolean spacesPainted() {
            String t = text();
            for (int i = 0; i < t.length(); i++) {
                if (t.charAt(i) == ' ' && Math.abs(point(i)[0] - point(i + 1)[0]) < 2) {
                    return false;
                }
            }
            return true;
        }
    }

    private Target target(String container) {
        Paragraph body = DocumentLayoutTest.para("body", TEXT).withRtl(true);
        List<List<List<Block>>> cells = new ArrayList<List<List<Block>>>();
        List<List<Block>> row = new ArrayList<List<Block>>();
        row.add(new ArrayList<Block>(Arrays.<Block>asList(DocumentLayoutTest.para("cell", TEXT).withRtl(true))));
        row.add(new ArrayList<Block>(Arrays.<Block>asList(DocumentLayoutTest.para("other", "x"))));
        cells.add(row);
        Table table = new Table("t", cells, null, 0);
        Picture box = Picture.shape("tb", DrawingShape.textBox(TEXT), 300, 60)
                .withWrap(Picture.IN_FRONT, Picture.LEFT, 20, 400);
        Paragraph anchor = new Paragraph("anchor", RichText.of(box, TextStyle.DEFAULT)).withRtl(true);
        DocumentView v = new DocumentView(DocumentEditingTest.doc(body, table, anchor,
                DocumentLayoutTest.para("tail", "end")));
        v.setMeasurer(new PdfMeasurer());
        // large enough that a space is several pixels wide, so a tap lands on one side of it
        v.setZoom(6);
        // a mouse: a drag selects rather than pans, as on the desktop
        v.setDragEdits(true);
        Form f = new Form("t", new BorderLayout());
        f.add(BorderLayout.CENTER, v);
        f.show();
        f.setSize(new Dimension(1600, 1400));
        f.revalidate();
        v.requestFocus();
        if ("box".equals(container)) {
            return new BoxTarget(v, f);
        }
        return new ParagraphTarget(v, f, container);
    }

    private static String clipboard() {
        ClipboardContent c = Display.getInstance().getClipboardContent();
        if (c != null) {
            return c.getText(ClipboardContent.MIME_TEXT);
        }
        Object o = Display.getInstance().getPasteDataFromClipboard();
        return o instanceof String ? (String) o : null;
    }

    private static String word(int[] s, String text) {
        return s == null ? null : text.substring(s[0], s[1]);
    }

    // runs one feature in one container; true when it works
    private boolean check(Target t, String feature) {
        t.enter();
        int n = TEXT.length();
        if ("tap".equals(feature)) {
            t.tap(2);
            return t.caret() == 2 && t.selection() == null;
        }
        if ("doubleClick".equals(feature)) {
            // inside the second word
            t.tap(5);
            t.tap(5);
            return "\u05d3\u05d4\u05d5".equals(word(t.selection(), t.text()));
        }
        if ("tripleClick".equals(feature)) {
            t.tap(5);
            t.tap(5);
            t.tap(5);
            return TEXT.equals(word(t.selection(), t.text()));
        }
        if ("drag".equals(feature)) {
            int[] a = t.point(1);
            int[] b = t.point(6);
            t.f.pointerPressed(a[0], a[1]);
            t.f.pointerDragged(new int[] {(a[0] + b[0]) / 2}, new int[] {a[1]});
            t.f.pointerDragged(new int[] {b[0]}, new int[] {b[1]});
            t.f.pointerReleased(b[0], b[1]);
            int[] s = t.selection();
            return s != null && s[0] == 1 && s[1] == 6;
        }
        if ("copy".equals(feature)) {
            t.tap(5);
            t.tap(5);
            TextInputState st = t.v.getEditingState();
            boolean enabled = st.getSelectionEnd() > st.getSelectionStart();
            Display.getInstance().copyToClipboard(new ClipboardContent()
                    .setData(ClipboardContent.MIME_TEXT, "-"));
            t.v.onKeyCommand(com.codename1.ui.TextInputClient.KEY_COPY, 0);
            return enabled && "\u05d3\u05d4\u05d5".equals(clipboard()) && TEXT.equals(t.text());
        }
        if ("cut".equals(feature)) {
            t.tap(5);
            t.tap(5);
            t.v.cutSelection();
            return "\u05d3\u05d4\u05d5".equals(clipboard())
                    && "\u05d0\u05d1\u05d2  \u05d6\u05d7".equals(t.text());
        }
        if ("paste".equals(feature)) {
            Display.getInstance().copyToClipboard(new ClipboardContent()
                    .setData(ClipboardContent.MIME_TEXT, "Q"));
            t.tap(3);
            t.v.pasteClipboard();
            return (TEXT.substring(0, 3) + "Q" + TEXT.substring(3)).equals(t.text());
        }
        if ("type".equals(feature)) {
            t.tap(3);
            TextInputState st = t.v.getEditingState();
            t.v.replaceRange(st.getSelectionStart(), st.getSelectionEnd(), "Q");
            return (TEXT.substring(0, 3) + "Q" + TEXT.substring(3)).equals(t.text());
        }
        if ("delete".equals(feature)) {
            t.tap(3);
            t.v.deleteSurroundingText(1, 0);
            return (TEXT.substring(0, 2) + TEXT.substring(3)).equals(t.text());
        }
        if ("rtlRoundTrip".equals(feature)) {
            // offset 0 is drawn right of the end, and every caret place taps back to itself
            if (t.point(0)[0] <= t.point(n)[0]) {
                return false;
            }
            for (int k = 0; k <= n; k++) {
                t.tap(k);
                if (t.caret() != k) {
                    return false;
                }
            }
            return true;
        }
        if ("direction".equals(feature)) {
            t.tap(2);
            if (!t.v.isRightToLeftAtCaret()) {
                return false;
            }
            // a text box's paragraphs take a direction like any other, kept as w:bidi
            boolean changed = t.v.setParagraphDirection(false) && !t.v.isRightToLeftAtCaret();
            boolean back = t.v.setParagraphDirection(true) && t.v.isRightToLeftAtCaret();
            return changed && back;
        }
        if ("spaces".equals(feature)) {
            return t.spacesPainted();
        }
        throw new IllegalArgumentException(feature);
    }

    @FormTest
    void everyContainerSupportsEveryFeature() {
        List<String> failed = new ArrayList<String>();
        for (String c : CONTAINERS) {
            for (String feature : FEATURES) {
                boolean ok;
                try {
                    ok = check(target(c), feature);
                } catch (RuntimeException e) {
                    ok = false;
                }
                if (!ok) {
                    failed.add(c + "/" + feature);
                }
            }
        }
        assertTrue(failed.isEmpty(), failed.size() + " of " + CONTAINERS.length * FEATURES.length
                + " failed: " + failed);
    }

    @FormTest
    void directionRoundTripsThroughWord() throws Exception {
        Paragraph p = DocumentLayoutTest.para("p", TEXT).withRtl(true);
        Paragraph q = DocumentLayoutTest.para("q", "abc").withDirection(Paragraph.DIRECTION_LTR);
        java.io.ByteArrayOutputStream out = new java.io.ByteArrayOutputStream();
        DocumentEditingTest.doc(p, q).write(out, Document.Format.DOCX);
        Document back = Document.read(new java.io.ByteArrayInputStream(out.toByteArray()),
                Document.Format.DOCX);
        int rtl = 0;
        int ltr = 0;
        for (int i = 0; i < back.size(); i++) {
            Block b = back.get(i);
            if (b instanceof Paragraph) {
                int d = ((Paragraph) b).direction();
                rtl += d == Paragraph.DIRECTION_RTL ? 1 : 0;
                ltr += d == Paragraph.DIRECTION_LTR ? 1 : 0;
            }
        }
        assertEquals(1, rtl);
        assertEquals(1, ltr);
    }

    /// A text box's reading direction is kept as w:bidi inside its txbxContent, both ways, and
    /// a box set to a direction reads that way whatever its characters are.
    @FormTest
    void textBoxDirectionRoundTripsThroughWord() throws Exception {
        int[] dirs = {Paragraph.DIRECTION_RTL, Paragraph.DIRECTION_LTR};
        for (int d : dirs) {
            DrawingShape s = DrawingShape.textBox(d == Paragraph.DIRECTION_RTL ? "abc" : TEXT).withTextDirection(d);
            Picture box = Picture.shape("tb", s, 300, 60);
            Paragraph anchor = new Paragraph("anchor", RichText.of(box, TextStyle.DEFAULT));
            java.io.ByteArrayOutputStream out = new java.io.ByteArrayOutputStream();
            DocumentEditingTest.doc(anchor).write(out, Document.Format.DOCX);
            Document back = Document.read(new java.io.ByteArrayInputStream(out.toByteArray()),
                    Document.Format.DOCX);
            DrawingShape read = DocxSmartArtTest.shape(back);
            assertEquals(d, read.textDirection);
            assertEquals(d == Paragraph.DIRECTION_RTL, read.isRightToLeft(read.text));
        }
        assertEquals(Paragraph.DIRECTION_INHERIT, DrawingShape.textBox(TEXT).textDirection);
        assertTrue(DrawingShape.textBox(TEXT).isRightToLeft(TEXT), "unset follows the characters");
    }

    /// The measurer contract the layout relies on: a word with a space after it is wider than
    /// the word, and a lone space has width. Apple's native sizing broke it for right-to-left
    /// text (a Hebrew word plus a space measured as the word alone; see
    /// scripts/check-apple-string-width.sh), which no JVM port reproduces, so the screen
    /// measurer measures trailing spaces apart. This stub measures the way Apple's did.
    @FormTest
    void trailingSpacesCountEvenWhenThePlatformDropsThem() {
        DrawingShape.Widths apple = new DrawingShape.Widths() {
            @Override
            public float width(String t) {
                String s = t;
                if (LayoutPainter.startsRtl(s)) {
                    while (s.length() > 0 && s.charAt(s.length() - 1) == ' ') {
                        s = s.substring(0, s.length() - 1);
                    }
                }
                return s.length() * 5;
            }
        };
        String word = TEXT.substring(0, 3);
        assertEquals(apple.width(word), apple.width(word + " "), 0.01f, "the stub drops the space");
        assertTrue(ScreenMeasurer.withTrailingSpaces(word + " ", apple)
                > ScreenMeasurer.withTrailingSpaces(word, apple), "an RTL word's space counts");
        assertTrue(ScreenMeasurer.withTrailingSpaces(" ", apple) > 0, "a lone space has width");
        assertTrue(ScreenMeasurer.withTrailingSpaces("a ", apple) > ScreenMeasurer.withTrailingSpaces("a", apple));
        assertEquals(apple.width("ab cd"), ScreenMeasurer.withTrailingSpaces("ab cd", apple), 0.01f);
    }

    @FormTest
    void trailingSpaceIsNotFontsFixedFivePixels() {
        // Font.stringWidth answers 5 for a lone space at any size; measured at 4 pixels per
        // point, a Hebrew table cell's spaces came out a quarter wide and the words touched
        DrawingShape.Widths font = new DrawingShape.Widths() {
            @Override
            public float width(String s) {
                if (" ".equals(s)) {
                    return 5;
                }
                int end = s.length();
                while (end > 0 && s.charAt(end - 1) == ' ' && s.charAt(0) > 0x590) {
                    end--;
                }
                return end * 40;
            }
        };
        String word = TEXT.substring(0, 3);
        assertEquals(40f, ScreenMeasurer.withTrailingSpaces(word + " ", font) - font.width(word),
                0.01f, "a space at the measuring size, not five pixels");
    }
}
