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
package com.codenameone.office.edit;

import com.codename1.wordprocessing.Block;
import com.codename1.wordprocessing.Document;
import com.codename1.wordprocessing.Paragraph;
import com.codename1.wordprocessing.Table;
import com.codename1.wordprocessing.TextPosition;
import java.util.ArrayList;
import java.util.List;

/// Walks a document's paragraphs in reading order, table cells included, and finds where a
/// paragraph sits: the commands that search, count and move by paragraph use it.
public final class DocWalk {
    /// Where a paragraph is: the top-level block index, and its table cell when it is in one.
    public static final class Place {
        /// The index of the top-level block holding the paragraph.
        public final int block;
        /// The table's row, or -1 outside a table.
        public final int row;
        /// The table's column, or -1 outside a table.
        public final int column;

        Place(int block, int row, int column) {
            this.block = block;
            this.row = row;
            this.column = column;
        }

        /// Whether the paragraph is in a table.
        ///
        /// #### Returns
        ///
        /// true in a table cell
        public boolean inTable() {
            return row >= 0;
        }
    }

    private DocWalk() {
    }

    /// Every paragraph in reading order.
    ///
    /// #### Parameters
    ///
    /// - `doc`: the document
    ///
    /// #### Returns
    ///
    /// the paragraphs
    public static List<Paragraph> paragraphs(Document doc) {
        List<Paragraph> out = new ArrayList<Paragraph>();
        collect(doc.blocks, out);
        return out;
    }

    /// The paragraphs of a list of blocks, in reading order.
    ///
    /// #### Parameters
    ///
    /// - `blocks`: the blocks
    /// - `out`: where they go
    public static void collect(List<Block> blocks, List<Paragraph> out) {
        for (Block b : blocks) {
            if (b instanceof Paragraph) {
                out.add((Paragraph) b);
            } else if (b instanceof Table) {
                Table t = (Table) b;
                for (int r = 0; r < t.rows(); r++) {
                    for (int c = 0; c < t.columns(); c++) {
                        if (!t.covered(r, c)) {
                            collect(t.cell(r, c), out);
                        }
                    }
                }
            }
        }
    }

    /// Where a paragraph is.
    ///
    /// #### Parameters
    ///
    /// - `doc`: the document
    /// - `paragraphId`: the paragraph
    ///
    /// #### Returns
    ///
    /// its place, or null when it is not in the document
    public static Place place(Document doc, String paragraphId) {
        for (int i = 0; i < doc.blocks.size(); i++) {
            Block b = doc.blocks.get(i);
            if (b instanceof Paragraph && ((Paragraph) b).id.equals(paragraphId)) {
                return new Place(i, -1, -1);
            }
            if (b instanceof Table) {
                Table t = (Table) b;
                for (int r = 0; r < t.rows(); r++) {
                    for (int c = 0; c < t.columns(); c++) {
                        List<Paragraph> in = new ArrayList<Paragraph>();
                        collect(t.cell(r, c), in);
                        for (Paragraph p : in) {
                            if (p.id.equals(paragraphId)) {
                                return new Place(i, r, c);
                            }
                        }
                    }
                }
            }
        }
        return null;
    }

    /// The caret's place.
    ///
    /// #### Parameters
    ///
    /// - `doc`: the document
    /// - `caret`: the caret
    ///
    /// #### Returns
    ///
    /// its place, or null
    public static Place place(Document doc, TextPosition caret) {
        return caret == null ? null : place(doc, caret.paragraphId);
    }

    /// The table the caret is in.
    ///
    /// #### Parameters
    ///
    /// - `doc`: the document
    /// - `caret`: the caret
    ///
    /// #### Returns
    ///
    /// the table, or null outside one
    public static Table table(Document doc, TextPosition caret) {
        Place p = place(doc, caret);
        if (p == null || !p.inTable()) {
            return null;
        }
        return (Table) doc.blocks.get(p.block);
    }

    /// Finds text, ignoring case in ASCII and Latin letters alike.
    ///
    /// #### Parameters
    ///
    /// - `hay`: where to look
    /// - `needle`: what to find
    /// - `from`: the first index to try
    /// - `matchCase`: whether case must match
    ///
    /// #### Returns
    ///
    /// the index, or -1
    public static int indexOf(String hay, String needle, int from, boolean matchCase) {
        int n = needle.length();
        if (n == 0) {
            return -1;
        }
        for (int i = Math.max(0, from); i + n <= hay.length(); i++) {
            if (hay.regionMatches(!matchCase, i, needle, 0, n)) {
                return i;
            }
        }
        return -1;
    }

    /// Finds text backwards.
    ///
    /// #### Parameters
    ///
    /// - `hay`: where to look
    /// - `needle`: what to find
    /// - `before`: matches must start before this index
    /// - `matchCase`: whether case must match
    ///
    /// #### Returns
    ///
    /// the index, or -1
    public static int lastIndexOf(String hay, String needle, int before, boolean matchCase) {
        int n = needle.length();
        for (int i = Math.min(before - 1, hay.length() - n); i >= 0 && n > 0; i--) {
            if (hay.regionMatches(!matchCase, i, needle, 0, n)) {
                return i;
            }
        }
        return -1;
    }
}
