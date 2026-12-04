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

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;

/// What a markup format keeps of a document, so an editor can offer only that.
///
/// `allows` answers per feature. `check` lists what a document holds that the format would lose,
/// and `conform` strips it from a block, for pasted or received content; installed with
/// `DocumentModel.setBlockFilter`, the profile conforms every edit as it is made.
///
/// Both are computed from the writer itself, not from a table: each block is written alone in
/// the format, read back, and compared with the original attribute by attribute. A feature is
/// reported, and conformed, exactly when that round trip changes it. Raw markup blocks
/// (`isRaw`), which keep source the model has no structure for, are left alone.
///
/// ```java
/// Button underlineButton = new Button("U");
/// DocumentModel model = new DocumentModel();
/// MarkupProfile md = MarkupProfile.forFormat(Document.Format.MARKDOWN);
/// underlineButton.setVisible(md.allows(MarkupProfile.Feature.UNDERLINE));
/// for (MarkupIssue issue : md.check(model.getDocument())) {
///     Log.p(issue.getMessage());
/// }
/// model.setBlockFilter(md);
/// ```
public final class MarkupProfile implements BlockFilter {
    /// The things a document can hold that a markup format may not.
    public enum Feature {
        /// Bold characters.
        BOLD("Bold"),
        /// Italic characters.
        ITALIC("Italic"),
        /// Underlined characters other than links.
        UNDERLINE("Underline"),
        /// Struck-through characters.
        STRIKETHROUGH("Strikethrough"),
        /// Characters in the monospace font, inline code.
        CODE("Inline code"),
        /// Superscript characters.
        SUPERSCRIPT("Superscript"),
        /// Subscript characters.
        SUBSCRIPT("Subscript"),
        /// A text color, or a highlight color other than the format's own.
        COLOR("Text color"),
        /// Highlighted (background colored) characters.
        HIGHLIGHT("Highlight"),
        /// A font family other than the default and monospace.
        FONT_FAMILY("Font family"),
        /// A font size other than the paragraph's own.
        FONT_SIZE("Font size"),
        /// Hyperlinks and cross references.
        LINKS("Links"),
        /// Tracked insertions and deletions.
        TRACKED_CHANGES("Tracked changes"),
        /// Named paragraph styles other than the ones listed here.
        STYLES("Paragraph styles"),
        /// Heading levels.
        HEADINGS("Headings"),
        /// Block quotes.
        QUOTES("Block quotes"),
        /// Code blocks (paragraphs in the `Code` style).
        CODE_BLOCKS("Code blocks"),
        /// Admonition paragraphs: `Note`, `Tip`, `Important`, `Warning` and `Caution`.
        ADMONITIONS("Admonitions"),
        /// Paragraph alignment.
        ALIGNMENT("Alignment"),
        /// Left, first line and right indents.
        INDENT("Indentation"),
        /// Space before and after paragraphs and line spacing.
        LINE_SPACING("Paragraph spacing"),
        /// Bulleted and numbered lists, their levels and start numbers.
        LISTS("Lists"),
        /// Tables, and cells holding more than one paragraph.
        TABLES("Tables"),
        /// The number of header rows of a table.
        TABLE_HEADERS("Table header rows"),
        /// Merged table cells.
        MERGED_CELLS("Merged cells"),
        /// Table column widths.
        COLUMN_WIDTHS("Column widths"),
        /// Pictures, as blocks or in the text.
        IMAGES("Images"),
        /// A picture's size.
        IMAGE_SIZE("Image size"),
        /// Pictures that float with text wrapping.
        FLOATING_IMAGES("Floating images"),
        /// Comments.
        COMMENTS("Comments"),
        /// Footnotes and endnotes.
        FOOTNOTES("Footnotes"),
        /// Fields (page numbers, formulas); their current text is kept.
        FIELDS("Fields"),
        /// Embedded components.
        EMBEDS("Embedded components"),
        /// Page breaks, keep with next, tab stops, sections, headers and footers.
        PAGE_FEATURES("Page features"),
        /// The text itself. Always allowed; an issue names a paragraph whose characters the
        /// format cannot reproduce exactly, such as leading spaces.
        TEXT("Text");

        private final String label;

        Feature(String label) {
            this.label = label;
        }

        /// A name for the feature in a sentence, such as "Underline".
        ///
        /// #### Returns
        ///
        /// the name
        public String label() {
            return label;
        }
    }

    private static final Feature[] INLINE = {Feature.BOLD, Feature.ITALIC, Feature.UNDERLINE,
        Feature.STRIKETHROUGH, Feature.CODE, Feature.SUPERSCRIPT, Feature.SUBSCRIPT, Feature.COLOR,
        Feature.HIGHLIGHT, Feature.FONT_FAMILY, Feature.FONT_SIZE, Feature.LINKS};

    private final Document.Format format;
    private final boolean[] allowed = new boolean[Feature.values().length];
    private final String name;

    private MarkupProfile(Document.Format format, String name, Feature[] allow) {
        this.format = format;
        this.name = name;
        for (Feature f : allow) {
            allowed[f.ordinal()] = true;
        }
    }

    /// The profile of a markup format.
    ///
    /// #### Parameters
    ///
    /// - `format`: `MARKDOWN`, `ASCIIDOC` or `TEX`
    ///
    /// #### Returns
    ///
    /// the profile
    ///
    /// #### Throws
    ///
    /// - `IllegalArgumentException`: for a format that is not a markup format
    public static MarkupProfile forFormat(Document.Format format) {
        if (format == Document.Format.MARKDOWN) {
            return new MarkupProfile(format, "Markdown", new Feature[] {Feature.BOLD,
                Feature.ITALIC, Feature.STRIKETHROUGH, Feature.CODE, Feature.LINKS,
                Feature.HEADINGS, Feature.QUOTES, Feature.CODE_BLOCKS, Feature.LISTS,
                Feature.TABLES, Feature.IMAGES, Feature.TEXT});
        }
        if (format == Document.Format.ASCIIDOC) {
            return new MarkupProfile(format, "AsciiDoc", new Feature[] {Feature.BOLD,
                Feature.ITALIC, Feature.UNDERLINE, Feature.STRIKETHROUGH, Feature.CODE,
                Feature.SUPERSCRIPT, Feature.SUBSCRIPT, Feature.HIGHLIGHT, Feature.LINKS,
                Feature.HEADINGS, Feature.QUOTES, Feature.CODE_BLOCKS, Feature.ADMONITIONS,
                Feature.LISTS, Feature.TABLES, Feature.TABLE_HEADERS, Feature.IMAGES,
                Feature.IMAGE_SIZE, Feature.TEXT});
        }
        if (format == Document.Format.TEX) {
            return new MarkupProfile(format, "LaTeX", new Feature[] {Feature.BOLD,
                Feature.ITALIC, Feature.UNDERLINE, Feature.CODE, Feature.SUPERSCRIPT,
                Feature.SUBSCRIPT, Feature.LINKS, Feature.HEADINGS, Feature.QUOTES,
                Feature.CODE_BLOCKS, Feature.LISTS, Feature.TABLES, Feature.TABLE_HEADERS,
                Feature.MERGED_CELLS, Feature.IMAGES, Feature.IMAGE_SIZE, Feature.FOOTNOTES,
                Feature.FIELDS, Feature.TEXT});
        }
        throw new IllegalArgumentException(format + " is not a markup format");
    }

    /// The format this profile describes.
    ///
    /// #### Returns
    ///
    /// the format
    public Document.Format getFormat() {
        return format;
    }

    /// Whether the format keeps a feature.
    ///
    /// #### Parameters
    ///
    /// - `feature`: the feature
    ///
    /// #### Returns
    ///
    /// true when writing and reading the format keeps it
    public boolean allows(Feature feature) {
        return allowed[feature.ordinal()];
    }

    /// The paragraph style of this format's raw markup blocks.
    ///
    /// #### Returns
    ///
    /// `RawAsciiDoc` or `RawMarkdown`
    public String rawStyle() {
        if (format == Document.Format.TEX) {
            return TexFormat.RAW;
        }
        return format == Document.Format.ASCIIDOC ? AsciiDocFormat.RAW : MarkdownFormat.RAW;
    }

    /// Whether a block is raw markup: source of some format kept verbatim because the model has
    /// no structure for it. Such a paragraph's text is the source; its format writes it back as
    /// it is, every other format as monospace text. An editor would show it greyed out.
    ///
    /// #### Parameters
    ///
    /// - `b`: a block
    ///
    /// #### Returns
    ///
    /// true for a raw markup paragraph
    public static boolean isRaw(Block b) {
        if (!(b instanceof Paragraph)) {
            return false;
        }
        String s = ((Paragraph) b).style;
        return AsciiDocFormat.RAW.equals(s) || MarkdownFormat.RAW.equals(s) || TexFormat.RAW.equals(s);
    }

    /// Everything in a document this format would lose, block by block.
    ///
    /// #### Parameters
    ///
    /// - `d`: the document
    ///
    /// #### Returns
    ///
    /// the issues, in document order; empty when the document is written without loss
    public List<MarkupIssue> check(Document d) {
        List<MarkupIssue> out = new ArrayList<MarkupIssue>();
        for (Block b : d.blocks) {
            reconcile(b, out);
        }
        for (Comment c : d.comments) {
            boolean one = c.startId.equals(c.endId);
            out.add(issue(c.startId, one ? c.start : -1, one ? c.end : -1, Feature.COMMENTS));
        }
        if (has(d.header) || has(d.footer) || has(d.firstHeader) || has(d.firstFooter)) {
            out.add(issue(null, -1, -1, Feature.PAGE_FEATURES));
        }
        return out;
    }

    /// What this format would lose of one block.
    ///
    /// #### Parameters
    ///
    /// - `b`: the block
    ///
    /// #### Returns
    ///
    /// the issues
    public List<MarkupIssue> check(Block b) {
        List<MarkupIssue> out = new ArrayList<MarkupIssue>();
        reconcile(b, out);
        return out;
    }

    /// A copy of a block holding only what the format keeps: every attribute `check` would
    /// report is set to what writing and reading the format produces. The id and the text are
    /// kept; lost inline objects are removed (a field leaves its current text), tracked
    /// deletions are dropped and insertions accepted. A block that cannot be made to fit (a
    /// section break, a table cell holding a nested table) is returned as it is.
    ///
    /// #### Parameters
    ///
    /// - `b`: the block
    ///
    /// #### Returns
    ///
    /// the block itself when nothing would be lost, otherwise the conformed copy
    public Block conform(Block b) {
        return reconcile(b, new ArrayList<MarkupIssue>());
    }

    /// `conform`, so the profile can be a `DocumentModel` block filter.
    ///
    /// #### Parameters
    ///
    /// - `b`: the block
    ///
    /// #### Returns
    ///
    /// the conformed block
    @Override
    public Block filter(Block b) {
        return conform(b);
    }

    /// Whether two attribute values differ; both come from the same parser, so exact.
    private static boolean ne(float a, float b) {
        return Float.floatToIntBits(a) != Float.floatToIntBits(b);
    }

    private static boolean has(List<Block> l) {
        return l != null && !l.isEmpty();
    }

    // ---------------------------------------------------------------- the round trip

    private MarkupIssue issue(String id, int start, int end, Feature f) {
        String m = f == Feature.TEXT
                ? "Some characters of this paragraph cannot be written exactly in " + name
                : f.label() + (f.label().endsWith("s") ? " are" : " is") + " not supported in "
                + name;
        return new MarkupIssue(id, start, end, f, m);
    }

    private List<Block> roundTrip(Block b) {
        List<Block> one = new ArrayList<Block>();
        one.add(MarkupSource.strip(b));
        try {
            return Document.fromString(new Document(one, null, null, 1).toString(format), format)
                    .blocks;
        } catch (IOException e) {
            // fromString throws only for formats that are not text formats
            throw new IllegalStateException(e.toString()); //NOPMD PreserveStackTrace - unreachable for text formats; CLDC has no cause constructor
        }
    }

    private Block reconcile(Block b, List<MarkupIssue> out) {
        if (isRaw(b)) {
            return b;
        }
        if (b instanceof Paragraph) {
            return paragraph((Paragraph) b, out);
        }
        if (b instanceof Table || b instanceof Picture) {
            List<Block> rt = roundTrip(b);
            if (rt.size() == 1 && rt.get(0).getClass() == b.getClass()) {
                return b instanceof Table ? table((Table) b, (Table) rt.get(0), out)
                        : picture((Picture) b, (Picture) rt.get(0), out);
            }
            out.add(issue(b.id(), -1, -1, b instanceof Table ? Feature.TABLES : Feature.IMAGES));
            return b;
        }
        out.add(issue(b.id(), -1, -1, Feature.PAGE_FEATURES));
        return b;
    }

    private Block picture(Picture o, Picture r, List<MarkupIssue> out) {
        Picture p = o;
        if (!o.wrap.equals(r.wrap) || !o.align.equals(r.align) || ne(o.offsetY, r.offsetY)
                || ne(o.distance, r.distance) || o.hasOffsetX() != r.hasOffsetX()
                || o.hasOffsetX() && ne(o.offsetX, r.offsetX)) {
            out.add(issue(o.id, -1, -1, Feature.FLOATING_IMAGES));
            p = p.withWrap(r.wrap, r.align, r.offsetY, r.distance).withOffsetX(r.offsetX);
        }
        if (ne(o.width, r.width) || ne(o.height, r.height)) {
            out.add(issue(o.id, -1, -1, Feature.IMAGE_SIZE));
            p = p.withSize(r.width, r.height);
        }
        if (!o.description.equals(r.description) || o.isLinked() != r.isLinked()
                || o.isLinked() && !o.source.equals(r.source)) {
            out.add(issue(o.id, -1, -1, Feature.IMAGES));
        }
        return p;
    }

    private Block table(Table o, Table r, List<MarkupIssue> out) {
        if (o.rows() != r.rows() || o.columns() != r.columns()) {
            out.add(issue(o.id, -1, -1, Feature.TABLES));
            return o;
        }
        Table t = o;
        if (!o.merges.equals(r.merges)) {
            out.add(issue(o.id, -1, -1, Feature.MERGED_CELLS));
            t = t.withMerges(r.merges);
        }
        if (!o.columnWidths().equals(r.columnWidths())) {
            out.add(issue(o.id, -1, -1, Feature.COLUMN_WIDTHS));
            t = t.withColumnWidths();
        }
        if (o.headerRows != r.headerRows) {
            out.add(issue(o.id, -1, -1, Feature.TABLE_HEADERS));
            t = t.withHeaderRows(r.headerRows);
        }
        for (int row = 0; row < o.rows(); row++) {
            for (int col = 0; col < o.columns(); col++) {
                if (o.covered(row, col)) {
                    continue;
                }
                List<Block> oc = o.cell(row, col);
                List<Block> rc = r.cell(row, col);
                if (oc.size() != rc.size()) {
                    if (!(oc.size() == 1 && rc.isEmpty() && oc.get(0) instanceof Paragraph
                            && ((Paragraph) oc.get(0)).text.isEmpty())) {
                        out.add(issue(oc.isEmpty() ? o.id : oc.get(0).id(), -1, -1, Feature.TABLES));
                    }
                    continue;
                }
                List<Block> cell = new ArrayList<Block>(oc.size());
                boolean changed = false;
                for (int k = 0; k < oc.size(); k++) {
                    Block ob = oc.get(k);
                    Block rb = rc.get(k);
                    Block c = ob;
                    if (ob instanceof Paragraph && rb instanceof Paragraph && !isRaw(ob)) {
                        c = paragraph((Paragraph) ob, (Paragraph) rb, out);
                    } else if (ob.getClass() != rb.getClass()) {
                        out.add(issue(ob.id(), -1, -1, Feature.TABLES));
                    }
                    changed |= c != ob; //NOPMD CompareObjectsWithEquals - identity says whether conform made a copy
                    cell.add(c);
                }
                if (changed) {
                    t = t.withCell(row, col, cell);
                }
            }
        }
        return t;
    }

    private static Feature styleFeature(Paragraph p) {
        if (p.headingLevel() > 0) {
            return Feature.HEADINGS;
        }
        if ("Quote".equals(p.style)) {
            return Feature.QUOTES;
        }
        if ("Code".equals(p.style)) {
            return Feature.CODE_BLOCKS;
        }
        for (String a : AsciiDocFormat.ADMONITION_STYLES) {
            if (a.equals(p.style)) {
                return Feature.ADMONITIONS;
            }
        }
        return null;
    }

    private Block paragraph(Paragraph o, List<MarkupIssue> out) {
        // objects and tracked changes first: what is lost of them changes the text, so the
        // styles are compared on the paragraph without them
        Paragraph p = objects(o, out);
        boolean empty = p.text.isEmpty();
        Paragraph probe = empty ? p.withText(RichText.of("x", p.text.styleAt(0))) : p;
        List<Block> rt = roundTrip(probe);
        if (rt.size() != 1 || !(rt.get(0) instanceof Paragraph)) {
            Feature f = styleFeature(o);
            out.add(issue(o.id, -1, -1, f == null ? Feature.TEXT : f));
            return p;
        }
        Paragraph r = (Paragraph) rt.get(0);
        if (empty) {
            r = r.withText(RichText.EMPTY);
            p = probe.withText(p.text);
        }
        return paragraph(p, r, out);
    }

    /// Removes the inline objects and tracked changes the round trip loses.
    private Paragraph objects(Paragraph o, List<MarkupIssue> out) {
        RichText t = o.text;
        boolean revisions = false;
        boolean objects = false;
        for (int i = 0; i < t.runCount(); i++) {
            revisions |= t.runStyle(i).revision != null;
            objects |= t.runObject(i) != null;
        }
        if (!revisions && !objects) {
            return o;
        }
        List<Block> rt = roundTrip(o);
        RichText r = rt.size() == 1 && rt.get(0) instanceof Paragraph ? ((Paragraph) rt.get(0)).text
                : RichText.EMPTY;
        boolean keepRevisions = false;
        int[] kept = new int[4];
        for (int i = 0; i < r.runCount(); i++) {
            keepRevisions |= r.runStyle(i).revision != null;
            int k = objectKind(r.runObject(i));
            if (k >= 0) {
                kept[k]++;
            }
        }
        int[] have = new int[4];
        for (int i = 0; i < t.runCount(); i++) {
            int k = objectKind(t.runObject(i));
            if (k >= 0) {
                have[k]++;
            }
        }
        Feature[] kinds = {Feature.FOOTNOTES, Feature.FIELDS, Feature.IMAGES, Feature.EMBEDS};
        RichText.Builder b = new RichText.Builder();
        int at = 0;
        boolean changed = false;
        for (int i = 0; i < t.runCount(); i++) {
            TextStyle s = t.runStyle(i);
            Inline obj = t.runObject(i);
            String text = t.runText(i);
            int len = obj != null ? 1 : text.length();
            if (s.revision != null && !keepRevisions) {
                out.add(issue(o.id, at, at + len, Feature.TRACKED_CHANGES));
                changed = true;
                if (s.revision.isDeletion()) {
                    at += len;
                    continue;
                }
                s = s.withRevision(null);
            }
            int k = objectKind(obj);
            if (k >= 0 && have[k] > kept[k]) {
                out.add(issue(o.id, at, at + 1, kinds[k]));
                changed = true;
                if (obj instanceof Field) {
                    b.append(((Field) obj).result, s);
                }
            } else if (obj != null) {
                b.append(obj, s);
            } else {
                b.append(text, s);
            }
            at += len;
        }
        return changed ? o.withText(b.build()) : o;
    }

    private static int objectKind(Inline obj) {
        if (obj instanceof Note) {
            return 0;
        }
        if (obj instanceof Field) {
            return 1;
        }
        if (obj instanceof Picture) {
            return 2;
        }
        return obj instanceof EmbeddedComponent ? 3 : -1;
    }

    private Paragraph paragraph(Paragraph o, Paragraph r, List<MarkupIssue> out) {
        Paragraph p = o;
        if (!o.style.equals(r.style)) {
            Feature f = styleFeature(o);
            if (f == null) {
                f = styleFeature(r);
            }
            out.add(issue(o.id, -1, -1, f == null ? Feature.STYLES : f));
            p = p.withStyle(r.style);
        }
        if (!o.align.equals(r.align)) {
            out.add(issue(o.id, -1, -1, Feature.ALIGNMENT));
            p = p.withAlign(r.align);
        }
        if (ne(o.indent, r.indent) || ne(o.firstLine, r.firstLine) || ne(o.rightIndent, r.rightIndent)) {
            out.add(issue(o.id, -1, -1, Feature.INDENT));
            p = p.withIndents(r.indent, r.firstLine, r.rightIndent);
        }
        if (ne(o.before, r.before) || ne(o.after, r.after) || ne(o.lineSpacing, r.lineSpacing)) {
            out.add(issue(o.id, -1, -1, Feature.LINE_SPACING));
            p = p.withSpacing(r.before, r.after, r.lineSpacing);
        }
        // a start number of 0 means "continue counting", which a written number also means
        if (!o.list.equals(r.list) || o.listLevel != r.listLevel
                || o.listStart > 0 && o.listStart != r.listStart) {
            out.add(issue(o.id, -1, -1, Feature.LISTS));
            p = p.withList(r.list, r.listLevel).withListStart(o.listStart > 0 ? r.listStart : 0);
        }
        if (o.pageBreak != r.pageBreak || o.keepNext != r.keepNext || !o.tabs.equals(r.tabs)) {
            out.add(issue(o.id, -1, -1, Feature.PAGE_FEATURES));
            p = p.withPageBreak(r.pageBreak).withKeepNext(r.keepNext).withTabs(r.tabs);
        }
        if (!o.listFormat.equals(r.listFormat)) {
            out.add(issue(o.id, -1, -1, Feature.LISTS));
            p = p.withListFormat(r.listFormat);
        }
        if (o.direction() != r.direction()) {
            out.add(issue(o.id, -1, -1, Feature.ALIGNMENT));
            p = p.withDirection(r.direction());
        }
        if (o.keepLines != r.keepLines || o.widowControl != r.widowControl || o.outlineLevel != r.outlineLevel
                || o.shading != r.shading || o.borders != r.borders
                || o.borders != 0 && (o.borderColor != r.borderColor || ne(o.borderWidth, r.borderWidth))) {
            out.add(issue(o.id, -1, -1, Feature.PAGE_FEATURES));
            p = p.withKeepLines(r.keepLines).withWidowControl(r.widowControl).withOutlineLevel(r.outlineLevel)
                    .withShading(r.shading).withBorders(r.borders, r.borderColor, r.borderWidth);
        }
        RichText t = inline(o, r, out);
        if (t != o.text) { //NOPMD CompareObjectsWithEquals - identity says whether conform made a copy
            p = p.withText(t);
        }
        return p;
    }

    private static boolean visible(char c) {
        return !(c == ' ' || c == '\t' || c == '\n' || c == '\r' || c == 0xa0);
    }

    /// Compares the characters' styles, aligning the two texts on their visible characters.
    private RichText inline(Paragraph op, Paragraph rp, List<MarkupIssue> out) {
        RichText o = op.text;
        RichText r = rp.text;
        String a = o.displayText();
        String b = r.displayText();
        List<Integer> ai = new ArrayList<Integer>();
        List<Integer> bi = new ArrayList<Integer>();
        for (int i = 0; i < a.length(); i++) {
            if (visible(a.charAt(i))) {
                ai.add(Integer.valueOf(i));
            }
        }
        for (int i = 0; i < b.length(); i++) {
            if (visible(b.charAt(i))) {
                bi.add(Integer.valueOf(i));
            }
        }
        boolean same = ai.size() == bi.size();
        for (int k = 0; same && k < ai.size(); k++) {
            same = a.charAt(ai.get(k).intValue()) == b.charAt(bi.get(k).intValue());
        }
        if (!same) {
            out.add(issue(op.id, 0, a.length(), Feature.TEXT));
            return o;
        }
        boolean heading = op.headingLevel() > 0;
        boolean code = "Code".equals(op.style);
        RichText result = o;
        for (Feature f : INLINE) {
            int start = -1;
            int end = -1;
            for (int k = 0; k <= ai.size(); k++) {
                boolean diff = false;
                int at = -1;
                if (k < ai.size()) {
                    at = ai.get(k).intValue();
                    TextStyle so = o.styleAt(at);
                    TextStyle sr = r.styleAt(bi.get(k).intValue());
                    diff = !equal(so, sr, f, heading, code);
                    if (diff) {
                        result = result.restyle(at, at + 1, new Copy(sr, f));
                    }
                }
                if (diff) {
                    if (start < 0) {
                        start = at;
                    }
                    end = at + 1;
                } else if (start >= 0) {
                    out.add(issue(op.id, start, end, f));
                    start = -1;
                }
            }
        }
        return result;
    }

    private static boolean mono(TextStyle s) {
        return "Monospace".equals(s.font);
    }

    private static boolean equal(TextStyle a, TextStyle b, Feature f, boolean heading,
            boolean code) {
        boolean link = a.link.length() > 0 || b.link.length() > 0;
        switch (f) {
            case BOLD:
                return heading || a.bold == b.bold;
            case ITALIC:
                return a.italic == b.italic;
            case UNDERLINE:
                return link || a.underline == b.underline;
            case STRIKETHROUGH:
                return a.strike == b.strike;
            case CODE:
                return code || mono(a) == mono(b);
            case SUPERSCRIPT:
                return TextStyle.SUPERSCRIPT.equals(a.script) == TextStyle.SUPERSCRIPT.equals(b.script);
            case SUBSCRIPT:
                return TextStyle.SUBSCRIPT.equals(a.script) == TextStyle.SUBSCRIPT.equals(b.script);
            case COLOR:
                return link || a.color == b.color && (a.background == TextStyle.NO_BACKGROUND
                        || b.background == TextStyle.NO_BACKGROUND || a.background == b.background);
            case HIGHLIGHT:
                return (a.background == TextStyle.NO_BACKGROUND)
                        == (b.background == TextStyle.NO_BACKGROUND);
            case FONT_FAMILY:
                return code || mono(a) || mono(b) || a.font.equals(b.font);
            case FONT_SIZE:
                return heading || !ne(a.size, b.size);
            default:
                return a.link.equals(b.link);
        }
    }

    private static final class Copy implements RichText.StyleMapper {
        private final TextStyle src;
        private final Feature feature;

        Copy(TextStyle src, Feature feature) {
            this.src = src;
            this.feature = feature;
        }

        @Override
        public TextStyle map(TextStyle s) {
            return copy(s, src, feature);
        }
    }

    static TextStyle copy(TextStyle s, TextStyle src, Feature f) {
        switch (f) {
            case BOLD:
                return s.withBold(src.bold);
            case ITALIC:
                return s.withItalic(src.italic);
            case UNDERLINE:
                return s.withUnderline(src.underline);
            case STRIKETHROUGH:
                return s.withStrike(src.strike);
            case CODE:
            case FONT_FAMILY:
                return s.withFont(src.font);
            case SUPERSCRIPT:
            case SUBSCRIPT:
                return s.withScript(src.script);
            case COLOR:
                return s.withColor(src.color).withBackground(s.background == TextStyle.NO_BACKGROUND
                        ? s.background : src.background == TextStyle.NO_BACKGROUND ? s.background
                        : src.background);
            case HIGHLIGHT:
                return s.withBackground(src.background);
            case FONT_SIZE:
                return s.withSize(src.size);
            default:
                return s.withLink(src.link).withUnderline(src.underline).withColor(src.color);
        }
    }
}
