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

import com.codenameone.office.ui.FindQuery;

import java.util.ArrayList;
import java.util.List;

/// The presentation editor's side of the shared find bar: the text of every slide's shapes,
/// tables and groups, a match being an element on a slide. Replacing is one undo step
/// however many slides it touches.
final class DeckFindTarget implements com.codenameone.office.ui.FindTarget {
    private final SlideView view;
    private final PresentationModel model;

    DeckFindTarget(SlideView view, PresentationModel model) {
        this.view = view;
        this.model = model;
    }

    @Override
    public String optionLabel() {
        return "Speaker notes";
    }

    @Override
    public List<Object> matches(FindQuery q, boolean option) {
        List<Object> out = new ArrayList<Object>();
        for (int si = 0; si < model.getSlideCount(); si++) {
            for (SlideElement e : model.getSlide(si).elements) {
                int n = q.count(e.plainText());
                for (int k = 0; k < n; k++) {
                    out.add(new Object[] {Integer.valueOf(si), e.id});
                }
            }
            if (option) {
                // a match in the notes is the slide's, with no element: id null
                int n = notesCount(model.getSlide(si).notes, q);
                for (int k = 0; k < n; k++) {
                    out.add(new Object[] {Integer.valueOf(si), null});
                }
            }
        }
        return out;
    }

    @Override
    public void highlight(List<Object> all) {
        highlighted = all == null ? new ArrayList<Object>() : new ArrayList<Object>(all);
        showHighlight();
    }

    private List<Object> highlighted = new ArrayList<Object>();

    // the slide view washes the matched elements of the slide it shows
    private void showHighlight() {
        int cur = view.getSlideIndex();
        List<String> ids = new ArrayList<String>();
        for (Object o : highlighted) {
            if (o instanceof Object[]) {
                Object[] m = (Object[]) o;
                if (m[1] instanceof String && m[0] instanceof Integer
                        && ((Integer) m[0]).intValue() == cur && !ids.contains(m[1])) {
                    ids.add((String) m[1]);
                }
            }
        }
        view.setFindMatches(ids.toArray(new String[ids.size()]));
    }

    private static int notesCount(List<Block> notes, FindQuery q) {
        int n = 0;
        if (notes == null) {
            return 0;
        }
        for (Block b : notes) {
            if (b instanceof Paragraph) {
                n += q.count(((Paragraph) b).text.plainText());
            }
        }
        return n;
    }

    @Override
    public int start(List<Object> all) {
        int cur = view.getSlideIndex();
        for (int k = 0; k < all.size(); k++) {
            if (((Integer) ((Object[]) all.get(k))[0]).intValue() >= cur) {
                return k;
            }
        }
        return 0;
    }

    @Override
    public void select(Object o) {
        Object[] m = (Object[]) o;
        if (view.getTextEditor() != null) {
            view.endTextEdit();
        }
        view.setSlideIndex(((Integer) m[0]).intValue());
        if (m[1] != null) {
            view.setSelection((String) m[1]);
        }
        showHighlight();
    }

    @Override
    public void replace(Object o, FindQuery q, String with, boolean option) {
        // an element is the unit a slide selects, so its matches are replaced together
        Object[] m = (Object[]) o;
        run(q, with, ((Integer) m[0]).intValue(), (String) m[1], m[1] == null);
    }

    @Override
    public int replaceAll(FindQuery q, String with, boolean option) {
        return run(q, with, -1, null, option);
    }

    // notes: replace in the speaker notes too; with onlyId null and a slide given, the notes alone
    private int run(FindQuery q, String with, int onlySlide, String onlyId, boolean notes) {
        if (view.getTextEditor() != null) {
            view.endTextEdit();
        }
        int[] count = new int[1];
        model.beginGroup();
        try {
            for (int si = 0; si < model.getSlideCount(); si++) {
                if (onlySlide >= 0 && si != onlySlide) {
                    continue;
                }
                Slide s = model.getSlide(si);
                List<SlideElement> in = s.elements;
                List<SlideElement> els = in;
                boolean notesOnly = onlySlide >= 0 && onlyId == null && notes;
                if (notesOnly) {
                    els = in;
                } else if (onlyId == null) {
                    els = elements(in, q, with, count);
                } else {
                    for (int i = 0; i < in.size(); i++) {
                        if (in.get(i).id.equals(onlyId)) {
                            els = new ArrayList<SlideElement>(in);
                            els.set(i, element(in.get(i), q, with, count));
                        }
                    }
                }
                Slide ns = els != s.elements ? s.withElements(els) : s; // NOPMD CompareObjectsWithEquals - identity means unchanged
                if (notes && s.notes != null) {
                    List<Block> nb = blocks(s.notes, q, with, count);
                    if (nb != s.notes) { // NOPMD CompareObjectsWithEquals - identity means unchanged
                        ns = ns.withNotes(nb);
                    }
                }
                if (ns != s) { // NOPMD CompareObjectsWithEquals - identity means unchanged
                    model.setSlide(si, ns);
                }
            }
        } finally {
            model.endGroup();
        }
        return count[0];
    }

    private static List<SlideElement> elements(List<SlideElement> in, FindQuery q, String with, int[] count) {
        List<SlideElement> out = null;
        for (int i = 0; i < in.size(); i++) {
            SlideElement e = in.get(i);
            SlideElement r = element(e, q, with, count);
            if (r != e && out == null) { // NOPMD CompareObjectsWithEquals - identity means unchanged
                out = new ArrayList<SlideElement>(in.subList(0, i));
            }
            if (out != null) {
                out.add(r);
            }
        }
        return out == null ? in : out;
    }

    private static SlideElement element(SlideElement e, FindQuery q, String with, int[] count) {
        if (e instanceof ShapeElement) {
            ShapeElement s = (ShapeElement) e;
            if (s.text == null) {
                return e;
            }
            List<Block> b = blocks(s.text.blocks, q, with, count);
            return b == s.text.blocks ? e : s.withText(s.text.withBlocks(b)); // NOPMD CompareObjectsWithEquals - identity
        }
        if (e instanceof TableElement) {
            TableElement t = (TableElement) e;
            Table nt = table(t.table, q, with, count);
            return nt == t.table ? e : t.withTable(nt); // NOPMD CompareObjectsWithEquals - identity means unchanged
        }
        if (e instanceof GroupElement) {
            GroupElement g = (GroupElement) e;
            List<SlideElement> c = elements(g.children, q, with, count);
            return c == g.children ? e : g.withChildren(c); // NOPMD CompareObjectsWithEquals - identity means unchanged
        }
        return e;
    }

    private static Table table(Table t, FindQuery q, String with, int[] count) {
        Table out = t;
        for (int r = 0; r < t.rows(); r++) {
            for (int c = 0; c < t.columns(); c++) {
                List<Block> cell = t.cell(r, c);
                if (cell == null) {
                    continue;
                }
                List<Block> nb = blocks(cell, q, with, count);
                if (nb != cell) { // NOPMD CompareObjectsWithEquals - identity means unchanged
                    out = out.withCell(r, c, nb);
                }
            }
        }
        return out;
    }

    static List<Block> blocks(List<Block> in, FindQuery q, String with, int[] count) {
        List<Block> out = null;
        for (int i = 0; i < in.size(); i++) {
            Block b = in.get(i);
            Block r = b;
            if (b instanceof Paragraph) {
                Paragraph p = (Paragraph) b;
                RichText t = text(p.text, q, with, count);
                r = t == p.text ? b : p.withText(t); // NOPMD CompareObjectsWithEquals - identity means unchanged
            } else if (b instanceof Table) {
                r = table((Table) b, q, with, count);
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
    private static RichText text(RichText t, FindQuery q, String with, int[] count) {
        String plain = t.plainText();
        int[] m = q.next(plain, 0);
        if (m == null) {
            return t;
        }
        RichText out = t;
        int shift = 0;
        while (m != null) {
            int s = m[0] + shift;
            RichText rep = RichText.of(with, out.styleAt(s));
            out = out.delete(s, m[1] + shift);
            if (with.length() > 0) {
                out = out.insert(s, rep);
            }
            shift += with.length() - (m[1] - m[0]);
            count[0]++;
            m = q.next(plain, m[1]);
        }
        return out;
    }
}
