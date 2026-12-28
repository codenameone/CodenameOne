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
package com.codename1.appadvisor;

import com.codename1.components.SpanLabel;
import com.codename1.ui.Button;
import com.codename1.ui.CN;
import com.codename1.ui.Component;
import com.codename1.ui.Container;
import com.codename1.ui.FontImage;
import com.codename1.ui.Label;
import com.codename1.ui.layouts.BorderLayout;
import com.codename1.ui.layouts.BoxLayout;
import com.codename1.ui.layouts.FlowLayout;
import com.codename1.ui.layouts.GridLayout;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/// Builds each view from the report.
final class Views {
    /// Every outcome with its word and its icon, worst first. The UIIDs end with the outcome.
    private static final String[] OUTCOMES = {"BLOCKER", "WARNING", "NOTE", "NOT_CHECKED", "PASS", "NOT_APPLICABLE"};
    private static final String[] WORDS = {"Blocker", "Warning", "Note", "Not checked", "Passed", "Not applicable"};
    private static final String[] PLURALS = {"blockers", "warnings", "notes", "not checked", "passed", "do not apply"};
    private static final char[] ICONS = {FontImage.MATERIAL_CANCEL, FontImage.MATERIAL_WARNING, FontImage.MATERIAL_INFO,
        FontImage.MATERIAL_HELP, FontImage.MATERIAL_CHECK_CIRCLE, FontImage.MATERIAL_REMOVE_CIRCLE_OUTLINE};
    /// How many findings the overview lists.
    private static final int FIRST = 6;
    /// How many reasons a permission lists before it offers the rest.
    private static final int REASONS = 5;

    private Views() {
    }

    // ------------------------------------------------------------------ overview

    static Component overview(AppAdvisor app, Map<String, Object> r) {
        Container body = body();
        Map<String, Object> counts = Data.map(r, "counts");
        Container tiles = new Container(new GridLayout(1, 4));
        for (String o : new String[] {"BLOCKER", "WARNING", "PASS", "NOT_CHECKED"}) {
            tiles.add(tile(app, o, Data.i(counts, o, 0)));
        }
        body.add(tiles);
        body.add(new Label("Platforms and stores", "StudioHeading"));
        Container cards = new Container(new GridLayout(2, 4));
        for (Map<String, Object> t : Data.maps(r, "targets")) {
            cards.add(targetCard(app, t));
        }
        body.add(cards);
        List<Map<String, Object>> open = new ArrayList<Map<String, Object>>();
        for (String o : new String[] {"BLOCKER", "WARNING", "NOTE"}) {
            for (Map<String, Object> c : Data.maps(r, "checks")) {
                if (o.equals(Data.s(c, "outcome")) && Data.s(c, "accepted") == null) {
                    open.add(c);
                }
            }
        }
        body.add(new Label("Fix first", "StudioHeading"));
        if (open.isEmpty()) {
            body.add(new Label("Nothing is open. Go through the list under Confirm yourself before you submit.",
                    "StudioSubtle"));
        }
        for (int i = 0; i < open.size() && i < FIRST; i++) {
            body.add(check(app, open.get(i)));
        }
        if (open.size() > FIRST) {
            body.add(FlowLayout.encloseIn(link("All " + open.size() + " findings", "StudioLink",
                    () -> app.show("rules", "open"))));
        }
        return page(Data.s(r, "name", ""), Data.s(r, "package", "") + ". " + counts(r) + '.', null, body);
    }

    private static Component tile(AppAdvisor app, String outcome, int count) {
        Container c = new Container(BoxLayout.y(), "StudioCard");
        c.add(BorderLayout.west(icon(count == 0 && !"PASS".equals(outcome) ? "NOT_APPLICABLE" : outcome))
                .add(BorderLayout.CENTER, new Label(String.valueOf(count), "StudioStatValue")));
        Button b = link(WORDS[index(outcome)], "StudioLink", () -> app.show("rules", outcome));
        c.add(FlowLayout.encloseIn(b));
        c.setLeadComponent(b);
        return c;
    }

    private static Component targetCard(AppAdvisor app, Map<String, Object> t) {
        final String id = Data.s(t, "id", "");
        boolean active = Data.b(t, "active");
        Container c = new Container(BoxLayout.y(), "StudioCard");
        c.add(BorderLayout.west(icon(active ? Data.s(t, "verdict", "PASS") : "NOT_APPLICABLE"))
                .add(BorderLayout.CENTER, new Label(Data.s(t, "label", id), "StudioRule")));
        c.add(new SpanLabel(Data.s(t, "store", ""), "StudioSubject"));
        int blockers = Data.i(t, "BLOCKER", 0);
        int warnings = Data.i(t, "WARNING", 0);
        String text = blockers + (blockers == 1 ? " blocker, " : " blockers, ") + warnings
                + (warnings == 1 ? " warning, " : " warnings, ") + Data.i(t, "PASS", 0) + " passed";
        c.add(new SpanLabel(active ? text : "This project does not build for it", "StudioSubject"));
        Button b = link("Show the rules", "StudioLink", () -> app.show("rules", id));
        c.add(FlowLayout.encloseIn(b));
        c.setLeadComponent(b);
        return c;
    }

    /// `2 blockers, 1 warning, 40 passed`.
    static String counts(Map<String, Object> r) {
        Map<String, Object> counts = Data.map(r, "counts");
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < 5; i++) {
            int n = Data.i(counts, OUTCOMES[i], 0);
            sb.append(sb.length() == 0 ? "" : ", ").append(n).append(' ')
                    .append(n == 1 && i < 3 ? Data.asciiLower(WORDS[i]) : PLURALS[i]);
        }
        int accepted = Data.i(counts, "ACCEPTED", 0);
        return accepted == 0 ? sb.toString() : sb + ", " + accepted + " accepted";
    }

    // ------------------------------------------------------------------ permissions

    static Component permissions(AppAdvisor app, Map<String, Object> r, String target) {
        List<Map<String, Object>> all = Data.maps(r, "permissions");
        Container filters = new Container(new FlowLayout());
        filters.add(filter(app, "permissions", "All", "", target));
        Container body = body();
        for (Map<String, Object> t : Data.maps(r, "targets")) {
            String id = Data.s(t, "id", "");
            List<Map<String, Object>> mine = new ArrayList<Map<String, Object>>();
            for (Map<String, Object> p : all) {
                if (id.equals(Data.s(p, "target"))) {
                    mine.add(p);
                }
            }
            boolean chosen = target.equals(id);
            if (mine.isEmpty() && !chosen) {
                continue;
            }
            filters.add(filter(app, "permissions", Data.s(t, "label", id), id, target));
            if (target.length() > 0 && !chosen) {
                continue;
            }
            body.add(new Label(Data.s(t, "label", id), "StudioHeading"));
            if (mine.isEmpty()) {
                text(body, Data.b(t, "active") ? "The application asks for nothing here."
                        : "This project does not build for it.", "StudioHint");
            }
            for (String level : new String[] {"RESTRICTED", "PROMPT", "UNKNOWN", "NORMAL"}) {
                for (Map<String, Object> p : mine) {
                    if (level.equals(Data.s(p, "level"))) {
                        body.add(permission(app, p));
                    }
                }
            }
        }
        if (all.isEmpty() && target.length() == 0) {
            text(body, "The application asks for nothing on any platform.", "StudioHint");
        }
        return page("Permissions", "What the application asks for on each platform, and what in it is the reason.",
                filters, body);
    }

    private static Component permission(AppAdvisor app, Map<String, Object> p) {
        String level = Data.s(p, "level", "NORMAL");
        Container row = new Container(BoxLayout.y(), "StudioRow");
        Container head = new Container(new FlowLayout(Component.LEFT, Component.CENTER));
        head.add(new Label("RESTRICTED".equals(level) ? "The store reviews it" : "PROMPT".equals(level) ? "Asks the user"
                : "UNKNOWN".equals(level) ? "Unknown" : "Granted without asking", "AdvisorLevel" + level));
        head.add(new Label(Data.s(p, "name", ""), "StudioRule"));
        head.add(new Label(Data.s(p, "kind", ""), "StudioSubject"));
        row.add(head);
        text(row, Data.s(p, "danger"), "StudioMessage");
        String detail = Data.s(p, "detail");
        text(row, detail != null && "Prompt".equals(Data.s(p, "kind")) ? "The user reads: " + detail : detail, "StudioHint");
        List<Map<String, Object>> reasons = Data.maps(p, "reasons");
        if (reasons.isEmpty()) {
            text(row, "Every build has it.", "StudioHint");
        } else {
            Container why = new Container(new FlowLayout(Component.LEFT, Component.CENTER));
            why.add(new Label("Because of", "AdvisorWhy"));
            because(app, why, places(reasons), REASONS);
            row.add(why);
        }
        text(row, Data.s(p, "advice"), "StudioHint");
        return row;
    }

    /// What each reason reads as, and its place: those with a line to show come first, and two that
    /// read the same are one.
    private static Map<String, String> places(List<Map<String, Object>> reasons) {
        Map<String, String> out = new LinkedHashMap<String, String>();
        for (int pass = 0; pass < 2; pass++) {
            for (Map<String, Object> reason : reasons) {
                String where = Data.s(reason, "where", "");
                String title = Data.s(reason, "text", "") + (where.length() == 0 ? "" : ", " + shortPlace(where));
                if (isSource(where) == (pass == 0)) {
                    // Two files of one name: the second says which it is.
                    boolean taken = out.containsKey(title) && !where.equals(out.get(title));
                    out.put(taken ? Data.s(reason, "text", "") + ", " + where : title, where);
                }
            }
        }
        return out;
    }

    private static void because(AppAdvisor app, Container why, Map<String, String> places, int most) {
        int shown = 0;
        // One more is as long as the button that would hide it.
        int limit = places.size() <= most + 1 ? places.size() : most;
        for (Map.Entry<String, String> e : places.entrySet()) {
            if (shown++ == limit) {
                Button more = new Button("and " + (places.size() - limit) + " more", "StudioLink");
                more.addActionListener(ev -> {
                    while (why.getComponentCount() > 1) {
                        why.removeComponent(why.getComponentAt(1));
                    }
                    because(app, why, places, places.size());
                    why.getComponentForm().revalidate();
                });
                why.add(more);
                return;
            }
            why.add(isSource(e.getValue()) ? place(e.getKey(), e.getValue()) : new Label(e.getKey(), "AdvisorPlace"));
        }
    }

    // ------------------------------------------------------------------ hints

    static Component hints(AppAdvisor app, Map<String, Object> r, String target) {
        Container filters = new Container(new FlowLayout());
        filters.add(filter(app, "hints", "All", "", target));
        filters.add(filter(app, "hints", "With a finding", "open", target));
        Container body = body();
        int shown = 0;
        for (String o : OUTCOMES) {
            for (Map<String, Object> h : Data.maps(r, "hints")) {
                if (o.equals(Data.s(h, "outcome")) && ("open".equals(target) ? isFinding(o)
                        : target.length() == 0 || target.equals(Data.s(h, "name")))) {
                    body.add(hint(app, r, h));
                    shown++;
                }
            }
        }
        if (shown == 0) {
            body.add(new Label(target.length() == 0 ? "The project sets no build hint."
                    : "open".equals(target) ? "No build hint has a finding." : target + " is not set.",
                    "StudioSubtle"));
        }
        return page("Build hints", "Every hint in effect, with where it is set and what it risks.", filters, body);
    }

    private static Component hint(AppAdvisor app, Map<String, Object> r, Map<String, Object> h) {
        String name = Data.s(h, "name", "");
        Container row = new Container(new BorderLayout(), "StudioRow");
        row.add(BorderLayout.WEST, top(icon(Data.s(h, "outcome", "PASS"))));
        Container text = new Container(BoxLayout.y());
        Container head = new Container(new FlowLayout(Component.LEFT, Component.CENTER));
        head.add(new Label(name, "StudioRule"));
        head.add(place(shortPlace(Data.s(h, "where", "")), Data.s(h, "where", "")));
        text.add(head);
        text(text, Data.s(h, "value"), "AdvisorValue");
        text(text, Data.s(h, "message"), "StudioMessage");
        text(text, Data.s(h, "doc"), "StudioHint");
        for (Map<String, Object> c : Data.maps(r, "checks")) {
            Map<String, Object> fix = Data.map(c, "fix");
            if (fix != null && name.equals(Data.s(fix, "hint")) && Data.s(c, "accepted") == null) {
                text.add(actions(app, c));
                break;
            }
        }
        row.add(BorderLayout.CENTER, text);
        return row;
    }

    // ------------------------------------------------------------------ rules

    static Component rules(AppAdvisor app, Map<String, Object> r, String target) {
        Container filters = new Container(new FlowLayout());
        filters.add(filter(app, "rules", "All", "", target));
        filters.add(filter(app, "rules", "Open", "open", target));
        for (int i = 0; i < OUTCOMES.length; i++) {
            filters.add(filter(app, "rules", WORDS[i], OUTCOMES[i], target));
        }
        if (Data.i(Data.map(r, "counts"), "ACCEPTED", 0) > 0) {
            filters.add(filter(app, "rules", "Accepted", "ACCEPTED", target));
        }
        String title = "Store rules";
        for (Map<String, Object> t : Data.maps(r, "targets")) {
            if (target.equals(Data.s(t, "id"))) {
                title = "Rules for " + Data.s(t, "label");
            }
        }
        Container body = body();
        String area = null;
        for (Map<String, Object> c : Data.maps(r, "checks")) {
            if (!matches(c, target)) {
                continue;
            }
            if (!Data.s(c, "area", "").equals(area)) {
                area = Data.s(c, "area", "");
                body.add(new Label(area, "StudioHeading"));
            }
            body.add(check(app, c));
        }
        if (area == null) {
            body.add(new Label("No rule is in this list.", "StudioSubtle"));
        }
        return page(title, "Every rule that was checked, with what was read to answer it.", filters, body);
    }

    /// Whether a row is in the list `target` names: `open`, an outcome, a platform, an area or a rule.
    static boolean matches(Map<String, Object> c, String target) {
        String outcome = Data.s(c, "outcome", "");
        if ("open".equals(target)) {
            return isFinding(outcome) && Data.s(c, "accepted") == null;
        }
        // A finding that was accepted counts as accepted and as nothing else, as in the report's counts.
        if ("ACCEPTED".equals(target)) {
            return Data.s(c, "accepted") != null;
        }
        if (target.equals(outcome)) {
            return Data.s(c, "accepted") == null;
        }
        return target.length() == 0 || target.equals(Data.s(c, "area"))
                || target.equals(Data.s(c, "id")) || Data.strings(c, "targets").contains(target);
    }

    /// Why a view has nothing to show for `target`, or null when it has. Left unsaid, a misspelled
    /// one is an empty list, which reads as a review without a finding.
    static String unknown(Map<String, Object> r, String view, String target) {
        if (target.length() == 0 || "overview".equals(view) || "manual".equals(view)) {
            return null;
        }
        List<String> known = new ArrayList<String>();
        if ("hints".equals(view)) {
            known.add("open");
            for (Map<String, Object> h : Data.maps(r, "hints")) {
                known.add(Data.s(h, "name", ""));
            }
            return known.contains(target) ? null : target + " is not a build hint this project sets.";
        }
        for (Map<String, Object> t : Data.maps(r, "targets")) {
            known.add(Data.s(t, "id", ""));
        }
        if ("rules".equals(view)) {
            known.add("open");
            known.add("ACCEPTED");
            for (String o : OUTCOMES) {
                known.add(o);
            }
            for (Map<String, Object> c : Data.maps(r, "checks")) {
                known.add(Data.s(c, "area", ""));
                known.add(Data.s(c, "id", ""));
            }
        }
        return known.contains(target) ? null : "There is no " + target
                + ("rules".equals(view) ? ": use open, ACCEPTED, an outcome, a platform, an area or a rule id"
                : ": use a platform such as IOS or ANDROID");
    }

    /// One rule: its mark, what it says, what was found and what can be done.
    private static Component check(AppAdvisor app, Map<String, Object> c) {
        String outcome = Data.s(c, "outcome", "PASS");
        String accepted = Data.s(c, "accepted");
        Container row = new Container(new BorderLayout(), "StudioRow");
        row.add(BorderLayout.WEST, top(icon(accepted == null ? outcome : "NOT_APPLICABLE")));
        Container text = new Container(BoxLayout.y());
        // A rule is named by what is true when it passes, so what is wrong is what a finding says first.
        if (isFinding(outcome)) {
            text(text, Data.s(c, "message"), "AdvisorTitle");
        } else {
            text(text, Data.s(c, "title"), "AdvisorTitle");
            text(text, Data.s(c, "message"), "StudioMessage");
        }
        if (accepted != null) {
            text(text, "Accepted: " + accepted, "StudioHint");
        } else if (isFinding(outcome) || "NOT_CHECKED".equals(outcome)) {
            text(text, Data.s(c, "advice"), "StudioHint");
        }
        Container foot = new Container(new FlowLayout(Component.LEFT, Component.CENTER));
        foot.add(new Label(Data.s(c, "id", ""), "AdvisorId"));
        final String policy = Data.s(c, "policy", "");
        if (policy.startsWith("https://")) {
            foot.add(link("Google Play policy", "StudioLink", () -> CN.execute(policy)));
        } else if (policy.length() > 0) {
            foot.add(link(policy, "StudioLink", () -> CN.execute("https://developer.apple.com/app-store/review/guidelines/#" + section(policy))));
        }
        String where = Data.s(c, "where", "");
        Map<String, Object> change = Data.map(c, "change");
        if (change != null && accepted == null) {
            text.add(change(change));
        }
        // The cause, when the change is made somewhere else.
        if (where.length() > 0 && (change == null || !where.equals(at(change)) && !where.equals(Data.s(change, "path")))) {
            foot.add(new Label(change == null ? "In" : "Because of", "AdvisorWhy"));
            foot.add(place(shortPlace(where), where));
        }
        text.add(foot);
        if (accepted == null && isFinding(outcome)) {
            text.add(actions(app, c));
        }
        row.add(BorderLayout.CENTER, text);
        return row;
    }

    /// `5.1.1` of `Apple 5.1.1(iv)`: the part of the guidelines the link opens at.
    private static String section(String policy) {
        int end = policy.indexOf('(');
        return policy.substring(policy.lastIndexOf(' ') + 1, end < 0 ? policy.length() : end);
    }

    private static String at(Map<String, Object> change) {
        int line = Data.i(change, "line", 0);
        return Data.s(change, "path", "") + (line > 0 ? ":" + line : "");
    }

    /// The file the change goes to with the line as it is now, or with the one to add. All of it is
    /// one button that opens the file there.
    private static Component change(Map<String, Object> change) {
        final String path = Data.s(change, "path", "");
        final int line = Data.i(change, "line", 0);
        boolean there = Data.b(change, "there");
        String text = Data.s(change, "text", "");
        Container c = new Container(BoxLayout.y(), "AdvisorChange");
        Button b = link(there ? at(change) : line > 0 ? "Add to " + path : "Make " + path, "StudioLink",
                () -> Changes.open(path, line));
        c.add(b);
        if (text.length() > 0) {
            c.add(new Label(there ? line + "  " + text : "+ " + text, there ? "AdvisorCodeOn" : "AdvisorAdded"));
        }
        c.setLeadComponent(b);
        return c;
    }

    private static Component actions(AppAdvisor app, Map<String, Object> c) {
        Container buttons = new Container(new FlowLayout());
        Map<String, Object> change = Data.map(c, "change");
        if (change != null) {
            final String path = Data.s(change, "path", "");
            final int line = Data.i(change, "line", 0);
            buttons.add(link(Data.b(change, "there") || line > 0 ? "Open " + shortPlace(at(change)) : "Make the file",
                    "AdvisorAction", () -> Changes.open(path, line)));
        }
        Map<String, Object> fix = Data.map(c, "fix");
        if (fix != null) {
            final String hint = Data.s(fix, "hint");
            final String value = Data.s(fix, "value");
            boolean needsText = Data.b(fix, "needsText");
            buttons.add(link(needsText ? "Write the text..." : value == null ? "Remove the hint..." : "Set the hint...",
                    "AdvisorAction", () -> Changes.fix(app, hint, value, needsText)));
        }
        buttons.add(link("Accept...", "AdvisorAction", () -> Changes.accept(app, c)));
        return buttons;
    }

    // ------------------------------------------------------------------ manual

    static Component manual(Map<String, Object> r) {
        Container body = body();
        for (String item : Data.strings(r, "manual")) {
            Container row = new Container(new BorderLayout(), "StudioRow");
            row.add(BorderLayout.WEST, top(icon("NOT_CHECKED")));
            row.add(BorderLayout.CENTER, new SpanLabel(item, "StudioMessage"));
            body.add(row);
        }
        return page("Confirm yourself", "Answers in the store consoles, accounts and pictures. No tool can read them, so "
                + "none of these counts as passed.", null, body);
    }

    // ------------------------------------------------------------------ parts

    private static boolean isFinding(String outcome) {
        return index(outcome) < 3;
    }

    private static int index(String outcome) {
        for (int i = 0; i < OUTCOMES.length; i++) {
            if (OUTCOMES[i].equals(outcome)) {
                return i;
            }
        }
        return OUTCOMES.length - 1;
    }

    private static Label icon(String outcome) {
        int i = index(outcome);
        Label l = new Label("", "AdvisorIcon" + OUTCOMES[i]);
        FontImage.setMaterialIcon(l, ICONS[i], 4.2f);
        l.setAccessibilityText(WORDS[i]);
        return l;
    }

    private static Component top(Component c) {
        return BorderLayout.north(c);
    }

    /// The part of a view that scrolls.
    static final class Body extends Container {
        Body() {
            super(BoxLayout.y(), "StudioBody");
            setScrollableY(true);
        }

        /// Goes back to where the same list was before it was made again.
        void scrollBack(int y) {
            setScrollY(Math.max(0, Math.min(y, getScrollDimension().getHeight() - getHeight())));
        }
    }

    private static Container body() {
        return new Body();
    }

    private static Component page(String title, String subtitle, Component filters, Container body) {
        Container head = new Container(BoxLayout.y(), "StudioHeader");
        head.add(new Label(title, "StudioTitle"));
        head.add(new SpanLabel(subtitle, "StudioSubtle"));
        if (filters != null) {
            head.add(filters);
        }
        return BorderLayout.north(head).add(BorderLayout.CENTER, body);
    }

    private static void text(Container to, String s, String uiid) {
        if (s != null && s.trim().length() > 0) {
            to.add(new SpanLabel(s, uiid));
        }
    }

    private static Button filter(AppAdvisor app, String view, String title, String target, String on) {
        return link(title, target.equals(on) ? "StudioToolOn" : "StudioTool", () -> app.show(view, target));
    }

    private static Button link(String title, String uiid, Runnable r) {
        Button b = new Button(title, uiid);
        b.addActionListener(e -> r.run());
        return b;
    }

    /// A place in the project: a link that opens it when it has a line.
    private static Component place(String title, final String where) {
        return isSource(where) ? link(title, "StudioLink", () -> Changes.open(where.substring(0, where.lastIndexOf(':')),
                Integer.parseInt(where.substring(where.lastIndexOf(':') + 1)))) : new Label(title, "StudioSubject");
    }

    private static boolean isSource(String where) {
        int colon = where.lastIndexOf(':');
        if (colon < 1 || colon + 1 == where.length()) {
            return false;
        }
        for (int i = colon + 1; i < where.length(); i++) {
            if (where.charAt(i) < '0' || where.charAt(i) > '9') {
                return false;
            }
        }
        return true;
    }

    /// `Main.java:12` for the path the report has.
    private static String shortPlace(String where) {
        return isSource(where) || where.indexOf(' ') < 0 ? where.substring(where.lastIndexOf('/') + 1) : where;
    }
}
