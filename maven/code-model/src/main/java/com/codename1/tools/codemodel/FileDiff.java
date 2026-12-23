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
package com.codename1.tools.codemodel;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.regex.Pattern;

/// The whole of one file as a unified diff against the merge base, or a commit: every line of the
/// new file, with the lines the branch removed placed where they were.
///
/// The answer is `{"path", "lines": [[kind, oldLine, newLine, text], ...]}`, where kind is
/// `+` (added, old line 0), `-` (removed, new line 0) or a space (unchanged). A file the
/// base does not have is all `+`; with no base, or no change, all spaces. That goes for any
/// text file of the project: a bundle of strings is not in the model, and can be why a screen
/// says something else.
final class FileDiff {
    private static final long MAX_BYTES = 4L * 1024 * 1024;
    /// Before a path that git shall take as the name it is, and not as a pattern or as from the repository's root.
    private static final String LITERAL = ":(literal)";
    private static final Pattern COMMIT = Pattern.compile("[0-9a-f]{7,64}");

    private FileDiff() {
    }

    static String of(CodeModel model, String path) throws IOException {
        return of(model, path, null);
    }

    /// @param since the commit to compare with, or null for the merge base of the model, if it has one
    static String of(CodeModel model, String path, String since) throws IOException {
        if (since != null && !COMMIT.matcher(since).matches()) {
            return ModelQueries.error("not the hash of a commit: " + since);
        }
        CodeModel.SourceFile f = model.filesByPath.get(path);
        File root = new File(model.root);
        // The index may have a link that leads out of the project; a request may not name one.
        File file = f != null ? new File(root, f.path) : inside(root, path);
        if (file == null) {
            return ModelQueries.error("no indexed file " + path);
        }
        String base = since != null ? since : model.git == null ? null : model.git.mergeBase;
        String change = f != null && since == null ? f.change : base == null ? null : change(root, base, path);
        // A renamed file needs its old path too, or git cannot pair the two and shows every line
        // as added. The one in the model is the repository's, hence :(top).
        String from = since != null || model.git == null ? null : model.git.renamedFrom.get(model.git.prefix + path);
        from = from == null ? null : ":(top,literal)" + from;
        if (from == null && "A".equals(change)) {
            from = renamedFrom(root, base, path);
            from = from == null ? null : LITERAL + from;
        }
        if (from != null && "A".equals(change)) {
            change = "M";
        }
        // A class that was deleted is why what it made is gone.
        boolean deleted = !file.isFile() && "D".equals(change);
        if (f == null && !deleted && (!file.isFile() || file.length() > MAX_BYTES)) {
            return ModelQueries.error("no indexed file " + path);
        }
        String current = deleted ? "" : new String(Files.readAllBytes(file.toPath()), StandardCharsets.UTF_8);
        if (f == null && current.indexOf('\0') >= 0) {
            return ModelQueries.error("not a text file " + path);
        }
        String diff = "";
        if (base != null && change != null && !"A".equals(change)) {
            // Full context, so the answer holds every line; the caller folds unchanged runs.
            // Whatever program the person has git show differences with, this reads git's own form.
            diff = from == null
                    ? Git.run(root, "diff", "-U1000000", "--no-color", "--no-ext-diff", "-M", base, "--",
                    LITERAL + path)
                    : Git.run(root, "diff", "-U1000000", "--no-color", "--no-ext-diff", "-M", base, "--", from,
                    LITERAL + path);
        }
        StringBuilder sb = new StringBuilder();
        Json.Writer w = new Json.Writer(sb);
        w.beginObject();
        w.name("path").value(path);
        w.name("ch").value(change == null ? "" : change);
        w.name("lines").beginArray();
        if (diff.indexOf("\n@@") < 0 && !diff.startsWith("@@")) {
            String kind = "A".equals(change) ? "+" : " ";
            String[] lines = split(current);
            for (int i = 0; i < lines.length; i++) {
                line(w, kind, "+".equals(kind) ? 0 : i + 1, i + 1, lines[i]);
            }
        } else {
            boolean body = false;
            int oldNo = 0;
            int newNo = 0;
            for (String l : split(diff)) {
                if (l.startsWith("@@")) {
                    int minus = l.indexOf('-', 2);
                    int plus = l.indexOf('+', minus);
                    oldNo = start(l.substring(minus + 1, l.indexOf(' ', minus)));
                    newNo = start(l.substring(plus + 1, l.indexOf(' ', plus)));
                    body = true;
                } else if (!body || l.startsWith("\\")) {
                    continue;
                } else if (l.startsWith("+")) {
                    line(w, "+", 0, newNo++, l.substring(1));
                } else if (l.startsWith("-")) {
                    line(w, "-", oldNo++, 0, l.substring(1));
                } else if (l.length() > 0 || newNo > 0) {
                    line(w, " ", oldNo++, newNo++, l.length() > 0 ? l.substring(1) : "");
                }
            }
        }
        w.endArray();
        w.endObject();
        return sb.toString();
    }

    /// The file `path` names in `root`, or null if it is not in there.
    private static File inside(File root, String path) throws IOException {
        if (new File(path).isAbsolute()) {
            return null;
        }
        File file = new File(root, path);
        if (!file.getCanonicalPath().startsWith(root.getCanonicalPath() + File.separator)) {
            return null;
        }
        return file;
    }

    /// What was done to a file since `base`: "A", "M", "D" or null for nothing.
    private static String change(File root, String base, String path) throws IOException {
        String status = Git.run(root, "diff", "--name-status", "--no-renames", base, "--", LITERAL + path).trim();
        if (status.length() == 0) {
            return Git.run(root, "ls-files", "--", LITERAL + path).trim().length() == 0 ? "A" : null;
        }
        return status.startsWith("A") || status.startsWith("D") ? status.substring(0, 1) : "M";
    }

    /// The path, relative to `root`, that a file had at `base`, or null when it is new since.
    private static String renamedFrom(File root, String base, String path) throws IOException {
        for (String l : split(Git.run(root, "-c", "core.quotepath=off", "diff", "--name-status", "--relative",
                "-M", base, "--", "."))) {
            String[] f = l.split("\t");
            if (f.length == 3 && f[0].startsWith("R") && f[2].equals(path)) {
                return f[1];
            }
        }
        return null;
    }

    private static void line(Json.Writer w, String kind, int oldNo, int newNo, String text) {
        w.beginArray().value(kind).value(oldNo).value(newNo).value(text).endArray();
    }

    private static int start(String spec) {
        int comma = spec.indexOf(',');
        return Integer.parseInt(comma < 0 ? spec : spec.substring(0, comma));
    }

    private static String[] split(String s) {
        String t = s.endsWith("\n") ? s.substring(0, s.length() - 1) : s;
        return t.length() == 0 ? new String[0] : t.split("\r?\n", -1);
    }
}
