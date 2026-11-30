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
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/// How an outline view shows a document: each paragraph indented by its outline level, with
/// the levels below a chosen one hidden, collapsed headings hiding what they head, and body
/// text optionally cut to its first line or shown without formatting.
///
/// The outline changes only what is shown. `apply` derives the document a view lays out; the
/// paragraphs it keeps have their own ids, so the caret and every edit still address the model.
/// The value is immutable.
public final class DocumentOutline {
    /// The indent of one outline level, in points.
    public static final float LEVEL_INDENT = 18;

    /// The most characters a body paragraph keeps when only first lines are shown.
    public static final int FIRST_LINE = 80;

    private final int showLevel;
    private final Set<String> collapsed;
    private final boolean firstLineOnly;
    private final boolean showFormatting;

    /// An outline showing every level, formatted, with nothing collapsed.
    public DocumentOutline() {
        this(0, null, false, true);
    }

    private DocumentOutline(int showLevel, Set<String> collapsed, boolean firstLineOnly,
            boolean showFormatting) {
        this.showLevel = Math.max(0, Math.min(9, showLevel));
        Set<String> c = new HashSet<String>();
        if (collapsed != null) {
            c.addAll(collapsed);
        }
        this.collapsed = Collections.unmodifiableSet(c);
        this.firstLineOnly = firstLineOnly;
        this.showFormatting = showFormatting;
    }

    /// The deepest level shown.
    ///
    /// #### Returns
    ///
    /// 1 to 9, or 0 when every level and the body text are shown
    public int getShowLevel() {
        return showLevel;
    }

    /// A copy showing levels down to `value`.
    ///
    /// #### Parameters
    ///
    /// - `value`: 1 to 9, or 0 for every level and the body text
    ///
    /// #### Returns
    ///
    /// the copy
    public DocumentOutline withShowLevel(int value) {
        return new DocumentOutline(value, collapsed, firstLineOnly, showFormatting);
    }

    /// Whether a heading is collapsed.
    ///
    /// #### Parameters
    ///
    /// - `paragraphId`: the heading's id
    ///
    /// #### Returns
    ///
    /// true when what it heads is hidden
    public boolean isCollapsed(String paragraphId) {
        return collapsed.contains(paragraphId);
    }

    /// A copy with a heading collapsed or expanded.
    ///
    /// #### Parameters
    ///
    /// - `paragraphId`: the heading's id
    ///
    /// - `value`: true to collapse
    ///
    /// #### Returns
    ///
    /// the copy
    public DocumentOutline withCollapsed(String paragraphId, boolean value) {
        Set<String> c = new HashSet<String>(collapsed);
        if (value) {
            c.add(paragraphId);
        } else {
            c.remove(paragraphId);
        }
        return new DocumentOutline(showLevel, c, firstLineOnly, showFormatting);
    }

    /// Whether body paragraphs show only their first line.
    ///
    /// #### Returns
    ///
    /// true when they are cut
    public boolean isFirstLineOnly() {
        return firstLineOnly;
    }

    /// A copy that cuts body paragraphs to their first line, or not.
    ///
    /// #### Parameters
    ///
    /// - `value`: true to cut
    ///
    /// #### Returns
    ///
    /// the copy
    public DocumentOutline withFirstLineOnly(boolean value) {
        return new DocumentOutline(showLevel, collapsed, value, showFormatting);
    }

    /// Whether the text keeps its formatting.
    ///
    /// #### Returns
    ///
    /// true by default
    public boolean isShowFormatting() {
        return showFormatting;
    }

    /// A copy showing the text formatted, or plain.
    ///
    /// #### Parameters
    ///
    /// - `value`: true for formatted
    ///
    /// #### Returns
    ///
    /// the copy
    public DocumentOutline withShowFormatting(boolean value) {
        return new DocumentOutline(showLevel, collapsed, firstLineOnly, value);
    }

    /// Whether the outline shows a paragraph.
    ///
    /// #### Parameters
    ///
    /// - `doc`: the document
    ///
    /// - `paragraphId`: a top-level paragraph's id
    ///
    /// #### Returns
    ///
    /// true when `apply` keeps it
    public boolean isShown(Document doc, String paragraphId) {
        Document shown = apply(doc);
        return shown.indexOf(paragraphId) >= 0;
    }

    /// The index after the last block a heading heads: the next paragraph at its level or above,
    /// or the end of the document.
    ///
    /// #### Parameters
    ///
    /// - `doc`: the document
    ///
    /// - `index`: the heading's index
    ///
    /// #### Returns
    ///
    /// the end of its section; `index + 1` for body text
    public static int sectionEnd(Document doc, int index) {
        Block b = doc.get(index);
        int level = b instanceof Paragraph ? ((Paragraph) b).outline() : 0;
        if (level == 0) {
            return index + 1;
        }
        int i = index + 1;
        while (i < doc.size()) {
            Block n = doc.get(i);
            int l = n instanceof Paragraph ? ((Paragraph) n).outline() : 0;
            if (l > 0 && l <= level) {
                break;
            }
            i++;
        }
        return i;
    }

    /// The document as the outline shows it.
    ///
    /// #### Parameters
    ///
    /// - `doc`: the document
    ///
    /// #### Returns
    ///
    /// a document of the shown paragraphs, indented by level, with no page or section breaks
    public Document apply(Document doc) {
        List<Block> out = new ArrayList<Block>();
        int hideBelow = 0;
        int current = 0;
        for (int i = 0; i < doc.size(); i++) {
            Block b = doc.get(i);
            if (!(b instanceof Paragraph)) {
                continue;
            }
            Paragraph p = (Paragraph) b;
            int level = p.outline();
            if (hideBelow > 0) {
                if (level > 0 && level <= hideBelow) {
                    hideBelow = 0;
                } else {
                    continue;
                }
            }
            if (level > 0) {
                current = level;
            }
            if (showLevel > 0 && (level == 0 || level > showLevel)) {
                continue;
            }
            if (level > 0 && collapsed.contains(p.id)) {
                hideBelow = level;
            }
            out.add(shown(p, level, current));
        }
        if (out.isEmpty()) {
            out.add(new Paragraph("outline-empty", RichText.EMPTY));
        }
        return doc.withBlocks(out);
    }

    private Paragraph shown(Paragraph p, int level, int current) {
        float indent = (level > 0 ? level - 1 : current) * LEVEL_INDENT;
        RichText text = p.text;
        if (firstLineOnly && level == 0 && text.length() > FIRST_LINE) {
            text = text.substring(0, FIRST_LINE);
        }
        if (!showFormatting) {
            text = RichText.of(text.plainText(), TextStyle.DEFAULT);
        }
        Paragraph q = showFormatting ? p : p.withStyle("Normal").withShading(-1).withBorders(0, 0, 0);
        return q.withText(text).withPageBreak(false).withIndents(indent, 0, 0).withSpacing(
                level > 0 ? 6 : 0, 3, 1);
    }
}
