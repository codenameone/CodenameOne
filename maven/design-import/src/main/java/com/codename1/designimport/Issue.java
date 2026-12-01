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
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/// A warning or TODO raised while importing: something the importer guessed, could not
/// express, or changed. The checklist shows them grouped by stage, and an LLM reads them
/// through `designimport_issues` and resolves them one at a time.
public final class Issue {
    /// How much a person should care.
    public enum Severity {
        INFO, WARNING, TODO
    }

    public final String id;
    public final String stage;
    public final Severity severity;
    public final String nodeId;
    /// A stable machine readable kind, such as `low-confidence-role` or `css-blend-mode`.
    public final String kind;
    public final String message;
    /// What resolving it means, in words; the fix action for kinds that have one.
    public final String fix;
    public boolean resolved;
    /// Where the element it is about lies in its frame, in design pixels: x, y, width,
    /// height. Kept apart from the node because the node may be gone by the time anyone
    /// looks (chrome is left out, a masked group becomes one picture). Null when the issue is
    /// about no element.
    double[] bounds;

    Issue(String id, String stage, Severity severity, String nodeId, String kind, String message, String fix) {
        this.id = id;
        this.stage = stage;
        this.severity = severity;
        this.nodeId = nodeId;
        this.kind = kind;
        this.message = message;
        this.fix = fix;
    }

    /// The issue as JSON-ready values.
    public Map<String, Object> toMap() {
        Map<String, Object> m = new LinkedHashMap<String, Object>();
        m.put("id", id);
        m.put("stage", stage);
        m.put("severity", Text.lower(severity.name()));
        if (nodeId != null) {
            m.put("node", nodeId);
        }
        m.put("kind", kind);
        m.put("message", message);
        if (fix != null) {
            m.put("fix", fix);
        }
        if (bounds != null) {
            List<Object> b = new ArrayList<Object>();
            for (int i = 0; i < 4; i++) {
                b.add(Double.valueOf(bounds[i]));
            }
            m.put("bounds", b);
        }
        m.put("resolved", Boolean.valueOf(resolved));
        return m;
    }
}
