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

import com.codename1.graph.GraphEdge;
import com.codename1.graph.GraphModel;
import com.codename1.graph.GraphNode;
import com.codename1.ui.Graphics;
import com.codename1.ui.graph.DefaultGraphEdgeRenderer;
import com.codename1.ui.graph.GraphEdgeRenderer;
import com.codename1.ui.graph.GraphNodeRenderer;
import com.codename1.ui.graph.NodeGraph;

import java.util.Collection;
import java.util.HashSet;
import java.util.Set;

/// What the change graph is pointing at, and how its arrows are coloured. An arrow the branch
/// added is green, one that existed but gained calls is amber, an untouched one grey; that
/// colour never changes, so the change stays readable. Once a class, a method or an arrow is
/// in focus, it and what it is wired to stay at full strength and everything else fades back,
/// so a path can be followed through a crowded graph.
final class GraphFocus {
    private static final int FADED = 45;
    /// Edge style keys: a relation the branch introduced, and one it added calls to.
    static final String NEW = "new";
    static final String GREW = "grew";
    /// A call the branch removed.
    static final String GONE = "gone";

    private final NodeGraph graph;
    private final Set<String> nodes = new HashSet<String>();
    private final Set<String> edges = new HashSet<String>();

    GraphFocus(NodeGraph graph, GraphNodeRenderer nodeRenderer) {
        this.graph = graph;
        final DefaultGraphEdgeRenderer edgeRenderer = changeEdges();
        graph.setNodeRenderer(new GraphNodeRenderer() {
            @Override
            public void paintNode(Graphics g, NodeGraph ng, GraphNode node, int x, int y, int w, int h,
                                  boolean selected) {
                int old = faded(node.getId(), nodes) ? g.concatenateAlpha(FADED) : -1;
                nodeRenderer.paintNode(g, ng, node, x, y, w, h, selected);
                if (old >= 0) {
                    g.setAlpha(old);
                }
            }
        });
        graph.setEdgeRenderer(new GraphEdgeRenderer() {
            @Override
            public void paintEdge(Graphics g, NodeGraph ng, GraphEdge edge, double[] xs, double[] ys, int count,
                                  boolean selected) {
                int old = faded(edge.getId(), edges) ? g.concatenateAlpha(FADED) : -1;
                edgeRenderer.paintEdge(g, ng, edge, xs, ys, count, selected);
                if (old >= 0) {
                    g.setAlpha(old);
                }
            }
        });
    }

    /// Draws arrows in the change colours: green new, amber grown, red removed, grey kept.
    static DefaultGraphEdgeRenderer changeEdges() {
        DefaultGraphEdgeRenderer r = new DefaultGraphEdgeRenderer();
        r.setColor(NEW, Theme.added());
        r.setColor(GREW, Theme.modified());
        r.setColor(GONE, Theme.removed());
        return r;
    }

    private boolean faded(String id, Set<String> lit) {
        return !nodes.isEmpty() && !lit.contains(id);
    }

    /// The node's id set in focus; empty when nothing is.
    Set<String> nodes() {
        return nodes;
    }

    /// Puts `center` in focus with every class it is wired to in either direction.
    void focusNode(String center) {
        clear();
        if (center == null) {
            apply();
            return;
        }
        nodes.add(center);
        for (GraphEdge e : graph.getModel().getEdges()) {
            if (e.touches(center)) {
                edges.add(e.getId());
                nodes.add(e.getSourceId());
                nodes.add(e.getTargetId());
            }
        }
        apply();
    }

    /// Puts one method in focus: its own class, and the classes it calls and is called by,
    /// with the arrows between its class and those.
    void focusMethod(String owner, Collection<String> reached) {
        clear();
        nodes.add(owner);
        GraphModel m = graph.getModel();
        for (String q : reached) {
            if (m.getNode(q) != null) {
                nodes.add(q);
            }
        }
        for (GraphEdge e : m.getEdges()) {
            if (e.touches(owner) && nodes.contains(e.getSourceId()) && nodes.contains(e.getTargetId())) {
                edges.add(e.getId());
            }
        }
        apply();
    }

    /// Puts one arrow in focus with the two classes it joins.
    void focusEdge(GraphEdge e) {
        clear();
        nodes.add(e.getSourceId());
        nodes.add(e.getTargetId());
        edges.add(e.getId());
        apply();
    }

    private void clear() {
        nodes.clear();
        edges.clear();
    }

    private void apply() {
        graph.repaint();
    }
}
