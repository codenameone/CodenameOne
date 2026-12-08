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
import com.codename1.wordprocessing.DocumentModel;
import com.codename1.wordprocessing.Paragraph;
import com.codename1.wordprocessing.TextPosition;

import java.util.ArrayList;
import java.util.List;

/// Where each character of a markup document's paragraphs sits in its source, so a caret on
/// one side of the split view can be shown on the other.
///
/// The source is the document's own serialization (or text the document was just parsed
/// from), so every paragraph's text appears in it in order, with markup between and around
/// the characters: heading and list markers, emphasis delimiters, code fences, LaTeX commands.
/// Each paragraph is matched from the start of a line, character by character, skipping what
/// is not its text. The map is rebuilt whenever either side changes; it holds no reference to
/// the editors.
final class MarkupPositions {
    // how far past the last matched character a character is looked for before it is
    // given up on (an entity or escape the page shows as something else)
    private static final int LOOKAHEAD = 160;

    private final List<String> ids = new ArrayList<String>();
    private final List<int[]> chars = new ArrayList<int[]>();
    private final List<Integer> starts = new ArrayList<Integer>();
    private final int length;

    private MarkupPositions(int length) {
        this.length = length;
    }

    /// Maps the paragraphs of `model` onto `source`.
    ///
    /// #### Parameters
    ///
    /// - `model`: the document
    ///
    /// - `source`: its markup
    ///
    /// - `format`: the markup format
    ///
    /// #### Returns
    ///
    /// the map
    static MarkupPositions build(DocumentModel model, String source, Document.Format format) {
        MarkupPositions m = new MarkupPositions(source.length());
        boolean tex = format == Document.Format.TEX;
        int pos = 0;
        for (int b = 0; b < model.size(); b++) {
            Block block = model.getBlock(b);
            if (!(block instanceof Paragraph)) {
                continue;
            }
            Paragraph p = (Paragraph) block;
            String text = p.plainText();
            pos = lineStart(source, pos, text);
            int[] at = new int[text.length()];
            int cur = pos;
            for (int i = 0; i < text.length(); i++) {
                int j = find(source, cur, text.charAt(i), tex);
                if (j < 0) {
                    at[i] = Math.min(cur, source.length());
                } else {
                    at[i] = j;
                    cur = j + 1;
                }
            }
            m.ids.add(p.id);
            m.chars.add(at);
            m.starts.add(Integer.valueOf(pos));
            pos = Math.min(cur, source.length());
        }
        return m;
    }

    // the start of the line the next paragraph begins on: past the current line, blank
    // lines and lines that are markup alone (fences, delimiters, environment brackets)
    private static int lineStart(String s, int pos, String text) {
        if (pos > 0 && pos <= s.length() && s.charAt(pos - 1) != '\n') {
            int nl = s.indexOf('\n', pos);
            pos = nl < 0 ? s.length() : nl + 1;
        }
        while (pos < s.length()) {
            int nl = s.indexOf('\n', pos);
            int end = nl < 0 ? s.length() : nl;
            String line = s.substring(pos, end).trim();
            boolean markupOnly = line.length() == 0 || line.startsWith("```") || line.startsWith("~~~")
                    || line.startsWith("----") || line.startsWith("....") || line.startsWith("|===")
                    || line.startsWith("\\begin{") || line.startsWith("\\end{")
                    || line.startsWith("\\documentclass") || line.startsWith("\\usepackage")
                    || line.startsWith("\\maketitle") || line.startsWith("[source")
                    || line.startsWith("[listing") || line.startsWith("[literal");
            // a raw block (a LaTeX preamble kept as written) is its own markup
            if (!markupOnly || line.length() > 0 && text.startsWith(line)) {
                return pos;
            }
            pos = nl < 0 ? s.length() : nl + 1;
        }
        return pos;
    }

    // the next index at or after `from` holding `c`, skipping LaTeX command names, or -1
    private static int find(String s, int from, char c, boolean tex) {
        int limit = Math.min(s.length(), from + LOOKAHEAD);
        int j = from;
        while (j < limit) {
            char x = s.charAt(j);
            if (tex && c != '\\' && x == '\\' && j + 1 < s.length() && Character.isLetter(s.charAt(j + 1))) {
                j += 2;
                while (j < s.length() && Character.isLetter(s.charAt(j))) {
                    j++;
                }
                continue;
            }
            if (x == c || c == ' ' && (x == '\n' || x == '\t') || c == '\u00a0' && x == ' ') {
                return j;
            }
            j++;
        }
        return -1;
    }

    /// The source offset of a document position.
    ///
    /// #### Parameters
    ///
    /// - `p`: the position
    ///
    /// #### Returns
    ///
    /// the offset, or -1 when the position is in no mapped paragraph
    int toSource(TextPosition p) {
        if (p == null) {
            return -1;
        }
        int i = ids.indexOf(p.paragraphId);
        if (i < 0) {
            return -1;
        }
        int[] at = chars.get(i);
        if (at.length == 0) {
            return starts.get(i).intValue();
        }
        int o = Math.max(0, p.offset);
        if (o < at.length) {
            return at[o];
        }
        return Math.min(length, at[at.length - 1] + 1);
    }

    /// The document position of a source offset: the paragraph whose line it is on, or the
    /// last one before it, at the character the caret is beside.
    ///
    /// #### Parameters
    ///
    /// - `offset`: the source offset
    ///
    /// #### Returns
    ///
    /// the position, or null when the document has no paragraph
    TextPosition toDocument(int offset) {
        int best = -1;
        for (int i = 0; i < starts.size(); i++) {
            if (starts.get(i).intValue() <= offset) {
                best = i;
            } else {
                break;
            }
        }
        if (best < 0) {
            if (ids.isEmpty()) {
                return null;
            }
            best = 0;
        }
        int[] at = chars.get(best);
        int o = 0;
        for (int k = 0; k < at.length; k++) {
            if (at[k] < offset) {
                o = k + 1;
            } else {
                break;
            }
        }
        return new TextPosition(ids.get(best), o);
    }
}
