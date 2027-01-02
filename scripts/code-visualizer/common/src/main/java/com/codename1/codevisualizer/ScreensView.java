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
package com.codename1.codevisualizer;

import com.codename1.components.InfiniteProgress;
import com.codename1.components.MultiButton;
import com.codename1.components.SpanLabel;
import com.codename1.components.SplitPane;
import com.codename1.io.JSONParser;
import com.codename1.io.Log;
import com.codename1.ui.Button;
import com.codename1.ui.CN;
import com.codename1.ui.Command;
import com.codename1.ui.Component;
import com.codename1.ui.Container;
import com.codename1.ui.Dialog;
import com.codename1.ui.FontImage;
import com.codename1.ui.Image;
import com.codename1.ui.Label;
import com.codename1.ui.TextArea;
import com.codename1.ui.TextField;
import com.codename1.ui.layouts.BorderLayout;
import com.codename1.ui.layouts.BoxLayout;
import com.codename1.ui.layouts.FlowLayout;
import com.codename1.ui.util.UITimer;
import java.io.IOException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.atomic.AtomicInteger;

/// The Screens view: every screen of the application the change touches, before and after.
/// The list is on the left, the two pictures in the middle, and on the right what changed on
/// the screen, which rule or class did it, and the verdicts.
///
/// It reads the report `cn1:ui-diff` writes and records verdicts in the same
/// `ui-review.jsonl`, so what a person decides here an agent sees from its shell, and the
/// other way round.
final class ScreensView {
    private static final String CHANGED = "changed";
    private static final String APPROVED = "approved";

    private final CodeVisualizer app;
    /// Kept from one screen to the next: whoever reviews the dark phone wants the next dark phone.
    private String mode = ScreenCompare.SIDE;
    private String variant;
    /// The kinds of changes outlined on the pictures. What only moved is not, to begin with: on a
    /// page that was laid out again that is nearly everything.
    private final Set<ScreenCompare.Kind> outlined = new HashSet<ScreenCompare.Kind>(Arrays.asList(
            ScreenCompare.Kind.NEW, ScreenCompare.Kind.REMOVED, ScreenCompare.Kind.CHANGED));
    /// The grid, the rulers and measuring, as they were last set.
    private final LayoutTools tools = new LayoutTools();
    private boolean running;

    ScreensView(CodeVisualizer app) {
        this.app = app;
    }

    void build(final Place p, final Screens.Callback cb) {
        final int mine = ++asked;
        if (running) {
            cb.ready(progress());
            return;
        }
        app.ask("ui screens", r -> {
            // Answers do not come in the order of the questions.
            if (mine != asked) {
                return;
            }
            if (Data.error(r) != null) {
                cb.ready(invite(Data.error(r)));
                return;
            }
            app.followScreens(Data.s(r, "sha", ""));
            List<Map<String, Object>> all = sorted(Data.maps(r, "screens"));
            Map<String, Object> shown = find(all, p.arg);
            if (shown == null && p.arg.length() > 0) {
                cb.failed("No screen or change " + p.arg + " in the last comparison");
                return;
            }
            if (shown == null) {
                for (Map<String, Object> s : all) {
                    if (isDifferent(s) && !isHidden(s)) {
                        shown = s;
                        break;
                    }
                }
            }
            if (shown == null) {
                p.title = "Screens";
                cb.ready(page(r, all, null, nothingLeft(all, Data.s(r, "note", ""))));
                return;
            }
            p.title = "Screen " + Data.s(shown, "name", "");
            final Map<String, Object> screen = shown;
            screen(mine, r, screen, p.arg, body -> cb.ready(page(r, all, screen, body)));
        });
    }

    // ------------------------------------------------------------------ the report

    private static boolean yes(Map<String, Object> m, String key) {
        return "true".equals(String.valueOf(m.get(key)));
    }

    static boolean isDifferent(Map<String, Object> s) {
        String state = Data.s(s, "state", "");
        return CHANGED.equals(state) || "added".equals(state) || "removed".equals(state);
    }

    /// Approved screens leave the list while the toolbar hides what is approved. Only here: the
    /// report and its command line always have them.
    private static boolean isHidden(Map<String, Object> s) {
        return Approvals.isHiding() && isDifferent(s) && APPROVED.equals(Data.s(s, "review"));
    }

    private static double fraction(Map<String, Object> screen) {
        double most = 0;
        for (Object shot : Data.map(screen, "shots").values()) {
            Object f = Data.map(shot).get("fraction");
            if (f instanceof Number) {
                most = Math.max(most, ((Number) f).doubleValue());
            }
        }
        return most;
    }

    private static int rank(Map<String, Object> s) {
        if (isDifferent(s)) {
            return APPROVED.equals(Data.s(s, "review")) ? 1 : 0;
        }
        String state = Data.s(s, "state", "");
        return "uncompared".equals(state) ? 2 : "unstable".equals(state) ? 3 : "uncovered".equals(state) ? 4 : 5;
    }

    /// What needs a decision first, and of those the screens that changed most.
    static List<Map<String, Object>> sorted(List<Map<String, Object>> screens) {
        List<Map<String, Object>> out = new ArrayList<Map<String, Object>>(screens);
        Collections.sort(out, new Comparator<Map<String, Object>>() {
            @Override
            public int compare(Map<String, Object> a, Map<String, Object> b) {
                int byRank = rank(a) - rank(b);
                return byRank != 0 ? byRank : Double.compare(fraction(b), fraction(a));
            }
        });
        return out;
    }

    /// The screen `name` names: by its name, the simple name of its class, or a change on it.
    private static Map<String, Object> find(List<Map<String, Object>> screens, String name) {
        for (Map<String, Object> s : screens) {
            if (name.equals(Data.s(s, "name"))) {
                return s;
            }
        }
        for (Map<String, Object> s : screens) {
            String cls = Data.s(s, "class", "");
            if (name.length() > 0 && (cls.equals(name) || cls.endsWith("." + name))) {
                return s;
            }
            for (Map<String, Object> c : Data.maps(s, "changes")) {
                if (name.equals(Data.s(c, "id"))) {
                    return s;
                }
            }
        }
        return null;
    }

    /// Whether a change has a line of its own: one that only follows from another is decided with
    /// that one, unless the two have come apart since.
    private static boolean isListed(Map<String, Object> change) {
        return Data.s(change, "follows") == null || yes(change, "apart");
    }

    private static String plural(int n, String what) {
        return n + " " + what + (n == 1 ? "" : "s");
    }

    // ------------------------------------------------------------------ running a comparison

    private Component invite(String why) {
        Container c = new Container(BoxLayout.y());
        c.setUIID("VizSummary");
        c.add(new Label("Screens", "VizSummaryTitle"));
        boolean has = CodeVisualizer.service().hasScreens();
        c.add(new SpanLabel(has ? "Compares every screen of the application as it is now with the "
                + "same screen at the base. The first comparison builds the base, which takes a few minutes; "
                + "later ones reuse it." : "This is not the root of a Codename One application, so there are no "
                + "screens to compare.", "VizSummaryLead"));
        if (has) {
            c.add(FlowLayout.encloseLeftMiddle(compareButton("Compare Screens", "VizPrimary")));
        }
        SpanLabel detail = new SpanLabel(why, "VizMeta");
        detail.setName("Why no screens");
        c.add(detail);
        c.setScrollableY(true);
        return c;
    }

    private Button compareButton(String text, String uiid) {
        Button b = new Button(text, uiid);
        b.setMaterialIcon(FontImage.MATERIAL_COMPARE, 3.5f);
        b.setName("Compare screens");
        b.setTooltip("Builds and captures the working tree, and the base when it has not been captured yet");
        b.addActionListener(e -> run());
        return b;
    }

    private void run() {
        if (running) {
            return;
        }
        running = true;
        app.reloadView();
        app.ask("ui run", r -> {
            running = false;
            Place p = app.current();
            if (Data.error(r) != null) {
                Log.p("Comparing the screens failed: " + Data.error(r));
            }
            if (p == null || !"screens".equals(p.kind)) {
                app.setStatusNote(Data.error(r) == null ? "The screens have been compared" : "Comparing the screens "
                        + "failed");
                return;
            }
            if (Data.error(r) != null) {
                app.showFailure(invite(Data.error(r)));
                return;
            }
            // The screen that was open may be gone from the new comparison.
            app.replace(find(Data.maps(r, "screens"), p.arg) == null ? new Place("screens", "", "Screens") : p);
        });
    }

    private Component progress() {
        final Label what = new Label("Starting", "VizSummaryLead");
        what.setName("Comparison progress");
        Container c = new Container(new BorderLayout(BorderLayout.CENTER_BEHAVIOR_CENTER_ABSOLUTE));
        final Container box = BoxLayout.encloseY(FlowLayout.encloseCenter(new InfiniteProgress()),
                FlowLayout.encloseCenter(what));
        c.add(BorderLayout.CENTER, box);
        final UITimer[] timer = new UITimer[1];
        timer[0] = UITimer.timer(400, true, app.form(), () -> {
            // The first tick can come before the view is on screen, so only the end stops it.
            if (!running) {
                timer[0].cancel();
                return;
            }
            String now = CodeVisualizer.service().progress();
            if (now != null && !now.equals(what.getText())) {
                what.setText(now);
                box.revalidate();
            }
        });
        return c;
    }

    // ------------------------------------------------------------------ the page

    private Component page(Map<String, Object> report, List<Map<String, Object>> all, Map<String, Object> shown,
                           Component body) {
        int differing = 0;
        int open = 0;
        for (Map<String, Object> s : all) {
            if (isDifferent(s)) {
                differing++;
                open += APPROVED.equals(Data.s(s, "review")) ? 0 : 1;
            }
        }
        String detail = differing + " of " + plural(all.size(), "screen") + " differ from " + Data.s(report, "base", "")
                + (differing == 0 ? "" : ", " + open + " not approved");
        Component split = new SplitPane(Theme.split("12%", "20%", "45%"), list(report, all, shown), body);
        return Screens.pane("Screens", detail, compareButton("Compare Again", "VizAction"), split);
    }

    private static Component nothingLeft(List<Map<String, Object>> all, String note) {
        boolean differ = false;
        int unknown = 0;
        for (Map<String, Object> s : all) {
            differ |= isDifferent(s);
            unknown += "uncompared".equals(Data.s(s, "state")) || s.get("gaps") != null ? 1 : 0;
        }
        String title = differ ? "Every changed screen is approved" : "No screen changed";
        if (unknown > 0) {
            title = (differ ? title + ", and " : "No change was found, and ") + plural(unknown, "screen")
                    + " could not be compared";
        }
        Container c = new Container(BoxLayout.y());
        c.setUIID("VizSummary");
        c.add(new Label(title, "VizSummaryTitle"));
        c.add(new SpanLabel(note.length() > 0 ? "Note: " + note : "Pick a screen on the left to look at it all the same.",
                "VizSummaryLead"));
        return c;
    }

    private Component list(Map<String, Object> report, List<Map<String, Object>> all, Map<String, Object> shown) {
        Container list = new Container(BoxLayout.y());
        list.setUIID("VizSummary");
        list.setScrollableY(true);
        list.setName("Screen list");
        String[] titles = {"CHANGED", "APPROVED", "NOT COMPARED", "UNSTABLE", "NO FLOW REACHES", "UNCHANGED"};
        int last = -1;
        int hidden = 0;
        for (Map<String, Object> s : all) {
            if (isHidden(s)) {
                hidden++;
                continue;
            }
            int rank = rank(s);
            if (rank != last) {
                list.add(new Label(titles[rank], "VizSection"));
                last = rank;
            }
            list.add(row(s, s == shown)); // NOPMD CompareObjectsWithEquals - the very entry shown
        }
        if (hidden > 0) {
            list.add(new SpanLabel(plural(hidden, "approved screen") + " hidden; the eye in the toolbar shows "
                    + (hidden == 1 ? "it" : "them"), "VizMeta"));
        }
        verdicts(list, "NO LONGER THERE", Data.maps(report, "resolved"));
        verdicts(list, "REJECTED, NOT CHECKED THIS TIME", Data.maps(report, "unchecked"));
        return list;
    }

    /// Verdicts on changes the report does not have.
    private static void verdicts(Container list, String title, List<Map<String, Object>> verdicts) {
        if (verdicts.isEmpty()) {
            return;
        }
        list.add(new Label(title, "VizSection"));
        for (Map<String, Object> g : verdicts) {
            list.add(new SpanLabel(Data.s(g, "screen", "") + ": " + Data.s(g, "what", ""), "VizMeta"));
        }
    }

    private Component row(final Map<String, Object> s, boolean on) {
        final String name = Data.s(s, "name", "");
        MultiButton b = new MultiButton(name);
        String line = Data.s(s, "reason", "");
        if (isDifferent(s)) {
            String state = Data.s(s, "state", "");
            String review = Data.s(s, "review", "");
            int own = 0;
            for (Map<String, Object> c : Data.maps(s, "changes")) {
                own += isListed(c) ? 1 : 0;
            }
            line = (CHANGED.equals(state) ? plural(own, "change") : state + " screen")
                    + (review.length() == 0 || "new".equals(review) ? "" : ", " + review)
                    + (s.get("gaps") == null ? "" : ", " + Data.s(s, "reason", ""));
        }
        if (line.length() > 0) {
            b.setTextLine2(Data.shortName(line, 60));
            b.setTooltip(line);
        }
        b.setUIID(on ? "VizCommitRowOn" : "VizCommitRow");
        b.setUIIDLine1("VizCommitRowTitle");
        b.setUIIDLine2("VizMeta");
        b.setName("Screen " + name);
        b.addActionListener(e -> app.go(new Place("screens", name, "Screen " + name)));
        return b;
    }

    // ------------------------------------------------------------------ one screen

    /// Hears about a component once its pictures are loaded.
    private interface Ready {
        void ready(Component c);
    }

    /// How many screens have been asked for: only the last one is shown.
    private int asked;

    private void screen(final int mine, final Map<String, Object> report, final Map<String, Object> s,
                        final String target, final Ready done) {
        List<String> variants = new ArrayList<String>();
        for (Object v : Data.list(s, "variants")) {
            variants.add(String.valueOf(v));
        }
        if (variants.isEmpty()) {
            Container none = new Container(BoxLayout.y());
            none.setUIID("VizSummary");
            none.add(new Label(Data.s(s, "name", ""), "VizSummaryTitle"));
            boolean decide = isDifferent(s);
            none.add(new SpanLabel("There is no picture of this screen on either side"
                    + (decide ? "." : ": " + Data.s(s, "reason", "") + ". A flow file in src/test/ui-flows that "
                    + "reaches it makes it part of every comparison."), "VizSummaryLead"));
            if (decide) {
                // A new form that fails: what it failed on is beside it, with the verdict to give.
                done.ready(new SplitPane(Theme.split("35%", "64%", "100%"), none, new Details(report, s, "").view));
            } else {
                done.ready(none);
            }
            return;
        }
        final String shown = shown(s, target, variants);
        final Map<String, Object> shot = Data.map(Data.map(s, "shots"), shown);
        final Image[] images = new Image[3];
        CN.startThread(() -> {
            String[] keys = {"before", "after", "diff"};
            for (int i = 0; i < keys.length; i++) {
                try {
                    images[i] = load(Data.s(shot, keys[i]));
                } catch (RuntimeException | Error e) {
                    // One that is no picture, or is too large: the rest of the screen is there to look at.
                    Log.e(e);
                }
            }
            CN.callSerially(() -> {
                // Another screen can have been asked for meanwhile, and making this one would set the tools to it.
                if (mine == asked) {
                    done.ready(body(report, s, shown, variants, images, target));
                }
            });
        }, "screen-pictures").start();
    }

    /// The size and mode to open: the one picked last, else the one that differs most. A change
    /// asked for by its id is opened where it can be seen.
    private String shown(Map<String, Object> s, String target, List<String> variants) {
        String best = variants.contains(variant) ? variant : mostDifferent(s, variants);
        for (Map<String, Object> c : Data.maps(s, "changes")) {
            List<Object> in = Data.list(c.get("variants"));
            if (Data.s(c, "id", "").equals(target) && !in.isEmpty() && !in.contains(best)) {
                return String.valueOf(in.get(0));
            }
        }
        return best;
    }

    private Image load(String path) {
        if (path == null) {
            return null;
        }
        try {
            byte[] data = CodeVisualizer.service().picture(path);
            return Image.createImage(data, 0, data.length);
        } catch (IOException e) {
            Log.e(e);
            return null;
        }
    }

    private static String mostDifferent(Map<String, Object> s, List<String> variants) {
        String best = variants.get(0);
        double most = -1;
        for (String v : variants) {
            Object f = Data.map(Data.map(s, "shots"), v).get("fraction");
            double d = f instanceof Number ? ((Number) f).doubleValue() : 0;
            if (d > most) {
                most = d;
                best = v;
            }
        }
        return best;
    }

    private static int[] box(Map<String, Object> seen, String side) {
        List<Object> l = seen == null ? new ArrayList<Object>() : Data.list(seen, side);
        if (l.size() != 4) {
            return null; // NOPMD ReturnEmptyArrayRatherThanNull - null is "not on this side"
        }
        int[] out = new int[4];
        for (int i = 0; i < 4; i++) {
            out[i] = Data.num(l.get(i), 0);
        }
        return out;
    }

    /// The report's names of properties, in words.
    private static final String[][] WORDS = {{"bg", "background"}, {"fg", "text color"}, {"bg-image", "picture"},
        {"uiid", "style name"}, {"text", "text"}, {"size", "size"}, {"position", "position"}};

    private static String word(String property) {
        for (String[] w : WORDS) {
            if (w[0].equals(property)) {
                return w[1];
            }
        }
        return property;
    }

    private static String named(String prefix, String value) {
        return value.length() == 0 || "none".equals(value) ? value : prefix + value;
    }

    /// What became of each property, a line for each.
    private static List<String> values(Map<String, Object> seen) {
        List<String> out = new ArrayList<String>();
        for (Map<String, Object> v : Data.maps(seen, "values")) {
            String property = Data.s(v, "property", "");
            String color = "bg".equals(property) || "fg".equals(property) ? "#" : "";
            String before = named(color, Data.s(v, "before", ""));
            String after = named(color, Data.s(v, "after", ""));
            if ("border".equals(property)) {
                String was = undrawn(before);
                String is = undrawn(after);
                if (was.equals(is)) {
                    out.add("border: a " + is + " still, but it looks different");
                    continue;
                }
                before = was;
                after = is;
            }
            out.add("area".equals(property) ? after : word(property) + ": " + (before.length() == 0 ? after
                    : before + (after.length() == 0 ? "" : " -> " + after)));
        }
        return out;
    }

    /// The kind of border without the checksum of what it draws, which tells a person nothing.
    private static String undrawn(String border) {
        int space = border.indexOf(' ');
        return space < 0 ? border : border.substring(0, space);
    }

    /// What to say about a change to whoever points at it: the component, what became of each of
    /// its properties, and where that comes from.
    private static List<String> says(Map<String, Object> report, Map<String, Object> screen, Map<String, Object> c,
                                     String shown) {
        List<String> out = new ArrayList<String>();
        out.add(Data.s(c, "component", ""));
        if (yes(c, "unstable")) {
            out.add("Two captures of the same code do not agree on it, so it says nothing about the change.");
            return out;
        }
        out.addAll(values(Data.map(Data.map(c, "seen"), shown)));
        String follows = Data.s(c, "follows");
        int others = 0;
        for (Map<String, Object> other : Data.maps(screen, "changes")) {
            // A label in a larger font is larger itself, and both are said about it already.
            if (isSameComponent(c, other, shown)) {
                continue;
            }
            if (follows != null && follows.equals(Data.s(other, "id"))) {
                out.add("It follows from this: " + Data.s(other, "summary", ""));
            }
            others += Data.s(c, "id", "").equals(Data.s(other, "follows")) ? 1 : 0;
        }
        if (others > 0) {
            out.add(plural(others, "component") + " moved or resized because of it.");
        }
        List<Object> causes = Data.list(c, "causes");
        for (Map<String, Object> why : Data.maps(report, "causes")) {
            if (!causes.isEmpty() && String.valueOf(causes.get(0)).equals(Data.s(why, "id"))) {
                int line = Data.i(why, "line", 0);
                out.add("From " + Data.fileName(Data.s(why, "file", "")) + (line > 0 ? ":" + line : "")
                        + ". Click to see the code.");
            }
        }
        return out;
    }

    private static boolean isSameComponent(Map<String, Object> c, Map<String, Object> other, String shown) {
        Map<String, Object> a = Data.map(Data.map(c, "seen"), shown);
        Map<String, Object> b = Data.map(Data.map(other, "seen"), shown);
        return a != null && b != null && Data.s(c, "component", "").equals(Data.s(other, "component", ""))
                && Arrays.equals(box(a, "before"), box(b, "before")) && Arrays.equals(box(a, "after"), box(b, "after"));
    }

    static List<ScreenCompare.Mark> marks(Map<String, Object> report, Map<String, Object> s, String shown) {
        List<ScreenCompare.Mark> marks = new ArrayList<ScreenCompare.Mark>();
        for (Map<String, Object> c : Data.maps(s, "changes")) {
            Map<String, Object> seen = Data.map(Data.map(c, "seen"), shown);
            int[] before = box(seen, "before");
            int[] after = box(seen, "after");
            if (before != null || after != null) {
                // What only moved because its neighbour did is decided with that one.
                boolean with = !isListed(c);
                marks.add(new ScreenCompare.Mark(Data.s(c, with ? "follows" : "id", ""), yes(c, "unstable")
                        ? ScreenCompare.Kind.VARIES : ScreenCompare.Kind.of(Data.s(c, "kind", "")),
                        says(report, s, c, shown), before, after, with));
            }
        }
        // One component can have changed in two ways, and only one of the two is pointed at.
        for (ScreenCompare.Mark m : marks) {
            for (ScreenCompare.Mark other : marks) {
                if (other != m && other.kind != m.kind && other.says.get(0).equals(m.says.get(0)) // NOPMD CompareObjectsWithEquals - the very same entry
                        && Arrays.equals(other.before, m.before) && Arrays.equals(other.after, m.after)) {
                    m.also = other;
                }
            }
        }
        return marks;
    }

    private static List<ScreenCompare.Part> parts(Map<String, Object> r, String side) {
        List<ScreenCompare.Part> out = new ArrayList<ScreenCompare.Part>();
        for (Map<String, Object> p : Data.maps(r, side)) {
            int in = Data.i(p, "in", -1);
            out.add(new ScreenCompare.Part(Data.s(p, "what", ""), box(p, "box"), Data.s(p, "key", ""),
                    sides(Data.s(p, "padding", "")), sides(Data.s(p, "margin", "")), in < 0 ? null : out.get(in)));
        }
        return out;
    }

    /// `14,14,14,14` as four numbers.
    private static int[] sides(String s) {
        int[] out = new int[4];
        int from = 0;
        for (int i = 0; i < 4 && from <= s.length(); i++) {
            int to = s.indexOf(',', from);
            String n = s.substring(from, to < 0 ? s.length() : to).trim();
            out[i] = n.length() == 0 ? 0 : Math.round(Float.parseFloat(n));
            from = to < 0 ? s.length() + 1 : to + 1;
        }
        return out;
    }

    /// What positions are checked with: a grid, rulers, and measuring.
    private void fillTools(final Container bar, final ScreenCompare[] on) {
        bar.removeAll();
        final Button grid = tool(FontImage.MATERIAL_GRID_ON, tools.getGrid() == null ? "Grid" : "Grid: "
                + tools.getGrid(), tools.getGrid() != null, "Grid",
                "Lines at the same places of both pictures, or the columns of a layout");
        grid.addActionListener(e -> pickGrid(grid, bar, on));
        Button rulers = tool(FontImage.MATERIAL_STRAIGHTEN, "Rulers", tools.isRulers(), "Rulers",
                "Rulers beside both pictures. Drag from one of them to put a guide on the pictures");
        rulers.addActionListener(e -> {
            tools.setRulers(!tools.isRulers());
            toolsChanged(bar, on, tools.isRulers() ? "Drag from a ruler to put a guide on both pictures. Drag it off "
                    + "the picture to remove it." : null);
        });
        Button measure = tool(FontImage.MATERIAL_SQUARE_FOOT, "Measure", tools.isMeasuring(), "Measure",
                "Sizes, padding, margins, distances and what is in line");
        measure.addActionListener(e -> {
            tools.setMeasuring(!tools.isMeasuring());
            toolsChanged(bar, on, tools.isMeasuring() ? "Point at a component for its size, padding and margin. Click "
                    + "it, then point at another for the distance. Drag to measure anything else." : null);
        });
        bar.addAll(grid, rulers, measure);
        Theme.applyScale(bar);
    }

    private static Button tool(char icon, String text, boolean on, String name, String tip) {
        Button b = new Button(text, on ? "VizSegButtonOn" : "VizSegButton");
        b.setMaterialIcon(icon, 3);
        b.setName(name);
        b.setTooltip(tip);
        return b;
    }

    private void toolsChanged(Container bar, ScreenCompare[] on, String hint) {
        fillTools(bar, on);
        bar.getParent().revalidate();
        on[0].toolsChanged();
        app.setStatusNote(hint);
    }

    private void pickGrid(Button button, final Container bar, final ScreenCompare[] on) {
        final Dialog d = new Dialog(new BorderLayout());
        d.setDialogUIID("VizPopup");
        d.getTitleComponent().setVisible(false);
        Container list = new Container(BoxLayout.y());
        List<String> sizes = new ArrayList<String>(Arrays.asList(null, "4 px", "8 px", "16 px"));
        if (tools.getDensity() > 0) {
            sizes.addAll(Arrays.asList("1 mm", "2 mm"));
        }
        sizes.add(LayoutTools.COLUMNS);
        for (final String size : sizes) {
            boolean is = size == null ? tools.getGrid() == null : size.equals(tools.getGrid());
            Button b = new Button(size == null ? "No grid" : size, is ? "VizCommitRowOn" : "VizCommitRow");
            b.setName("Grid " + (size == null ? "off" : size));
            b.addActionListener(e -> {
                d.dispose();
                tools.setGrid(size);
                toolsChanged(bar, on, null);
            });
            list.add(b);
        }
        final TextField other = new TextField("", "Other: 12 px, 1.5 mm", 14, TextArea.ANY);
        other.setName("Other grid");
        other.setDoneListener(e -> {
            String size = LayoutTools.gridOf(other.getText());
            d.dispose();
            if (size == null || size.endsWith("mm") && tools.getDensity() <= 0) {
                app.setStatusNote(other.getText() + " is no size for a grid. Write 12 px"
                        + (tools.getDensity() > 0 ? " or 1.5 mm." : "."));
                return;
            }
            tools.setGrid(size);
            toolsChanged(bar, on, null);
        });
        list.add(other);
        d.add(BorderLayout.CENTER, list);
        Theme.applyScale(d);
        d.showPopupDialog(button);
    }

    /// A square as the outline is, filled while they are shown.
    private static Image swatch(ScreenCompare.Kind kind, boolean on) {
        int size = Theme.px(2.4f);
        Image img = Image.createImage(size, size, 0);
        com.codename1.ui.Graphics g = img.getGraphics();
        g.setColor(kind.color());
        g.drawRect(0, 0, size - 1, size - 1, Math.max(1, Theme.px(0.3f)));
        if (on) {
            int in = Theme.px(0.7f);
            g.fillRect(in, in, size - 2 * in, size - 2 * in);
        }
        return img;
    }

    /// What the colours of the outlines mean, each with a switch.
    private Container legend(List<ScreenCompare.Mark> marks, ScreenCompare[] on) {
        Container bar = new Container(BoxLayout.x());
        bar.setName("Outlines");
        fill(bar, marks, on);
        return bar;
    }

    private void fill(final Container bar, final List<ScreenCompare.Mark> marks, final ScreenCompare[] on) {
        bar.removeAll();
        bar.add(new Label("Outlines", "VizMeta"));
        final List<ScreenCompare.Kind> here = new ArrayList<ScreenCompare.Kind>();
        for (final ScreenCompare.Kind k : new ScreenCompare.Kind[]{ScreenCompare.Kind.NEW, ScreenCompare.Kind.REMOVED,
            ScreenCompare.Kind.CHANGED, ScreenCompare.Kind.PLACED}) {
            int n = 0;
            for (ScreenCompare.Mark m : marks) {
                n += m.kind == k ? 1 : 0;
            }
            if (n == 0) {
                continue;
            }
            here.add(k);
            boolean shows = outlined.contains(k);
            Button b = new Button(k.title + " " + n, shows ? "VizLegendChipOn" : "VizLegendChip");
            b.setIcon(swatch(k, shows));
            b.setName("Outline " + k.title);
            b.setTooltip((shows ? "Hide" : "Show") + " the outlines of what "
                    + (k == ScreenCompare.Kind.NEW ? "is new" : k == ScreenCompare.Kind.REMOVED ? "was removed"
                    : k == ScreenCompare.Kind.CHANGED ? "looks or reads differently"
                    : "is only in another place or of another size"));
            b.addActionListener(e -> {
                if (!outlined.remove(k)) {
                    outlined.add(k);
                }
                fill(bar, marks, on);
                bar.getParent().revalidate();
                on[0].repaint();
            });
            bar.add(b);
        }
        boolean any = false;
        for (ScreenCompare.Kind k : here) {
            any |= outlined.contains(k);
        }
        final boolean hide = any;
        Button all = new Button(hide ? "Hide All" : "Show All", "VizLegendChip");
        all.setName("All outlines");
        all.setEnabled(!here.isEmpty());
        all.addActionListener(e -> {
            if (hide) {
                outlined.clear();
            } else {
                outlined.addAll(here);
            }
            fill(bar, marks, on);
            bar.getParent().revalidate();
            on[0].repaint();
        });
        bar.add(all);
        Theme.applyScale(bar);
    }

    private Component body(final Map<String, Object> report, final Map<String, Object> s, final String shown,
                           List<String> variants, final Image[] images, String target) {
        final List<ScreenCompare.Mark> marks = marks(report, s, shown);
        final Details details = new Details(report, s, shown);
        final Container stage = new Container(new BorderLayout());
        final ScreenCompare[] on = new ScreenCompare[1];
        final FilmFrames film = film(s, shown, images, on);
        details.onPick = id -> {
            on[0].pick(id);
            for (Map<String, Object> c : Data.maps(s, "changes")) {
                if (film != null && id.equals(Data.s(c, "id")) && c.get("ms") != null) {
                    film.strip.showAt(Data.i(c, "ms", 0));
                }
            }
        };
        final List<Button> modes = new ArrayList<Button>();
        Container modeBar = segment("Comparison");
        for (final String m : ScreenCompare.MODES) {
            Button b = new Button(m, "VizSegButton");
            b.setName(m);
            b.setEnabled(ScreenCompare.SIDE.equals(m) || (ScreenCompare.DIFFERENCE.equals(m) ? images[2] != null
                    : images[0] != null && images[1] != null));
            b.addActionListener(e -> {
                mode = m;
                compare(s, shown, images, marks, details, stage, on, modes);
                if (film != null) {
                    film.again();
                }
                stage.revalidate();
            });
            modes.add(b);
            modeBar.add(b);
        }
        Container variantBar = segment("Sizes");
        for (final String v : variants) {
            Object f = Data.map(Data.map(s, "shots"), v).get("fraction");
            boolean differs = f instanceof Number && ((Number) f).doubleValue() > 0;
            // The picture is of the screen at rest. Another way there is a difference too.
            for (Map<String, Object> c : Data.maps(s, "changes")) {
                differs |= Data.map(c, "seen") != null && Data.map(c, "seen").containsKey(v)
                        && !"true".equals(String.valueOf(c.get("unstable")));
            }
            Button b = new Button(v.replace('-', ' '), v.equals(shown) ? "VizSegButtonOn" : "VizSegButton");
            b.setName(v);
            b.setTooltip(differs ? "Differs from the base" : "The same as at the base");
            if (!differs) {
                b.setText(b.getText() + ": same");
            }
            b.addActionListener(e -> {
                variant = v;
                app.replace(new Place("screens", Data.s(s, "name", ""), "Screen " + Data.s(s, "name", "")));
            });
            variantBar.add(b);
        }
        compare(s, shown, images, marks, details, stage, on, modes);
        for (Map<String, Object> c : Data.maps(s, "changes")) {
            if (target.equals(Data.s(c, "id"))) {
                details.onPick.picked(target);
                details.show(target);
            }
        }
        Container middle = new Container(new BorderLayout());
        middle.setUIID("VizContent");
        // Beside the pictures and not over them: a corner is part of the screen too.
        Container zoom = ChangeViews.zoomButtons(() -> on[0].setZoom(on[0].getZoom() / 1.4f),
                () -> on[0].setZoom(on[0].getZoom() * 1.4f), () -> on[0].fit());
        zoom.setUIID("VizSegment");
        for (int i = 0; i < zoom.getComponentCount(); i++) {
            zoom.getComponentAt(i).setUIID("VizSegButton");
        }
        Container toolBar = segment("Tools");
        fillTools(toolBar, on);
        Container bars = FlowLayout.encloseCenterMiddle(variantBar, modeBar, zoom, toolBar, legend(marks, on));
        ((FlowLayout) bars.getLayout()).setValignByRow(true);
        bars.setUIID("VizHighlightBar");
        Map<String, Object> of = new LinkedHashMap<String, Object>();
        of.put("screen", Data.s(s, "name", ""));
        of.put("variant", shown);
        final int turn = ++sized;
        app.ask("ui parts " + JSONParser.toJson(of), r -> {
            Object density = r.get("density");
            if (turn == sized) {
                tools.setDensity(density instanceof Number ? ((Number) density).floatValue() : 0);
            }
            if (film != null) {
                film.rest = r;
            }
            if (film == null || film.strip.getTime() < 0) {
                on[0].setParts(parts(r, "before"), parts(r, "after"));
            }
        });
        Container top = BoxLayout.encloseY(bars);
        if (yes(Data.map(Data.map(s, "shots"), shown), "asLight")) {
            // Without a word it would seem that the switch does nothing.
            SpanLabel same = new SpanLabel("In dark mode this screen looks the same as in light mode: the application "
                    + "has no dark styles for it, or it chooses its look itself.", "VizMeta");
            same.setName("Dark as light");
            top.add(same);
        }
        middle.add(BorderLayout.NORTH, top);
        middle.add(BorderLayout.CENTER, stage);
        if (film != null) {
            middle.add(BorderLayout.SOUTH, film.strip);
        }
        return new SplitPane(Theme.split("35%", "64%", "100%"), middle, details.view);
    }

    private FilmFrames film(Map<String, Object> s, String shown, Image[] images, ScreenCompare[] on) {
        Map<String, Object> film = Data.map(Data.map(Data.map(s, "shots"), shown), "film");
        if (film == null) {
            return null;
        }
        if (images[2] == null && images[0] != null && images[1] != null) {
            // The same at rest, and its frames can differ all the same: also from the screen at rest, which
            // stands for a side that was not filmed.
            images[2] = faded(images[1]);
        }
        return new FilmFrames(s, shown, film, images, on);
    }

    /// The picture of a difference where there is none, as the comparison paints it.
    private static Image faded(Image of) {
        if (of == null) {
            return null;
        }
        int[] rgb = of.getRGB();
        for (int i = 0; i < rgb.length; i++) {
            int p = rgb[i];
            int grey = ((p >> 16 & 0xff) * 30 + (p >> 8 & 0xff) * 59 + (p & 0xff) * 11) / 100;
            int v = 200 + grey * 55 / 255;
            rgb[i] = 0xff000000 | v << 16 | v << 8 | v;
        }
        return Image.createImage(rgb, of.getWidth(), of.getHeight());
    }

    /// Puts the frames of a film where the pictures of its screen are. One thread reads them, those asked for
    /// first and then the ones that come next, and only some are kept: a film can have a hundred.
    private final class FilmFrames {
        /// How many pictures are kept, and how many of each side are read ahead.
        private static final int KEPT = 32;
        private static final int AHEAD = 6;

        final FilmStrip strip;
        /// What the screen at rest consists of, once that is known.
        private Map<String, Object> rest;
        private final Map<String, Object> film;
        private final Map<String, Object> of = new LinkedHashMap<String, Object>();
        private final Image[] images;
        private final ScreenCompare[] on;
        /// By path, the one used last at the end.
        private final Map<String, Image> read = new LinkedHashMap<String, Image>();
        private final Set<String> unreadable = new HashSet<String>();
        private boolean reading;
        /// Another one for everything somebody does, so that what was asked for before it is no longer wanted.
        private final AtomicInteger turn = new AtomicInteger();
        /// The turn in which the differences of a frame were asked for, and the frame to ask for after it.
        private int asked = -1;
        private int next = -1;

        FilmFrames(Map<String, Object> s, String shown, Map<String, Object> film, Image[] images, ScreenCompare[] on) {
            this.film = film;
            this.images = images;
            this.on = on;
            of.put("screen", Data.s(s, "name", ""));
            of.put("variant", shown);
            strip = new FilmStrip(film, this::show);
        }

        /// The picture a side shows at `ms`.
        private String path(String side, int ms) {
            String path = null;
            for (Map<String, Object> f : Data.maps(Data.map(film, side), "frames")) {
                if (path == null || Data.i(f, "ms", 0) <= ms) {
                    path = Data.s(f, "picture");
                }
            }
            return path;
        }

        /// That picture, or that of the screen on a side that was not filmed.
        private Image picture(int side, int ms) {
            String path = path(side == 0 ? "before" : "after", ms);
            Image i = read.remove(path);
            if (i == null) {
                return images[side];
            }
            // The one used last goes last.
            read.put(path, i);
            return i;
        }

        private boolean has(int ms) {
            for (String side : new String[]{"before", "after"}) {
                String path = path(side, ms);
                if (path != null && !read.containsKey(path) && !unreadable.contains(path)) {
                    return false;
                }
            }
            return true;
        }

        /// The comparison was made again, with the pictures of the screen at rest.
        void again() {
            if (strip.getTime() >= 0) {
                turn.incrementAndGet();
                show(strip.getTime());
            }
        }

        private void show(int ms) {
            if (ms < 0 || !strip.isPlaying()) {
                turn.incrementAndGet();
            }
            if (ms < 0) {
                on[0].setPictures(images[0], images[1], images[2], false);
                if (rest != null) {
                    on[0].setParts(parts(rest, "before"), parts(rest, "after"));
                }
                return;
            }
            if (has(ms)) {
                draw(ms);
            }
            read(ms);
        }

        private void draw(int ms) {
            boolean differences = ScreenCompare.DIFFERENCE.equals(on[0].getMode());
            if (!differences) {
                on[0].setPictures(picture(0, ms), picture(1, ms), images[2], true);
                on[0].setParts(new ArrayList<ScreenCompare.Part>(), new ArrayList<ScreenCompare.Part>());
            }
            // Nobody measures what is gone in a moment.
            if (differences || !strip.isPlaying()) {
                ask(ms);
            }
        }

        /// Asks what a frame consists of and how its pictures differ. While the film plays one question waits
        /// for the answer to the one before, which is shown: with slow answers it shows fewer frames, not none.
        private void ask(final int ms) {
            final int mine = turn.get();
            if (asked == mine) {
                next = ms;
                return;
            }
            asked = mine;
            next = -1;
            of.put("ms", Integer.valueOf(ms));
            app.ask("ui parts " + JSONParser.toJson(of), r -> {
                if (mine != turn.get()) {
                    return;
                }
                asked = -1;
                if (strip.isPlaying() && !ScreenCompare.DIFFERENCE.equals(on[0].getMode())) {
                    // Asked before it played, of a frame that has passed.
                    return;
                }
                Image diff = load(Data.s(r, "diff"));
                on[0].setPictures(picture(0, ms), picture(1, ms), diff == null ? images[2] : diff, true);
                on[0].setParts(parts(r, "before"), parts(r, "after"));
                if (next >= 0) {
                    ask(next);
                }
            });
        }

        /// The pictures of the frame at `ms` that are still to be read, then those of the frames after it.
        private Set<String> missing(int ms) {
            Set<String> out = new LinkedHashSet<String>();
            for (String side : new String[]{"before", "after"}) {
                out.add(path(side, ms));
            }
            for (String side : new String[]{"before", "after"}) {
                int ahead = 0;
                for (Map<String, Object> f : Data.maps(Data.map(film, side), "frames")) {
                    if (Data.i(f, "ms", 0) > ms && ahead < AHEAD) {
                        ahead++;
                        out.add(Data.s(f, "picture"));
                    }
                }
            }
            out.remove(null);
            out.removeAll(read.keySet());
            out.removeAll(unreadable);
            return out;
        }

        private void read(final int ms) {
            final Set<String> wanted = missing(ms);
            if (reading || wanted.isEmpty()) {
                return;
            }
            reading = true;
            final int mine = turn.get();
            CN.startThread(() -> {
                for (final String path : wanted) {
                    if (mine != turn.get()) {
                        break;
                    }
                    Image one = null;
                    try {
                        one = load(path);
                    } catch (RuntimeException | Error ex) {
                        Log.e(ex);
                    }
                    final Image i = one;
                    CN.callSerially(() -> keep(path, i, ms, mine));
                }
                CN.callSerially(() -> {
                    reading = false;
                    int now = strip.getTime();
                    if (now >= 0) {
                        // Somebody has gone elsewhere, or the film on.
                        read(now);
                    }
                });
            }, "film-pictures").start();
        }

        /// Takes in a picture that was read for `ms`, and shows that frame once it has both.
        private void keep(String path, Image i, int ms, int asker) {
            int now = strip.getTime();
            boolean waited = now >= 0 && !has(now);
            boolean had = has(ms);
            if (i == null) {
                unreadable.add(path);
            } else {
                read.put(path, i);
            }
            while (read.size() > KEPT) {
                read.remove(read.keySet().iterator().next());
            }
            if (waited && has(now)) {
                draw(now);
            } else if (now >= 0 && asker == turn.get() && !had && has(ms) && strip.isPlaying()) {
                // Pictures that take longer to read than they are shown: better a late one than none. Not one of
                // a place somebody has left since: that is ahead of the film, or far behind it.
                draw(ms);
            }
        }
    }

    private static Container segment(String name) {
        Container c = new Container(BoxLayout.x());
        c.setUIID("VizSegment");
        c.setName(name);
        return c;
    }

    private void compare(Map<String, Object> s, String shown, Image[] images, List<ScreenCompare.Mark> marks,
                         final Details details, Container stage, ScreenCompare[] on, List<Button> modes) {
        ScreenCompare was = on[0];
        on[0] = new ScreenCompare(Data.s(s, "name", ""), images[0], images[1], images[2], marks, outlined, mode,
                details::show);
        tools.setVariant(shown);
        on[0].setTools(tools);
        if (was != null) {
            on[0].like(was);
        }
        for (Button b : modes) {
            b.setUIID(b.getName().equals(on[0].getMode()) ? "VizSegButtonOn" : "VizSegButton");
        }
        stage.removeAll();
        stage.add(BorderLayout.CENTER, on[0]);
        if (images[0] == null && images[1] == null) {
            stage.add(BorderLayout.NORTH, new SpanLabel("The pictures of this comparison cannot be read. They may "
                    + "have been deleted since; Compare Again makes them anew.", "VizSummaryLead"));
        }
        Theme.applyScale(stage);
    }

    // ------------------------------------------------------------------ verdicts

    /// @param shown the screen as it is in the window, which is what the verdict is on
    /// @param targets a screen, or the changes that are one entry of the list
    private void record(String verdict, Map<String, Object> shown, List<String> targets, String reason) {
        Map<String, Object> v = new LinkedHashMap<String, Object>();
        v.put("verdict", verdict);
        v.put("targets", targets);
        v.put("role", "person");
        v.put("reason", reason);
        v.put("look", Data.s(shown, "look", ""));
        app.ask("ui verdict " + JSONParser.toJson(v), r -> {
            if (Data.error(r) != null) {
                app.setStatusNote(Data.error(r));
                // The reason it is refused can be that there is something else to look at.
                app.reloadView();
                return;
            }
            app.setStatusNote("Recorded in " + Data.fileName(Data.s(r, "reviewFile", "")));
            app.reloadView();
        });
    }

    /// A rejection says why, or whoever fixes it has nothing to go by.
    private void recordWithReason(String verdict, String title, Map<String, Object> shown,
                                  List<String> targets) {
        TextArea why = new TextArea("", 4, 50);
        why.setHint("rejected".equals(verdict) ? "What should be different?" : "Comment");
        why.setName("Reason");
        Dialog d = new Dialog(title, new BorderLayout());
        d.add(BorderLayout.CENTER, why);
        Command ok = new Command("rejected".equals(verdict) ? "Reject" : "Comment");
        Command cancel = new Command("Cancel");
        d.placeButtonCommands(new Command[]{cancel, ok});
        Theme.applyScale(d);
        if (d.showDialog() != ok) { // NOPMD CompareObjectsWithEquals - the command pressed
            return;
        }
        if (why.getText().trim().length() == 0) {
            app.setStatusNote("rejected".equals(verdict) ? "Not rejected: say what should be different"
                    : "No comment was added: it was empty");
            return;
        }
        record(verdict, shown, targets, why.getText().trim());
    }

    /// Who gave a verdict, and that it was an assistant when its name does not say so.
    private static String who(Map<String, Object> verdict) {
        String by = Data.s(verdict, "by", "");
        return "agent".equals(Data.s(verdict, "role", "")) && !"agent".equals(by) ? by + " (agent)" : by;
    }

    /// How often a size was put on show: the tools are the same for all, and the answer for another can come late.
    private int sized;
    /// What the changes of an entry have in common that are listed one by one, on request.
    private final Set<String> apart = new HashSet<String>();

    /// Hears about the change picked in the list.
    private interface Pick {
        void picked(String id);
    }

    /// The right side: the changes of a screen, and under them the code behind the one picked.
    private final class Details {
        final Component view;
        /// Nothing to outline where there is no picture.
        Pick onPick = id -> { };
        private final Map<String, Object> screen;
        private final String shown;
        /// The commit the screens were compared with. The code can have another base, or none.
        private final String since;
        private final Map<String, Map<String, Object>> causes = new LinkedHashMap<String, Map<String, Object>>();
        private final Map<String, Container> cards = new LinkedHashMap<String, Container>();
        private final Container list = new Changes();
        private final Container code = new Container(new BorderLayout());
        private int asked;
        private String picked;

        /// @param shown the size and mode the pictures are of
        Details(Map<String, Object> report, Map<String, Object> screen, String shown) {
            this.screen = screen;
            this.shown = shown;
            since = Data.s(report, "sha");
            for (Map<String, Object> c : Data.maps(report, "causes")) {
                causes.put(Data.s(c, "id", ""), c);
            }
            list.setUIID("VizInspector");
            list.setScrollableY(true);
            list.setName("Changes");
            code.setUIID("VizContent");
            fill();
            hint("Click a change, or an outlined component, to see the code behind it.");
            view = new SplitPane(Theme.split(SplitPane.VERTICAL_SPLIT, "20%", "58%", "100%"), list, code);
        }

        private void fill() {
            list.removeAll();
            cards.clear();
            head();
            for (ScreenCompare.Kind k : new ScreenCompare.Kind[]{ScreenCompare.Kind.CHANGED, ScreenCompare.Kind.NEW,
                ScreenCompare.Kind.REMOVED, ScreenCompare.Kind.PLACED}) {
                Map<String, List<Map<String, Object>>> groups = new LinkedHashMap<String, List<Map<String, Object>>>();
                int n = 0;
                for (Map<String, Object> c : Data.maps(screen, "changes")) {
                    if (isListed(c) && ScreenCompare.Kind.of(Data.s(c, "kind", "")) == k) {
                        n++;
                        String key = apart.contains(entry(c)) ? Data.s(c, "id", "") : like(c);
                        if (!groups.containsKey(key)) {
                            groups.put(key, new ArrayList<Map<String, Object>>());
                        }
                        groups.get(key).add(c);
                    }
                }
                if (n > 0) {
                    list.add(new Label(heading(k) + "  " + n, "VizSection"));
                }
                for (List<Map<String, Object>> like : groups.values()) {
                    card(like);
                }
            }
        }

        /// What changes have in common that are one entry of the list: one edit of a style or of the
        /// code that builds the rows of a list shows in every one of them. They stay one while they were
        /// given the same verdicts.
        private String like(Map<String, Object> c) {
            StringBuilder key = new StringBuilder(same(c)).append('|')
                    .append(Data.s(Data.map(c, "review"), "state", ""));
            for (Map<String, Object> l : Data.maps(Data.map(c, "review"), "log")) {
                key.append('|').append(Data.s(l, "verdict", "")).append('|').append(who(l)).append('|')
                        .append(Data.s(l, "reason", ""));
            }
            return key.toString();
        }

        /// The same, whatever was said about it.
        private String same(Map<String, Object> c) {
            StringBuilder key = new StringBuilder(Data.s(c, "kind", "")).append('|').append(Data.s(c, "class", ""))
                    .append('|').append(Data.s(c, "uiid", "")).append('|').append(Data.list(c, "variants")).append('|')
                    .append(yes(c, "unstable")).append('|').append(Data.list(c, "causes"));
            boolean words = "reworded".equals(Data.s(c, "kind"));
            boolean placed = ScreenCompare.Kind.of(Data.s(c, "kind", "")) == ScreenCompare.Kind.PLACED;
            for (Map<String, Object> v : Data.maps(seen(c), "values")) {
                key.append('|').append(Data.s(v, "property", ""));
                if (Data.list(c, "causes").isEmpty() && !words && !placed) {
                    key.append(Data.s(v, "before", "")).append('>').append(Data.s(v, "after", ""));
                }
            }
            return key.toString();
        }

        /// That entry of this screen as it looks now: another comparison starts with one entry again.
        private String entry(Map<String, Object> c) {
            return Data.s(screen, "name", "") + '|' + Data.s(screen, "look", "") + '|' + same(c);
        }

        /// The change as it is in the size on screen, or in the first that has it.
        private Map<String, Object> seen(Map<String, Object> c) {
            Map<String, Object> all = Data.map(c, "seen");
            Map<String, Object> here = Data.map(all, shown);
            List<Object> in = Data.list(c, "variants");
            return here == null && !in.isEmpty() ? Data.map(all, String.valueOf(in.get(0))) : here;
        }

        private String heading(ScreenCompare.Kind k) {
            return k == ScreenCompare.Kind.NEW ? "NEW" : k == ScreenCompare.Kind.REMOVED ? "REMOVED"
                    : k == ScreenCompare.Kind.CHANGED ? "CHANGED" : "ONLY MOVED OR RESIZED";
        }

        private void head() {
            final String name = Data.s(screen, "name", "");
            list.add(new SpanLabel(name, "VizPanelTitle"));
            String state = Data.s(screen, "state", "") + (Data.s(screen, "reason", "").length() == 0 ? ""
                    : ": " + Data.s(screen, "reason", ""));
            list.add(new SpanLabel(state, "VizMeta"));
            if (!isDifferent(screen)) {
                return;
            }
            boolean approved = APPROVED.equals(Data.s(screen, "review"));
            Button approve = new Button(approved ? "Approved" : "Approve Screen", approved ? "VizPrimaryOn"
                    : "VizPrimary");
            approve.setMaterialIcon(approved ? FontImage.MATERIAL_CHECK_CIRCLE : FontImage.MATERIAL_CHECK, 3.5f);
            approve.setName("Approve screen " + name);
            approve.setEnabled(!approved);
            approve.addActionListener(e -> record(APPROVED, screen, Collections.singletonList(name), ""));
            Button reject = action("Reject...", "Reject screen " + name);
            reject.addActionListener(e -> recordWithReason("rejected", "Reject " + name, screen,
                    Collections.singletonList(name)));
            list.add(FlowLayout.encloseLeftMiddle(approve, reject));
        }

        private Button action(String text, String name) {
            Button b = new Button(text, "VizAction");
            b.setName(name);
            return b;
        }

        /// One entry of the list, for changes that are the same one on several components.
        private void card(List<Map<String, Object>> like) {
            final Map<String, Object> c = like.get(0);
            final String id = Data.s(c, "id", "");
            final List<String> ids = new ArrayList<String>();
            Container card = new Container(BoxLayout.y(), "VizRow");
            card.setName("Change " + id);
            for (Map<String, Object> each : like) {
                ids.add(Data.s(each, "id", ""));
                cards.put(Data.s(each, "id", ""), card);
            }
            List<String> names = new ArrayList<String>();
            for (Map<String, Object> each : like) {
                if (!names.contains(called(each))) {
                    names.add(called(each));
                }
            }
            card.add(new SpanLabel((like.size() == 1 ? "" : like.size() + " x ")
                    + (names.size() == 1 ? Data.s(c, "component", "") : type(c)), "VizRowTitle"));
            if (names.size() > 1) {
                StringBuilder all = new StringBuilder();
                for (int i = 0; i < Math.min(4, names.size()); i++) {
                    all.append(i == 0 ? "" : ", ").append(names.get(i));
                }
                card.add(new SpanLabel(all + (names.size() > 4 ? " and " + (names.size() - 4) + " more" : ""),
                        "VizMeta"));
            }
            boolean example = false;
            for (Map<String, Object> each : like) {
                example |= !values(seen(each)).equals(values(seen(c)));
            }
            for (String line : values(seen(c))) {
                card.add(new SpanLabel((example ? "for example, " : "") + line, "VizDetailText"));
            }
            Map<String, Object> review = Data.map(c, "review");
            boolean unstable = yes(c, "unstable");
            String state = Data.s(review, "state", "");
            card.add(new Label(unstable ? "unstable: it differs between two captures of the same code"
                    : "new".equals(state) ? "not reviewed" : state, "VizMeta"));
            List<Object> in = Data.list(c, "variants");
            if (in.size() < Data.list(screen, "variants").size()) {
                StringBuilder only = new StringBuilder("only in ");
                for (int i = 0; i < in.size(); i++) {
                    only.append(i == 0 ? "" : ", ").append(String.valueOf(in.get(i)).replace('-', ' '));
                }
                card.add(new Label(only.toString(), "VizMeta"));
            }
            List<String> with = new ArrayList<String>();
            for (Map<String, Object> other : Data.maps(screen, "changes")) {
                if (ids.contains(Data.s(other, "follows")) && !isListed(other)) {
                    with.add(Data.s(other, "summary", ""));
                }
            }
            // The pictures show which ones, once this change is picked.
            if (with.size() > 2) {
                card.add(new SpanLabel(with.size() + " components moved or were resized because of it", "VizMeta"));
            } else {
                for (String one : with) {
                    card.add(new SpanLabel("because of it: " + one, "VizMeta"));
                }
            }
            for (Object cause : Data.list(c, "causes")) {
                final Map<String, Object> why = causes.get(String.valueOf(cause));
                if (why == null) {
                    continue;
                }
                int others = Data.list(why, "screens").size() - 1;
                // The line starts with the whole path, which would leave no room for the rest.
                String file = Data.s(why, "file", "");
                String text = Data.s(why, "text", "");
                Button link = new Button(text.startsWith(file)
                        ? Data.fileName(file) + text.substring(file.length()) : text, "VizLink");
                link.setName("Open " + file);
                link.setTooltip("Open the change to " + Data.s(why, "file", ""));
                link.addActionListener(e -> app.go(Place.cause(file, Data.i(why, "line", 0), yes(why, "removed"),
                        since)));
                card.add(link);
                if (others > 0) {
                    card.add(new Label("also on " + plural(others, "other screen"), "VizMeta"));
                }
            }
            for (Map<String, Object> l : Data.maps(review, "log")) {
                card.add(new SpanLabel(Data.s(l, "verdict", "") + " by " + who(l)
                        + (Data.s(l, "reason", "").length() == 0 ? "" : ": " + Data.s(l, "reason", "")), "VizMeta"));
            }
            Button show = action("Show", "Show " + id);
            show.addActionListener(e -> {
                onPick.picked(id);
                show(id);
            });
            Container actions = FlowLayout.encloseLeftMiddle(show);
            if (!unstable) {
                if (!APPROVED.equals(Data.s(review, "state"))) {
                    Button approve = action("Approve", "Approve " + id);
                    approve.addActionListener(e -> record(APPROVED, screen, ids, ""));
                    actions.add(approve);
                }
                Button reject = action("Reject...", "Reject " + id);
                reject.addActionListener(e -> recordWithReason("rejected", ids.size() == 1
                        ? "Reject This Change" : "Reject These " + ids.size() + " Changes", screen, ids));
                Button comment = action("Comment...", "Comment " + id);
                comment.addActionListener(e -> recordWithReason("comment", ids.size() == 1
                        ? "Comment on This Change" : "Comment on These " + ids.size() + " Changes", screen, ids));
                actions.add(reject);
                actions.add(comment);
            }
            if (like.size() > 1) {
                Button each = action("One by One", "Apart " + id);
                each.setTooltip("List each of them, to approve or reject it by itself");
                each.addActionListener(e -> {
                    apart.add(entry(c));
                    fill();
                    Theme.applyScale(list);
                    list.revalidate();
                });
                actions.add(each);
            }
            card.add(actions);
            list.add(card);
        }

        private String type(Map<String, Object> c) {
            String cls = Data.s(c, "class", "");
            return cls.substring(Math.max(cls.lastIndexOf('.'), cls.lastIndexOf('$')) + 1) + " ["
                    + Data.s(c, "uiid", "") + "]";
        }

        /// A component among others of its type: its name or its text.
        private String called(Map<String, Object> c) {
            String all = Data.s(c, "component", "");
            int from = all.indexOf(' ');
            int to = all.lastIndexOf(" [");
            return from < 0 || to <= from ? all : all.substring(from + 1, to);
        }

        /// Text that wraps knows how high it is once it knows how wide it is, which is after the first
        /// layout: until then the last lines of an entry, its buttons, were cut off.
        private final class Changes extends Container {
            private int wide;

            Changes() {
                super(BoxLayout.y());
            }

            @Override
            public void layoutContainer() {
                super.layoutContainer();
                if (wide != getWidth()) {
                    wide = getWidth();
                    CN.callSerially(() -> {
                        revalidate();
                        // The entry asked for is further down than it was.
                        Container card = cards.get(picked);
                        if (card != null) {
                            scrollComponentToVisible(card);
                        }
                    });
                }
            }
        }

        private void hint(String text) {
            code.removeAll();
            code.add(BorderLayout.CENTER, new SpanLabel(text, "VizDetailText"));
        }

        /// Marks the change `id`, brings it into view and opens the code behind it; null
        /// clears the mark.
        void show(String id) {
            picked = id;
            // What the one before asked for can still arrive, and is not about this one.
            asked++;
            // An entry for several changes is in there for each of them.
            for (Container each : cards.values()) {
                each.setUIID("VizRow");
            }
            Container card = cards.get(id);
            if (card != null) {
                card.setUIID("VizRowOn");
            }
            if (card != null && list.getComponentForm() != null) {
                list.scrollComponentToVisible(card);
            }
            Map<String, Object> why = null;
            for (Map<String, Object> c : Data.maps(screen, "changes")) {
                if (id != null && id.equals(Data.s(c, "id")) && !Data.list(c, "causes").isEmpty()) {
                    why = causes.get(String.valueOf(Data.list(c, "causes").get(0)));
                }
            }
            if (why == null) {
                hint(id == null ? "Click a change, or an outlined component, to see the code behind it."
                        : "No changed rule or class explains this one. A dependency, data the screen loads, or "
                        + "code in a class the screen only calls into can do that.");
                Theme.applyScale(code);
                code.revalidate();
                return;
            }
            open(Data.s(why, "file", ""), Data.i(why, "line", 0), yes(why, "removed"));
            list.repaint();
        }

        private void open(final String path, final int line, final boolean removed) {
            final int turn = ++asked;
            app.ask(Place.fileDiff(path, since), fd -> {
                if (turn != asked) {
                    return;
                }
                if (Data.error(fd) != null) {
                    hint(path + ":" + line + "  " + Data.error(fd));
                } else {
                    final DiffView diff = new DiffView(fd, Data.language(path), 0, 0);
                    if (removed) {
                        diff.focusOld(line);
                    } else if (line > 0) {
                        diff.focus(line, line);
                    }
                    code.removeAll();
                    code.add(BorderLayout.NORTH, new Label(path, "VizLinkCaption"));
                    code.add(BorderLayout.CENTER, diff);
                    CN.callSerially(diff::scrollToFocus);
                }
                Theme.applyScale(code);
                code.revalidate();
            });
        }
    }
}
