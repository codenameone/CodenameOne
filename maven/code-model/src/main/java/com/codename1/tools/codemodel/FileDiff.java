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

/// The whole of one file as a unified diff against the merge base: every line of the
/// new file, with the lines the branch removed placed where they were.
///
/// The answer is `{"path", "lines": [[kind, oldLine, newLine, text], ...]}`, where kind is
/// `+` (added, old line 0), `-` (removed, new line 0) or a space (unchanged). A file the
/// base does not have is all `+`; with no base, or no change, all spaces.
final class FileDiff {
    private FileDiff() {
    }

    static String of(CodeModel model, String path) throws IOException {
        CodeModel.SourceFile f = model.filesByPath.get(path);
        if (f == null) {
            return ModelQueries.error("no indexed file " + path);
        }
        File root = new File(model.root);
        String current = new String(Files.readAllBytes(new File(root, path).toPath()), StandardCharsets.UTF_8);
        String diff = "";
        if (model.git != null && f.change != null && !"A".equals(f.change)) {
            // Full context, so the answer holds every line; the caller folds unchanged runs.
            // A renamed file needs its old path too, or git cannot pair the two and shows
            // every line as added. The old path is the repository's, hence :(top).
            String gitPath = model.git.renamedFrom.get(model.git.prefix + path);
            diff = gitPath == null
                    ? Git.run(root, "diff", "-U1000000", "--no-color", "-M", model.git.mergeBase, "--", path)
                    : Git.run(root, "diff", "-U1000000", "--no-color", "-M", model.git.mergeBase, "--",
                    ":(top)" + gitPath, path);
        }
        StringBuilder sb = new StringBuilder();
        Json.Writer w = new Json.Writer(sb);
        w.beginObject();
        w.name("path").value(path);
        w.name("ch").value(f.change == null ? "" : f.change);
        w.name("lines").beginArray();
        if (diff.indexOf("\n@@") < 0 && !diff.startsWith("@@")) {
            String kind = "A".equals(f.change) ? "+" : " ";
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
