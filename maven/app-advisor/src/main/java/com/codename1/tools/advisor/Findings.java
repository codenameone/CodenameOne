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
import java.util.Comparator;
import java.util.List;
import java.util.Set;
import java.util.TreeSet;

/// Collects what the rules find. Every rule ends with at least one row: a finding, a pass that
/// says what was examined, or the reason there is neither.
final class Findings {
    private final List<Check> checks = new ArrayList<Check>();
    private final Set<String> features = new TreeSet<String>();

    /// The application does something reviewers look at, `accounts`.
    void feature(String name) {
        features.add(name);
    }

    boolean has(String feature) {
        return features.contains(feature);
    }

    Set<String> features() {
        return Collections.unmodifiableSet(features);
    }

    Check add(String id, Outcome outcome, String where, String message, String advice) {
        Check c = new Check(RuleCatalog.get(id), outcome, where, message, advice);
        checks.add(c);
        return c;
    }

    Check blocker(String id, String where, String message, String advice) {
        return add(id, Outcome.BLOCKER, where, message, advice);
    }

    Check warning(String id, String where, String message, String advice) {
        return add(id, Outcome.WARNING, where, message, advice);
    }

    Check note(String id, String where, String message, String advice) {
        return add(id, Outcome.NOTE, where, message, advice);
    }

    /// The rule is about something the application does not do.
    void notApplicable(String id, String why) {
        add(id, Outcome.NOT_APPLICABLE, "", why, "");
    }

    /// The rule could not look.
    void notChecked(String id, String why, String advice) {
        add(id, Outcome.NOT_CHECKED, "", why, advice);
    }

    /// Passes the rule unless it already has a row.
    void settle(String id, String examined) {
        if (!hasRow(id)) {
            add(id, Outcome.PASS, "", examined, "");
        }
    }

    /// Replaces what `ids` answered with the reason they could not look.
    void unread(Set<String> ids, String why, String advice) {
        for (java.util.Iterator<Check> i = checks.iterator(); i.hasNext();) {
            if (ids.contains(i.next().rule().id())) {
                i.remove();
            }
        }
        for (String id : ids) {
            notChecked(id, why, advice);
        }
    }

    boolean hasRow(String id) {
        for (Check c : checks) {
            if (c.rule().id().equals(id)) {
                return true;
            }
        }
        return false;
    }

    List<Check> all() {
        return checks;
    }

    /// In the catalog's order, worst first within a rule, then by place.
    List<Check> sorted() {
        List<Check> out = new ArrayList<Check>(checks);
        Collections.sort(out, new ByRule());
        return out;
    }

    private static final class ByRule implements Comparator<Check>, java.io.Serializable {
        private static final long serialVersionUID = 1L;

        @Override
        public int compare(Check a, Check b) {
            List<Rule> order = RuleCatalog.all();
            int c = Integer.compare(order.indexOf(a.rule()), order.indexOf(b.rule()));
            if (c == 0) {
                c = a.outcome().compareTo(b.outcome());
            }
            if (c == 0) {
                c = a.where().compareTo(b.where());
            }
            return c == 0 ? a.message().compareTo(b.message()) : c;
        }
    }
}
