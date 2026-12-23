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

import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/// The rules of one stylesheet, read only as far as telling which rule changed and which
/// UIIDs it styles. The CSS compiler is the judge of what a stylesheet means; this must
/// also read a base revision's file that today's compiler could refuse.
final class Css {
    /// One selector's declarations.
    static final class Rule {
        final String selector;
        /// The media queries around it, `dark` for the dark mode; empty when there are none.
        final String media;
        final boolean dark;
        private final int line;
        final Map<String, String> declarations = new LinkedHashMap<String, String>();
        /// Where each declaration is: a selector can come up again further down.
        private final Map<String, Integer> lines = new HashMap<String, Integer>();

        Rule(String selector, String media, int line) {
            this.selector = selector;
            this.media = media;
            this.dark = media.contains("dark");
            this.line = line;
        }

        String key() {
            return (media.length() == 0 ? "" : media + " ") + selector;
        }

        /// The line of the block that declares `property`, or of the first one.
        int line(String property) {
            Integer at = lines.get(property);
            return at == null ? line : at.intValue();
        }

        /// The UIID the selector styles, or null for `:root`, `#Constants` and at-rules.
        String uiid() {
            int end = 0;
            while (end < selector.length() && (Character.isLetterOrDigit(selector.charAt(end))
                    || selector.charAt(end) == '_' || selector.charAt(end) == '-' || selector.charAt(end) == '*')) {
                end++;
            }
            return end == 0 ? null : selector.substring(0, end);
        }

        /// `pressed`, `selected`, `disabled`, or empty for the normal state.
        String state() {
            int dot = selector.indexOf('.');
            return dot < 0 ? "" : selector.substring(dot + 1).trim();
        }
    }

    /// A rule that differs between two versions of a stylesheet.
    static final class RuleChange {
        final Rule rule;
        final boolean removed;
        final Set<String> properties = new java.util.TreeSet<String>();
        /// Every UIID the change reaches: the rule's own, and those of rules that use a
        /// variable it sets or derive from it. `*` is all of them.
        final Set<String> uiids = new HashSet<String>();

        RuleChange(Rule rule, boolean removed) {
            this.rule = rule;
            this.removed = removed;
        }

        /// The edited property that can have done what `c` says, or null. Of an area that is only
        /// painted differently nothing is known, so any can.
        String behind(Change c) {
            for (String p : properties) {
                if (Change.PAINTED.equals(c.kind) || c.hasProperty(reportedAs(p))) {
                    return p;
                }
            }
            return null;
        }

        /// What a capture can show of a CSS property, by the names `FormDiff` has for it. A
        /// colour never moves anything: a button that is also taller has another cause.
        private static String[] reportedAs(String p) {
            if ("color".equals(p)) {
                // An icon font's glyph has the colour of the words.
                return new String[]{"fg", "icon"};
            }
            for (String prefix : new String[]{"font", "padding", "margin"}) {
                if (p.startsWith(prefix)) {
                    return new String[]{prefix, "size", "position"};
                }
            }
            if (p.startsWith("text-align")) {
                return new String[]{"align"};
            }
            if (p.startsWith("text-decoration")) {
                return new String[]{"decoration"};
            }
            if ("opacity".equals(p) || "background-color".equals(p)) {
                return new String[]{"opacity".equals(p) ? p : "bg"};
            }
            if (p.startsWith("background") || p.startsWith("cn1-background")) {
                // `background: cn1-pill-border` sets a border.
                return new String[]{"bg", "bg-image", "border"};
            }
            if (p.startsWith("border") || p.startsWith("box-shadow")) {
                return new String[]{"border", "size", "position"};
            }
            // A variable, a derived style, or a property of our own: any of them.
            return new String[]{"fg", "bg", "bg-image", "border", "font", "padding", "margin", "align", "opacity",
                    "decoration", "icon", "size", "position"};
        }
    }

    final Map<String, Rule> rules = new LinkedHashMap<String, Rule>();

    static Css parse(String text) {
        Css css = new Css();
        css.block(blank(text), 0, "");
        return css;
    }

    /// Comments replaced by spaces, so offsets still give line numbers.
    private static String blank(String text) {
        StringBuilder b = new StringBuilder(text);
        int from = 0;
        while ((from = b.indexOf("/*", from)) >= 0) {
            int end = b.indexOf("*/", from + 2);
            end = end < 0 ? b.length() : end + 2;
            for (int i = from; i < end; i++) {
                if (b.charAt(i) != '\n') {
                    b.setCharAt(i, ' ');
                }
            }
            from = end;
        }
        return b.toString();
    }

    /// Reads rules from `pos` to the end of the enclosing block; returns the offset after it.
    private int block(String s, int pos, String media) {
        int start = pos;
        int i = pos;
        while (i < s.length()) {
            char c = s.charAt(i);
            if (c == ';') {
                start = ++i;
            } else if (c == '}') {
                return i + 1;
            } else if (c == '{') {
                String head = s.substring(start, i).trim();
                int line = lineOf(s, start);
                if (head.startsWith("@media")) {
                    i = block(s, i + 1, (media + " " + query(head)).trim());
                } else {
                    int end = endOf(s, i + 1);
                    rule(head, s.substring(i + 1, end), media, line);
                    i = Math.min(s.length(), end + 1);
                }
                start = i;
            } else {
                i++;
            }
        }
        return i;
    }

    /// `platform-and` of `@media platform-and`, and `dark` of the query for the dark mode.
    private static String query(String head) {
        String q = head.substring("@media".length()).trim().replaceAll("\\s+", " ");
        return q.matches("\\(\\s*prefers-color-scheme\\s*:\\s*dark\\s*\\)") ? "dark" : q;
    }

    /// Where the rule that begins at `from` ends. A brace in quotes ends none, unless the quote is never closed.
    private static int endOf(String s, int from) {
        char quote = 0;
        for (int i = from; i < s.length(); i++) {
            char c = s.charAt(i);
            if (c == '\\') {
                i++;
            } else if (quote != 0) {
                quote = c == quote ? 0 : quote;
            } else if (c == '"' || c == '\'') {
                quote = c;
            } else if (c == '}') {
                return i;
            }
        }
        int end = s.indexOf('}', from);
        return end < 0 ? s.length() : end;
    }

    /// The line of the first character of the head, past the blank space before it.
    private static int lineOf(String s, int start) {
        int at = start;
        while (at < s.length() && Character.isWhitespace(s.charAt(at))) {
            at++;
        }
        int line = 1;
        for (int i = 0; i < at; i++) {
            if (s.charAt(i) == '\n') {
                line++;
            }
        }
        return line;
    }

    private void rule(String head, String body, String media, int line) {
        for (String one : head.split(",")) {
            String selector = one.trim().replaceAll("\\s+", " ");
            if (selector.length() == 0) {
                continue;
            }
            Rule r = new Rule(selector, media, line);
            Rule earlier = rules.get(r.key());
            if (earlier == null) {
                rules.put(r.key(), r);
            } else {
                r = earlier;
            }
            for (String d : declarations(body)) {
                int colon = d.indexOf(':');
                if (colon > 0) {
                    String property = d.substring(0, colon).trim();
                    r.declarations.put(property, d.substring(colon + 1).trim().replaceAll("\\s+", " "));
                    r.lines.put(property, Integer.valueOf(line));
                }
            }
        }
    }

    /// The declarations of a rule. A semicolon in quotes or brackets ends none of them: the data
    /// of an embedded picture comes after one.
    private static List<String> declarations(String body) {
        List<String> out = new ArrayList<String>();
        int start = 0;
        int depth = 0;
        char quote = 0;
        for (int i = 0; i < body.length(); i++) {
            char c = body.charAt(i);
            if (c == '\\') {
                i++;
            } else if (quote != 0) {
                quote = c == quote ? 0 : quote;
            } else if (c == '"' || c == '\'') {
                quote = c;
            } else if (c == '(') {
                depth++;
            } else if (c == ')') {
                depth--;
            } else if (c == ';' && depth <= 0) {
                out.add(body.substring(start, i));
                start = i + 1;
            }
        }
        out.add(body.substring(start));
        return out;
    }

    /// What differs from `before` to this stylesheet, with every UIID each change reaches.
    List<RuleChange> changesSince(Css before) {
        List<RuleChange> out = new ArrayList<RuleChange>();
        for (Rule r : rules.values()) {
            Rule old = before.rules.get(r.key());
            RuleChange c = new RuleChange(r, false);
            Set<String> names = new HashSet<String>(r.declarations.keySet());
            if (old != null) {
                names.addAll(old.declarations.keySet());
            }
            for (String p : names) {
                String was = old == null ? null : old.declarations.get(p);
                String is = r.declarations.get(p);
                if (was == null ? is != null : !was.equals(is)) {
                    c.properties.add(p);
                }
            }
            if (!c.properties.isEmpty()) {
                reach(c, this);
                out.add(c);
            }
        }
        for (Rule r : before.rules.values()) {
            if (!rules.containsKey(r.key())) {
                RuleChange c = new RuleChange(r, true);
                c.properties.addAll(r.declarations.keySet());
                reach(c, before);
                out.add(c);
            }
        }
        return out;
    }

    private static void reach(RuleChange c, Css sheet) {
        if (c.rule.uiid() != null) {
            c.uiids.add(c.rule.uiid());
        }
        Set<String> variables = new HashSet<String>();
        for (String p : c.properties) {
            if (p.startsWith("--")) {
                variables.add(p);
            }
        }
        boolean more = true;
        while (more) {
            more = false;
            for (Rule r : sheet.rules.values()) {
                for (Map.Entry<String, String> d : r.declarations.entrySet()) {
                    if (d.getKey().startsWith("--")) {
                        if (uses(d.getValue(), variables) && variables.add(d.getKey())) {
                            more = true;
                        }
                    } else if (r.uiid() != null && !c.uiids.contains(r.uiid())
                            && ("cn1-derive".equals(d.getKey()) && c.uiids.contains(d.getValue())
                            || uses(d.getValue(), variables))) {
                        c.uiids.add(r.uiid());
                        more = true;
                    }
                }
            }
        }
    }

    private static boolean uses(String value, Set<String> variables) {
        if (variables.isEmpty() || !value.contains("var(")) {
            return false;
        }
        for (String token : Arrays.asList(value.split("[^A-Za-z0-9_-]+"))) {
            if (variables.contains(token)) {
                return true;
            }
        }
        return false;
    }
}
