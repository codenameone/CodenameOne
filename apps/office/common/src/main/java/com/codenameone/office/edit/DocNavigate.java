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
import com.codename1.wordprocessing.DocumentLayout;
import com.codename1.wordprocessing.DocumentModel;
import com.codename1.wordprocessing.DocumentView;
import com.codename1.wordprocessing.Paragraph;
import com.codename1.wordprocessing.TextPosition;
import com.codenameone.office.commands.CommandSet;
import com.codenameone.office.commands.OfficeCommand;
import java.util.ArrayList;
import java.util.List;

/// The keys that move by line and page, extend a selection in steps, break a line inside a
/// paragraph, convert a code point, and return to earlier edits.
final class DocNavigate {
    private static final int HISTORY = 4;
    private final DocumentView view;
    private final List<TextPosition> edits = new ArrayList<TextPosition>();
    private int back;
    private int extendLevel;
    private TextPosition[] extended;

    DocNavigate(DocumentView view) {
        this.view = view;
        view.getModel().addDocumentListener((m, before, after) -> remember());
    }

    void register(CommandSet set) {
        add(set, "caret.home", "Start of line", FontImage.MATERIAL_FIRST_PAGE, () -> lineEdge(false));
        add(set, "caret.end", "End of line", FontImage.MATERIAL_LAST_PAGE, () -> lineEdge(true));
        add(set, "caret.pageUp", "Page up", FontImage.MATERIAL_KEYBOARD_ARROW_UP, () -> page(false));
        add(set, "caret.pageDown", "Page down", FontImage.MATERIAL_KEYBOARD_ARROW_DOWN, () -> page(true));
        add(set, "select.extend", "Extend selection", FontImage.MATERIAL_SELECT_ALL, this::extend);
        add(set, "text.lineBreak", "Line break", FontImage.MATERIAL_WRAP_TEXT, this::lineBreak);
        add(set, "text.toggleUnicode", "Toggle character code", FontImage.MATERIAL_CODE, this::toggleUnicode);
        add(set, "edit.goBack", "Go back to previous edit", FontImage.MATERIAL_UNDO, this::goBack);
        set.add(new OfficeCommand("view.gridlines", "View", "Show", "Gridlines", FontImage.MATERIAL_GRID_ON,
                a -> view.setShowGridlines(!view.isShowGridlines())).on(view::isShowGridlines));
    }

    private static void add(CommandSet set, String id, String label, char icon, final Runnable r) {
        set.add(new OfficeCommand(id, "Home", "Text", label, icon, a -> r.run()).hide());
    }

    // records where the caret stood when the document changed, newest first, the way Shift+F5
    // cycles through the last few edit locations
    private void remember() {
        TextPosition c = view.getCaret();
        if (c == null) {
            return;
        }
        if (!edits.isEmpty() && edits.get(0).paragraphId.equals(c.paragraphId)) {
            edits.set(0, c);
        } else {
            edits.add(0, c);
            if (edits.size() > HISTORY) {
                edits.remove(edits.size() - 1);
            }
        }
        back = 0;
    }

    private void goBack() {
        DocumentModel m = view.getModel();
        for (int tries = 0; tries < edits.size(); tries++) { // NOPMD ForLoopCanBeForeach - cycles from the cursor, not from the start
            TextPosition t = edits.get(back % edits.size());
            back++;
            Paragraph p = m.findParagraph(t.paragraphId);
            if (p != null && !t.equals(view.getCaret())) {
                view.setCaret(new TextPosition(p.id, Math.min(t.offset, p.text.length())));
                return;
            }
        }
    }

    private TextPosition caret() {
        TextPosition c = view.getCaret();
        if (c != null) {
            return c;
        }
        Paragraph p = DocWalk.paragraphs(view.getModel().getDocument()).get(0);
        return new TextPosition(p.id, 0);
    }

    private void lineEdge(boolean end) {
        TextPosition at = caret();
        Paragraph p = view.getModel().findParagraph(at.paragraphId);
        DocumentLayout l = view.getLayout();
        float[] r = l == null ? null : l.caretRect(at);
        TextPosition to = null;
        if (r != null) {
            int page = (int) r[0];
            float y = r[2] + r[3] / 2;
            to = l.positionAt(page, end ? l.getPage(page).getWidth() : 0, y);
        }
        if (to == null || !to.paragraphId.equals(at.paragraphId)) {
            to = new TextPosition(at.paragraphId, end && p != null ? p.text.length() : 0);
        }
        view.setCaret(to);
    }

    // moves the caret to the same place a page up or down, or to the document's edge from
    // the first or last page
    private void page(boolean down) {
        TextPosition at = caret();
        DocumentLayout l = view.getLayout();
        float[] r = l == null ? null : l.caretRect(at);
        TextPosition to = null;
        if (r != null) {
            int target = (int) r[0] + (down ? 1 : -1);
            if (target >= 0 && target < l.getPageCount()) {
                to = l.positionAt(target, r[1], r[2] + r[3] / 2);
            }
        }
        if (to == null) {
            List<Paragraph> all = DocWalk.paragraphs(view.getModel().getDocument());
            Paragraph p = down ? all.get(all.size() - 1) : all.get(0);
            to = new TextPosition(p.id, down ? p.text.length() : 0);
        }
        view.setCaret(to);
    }

    // F8: each use grows the selection one step, word, sentence, paragraph, document
    private void extend() {
        TextPosition[] sel = view.getSelection();
        if (extended == null || sel == null || !sel[0].equals(extended[0]) || !sel[1].equals(extended[1])) {
            extendLevel = 0;
        }
        TextPosition at = caret();
        Paragraph p = view.getModel().findParagraph(at.paragraphId);
        String t = p == null ? "" : p.text.plainText();
        int o = Math.min(at.offset, t.length());
        extendLevel++;
        if (extendLevel > 3 || p == null) {
            List<Paragraph> all = DocWalk.paragraphs(view.getModel().getDocument());
            Paragraph last = all.get(all.size() - 1);
            view.setSelection(new TextPosition(all.get(0).id, 0), new TextPosition(last.id, last.text.length()));
            extended = view.getSelection();
            return;
        }
        int from = o;
        int to = o;
        if (sel != null && sel[0].paragraphId.equals(p.id) && sel[1].paragraphId.equals(p.id)) {
            from = Math.min(sel[0].offset, sel[1].offset);
            to = Math.max(sel[0].offset, sel[1].offset);
        }
        if (extendLevel == 1) {
            while (from > 0 && Character.isLetterOrDigit(t.charAt(from - 1))) {
                from--;
            }
            while (to < t.length() && Character.isLetterOrDigit(t.charAt(to))) {
                to++;
            }
        } else if (extendLevel == 2) {
            while (from > 0 && !isStop(t.charAt(from - 1))) {
                from--;
            }
            while (from < to && t.charAt(from) == ' ') {
                from++;
            }
            while (to < t.length() && !isStop(t.charAt(to))) {
                to++;
            }
            if (to < t.length()) {
                to++;
            }
        } else {
            from = 0;
            to = t.length();
        }
        view.setSelection(new TextPosition(p.id, from), new TextPosition(p.id, to));
        extended = view.getSelection();
    }

    private static boolean isStop(char c) {
        return c == '.' || c == '!' || c == '?';
    }

    // Shift+Enter: a soft break that starts a new line inside the same paragraph
    private void lineBreak() {
        if (view.getSelection() != null) {
            view.deleteBackward();
        }
        TextPosition at = view.getModel().insertText(caret(), "\n", null);
        view.setCaret(at);
    }

    // Alt+X: the hexadecimal code before the caret becomes its character, or the character
    // before the caret becomes its code
    private void toggleUnicode() {
        TextPosition at = caret();
        DocumentModel m = view.getModel();
        Paragraph p = m.findParagraph(at.paragraphId);
        if (p == null) {
            return;
        }
        String t = p.text.plainText();
        int o = Math.min(at.offset, t.length());
        int start = o;
        while (start > 0 && o - start < 6 && hex(t.charAt(start - 1)) >= 0) {
            start--;
        }
        int value = 0;
        for (int i = start; i < o; i++) {
            value = value * 16 + hex(t.charAt(i));
        }
        if (start < o && value >= 0x20 && value <= 0x10ffff && (value < 0xd800 || value > 0xdfff)) {
            int from = start;
            if (from >= 2 && t.charAt(from - 1) == '+' && (t.charAt(from - 2) == 'U' || t.charAt(from - 2) == 'u')) {
                from -= 2;
            }
            TextPosition s = m.delete(new TextPosition(p.id, from), new TextPosition(p.id, o));
            view.setCaret(m.insertText(s, chars(value), null));
            return;
        }
        if (o == 0) {
            return;
        }
        int from = o - 1;
        int cp = t.charAt(from);
        if (from > 0 && cp >= 0xdc00 && cp <= 0xdfff && t.charAt(from - 1) >= 0xd800 && t.charAt(from - 1) <= 0xdbff) {
            from--;
            cp = 0x10000 + ((t.charAt(from) - 0xd800) << 10) + (cp - 0xdc00);
        }
        TextPosition s = m.delete(new TextPosition(p.id, from), new TextPosition(p.id, o));
        view.setCaret(m.insertText(s, hexText(cp), null));
    }

    static int hex(char c) {
        if (c >= '0' && c <= '9') {
            return c - '0';
        }
        if (c >= 'a' && c <= 'f') {
            return c - 'a' + 10;
        }
        if (c >= 'A' && c <= 'F') {
            return c - 'A' + 10;
        }
        return -1;
    }

    static String chars(int cp) {
        StringBuilder b = new StringBuilder();
        if (cp >= 0x10000) {
            int v = cp - 0x10000;
            b.append((char) (0xd800 + (v >> 10))).append((char) (0xdc00 + (v & 0x3ff)));
        } else {
            b.append((char) cp);
        }
        return b.toString();
    }

    static String hexText(int cp) {
        String digits = "0123456789ABCDEF";
        StringBuilder b = new StringBuilder();
        int v = cp;
        do {
            b.insert(0, digits.charAt(v & 0xf));
            v >>>= 4;
        } while (v != 0);
        while (b.length() < 4) {
            b.insert(0, '0');
        }
        return b.toString();
    }
}
