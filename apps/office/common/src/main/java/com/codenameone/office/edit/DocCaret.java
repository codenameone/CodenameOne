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

import com.codename1.ui.FontImage;
import com.codename1.wordprocessing.DocumentModel;
import com.codename1.wordprocessing.DocumentView;
import com.codename1.wordprocessing.Paragraph;
import com.codename1.wordprocessing.TextPosition;
import com.codenameone.office.commands.CommandSet;
import com.codenameone.office.commands.OfficeCommand;
import java.util.List;

/// The keyboard's verbs as commands -- moving by word, paragraph and document, deleting by
/// word, selecting a word, sentence or paragraph -- so the command search, macros and an agent
/// can do what a person does with the keys. None of them has a tool; they are found by name.
final class DocCaret {
    private final DocumentView view;

    DocCaret(DocumentView view) {
        this.view = view;
    }

    void register(CommandSet set) {
        add(set, "caret.wordLeft", "Previous word", FontImage.MATERIAL_WEST, () -> view.setCaret(word(false)));
        add(set, "caret.wordRight", "Next word", FontImage.MATERIAL_EAST, () -> view.setCaret(word(true)));
        add(set, "caret.paraUp", "Start of paragraph", FontImage.MATERIAL_NORTH, () -> view.setCaret(para(false)));
        add(set, "caret.paraDown", "Next paragraph", FontImage.MATERIAL_SOUTH, () -> view.setCaret(para(true)));
        add(set, "caret.docStart", "Start of document", FontImage.MATERIAL_VERTICAL_ALIGN_TOP, () -> {
            List<Paragraph> all = all();
            view.setCaret(new TextPosition(all.get(0).id, 0));
        });
        add(set, "caret.docEnd", "End of document", FontImage.MATERIAL_VERTICAL_ALIGN_BOTTOM, () -> {
            List<Paragraph> all = all();
            Paragraph p = all.get(all.size() - 1);
            view.setCaret(new TextPosition(p.id, p.text.length()));
        });
        set.add(new OfficeCommand("text.insert", "Home", "Text", "Type text", FontImage.MATERIAL_KEYBOARD,
                a -> {
                    String v = com.codenameone.office.commands.Ask.value("Type text", "The text to insert", "");
                    if (v != null && v.length() > 0) {
                        view.typeText(v);
                    }
                }).hide().arg("the text", v -> {
                    view.typeText(v);
                    return null;
                }));
        set.add(new OfficeCommand("insert.photoText", "Insert", "Camera", "Text from photo",
                FontImage.MATERIAL_PHOTO_CAMERA, a -> com.codenameone.office.capture.CameraInput.capture(
                        "Text from photo", words -> {
                            List<String> paras = com.codenameone.office.capture.PageLayout.paragraphs(words);
                            if (paras.isEmpty()) {
                                com.codenameone.office.commands.Ask.tell("Text from photo",
                                        "No text could be read from the photo.");
                                return;
                            }
                            StringBuilder b = new StringBuilder();
                            for (String p : paras) {
                                b.append(p).append('\n');
                            }
                            view.typeText(b.toString());
                        })).keywords("camera scan picture ocr"));
        add(set, "text.newParagraph", "New paragraph", FontImage.MATERIAL_KEYBOARD_RETURN, () -> view.typeText("\n"));
        add(set, "text.tab", "Tab", FontImage.MATERIAL_KEYBOARD_TAB, () -> view.typeText("\t"));
        add(set, "text.backspace", "Delete back", FontImage.MATERIAL_BACKSPACE, view::deleteBackward);
        add(set, "text.delete", "Delete forward", FontImage.MATERIAL_BACKSPACE, view::deleteForward);
        add(set, "text.deleteWordBack", "Delete previous word", FontImage.MATERIAL_BACKSPACE,
                () -> deleteTo(word(false)));
        add(set, "text.deleteWordForward", "Delete next word", FontImage.MATERIAL_BACKSPACE,
                () -> deleteTo(word(true)));
        add(set, "para.moveUp", "Move paragraph up", FontImage.MATERIAL_ARROW_UPWARD, () -> moveParagraph(false));
        add(set, "para.moveDown", "Move paragraph down", FontImage.MATERIAL_ARROW_DOWNWARD,
                () -> moveParagraph(true));
        add(set, "select.word", "Select word", FontImage.MATERIAL_SELECT_ALL, () -> selectAround(WORD));
        add(set, "select.column", "Column selection", FontImage.MATERIAL_VIEW_COLUMN, this::selectColumn);
        add(set, "select.sentence", "Select sentence", FontImage.MATERIAL_SELECT_ALL, () -> selectAround(SENTENCE));
        add(set, "select.paragraph", "Select paragraph", FontImage.MATERIAL_SELECT_ALL, () -> {
            Paragraph p = caretParagraph();
            view.setSelection(new TextPosition(p.id, 0), new TextPosition(p.id, p.text.length()));
        });
    }

    // swaps the caret's paragraph with its neighbour, the way Alt+Shift+Up and Down do; a
    // paragraph inside a table cell stays where it is
    private void moveParagraph(boolean down) {
        DocumentModel m = view.getModel();
        TextPosition at = caret();
        for (int i = 0; i < m.size(); i++) {
            if (m.getBlock(i) instanceof Paragraph && ((Paragraph) m.getBlock(i)).id.equals(at.paragraphId)) {
                int to = down ? i + 1 : i - 1;
                if (to < 0 || to >= m.size()) {
                    return;
                }
                com.codename1.wordprocessing.Block b = m.getBlock(i);
                m.beginGroup();
                try {
                    m.removeBlock(i);
                    m.insertBlock(to, b);
                } finally {
                    m.endGroup();
                }
                view.setCaret(at);
                return;
            }
        }
    }

    private static void add(CommandSet set, String id, String label, char icon, final Runnable r) {
        set.add(new OfficeCommand(id, "Home", "Text", label, icon, a -> r.run()).hide());
    }

    private List<Paragraph> all() {
        return DocWalk.paragraphs(view.getModel().getDocument());
    }

    private TextPosition caret() {
        TextPosition[] sel = view.getSelection();
        if (sel != null) {
            return sel[0];
        }
        TextPosition c = view.getCaret();
        if (c != null) {
            return c;
        }
        return new TextPosition(all().get(0).id, 0);
    }

    private Paragraph caretParagraph() {
        String id = caret().paragraphId;
        for (Paragraph p : all()) {
            if (p.id.equals(id)) {
                return p;
            }
        }
        return all().get(0);
    }

    private static boolean isWord(char c) {
        return Character.isLetterOrDigit(c) || c == '_' || c == '\'';
    }

    // the next word start (forward) or the start of this or the previous word (back),
    // crossing into the neighbouring paragraph at an edge, as the word keys do
    TextPosition word(boolean forward) {
        List<Paragraph> all = all();
        TextPosition at = caret();
        int index = 0;
        for (int i = 0; i < all.size(); i++) {
            if (all.get(i).id.equals(at.paragraphId)) {
                index = i;
            }
        }
        String t = all.get(index).text.plainText();
        int o = Math.min(at.offset, t.length());
        if (forward) {
            if (o >= t.length()) {
                return index + 1 < all.size() ? new TextPosition(all.get(index + 1).id, 0) : at;
            }
            while (o < t.length() && isWord(t.charAt(o))) {
                o++;
            }
            while (o < t.length() && !isWord(t.charAt(o))) {
                o++;
            }
            return new TextPosition(at.paragraphId, o);
        }
        if (o == 0) {
            if (index == 0) {
                return at;
            }
            Paragraph p = all.get(index - 1);
            return new TextPosition(p.id, p.text.length());
        }
        while (o > 0 && !isWord(t.charAt(o - 1))) {
            o--;
        }
        while (o > 0 && isWord(t.charAt(o - 1))) {
            o--;
        }
        return new TextPosition(at.paragraphId, o);
    }

    // the start of this paragraph, or of the previous one when already there (back); the
    // start of the next one (forward)
    TextPosition para(boolean forward) {
        List<Paragraph> all = all();
        TextPosition at = caret();
        for (int i = 0; i < all.size(); i++) {
            if (all.get(i).id.equals(at.paragraphId)) {
                if (forward) {
                    Paragraph p = i + 1 < all.size() ? all.get(i + 1) : all.get(i);
                    return new TextPosition(p.id, i + 1 < all.size() ? 0 : p.text.length());
                }
                if (at.offset > 0 || i == 0) {
                    return new TextPosition(at.paragraphId, 0);
                }
                return new TextPosition(all.get(i - 1).id, 0);
            }
        }
        return at;
    }

    private void deleteTo(TextPosition other) {
        TextPosition at = caret();
        if (other.paragraphId.equals(at.paragraphId) && other.offset == at.offset) {
            return;
        }
        DocumentModel m = view.getModel();
        boolean back = other.paragraphId.equals(at.paragraphId) ? other.offset < at.offset : before(other, at);
        TextPosition c = back ? m.delete(other, at) : m.delete(at, other);
        view.setCaret(c);
    }

    private boolean before(TextPosition a, TextPosition b) {
        for (Paragraph p : all()) {
            if (p.id.equals(a.paragraphId)) {
                return true;
            }
            if (p.id.equals(b.paragraphId)) {
                return false;
            }
        }
        return false;
    }

    private static final int WORD = 0;
    private static final int SENTENCE = 1;

    /// Turns the selection into a block: the rectangle whose corners are the selection's
    /// two ends, so copying yields the same columns of every line between them. Alt-drag
    /// makes the same selection with the mouse.
    void selectColumn() {
        TextPosition[] sel = view.getSelection();
        if (sel == null) {
            return;
        }
        int[] a = view.rectForPosition(sel[0]);
        int[] b = view.rectForPosition(sel[1]);
        if (a == null || b == null) {
            return;
        }
        int ox = view.getAbsoluteX();
        int oy = view.getAbsoluteY();
        view.setBlockSelection(a[0] - ox, a[1] - oy + a[3] / 2, b[0] - ox, b[1] - oy + b[3] / 2);
    }

    private void selectAround(int unit) {
        Paragraph p = caretParagraph();
        String t = p.text.plainText();
        int o = Math.min(caret().offset, t.length());
        int a = o;
        int b = o;
        if (unit == WORD) {
            while (a > 0 && isWord(t.charAt(a - 1))) {
                a--;
            }
            while (b < t.length() && isWord(t.charAt(b))) {
                b++;
            }
        } else {
            while (a > 0 && !endsSentence(t.charAt(a - 1))) {
                a--;
            }
            while (a < o && t.charAt(a) == ' ') {
                a++;
            }
            while (b < t.length() && !endsSentence(t.charAt(b))) {
                b++;
            }
            b = Math.min(t.length(), b + 1);
        }
        view.setSelection(new TextPosition(p.id, a), new TextPosition(p.id, b));
    }

    private static boolean endsSentence(char c) {
        return c == '.' || c == '!' || c == '?';
    }
}
