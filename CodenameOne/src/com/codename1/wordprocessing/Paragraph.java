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
import java.util.List;

/// An immutable paragraph: styled text plus the paragraph's own layout. Distances are in points.
///
/// Every `with...` method returns a copy that keeps the id, so the copy replaces the original in
/// a document:
///
/// ```java
/// Paragraph p = new Paragraph("p1", RichText.of("Hello")).withAlign(Paragraph.CENTER);
/// ```
public final class Paragraph implements Block {
    /// Start-aligned text.
    public static final String LEFT = "left";

    /// Centered text.
    public static final String CENTER = "center";

    /// End-aligned text.
    public static final String RIGHT = "right";

    /// Text stretched to both margins.
    public static final String JUSTIFY = "justify";

    /// Not a list item.
    public static final String NO_LIST = "";

    /// A bulleted list item.
    public static final String BULLET = "bullet";

    /// A numbered list item.
    public static final String NUMBERED = "number";

    /// The block id.
    public final String id;

    /// The named paragraph style (`Normal`, `Heading1` ... `Heading6`, `Title`, `Quote`, `Code`
    /// or an application's own).
    public final String style;

    /// One of `LEFT`, `CENTER`, `RIGHT` or `JUSTIFY`.
    public final String align;

    /// One of `NO_LIST`, `BULLET` or `NUMBERED`.
    public final String list;

    /// The list nesting level, from zero.
    public final int listLevel;

    /// The number a numbered list restarts at, or zero to continue the previous list.
    public final int listStart;

    /// Space above the paragraph.
    public final float before;

    /// Space below the paragraph.
    public final float after;

    /// Left indent.
    public final float indent;

    /// Line spacing as a multiple of the single line height.
    public final float lineSpacing;

    /// Whether a page break precedes the paragraph.
    public final boolean pageBreak;

    /// Whether the paragraph stays on the page of the one that follows it.
    public final boolean keepNext;

    /// The paragraph's text.
    public final RichText text;

    /// The first line's indent relative to `indent`; negative for a hanging indent.
    public final float firstLine;

    /// The right indent, in points.
    public final float rightIndent;

    /// The tab stops, ordered by position; empty for the default stops every half inch.
    public final List<TabStop> tabs;

    /// Distributed alignment: every line, the last included, is spread to both margins.
    public static final String DISTRIBUTE = "distribute";

    /// The top border bit.
    public static final int BORDER_TOP = 1;

    /// The bottom border bit.
    public static final int BORDER_BOTTOM = 2;

    /// The left border bit.
    public static final int BORDER_LEFT = 4;

    /// The right border bit.
    public static final int BORDER_RIGHT = 8;

    /// Every border bit.
    public static final int BORDER_ALL = 15;

    /// Numbers as 1, 2, 3.
    public static final String FORMAT_DECIMAL = "decimal";

    /// Numbers as a, b, c.
    public static final String FORMAT_LOWER_LETTER = "lowerLetter";

    /// Numbers as A, B, C.
    public static final String FORMAT_UPPER_LETTER = "upperLetter";

    /// Numbers as i, ii, iii.
    public static final String FORMAT_LOWER_ROMAN = "lowerRoman";

    /// Numbers as I, II, III.
    public static final String FORMAT_UPPER_ROMAN = "upperRoman";

    /// A multilevel list: each level shows its parents' numbers, as 1.2.3.
    public static final String FORMAT_MULTILEVEL = "multilevel";

    /// A numbered list whose items show no label: they still belong to the list, are indented
    /// and counted as its items, but nothing is drawn before them (an OpenDocument level with
    /// an empty `style:num-format`, as LibreOffice writes for outline numbering that is off).
    public static final String FORMAT_NONE = "none";

    /// Keep the paragraph's lines on one page.
    public final boolean keepLines;

    /// Never leave one line of the paragraph alone at the top or bottom of a page.
    public final boolean widowControl;

    /// The explicit outline level, 1 to 9, or 0 for body text.
    public final int outlineLevel;

    /// Right to left text.
    public final boolean rtl;

    /// Explicitly left to right text: set only when the paragraph overrides a right to left
    /// section. When neither this nor `rtl` is set the paragraph inherits the section's
    /// direction. Never true together with `rtl`.
    public final boolean ltr;

    /// Paragraph direction inherited from the section.
    public static final int DIRECTION_INHERIT = 0;

    /// Paragraph direction forced left to right.
    public static final int DIRECTION_LTR = 1;

    /// Paragraph direction forced right to left.
    public static final int DIRECTION_RTL = 2;

    /// The background shade as 0xRRGGBB, or -1 for none.
    public final int shading;

    /// The bordered sides, as `BORDER_` bits.
    public final int borders;

    /// The border colour as 0xRRGGBB.
    public final int borderColor;

    /// The border width in points.
    public final float borderWidth;

    /// The list format: a bullet character, a `FORMAT_` constant, or empty for the default.
    public final String listFormat;

    /// True when the paragraph starts in the next column, or on the next page from the last one.
    public final boolean columnBreak;

    /// The names of the bookmarks that mark this paragraph, in the order they were added; a
    /// bookmark names a place that a cross-reference or "go to" can find.
    public final List<String> bookmarks;

    /// The editing permission marks (`w:permStart`, `w:permEnd`) written before the
    /// paragraph's text; a range runs from a start to the end of the same id, which may be in
    /// a later paragraph. Anchored like the bookmarks.
    final List<String> permBefore;

    /// The editing permission marks written after the paragraph's text.
    final List<String> permAfter;

    /// The number of lines a drop cap on the paragraph's first letter spans, or 0 for none.
    public final int dropCapLines;

    /// True when the drop cap hangs in the margin rather than in the text.
    public final boolean dropCapMargin;

    // The markup this paragraph was read from (with the blank lines before it), so an unedited
    // paragraph is written back byte for byte. Every copy but withId starts without it, which is
    // what makes an edit fall back to the canonical form. Not part of equals.
    MarkupSource markup;

    // Paragraph properties a file gave that the model does not hold, as markup of that file's
    // format, written back beside the modelled ones. Not part of equals.
    final String propMarkup;

    // The source file's tracked formatting change on this paragraph (a w:pPrChange: who
    // changed its properties, when, and what they were before) as markup, and the paragraph
    // format it was read beside (formatKey). Not part of equals; read through formatChange(),
    // which answers it only while the format is unchanged.
    private final String formatChange;
    private final String formatChangeKey;

    // The paragraph as it was before the tracked formatting change, which rejecting it
    // restores, or null. Valid only while formatChange() answers the record.
    private final Paragraph formatBefore;

    // The list a file numbered this paragraph by and what it decoded to, so a writer can keep
    // that file's list definition while the paragraph's list is unchanged. Not part of equals.
    final String sourceList;

    /// Which of this paragraph's indents the file stated itself rather than leaving them to its
    /// style or list, `STATED_` bits, so a writer states them again even where they are zero:
    /// a zero there overrides the indent the style or the list level would give.
    final int statedIndent;

    /// True for a list paragraph that shows no label, an OpenDocument `text:list-header`.
    final boolean listHeader;

    /// The OpenDocument list style this paragraph was read with, as markup, when the model has
    /// no form for it (a picture bullet); written back while the list still matches it.
    final OdfFrames.KeptList odfList;

    /// The picture a bulleted paragraph shows in place of its bullet character, at the size it
    /// is drawn (an OpenDocument `list-level-style-image`), or null for a character bullet.
    /// Not part of equals.
    public final Picture listPicture;

    /// The area fill an OpenDocument file gave this paragraph's own style, as the
    /// `graphic-properties` element it wrote (an explicit "no fill", a gradient or hatch name,
    /// a colour without a fill kind), or null. Written back while `shading` still equals
    /// `odfFillShading`, the shading it was read with; an edited shading writes the model's.
    /// Not part of equals.
    final String odfFill;

    /// The shading this paragraph was read with alongside `odfFill`.
    final int odfFillShading;

    /// The `style:text-properties` element an OpenDocument file gave this paragraph's own
    /// automatic style, as written, or null. Those properties format the paragraph's runs,
    /// which the model already holds; it is written back only while the paragraph has no
    /// text, where nothing else carries it (the formatting an empty paragraph's mark has).
    /// Not part of equals.
    final String odfMarkText;

    /// True when an OpenDocument file stated an empty tab stop list for this paragraph, which
    /// clears the tab stops its style would give; written back while `tabs` is still empty.
    /// Not part of equals.
    final boolean odfNoTabs;

    /// True when an OpenDocument file gave this paragraph's own style an empty
    /// `style:background-image`, an explicit "no background picture". Not part of equals.
    final boolean odfNoImage;

    // The LaTeX command a heading or bibliography was read from when the model has no word
    // for it (a starred heading, a part, the database name); kept through edits so the LaTeX
    // writer can say it again. Not part of equals.
    final String texCommand;

    static final int STATED_LEFT = 1;
    static final int STATED_RIGHT = 2;
    static final int STATED_FIRST = 4;

    /// A `Normal` paragraph with default layout.
    ///
    /// #### Parameters
    ///
    /// - `id`: the block id
    ///
    /// - `text`: the text
    public Paragraph(String id, RichText text) {
        this(id, "Normal", LEFT, NO_LIST, 0, 0, 0, 8, 0, 1.15f, false, false, text);
    }

    /// A paragraph with every attribute given.
    ///
    /// #### Parameters
    ///
    /// - `id`: the block id
    ///
    /// - `style`: the named style
    ///
    /// - `align`: the alignment
    ///
    /// - `list`: the list kind
    ///
    /// - `listLevel`: the list level, 0 to 8
    ///
    /// - `listStart`: the restart number, or zero
    ///
    /// - `before`: space above
    ///
    /// - `after`: space below
    ///
    /// - `indent`: left indent
    ///
    /// - `lineSpacing`: the line spacing multiple
    ///
    /// - `pageBreak`: page break before
    ///
    /// - `keepNext`: keep with next
    ///
    /// - `text`: the text
    public Paragraph(String id, String style, String align, String list, int listLevel,
            int listStart, float before, float after, float indent, float lineSpacing,
            boolean pageBreak, boolean keepNext, RichText text) {
        this(id, style, align, list, listLevel, listStart, before, after, indent, lineSpacing,
                pageBreak, keepNext, text, 0, 0, null, null);
    }

    private Paragraph(String id, String style, String align, String list, int listLevel,
            int listStart, float before, float after, float indent, float lineSpacing,
            boolean pageBreak, boolean keepNext, RichText text, float firstLine,
            float rightIndent, List<TabStop> tabs, Ext e) {
        if (id == null || id.length() == 0) {
            throw new IllegalArgumentException("Paragraph id is required");
        }
        this.id = id;
        this.style = style == null || style.length() == 0 ? "Normal" : style;
        this.align = CENTER.equals(align) || RIGHT.equals(align) || JUSTIFY.equals(align)
                || DISTRIBUTE.equals(align) ? align : LEFT;
        this.list = BULLET.equals(list) || NUMBERED.equals(list) ? list : NO_LIST;
        this.listLevel = Math.max(0, Math.min(8, listLevel));
        this.listStart = Math.max(0, listStart);
        this.before = Math.max(0, before);
        this.after = Math.max(0, after);
        this.indent = indent;
        this.lineSpacing = lineSpacing > 0 ? lineSpacing : 1;
        this.pageBreak = pageBreak;
        this.keepNext = keepNext;
        this.text = text == null ? RichText.EMPTY : text;
        this.firstLine = finite(firstLine);
        this.rightIndent = finite(rightIndent);
        List<TabStop> t = new ArrayList<TabStop>();
        if (tabs != null) {
            for (TabStop s : tabs) {
                if (s == null || t.size() >= 64) {
                    continue;
                }
                int i = 0;
                while (i < t.size() && t.get(i).position < s.position) {
                    i++;
                }
                if (i < t.size() && Float.compare(t.get(i).position, s.position) == 0) {
                    t.set(i, s);
                } else {
                    t.add(i, s);
                }
            }
        }
        this.tabs = Collections.unmodifiableList(t);
        Ext x = e == null ? new Ext() : e;
        this.keepLines = x.keepLines;
        this.widowControl = x.widowControl;
        this.outlineLevel = Math.max(0, Math.min(9, x.outlineLevel));
        this.rtl = x.rtl;
        this.ltr = x.ltr && !x.rtl;
        this.shading = x.shading < 0 ? -1 : x.shading & 0xffffff;
        this.borders = x.borders & BORDER_ALL;
        this.borderColor = x.borderColor & 0xffffff;
        float w = finite(x.borderWidth);
        this.borderWidth = w <= 0 ? 0.5f : Math.min(12, w);
        this.listFormat = x.listFormat == null ? "" : x.listFormat;
        this.columnBreak = x.columnBreak;
        List<String> bm = new ArrayList<String>();
        if (x.bookmarks != null) {
            for (String n : x.bookmarks) {
                if (n != null && n.length() > 0 && !bm.contains(n)) {
                    bm.add(n);
                }
            }
        }
        this.bookmarks = Collections.unmodifiableList(bm);
        this.permBefore = x.permBefore == null ? Collections.<String>emptyList()
                : Collections.unmodifiableList(new ArrayList<String>(x.permBefore));
        this.permAfter = x.permAfter == null ? Collections.<String>emptyList()
                : Collections.unmodifiableList(new ArrayList<String>(x.permAfter));
        this.dropCapLines = Math.max(0, Math.min(10, x.dropCapLines));
        this.dropCapMargin = this.dropCapLines > 0 && x.dropCapMargin;
        this.propMarkup = x.propMarkup == null ? "" : x.propMarkup;
        this.formatChange = x.formatChange == null ? "" : x.formatChange;
        this.formatChangeKey = x.formatChangeKey == null ? "" : x.formatChangeKey;
        this.formatBefore = x.formatBefore;
        this.sourceList = x.sourceList == null ? "" : x.sourceList;
        this.statedIndent = x.statedIndent;
        this.listHeader = x.listHeader;
        this.odfList = x.odfList;
        this.listPicture = x.listPicture;
        this.odfFill = x.odfFill;
        this.odfFillShading = x.odfFillShading;
        this.odfMarkText = x.odfMarkText;
        this.odfNoTabs = x.odfNoTabs;
        this.odfNoImage = x.odfNoImage;
        this.texCommand = x.texCommand;
    }

    /// A copy remembering the LaTeX command it was read from; see `texCommand`.
    Paragraph withTexCommand(String value) {
        Ext x = ext();
        x.texCommand = value;
        return with(x);
    }

    /// A copy that does, or does not, state "no background picture"; see `odfNoImage`.
    Paragraph withOdfNoImage(boolean value) {
        if (value == odfNoImage) {
            return this;
        }
        Ext x = ext();
        x.odfNoImage = value;
        return with(x);
    }

    /// A copy that does, or does not, state an empty tab stop list; see `odfNoTabs`.
    Paragraph withOdfNoTabs(boolean value) {
        if (value == odfNoTabs) {
            return this;
        }
        Ext x = ext();
        x.odfNoTabs = value;
        return with(x);
    }

    /// A copy carrying the OpenDocument area fill its style was read with; see `odfFill`.
    Paragraph withOdfFill(String raw, int readShading) {
        Ext x = ext();
        x.odfFill = raw;
        x.odfFillShading = readShading < 0 ? -1 : readShading & 0xffffff;
        return with(x);
    }

    /// A copy carrying the text properties element of its OpenDocument style; see `odfMarkText`.
    Paragraph withOdfMarkText(String raw) {
        if (raw == null && odfMarkText == null) {
            return this;
        }
        Ext x = ext();
        x.odfMarkText = raw;
        return with(x);
    }

    /// The kept OpenDocument text properties element while the paragraph is empty, else null.
    String keptOdfMarkText() {
        return odfMarkText != null && text.length() == 0 ? odfMarkText : null;
    }

    /// The kept OpenDocument fill element while the shading is the one it was read with, else null.
    String keptOdfFill() {
        return odfFill != null && odfFillShading == shading ? odfFill : null;
    }

    /// A copy carrying the OpenDocument list style it was read with; see `odfList`.
    Paragraph withOdfList(OdfFrames.KeptList value) {
        if (value == odfList) { //NOPMD CompareObjectsWithEquals - the same kept style is no change
            return this;
        }
        Ext x = ext();
        x.odfList = value;
        return with(x);
    }

    /// A copy whose bullet is drawn as a picture instead of a character.
    ///
    /// #### Parameters
    ///
    /// - `value`: the picture at the size it is drawn, or null for a character bullet
    ///
    /// #### Returns
    ///
    /// the copy
    public Paragraph withListPicture(Picture value) {
        if (value == listPicture) { //NOPMD CompareObjectsWithEquals - the same picture is no change
            return this;
        }
        Ext x = ext();
        x.listPicture = value;
        return with(x);
    }

    /// Whether this is a list paragraph that keeps its place in the list but shows no label,
    /// an OpenDocument `text:list-header`.
    ///
    /// #### Returns
    ///
    /// true for an unlabelled list paragraph
    public boolean isListHeader() {
        return listHeader;
    }

    /// Whether the paragraph states an empty tab stop list, clearing the stops its style
    /// would give; it holds only while `tabs` is empty.
    ///
    /// #### Returns
    ///
    /// true when the paragraph clears its inherited tab stops
    public boolean isClearedTabStops() {
        return odfNoTabs && tabs.isEmpty();
    }

    /// A copy that does, or does not, clear the tab stops its style would give; see
    /// `isClearedTabStops()`.
    ///
    /// #### Parameters
    ///
    /// - `value`: true to clear the inherited stops
    ///
    /// #### Returns
    ///
    /// the copy
    public Paragraph withClearedTabStops(boolean value) {
        return withOdfNoTabs(value);
    }

    /// A copy that is, or is not, a list paragraph that shows no label; see `isListHeader()`.
    ///
    /// #### Parameters
    ///
    /// - `value`: true for an unlabelled list paragraph
    ///
    /// #### Returns
    ///
    /// the copy
    public Paragraph withListHeader(boolean value) {
        Ext x = ext();
        x.listHeader = value;
        return with(x);
    }

    /// A copy whose indents the file stated directly; see `statedIndent`.
    Paragraph withStatedIndent(int value) {
        Ext x = ext();
        x.statedIndent = value;
        return with(x);
    }

    /// A copy carrying what a file said that the model does not hold: paragraph properties
    /// as markup a writer puts back, and the list the paragraph was numbered by.
    Paragraph withSourceProps(String markup, String list) {
        Ext x = ext();
        x.propMarkup = markup;
        x.sourceList = list;
        return with(x);
    }

    /// A copy carrying a tracked formatting change read from a file, recorded against this
    /// paragraph's current format: a later change of that format drops it.
    Paragraph withFormatChange(String value) {
        return withFormatChange(value, null);
    }

    /// A copy carrying a tracked formatting change and the paragraph as it was before it
    /// (`before`, its format is what rejecting the change restores; null when unknown).
    Paragraph withFormatChange(String value, Paragraph before) {
        Ext x = ext();
        x.formatChange = value == null ? "" : value;
        x.formatChangeKey = formatKey();
        x.formatBefore = before == null ? null : before.withFormatChange("", null);
        return with(x);
    }

    /// The paragraph as it was before its tracked formatting change, with this paragraph's
    /// text, or null when it has no change or the change is not known in full.
    Paragraph formatBefore() {
        if (formatBefore == null || formatChange().length() == 0) {
            return null;
        }
        return formatBefore.withText(text);
    }

    /// The tracked formatting change this paragraph was read with, or empty when it had none
    /// or its format has changed since, which makes the record describe properties it no
    /// longer has.
    String formatChange() {
        if (formatChange.length() == 0 || !formatChangeKey.equals(formatKey())) {
            return "";
        }
        return formatChange;
    }

    /// The paragraph's format, everything but its id, text and bookmarks, as one string.
    String formatKey() {
        StringBuilder b = new StringBuilder(128);
        b.append(style).append('|').append(align).append('|').append(list).append('|')
                .append(listLevel).append('|').append(listStart).append('|').append(before)
                .append('|').append(after).append('|').append(indent).append('|')
                .append(lineSpacing).append('|').append(pageBreak).append(keepNext)
                .append(keepLines).append(widowControl).append(rtl).append(ltr).append(columnBreak)
                .append(dropCapMargin).append(listHeader).append('|').append(firstLine)
                .append('|').append(rightIndent).append('|');
        for (TabStop t : tabs) {
            b.append(t.position).append(t.alignment).append(t.leader).append(',');
        }
        b.append('|')
                .append(outlineLevel).append('|').append(shading).append('|').append(borders)
                .append('|').append(borderColor).append('|').append(borderWidth).append('|')
                .append(listFormat).append('|').append(dropCapLines);
        return b.toString();
    }

    // The attributes added after the public constructors were fixed, carried as one value so a
    // copy changes one of them without a constructor per combination.
    private static final class Ext {
        boolean keepLines;
        boolean widowControl = true;
        int outlineLevel;
        boolean rtl;
        boolean ltr;
        int shading = -1;
        int borders;
        int borderColor;
        float borderWidth = 0.5f;
        String listFormat = "";
        boolean columnBreak;
        List<String> bookmarks;
        List<String> permBefore;
        List<String> permAfter;
        int dropCapLines;
        boolean dropCapMargin;
        String propMarkup = "";
        String formatChange = "";
        String formatChangeKey = "";
        Paragraph formatBefore;
        String sourceList = "";
        int statedIndent;
        boolean listHeader;
        OdfFrames.KeptList odfList;
        Picture listPicture;
        String odfFill;
        int odfFillShading = -1;
        String odfMarkText;
        boolean odfNoTabs;
        boolean odfNoImage;
        String texCommand;
    }

    private Ext ext() {
        Ext x = new Ext();
        x.keepLines = keepLines;
        x.widowControl = widowControl;
        x.outlineLevel = outlineLevel;
        x.rtl = rtl;
        x.ltr = ltr;
        x.shading = shading;
        x.borders = borders;
        x.borderColor = borderColor;
        x.borderWidth = borderWidth;
        x.listFormat = listFormat;
        x.columnBreak = columnBreak;
        x.bookmarks = bookmarks;
        x.permBefore = permBefore;
        x.permAfter = permAfter;
        x.dropCapLines = dropCapLines;
        x.dropCapMargin = dropCapMargin;
        x.propMarkup = propMarkup;
        x.formatChange = formatChange;
        x.formatChangeKey = formatChangeKey;
        x.formatBefore = formatBefore;
        x.sourceList = sourceList;
        x.statedIndent = statedIndent;
        x.listHeader = listHeader;
        x.odfList = odfList;
        x.listPicture = listPicture;
        x.odfFill = odfFill;
        x.odfFillShading = odfFillShading;
        x.odfMarkText = odfMarkText;
        x.odfNoTabs = odfNoTabs;
        x.odfNoImage = odfNoImage;
        x.texCommand = texCommand;
        return x;
    }

    private Paragraph with(Ext x) {
        return new Paragraph(id, style, align, list, listLevel, listStart, before, after, indent,
                lineSpacing, pageBreak, keepNext, text, firstLine, rightIndent, tabs, x);
    }

    /// A copy that keeps, or does not keep, its lines on one page.
    ///
    /// #### Parameters
    ///
    /// - `value`: keep the lines together
    ///
    /// #### Returns
    ///
    /// the copy
    public Paragraph withKeepLines(boolean value) {
        Ext x = ext();
        x.keepLines = value;
        return with(x);
    }

    /// A copy with widow and orphan control switched.
    ///
    /// #### Parameters
    ///
    /// - `value`: true to never leave a single line at the top or bottom of a page
    ///
    /// #### Returns
    ///
    /// the copy
    public Paragraph withWidowControl(boolean value) {
        Ext x = ext();
        x.widowControl = value;
        return with(x);
    }

    /// A copy with an explicit outline level.
    ///
    /// #### Parameters
    ///
    /// - `value`: 1 to 9, or 0 for body text (a heading style still gives its own level)
    ///
    /// #### Returns
    ///
    /// the copy
    public Paragraph withOutlineLevel(int value) {
        Ext x = ext();
        x.outlineLevel = value;
        return with(x);
    }

    /// A copy whose text runs right to left, or left to right.
    ///
    /// #### Parameters
    ///
    /// - `value`: true for right to left
    ///
    /// #### Returns
    ///
    /// the copy
    public Paragraph withRtl(boolean value) {
        Ext x = ext();
        x.rtl = value;
        x.ltr = false;
        return with(x);
    }

    /// The paragraph's own direction: `DIRECTION_INHERIT`, `DIRECTION_LTR` or `DIRECTION_RTL`.
    ///
    /// #### Returns
    ///
    /// the direction
    public int direction() {
        return rtl ? DIRECTION_RTL : ltr ? DIRECTION_LTR : DIRECTION_INHERIT;
    }

    /// Whether the paragraph runs right to left inside a section of the given direction.
    ///
    /// #### Parameters
    ///
    /// - `sectionRtl`: true when the enclosing section is right to left
    ///
    /// #### Returns
    ///
    /// true for right to left
    public boolean isRtlIn(boolean sectionRtl) {
        return rtl || sectionRtl && !ltr;
    }

    /// A copy with the given direction.
    ///
    /// #### Parameters
    ///
    /// - `direction`: `DIRECTION_INHERIT`, `DIRECTION_LTR` or `DIRECTION_RTL`
    ///
    /// #### Returns
    ///
    /// the copy
    public Paragraph withDirection(int direction) {
        Ext x = ext();
        x.rtl = direction == DIRECTION_RTL;
        x.ltr = direction == DIRECTION_LTR;
        return with(x);
    }

    /// A copy with a background shade.
    ///
    /// #### Parameters
    ///
    /// - `rgb`: the colour as 0xRRGGBB, or -1 for none
    ///
    /// #### Returns
    ///
    /// the copy
    public Paragraph withShading(int rgb) {
        Ext x = ext();
        x.shading = rgb;
        return with(x);
    }

    /// A copy with borders.
    ///
    /// #### Parameters
    ///
    /// - `sides`: the sides as `BORDER_TOP`, `BORDER_BOTTOM`, `BORDER_LEFT` and `BORDER_RIGHT` bits
    ///
    /// - `rgb`: the line colour as 0xRRGGBB
    ///
    /// - `width`: the line width in points
    ///
    /// #### Returns
    ///
    /// the copy
    public Paragraph withBorders(int sides, int rgb, float width) {
        Ext x = ext();
        x.borders = sides;
        x.borderColor = rgb;
        x.borderWidth = width;
        return with(x);
    }

    /// A copy with a list format: for a bullet list the bullet character, for a numbered list
    /// one of the `FORMAT_` constants. Empty is the default for the kind and level.
    ///
    /// #### Parameters
    ///
    /// - `value`: the format
    ///
    /// #### Returns
    ///
    /// the copy
    public Paragraph withListFormat(String value) {
        Ext x = ext();
        x.listFormat = value;
        return with(x);
    }

    /// A copy that starts, or does not start, in the next column.
    ///
    /// #### Parameters
    ///
    /// - `value`: true for a column break before the paragraph
    ///
    /// #### Returns
    ///
    /// the copy
    public Paragraph withColumnBreak(boolean value) {
        Ext x = ext();
        x.columnBreak = value;
        return with(x);
    }

    /// A copy marked by these bookmarks.
    ///
    /// #### Parameters
    ///
    /// - `names`: the bookmark names; duplicates and empty names are dropped
    ///
    /// #### Returns
    ///
    /// the copy
    public Paragraph withBookmarks(List<String> names) {
        Ext x = ext();
        x.bookmarks = names;
        return with(x);
    }

    /// A copy with these editing permission marks before and after its text.
    Paragraph withPermissions(List<String> before, List<String> after) {
        Ext x = ext();
        x.permBefore = before;
        x.permAfter = after;
        return with(x);
    }

    /// A copy whose first letter is, or is not, a drop cap.
    ///
    /// #### Parameters
    ///
    /// - `lines`: the lines the letter spans, 0 for no drop cap
    ///
    /// - `inMargin`: true to hang the letter in the margin
    ///
    /// #### Returns
    ///
    /// the copy
    public Paragraph withDropCap(int lines, boolean inMargin) {
        Ext x = ext();
        x.dropCapLines = lines;
        x.dropCapMargin = inMargin;
        return with(x);
    }

    /// The paragraph's level in the outline: the heading level for a heading style, otherwise
    /// the explicit outline level.
    ///
    /// #### Returns
    ///
    /// 1 to 9, or 0 for body text
    public int outline() {
        int h = headingLevel();
        return h > 0 ? h : outlineLevel;
    }

    private static float finite(float v) {
        return Float.isNaN(v) || Float.isInfinite(v) ? 0 : Math.max(-2000, Math.min(2000, v));
    }

    /// A copy with different indents.
    ///
    /// #### Parameters
    ///
    /// - `left`: the left indent
    ///
    /// - `first`: the first line's indent relative to `left`; negative hangs
    ///
    /// - `right`: the right indent
    ///
    /// #### Returns
    ///
    /// the copy
    public Paragraph withIndents(float left, float first, float right) {
        return new Paragraph(id, style, align, list, listLevel, listStart, before, after, left,
                lineSpacing, pageBreak, keepNext, text, first, right, tabs, ext());
    }

    /// A copy with different tab stops.
    ///
    /// #### Parameters
    ///
    /// - `value`: the stops in any order, or null for the default ones; at most 64 are kept and
    /// a later stop at the same position replaces an earlier one
    ///
    /// #### Returns
    ///
    /// the copy
    public Paragraph withTabs(List<TabStop> value) {
        return new Paragraph(id, style, align, list, listLevel, listStart, before, after, indent,
                lineSpacing, pageBreak, keepNext, text, firstLine, rightIndent, value, ext());
    }

    /// The block id.
    ///
    /// #### Returns
    ///
    /// the id
    @Override
    public String id() {
        return id;
    }

    /// The text without formatting.
    ///
    /// #### Returns
    ///
    /// the characters
    public String plainText() {
        return text.plainText();
    }

    /// Whether the paragraph is a heading, that is its style is `Heading1` to `Heading6` or
    /// `Title`.
    ///
    /// #### Returns
    ///
    /// true for a heading
    public boolean isHeading() {
        return headingLevel() > 0;
    }

    /// The heading level: 1 to 6 for `Heading1` to `Heading6`, 1 for `Title`, 0 otherwise.
    ///
    /// #### Returns
    ///
    /// the level
    public int headingLevel() {
        if ("Title".equals(style)) {
            return 1;
        }
        if (style.length() == 8 && style.startsWith("Heading")) {
            char c = style.charAt(7);
            if (c >= '1' && c <= '6') {
                return c - '0';
            }
        }
        return 0;
    }

    /// A copy with different text.
    ///
    /// #### Parameters
    ///
    /// - `value`: the text
    ///
    /// #### Returns
    ///
    /// the copy
    public Paragraph withText(RichText value) {
        return new Paragraph(id, style, align, list, listLevel, listStart, before, after, indent,
                lineSpacing, pageBreak, keepNext, value, firstLine, rightIndent, tabs, ext());
    }

    /// A copy with a different named style.
    ///
    /// #### Parameters
    ///
    /// - `value`: the style
    ///
    /// #### Returns
    ///
    /// the copy
    public Paragraph withStyle(String value) {
        return new Paragraph(id, value, align, list, listLevel, listStart, before, after, indent,
                lineSpacing, pageBreak, keepNext, text, firstLine, rightIndent, tabs, ext());
    }

    /// A copy with a different alignment.
    ///
    /// #### Parameters
    ///
    /// - `value`: `LEFT`, `CENTER`, `RIGHT` or `JUSTIFY`
    ///
    /// #### Returns
    ///
    /// the copy
    public Paragraph withAlign(String value) {
        return new Paragraph(id, style, value, list, listLevel, listStart, before, after, indent,
                lineSpacing, pageBreak, keepNext, text, firstLine, rightIndent, tabs, ext());
    }

    /// A copy with different list membership.
    ///
    /// #### Parameters
    ///
    /// - `kind`: `NO_LIST`, `BULLET` or `NUMBERED`
    ///
    /// - `level`: the nesting level
    ///
    /// #### Returns
    ///
    /// the copy
    public Paragraph withList(String kind, int level) {
        return new Paragraph(id, style, align, kind, level, listStart, before, after, indent,
                lineSpacing, pageBreak, keepNext, text, firstLine, rightIndent, tabs, ext());
    }

    /// A copy whose numbered list restarts.
    ///
    /// #### Parameters
    ///
    /// - `value`: the first number, or zero to continue
    ///
    /// #### Returns
    ///
    /// the copy
    public Paragraph withListStart(int value) {
        return new Paragraph(id, style, align, list, listLevel, value, before, after, indent,
                lineSpacing, pageBreak, keepNext, text, firstLine, rightIndent, tabs, ext());
    }

    /// A copy with different spacing.
    ///
    /// #### Parameters
    ///
    /// - `spaceBefore`: space above
    ///
    /// - `spaceAfter`: space below
    ///
    /// - `lines`: the line spacing multiple
    ///
    /// #### Returns
    ///
    /// the copy
    public Paragraph withSpacing(float spaceBefore, float spaceAfter, float lines) {
        return new Paragraph(id, style, align, list, listLevel, listStart, spaceBefore, spaceAfter,
                indent, lines, pageBreak, keepNext, text, firstLine, rightIndent, tabs, ext());
    }

    /// A copy with a different left indent.
    ///
    /// #### Parameters
    ///
    /// - `value`: the indent
    ///
    /// #### Returns
    ///
    /// the copy
    public Paragraph withIndent(float value) {
        return new Paragraph(id, style, align, list, listLevel, listStart, before, after, value,
                lineSpacing, pageBreak, keepNext, text, firstLine, rightIndent, tabs, ext());
    }

    /// A copy with the page break switched.
    ///
    /// #### Parameters
    ///
    /// - `value`: break before or not
    ///
    /// #### Returns
    ///
    /// the copy
    public Paragraph withPageBreak(boolean value) {
        return new Paragraph(id, style, align, list, listLevel, listStart, before, after, indent,
                lineSpacing, value, keepNext, text, firstLine, rightIndent, tabs, ext());
    }

    /// A copy with keep-with-next switched.
    ///
    /// #### Parameters
    ///
    /// - `value`: keep or not
    ///
    /// #### Returns
    ///
    /// the copy
    public Paragraph withKeepNext(boolean value) {
        return new Paragraph(id, style, align, list, listLevel, listStart, before, after, indent,
                lineSpacing, pageBreak, value, text, firstLine, rightIndent, tabs, ext());
    }

    /// A copy with another id, used when a paragraph is duplicated.
    ///
    /// #### Parameters
    ///
    /// - `value`: the new id
    ///
    /// #### Returns
    ///
    /// the copy
    @Override
    public Paragraph withId(String value) {
        Paragraph p = new Paragraph(value, style, align, list, listLevel, listStart, before, after,
                indent, lineSpacing, pageBreak, keepNext, text, firstLine, rightIndent, tabs, ext());
        p.markup = markup;
        return p;
    }

    /// Two paragraphs are equal when every attribute, the id included, is.
    ///
    /// #### Parameters
    ///
    /// - `o`: the other object
    ///
    /// #### Returns
    ///
    /// true when equal
    @Override
    public boolean equals(Object o) {
        if (this == o) {
            return true;
        }
        if (!(o instanceof Paragraph)) {
            return false;
        }
        Paragraph p = (Paragraph) o;
        return id.equals(p.id) && style.equals(p.style) && align.equals(p.align)
                && list.equals(p.list) && listLevel == p.listLevel && listStart == p.listStart
                && Float.floatToIntBits(before) == Float.floatToIntBits(p.before)
                && Float.floatToIntBits(after) == Float.floatToIntBits(p.after)
                && Float.floatToIntBits(indent) == Float.floatToIntBits(p.indent)
                && Float.floatToIntBits(lineSpacing) == Float.floatToIntBits(p.lineSpacing)
                && pageBreak == p.pageBreak && keepNext == p.keepNext && text.equals(p.text)
                && Float.floatToIntBits(firstLine) == Float.floatToIntBits(p.firstLine)
                && Float.floatToIntBits(rightIndent) == Float.floatToIntBits(p.rightIndent)
                && tabs.equals(p.tabs) && keepLines == p.keepLines
                && widowControl == p.widowControl && outlineLevel == p.outlineLevel && rtl == p.rtl
                && ltr == p.ltr
                && shading == p.shading && borders == p.borders && borderColor == p.borderColor
                && Float.floatToIntBits(borderWidth) == Float.floatToIntBits(p.borderWidth)
                && listFormat.equals(p.listFormat) && columnBreak == p.columnBreak
                && bookmarks.equals(p.bookmarks) && dropCapLines == p.dropCapLines
                && dropCapMargin == p.dropCapMargin && listHeader == p.listHeader;
    }

    /// A hash consistent with `equals`.
    ///
    /// #### Returns
    ///
    /// the hash
    @Override
    public int hashCode() {
        return (id.hashCode() * 31 + style.hashCode()) * 31 + text.hashCode();
    }
}
