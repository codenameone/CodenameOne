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

import com.codename1.components.SpanLabel;
import com.codename1.components.SplitPane;
import com.codename1.ui.Button;
import com.codename1.ui.ComboBox;
import com.codename1.ui.Component;
import com.codename1.ui.Container;
import com.codename1.ui.FontImage;
import com.codename1.ui.Label;
import com.codename1.ui.layouts.BorderLayout;
import com.codename1.ui.layouts.BoxLayout;
import com.codename1.ui.layouts.FlowLayout;

import java.util.List;
import java.util.Map;

/// The highlights of the branch, one at a time: the few methods whose control flow, calls
/// or callers changed most, in the order a reviewer should study them. Each shows the
/// diagram that makes its change plain (the flow chart before and after, the call graph,
/// or a new method's flow chart) beside why it was picked, the commit and the comment that
/// explain it. Previous and Next walk the list; Place `highlights` with the index as arg.
final class HighlightsView {
    private HighlightsView() {
    }

    static void build(final CodeVisualizer app, final Place p, final Screens.Callback cb) {
        app.ask("highlights", h -> {
            if (Data.error(h) != null) {
                cb.failed(Data.error(h));
                return;
            }
            final List<Map<String, Object>> items = Data.maps(h, "items");
            if (items.isEmpty()) {
                cb.ready(Screens.pane("Highlights", "", null, new SpanLabel("Nothing structural stands out: no "
                        + "changed method gained or lost steps, decisions or calls, and no new method has real "
                        + "branching logic. The Summary and the Graph show where the lines went.", "VizDetailText")));
                return;
            }
            int at = 0;
            try {
                at = Math.max(0, Math.min(items.size() - 1, Integer.parseInt(p.arg.trim())));
            } catch (NumberFormatException e) {
                at = 0;
            }
            final int index = at;
            final Map<String, Object> item = items.get(index);
            final String id = String.valueOf(Data.i(item, "id", -1));
            final String title = Data.s(item, "on", "") + "." + Data.s(item, "n", "?");
            app.select(id, title, "M".equals(Data.s(item, "ch")));
            p.title = "Highlight " + (index + 1) + ": " + title;

            final Inspector inspector = new Inspector(app);
            inspector.showHighlight(items, index);
            final Container holder = new Container(new BorderLayout());
            Component body = new SplitPane(Theme.split("40%", "66%", "100%"), holder, inspector);
            final Container page = new Container(new BorderLayout());
            page.add(BorderLayout.NORTH, header(app, items, index));
            page.add(BorderLayout.CENTER, body);
            diagram(app, item, holder, () -> cb.ready(page), cb);
        });
    }

    /// The strip over the diagram: the step counter, the method and its kind, and the
    /// buttons that walk the list.
    private static Component header(final CodeVisualizer app, final List<Map<String, Object>> items,
                                    final int index) {
        Map<String, Object> item = items.get(index);
        Container bar = new Container(new BorderLayout());
        bar.setUIID("VizHighlightBar");
        Container text = new Container(BoxLayout.y());
        text.add(new Label("HIGHLIGHT " + (index + 1) + " OF " + items.size() + "  -  "
                + Inspector.kindName(Data.s(item, "kind", "")).toUpperCase(), "VizSection"));
        SpanLabel name = new SpanLabel(Data.s(item, "on", "") + "." + Data.s(item, "n", "?") + "()",
                "VizSummaryTitle");
        name.setTooltip(Data.s(item, "sig", ""));
        text.add(name);
        text.add(new SpanLabel(Data.s(item, "why", ""), "VizSummaryLead"));
        bar.add(BorderLayout.CENTER, text);
        Button prev = new Button("Previous", "VizAction");
        FontImage.setMaterialIcon(prev, FontImage.MATERIAL_CHEVRON_LEFT);
        prev.setName("Previous highlight");
        prev.setEnabled(index > 0);
        prev.addActionListener(e -> app.replace(new Place("highlights", String.valueOf(index - 1), "Highlights")));
        Button next = new Button("Next", "VizAction");
        FontImage.setMaterialIcon(next, FontImage.MATERIAL_CHEVRON_RIGHT);
        next.setTextPosition(Component.LEFT);
        next.setName("Next highlight");
        next.setEnabled(index < items.size() - 1);
        next.addActionListener(e -> app.replace(new Place("highlights", String.valueOf(index + 1), "Highlights")));
        // Every highlight in one drop-down beside the arrows; a list in the side panel jumped
        // around as the page rebuilt under the pointer.
        final ComboBox<String> pick = new ComboBox<String>();
        for (int i = 0; i < items.size(); i++) {
            Map<String, Object> o = items.get(i);
            pick.addItem((i + 1) + ". " + Data.s(o, "on", "") + "." + Data.s(o, "n", "?") + "()");
        }
        pick.setSelectedIndex(index);
        pick.setName("Highlight");
        pick.addActionListener(e -> {
            int at = pick.getSelectedIndex();
            if (at >= 0 && at != index) {
                app.replace(new Place("highlights", String.valueOf(at), "Highlights"));
            }
        });
        // Approving is what a reviewer does after reading the highlight: it leads the bar.
        bar.add(BorderLayout.EAST, FlowLayout.encloseRightMiddle(Approvals.button(app, item, true), prev, pick, next));
        return bar;
    }

    /// Fills `holder` with the view the item names, then runs `done`.
    private static void diagram(final CodeVisualizer app, final Map<String, Object> item, final Container holder,
                                final Runnable done, final Screens.Callback cb) {
        final String id = String.valueOf(Data.i(item, "id", -1));
        final String view = Data.s(item, "view", "flow");
        final String path = Data.s(item, "p", "");
        if ("change".equals(view)) {
            app.ask("flowdiff " + id, fd -> {
                if (Data.error(fd) != null) {
                    cb.failed(Data.error(fd));
                    return;
                }
                holder.add(BorderLayout.CENTER, ChangeLens.beforeAfter(app, fd));
                done.run();
            });
        } else if ("calls".equals(view)) {
            app.ask("method " + id, m -> {
                if (Data.error(m) != null) {
                    cb.failed(Data.error(m));
                    return;
                }
                holder.add(BorderLayout.CENTER, ChangeViews.framed(Diagrams.calls(app, m)));
                done.run();
            });
        } else {
            app.ask("flow " + Data.i(item, "l", 1) + " " + path, f -> {
                if (Data.error(f) != null) {
                    cb.failed(Data.error(f));
                    return;
                }
                holder.add(BorderLayout.CENTER, CodeBeside.flow(app, f, path, app.changedRanges(path),
                        Data.i(item, "l", 1), Data.i(item, "e", 1)));
                done.run();
            });
        }
    }
}
