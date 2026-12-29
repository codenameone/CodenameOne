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
package com.codename1.tools.advisor;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/// One row of the report: a rule, what it found and where.
public final class Check {
    private final Rule rule;
    private final Outcome outcome;
    private final String where;
    private final String message;
    private final String advice;
    private String subject = "";
    private Fix fix;
    private String accepted;
    private Place change;
    private Suggestion suggestion;

    Check(Rule rule, Outcome outcome, String where, String message, String advice) {
        this.rule = rule;
        this.outcome = outcome;
        this.where = where;
        this.message = message;
        this.advice = advice;
    }

    Check with(Fix f) {
        fix = f;
        return subject.isEmpty() ? about(f.hint()) : this;
    }

    /// Names the hint or permission it is about, where others are found in the same place.
    Check about(String name) {
        subject = name;
        return this;
    }

    void accept(String reason) {
        accepted = reason;
    }

    void change(Place p) {
        change = p;
    }

    void suggest(Suggestion s) {
        suggestion = s;
    }

    /// The edit that settles it or the code to start from; null when only the developer can know.
    public Suggestion suggestion() {
        return suggestion;
    }

    /// Where the developer makes the change; null for a row that asks for none.
    public Place change() {
        return change;
    }

    /// The rule.
    public Rule rule() {
        return rule;
    }

    /// The outcome before anybody accepted it.
    public Outcome outcome() {
        return outcome;
    }

    /// `path:line` from the project's root, or the name of what was looked at; may be empty.
    public String where() {
        return where;
    }

    /// The hint, permission or area it is about; empty when the place alone tells.
    public String subject() {
        return subject;
    }

    /// What was found; for a pass, what was examined; for the rest, why not.
    public String message() {
        return message;
    }

    /// What to do about it; empty when there is nothing to do.
    public String advice() {
        return advice;
    }

    /// The hint change that settles it, or null when it takes more than that.
    public Fix fix() {
        return fix;
    }

    /// Why the developer accepted the finding, or null.
    public String accepted() {
        return accepted;
    }

    /// Whether it still needs somebody.
    public boolean isOpen() {
        return outcome.isFinding() && accepted == null;
    }

    /// The findings among `checks` that nobody accepted.
    static List<Check> open(List<Check> checks) {
        List<Check> out = new ArrayList<Check>();
        for (Check c : checks) {
            if (c.isOpen()) {
                out.add(c);
            }
        }
        return Collections.unmodifiableList(out);
    }
}
