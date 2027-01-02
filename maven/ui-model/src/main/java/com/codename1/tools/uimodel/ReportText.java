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
import java.util.List;
import org.json.JSONArray;
import org.json.JSONObject;

/// A report as lines of text, for an agent and for a build log. It is made from
/// `Report.withReview`, and never leaves a screen out silently: what is approved, noisy or
/// was not captured is listed with that word.
final class ReportText {
    /// How many of the resizes that follow from a change the list names.
    private static final int NAMED = 3;

    private final JSONObject r;
    private final StringBuilder out = new StringBuilder();

    private ReportText(JSONObject r) {
        this.r = r;
    }

    /// Every screen, a line per change.
    static String list(JSONObject report) {
        ReportText t = new ReportText(report);
        t.head();
        for (String state : new String[]{ScreenDiff.CHANGED, ScreenDiff.ADDED, ScreenDiff.REMOVED,
                ScreenDiff.UNCOMPARED, ScreenDiff.UNSTABLE, ScreenDiff.UNCOVERED}) {
            for (JSONObject s : Report.objects(report.getJSONArray("screens"))) {
                if (state.equals(s.getString("state"))) {
                    t.screen(s, false);
                }
            }
        }
        t.known();
        t.unchanged();
        t.causes();
        t.resolved();
        t.unchecked();
        return t.out.toString();
    }

    /// One screen in full: its pictures, and every value of every change in every variant.
    static String show(JSONObject report, JSONObject screen) {
        ReportText t = new ReportText(report);
        t.screen(screen, true);
        if (screen.optString("look").length() > 0) {
            t.line("  to decide on what is shown here and on nothing newer: --look " + screen.getString("look"));
        }
        return t.out.toString();
    }

    private void head() {
        int different = 0;
        int open = 0;
        List<JSONObject> screens = Report.objects(r.getJSONArray("screens"));
        for (JSONObject s : screens) {
            if (Report.isDifferent(s)) {
                different++;
                open += s.getInt("open") > 0 ? 1 : 0;
            }
        }
        line("UI diff: " + r.optString("against") + " against " + r.optString("base"));
        line(screens.size() + " screens, " + different + " different, " + open + " with changes not approved");
        if (r.optString("note").length() > 0) {
            line("Note: " + r.getString("note"));
        }
    }

    private void line(String s) {
        out.append(s).append('\n');
    }

    private void screen(JSONObject s, boolean full) {
        String review = s.optString("review");
        line("");
        line(s.getString("state").toUpperCase(java.util.Locale.ROOT) + " " + s.getString("name")
                + (s.optString("class").length() == 0 || s.getString("class").endsWith("." + s.getString("name")) ? ""
                : " (" + s.getString("class") + ")")
                + (Report.isDifferent(s) && review.length() > 0 ? " [" + review + "]" : ""));
        if (s.optString("reason").length() > 0) {
            line("  " + s.getString("reason"));
        }
        List<JSONObject> changes = Report.changes(s);
        List<String> all = Report.strings(s.getJSONArray("variants"));
        for (JSONObject c : changes) {
            if (full || !c.has("follows") || c.optBoolean("apart")) {
                change(c, all, changes, full);
            }
        }
        films(s, all, full);
        if (full) {
            JSONObject shots = s.getJSONObject("shots");
            for (String variant : all) {
                JSONObject shot = shots.getJSONObject(variant);
                line("  pictures " + variant + " (" + Math.round(shot.getDouble("fraction") * 1000) / 10.0
                        + "% of the screen differs)");
                for (String side : new String[]{"before", "after", "diff"}) {
                    if (shot.has(side)) {
                        line("    " + side + " " + shot.getString(side));
                    }
                }
            }
        }
    }

    /// What is known of the animations and is no change, and with `full` where the frames are.
    private void films(JSONObject s, List<String> all, boolean full) {
        List<String> said = new ArrayList<String>();
        for (String variant : all) {
            JSONObject film = s.getJSONObject("shots").getJSONObject(variant).optJSONObject("film");
            if (film == null) {
                continue;
            }
            if (full) {
                JSONObject b = film.optJSONObject("before");
                JSONObject a = film.optJSONObject("after");
                line("  film " + variant + ": " + (b == null ? "none" : b.getString("length")) + " -> "
                        + (a == null ? "none" : a.getString("length")));
                if (film.has("sheet")) {
                    line("    frames side by side " + film.getString("sheet"));
                }
                JSONArray frames = (a == null ? b : a).getJSONArray("frames");
                line("    frames " + new java.io.File(frames.getJSONObject(0).getString("picture")).getParent());
                String dark = variant.substring(0, variant.lastIndexOf('-') + 1) + "dark";
                if (!variant.equals(dark) && all.contains(dark)
                        && !s.getJSONObject("shots").getJSONObject(dark).has("film")) {
                    line("    filmed in light mode only: things move the same in dark mode");
                }
                if (film.has("note")) {
                    line("    " + film.getString("note"));
                }
            }
            for (JSONObject p : Report.objects(film.getJSONArray("problems"))) {
                if (full && p.has("picture")) {
                    line("    at " + p.getInt("ms") + " ms it showed this for a moment " + p.getString("picture"));
                }
                if (p.getBoolean("hint") ? full : p.getBoolean("known")) {
                    String text = (p.getBoolean("hint") ? "hint: " : "broken at the base too: ")
                            + p.getString("component") + ": " + p.getString("what")
                            + (p.getInt("line") == 0 ? "" : " (" + p.getString("file") + ":" + p.getInt("line") + ")");
                    if (!said.contains(text)) {
                        said.add(text);
                        line("  " + text);
                    }
                }
            }
        }
    }

    /// How many layout changes only follow from `c`, and the ones that resized something: that
    /// they follow is worked out and not known, and a size is what somebody might have set.
    private void following(JSONObject c, List<JSONObject> changes) {
        int follow = 0;
        List<String> resized = new ArrayList<String>();
        for (JSONObject other : changes) {
            if (c.getString("id").equals(other.optString("follows"))) {
                follow++;
                if (Change.RESIZED.equals(other.getString("kind")) && !other.optBoolean("apart")) {
                    resized.add(other.getString("summary"));
                }
            }
        }
        if (follow == 0) {
            return;
        }
        int shown = Math.min(resized.size(), NAMED);
        line("      " + follow + (follow == 1 ? " layout change follows" : " layout changes follow")
                + (shown == 0 ? "" : ", " + (shown < follow ? "among them " : "") + String.join("; ",
                resized.subList(0, shown))));
    }

    private void change(JSONObject c, List<String> all, List<JSONObject> changes, boolean full) {
        List<String> in = Report.strings(c.getJSONArray("variants"));
        JSONObject review = c.getJSONObject("review");
        String state = c.getBoolean("unstable") ? "unstable" : review.getString("state");
        line("  " + c.getString("id") + " [" + state + "] " + c.getString("summary")
                + (all.isEmpty() || in.size() == all.size() ? "" : " (" + String.join(", ", in) + " only)"));
        if (review.optString("reason").length() > 0) {
            line("      " + review.getString("verdict") + " by " + who(review) + ": "
                    + review.getString("reason"));
        }
        for (String cause : Report.strings(c.getJSONArray("causes"))) {
            line("      from " + new Report(r).cause(cause).getString("text"));
        }
        if (!full) {
            following(c, changes);
            return;
        }
        if (c.has("follows")) {
            line("      follows " + c.getString("follows"));
        }
        JSONObject seen = c.getJSONObject("seen");
        for (String variant : in) {
            JSONObject v = seen.getJSONObject(variant);
            List<String> values = new ArrayList<String>();
            for (JSONObject one : Report.objects(v.getJSONArray("values"))) {
                values.add(one.getString("property") + (one.has("before") || one.has("after")
                        ? " " + one.optString("before", "none") + " -> " + one.optString("after", "none") : ""));
            }
            JSONArray b = v.has("after") ? v.getJSONArray("after") : v.optJSONArray("before");
            if (b != null) {
                values.add("at " + b.getInt(0) + "," + b.getInt(1) + " " + b.getInt(2) + "x" + b.getInt(3));
            }
            if (!values.isEmpty()) {
                line("      " + variant + ": " + String.join("; ", values));
            }
        }
        for (JSONObject e : Report.objects(review.getJSONArray("log"))) {
            line("      " + e.optString("when") + " " + e.optString("verdict") + " by " + e.optString("by") + " ("
                    + e.optString("role") + ")" + (e.optString("reason").length() == 0 ? "" : ": "
                    + e.optString("reason")));
        }
    }

    /// Who gave a verdict, and that it was an assistant when its name does not say so.
    private static String who(JSONObject verdict) {
        String by = verdict.optString("by");
        boolean says = UiModelSession.PERSON.equals(verdict.optString("role")) || UiModelSession.AGENT.equals(by);
        return by + (says ? "" : " (" + UiModelSession.AGENT + ")");
    }

    /// Animations that are broken on a screen with no change to list.
    private void known() {
        for (JSONObject s : Report.objects(r.getJSONArray("screens"))) {
            if (!ScreenDiff.UNCHANGED.equals(s.getString("state"))) {
                continue;
            }
            int from = out.length();
            films(s, Report.strings(s.getJSONArray("variants")), false);
            if (out.length() > from) {
                out.insert(from, "\nUNCHANGED " + s.getString("name") + "\n");
            }
        }
    }

    private void unchanged() {
        List<String> names = new ArrayList<String>();
        for (JSONObject s : Report.objects(r.getJSONArray("screens"))) {
            if (ScreenDiff.UNCHANGED.equals(s.getString("state"))) {
                String reason = s.optString("reason");
                names.add(s.getString("name") + (reason.length() == 0 ? "" : " (" + reason + ")"));
            }
        }
        if (!names.isEmpty()) {
            line("");
            line("UNCHANGED " + String.join(", ", names));
        }
    }

    /// Lines of the change that several screens answer to.
    private void causes() {
        boolean first = true;
        for (JSONObject c : Report.objects(r.getJSONArray("causes"))) {
            List<String> screens = Report.strings(c.getJSONArray("screens"));
            if (screens.size() > 1) {
                if (first) {
                    line("");
                    line("ONE LINE, SEVERAL SCREENS");
                    first = false;
                }
                line("  " + c.getString("text") + "  ->  " + String.join(", ", screens));
            }
        }
    }

    private void resolved() {
        List<JSONObject> gone = Report.objects(r.optJSONArray("resolved"));
        if (gone.isEmpty()) {
            return;
        }
        line("");
        line("NO LONGER THERE");
        for (JSONObject g : gone) {
            line("  " + g.getString("id") + " [" + (Review.REJECTED.equals(g.optString("verdict")) ? "resolved"
                    : "was approved") + "] " + g.optString("screen") + ": " + g.optString("what"));
        }
    }

    /// A rejection nobody looked at again must not pass for one that was dealt with.
    private void unchecked() {
        List<JSONObject> left = Report.objects(r.optJSONArray("unchecked"));
        if (left.isEmpty()) {
            return;
        }
        line("");
        line("REJECTED AND NOT CHECKED THIS TIME (the screen or a size it was seen in was not compared, or a flow "
                + "ignores it)");
        for (JSONObject g : left) {
            line("  " + g.getString("id") + " [rejected] " + g.optString("screen") + ": " + g.optString("what")
                    + " -- " + who(g) + ": " + g.optString("reason"));
        }
    }
}
