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

package com.codename1.designimport;

import java.util.ArrayList;
import java.util.List;

/// Stage 5: makes the form adapt.
///
/// With a phone and a tablet frame, it matches their components -- by name, then by text,
/// then by role and position -- so both arrangements share one set of fields, and it reports
/// what exists in only one of them. With one frame it relies on the levers (fill width, a
/// capped and centred content column, scrolling, grids that gain columns) and says which it
/// applied, so they can be tuned rather than discovered.
final class ResponsiveStage {
    static final String STAGE = "responsive";
    private final ImportSession session;

    ResponsiveStage(ImportSession session) {
        this.session = session;
    }

    void run() {
        ImportSession.Variant first = session.primary();
        if (first == null || first.root == null) {
            return;
        }
        if (session.variants.size() == 1) {
            levers(first);
            return;
        }
        for (int i = 1; i < session.variants.size(); i++) {
            ImportSession.Variant v = session.variants.get(i);
            if (v.root != null) {
                match(first, v);
            }
        }
    }

    private void levers(ImportSession.Variant v) {
        List<String> applied = new ArrayList<String>();
        if (session.fillWidth) {
            applied.add("wide components stretch to the screen width");
        }
        if (session.maxContentWidthDp > 0) {
            applied.add("content is capped at " + session.maxContentWidthDp + "dp and centred on wider screens");
        }
        if (session.scrollable) {
            applied.add("the content column scrolls");
        }
        if (session.adaptiveGrid && hasGrid(v.root)) {
            applied.add("grids keep their cell width and gain columns as the screen widens");
        }
        session.issue(STAGE, Issue.Severity.INFO, null, "implicit-responsive",
                "The design has one " + Text.lower(v.kind.name()) + " frame, so the form adapts by default: "
                + join(applied) + ".",
                "Tune the levers (fillWidth, maxContentWidthDp, scrollable, adaptiveGrid), or link a "
                + (v.kind == ImportSession.Kind.PHONE ? "tablet or desktop" : "phone") + " frame as another variant.");
        fixedWidths(v.root, v.width);
    }

    /// Wide fixed-width items that will look stranded on a tablet.
    private void fixedWidths(DNode n, double screenW) {
        for (int i = 0; i < n.children.size(); i++) {
            DNode c = n.children.get(i);
            if ((c.align == DNode.Align.CENTER || c.align == DNode.Align.LEFT) && c.w >= screenW * 0.6 && c.w < screenW * 0.8
                    && (c.role == DNode.Role.BUTTON || c.role == DNode.Role.TEXT_FIELD || c.role == DNode.Role.CARD)) {
                session.issue(STAGE, Issue.Severity.TODO, c, "fixed-width",
                        "\"" + c.name + "\" is " + Math.round(c.w / screenW * 100) + "% of the screen wide but keeps a fixed width.",
                        "Set align=fill to stretch it, or leave it fixed.");
            }
            fixedWidths(c, screenW);
        }
    }

    private static boolean hasGrid(DNode n) {
        if (n.layout == DNode.Layout.GRID) {
            return true;
        }
        for (int i = 0; i < n.children.size(); i++) {
            if (hasGrid(n.children.get(i))) {
                return true;
            }
        }
        return false;
    }

    private static String join(List<String> l) {
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < l.size(); i++) {
            if (i > 0) {
                sb.append(i == l.size() - 1 ? " and " : ", ");
            }
            sb.append(l.get(i));
        }
        return sb.length() == 0 ? "nothing" : sb.toString();
    }

    /// Gives every component of `other` the field of its counterpart in `base`.
    private void match(ImportSession.Variant base, ImportSession.Variant other) {
        List<DNode> a = new ArrayList<DNode>();
        List<DNode> b = new ArrayList<DNode>();
        leaves(base.root, a);
        leaves(other.root, b);
        List<DNode> taken = new ArrayList<DNode>();
        int matched = 0;
        for (int i = 0; i < b.size(); i++) {
            DNode o = b.get(i);
            DNode best = null;
            for (int pass = 0; pass < 3 && best == null; pass++) {
                for (int j = 0; j < a.size(); j++) {
                    DNode p = a.get(j);
                    if (taken.contains(p) || p.role != o.role) {
                        continue;
                    }
                    if (pass == 0 && !Text.isGenericName(o.name) && o.name.equals(p.name)
                            || pass == 1 && o.allText().length() > 0 && o.allText().equals(p.allText())
                            || pass == 2 && Math.abs(o.y / other.height - p.y / base.height) < 0.05
                            && Math.abs(o.x / other.width - p.x / base.width) < 0.1) {
                        best = p;
                        break;
                    }
                }
            }
            if (best != null) {
                taken.add(best);
                o.fieldName = best.fieldName;
                matched++;
            } else if (o.fieldName != null) {
                o.fieldName = o.fieldName + Text.pascal(Text.lower(other.kind.name()));
                session.issue(STAGE, Issue.Severity.INFO, o, "variant-only",
                        "\"" + o.name + "\" appears only in the " + Text.lower(other.kind.name()) + " frame.", null);
            }
        }
        for (int j = 0; j < a.size(); j++) {
            if (!taken.contains(a.get(j))) {
                session.issue(STAGE, Issue.Severity.INFO, a.get(j), "variant-only",
                        "\"" + a.get(j).name + "\" appears only in the " + Text.lower(base.kind.name()) + " frame.", null);
            }
        }
        double share = a.isEmpty() ? 0 : matched / (double) Math.max(a.size(), b.size());
        session.issue(STAGE, share < 0.4 ? Issue.Severity.WARNING : Issue.Severity.INFO, null, "variants-matched",
                "Matched " + matched + " of " + Math.max(a.size(), b.size()) + " components between the "
                + Text.lower(base.kind.name()) + " and " + Text.lower(other.kind.name()) + " frames; they share fields and "
                + "the form switches arrangement at " + session.tabletBreakpointDp + "dp.",
                share < 0.4 ? "So little matches that these may be different screens; check the scope." : null);
    }

    private static void leaves(DNode n, List<DNode> out) {
        for (int i = 0; i < n.children.size(); i++) {
            DNode c = n.children.get(i);
            if (FormWalker.isLeaf(c, n)) {
                if (!c.excluded && c.role != DNode.Role.SPACER) {
                    out.add(c);
                }
            } else {
                leaves(c, out);
            }
        }
    }
}
