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
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HashMap;
import java.util.IdentityHashMap;
import java.util.Map;

/// The reviewer's approvals: changed methods and files they have read and accepted. An
/// approval names an item and the fingerprint of its text when it was approved, so an item
/// the branch changes again (after review feedback, say) no longer matches and comes back.
///
/// While approvals are hidden, an approved item is treated as unchanged by every query:
/// its change mark is cleared, so the graph, the summary, the highlights and the diff all
/// leave it out, and the impact of what is left is traced again. The original marks are
/// kept, so showing everything again is exact.
final class Approvals {
    private final CodeModel model;
    private final Map<Object, String> original = new IdentityHashMap<Object, String>();
    private final Map<String, String> texts = new HashMap<String, String>();

    Approvals(CodeModel model) {
        this.model = model;
        for (CodeModel.SourceFile f : model.files) {
            original.put(f, f.change);
        }
        for (CodeModel.Type t : model.types) {
            original.put(t, t.change);
        }
        for (CodeModel.Method m : model.methods) {
            original.put(m, m.change);
        }
    }

    /// The key an approval of `m` is stored under: its type and signature, stable across
    /// edits that move it within the file.
    static String key(CodeModel.Method m) {
        return m.owner.qualifiedName + "#" + m.signature();
    }

    /// The key an approval of a whole file is stored under.
    static String key(CodeModel.SourceFile f) {
        return "file:" + f.path;
    }

    /// The fingerprint of `m`'s text as it is now; whitespace is ignored, so reformatting
    /// alone does not undo an approval.
    String fingerprint(CodeModel.Method m) {
        String text = text(m.owner.file.path);
        String[] lines = text.split("\n", -1);
        StringBuilder sb = new StringBuilder();
        for (int i = Math.max(1, m.line); i <= Math.min(lines.length, m.endLine); i++) {
            // The line break ends a // comment for hash; without it the rest of the method
            // would read as comment and lose the whitespace inside its strings.
            sb.append(lines[i - 1]).append('\n');
        }
        return hash(sb.toString());
    }

    /// The fingerprint of a whole file as it is now.
    String fingerprint(CodeModel.SourceFile f) {
        return hash(text(f.path));
    }

    /// Hides every item of `approved` (key to fingerprint) that still matches, or shows
    /// everything again when `approved` is empty.
    void apply(Map<String, String> approved, int depth) {
        // The commit filter narrows the marks this sets, so it is lifted first and laid
        // over the result again.
        String commit = model.commits == null ? null : model.commits.focus();
        if (commit != null) {
            model.commits.focus(null);
        }
        for (Map.Entry<Object, String> e : original.entrySet()) {
            Object o = e.getKey();
            if (o instanceof CodeModel.SourceFile) {
                ((CodeModel.SourceFile) o).change = e.getValue();
            } else if (o instanceof CodeModel.Type) {
                ((CodeModel.Type) o).change = e.getValue();
            } else {
                ((CodeModel.Method) o).change = e.getValue();
            }
        }
        if (!approved.isEmpty()) {
            hide(approved);
        }
        if (commit != null) {
            model.commits.focus(commit);
        }
        for (CodeModel.Method m : model.methods) {
            m.impact = -1;
        }
        for (CodeModel.Type t : model.types) {
            t.impact = -1;
        }
        Impact.compute(model, depth);
    }

    private void hide(Map<String, String> approved) {
        for (CodeModel.Method m : model.methods) {
            if (m.change != null && fingerprint(m).equals(approved.get(key(m)))) {
                m.change = null;
            }
        }
        for (CodeModel.SourceFile f : model.files) {
            if (f.change == null) {
                continue;
            }
            boolean whole = fingerprint(f).equals(approved.get(key(f)));
            if (whole || allApproved(f)) {
                f.change = null;
                for (CodeModel.Method m : model.methods) {
                    if (m.owner.file == f) {
                        m.change = null;
                    }
                }
            }
        }
        for (CodeModel.Type t : model.types) {
            if (t.change != null && (t.file == null || t.file.change == null || !anyChanged(t))) {
                t.change = null;
            }
        }
    }

    /// Whether every changed line of `f` lies inside a method that is no longer marked.
    private boolean allApproved(CodeModel.SourceFile f) {
        for (int[] r : f.changedRanges) {
            boolean covered = false;
            for (CodeModel.Method m : model.methods) {
                if (m.owner.file == f && m.change == null && original.get(m) != null
                        && r[0] >= m.line && r[1] <= m.endLine) {
                    covered = true;
                    break;
                }
            }
            if (!covered) {
                return false;
            }
        }
        return !f.changedRanges.isEmpty();
    }

    private boolean anyChanged(CodeModel.Type t) {
        for (CodeModel.Method m : model.methods) {
            if (m.owner == t && m.change != null) {
                return true;
            }
        }
        return "A".equals(t.change) && t.file.change != null;
    }

    private String text(String path) {
        String t = texts.get(path);
        if (t == null) {
            try {
                t = new String(Files.readAllBytes(new File(model.root, path).toPath()), StandardCharsets.UTF_8);
            } catch (IOException e) {
                t = "";
            }
            texts.put(path, t);
        }
        return t;
    }

    static String hash(String text) {
        // Whitespace is dropped so reformatting keeps an approval, except inside a string,
        // char or text-block literal, where a changed space changes what the code does.
        // Comments keep their words but not their layout, so reflowing one keeps it too.
        StringBuilder stripped = new StringBuilder(text.length());
        int n = text.length();
        int pos = 0;
        while (pos < n) {
            char c = text.charAt(pos);
            if (c == '/' && pos + 1 < n && (text.charAt(pos + 1) == '/' || text.charAt(pos + 1) == '*')) {
                boolean line = text.charAt(pos + 1) == '/';
                int end = line ? text.indexOf('\n', pos) : text.indexOf("*/", pos + 2);
                end = end < 0 ? n : line ? end : end + 2;
                for (int k = pos; k < end; k++) {
                    if (!Character.isWhitespace(text.charAt(k))) {
                        stripped.append(text.charAt(k));
                    }
                }
                pos = end;
            } else if (text.startsWith("\"\"\"", pos)) {
                int end = text.indexOf("\"\"\"", pos + 3);
                end = end < 0 ? n : end + 3;
                stripped.append(text, pos, end);
                pos = end;
            } else if (c == '"' || c == '\'') {
                int k = pos + 1;
                while (k < n && text.charAt(k) != c && text.charAt(k) != '\n') {
                    k += text.charAt(k) == '\\' ? 2 : 1;
                }
                k = Math.min(n, k + 1);
                stripped.append(text, pos, k);
                pos = k;
            } else {
                if (!Character.isWhitespace(c)) {
                    stripped.append(c);
                }
                pos++;
            }
        }
        try {
            byte[] d = MessageDigest.getInstance("SHA-256").digest(stripped.toString().getBytes(StandardCharsets.UTF_8));
            StringBuilder sb = new StringBuilder();
            for (int i = 0; i < 12; i++) {
                sb.append(Character.forDigit((d[i] >> 4) & 15, 16)).append(Character.forDigit(d[i] & 15, 16));
            }
            return sb.toString();
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }
}
