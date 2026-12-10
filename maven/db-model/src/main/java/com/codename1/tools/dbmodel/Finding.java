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
package com.codename1.tools.dbmodel;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.List;

/// One problem a rule found. Findings are values: the same input gives the
/// same list in the same order, byte for byte, so an agent can diff two runs
/// and a build can gate on a rule id.
public final class Finding {
    /// How bad it is. `ERROR` is wrong today (the build, an insert or a load
    /// fails on some engine), `WARNING` is a trap that will bite, `INFO` is
    /// worth knowing.
    public enum Severity { ERROR, WARNING, INFO }

    final String rule;
    final Severity severity;
    /// MAP, ORM, PERF or XDB.
    final String category;
    /// What it is about: `entity:a.B.field`, `table:t.column`, `query:Repo.method`.
    final String subject;
    final String message;
    final String hint;
    /// The engines it applies to, empty for all.
    final List<String> engines;

    Finding(String rule, Severity severity, String subject, String message, String hint, List<String> engines) {
        this.rule = rule;
        this.severity = severity;
        this.category = rule.substring(0, rule.indexOf('-'));
        this.subject = subject;
        this.message = message;
        this.hint = hint == null ? "" : hint;
        List<String> sorted = new ArrayList<String>(engines == null ? Collections.<String>emptyList() : engines);
        Collections.sort(sorted);
        this.engines = Collections.unmodifiableList(sorted);
    }

    public String getRule() { return rule; }

    public Severity getSeverity() { return severity; }

    public String getSubject() { return subject; }

    public String getMessage() { return message; }

    static final Comparator<Finding> ORDER = new Comparator<Finding>() {
        @Override
        public int compare(Finding a, Finding b) {
            int c = a.severity.compareTo(b.severity);
            if (c == 0) {
                c = a.rule.compareTo(b.rule);
            }
            if (c == 0) {
                c = a.subject.compareTo(b.subject);
            }
            if (c == 0) {
                c = a.message.compareTo(b.message);
            }
            return c == 0 ? a.engines.toString().compareTo(b.engines.toString()) : c;
        }
    };

    void write(Json.Writer w) {
        w.beginObject().name("rule").value(rule).name("severity").value(severity.name())
                .name("category").value(category).name("subject").value(subject)
                .name("message").value(message).name("hint").value(hint).name("engines").beginArray();
        for (String e : engines) {
            w.value(e);
        }
        w.endArray().endObject();
    }
}
