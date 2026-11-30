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
package com.codename1.tools.codemodel;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/// One step of a method's structured control flow, the material of a flow chart.
///
/// A step is a statement (`kind` such as `stmt`, `return`, `throw`, `call`) or a
/// construct with branches: `if` has a `then` and possibly an `else` branch, a loop
/// one `body` branch, `switch` one branch per case, `try` a `try` branch, one per
/// `catch` and a `finally`. Each branch is a labelled sequence of steps.
public final class FlowNode {
    private final String kind;
    private final String label;
    private final int line;
    private final List<String> branchLabels = new ArrayList<String>();
    private final List<List<FlowNode>> branches = new ArrayList<List<FlowNode>>();

    /// A step of the given kind, labelled with the source text it stands for.
    public FlowNode(String kind, String label, int line) {
        this.kind = kind;
        this.label = label;
        this.line = line;
    }

    /// Adds an empty branch and returns its list, to which the caller appends steps.
    public List<FlowNode> addBranch(String branchLabel) {
        List<FlowNode> b = new ArrayList<FlowNode>();
        branchLabels.add(branchLabel);
        branches.add(b);
        return b;
    }

    /// The step's kind.
    public String getKind() {
        return kind;
    }

    /// The source text the step stands for, shortened to one line.
    public String getLabel() {
        return label;
    }

    /// The 1 based line the step starts on.
    public int getLine() {
        return line;
    }

    /// The labels of the branches, in order.
    public List<String> getBranchLabels() {
        return Collections.unmodifiableList(branchLabels);
    }

    /// The branches, parallel to `getBranchLabels()`.
    public List<List<FlowNode>> getBranches() {
        return Collections.unmodifiableList(branches);
    }

    /// Writes this step and its branches as JSON.
    void toJson(Json.Writer w) {
        w.beginObject();
        w.name("k").value(kind);
        w.name("t").value(label);
        w.name("l").value(line);
        if (!branches.isEmpty()) {
            w.name("b").beginArray();
            for (int i = 0; i < branches.size(); i++) {
                w.beginObject();
                w.name("t").value(branchLabels.get(i));
                w.name("s").beginArray();
                for (FlowNode n : branches.get(i)) {
                    n.toJson(w);
                }
                w.endArray();
                w.endObject();
            }
            w.endArray();
        }
        w.endObject();
    }
}
