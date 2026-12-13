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

import com.codename1.wordprocessing.DocumentModel;
import com.codename1.wordprocessing.DocumentView;
import com.codename1.wordprocessing.Paragraph;
import com.codename1.wordprocessing.RichText;
import com.codename1.wordprocessing.TextPosition;
import com.codename1.wordprocessing.TextStyle;
import com.codenameone.office.ui.FindQuery;
import com.codenameone.office.ui.FindTarget;

import java.util.ArrayList;
import java.util.List;

/// The word processor's side of the shared find bar: every paragraph's text, a match being
/// its paragraph and offsets.
final class DocFind implements FindTarget {
    private final DocumentView view;

    DocFind(DocumentView view) {
        this.view = view;
    }

    @Override
    public String optionLabel() {
        return null;
    }

    @Override
    public List<Object> matches(FindQuery q, boolean option) {
        List<Object> out = new ArrayList<Object>();
        for (Paragraph p : DocWalk.paragraphs(view.getModel().getDocument())) {
            String t = p.text.plainText();
            int[] m = q.next(t, 0);
            while (m != null) {
                out.add(new Object[] {p.id, m});
                m = q.next(t, m[1]);
            }
        }
        return out;
    }

    @Override
    public void highlight(List<Object> all) {
        // every match washed in the view, the current one selected over it
        List<TextPosition> out = new ArrayList<TextPosition>();
        if (all != null) {
            for (Object o : all) {
                if (o instanceof Object[]) {
                    Object[] m = (Object[]) o;
                    if (m.length == 2 && m[0] instanceof String && m[1] instanceof int[]) {
                        int[] r = (int[]) m[1];
                        out.add(new TextPosition((String) m[0], r[0]));
                        out.add(new TextPosition((String) m[0], r[1]));
                    }
                }
            }
        }
        view.setFindMatches(out.toArray(new TextPosition[out.size()]));
    }

    @Override
    public int start(List<Object> all) {
        TextPosition c = view.getCaret();
        if (c == null) {
            return 0;
        }
        List<Paragraph> ps = DocWalk.paragraphs(view.getModel().getDocument());
        int caretPara = 0;
        for (int i = 0; i < ps.size(); i++) {
            if (ps.get(i).id.equals(c.paragraphId)) {
                caretPara = i;
                break;
            }
        }
        for (int k = 0; k < all.size(); k++) {
            Object[] m = (Object[]) all.get(k);
            int pi = 0;
            for (int i = 0; i < ps.size(); i++) {
                if (ps.get(i).id.equals(m[0])) {
                    pi = i;
                    break;
                }
            }
            if (pi > caretPara || pi == caretPara && ((int[]) m[1])[0] >= c.offset) {
                return k;
            }
        }
        return 0;
    }

    @Override
    public void select(Object o) {
        Object[] m = (Object[]) o;
        String id = (String) m[0];
        int[] r = (int[]) m[1];
        view.setSelection(new TextPosition(id, r[0]), new TextPosition(id, r[1]));
        view.revealCaret();
    }

    @Override
    public void replace(Object o, FindQuery q, String with, boolean option) {
        Object[] m = (Object[]) o;
        DocumentModel model = view.getModel();
        for (Paragraph p : DocWalk.paragraphs(model.getDocument())) {
            if (p.id.equals(m[0])) {
                int[] r = (int[]) m[1];
                model.beginGroup();
                try {
                    model.replaceParagraph(p.withText(swap(p.text, r[0], r[1], with)));
                } finally {
                    model.endGroup();
                }
                return;
            }
        }
    }

    @Override
    public int replaceAll(FindQuery q, String with, boolean option) {
        DocumentModel model = view.getModel();
        int count = 0;
        model.beginGroup();
        try {
            for (Paragraph p : DocWalk.paragraphs(model.getDocument())) {
                String t = p.text.plainText();
                int[] m = q.next(t, 0);
                if (m == null) {
                    continue;
                }
                RichText text = p.text;
                int shift = 0;
                while (m != null) {
                    text = swap(text, m[0] + shift, m[1] + shift, with);
                    shift += with.length() - (m[1] - m[0]);
                    count++;
                    m = q.next(t, m[1]);
                }
                model.replaceParagraph(p.withText(text));
            }
        } finally {
            model.endGroup();
        }
        return count;
    }

    private static RichText swap(RichText text, int from, int to, String with) {
        TextStyle st = text.styleAt(from);
        return text.delete(from, to).insert(from, RichText.of(with, st));
    }
}
