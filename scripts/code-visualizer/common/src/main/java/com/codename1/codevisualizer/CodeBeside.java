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
package com.codename1.codevisualizer;

import com.codename1.components.SplitPane;
import com.codename1.graph.GraphNode;
import com.codename1.ui.CN;
import com.codename1.ui.Component;
import com.codename1.ui.Container;
import com.codename1.ui.Label;
import com.codename1.ui.graph.GraphAdapter;
import com.codename1.ui.graph.NodeGraph;
import com.codename1.ui.layouts.BorderLayout;

/// A chart with the source it was drawn from beside it, kept in step: selecting a box
/// scrolls the code to its line, and tapping a line selects the box drawn from it. The
/// code is the file's diff, so what the branch changed is marked on both sides.
final class CodeBeside {
    private CodeBeside() {
    }

    /// `chart` (holding `g`) on the left and the code of `path` on the right, opened at
    /// lines `from..to`.
    static Component wrap(final CodeVisualizer app, Component chart, final NodeGraph g, final String path,
                          final int from, final int to) {
        return wrap(app, chart, g, null, path, from, to);
    }

    /// As above, with a second chart `before` of the base revision, whose steps carry
    /// `Place("old", ...)` lines: selecting one of those scrolls to the base line.
    static Component wrap(final CodeVisualizer app, Component chart, final NodeGraph g, final NodeGraph before,
                          final String path, final int from, final int to) {
        final Container code = new Container(new BorderLayout());
        code.add(BorderLayout.NORTH, new Label(Data.fileName(path), "VizLinkCaption"));
        app.ask("filediff " + path, fd -> {
            if (Data.error(fd) != null) {
                code.add(BorderLayout.CENTER, new Label(Data.error(fd), "VizDetailText"));
                code.revalidate();
                return;
            }
            final DiffView view = new DiffView(fd, Data.language(path), 0, 0);
            if (from > 0) {
                view.focus(from, Math.max(from, to));
            }
            view.setLineListener(line -> {
                GraphNode best = null;
                int bestLine = -1;
                for (GraphNode n : g.getModel().getNodes()) {
                    int l = lineOf(n);
                    // The step that starts on this line, or the last one above it.
                    if (l > 0 && l <= line && l > bestLine) {
                        best = n;
                        bestLine = l;
                    }
                }
                if (best != null) {
                    g.select(best);
                    g.centerOn(best);
                }
            });
            g.addGraphListener(new GraphAdapter() {
                @Override
                public void selectionChanged(NodeGraph graph) {
                    if (graph.getSelectedNodes().isEmpty()) {
                        return;
                    }
                    int l = lineOf(graph.getSelectedNodes().get(0));
                    if (l > 0) {
                        view.focus(l, l);
                        CN.callSerially(view::scrollToFocus);
                    }
                }
            });
            if (before != null) {
                before.addGraphListener(new GraphAdapter() {
                    @Override
                    public void selectionChanged(NodeGraph graph) {
                        if (graph.getSelectedNodes().isEmpty()) {
                            return;
                        }
                        Object u = graph.getSelectedNodes().get(0).getUserData();
                        if (u instanceof Place && "old".equals(((Place) u).kind)) {
                            view.focusOld(((Place) u).line);
                            CN.callSerially(view::scrollToFocus);
                        }
                    }
                });
            }
            code.add(BorderLayout.CENTER, view);
            code.revalidate();
            CN.callSerially(view::scrollToFocus);
        });
        // Two charts side by side want two thirds of the width; one wants a little over half.
        return new SplitPane(before != null ? Theme.split("40%", "66%", "88%") : Theme.split("30%", "58%", "85%"),
                chart, code);
    }

    /// The flow chart of a `flow` answer with its code beside it.
    static Component flow(CodeVisualizer app, java.util.Map<String, Object> f, String path,
                          java.util.List<int[]> changed, int from, int to) {
        NodeGraph g = Diagrams.flow(app, f, path, changed);
        return wrap(app, ChangeViews.framed(g), g, path, from, to);
    }

    private static int lineOf(GraphNode n) {
        Object u = n.getUserData();
        return u instanceof Place && "file".equals(((Place) u).kind) ? ((Place) u).line : -1;
    }
}
