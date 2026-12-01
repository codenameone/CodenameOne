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
package com.codename1.wordprocessing;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/// Brings a `DocumentModel` in line with a freshly parsed copy of the same document while
/// keeping the identity of every block that survived.
///
/// A markup source pane re-parses its whole text on every edit, and a parse makes new
/// blocks with new ids. Replacing the model's blocks with those would look, to a
/// collaborator, like the whole document being deleted and written again: their caret,
/// their comments and anything they typed meanwhile are anchored to the old ids. This
/// class aligns the parse with what the model holds instead, and changes only what
/// differs:
///
/// - a block whose rendering is unchanged stays the very same object, so no change event
///   names it;
/// - a changed paragraph keeps its id and takes the new text and formatting, so a
///   collaborative text merge sees only the characters that were typed;
/// - anything else that changed is replaced, and a new block gets an id from the model.
///
/// Blocks are compared by a `Signature`, normally their rendering in the markup format
/// being edited, so two blocks that write the same markup are the same block whatever
/// their ids.
///
/// ```java
/// DocumentModel model = new DocumentModel();
/// String sourceText = "# Title\n\nHello";
/// DocumentReconciler r = new DocumentReconciler(Document.Format.MARKDOWN);
/// r.apply(model, Document.fromString(sourceText, Document.Format.MARKDOWN));
/// ```
public final class DocumentReconciler {
    /// What makes two blocks the same block for this reconciler.
    public interface Signature {
        /// The comparable form of a block.
        ///
        /// #### Parameters
        ///
        /// - `b`: the block
        ///
        /// #### Returns
        ///
        /// a string equal for blocks that count as the same
        String of(Block b);
    }

    private final Signature signature;
    private final Map<Block, String> cache = new HashMap<Block, String>();

    /// A reconciler comparing blocks by how they write in `format`.
    ///
    /// #### Parameters
    ///
    /// - `format`: the markup being edited
    public DocumentReconciler(final Document.Format format) {
        this(new Signature() {
            @Override
            public String of(Block b) {
                List<Block> one = new ArrayList<Block>(1);
                one.add(b);
                return new Document().withBlocks(one).toString(format);
            }
        });
    }

    /// A reconciler with its own notion of sameness.
    ///
    /// #### Parameters
    ///
    /// - `signature`: compares blocks
    public DocumentReconciler(Signature signature) {
        this.signature = signature;
    }

    /// Changes `model` so its blocks render like `parsed`, in one undoable group.
    ///
    /// #### Parameters
    ///
    /// - `model`: the model to change
    ///
    /// - `parsed`: the freshly parsed document
    ///
    /// #### Returns
    ///
    /// true when anything changed
    public boolean apply(DocumentModel model, Document parsed) {
        List<Block> cur = model.getDocument().blocks;
        List<Block> next = parsed.blocks;
        if (cache.size() > 4 * (cur.size() + next.size()) + 64) {
            cache.clear();
        }
        int n = cur.size();
        int m = next.size();
        String[] sc = new String[n];
        String[] sp = new String[m];
        for (int i = 0; i < n; i++) {
            sc[i] = sig(cur.get(i));
        }
        for (int j = 0; j < m; j++) {
            sp[j] = sig(next.get(j));
        }
        // an edit touches a few blocks: trim the common ends so the alignment below
        // only runs over the part that differs
        int pre = 0;
        while (pre < n && pre < m && sc[pre].equals(sp[pre])) {
            pre++;
        }
        int suf = 0;
        while (suf < n - pre && suf < m - pre && sc[n - 1 - suf].equals(sp[m - 1 - suf])) {
            suf++;
        }
        int cn = n - pre - suf;
        int pn = m - pre - suf;
        if (cn == 0 && pn == 0) {
            return false;
        }
        // a rewrite of most of a long document would make the table huge; it is then one
        // gap, paired up in order, which is what such an edit means anyway
        int[][] lcs = (long) cn * pn > 1000000L ? new int[1][1] : new int[cn + 1][pn + 1];
        for (int i = lcs.length == 1 ? -1 : cn - 1; i >= 0; i--) {
            for (int j = pn - 1; j >= 0; j--) {
                lcs[i][j] = sc[pre + i].equals(sp[pre + j]) ? lcs[i + 1][j + 1] + 1
                        : Math.max(lcs[i + 1][j], lcs[i][j + 1]);
            }
        }
        // the edit script: walk the table, matching where the signatures agree
        StringBuilder script = new StringBuilder(cn + pn);
        int i = 0;
        int j = 0;
        while (i < cn || j < pn) {
            if (lcs.length == 1) {
                script.append(i < cn ? '-' : '+');
                if (i < cn) {
                    i++;
                } else {
                    j++;
                }
            } else if (i < cn && j < pn && sc[pre + i].equals(sp[pre + j])) {
                script.append('=');
                i++;
                j++;
            } else if (j >= pn || i < cn && lcs[i + 1][j] >= lcs[i][j + 1]) {
                script.append('-');
                i++;
            } else {
                script.append('+');
                j++;
            }
        }
        model.beginGroup();
        try {
            int at = pre;
            i = 0;
            j = 0;
            int s = 0;
            int len = script.length();
            while (s < len) {
                if (script.charAt(s) == '=') {
                    at++;
                    i++;
                    j++;
                    s++;
                    continue;
                }
                // one gap: the run of removals and insertions between two matches
                int del = 0;
                int ins = 0;
                while (s < len && script.charAt(s) != '=') {
                    if (script.charAt(s) == '-') {
                        del++;
                    } else {
                        ins++;
                    }
                    s++;
                }
                int k = 0;
                for (; k < del && k < ins; k++) {
                    Block old = cur.get(pre + i + k);
                    Block now = next.get(pre + j + k);
                    if (old instanceof Paragraph && now instanceof Paragraph) {
                        model.setBlock(at, now.withId(old.id()));
                    } else {
                        model.setBlock(at, now.withId(model.newId(prefix(now))));
                    }
                    at++;
                }
                for (int r = k; r < del; r++) {
                    model.removeBlock(at);
                }
                for (int r = k; r < ins; r++) {
                    Block now = next.get(pre + j + r);
                    model.insertBlock(at, now.withId(model.newId(prefix(now))));
                    at++;
                }
                i += del;
                j += ins;
            }
        } finally {
            model.endGroup();
        }
        return true;
    }

    private String sig(Block b) {
        String s = cache.get(b);
        if (s == null) {
            s = signature.of(b);
            cache.put(b, s);
        }
        return s;
    }

    private static char prefix(Block b) {
        String id = b.id();
        if (id != null && id.length() > 0 && Character.isLowerCase(id.charAt(0))) {
            return id.charAt(0);
        }
        return 'b';
    }
}
