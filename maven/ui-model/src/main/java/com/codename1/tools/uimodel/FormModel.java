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
package com.codename1.tools.uimodel;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;

/// The component tree of one screen at one size and mode: the `.tsv` a capture writes.
///
/// `C` lines are components, their depth giving the tree; the `S` line after one holds its
/// style; `IGNORE` lines name components a flow asked to leave out, and `START` says that the flow had
/// done nothing yet, so that this is what the application starts with. A capture made on an
/// older tool has no `S` lines, and then no style is compared.
final class FormModel {
    private static final int C_FIELDS = 19;
    private static final int S_FIELDS = 11;
    /// With the two checksums of what is drawn.
    private static final int S_DRAWN = 13;
    /// With what the component is set to.
    private static final int S_VALUE = 14;
    private static final int S_HINT = 15;
    /// With the class that draws the component.
    private static final int S_BY = 16;

    final Node root;
    final List<Node> nodes;
    /// The labels of what its flow said to leave out.
    final List<String> ignoring = new ArrayList<String>();
    /// Whether a flow captured this before it did anything.
    boolean first;
    /// Those that something was left out for.
    final Set<String> leftOut = new TreeSet<String>();

    private FormModel(List<Node> nodes) {
        this.nodes = nodes;
        this.root = nodes.get(0);
    }

    /// The model says when it was captured. The time of the file is that of an older tool's, and is
    /// another once somebody copies it.
    static FormModel read(File f) throws IOException {
        return parse(new String(Files.readAllBytes(f.toPath()), StandardCharsets.UTF_8), f.lastModified());
    }

    static FormModel parse(String tsv) throws IOException {
        return parse(tsv, 0);
    }

    /// @param otherwise when it was captured, in milliseconds, if it does not say; 0 when that is not known
    static FormModel parse(String tsv, long otherwise) throws IOException {
        long captured = otherwise;
        List<Node> nodes = new ArrayList<Node>();
        List<Node> open = new ArrayList<Node>();
        List<String> ignore = new ArrayList<String>();
        boolean first = false;
        Node last = null;
        for (String line : tsv.split("\r?\n")) {
            String[] f = line.split("\t", -1);
            if ("C".equals(f[0]) && f.length >= C_FIELDS) {
                int depth = number(f[1]);
                last = component(f);
                while (open.size() > depth) {
                    open.remove(open.size() - 1);
                }
                if (open.isEmpty()) {
                    if (!nodes.isEmpty()) {
                        throw new IOException("the form model has two roots");
                    }
                } else {
                    last.parent = open.get(open.size() - 1);
                    last.parent.children.add(last);
                }
                open.add(last);
                nodes.add(last);
            } else if ("S".equals(f[0]) && f.length >= S_FIELDS && last != null) {
                style(last, f);
            } else if ("TIME".equals(f[0]) && f.length >= 2 && f[1].matches("\\d{1,18}")) {
                captured = Long.parseLong(f[1]);
            } else if ("START".equals(f[0])) {
                first = true;
            } else if ("IGNORE".equals(f[0]) && f.length >= 2) {
                ignore.add(f[1]);
            }
        }
        if (nodes.isEmpty()) {
            throw new IOException("the form model has no components");
        }
        for (Node n : nodes) {
            n.steady = ClockText.mask(n.text, captured);
            n.steadyHint = ClockText.mask(n.hint, captured);
        }
        FormModel m = new FormModel(nodes);
        m.assignKeys();
        m.first = first;
        for (String label : ignore) {
            m.ignoring.add(label);
            m.ignore(label);
        }
        return m;
    }

    private static Node component(String[] f) {
        Node n = new Node();
        n.type = f[2];
        n.uiid = value(f[3]);
        n.x = number(f[4]);
        n.y = number(f[5]);
        n.w = number(f[6]);
        n.h = number(f[7]);
        n.scroll = ("1".equals(f[8]) ? "x" : "") + ("1".equals(f[9]) ? "y" : "");
        // A colour nothing paints is not a difference anyone can see.
        n.bg = "0".equals(f[13]) ? "none" : f[12] + ("255".equals(f[13]) ? "" : "/" + f[13]);
        n.border = f[14];
        n.layout = value(f[16]);
        n.name = value(f[17]);
        n.text = f[18];
        return n;
    }

    private static void style(Node n, String[] f) {
        n.cls = f[1];
        n.fg = f[2];
        n.font = f[3];
        n.padding = f[4];
        n.margin = f[5];
        n.align = f[6];
        n.opacity = f[7];
        n.decoration = f[8];
        n.state = f[9];
        n.icon = f[10];
        if (f.length >= S_DRAWN) {
            n.drawn = true;
            n.drawing = value(f[11]);
            n.image = value(f[12]);
        }
        if (f.length >= S_VALUE) {
            n.value = value(f[13]);
        }
        if (f.length >= S_HINT) {
            n.hint = value(f[14]);
        }
        if (f.length >= S_BY) {
            n.by = value(f[15]);
        }
    }

    private static String value(String s) {
        return "-".equals(s) ? "" : s;
    }

    static int number(String s) {
        try {
            return Integer.parseInt(s.trim());
        } catch (NumberFormatException e) {
            return 0;
        }
    }

    /// Keys come out in tree order, so two alike under one parent are told apart by which
    /// comes first; anything with a name keeps its key wherever it moves.
    /// What an application chose, as a key has it: the second `row` is `row~2`, and so one called that is not.
    static String inKey(String own) {
        return own.replace("~", "~~");
    }

    private void assignKeys() {
        Map<String, Integer> seen = new HashMap<String, Integer>();
        for (Node n : nodes) {
            String own = n.name.length() > 0 ? "#" + inKey(n.name)
                    : (n.parent == null ? "" : n.parent.key + ">") + n.type + "[" + inKey(n.uiid) + "]"
                    + (n.children.isEmpty() ? inKey(ClockText.maskAll(n.text)) : "");
            Integer count = seen.get(own);
            seen.put(own, Integer.valueOf(count == null ? 1 : count.intValue() + 1));
            n.key = count == null ? own : own + "~" + (count.intValue() + 1);
        }
    }

    /// Leaves out what is called `label`, or else what has those words in it.
    void ignore(String label) {
        if (label.length() == 0) {
            // Every component without a name is called that, the whole form included.
            return;
        }
        boolean exact = false;
        for (Node n : nodes) {
            if (label.equals(n.name) || label.equals(n.text)) {
                ignore(n);
                leftOut.add(label);
                exact = true;
            }
        }
        if (!exact) {
            for (Node n : nodes) {
                if (n.text.contains(label)) {
                    ignore(n);
                    leftOut.add(label);
                }
            }
        }
    }

    private static void ignore(Node n) {
        n.ignored = true;
        for (Node c : n.children) {
            ignore(c);
        }
    }

    /// The innermost component whose bounds hold the point, or the root.
    Node at(int px, int py) {
        Node best = root;
        for (Node n : nodes) {
            if (px >= n.x && py >= n.y && px < n.x + n.w && py < n.y + n.h && best.contains(n)) {
                best = n;
            }
        }
        return best;
    }
}
