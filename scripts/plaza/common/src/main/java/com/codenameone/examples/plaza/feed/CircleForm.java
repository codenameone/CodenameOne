/*
 * Copyright (c) 2026, Codename One and/or its affiliates.
 *
 * Permission is hereby granted, free of charge, to any person obtaining a copy
 * of this software and associated documentation files (the "Software"), to
 * deal in the Software without restriction, including without limitation the
 * rights to use, copy, modify, merge, publish, distribute, sublicense, and/or
 * sell copies of the Software, and to permit persons to whom the Software is
 * furnished to do so.
 *
 * THE SOFTWARE IS PROVIDED "AS IS", WITHOUT WARRANTY OF ANY KIND, EXPRESS OR
 * IMPLIED, INCLUDING BUT NOT LIMITED TO THE WARRANTIES OF MERCHANTABILITY,
 * FITNESS FOR A PARTICULAR PURPOSE AND NONINFRINGEMENT. IN NO EVENT SHALL THE
 * AUTHORS OR COPYRIGHT HOLDERS BE LIABLE FOR ANY CLAIM, DAMAGES OR OTHER
 * LIABILITY, WHETHER IN AN ACTION OF CONTRACT, TORT OR OTHERWISE, ARISING
 * FROM, OUT OF OR IN CONNECTION WITH THE SOFTWARE OR THE USE OR OTHER DEALINGS
 * IN THE SOFTWARE.
 */
package com.codenameone.examples.plaza.feed;

import com.codename1.appkit.Net;
import com.codename1.components.Avatar;
import com.codename1.graph.DefaultGraphModel;
import com.codename1.graph.GraphEdge;
import com.codename1.graph.GraphNode;
import com.codename1.graph.arrange.RadialArrangement;
import com.codename1.ui.Font;
import com.codename1.ui.Form;
import com.codename1.ui.Graphics;
import com.codename1.ui.graph.GraphAdapter;
import com.codename1.ui.graph.NodeGraph;
import com.codename1.ui.layouts.BorderLayout;
import com.codename1.ui.Label;
import com.codenameone.examples.plaza.api.ProfileCardDto;
import com.codenameone.examples.plaza.net.Api;
import com.codenameone.examples.plaza.ui.Ui;

import java.util.HashSet;
import java.util.List;
import java.util.Set;

/// Someone's circle as a graph: them in the middle, the people they follow
/// around them, and the people those follow on the ring beyond. Pan and pinch
/// it like a map; tap a face to open that profile.
///
/// The whole of it is two framework pieces -- a `DefaultGraphModel` filled from
/// the API the people screens already use, and a `NodeGraph` that lays it out
/// in rings, animates the arrangement and handles every gesture.
public final class CircleForm {
    /// How many people of each ring are drawn: a circle, not a census.
    private static final int FIRST = 12;
    private static final int SECOND = 4;
    private static final double SIDE = 84;
    private static final Font BOLD = Font.createTrueTypeFont("native:MainBold", "native:MainBold");
    private static final Font REGULAR = Font.createTrueTypeFont("native:MainRegular", "native:MainRegular");

    private final Form form;
    private final DefaultGraphModel model = new DefaultGraphModel();
    private final NodeGraph graph = new NodeGraph(model);
    private final Set<String> known = new HashSet<String>();
    private final String root;
    private int pending;

    private CircleForm(Form previous, String username, String displayName) {
        root = username;
        form = Ui.form("Circle", "Circle");
        Ui.back(form, previous);
        graph.setName("circle");
        graph.setEditingEnabled(false);
        graph.setGridVisible(false);
        graph.setEdgeStyle(NodeGraph.EDGE_CURVED);
        graph.setNodeRenderer(CircleForm::paintPerson);
        graph.addGraphListener(new GraphAdapter() {
            @Override
            public void selectionChanged(NodeGraph g) {
                List<GraphNode> picked = g.getSelectedNodes();
                if (picked.size() == 1 && !root.equals(picked.get(0).getId())) {
                    String who = picked.get(0).getId();
                    g.select(null);
                    PersonForm.show(form, who);
                }
            }
        });
        Label hint = new Label("Tap a face to open the profile", "WlMuted");
        hint.setName("circleHint");
        form.add(BorderLayout.NORTH, hint);
        form.add(BorderLayout.CENTER, graph);
        person(username, displayName, null);
        // The one whose circle it is: drawn with a ring.
        model.getNode(username).setDescription("root");
    }

    /// Opens the circle of `username`.
    public static void show(Form previous, String username, String displayName) {
        CircleForm screen = new CircleForm(previous, username, displayName);
        screen.form.show();
        screen.expand(username, FIRST, true);
    }

    private void expand(final String username, final int limit, final boolean first) {
        pending++;
        Api.social().following(username, Net.to(people -> {
            int added = 0;
            for (ProfileCardDto card : people) {
                if (added >= limit) {
                    break;
                }
                boolean fresh = person(card.username(), card.displayName(), username);
                if (!fresh) {
                    // Already drawn: a second line to them is what shows the web.
                    edge(username, card.username());
                }
                if (fresh && first) {
                    expand(card.username(), SECOND, false);
                }
                added++;
            }
            done();
        }, (status, message) -> done()));
    }

    private void done() {
        pending--;
        RadialArrangement rings = new RadialArrangement();
        rings.setRootId(root);
        rings.setRingGap(SIDE * 2.2);
        graph.arrange(rings, true);
        if (pending == 0) {
            // After the glide, not at once: fitted at once, the view framed
            // where the nodes started and left the finished rings cut off at
            // both edges. The graph's arrangement glide takes 450 ms.
            com.codename1.ui.util.UITimer.timer(520, false, form, graph::fitToView);
        }
    }

    /// Adds a person, linked from `from`; answers false when they were there.
    private boolean person(String username, String displayName, String from) {
        if (known.contains(username)) {
            return false;
        }
        known.add(username);
        GraphNode node = new GraphNode(username, displayName == null ? username : displayName, 0, 0, SIDE,
                SIDE * 1.3);
        model.addNode(node);
        if (from != null) {
            edge(from, username);
        }
        return true;
    }

    private void edge(String from, String to) {
        String id = from + ">" + to;
        if (model.getEdge(id) == null && !from.equals(to)) {
            model.addEdge(new GraphEdge(id, from, to));
        }
    }

    /// A person as the graph draws them: their colour, their initials, their
    /// first name under it. The one in the middle gets a ring.
    private static void paintPerson(Graphics g, NodeGraph graph, GraphNode node, int x, int y, int w, int h,
            boolean selected) {
        boolean aa = g.isAntiAliased();
        g.setAntiAliased(true);
        String name = node.getLabel();
        int d = Math.min(w, h * 10 / 13);
        int cx = x + (w - d) / 2;
        if (node.getDescription() != null || selected) {
            g.setColor(0xf6c453);
            int ring = Math.max(2, d / 14);
            g.fillArc(cx - ring, y - ring, d + ring * 2, d + ring * 2, 0, 360);
        }
        g.setColor(Avatar.colorFor(name));
        g.fillArc(cx, y, d, d, 0, 360);
        Font big = BOLD.derive(Math.max(6f, d / 2.6f), Font.STYLE_BOLD);
        String initials = Ui.initials(name);
        g.setFont(big);
        g.setColor(0xffffff);
        g.drawString(initials, cx + (d - big.stringWidth(initials)) / 2, y + (d - big.getHeight()) / 2);
        Font small = REGULAR.derive(Math.max(5f, d / 5.5f), Font.STYLE_PLAIN);
        String first = name == null ? "" : name.indexOf(' ') > 0 ? name.substring(0, name.indexOf(' ')) : name;
        g.setFont(small);
        g.setColor(0x334155);
        g.drawString(first, x + (w - small.stringWidth(first)) / 2, y + d + Math.max(1, d / 16));
        g.setAntiAliased(aa);
    }
}
