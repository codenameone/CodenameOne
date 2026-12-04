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
package com.codenameone.office.server.workflow;

import com.codenameone.office.api.WorkflowStepDto;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Predicate;

/// The routing rules of an approval chain, free of storage so they can be tested alone:
/// which steps of a definition apply to a document, who may decide a step, and the
/// text form a definition's steps are stored in.
public final class ApprovalChain {
    private ApprovalChain() {
    }

    /// The steps that apply to a document with these fields, in order. A step with no
    /// condition always applies; one with a condition applies when it holds, so
    /// `total > 1000` adds a step for a large expense report.
    public static List<WorkflowStepDto> route(List<WorkflowStepDto> steps, Map<String, String> fields) {
        List<WorkflowStepDto> out = new ArrayList<>();
        for (WorkflowStepDto s : steps) {
            if (applies(s, fields)) {
                out.add(s);
            }
        }
        return out;
    }

    /// Whether a step's condition holds for the fields. Values that both read as numbers
    /// compare as numbers, anything else as text; a missing field never satisfies a
    /// condition.
    public static boolean applies(WorkflowStepDto step, Map<String, String> fields) {
        String field = step.conditionField();
        if (field == null || field.isEmpty()) {
            return true;
        }
        String actual = fields.get(field);
        if (actual == null) {
            return false;
        }
        String expected = step.conditionValue() == null ? "" : step.conditionValue();
        int cmp;
        Double a = number(actual);
        Double b = number(expected);
        if (a != null && b != null) {
            cmp = Double.compare(a, b);
        } else {
            cmp = actual.compareTo(expected);
        }
        String op = step.conditionOp() == null ? "=" : step.conditionOp();
        switch (op) {
            case ">":
                return cmp > 0;
            case ">=":
                return cmp >= 0;
            case "<":
                return cmp < 0;
            case "<=":
                return cmp <= 0;
            case "!=":
                return cmp != 0;
            default:
                return cmp == 0;
        }
    }

    private static Double number(String text) {
        String t = text.trim();
        if (t.isEmpty()) {
            return null;
        }
        for (int i = 0; i < t.length(); i++) {
            char c = t.charAt(i);
            if (!(c >= '0' && c <= '9' || c == '.' || c == '-' && i == 0)) {
                return null;
            }
        }
        try {
            return Double.valueOf(t);
        } catch (NumberFormatException notANumber) {
            return null;
        }
    }

    /// Whether `user` is who `assignee` names: `user:<name>`, `role:<role>` (a role
    /// `user` holds) or `group:<name>` (a SCIM-provisioned group `user` is in).
    public static boolean isAssignee(String assignee, String user, Predicate<String> hasRole,
            Predicate<String> inGroup) {
        if (assignee == null || user == null) {
            return false;
        }
        if (assignee.startsWith("user:")) {
            return assignee.substring(5).equals(user);
        }
        if (assignee.startsWith("role:")) {
            return hasRole.test(assignee.substring(5));
        }
        if (assignee.startsWith("group:")) {
            return inGroup.test(assignee.substring(6));
        }
        return assignee.equals(user);
    }

    /// `name=value` lines as a map; a line with no `=` is ignored.
    public static Map<String, String> fields(String text) {
        Map<String, String> out = new HashMap<>();
        if (text == null) {
            return out;
        }
        for (String line : lines(text)) {
            int eq = line.indexOf('=');
            if (eq > 0) {
                out.put(line.substring(0, eq).trim(), line.substring(eq + 1).trim());
            }
        }
        return out;
    }

    /// Steps as stored: one per line, six tab separated fields.
    public static String encode(List<WorkflowStepDto> steps) {
        StringBuilder out = new StringBuilder();
        for (WorkflowStepDto s : steps) {
            out.append(clean(s.name())).append('\t').append(clean(s.assignee())).append('\t')
                    .append(clean(s.conditionField())).append('\t').append(clean(s.conditionOp())).append('\t')
                    .append(clean(s.conditionValue())).append('\t').append(s.dueHours()).append('\n');
        }
        return out.toString();
    }

    /// The steps [#encode] wrote.
    public static List<WorkflowStepDto> decode(String text) {
        List<WorkflowStepDto> out = new ArrayList<>();
        for (String line : lines(text)) {
            List<String> f = new ArrayList<>();
            int at = 0;
            while (true) {
                int tab = line.indexOf('\t', at);
                if (tab < 0) {
                    f.add(line.substring(at));
                    break;
                }
                f.add(line.substring(at, tab));
                at = tab + 1;
            }
            if (f.size() == 6) {
                int due = 0;
                try {
                    due = Integer.parseInt(f.get(5));
                } catch (NumberFormatException bad) {
                    due = 0;
                }
                out.add(new WorkflowStepDto(f.get(0), f.get(1), f.get(2), f.get(3), f.get(4), due));
            }
        }
        return out;
    }

    private static String clean(String s) {
        if (s == null) {
            return "";
        }
        StringBuilder out = new StringBuilder(s.length());
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            out.append(c == '\t' || c == '\n' || c == '\r' ? ' ' : c);
        }
        return out.toString();
    }

    private static List<String> lines(String text) {
        List<String> out = new ArrayList<>();
        int at = 0;
        while (at < text.length()) {
            int nl = text.indexOf('\n', at);
            if (nl < 0) {
                nl = text.length();
            }
            String line = text.substring(at, nl);
            if (line.endsWith("\r")) {
                line = line.substring(0, line.length() - 1);
            }
            if (!line.isEmpty()) {
                out.add(line);
            }
            at = nl + 1;
        }
        return out;
    }
}
