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

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/// What the working tree changed since the base revision, as evidence for the differences
/// on screen: the stylesheet rules, and the added and removed lines of everything else.
///
/// The link from a difference to a line is made by what both name -- a UIID, a component's
/// name, the words on it -- so it works for Java, Kotlin, a `.gui` file or a resource
/// bundle alike, and is a pointer for the reader, not a proof.
final class SourceChanges {
    private static final int MAX_CAUSES = 3;
    private static final long MAX_FILE = 2_000_000;
    private static final int EXACT = 3;
    /// A statement of more lines than this is taken line by line.
    private static final int MAX_STATEMENT = 12;
    /// How many letters of an edited string say that a longer text is made with it.
    private static final int PIECE = 4;
    /// Possessive: a pattern that can go back takes a level of the stack for every letter, and a picture
    /// can be one string of a hundred thousand.
    private static final Pattern STRING =
            Pattern.compile("\"((?:[^\"\\\\]++|\\\\.)*+)\"|'((?:[^'\\\\]++|\\\\.)*+)'");
    private static final Pattern PLACE = Pattern.compile("\\{\\d*\\}|%[sd]|\\$\\{[^}]*\\}|\\$\\w+");
    private static final Pattern PHRASE = Pattern.compile("\\p{L}[,;:]? \\p{L}");
    /// Where a line is: see `Near`.
    /// What an animation is made with.
    private static final Pattern MOTION = Pattern.compile("[aA]nimat|Transition|Motion|[rR]evalidate|morph");
    private static final int OWN = 0;
    private static final int USED = 1;
    private static final int OTHER = 2;

    /// An added line, or a removed one with the line number it had.
    private static final class Line {
        final String file;
        final int number;
        final boolean removed;
        final String text;
        /// The whole of what the line is a part of: the style of a label is often on the next one.
        String statement;
        /// Whether the very same line was taken out, or put in, somewhere else in the file.
        boolean moved;

        Line(String file, int number, boolean removed, String text) {
            this.file = file;
            this.number = number;
            this.removed = removed;
            this.text = text;
            statement = text;
        }
    }

    /// A stylesheet and what changed in it.
    private static final class Sheet {
        final String file;
        final List<Css.RuleChange> rules;

        Sheet(String file, List<Css.RuleChange> rules) {
            this.file = file;
            this.rules = rules;
        }
    }

    private final File root;
    private final List<Line> lines = new ArrayList<Line>();
    private final List<Sheet> sheets = new ArrayList<Sheet>();
    private static final Pattern PACKAGE = Pattern.compile("(?m)^\\s*package\\s+([\\w.]+)");
    private static final Pattern COMMENT = Pattern.compile("(?s)/\\*.*?\\*/");

    /// The project's sources, changed or not, the file of each class asked for, and what was read of it.
    /// A changed one is named by the difference as well as by the list of files.
    private final Set<String> sources = new LinkedHashSet<String>();
    private final Map<String, String> files = new HashMap<String, String>();
    private final Map<String, String> texts = new HashMap<String, String>();
    /// Whether `Line.moved` is known.
    private boolean paired;
    private final Map<List<String>, Near> known = new HashMap<List<String>, Near>();

    /// What a component is made by.
    private static final class Near {
        /// The application's own classes among: the component's, what it is in, the screen's, and what
        /// those extend.
        final List<String> own;
        /// The changed files of these.
        final Set<String> files = new HashSet<String>();
        /// The changed files of classes they speak of, such as a helper that makes buttons. Not of another
        /// form: that is one they open.
        final Set<String> used = new HashSet<String>();
        /// Whether the screen is of no class that can be told, a `new Form("Orders")`: any file can make it.
        final boolean anywhere;

        Near(List<String> own, boolean anywhere) {
            this.own = own;
            this.anywhere = anywhere;
        }
    }

    SourceChanges(File root) {
        this.root = root;
    }

    /// Reads the difference between `sha` and the working tree under `root`.
    static SourceChanges read(File root, String sha) throws IOException {
        SourceChanges s = new SourceChanges(root);
        // Whatever the person's own configuration says, in the one form `parse` reads.
        String diff = Proc.git(root, "-c", "core.quotepath=off", "diff", "--no-color", "--no-ext-diff", "--no-textconv",
                "--no-renames", "--src-prefix=a/", "--dst-prefix=b/", "-U0", "--inter-hunk-context=0", "--relative", sha,
                "--", ".");
        s.parse(diff);
        for (String path : Proc.git(root, "ls-files", "-z", "--others", "--exclude-standard").split("\0")) {
            if (isTheme(path)) {
                s.sheet(root, sha, path);
            } else if (path.length() > 0 && wanted(path)) {
                s.untracked(root, path);
                s.source(path);
            }
        }
        for (String path : Proc.git(root, "ls-files", "-z").split("\0")) {
            s.source(path);
        }
        for (String path : Proc.git(root, "diff", "-z", "--no-renames", "--name-only", "--relative", sha, "--", ".")
                .split("\0")) {
            if (isTheme(path)) {
                s.sheet(root, sha, path);
            }
        }
        s.statements(root, sha);
        return s;
    }

    private void statements(File root, String sha) throws IOException {
        Map<String, String[]> all = new HashMap<String, String[]>();
        for (Line l : lines) {
            if (!isCode(l.file)) {
                continue;
            }
            String key = l.removed + l.file;
            if (!all.containsKey(key)) {
                all.put(key, statements(l.removed ? was(root, sha, l.file) : now(root, l.file)));
            }
            String[] of = all.get(key);
            if (l.number >= 1 && l.number <= of.length) {
                l.statement = of[l.number - 1];
            }
        }
    }

    /// For each line of `source` the statement it is in: a call that goes on over several lines is one,
    /// and the block of a lambda in it has statements of its own.
    static String[] statements(String source) {
        String[] all = source.split("\r?\n", -1);
        String[] out = all.clone();
        List<Integer> open = new ArrayList<Integer>();
        open.add(0);
        int from = 0;
        for (int i = 0; i <= all.length; i++) {
            if (i == all.length || open.get(open.size() - 1) == 0) {
                if (i - from > 1 && i - from <= MAX_STATEMENT) {
                    StringBuilder whole = new StringBuilder();
                    for (int j = from; j < i; j++) {
                        whole.append(all[j].trim()).append(' ');
                    }
                    java.util.Arrays.fill(out, from, i, whole.toString());
                }
                from = i;
            }
            if (i < all.length && !isComment(all[i].trim())) {
                brackets(STRING.matcher(all[i]).replaceAll("''"), open);
            }
        }
        return out;
    }

    /// Counts in `open` the brackets that are open in each block `line` leaves open.
    private static void brackets(String line, List<Integer> open) {
        int end = line.indexOf("//");
        for (int i = 0; i < (end < 0 ? line.length() : end); i++) {
            char c = line.charAt(i);
            int last = open.size() - 1;
            if (c == '(' || c == '[') {
                open.set(last, open.get(last) + 1);
            } else if (c == ')' || c == ']') {
                open.set(last, Math.max(0, open.get(last) - 1));
            } else if (c == '{') {
                open.add(0);
            } else if (c == '}' && last > 0) {
                open.remove(last);
            }
        }
    }

    /// Whether the application's theme is made of `path`. The stylesheet of a web page beside it has other
    /// rules: its `* {box-sizing}` would explain everything. A Python project has its theme in `css`.
    private static boolean isTheme(String path) {
        return path.endsWith(".css") && (("/" + path).contains("/src/main/css/") || path.startsWith("css/"));
    }

    private static boolean wanted(String path) {
        String p = "/" + path;
        // What an application is made of: a report or a note beside it can hold the same words.
        int src = p.lastIndexOf("/src/");
        if (src < 0 || p.contains("/src/test/") || p.endsWith(".css")) {
            return false;
        }
        // Only above the sources is that what a build wrote: a package can be called `build`.
        String above = p.substring(0, src + 1);
        if (above.contains("/target/") || above.contains("/build/")) {
            return false;
        }
        for (String ext : new String[]{".java", ".kt", ".py", ".dart", ".gui", ".properties", ".xml", ".json", ".fxml",
                ".strings"}) {
            if (p.endsWith(ext)) {
                return true;
            }
        }
        return false;
    }

    /// The `.gui` file of a form has its name as well, and does not say what the class extends.
    void source(String path) {
        if (wanted(path) && isCode(path)) {
            sources.add(path);
        }
    }

    private static boolean isCode(String path) {
        return path.endsWith(".java") || path.endsWith(".kt") || path.endsWith(".py") || path.endsWith(".dart");
    }

    void parse(String diff) {
        paired = false;
        known.clear();
        files.clear();
        String file = null;
        int oldLine = 0;
        int newLine = 0;
        boolean header = true;
        for (String l : diff.split("\n")) {
            if (l.startsWith("diff --git ")) {
                file = null;
                header = true;
            } else if (header && (l.startsWith("--- ") || l.startsWith("+++ "))) {
                String path = l.substring(4).trim();
                if (path.startsWith("a/") || path.startsWith("b/")) {
                    file = path.substring(2);
                    // Also the source of a class that is gone.
                    source(file);
                }
            } else if (l.startsWith("@@ ")) {
                header = false;
                String[] f = l.split(" ");
                oldLine = FormModel.number(f[1].substring(1).split(",")[0]);
                newLine = FormModel.number(f[2].substring(1).split(",")[0]);
            } else if (!header && file != null && wanted(file)) {
                if (l.startsWith("+")) {
                    add(file, newLine++, false, l.substring(1));
                } else if (l.startsWith("-")) {
                    add(file, oldLine++, true, l.substring(1));
                }
            }
        }
    }

    /// Keeps a line that can be a cause: a comment, an import or a brace is none.
    private void add(String file, int number, boolean removed, String text) {
        String t = text.trim();
        if (t.length() > 1 && !isComment(t) && !t.startsWith("import ") && !t.startsWith("package ")) {
            lines.add(new Line(file, number, removed, text));
        }
    }

    private static boolean isComment(String trimmed) {
        return trimmed.startsWith("*") || trimmed.startsWith("/*") || trimmed.startsWith("//")
                || trimmed.startsWith("#");
    }

    /// Finds the lines that are only in another place.
    private void pair() {
        if (paired) {
            return;
        }
        paired = true;
        Set<String> gone = new HashSet<String>();
        Set<String> made = new HashSet<String>();
        for (Line l : lines) {
            (l.removed ? gone : made).add(l.file + '|' + l.text.trim());
        }
        for (Line l : lines) {
            l.moved = (l.removed ? made : gone).contains(l.file + '|' + l.text.trim());
        }
    }

    private void untracked(File root, String path) throws IOException {
        File f = new File(root, path);
        // An editor's lock file is a link to nowhere.
        if (!f.isFile() || !f.canRead() || f.length() > MAX_FILE) {
            return;
        }
        int n = 1;
        for (String l : new String(Files.readAllBytes(f.toPath()), StandardCharsets.UTF_8).split("\r?\n")) {
            add(path, n++, false, l);
        }
    }

    private void sheet(File root, String sha, String path) throws IOException {
        addSheet(path, was(root, sha, path), now(root, path));
    }

    private static String now(File root, String path) throws IOException {
        File f = new File(root, path);
        return f.isFile() ? new String(Files.readAllBytes(f.toPath()), StandardCharsets.UTF_8) : "";
    }

    private static String was(File root, String sha, String path) {
        try {
            return Proc.git(root, "show", sha + ":./" + path);
        } catch (IOException newFile) {
            return "";
        }
    }

    void addSheet(String path, String was, String now) {
        sheets.add(new Sheet(path, Css.parse(now).changesSince(Css.parse(was))));
    }

    /// The lines that explain `c` best, on a screen of class `screenClass` (or empty).
    ///
    /// Words can come from any file. Whatever else is different was most likely done in the class of the
    /// screen or of the component itself, or in one they use, and another form that happens to say "Total"
    /// too is not why.
    List<Cause> explain(Change c, String screenClass) {
        List<Cause> out = new ArrayList<Cause>();
        pair();
        if (c.problem != null) {
            Cause at = at(c.problem);
            if (at != null) {
                out.add(at);
            }
            return out;
        }
        Near near = near(c, screenClass);
        if (Change.ANIMATED.equals(c.kind)) {
            add(motion(c, near), out);
            return out;
        }
        boolean words = Change.ADDED.equals(c.kind) || Change.REMOVED.equals(c.kind)
                || Change.REWORDED.equals(c.kind);
        if (c.isOfScreen()) {
            inClass(near.own, out);
        } else if (words) {
            words(c, near, out);
        } else {
            rules(c, out);
            if (out.isEmpty()) {
                looks(c, near, out);
            }
        }
        if (out.isEmpty() && words && !c.isOfScreen()) {
            pieces(c, out);
        }
        if (out.isEmpty()) {
            inClass(near.own, out);
        }
        if (out.isEmpty() && Change.MOVED.equals(c.kind)) {
            add(shifted(c), out);
        }
        if (out.isEmpty() && words) {
            boolean gone = Change.REMOVED.equals(c.kind);
            Line l = best(c, terms(c, gone, OWN), gone, near.used, near, 1);
            // Of a plain form that only a flow shows, `new Form(` is all there is.
            int where = c.isOfScreen() && near.anywhere ? OWN : OTHER;
            add(l == null ? best(c, terms(c, gone, where), gone, null, near, 1) : l, out);
        } else if (out.isEmpty()) {
            add(edited(c, null, OTHER), out);
        }
        return out;
    }

    /// The edit another way of moving comes from: the one that says the new transition, or else the new length,
    /// which many a line may say, or else the only one there is. Null when several could be it.
    private Line motion(Change c, Near near) {
        List<Pattern> transitions = new ArrayList<Pattern>();
        List<Pattern> lengths = new ArrayList<Pattern>();
        for (Change.Sighting seen : c.sightings.values()) {
            for (Change.Value v : seen.values) {
                Matcher n = Pattern.compile("(\\d+) ms$").matcher(v.after == null ? "" : v.after);
                if ("transition".equals(v.property) && n.find()) {
                    String[] words = v.after.split(" ");
                    transitions.add(Pattern.compile("(?i)" + Pattern.quote(words[0]) + ".*\\b" + n.group(1) + "\\b"));
                } else if ("length".equals(v.property) && n.find()) {
                    // A film ends with the frame the animation ends in, up to one after its own time.
                    int end = Integer.parseInt(n.group(1));
                    StringBuilder numbers = new StringBuilder();
                    for (int i = Math.max(1, end - 16); i <= end + 16; i++) {
                        numbers.append(numbers.length() == 0 ? "" : "|").append(i);
                    }
                    lengths.add(Pattern.compile("\\b(?:" + numbers + ")\\b"));
                }
            }
        }
        List<Line> all = new ArrayList<Line>();
        for (Line l : lines) {
            if (!l.moved && !l.removed && MOTION.matcher(l.statement).find()
                    && (near.anywhere || near.files.contains(l.file) || near.used.contains(l.file))) {
                all.add(l);
            }
        }
        Line said = theOne(all, transitions);
        if (said == null) {
            said = theOne(all, lengths);
        }
        return said == null && all.size() == 1 ? all.get(0) : said;
    }

    /// The one line any of `says` is found in, or null for none and for several.
    private static Line theOne(List<Line> of, List<Pattern> says) {
        Line found = null;
        for (Line l : of) {
            for (Pattern p : says) {
                if (p.matcher(l.text).find()) {
                    if (found != null) {
                        return null;
                    }
                    found = l;
                    break;
                }
            }
        }
        return found;
    }

    /// The line that broke an animation, changed or not: a new `animateLayout` can be undone by a
    /// `revalidate` that was always there. Null for one that is not in the project's sources.
    private Cause at(Film.Problem p) {
        if (p.line <= 0) {
            // Compiled without line numbers, a frame says -1.
            return null;
        }
        int dot = p.cls.lastIndexOf('.');
        String of = dot < 0 ? "" : p.cls.substring(0, dot);
        String found = null;
        String text = "";
        for (String s : sources) {
            if (!s.equals(p.file) && !s.endsWith("/" + p.file)) {
                continue;
            }
            String all;
            try {
                all = new String(java.nio.file.Files.readAllBytes(new File(root, s).toPath()),
                        java.nio.charset.StandardCharsets.UTF_8);
            } catch (IOException gone) {
                continue;
            }
            // By what it says and not by its directory, which Kotlin does not hold to the package.
            Matcher m = PACKAGE.matcher(COMMENT.matcher(all).replaceAll(""));
            if (!of.equals(m.find() ? m.group(1) : "")) {
                continue;
            }
            if (found != null) {
                // Two of the same name, as for two platforms: nobody knows which one ran.
                found = null;
                text = "";
                break;
            }
            found = s;
            String[] lines = all.split("\r?\n", -1);
            text = p.line <= lines.length ? lines[p.line - 1].trim() : "";
        }
        String path = (dot < 0 ? "" : of.replace('.', '/') + "/") + p.file;
        return new Cause(Cause.SOURCE, found == null ? path : found, p.line, false, text);
    }

    /// An edit to a part of what the component says, as in `"Add" + " " + price`.
    private void pieces(Change c, List<Cause> out) {
        boolean reworded = Change.REWORDED.equals(c.kind);
        boolean gone = Change.REMOVED.equals(c.kind);
        Line was = gone || reworded ? piece(c, true, null) : null;
        Line is = gone ? null : piece(c, false, was);
        if (was == null && is != null && reworded) {
            was = piece(c, true, is);
        }
        add(is, out);
        add(was, out);
    }

    /// The line with the longest string that is a part of the text.
    ///
    /// @param half the other half of the edit when that was found: a few letters beside it are enough
    private Line piece(Change c, boolean before, Line half) {
        Line best = null;
        int most = half == null ? PIECE - 1 : 1;
        for (Line l : lines) {
            if (l.removed != before || l.moved || half != null && (!half.file.equals(l.file)
                    || Math.abs(half.number - l.number) > 2)) {
                continue;
            }
            for (String s : strings(l.text)) {
                int n = letters(s, before ? c.textBefore : c.textAfter);
                // What the text says before and after is not what was edited.
                boolean stayed = half == null && Change.REWORDED.equals(c.kind)
                        && letters(s, before ? c.textAfter : c.textBefore) > 0;
                if (n > most && !stayed) {
                    most = n;
                    best = l;
                }
            }
        }
        return best;
    }

    private static List<String> strings(String code) {
        List<String> out = new ArrayList<String>();
        Matcher m = STRING.matcher(code);
        while (m.find()) {
            out.add(m.group(1) == null ? m.group(2) : m.group(1));
        }
        return out;
    }

    /// How many letters `string`, which can have places for values in it, gives to `text`; 0 when the
    /// text is not made with it.
    private static int letters(String string, String text) {
        int letters = 0;
        int from = 0;
        for (String part : PLACE.split(string)) {
            String p = part.trim();
            int at = p.length() == 0 ? from : text.indexOf(p, from);
            if (at < 0 || p.length() > 0 && (isWord(text, at - 1, at) || isWord(text, at + p.length() - 1,
                    at + p.length()))) {
                return 0;
            }
            from = at + p.length();
            for (int i = 0; i < p.length(); i++) {
                letters += Character.isLetter(p.charAt(i)) ? 1 : 0;
            }
        }
        return letters;
    }

    /// Whether the line has the style or the name of the component and says something else: it makes another
    /// one with the same style.
    private static boolean isOfAnother(Line l, Change c) {
        boolean phrase = false;
        for (String s : strings(l.statement)) {
            if (PHRASE.matcher(s).find()) {
                phrase = true;
                if (letters(s, c.textBefore) + letters(s, c.textAfter) + letters(s, c.text) > 0) {
                    return false;
                }
            }
        }
        return phrase && (c.textBefore + c.textAfter + c.text).trim().length() > 0;
    }

    /// Of a component that is in another place, the line that is in another place too: its own, or that
    /// of one beside it that it traded places with.
    private Line shifted(Change c) {
        Node n = c.afterNode;
        if (n == null || n.parent == null) {
            return null;
        }
        List<Node> beside = new ArrayList<Node>(n.parent.children);
        beside.remove(n);
        beside.add(0, n);
        for (Node b : beside) {
            for (Line l : lines) {
                if (l.moved && !l.removed && (b.text.trim().length() > 1 && says(l, b.text.trim()) == EXACT
                        || b.name.length() > 0 && says(l, "\"" + b.name + "\"") == EXACT)) {
                    return l;
                }
            }
        }
        return null;
    }

    /// Of what is new the line that says it now, of what is gone the one that did, and of other words both.
    private void words(Change c, Near near, List<Cause> out) {
        boolean gone = Change.REMOVED.equals(c.kind);
        if (Change.REWORDED.equals(c.kind) && best(c, texts(c, true), true, null, near, EXACT) == null
                && best(c, texts(c, false), false, null, near, EXACT) == null) {
            pieces(c, out);
            if (!out.isEmpty()) {
                return;
            }
        }
        for (boolean removed : new boolean[]{gone, !gone}) {
            boolean anywhere = removed == gone || Change.REWORDED.equals(c.kind);
            Line l = anywhere ? best(c, texts(c, removed), removed, null, near, EXACT) : null;
            if (l == null && (anywhere || gone || out.isEmpty())) {
                l = best(c, terms(c, removed, OWN), removed, near.anywhere ? null : near.files, near, 1);
            }
            if (l == null && anywhere) {
                l = best(c, terms(c, removed, USED), removed, near.used, near, 1);
            }
            add(l, out);
        }
    }

    /// Why something that says what it said looks different.
    private void looks(Change c, Near near, List<Cause> out) {
        Line l = near.anywhere ? edited(c, null, USED) : null;
        // The edits to a component of the application say more than another line that makes one.
        Set<String> where = near.anywhere && near.files.isEmpty() ? null : near.files;
        for (boolean removed : new boolean[]{false, true}) {
            if (l == null) {
                l = best(c, terms(c, removed, OWN), removed, where, near, 1);
            }
        }
        add(l == null ? edited(c, near.used, USED) : l, out);
    }

    /// A line that speaks of the component and was edited, or that gives it its new style.
    ///
    /// @param files where to look; null for everywhere
    /// @param where what a line can say there, see `terms`
    private Line edited(Change c, Set<String> files, int where) {
        for (String t : terms(c, false, where)) {
            for (Line l : lines) {
                if (l.removed || l.moved || files != null && !files.contains(l.file) || tells(l, t) != EXACT
                        || isOfAnother(l, c)) {
                    continue;
                }
                for (Line was : lines) {
                    if (was.removed && !was.moved && was.file.equals(l.file) && tells(was, t) == EXACT) {
                        return l;
                    }
                }
            }
        }
        return c.hasProperty("uiid") ? best(c, Collections.singletonList("\"" + c.uiid + "\""), false, files, null, EXACT)
                : null;
    }

    private Near near(Change c, String screenClass) {
        List<String> own = new ArrayList<String>();
        own.add(c.cls);
        Node n = c.afterNode == null ? c.beforeNode : c.afterNode;
        for (Node p = n == null ? null : n.parent; p != null; p = p.parent) {
            own.add(p.cls);
        }
        own.add(screenClass);
        for (int i = 0; i < own.size(); i++) {
            String cls = own.get(i);
            // The framework's have no source here. Nor has a Kotlin class in a file of another name, and
            // then there is none to prefer either.
            if (own.indexOf(cls) < i || fileOf(cls).length() == 0) {
                own.remove(i--);
            } else {
                own.add(i + 1, extended(cls));
            }
        }
        Near near = known.get(own);
        if (near == null) {
            near = new Near(own, fileOf(screenClass).length() == 0);
            known.put(own, near);
            Set<String> changed = new HashSet<String>();
            for (Line l : lines) {
                if (changed.add(l.file)) {
                    sort(l.file, near);
                }
            }
        }
        return near;
    }

    private void sort(String file, Near near) {
        for (String cls : near.own) {
            if (isFileOf(file, cls)) {
                near.files.add(file);
                return;
            }
        }
        String made = file.substring(file.lastIndexOf('/') + 1).split("\\.")[0];
        Pattern word = Pattern.compile("\\b" + Pattern.quote(made) + "\\b");
        for (String cls : near.own) {
            if (word.matcher(text(cls)).find()) {
                if (!isScreen(made)) {
                    near.used.add(file);
                }
                return;
            }
        }
    }

    private boolean isScreen(String cls) {
        String c = cls;
        for (int i = 0; i < 20 && fileOf(c).length() > 0; i++) {
            c = extended(c);
        }
        return "Form".equals(simpleName(c)) || "Dialog".equals(simpleName(c));
    }

    /// The file `cls` is in, or nothing.
    private String fileOf(String cls) {
        String found = cls.length() == 0 ? "" : files.get(cls);
        if (found == null) {
            found = "";
            for (String file : sources) {
                if (isFileOf(file, cls)) {
                    found = file;
                    break;
                }
            }
            files.put(cls, found);
        }
        return found;
    }

    /// The source of `cls`, or nothing.
    private String text(String cls) {
        String text = texts.get(cls);
        if (text == null) {
            String file = fileOf(cls);
            text = "";
            if (file.length() > 0) {
                try {
                    text = new String(Files.readAllBytes(new File(root, file).toPath()), StandardCharsets.UTF_8);
                } catch (IOException gone) {
                    text = "";
                }
            }
            texts.put(cls, text);
        }
        return text;
    }

    /// What `cls` extends, in Java or Kotlin: with its package when that is the same one.
    private String extended(String cls) {
        Matcher m = Pattern.compile("\\bclass\\s+" + Pattern.quote(simpleName(cls))
                + "\\b\\s*(?:<[^{(]*>)?\\s*(?:\\([^{)]*\\))?\\s*(?:extends|:)\\s*([\\w.]+)").matcher(text(cls));
        if (!m.find()) {
            return "";
        }
        String beside = cls.substring(0, cls.lastIndexOf('.') + 1) + m.group(1);
        return fileOf(beside).length() == 0 ? m.group(1) : beside;
    }

    private static void add(Line l, List<Cause> out) {
        if (l != null) {
            out.add(cause(l));
        }
    }

    private void rules(Change c, List<Cause> out) {
        for (Sheet s : sheets) {
            for (Css.RuleChange r : s.rules) {
                if (out.size() < MAX_CAUSES && (r.uiids.contains(c.uiid) || r.uiids.contains("*"))
                        && stateApplies(r.rule.state(), c.state) && modeApplies(r.rule.dark, c)
                        && r.behind(c) != null) {
                    out.add(new Cause(Cause.CSS, s.file, r.rule.line(r.behind(c)), r.removed,
                            r.rule.key() + " {" + String.join(", ", r.properties) + "}"));
                }
            }
        }
    }

    private static boolean stateApplies(String selector, String state) {
        return selector.length() == 0 || selector.startsWith("un") || selector.equals(state);
    }

    private static boolean modeApplies(boolean dark, Change c) {
        if (!dark) {
            return true;
        }
        for (String variant : c.sightings.keySet()) {
            // A marked screen does not say which mode it is in, so it may be this one.
            if (!variant.endsWith("-light")) {
                return true;
            }
        }
        return false;
    }

    /// What the component says now, or said.
    private static List<String> texts(Change c, boolean before) {
        List<String> out = new ArrayList<String>();
        for (String text : new String[]{before ? c.textBefore : c.textAfter, c.text}) {
            if (text.trim().length() >= 2) {
                out.add(text.trim());
            }
        }
        return out;
    }

    /// What a line that has to do with the component can say, the plainest first.
    ///
    /// @param where `OWN`, `USED` or `OTHER`. A style is in every other form as well and says nothing there,
    ///     and `new Label(` says something in an own class only.
    private static List<String> terms(Change c, boolean before, int where) {
        List<String> out = texts(c, before);
        if (c.name.length() > 0) {
            out.add("\"" + c.name + "\"");
        }
        if (where != OTHER && c.uiid.length() > 0 && !c.uiid.equals(c.component.split(" ")[0])) {
            out.add("\"" + c.uiid + "\"");
        }
        if (c.text.length() == 0 && c.name.length() == 0 && (where == OWN || !c.cls.startsWith("com.codename1."))) {
            // A picture, a switch, a custom component: nothing but its type is in the source.
            out.add("new " + simpleName(c.cls) + "(");
        }
        return out;
    }

    /// The line that says one of `terms` most plainly. The words of a button can be part of
    /// a name anywhere, so those of an own class go before others that say as much.
    ///
    /// @param files where to look; null for everywhere
    /// @param near null when no file is better than another
    /// @param least how plainly a line has to say it, see `says`
    private Line best(Change c, List<String> terms, boolean removed, Set<String> files, Near near, int least) {
        boolean placed = Change.ADDED.equals(c.kind) || Change.REMOVED.equals(c.kind);
        for (String t : terms) {
            // What the component says is said of no other.
            boolean words = !t.startsWith("\"") && !t.startsWith("new ");
            Line best = null;
            int most = 0;
            for (Line l : lines) {
                int says = l.removed == removed && (files == null || files.contains(l.file)) ? tells(l, t) : 0;
                // The same line in another place can bring a component into a form, and changes nothing of it.
                if (says < least || l.moved && !placed) {
                    continue;
                }
                boolean own = near != null && near.files.contains(l.file);
                boolean another = !words && isOfAnother(l, c);
                if (another && !own) {
                    continue;
                }
                int plain = 16 * says + (own ? 8 : 0) - (another ? 4 : 0) - (l.moved ? 3 : 0)
                        - (says(l, t) < says ? 1 : 0);
                if (plain > most) {
                    most = plain;
                    best = l;
                }
            }
            if (best != null) {
                return best;
            }
        }
        return null;
    }

    /// What the line says, or the rest of the statement it is in.
    private static int tells(Line l, String term) {
        return Math.max(says(l.text, isCode(l.file), term), says(l.statement, isCode(l.file), term));
    }

    private static int says(Line l, String term) {
        return says(l.text, isCode(l.file), term);
    }

    /// How surely a line has `term` as what a component says: `EXACT` for a string or a value of just that,
    /// 2 for words in a string, 1 for words in a file that is not code, 0 for not at all.
    private static int says(String line, boolean code, String term) {
        String text = line.replace("\\\"", "\"");
        boolean exact = term.startsWith("\"") || term.startsWith("new ");
        int best = 0;
        for (int at = text.indexOf(term); at >= 0; at = text.indexOf(term, at + 1)) {
            int end = at + term.length();
            if (exact) {
                return EXACT;
            }
            if (isWord(text, at - 1, at) || isWord(text, end - 1, end)) {
                continue;
            }
            char before = at == 0 ? ' ' : text.charAt(at - 1);
            char after = end == text.length() ? ' ' : text.charAt(end);
            if ((before == '"' || before == '\'') && after == before
                    || !code && isValue(text.substring(0, at).trim(), text.substring(end).trim())) {
                return EXACT;
            }
            best = Math.max(best, isInString(text, at) ? 2 : code ? 0 : 1);
        }
        return best;
    }

    /// Whether what is between the two is all a key of a bundle or an XML element has.
    private static boolean isValue(String before, String after) {
        return after.length() == 0 && (before.endsWith("=") || before.endsWith(":"))
                || before.endsWith(">") && after.startsWith("<");
    }

    /// Whether the characters at `i` and `j` belong to one word.
    private static boolean isWord(String s, int i, int j) {
        return i >= 0 && j < s.length() && isLetter(s.charAt(i)) && isLetter(s.charAt(j));
    }

    private static boolean isLetter(char c) {
        return Character.isLetterOrDigit(c) || c == '_';
    }

    private static boolean isInString(String s, int at) {
        char open = 0;
        for (int i = 0; i < at; i++) {
            char c = s.charAt(i);
            if (open == 0 && (c == '"' || c == '\'')) {
                open = c;
            } else if (c == open) {
                open = 0;
            }
        }
        return open != 0;
    }

    /// Whether `cls`, or the class it is nested in, is written in `file`.
    private static boolean isFileOf(String file, String cls) {
        int dollar = cls.indexOf('$');
        String path = (dollar < 0 ? cls : cls.substring(0, dollar)).replace('.', '/');
        int dot = file.lastIndexOf('.');
        return path.length() > 0 && dot >= 0 && ("/" + file.substring(0, dot)).endsWith("/" + path);
    }

    private static Cause cause(Line l) {
        return new Cause(Cause.SOURCE, l.file, l.number, l.removed, Node.shorten(l.text.trim()));
    }

    private static String simpleName(String cls) {
        return cls.substring(Math.max(cls.lastIndexOf('.'), cls.lastIndexOf('$')) + 1);
    }

    /// Where an edit to `cls` begins. That line is only the first of them, and says so: which
    /// one it was is not known.
    private static Cause edited(Line l, String cls) {
        return new Cause(Cause.SOURCE, l.file, l.number, l.removed, "somewhere in the edits to " + cls
                + ", the first of which is here");
    }

    /// The class of the component where it is the application's own, else the screen's.
    private void inClass(List<String> own, List<Cause> out) {
        for (String cls : own) {
            Cause in = out.isEmpty() ? inClass(cls) : null;
            if (in != null) {
                out.add(in);
            }
        }
    }

    /// The edits to a class: its declaration when that is new or gone, and for a nested class
    /// only what comes after its declaration.
    private Cause inClass(String cls) {
        int dollar = cls.indexOf('$');
        String simple = simpleName(cls);
        Line first = null;
        for (Line l : lines) {
            if (!isFileOf(l.file, cls)) {
                continue;
            }
            if (l.text.contains("class " + simple)) {
                return cause(l);
            }
            // The new text says more than the old, wherever the two are.
            if (first == null || first.removed && !l.removed) {
                first = l;
            }
        }
        if (dollar > 0 && first != null) {
            Line nested = after(first.file, "class " + simple);
            return edited(nested == null ? first : nested, simple);
        }
        return first == null ? null : edited(first, simple);
    }

    /// The first line added to `file` after the one that has `declaration`.
    private Line after(String file, String declaration) {
        File f = root == null ? null : new File(root, file);
        if (f == null || !f.isFile()) {
            return null;
        }
        int at = 0;
        try {
            int n = 0;
            for (String l : new String(Files.readAllBytes(f.toPath()), StandardCharsets.UTF_8).split("\r?\n")) {
                n++;
                if (l.contains(declaration)) {
                    at = n;
                    break;
                }
            }
        } catch (IOException unreadable) {
            return null;
        }
        for (Line l : lines) {
            if (at > 0 && l.file.equals(file) && !l.removed && l.number >= at) {
                return l;
            }
        }
        return null;
    }
}
