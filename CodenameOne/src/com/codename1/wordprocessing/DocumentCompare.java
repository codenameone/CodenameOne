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
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/// Compares two versions of a document and answers the newer one with every difference marked as
/// a tracked change, the way a word processor's Compare does: accepting all of them gives the
/// revised document, rejecting all of them gives the original.
///
/// Paragraphs are matched by their text; a changed paragraph is compared word by word, so an edit
/// in the middle of a long paragraph marks only the words that changed. Tables and other blocks
/// are taken from the revised document as they are.
public final class DocumentCompare {
    /// Above this many word pairs a paragraph is marked as replaced whole, which keeps one huge
    /// paragraph from taking quadratic time and memory.
    private static final int MAX_CELLS = 1 << 20;

    private final Revision inserted;
    private final Revision deleted;
    private long next;

    private DocumentCompare(String author, String date, long next) {
        this.inserted = new Revision("cmpI", Revision.INSERT, author, date);
        this.deleted = new Revision("cmpD", Revision.DELETE, author, date);
        this.next = next;
    }

    /// Compares two documents.
    ///
    /// #### Parameters
    ///
    /// - `original`: the earlier version
    ///
    /// - `revised`: the later version
    ///
    /// - `author`: who the changes are attributed to, or null
    ///
    /// - `date`: when, as an ISO 8601 string, or null
    ///
    /// #### Returns
    ///
    /// the revised document with the differences as tracked changes
    public static Document compare(Document original, Document revised, String author, String date) {
        DocumentCompare c = new DocumentCompare(author, date, Math.max(original.nextId, revised.nextId));
        List<Block> body = c.blocks(original.blocks, revised.blocks);
        return revised.withBlocks(body).withNextId(Math.max(c.next, revised.nextId));
    }

    /// Combines another reviewer's copy into a document: their differences become tracked
    /// changes, and their comments are added to the document's own.
    ///
    /// #### Parameters
    ///
    /// - `mine`: the document
    ///
    /// - `theirs`: the other copy
    ///
    /// - `author`: who the other copy's changes are attributed to, or null
    ///
    /// #### Returns
    ///
    /// the combined document
    public static Document combine(Document mine, Document theirs, String author) {
        Document d = compare(mine, theirs, author, null);
        List<Comment> comments = new ArrayList<Comment>(theirs.comments);
        Set<String> paras = new HashSet<String>();
        for (Block b : d.blocks) {
            paras.add(b.id());
        }
        Set<String> taken = new HashSet<String>();
        for (Comment x : theirs.comments) {
            taken.add(x.id);
        }
        for (Comment x : mine.comments) {
            if (!taken.contains(x.id) && paras.contains(x.startId) && paras.contains(x.endId)) {
                comments.add(x);
            }
        }
        return d.withComments(comments)
                .withSources(mine.sources.isEmpty() ? theirs.sources : mine.sources)
                .withProtection(mine.protection);
    }

    /// The blocks of a newer copy that an older one does not have as they are: added since,
    /// or changed in content or formatting. Blocks are matched by id, which survives edits,
    /// so a version history can say which paragraphs a later version touched.
    ///
    /// #### Parameters
    ///
    /// - `older`: the earlier copy
    ///
    /// - `newer`: the later copy
    ///
    /// #### Returns
    ///
    /// the ids of the changed blocks, in the newer copy's order
    public static List<String> changedBlocks(Document older, Document newer) {
        java.util.Map<String, Block> was = new java.util.HashMap<String, Block>();
        for (Block b : older.blocks) {
            was.put(b.id(), b);
        }
        List<String> out = new ArrayList<String>();
        for (Block b : newer.blocks) {
            Block o = was.get(b.id());
            if (o == null || !o.equals(b)) {
                out.add(b.id());
            }
        }
        return out;
    }

    /// Puts one block of an older copy back into a document, leaving the rest of the document
    /// as it is. The block replaces its namesake when the document still has it; otherwise it
    /// is inserted after the nearest block that preceded it in the older copy and still exists.
    /// It is one undoable edit of the model.
    ///
    /// #### Parameters
    ///
    /// - `model`: the document being edited
    ///
    /// - `older`: the copy to take the block from
    ///
    /// - `blockId`: the block's id
    ///
    /// #### Returns
    ///
    /// false when the older copy has no such block
    public static boolean restoreBlock(DocumentModel model, Document older, String blockId) {
        int at = older.indexOf(blockId);
        if (at < 0) {
            return false;
        }
        Block b = older.blocks.get(at);
        Document now = model.getDocument();
        int here = now.indexOf(blockId);
        if (here >= 0) {
            if (!now.blocks.get(here).equals(b)) {
                model.setBlock(here, b);
            }
            return true;
        }
        int pos = 0;
        for (int i = at - 1; i >= 0; i--) {
            int p = now.indexOf(older.blocks.get(i).id());
            if (p >= 0) {
                pos = p + 1;
                break;
            }
        }
        model.insertBlock(pos, b);
        return true;
    }

    private List<Block> blocks(List<Block> a, List<Block> b) {
        int n = a.size();
        int m = b.size();
        int[][] lcs = new int[n + 1][m + 1];
        for (int i = n - 1; i >= 0; i--) {
            for (int j = m - 1; j >= 0; j--) {
                lcs[i][j] = same(a.get(i), b.get(j)) ? lcs[i + 1][j + 1] + 1
                        : Math.max(lcs[i + 1][j], lcs[i][j + 1]);
            }
        }
        List<Block> out = new ArrayList<Block>();
        List<Block> gone = new ArrayList<Block>();
        List<Block> added = new ArrayList<Block>();
        int i = 0;
        int j = 0;
        while (i < n || j < m) {
            if (i < n && j < m && same(a.get(i), b.get(j))) {
                flush(out, gone, added);
                out.add(b.get(j));
                i++;
                j++;
            } else if (j < m && (i == n || lcs[i][j + 1] >= lcs[i + 1][j])) {
                added.add(b.get(j));
                j++;
            } else {
                gone.add(a.get(i));
                i++;
            }
        }
        flush(out, gone, added);
        return out;
    }

    private static boolean same(Block x, Block y) {
        if (x instanceof Paragraph && y instanceof Paragraph) {
            return ((Paragraph) x).text.plainText().equals(((Paragraph) y).text.plainText());
        }
        return x.equals(y);
    }

    /// A run of removed blocks against a run of added ones: paragraphs pair up and are compared
    /// word by word; what is left over is wholly deleted or inserted.
    private void flush(List<Block> out, List<Block> gone, List<Block> added) {
        int k = 0;
        while (k < gone.size() || k < added.size()) {
            Block g = k < gone.size() ? gone.get(k) : null;
            Block a = k < added.size() ? added.get(k) : null;
            if (g instanceof Paragraph && a instanceof Paragraph) {
                Paragraph p = (Paragraph) a;
                out.add(p.withText(words(((Paragraph) g).text, p.text)));
            } else {
                if (g instanceof Paragraph) {
                    Paragraph p = (Paragraph) g;
                    out.add(p.withId("p" + next).withText(mark(p.text, deleted)));
                    next++;
                }
                if (a instanceof Paragraph) {
                    Paragraph p = (Paragraph) a;
                    out.add(p.withText(mark(p.text, inserted)));
                } else if (a != null) {
                    out.add(a);
                }
            }
            k++;
        }
        gone.clear();
        added.clear();
    }

    private static RichText mark(RichText t, final Revision r) {
        if (t.length() == 0) {
            return t;
        }
        return t.restyle(0, t.length(), new RichText.StyleMapper() {
            @Override
            public TextStyle map(TextStyle s) {
                return s.withRevision(r);
            }
        });
    }

    /// Word-level difference of two paragraph texts.
    private RichText words(RichText a, RichText b) {
        String sa = a.plainText();
        String sb = b.plainText();
        int[] ta = tokens(sa);
        int[] tb = tokens(sb);
        int n = ta.length - 1;
        int m = tb.length - 1;
        if ((long) n * m > MAX_CELLS) {
            return mark(a, deleted).append(mark(b, inserted));
        }
        int[][] lcs = new int[n + 1][m + 1];
        for (int i = n - 1; i >= 0; i--) {
            for (int j = m - 1; j >= 0; j--) {
                lcs[i][j] = token(sa, ta, i).equals(token(sb, tb, j)) ? lcs[i + 1][j + 1] + 1
                        : Math.max(lcs[i + 1][j], lcs[i][j + 1]);
            }
        }
        RichText out = RichText.EMPTY;
        int i = 0;
        int j = 0;
        while (i < n || j < m) {
            if (i < n && j < m && token(sa, ta, i).equals(token(sb, tb, j))) {
                out = out.append(b.substring(tb[j], tb[j + 1]));
                i++;
                j++;
            } else if (i < n && (j == m || lcs[i + 1][j] >= lcs[i][j + 1])) {
                out = out.append(mark(a.substring(ta[i], ta[i + 1]), deleted));
                i++;
            } else {
                out = out.append(mark(b.substring(tb[j], tb[j + 1]), inserted));
                j++;
            }
        }
        return out;
    }

    private static String token(String s, int[] bounds, int k) {
        return s.substring(bounds[k], bounds[k + 1]);
    }

    /// Token boundaries: each word with the spaces after it is one token.
    private static int[] tokens(String s) {
        List<Integer> cuts = new ArrayList<Integer>();
        cuts.add(Integer.valueOf(0));
        int i = 0;
        while (i < s.length()) {
            while (i < s.length() && s.charAt(i) > ' ') {
                i++;
            }
            while (i < s.length() && s.charAt(i) <= ' ') {
                i++;
            }
            cuts.add(Integer.valueOf(i));
        }
        int[] out = new int[cuts.size()];
        for (int k = 0; k < out.length; k++) {
            out[k] = cuts.get(k).intValue();
        }
        return out;
    }
}
