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
import java.util.Set;

/// Everything the advisor has to say about one application. The same project always gives the
/// same report: it holds no times and no absolute paths, and every list has a fixed order.
public final class Report {
    private final String name;
    private final String packageName;
    private final Set<String> features;
    private final List<Check> checks;
    private final List<Permission> permissions;
    private final List<HintRow> hints;
    private final List<String> manual;
    private final Set<Target> targets;

    Report(String name, String packageName, Set<String> features, List<Check> checks, List<Permission> permissions,
           List<HintRow> hints, List<String> manual, Set<Target> targets) {
        this.name = name;
        this.packageName = packageName;
        this.features = features;
        this.checks = Collections.unmodifiableList(checks);
        this.permissions = permissions;
        this.hints = hints;
        this.manual = Collections.unmodifiableList(manual);
        this.targets = targets;
    }

    /// The application's name.
    public String name() {
        return name;
    }

    /// Its package.
    public String packageName() {
        return packageName;
    }

    /// What it does that reviewers look at, sorted.
    public Set<String> features() {
        return Collections.unmodifiableSet(features);
    }

    /// Every row, in the order of the rules.
    public List<Check> checks() {
        return checks;
    }

    /// What it asks for on each platform.
    public List<Permission> permissions() {
        return Collections.unmodifiableList(permissions);
    }

    /// The build hints in effect.
    public List<HintRow> hints() {
        return Collections.unmodifiableList(hints);
    }

    /// What only the developer can confirm.
    public List<String> manual() {
        return manual;
    }

    /// The platforms the project is set up for. Watch and TV need a hint.
    public Set<Target> targets() {
        return Collections.unmodifiableSet(targets);
    }

    /// How many rows have this outcome. An accepted finding is not counted.
    public int count(Outcome outcome) {
        return count(outcome, null);
    }

    /// The same for the rules about one platform, or for all when `target` is null.
    public int count(Outcome outcome, Target target) {
        int n = 0;
        for (Check c : checks) {
            if (c.outcome() == outcome && c.accepted() == null
                    && (target == null || c.rule().targets().contains(target))) {
                n++;
            }
        }
        return n;
    }

    /// How many findings the developer accepted.
    public int accepted() {
        return checks.size() - notAccepted().size();
    }

    private List<Check> notAccepted() {
        List<Check> out = new ArrayList<Check>();
        for (Check c : checks) {
            if (c.accepted() == null) {
                out.add(c);
            }
        }
        return out;
    }

    /// The worst open outcome for a platform: a finding, or PASS.
    public Outcome verdict(Target target) {
        for (Outcome o : new Outcome[] {Outcome.BLOCKER, Outcome.WARNING, Outcome.NOTE}) {
            if (count(o, target) > 0) {
                return o;
            }
        }
        return Outcome.PASS;
    }

    /// Whether an open finding is `limit` or worse. Null never fails.
    public boolean fails(Outcome limit) {
        for (Check c : Check.open(checks)) {
            if (limit != null && c.outcome().atLeast(limit)) {
                return true;
            }
        }
        return false;
    }

    /// The report as JSON.
    public String toJson() {
        StringBuilder sb = new StringBuilder(65536);
        Json.Writer w = new Json.Writer(sb);
        w.beginObject().name("name").value(name).name("package").value(packageName);
        w.name("counts").beginObject();
        for (Outcome o : Outcome.values()) {
            w.name(o.name()).value(count(o));
        }
        w.name("ACCEPTED").value(accepted()).endObject();
        w.name("features").beginArray();
        for (String f : features) {
            w.value(f);
        }
        w.endArray().name("targets").beginArray();
        for (Target t : Target.values()) {
            w.beginObject().name("id").value(t.name()).name("label").value(t.label()).name("store").value(t.store());
            w.name("active").value(targets.contains(t)).name("verdict").value(verdict(t).name());
            for (Outcome o : Outcome.values()) {
                w.name(o.name()).value(count(o, t));
            }
            w.endObject();
        }
        w.endArray().name("checks").beginArray();
        for (Check c : checks) {
            check(w, c);
        }
        w.endArray().name("permissions").beginArray();
        for (Permission p : permissions) {
            w.beginObject().name("target").value(p.target().name()).name("kind").value(p.kind()).name("name")
                    .value(p.name()).name("level").value(p.level().name()).name("detail").value(p.detail()).name("danger")
                    .value(p.danger()).name("advice").value(p.advice()).name("reasons").beginArray();
            for (Permission.Reason r : p.reasons()) {
                w.beginObject().name("text").value(r.text()).name("where").value(r.where()).endObject();
            }
            w.endArray().endObject();
        }
        w.endArray().name("hints").beginArray();
        for (HintRow h : hints) {
            w.beginObject().name("name").value(h.name()).name("value").value(h.value()).name("source").value(h.source())
                    .name("where").value(h.where()).name("platform").value(h.platform()).name("outcome")
                    .value(h.outcome().name()).name("message").value(h.message()).name("doc").value(h.doc()).endObject();
        }
        w.endArray().name("manual").beginArray();
        for (String m : manual) {
            w.value(m);
        }
        w.endArray().endObject();
        return sb.append('\n').toString();
    }

    private static void check(Json.Writer w, Check c) {
        w.beginObject().name("id").value(c.rule().id()).name("area").value(c.rule().area()).name("title")
                .value(c.rule().title()).name("policy").value(c.rule().policy()).name("outcome").value(c.outcome().name())
                .name("where").value(c.where()).name("subject").value(c.subject()).name("message").value(c.message()).name("advice").value(c.advice());
        w.name("targets").beginArray();
        for (Target t : c.rule().targets()) {
            w.value(t.name());
        }
        w.endArray();
        if (c.accepted() != null) {
            w.name("accepted").value(c.accepted());
        }
        if (c.fix() != null) {
            w.name("fix").beginObject().name("hint").value(c.fix().hint());
            // Without a value it removes the hint, so one that needs a text and has no example says nothing.
            if (c.fix().value() != null || !c.fix().needsText()) {
                w.name("value").value(c.fix().value());
            }
            w.name("needsText").value(c.fix().needsText()).endObject();
        }
        if (c.change() != null) {
            w.name("change").beginObject().name("path").value(c.change().path()).name("line").value(c.change().line())
                    .name("text").value(c.change().text()).name("there").value(c.change().isThere()).endObject();
        }
        Suggestion s = c.suggestion();
        if (s != null) {
            w.name("suggestion").beginObject().name("title").value(s.title()).name("ready").value(s.isReady())
                    .name("code").value(s.isCode()).name("removed").beginArray();
            for (String l : s.removed()) {
                w.value(l);
            }
            w.endArray().name("added").beginArray();
            for (String l : s.added()) {
                w.value(l);
            }
            w.endArray().endObject();
        }
        w.endObject();
    }

    /// The report for a terminal: the findings, what was accepted, and what is left to confirm.
    public String toText() {
        StringBuilder sb = new StringBuilder(4096);
        sb.append("App Advisor: ").append(name).append(" (").append(packageName).append(")\n");
        sb.append(summary()).append('\n').append(uses()).append('\n');
        for (Check c : checks) {
            if (c.isOpen()) {
                sb.append("\n[").append(c.outcome()).append("] ").append(c.rule().id()).append("  ").append(c.where())
                        .append("\n  ").append(c.message()).append("\n  Fix: ").append(c.advice()).append("\n  In: ").append(change(c)).append('\n');
            }
        }
        section(sb, "\nNOT CHECKED\n", Outcome.NOT_CHECKED);
        sb.append("\nPERMISSIONS\n");
        for (Permission p : permissions) {
            sb.append("  ").append(p.target().label()).append(": ").append(p.name()).append(" (")
                    .append(p.level().label()).append("). ").append(why(p)).append('\n');
        }
        if (accepted() > 0) {
            sb.append("\nDISMISSED\n");
            for (Check c : checks) {
                if (c.accepted() != null) {
                    sb.append("  ").append(c.rule().id()).append("  ").append(c.where()).append(": ").append(c.accepted())
                            .append('\n');
                }
            }
        }
        sb.append("\nCONFIRM YOURSELF\n");
        for (String m : manual) {
            sb.append("  - ").append(m).append('\n');
        }
        return sb.toString();
    }

    private void section(StringBuilder sb, String title, Outcome outcome) {
        if (count(outcome) == 0) {
            return;
        }
        sb.append(title);
        for (Check c : checks) {
            if (c.outcome() == outcome) {
                sb.append("  ").append(c.rule().id()).append(": ").append(c.message()).append(' ').append(c.advice())
                        .append('\n');
            }
        }
    }

    private String plural(Outcome o, String word) {
        return count(o) + " " + word + (count(o) == 1 ? ", " : "s, ");
    }

    private String summary() {
        return plural(Outcome.BLOCKER, "blocker") + plural(Outcome.WARNING, "warning") + plural(Outcome.NOTE, "note") + count(Outcome.PASS) + " passed, " + count(Outcome.NOT_CHECKED) + " not checked, "
                + count(Outcome.NOT_APPLICABLE) + " do not apply" + (accepted() > 0 ? ", " + accepted() + " dismissed" : "");
    }

    /// What it does that a privacy policy has to name.
    private String uses() {
        return "Uses: " + (features.isEmpty() ? "nothing beyond the permissions listed here" : String.join(", ", features));
    }

    private static String why(Permission p) {
        StringBuilder why = new StringBuilder();
        for (Permission.Reason r : p.reasons()) {
            why.append(why.length() == 0 ? "" : ", ").append(r.text())
                    .append(r.where().isEmpty() ? "" : " in " + r.where());
        }
        return why.length() == 0 ? "Every build has it" : line(why.toString());
    }

    /// The place to change, and the line to add there when it is not set yet.
    private static String change(Check c) {
        Place p = c.change();
        if (p == null) {
            return c.where();
        }
        return p.isThere() || p.line() == 0 ? p + (p.isThere() ? "" : " (to be made)") : p.path() + ", add " + p.text();
    }

    /// What a build says can take several lines, and a list entry ends at the first.
    private static String line(String s) {
        return s.replaceAll("\\s+", " ").trim();
    }

    /// The report as a Markdown checklist to walk through before the upload.
    public String toMarkdown() {
        StringBuilder sb = new StringBuilder(8192);
        sb.append("# ").append(name).append(": before you submit\n\n").append(summary()).append(".\n\n")
                .append(uses()).append("\n\n## Findings\n\n");
        if (Check.open(checks).isEmpty()) {
            sb.append("None.\n");
        }
        for (Check c : Check.open(checks)) {
            sb.append("- [ ] **").append(c.outcome()).append(' ').append(c.rule().id()).append("** ")
                    .append(c.where().isEmpty() ? "" : '`' + c.where() + "` ").append(line(c.message())).append(" Fix: ")
                    .append(c.advice()).append(" In `").append(change(c)).append("`.\n");
        }
        sb.append("\n## Permissions\n\n| Platform | Permission | Level | Why |\n|---|---|---|---|\n");
        for (Permission p : permissions) {
            sb.append("| ").append(p.target().label()).append(" | ").append(p.name()).append(" | ").append(p.level().label())
                    .append(" | ").append(why(p).replace("|", "\\|"))
                    .append(" |\n");
        }
        if (count(Outcome.NOT_CHECKED) > 0) {
            sb.append("\n## Not checked\n\n");
            for (Check c : checks) {
                if (c.outcome() == Outcome.NOT_CHECKED) {
                    sb.append("- [ ] ").append(c.rule().title()).append(": ").append(line(c.message())).append(' ')
                            .append(c.advice()).append('\n');
                }
            }
        }
        if (!hints.isEmpty()) {
            sb.append("\n## Build hints\n\n| Hint | Value | Set in | |\n|---|---|---|---|\n");
            for (HintRow h : hints) {
                sb.append("| ").append(h.name()).append(" | ").append(line(h.value()).replace("|", "\\|")).append(" | ")
                        .append(h.where()).append(" | ").append(line(h.message()).replace("|", "\\|")).append(" |\n");
            }
        }
        if (count(Outcome.PASS) > 0) {
            sb.append("\n## Passed\n\n");
            for (Check c : checks) {
                if (c.outcome() == Outcome.PASS) {
                    sb.append("- [x] ").append(c.rule().title()).append(": ").append(line(c.message())).append('\n');
                }
            }
        }
        if (accepted() > 0) {
            sb.append("\n## Draft of the review notes\n\nA reviewer may trip over what was dismissed here. Answer it first.\n\n");
            Set<String> seen = new java.util.LinkedHashSet<String>();
            for (Check c : checks) {
                if (c.accepted() != null && seen.add(c.accepted())) {
                    sb.append("- ").append(c.accepted()).append('\n');
                }
            }
        }
        sb.append("\n## Confirm yourself\n\n");
        for (String m : manual) {
            sb.append("- [ ] ").append(m).append('\n');
        }
        return sb.toString();
    }
}
