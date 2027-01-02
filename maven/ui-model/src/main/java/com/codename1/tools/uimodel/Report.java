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

import java.io.BufferedOutputStream;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Base64;
import java.util.Collection;
import java.util.Collections;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

/// The result of a comparison, `report.json`: what the command line prints, the visualizer
/// shows and an agent reads. Verdicts are not in it as such -- `ui-review.jsonl` is where
/// they live -- but every answer made from it carries the state each change has there.
final class Report {
    /// Stands for a picture in the page until that is written.
    private static final String PICTURE = "cn1:ui-diff/picture/";
    static final String LIGHT = "-light";
    static final String DARK = "-dark";
    /// On the dark picture of a screen that is no other than the light one.
    static final String AS_LIGHT = "asLight";
    private static final String[] DIFFERENT = {ScreenDiff.CHANGED, ScreenDiff.ADDED, ScreenDiff.REMOVED};

    final JSONObject json;

    Report(JSONObject json) {
        this.json = json;
    }

    static Report read(File file) throws IOException {
        if (!file.isFile()) {
            File out = file.getAbsoluteFile().getParentFile().getParentFile();
            if (out != null && new File(out, UiDiffRun.LAST).isDirectory()) {
                throw new IOException("the screens are being compared right now; ask again in a moment. If nothing "
                        + "runs, that was ended before it was done: run cn1:ui-diff (Gradle: cn1UiDiff) again");
            }
            throw new IOException("no comparison has been made yet (" + file + "); run cn1:ui-diff, or in a Gradle "
                    + "project cn1UiDiff");
        }
        try {
            return new Report(new JSONObject(new String(Files.readAllBytes(file.toPath()), StandardCharsets.UTF_8)));
        } catch (JSONException e) {
            throw new IOException(file + " is not a report: " + e.getMessage(), e);
        }
    }

    void write(File file) throws IOException {
        Proc.mkdirs(file.getAbsoluteFile().getParentFile());
        // All of it or nothing: a build that is stopped here must not leave the half of a report.
        File part = new File(file.getPath() + ".part");
        Files.write(part.toPath(), json.toString(1).getBytes(StandardCharsets.UTF_8));
        Files.move(part.toPath(), file.toPath(), StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
    }

    // ------------------------------------------------------------ building

    /// @param about what was compared: `root`, `base`, `sha`, `against`
    static Report of(Map<String, String> about, List<ScreenDiff> screens) throws IOException {
        JSONObject r = new JSONObject().put("v", 1);
        for (Map.Entry<String, String> e : about.entrySet()) {
            r.put(e.getKey(), e.getValue());
        }
        Map<String, JSONObject> causes = new LinkedHashMap<String, JSONObject>();
        JSONArray list = new JSONArray();
        int dark = 0;
        int asLight = 0;
        for (ScreenDiff d : screens) {
            JSONObject s = screen(d, causes);
            list.put(s);
            for (String variant : strings(s.getJSONArray("variants"))) {
                dark += variant.endsWith(DARK) ? 1 : 0;
                asLight += s.getJSONObject("shots").getJSONObject(variant).has(AS_LIGHT) ? 1 : 0;
            }
        }
        if (dark > 0 && dark == asLight) {
            // Nobody looks at both to find out that there is nothing to see.
            String was = r.optString("note");
            r.put("note", (was.length() == 0 ? "" : was + "; ") + "every screen looks the same in dark mode as in light: "
                    + "the application has no dark styles, or it chooses its look itself");
        }
        JSONArray all = new JSONArray();
        for (JSONObject c : causes.values()) {
            all.put(c);
        }
        return new Report(r.put("screens", list).put("causes", all));
    }

    /// Whether two pictures are one and the same. The same tool wrote both, so their bytes tell.
    private static boolean isSame(File one, File two) throws IOException {
        return one != null && two != null && one.length() == two.length()
                && Arrays.equals(Files.readAllBytes(one.toPath()), Files.readAllBytes(two.toPath()));
    }

    private static JSONObject screen(ScreenDiff d, Map<String, JSONObject> causes) throws IOException {
        JSONObject s = new JSONObject().put("name", d.name).put("key", d.key).put("class", d.cls)
                .put("source", d.source)
                .put("origin", d.origin).put("state", d.state).put("reason", d.reason);
        JSONObject shots = new JSONObject();
        JSONArray order = new JSONArray();
        for (Map.Entry<String, ScreenDiff.Shot> e : d.shots.entrySet()) {
            ScreenDiff.Shot shot = e.getValue();
            JSONObject o = new JSONObject().put("fraction", shot.fraction);
            path(o, "before", shot.before);
            path(o, "after", shot.after);
            path(o, "diff", shot.diff);
            if (shot.filmBefore != null || shot.filmAfter != null) {
                o.put("film", film(shot));
            }
            if (e.getKey().endsWith(DARK)) {
                ScreenDiff.Shot light = d.shots.get(e.getKey().substring(0, e.getKey().length() - DARK.length())
                        + LIGHT);
                if (light != null && isSame(shot.after == null ? shot.before : shot.after,
                        shot.after == null ? light.before : light.after)) {
                    o.put(AS_LIGHT, true);
                }
            }
            shots.put(e.getKey(), o);
            order.put(e.getKey());
        }
        JSONArray changes = new JSONArray();
        for (Change c : d.changes) {
            changes.put(change(d, c, causes));
        }
        if (!d.gaps.isEmpty()) {
            s.put("gaps", new JSONArray(d.gaps));
        }
        if (!d.unseen.isEmpty()) {
            JSONArray unseen = new JSONArray();
            for (String identity : d.unseen) {
                unseen.put(identity.startsWith(Change.ADDED) ? identity : id(d, identity));
            }
            s.put("unseen", unseen);
        }
        return s.put("variants", order).put("shots", shots).put("changes", changes);
    }

    /// Both films of a shot: their frames, and all that is wrong with the one there is now.
    private static JSONObject film(ScreenDiff.Shot shot) {
        JSONObject o = new JSONObject();
        path(o, "sheet", shot.sheet);
        if (shot.filmNote.length() > 0) {
            o.put("note", shot.filmNote);
        }
        Film[] films = {shot.filmBefore, shot.filmAfter};
        for (int i = 0; i < films.length; i++) {
            Film f = films[i];
            if (f == null) {
                continue;
            }
            // With what showed for a moment in the middle, and after it what showed before it again.
            java.util.TreeMap<Integer, File> shown = new java.util.TreeMap<Integer, File>();
            for (Integer ms : f.frames) {
                shown.put(ms, f.picture(ms.intValue()));
            }
            for (Film.Problem p : f.problems) {
                File flash = f.flash(p);
                if (flash != null) {
                    if (!shown.containsKey(Integer.valueOf(p.ms + Film.STEP))) {
                        shown.put(Integer.valueOf(p.ms + Film.STEP), f.picture(f.at(p.ms)));
                    }
                    shown.put(Integer.valueOf(p.ms), flash);
                }
            }
            JSONArray frames = new JSONArray();
            for (Map.Entry<Integer, File> e : shown.entrySet()) {
                JSONObject frame = new JSONObject().put("ms", e.getKey());
                path(frame, "picture", e.getValue());
                frames.put(frame);
            }
            o.put(i == 0 ? "before" : "after", new JSONObject().put("end", f.end).put("cut", f.cut)
                    .put("trace", f.trace).put("length", f.length()).put("frames", frames));
        }
        JSONArray problems = new JSONArray();
        for (Film.Problem p : shot.filmAfter == null ? new ArrayList<Film.Problem>() : shot.filmAfter.problems) {
            JSONObject one = new JSONObject().put("kind", p.kind).put("ms", p.ms).put("component", p.component)
                    .put("class", p.cls).put("file", p.file).put("line", p.line).put("what", p.what)
                    .put("hint", p.isHint()).put("known", shot.known.contains(p.key()));
            path(one, "picture", shot.filmAfter.flash(p));
            problems.put(one);
        }
        return o.put("problems", problems);
    }

    private static void path(JSONObject o, String key, File f) {
        if (f != null) {
            o.put(key, f.getAbsolutePath());
        }
    }

    private static String id(ScreenDiff d, Change c) {
        return id(d, c.identity());
    }

    private static String id(ScreenDiff d, String identity) {
        return Hash.shortHash(d.key + "|" + identity);
    }

    private static JSONObject change(ScreenDiff d, Change c, Map<String, JSONObject> causes) {
        JSONObject o = new JSONObject().put("id", id(d, c)).put("kind", c.kind).put("component", c.component)
                .put("class", c.cls).put("uiid", c.uiid).put("unstable", c.unstable);
        if (c.isOfFilm()) {
            o.put("ms", c.problem == null ? 0 : c.problem.ms);
        }
        String values = c.values();
        o.put("summary", c.kind + " " + c.component + (values.length() == 0 ? "" : ": " + values));
        Change of = d.find(c.follows);
        if (of != null) {
            o.put("follows", id(d, of));
        }
        JSONObject prints = new JSONObject();
        JSONObject variants = new JSONObject();
        JSONArray order = new JSONArray();
        for (Map.Entry<String, Change.Sighting> e : c.sightings.entrySet()) {
            Change.Sighting seen = e.getValue();
            if (c.unstable || !seen.unstable) {
                prints.put(e.getKey(), seen.print());
            }
            JSONArray vs = new JSONArray();
            for (Change.Value v : seen.values) {
                JSONObject one = new JSONObject().put("property", v.isPlain() ? v.after : v.property);
                if (v.before != null && !v.isPlain()) {
                    one.put("before", v.before);
                }
                if (v.after != null && !v.isPlain()) {
                    one.put("after", v.after);
                }
                vs.put(one);
            }
            JSONObject variant = new JSONObject().put("values", vs);
            if (seen.before != null) {
                variant.put("before", new JSONArray(seen.before));
            }
            if (seen.after != null) {
                variant.put("after", new JSONArray(seen.after));
            }
            variants.put(e.getKey(), variant);
            order.put(e.getKey());
        }
        o.put("prints", prints).put("variants", order).put("seen", variants);
        JSONArray why = new JSONArray();
        for (Cause cause : c.causes) {
            JSONObject shared = causes.get(cause.id());
            if (shared == null) {
                shared = new JSONObject().put("id", cause.id()).put("type", cause.type).put("file", cause.file)
                        .put("line", cause.line).put("removed", cause.removed).put("what", cause.what)
                        .put("text", cause.describe()).put("screens", new JSONArray()).put("changes", new JSONArray());
                causes.put(cause.id(), shared);
            }
            if (!strings(shared.getJSONArray("screens")).contains(d.name)) {
                shared.getJSONArray("screens").put(d.name);
            }
            shared.getJSONArray("changes").put(o.getString("id"));
            why.put(cause.id());
        }
        return o.put("causes", why);
    }

    // ------------------------------------------------------------ reading

    static List<String> strings(JSONArray a) {
        List<String> out = new ArrayList<String>();
        for (int i = 0; a != null && i < a.length(); i++) {
            out.add(a.getString(i));
        }
        return out;
    }

    static List<JSONObject> objects(JSONArray a) {
        List<JSONObject> out = new ArrayList<JSONObject>();
        for (int i = 0; a != null && i < a.length(); i++) {
            out.add(a.getJSONObject(i));
        }
        return out;
    }

    List<JSONObject> screens() {
        return objects(json.getJSONArray("screens"));
    }

    static List<JSONObject> changes(JSONObject screen) {
        return objects(screen.getJSONArray("changes"));
    }

    static boolean isDifferent(JSONObject screen) {
        for (String s : DIFFERENT) {
            if (s.equals(screen.getString("state"))) {
                return true;
            }
        }
        return false;
    }

    JSONObject cause(String id) {
        for (JSONObject c : objects(json.getJSONArray("causes"))) {
            if (id.equals(c.getString("id"))) {
                return c;
            }
        }
        return null;
    }

    /// The one screen `nameOrId` means, or null: the screen of exactly that name, the one a
    /// change with that id is on, or the one of that form class. The class is last, and the
    /// screen the application starts on after the others: its form is usually listed by its own
    /// name as well, and a verdict on `HomeForm` is about that one.
    JSONObject find(String nameOrId) throws IOException {
        JSONObject start = null;
        List<String> names = new ArrayList<String>();
        JSONObject last = null;
        for (JSONObject s : screens()) {
            if (nameOrId.equals(s.getString("name"))) {
                return s;
            }
        }
        for (JSONObject s : screens()) {
            if (change(s, nameOrId) != null) {
                return s;
            }
            if (!matches(s, nameOrId)) {
                continue;
            }
            if ("_start".equals(s.getString("name"))) {
                start = s;
            } else {
                last = s;
                names.add(s.getString("name"));
            }
        }
        if (names.size() > 1) {
            throw new IOException(nameOrId + " is several screens, name one of them: " + String.join(", ", names));
        }
        return last == null ? start : last;
    }

    static JSONObject change(JSONObject screen, String id) {
        for (JSONObject c : changes(screen)) {
            if (id.equals(c.getString("id"))) {
                return c;
            }
        }
        return null;
    }

    /// The screens `expected` names: a form by its simple or full class name with every screen
    /// that shows it, or one shot of a flow. It never stands for two forms, or a change to the
    /// one nobody thought of would pass for expected.
    List<JSONObject> called(String expected) throws IOException {
        String e = expected.trim();
        String cls = null;
        Set<String> alike = new java.util.TreeSet<String>();
        List<JSONObject> shots = new ArrayList<JSONObject>();
        for (JSONObject s : screens()) {
            String name = s.getString("name");
            if (name.equals("start".equals(e) ? "_start" : e)) {
                if (!"form".equals(s.optString("source"))) {
                    return Collections.singletonList(s);
                }
                cls = classOf(s);
            }
            if (classOf(s).equals(e) || classOf(s).endsWith("." + e)) {
                alike.add(classOf(s));
            }
            if (name.endsWith("." + e)) {
                shots.add(s);
            }
        }
        if (cls == null && alike.contains(e)) {
            cls = e;
        }
        if (cls == null && alike.size() > 1) {
            throw new IOException(e + " is several forms, name one of them: " + String.join(", ", alike));
        }
        if (cls == null && alike.isEmpty()) {
            if (shots.size() > 1) {
                List<String> names = new ArrayList<String>();
                for (JSONObject s : shots) {
                    names.add(s.getString("name"));
                }
                throw new IOException(e + " is several screens, name one of them: " + String.join(", ", names));
            }
            return shots;
        }
        List<JSONObject> out = new ArrayList<JSONObject>();
        for (JSONObject s : screens()) {
            if (classOf(s).equals(cls == null ? alike.iterator().next() : cls)) {
                out.add(s);
            }
        }
        return out;
    }

    /// The form class a screen is for. A form that shows another one while it is being made is
    /// still itself.
    private static String classOf(JSONObject screen) {
        String origin = "form".equals(screen.optString("source")) ? screen.optString("origin") : "";
        return origin.length() > 0 ? origin : screen.optString("class");
    }

    /// What a screen is from one run to the next.
    static String key(JSONObject screen) {
        return screen.optString("key", screen.getString("name"));
    }

    private static boolean matches(JSONObject screen, String expected) {
        ScreenDiff d = new ScreenDiff(screen.getString("name"));
        d.cls = classOf(screen);
        return d.isCalled(expected);
    }

    /// Whether this run looked where change `gone` of a review was seen, so that not finding
    /// it means something. A screen that failed this time, a run of some forms or of light mode
    /// alone, two marks, and a flow that has the component ignored since say nothing about what
    /// they left out.
    private boolean isChecked(JSONObject gone) {
        List<String> looked = null;
        for (JSONObject s : screens()) {
            // By what it is: another form of the same simple name gives both of them longer names.
            if (gone.optString("key").equals(key(s))) {
                String state = s.getString("state");
                if (ScreenDiff.UNCOMPARED.equals(state) || ScreenDiff.UNCOVERED.equals(state)
                        || isUnseen(gone, strings(s.optJSONArray("unseen")))) {
                    return false;
                }
                looked = strings(s.getJSONArray("variants"));
            }
        }
        if (looked == null) {
            // The form itself was taken out again; for a flow it is only the flow that went.
            if (!json.optBoolean("everyScreen") || "flow".equals(gone.optString("source"))) {
                return false;
            }
            looked = strings(json.optJSONArray("variants"));
        }
        return looked.containsAll(gone.getJSONObject("prints").keySet());
    }

    /// Whether `gone` is one of the changes `unseen` has: by its id, or for a new component by what it is.
    private static boolean isUnseen(JSONObject gone, List<String> unseen) {
        String what = gone.optString("what");
        for (String u : unseen) {
            String rest = what.startsWith(u) ? what.substring(u.length()) : "?";
            if (u.equals(gone.getString("id")) || rest.length() == 0 || rest.charAt(0) == ':'
                    || rest.charAt(0) == ' ' && !rest.startsWith(" #")) {
                return true;
            }
        }
        return false;
    }

    Collection<String> changeIds() {
        Set<String> ids = new HashSet<String>();
        for (JSONObject s : screens()) {
            for (JSONObject c : changes(s)) {
                ids.add(c.getString("id"));
            }
        }
        return ids;
    }

    /// Screens that break an `expect` list: different without being on it, or not comparable,
    /// be it in one size or mode only.
    /// A form neither side can show without a flow is a gap in coverage and not among them,
    /// or no project with one could ever use `expect`.
    List<JSONObject> unexpected(Collection<String> expected) throws IOException {
        Set<String> named = new HashSet<String>();
        for (String e : expected) {
            for (JSONObject s : called(e)) {
                named.add(s.getString("name"));
            }
        }
        List<JSONObject> out = new ArrayList<JSONObject>();
        for (JSONObject s : screens()) {
            if (ScreenDiff.UNCOMPARED.equals(s.getString("state")) || s.has("gaps")
                    || isDifferent(s) && !named.contains(s.getString("name")) || !broken(s).isEmpty()) {
                out.add(s);
            }
        }
        return out;
    }

    /// The animations a change broke, on a screen that was meant to change too: nobody means that. Not
    /// those somebody approved all the same, in a report that has the verdicts.
    static List<JSONObject> broken(JSONObject screen) {
        List<JSONObject> out = new ArrayList<JSONObject>();
        for (JSONObject c : changes(screen)) {
            JSONObject review = c.optJSONObject("review");
            if (Change.BROKEN.equals(c.getString("kind")) && !c.getBoolean("unstable")
                    && (review == null || !Review.APPROVED.equals(review.optString("state")))) {
                out.add(c);
            }
        }
        return out;
    }

    /// The report with the state every change has in `review`, what was `resolved` since, and
    /// the rejections this run did not check.
    JSONObject withReview(Review review) {
        JSONObject r = new JSONObject(json.toString());
        for (JSONObject s : objects(r.getJSONArray("screens"))) {
            for (JSONObject c : changes(s)) {
                Review.Decision d = review.decide(c.getString("id"), c.getJSONObject("prints"));
                JSONObject v = new JSONObject().put("state", d.state);
                if (d.entry != null) {
                    v.put("by", d.entry.optString("by")).put("role", d.entry.optString("role"))
                            .put("when", d.entry.optString("when")).put("reason", d.entry.optString("reason"))
                            .put("verdict", d.entry.optString("verdict"));
                }
                JSONArray notes = new JSONArray();
                for (JSONObject e : review.about(c.getString("id"))) {
                    // Not what else it was given on: with a verdict on a screen that is all of the screen,
                    // in every change of it.
                    JSONObject note = new JSONObject();
                    for (String key : new String[]{"when", "by", "role", "verdict", "reason"}) {
                        note.put(key, e.optString(key));
                    }
                    notes.put(note);
                }
                c.put("review", v.put("log", notes));
            }
            Set<String> settled = new HashSet<String>();
            for (JSONObject c : changes(s)) {
                settle(s, c, review, settled);
            }
            int open = 0;
            for (JSONObject c : changes(s)) {
                if (!c.getBoolean("unstable")
                        && !Review.APPROVED.equals(c.getJSONObject("review").getString("state"))) {
                    open++;
                }
                if (isApart(s, c)) {
                    c.put("apart", true);
                }
            }
            s.put("open", open).put("review", state(s)).put("look", look(s));
        }
        JSONArray resolved = new JSONArray();
        JSONArray unchecked = new JSONArray();
        for (JSONObject g : review.gone(changeIds())) {
            if (isChecked(g)) {
                resolved.put(g);
            } else if (Review.REJECTED.equals(g.optString("verdict"))) {
                unchecked.put(g);
            }
        }
        return r.put("resolved", resolved).put("unchecked", unchecked)
                .put("reviewFile", review.getFile().getAbsolutePath());
    }

    /// What only follows from the change `id`, and is not noise.
    static List<JSONObject> followers(JSONObject screen, String id) {
        List<JSONObject> out = new ArrayList<JSONObject>();
        Set<String> of = new HashSet<String>(java.util.Collections.singleton(id));
        boolean more = true;
        while (more) {
            more = false;
            for (JSONObject c : changes(screen)) {
                // In one size it can follow from a change that follows from a third in another.
                if (of.contains(c.optString("follows")) && of.add(c.getString("id"))) {
                    more = true;
                    if (!c.getBoolean("unstable")) {
                        out.add(c);
                    }
                }
            }
        }
        return out;
    }

    /// Stands for all that `screen` shows, so that a verdict can say what it was given on.
    static String look(JSONObject screen) {
        StringBuilder b = new StringBuilder(screen.getString("state"));
        for (JSONObject c : changes(screen)) {
            b.append('|').append(c.getString("id"));
            JSONObject prints = c.getJSONObject("prints");
            for (String variant : new java.util.TreeSet<String>(prints.keySet())) {
                b.append(' ').append(variant).append(' ').append(prints.getString(variant));
            }
        }
        return Hash.of(b.toString(), 12);
    }

    /// Gives `c` the state of the change that put it in another place, unless somebody rejected it by
    /// itself. It can have looked like noise when that one was decided on, beside something that is
    /// another every time, or have been pushed less far. Of one in another size that is not said:
    /// what follows is worked out, and that is worth a look.
    private static void settle(JSONObject screen, JSONObject c, Review review, Set<String> settled) {
        if (!settled.add(c.getString("id")) || !c.has("follows")) {
            return;
        }
        JSONObject of = change(screen, c.getString("follows"));
        if (of == null) {
            return;
        }
        settle(screen, of, review, settled);
        JSONObject is = c.getJSONObject("review");
        if (c.getBoolean("unstable") || of.getBoolean("unstable") || !Change.MOVED.equals(c.getString("kind"))
                || Review.APPROVED.equals(is.getString("state")) || review.isRejectedByItself(c.getString("id"))) {
            return;
        }
        // Not with who gave a verdict on it before, which is not the one it has now.
        for (String key : new ArrayList<String>(is.keySet())) {
            if (!"log".equals(key)) {
                is.remove(key);
            }
        }
        for (String key : of.getJSONObject("review").keySet()) {
            if (!"log".equals(key)) {
                is.put(key, of.getJSONObject("review").get(key));
            }
        }
    }

    /// Whether a change that follows from another has to be listed all the same: that one is
    /// approved and this one is not, or the screen would be open and nothing on it would say why.
    private static boolean isApart(JSONObject screen, JSONObject c) {
        if (!c.has("follows") || c.getBoolean("unstable")) {
            return false;
        }
        String state = c.getJSONObject("review").getString("state");
        JSONObject of = change(screen, c.getString("follows"));
        return !Review.APPROVED.equals(state) && (of == null || of.getBoolean("unstable")
                || !state.equals(of.getJSONObject("review").getString("state")));
    }

    /// The state of a screen as a whole: rejected before reopened before new, and approved
    /// only when everything on it is.
    private static String state(JSONObject screen) {
        Set<String> states = new HashSet<String>();
        for (JSONObject c : changes(screen)) {
            if (!c.getBoolean("unstable")) {
                states.add(c.getJSONObject("review").getString("state"));
            }
        }
        for (String s : new String[]{Review.REJECTED, Review.REOPENED, Review.NEW, Review.APPROVED}) {
            if (states.contains(s)) {
                return s;
            }
        }
        return "";
    }

    // ------------------------------------------------------------ the page

    /// One self-contained page with every screen that differs side by side.
    void writePage(File file, Review review) throws IOException {
        JSONObject r = withReview(review);
        List<File> pictures = new ArrayList<File>();
        for (JSONObject s : objects(r.getJSONArray("screens"))) {
            JSONObject shots = s.getJSONObject("shots");
            for (String variant : shots.keySet()) {
                JSONObject shot = shots.getJSONObject(variant);
                for (String side : new String[]{"before", "after", "diff"}) {
                    String path = shot.optString(side);
                    shot.remove(side);
                    if (path.length() > 0 && isDifferent(s) && new File(path).isFile()) {
                        shot.put(side, PICTURE + pictures.size());
                        pictures.add(new File(path));
                    }
                }
                embed(shot.optJSONObject("film"), isDifferent(s), pictures);
            }
        }
        // An application's own text can hold "</script>", which ends the script element, or
        // "<!--<script>", after which its real end is not one. In JSON a "<" is only ever text.
        String data = r.toString().replace("<", "\\u003c");
        String page = resource("report.html").replace("/*REPORT*/null", data);
        // One picture at a time: those of a new theme in a large application are not to be held
        // in memory together, let alone as text. The keys are not in the order they were added.
        // Beside the page and then in its place: a browser can be reading it, and a shell and the window write one.
        File part = new File(file.getPath() + "." + java.util.UUID.randomUUID() + ".part");
        try {
            writePage(page, pictures, part);
            Files.move(part.toPath(), file.toPath(), StandardCopyOption.REPLACE_EXISTING,
                    StandardCopyOption.ATOMIC_MOVE);
        } finally {
            Files.deleteIfExists(part.toPath());
        }
    }

    private static void embed(JSONObject film, boolean shown, List<File> pictures) {
        if (film == null) {
            return;
        }
        film.remove("sheet");
        List<JSONObject> of = objects(film.getJSONArray("problems"));
        for (String side : new String[]{"before", "after"}) {
            if (film.has(side)) {
                of.addAll(objects(film.getJSONObject(side).getJSONArray("frames")));
            }
        }
        for (JSONObject o : of) {
            String path = o.optString("picture");
            o.remove("picture");
            if (shown && path.length() > 0 && new File(path).isFile()) {
                o.put("picture", PICTURE + pictures.size());
                pictures.add(new File(path));
            }
        }
    }

    private static void writePage(String page, List<File> pictures, File file) throws IOException {
        try (OutputStream out = new BufferedOutputStream(new FileOutputStream(file))) {
            Matcher m = Pattern.compile("\"" + PICTURE + "(\\d+)\"").matcher(page);
            int at = 0;
            while (m.find()) {
                out.write(page.substring(at, m.start()).getBytes(StandardCharsets.UTF_8));
                out.write("\"data:image/png;base64,".getBytes(StandardCharsets.UTF_8));
                out.write(Base64.getEncoder().encode(Files.readAllBytes(
                        pictures.get(Integer.parseInt(m.group(1))).toPath())));
                out.write('"');
                at = m.end();
            }
            out.write(page.substring(at).getBytes(StandardCharsets.UTF_8));
        }
    }

    static String resource(String name) throws IOException {
        try (InputStream in = Report.class.getResourceAsStream(name)) {
            if (in == null) {
                throw new IOException("the ui-model jar has no " + name);
            }
            ByteArrayOutputStream bo = new ByteArrayOutputStream();
            byte[] buf = new byte[8192];
            for (int n = in.read(buf); n > 0; n = in.read(buf)) {
                bo.write(buf, 0, n);
            }
            return new String(bo.toByteArray(), StandardCharsets.UTF_8);
        }
    }
}
