/*
 * Copyright (c) 2012, Codename One and/or its affiliates. All rights reserved.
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

import com.codename1.presentation.GroupElement;
import com.codename1.presentation.PresentationModel;
import com.codename1.presentation.ShapeElement;
import com.codename1.presentation.Slide;
import com.codename1.presentation.SlideElement;
import com.codename1.presentation.SlideView;
import com.codename1.presentation.TableElement;
import com.codename1.wordprocessing.Block;
import com.codename1.wordprocessing.Paragraph;
import com.codename1.wordprocessing.RichText;
import com.codename1.wordprocessing.Table;

import java.util.ArrayList;
import java.util.List;

/// Find and replace over the text of every slide: shapes, tables and groups. A hit selects
/// its element on its slide; replacing is one undo step however many slides it touches.
/// Matching ignores ASCII case, as the document and sheet editors' find does.
final class DeckFind {
    private final SlideView view;
    private final PresentationModel model;
    private String findText = "";

    DeckFind(SlideView view, PresentationModel model) {
        this.view = view;
        this.model = model;
    }

    String last() {
        return findText;
    }

    /// Selects the next element after the selection, across slides and wrapping, whose text
    /// holds `what`.
    boolean find(String what) {
        if (what == null || what.length() == 0) {
            return false;
        }
        findText = what;
        int slides = model.getSlideCount();
        int start = Math.max(0, view.getSlideIndex());
        Slide cur = start < slides ? model.getSlide(start) : null;
        String sel = view.getSelection();
        int after = cur == null || sel == null ? -1 : cur.indexOf(sel);
        if (slides == 0) {
            return false;
        }
        for (int n = 0; n <= slides; n++) {
            int si = (start + n) % slides;
            Slide s = model.getSlide(si);
            int from = n == 0 ? after + 1 : 0;
            int to = n == slides ? Math.min(after + 1, s.elements.size()) : s.elements.size();
            for (int i = from; i < to; i++) {
                SlideElement e = s.elements.get(i);
                if (indexOf(e.plainText(), what, 0) >= 0) {
                    if (view.getTextEditor() != null) {
                        view.endTextEdit();
                    }
                    view.setSlideIndex(si);
                    view.setSelection(e.id);
                    return true;
                }
            }
        }
        return false;
    }

    /// Replaces every occurrence on every slide as one undo step and answers how many.
    int replaceAll(String what, String with) {
        if (what == null || what.length() == 0) {
            return 0;
        }
        findText = what;
        if (view.getTextEditor() != null) {
            view.endTextEdit();
        }
        int[] count = new int[1];
        model.beginGroup();
        try {
            for (int si = 0; si < model.getSlideCount(); si++) {
                Slide s = model.getSlide(si);
                List<SlideElement> els = elements(s.elements, what, with, count);
                if (els != s.elements) { // NOPMD CompareObjectsWithEquals - identity means unchanged
                    model.setSlide(si, s.withElements(els));
                }
            }
        } finally {
            model.endGroup();
        }
        return count[0];
    }

    private static List<SlideElement> elements(List<SlideElement> in, String what, String with, int[] count) {
        List<SlideElement> out = null;
        for (int i = 0; i < in.size(); i++) {
            SlideElement e = in.get(i);
            SlideElement r = element(e, what, with, count);
            if (r != e && out == null) { // NOPMD CompareObjectsWithEquals - identity means unchanged
                out = new ArrayList<SlideElement>(in.subList(0, i));
            }
            if (out != null) {
                out.add(r);
            }
        }
        return out == null ? in : out;
    }

    private static SlideElement element(SlideElement e, String what, String with, int[] count) {
        if (e instanceof ShapeElement) {
            ShapeElement s = (ShapeElement) e;
            if (s.text == null) {
                return e;
            }
            List<Block> b = blocks(s.text.blocks, what, with, count);
            return b == s.text.blocks ? e : s.withText(s.text.withBlocks(b)); // NOPMD CompareObjectsWithEquals - identity
        }
        if (e instanceof TableElement) {
            TableElement t = (TableElement) e;
            Table nt = table(t.table, what, with, count);
            return nt == t.table ? e : t.withTable(nt); // NOPMD CompareObjectsWithEquals - identity means unchanged
        }
        if (e instanceof GroupElement) {
            GroupElement g = (GroupElement) e;
            List<SlideElement> c = elements(g.children, what, with, count);
            return c == g.children ? e : g.withChildren(c); // NOPMD CompareObjectsWithEquals - identity means unchanged
        }
        return e;
    }

    private static Table table(Table t, String what, String with, int[] count) {
        Table out = t;
        for (int r = 0; r < t.rows(); r++) {
            for (int c = 0; c < t.columns(); c++) {
                List<Block> cell = t.cell(r, c);
                if (cell == null) {
                    continue;
                }
                List<Block> nb = blocks(cell, what, with, count);
                if (nb != cell) { // NOPMD CompareObjectsWithEquals - identity means unchanged
                    out = out.withCell(r, c, nb);
                }
            }
        }
        return out;
    }

    static List<Block> blocks(List<Block> in, String what, String with, int[] count) {
        List<Block> out = null;
        for (int i = 0; i < in.size(); i++) {
            Block b = in.get(i);
            Block r = b;
            if (b instanceof Paragraph) {
                Paragraph p = (Paragraph) b;
                RichText t = text(p.text, what, with, count);
                r = t == p.text ? b : p.withText(t); // NOPMD CompareObjectsWithEquals - identity means unchanged
            } else if (b instanceof Table) {
                r = table((Table) b, what, with, count);
            }
            if (r != b && out == null) { // NOPMD CompareObjectsWithEquals - identity means unchanged
                out = new ArrayList<Block>(in.subList(0, i));
            }
            if (out != null) {
                out.add(r);
            }
        }
        return out == null ? in : out;
    }

    // each match takes the style of its first character
    private static RichText text(RichText t, String what, String with, int[] count) {
        String plain = t.plainText();
        int at = indexOf(plain, what, 0);
        if (at < 0) {
            return t;
        }
        RichText out = t;
        int shift = 0;
        while (at >= 0) {
            int s = at + shift;
            RichText rep = RichText.of(with, out.styleAt(s));
            out = out.delete(s, s + what.length());
            if (with.length() > 0) {
                out = out.insert(s, rep);
            }
            shift += with.length() - what.length();
            count[0]++;
            at = indexOf(plain, what, at + what.length());
        }
        return out;
    }

    static int indexOf(String text, String what, int from) {
        if (text == null) {
            return -1;
        }
        int last = text.length() - what.length();
        for (int i = Math.max(0, from); i <= last; i++) {
            if (text.regionMatches(true, i, what, 0, what.length())) {
                return i;
            }
        }
        return -1;
    }
}
