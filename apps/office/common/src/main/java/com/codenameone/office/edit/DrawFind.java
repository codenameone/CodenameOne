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

import com.codename1.art.ArtModel;
import com.codename1.art.ArtNode;
import com.codename1.art.GroupNode;
import com.codename1.art.TextNode;
import com.codenameone.office.ui.FindQuery;
import com.codenameone.office.ui.FindTarget;

import java.util.ArrayList;
import java.util.List;

/// The drawing editor's side of the shared find bar: its text objects, a match being one.
final class DrawFind implements FindTarget {
    private final ArtModel model;
    private final com.codename1.art.ArtView view;

    DrawFind(ArtModel model, com.codename1.art.ArtView view) {
        this.model = model;
        this.view = view;
    }

    @Override
    public String optionLabel() {
        return null;
    }

    private static void texts(GroupNode g, List<TextNode> out) {
        for (ArtNode n : g.getChildren()) {
            if (n instanceof TextNode) {
                out.add((TextNode) n);
            } else if (n instanceof GroupNode) {
                texts((GroupNode) n, out);
            }
        }
    }

    private List<TextNode> texts() {
        List<TextNode> out = new ArrayList<TextNode>();
        texts(model.getDocument().getRoot(), out);
        return out;
    }

    @Override
    public List<Object> matches(FindQuery q, boolean option) {
        List<Object> out = new ArrayList<Object>();
        for (TextNode t : texts()) {
            int n = q.count(t.getText());
            for (int k = 0; k < n; k++) {
                out.add(t);
            }
        }
        return out;
    }

    @Override
    public void highlight(List<Object> all) {
        // every matched text node washed in the view; the current one is also the selection
        if (view == null) {
            return;
        }
        List<ArtNode> nodes = new ArrayList<ArtNode>();
        if (all != null) {
            for (Object o : all) {
                if (o instanceof ArtNode && !nodes.contains(o)) {
                    nodes.add((ArtNode) o);
                }
            }
        }
        view.setFindMatches(nodes.toArray(new ArtNode[nodes.size()]));
    }

    @Override
    public int start(List<Object> all) {
        ArtNode sel = model.getSelected();
        int i = sel == null ? -1 : all.indexOf(sel);
        return Math.max(0, i);
    }

    @Override
    public void select(Object m) {
        model.select((ArtNode) m, false);
    }

    @Override
    public void replace(Object m, FindQuery q, String with, boolean option) {
        TextNode t = (TextNode) m;
        model.beginGroup();
        try {
            model.setText(t, q.replaceAll(t.getText(), with));
        } finally {
            model.endGroup();
        }
    }

    @Override
    public int replaceAll(FindQuery q, String with, boolean option) {
        int n = 0;
        model.beginGroup();
        try {
            for (TextNode t : texts()) {
                int c = q.count(t.getText());
                if (c > 0) {
                    n += c;
                    model.setText(t, q.replaceAll(t.getText(), with));
                }
            }
        } finally {
            model.endGroup();
        }
        return n;
    }
}
