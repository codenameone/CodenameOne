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

import com.codename1.impl.office.PackageCrypto;
import com.codename1.util.StringUtil;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/// An immutable word-processing document: a list of `Block`s (paragraphs, tables and pictures),
/// the page they are laid out on and a title.
///
/// A document never changes. Editing produces a new one, which shares every unchanged block
/// with the old, so keeping old versions for undo costs little. `DocumentModel` holds the
/// current version, notifies listeners when it is replaced and keeps the undo history; it is to
/// a document what a `com.codename1.ui.table.TableModel` is to its rows.
///
/// Reading and writing:
///
/// ```java
/// try {
///     Document d = Document.read(new ByteArrayInputStream("# Notes\n\nSome *text*.".getBytes()),
///             Document.Format.MARKDOWN);
///     ByteArrayOutputStream out = new ByteArrayOutputStream();
///     d.write(out, Document.Format.DOCX);
///     Log.p("DOCX bytes: " + out.size());
/// } catch (IOException e) {
///     Log.e(e);
/// }
/// ```
public final class Document {
    /// The file formats `read` and `write` understand.
    public enum Format {
        /// Codename One's own `.cn1doc`: a ZIP holding `document.xml`. Keeps everything the
        /// model holds, page features included: sections, columns, headers and footers,
        /// floating pictures, tab stops, indents and table column widths. Files written by the
        /// Codename One word processor open too; whatever they hold beyond this model is
        /// skipped.
        NATIVE("cn1doc"),

        /// Plain UTF-8 text. Formatting and every page feature are lost; tables become tab
        /// separated lines.
        TEXT("txt"),

        /// HTML. Reading accepts common markup, tables (with `colspan`/`rowspan`) and
        /// `data:` URI images; writing produces a complete page. A web page has no pages:
        /// sections, columns, headers and footers are dropped and a floating picture is
        /// written in the flow of the text.
        HTML("html"),

        /// Markdown with GitHub tables. Like HTML it keeps no page features: sections,
        /// columns, headers, footers, text wrap, tab stops and column widths are dropped.
        MARKDOWN("md"),

        /// AsciiDoc. Sections, paragraphs, admonition paragraphs, lists, listings, simple tables,
        /// images, links, cross references and inline formatting become blocks; anything else --
        /// attribute entries, includes, conditionals, comments, block attributes and titles,
        /// delimited blocks other than listings -- is kept verbatim as a raw block (see
        /// `MarkupProfile.isRaw`). A block read from AsciiDoc that was not edited is written back
        /// exactly as it was read, so saving a file changes only what was edited. Page features
        /// are not kept, as in Markdown.
        ASCIIDOC("adoc"),

        /// Office Open XML, the format of Word 2007 and later. Reads and writes styles,
        /// lists, tables with merged cells and column widths, pictures inline and floating
        /// with text wrap, fields, notes, comments, tracked changes, sections with columns,
        /// headers and footers, tab stops and indents; text boxes and charts are skipped.
        DOCX("docx"),

        /// OpenDocument text, the format of LibreOffice Writer. Reads and writes styles,
        /// lists, tables with spans and column widths, pictures inline and floating with text
        /// wrap, notes, annotations, tracked changes, sections with columns (as master pages
        /// and text sections), headers and footers, tab stops and indents.
        ODT("odt"),

        /// Rich Text Format. Reads and writes character formatting, styles, lists, indents,
        /// tab stops, tables
        /// with merged cells, links, fields, notes, PNG and JPEG pictures, annotations and
        /// tracked changes; nested tables are written as tab separated lines. Page features
        /// are not written: sections, columns, headers and footers are dropped and floating
        /// pictures are written inline.
        RTF("rtf"),

        /// The binary format of Word 97 to 2003. Read only: styles, lists, tables with merged
        /// cells, pictures, fields, notes, comments and tracked changes are read; writing
        /// throws, since files should be saved as DOCX.
        DOC("doc"),

        /// PDF, laid out into pages as `DocumentView` shows them. Write only: reading throws.
        PDF("pdf"),

        /// LaTeX. Sectioning, paragraphs, emphasis, lists, quotations, verbatim blocks, inline
        /// and display math, tables, figures, footnotes, labels, references and citations become
        /// blocks; the preamble and anything else is kept verbatim as a raw block or run (see
        /// `MarkupProfile.isRaw`). Citations resolve against a BibTeX database passed to
        /// `fromTex(String, String, List)`. A block read from LaTeX that was not edited is
        /// written back exactly as it was read. Page features are not kept, as in Markdown.
        TEX("tex"),

        /// Apple Pages, the zipped package Pages has saved since 2013. Read only: the body's
        /// paragraphs with their character formatting, alignment, spacing and bulleted lists
        /// are read; text boxes, tables, pictures, headers and footers are not, and writing
        /// throws.
        PAGES("pages");

        private final String extension;

        Format(String extension) {
            this.extension = extension;
        }

        /// The usual file extension, without the dot.
        ///
        /// #### Returns
        ///
        /// the extension
        public String extension() {
            return extension;
        }

        /// The format a file name's extension names.
        ///
        /// #### Parameters
        ///
        /// - `fileName`: a file name or path
        ///
        /// #### Returns
        ///
        /// the format, or null when the extension is not one of these
        public static Format forFileName(String fileName) {
            int dot = fileName == null ? -1 : fileName.lastIndexOf('.');
            if (dot < 0) {
                return null;
            }
            String ext = fileName.substring(dot + 1);
            if ("htm".equalsIgnoreCase(ext)) {
                return HTML;
            }
            if ("docm".equalsIgnoreCase(ext) || "dotx".equalsIgnoreCase(ext) || "dotm".equalsIgnoreCase(ext)) {
                return DOCX;
            }
            if ("ott".equalsIgnoreCase(ext) || "odm".equalsIgnoreCase(ext) || "otm".equalsIgnoreCase(ext)) {
                return ODT;
            }
            if ("markdown".equalsIgnoreCase(ext)) {
                return MARKDOWN;
            }
            if ("asciidoc".equalsIgnoreCase(ext) || "asc".equalsIgnoreCase(ext)) {
                return ASCIIDOC;
            }
            if ("latex".equalsIgnoreCase(ext) || "ltx".equalsIgnoreCase(ext)) {
                return TEX;
            }
            Format[] all = values();
            for (Format f : all) {
                if (f.extension.equalsIgnoreCase(ext)) {
                    return f;
                }
            }
            return null;
        }
    }

    /// The body, in order.
    public final List<Block> blocks;

    /// The page geometry.
    public final PageSpec page;

    /// The title, which `HTML` writes as the page title.
    public final String title;

    /// The next free numeric id; see `newId`.
    public final long nextId;

    /// The review comments, in document order.
    public final List<Comment> comments;

    /// Whether edits made through an editor are recorded as revisions.
    public final boolean trackChanges;

    /// The blocks at the top of every page; empty for none.
    public final List<Block> header;

    /// The blocks at the bottom of every page; empty for none.
    public final List<Block> footer;

    /// The header of the first page, or null when the first page uses `header`.
    public final List<Block> firstHeader;

    /// The footer of the first page, or null when the first page uses `footer`.
    public final List<Block> firstFooter;

    /// The header of even pages, or null when odd and even pages share `header`.
    public final List<Block> evenHeader;

    /// The footer of even pages, or null when odd and even pages share `footer`.
    public final List<Block> evenFooter;

    /// The text drawn large, light and diagonal behind the body of every page; empty for none.
    public final String watermark;

    /// No editing restriction.
    public static final String NO_PROTECTION = "none";

    /// Editing restriction: the document is read only.
    public static final String READ_ONLY = "readOnly";

    /// Editing restriction: only comments may be added.
    public static final String COMMENTS_ONLY = "comments";

    /// Editing restriction: every edit is tracked.
    public static final String TRACKED_ONLY = "trackedChanges";

    /// The bibliography sources citations refer to by tag.
    public final List<Source> sources;

    /// The editing restriction: `NO_PROTECTION`, `READ_ONLY`, `COMMENTS_ONLY` or `TRACKED_ONLY`.
    /// Word writes it as `w:documentProtection`; an editor honours it.
    public final String protection;

    /// The named style definitions paragraphs refer to by name.
    public final List<StyleDef> styles;

    /// The document theme text and shapes refer to; `DocTheme.OFFICE` when it names none.
    public final DocTheme theme;

    /// A document with one empty paragraph, on A4.
    public Document() {
        this(single(new Paragraph("p1", RichText.EMPTY)), PageSpec.A4, "Untitled", 2);
    }

    /// Creates a document.
    ///
    /// #### Parameters
    ///
    /// - `blocks`: the body; copied. An empty body gets one empty paragraph, because an editor
    /// always needs somewhere to put the caret.
    ///
    /// - `page`: the page geometry, or null for A4
    ///
    /// - `title`: the title, or null
    ///
    /// - `nextId`: the next free numeric id; it is raised past any `p`/`t`/`i` + digits id in
    /// the body so `newId` never collides
    public Document(List<Block> blocks, PageSpec page, String title, long nextId) {
        this(blocks, page, title, nextId, null, false);
    }

    /// Creates a document with review comments.
    ///
    /// #### Parameters
    ///
    /// - `blocks`: the body; copied. An empty body gets one empty paragraph.
    ///
    /// - `page`: the page geometry, or null for A4
    ///
    /// - `title`: the title, or null
    ///
    /// - `nextId`: the next free numeric id
    ///
    /// - `comments`: the review comments, or null for none; copied
    ///
    /// - `trackChanges`: whether edits are recorded as revisions
    public Document(List<Block> blocks, PageSpec page, String title, long nextId,
            List<Comment> comments, boolean trackChanges) {
        this(blocks, page, title, nextId, comments, trackChanges, null, null, null, null, null, null, null, null, null, null, null);
    }

    // The numbering part of the file this document was read from, so lists it defined keep
    // their definitions (levels, fonts, tabs, ids) through a save. Carried by every copy.
    String sourceNumbering;

    // Block-level content controls of the source file that the model unwraps (a table of
    // contents, a cover page, a page-number gallery entry), each as {first block id, last block
    // id, the markup up to and including the content's start tag, the markup that closes it}, the
    // innermost first. A writer puts the wrapper back around those blocks while both ends are
    // still there, in order. Carried by every copy.
    List<String[]> sourceSdt;

    // true for a document read from an OpenDocument master document (.odm), which an
    // OpenDocument save writes as one again. Carried by every copy.
    boolean odtMaster;

    // The placeholder paragraphs standing for the source's w:altChunk elements (content another
    // file imported, kept as its own part), by paragraph id, each with the text it was read
    // with. The chunk itself rides in #sourceSdt as an empty wrapper of its placeholder; a writer
    // writes the chunk in the placeholder's place while the text is unchanged, the paragraph
    // after the chunk once it is edited, and neither once it is deleted. Carried by every copy.
    java.util.Map<String, String> sourceAltChunks;

    // The styles of the file this document was read from, by style name, each as {id, its
    // customStyle attribute or null, its basedOn/next/link/qFormat markup, the whole
    // element as written or null}, so a save writes
    // each custom style under the id and links the source gave it. Carried by every copy.
    java.util.Map<String, String[]> sourceStyleIds;

    // The style definitions as the file this document was read from gave them, by name: a
    // source style whose definition is unchanged is not written at all, so the save keeps the
    // source's own definition whole. Carried by every copy.
    java.util.Map<String, StyleDef> sourceStyleDefs;

    // The id each bookmark had in the file this document was read from, by name, so a save
    // keeps the ids fields and other parts may refer to. Carried by every copy.
    java.util.Map<String, Integer> sourceBookmarkIds;

    // The docDefaults element of the source's styles part as written. The model flattens
    // those defaults into the runs it reads and holds no edit of them, so a save repeats it in
    // place of the writer's own. Carried by every copy.
    String sourceDocDefaults;
    // the language the reader derived (the Normal style's before the docDefaults'), so a
    // writer can tell an edited language from the one the source's defaults already state
    String sourceLanguage;

    // The document's default language as a BCP 47 tag, or null: the language a run, and its
    // paragraph's style, leave unstated. Readers set it from the format's own default (the
    // ODT default style, DOCX docDefaults, front matter); hyphenation follows it. Carried by
    // every copy.
    String language;

    // The language each named paragraph style states, by style name, or null for none.
    // Carried by every copy.
    java.util.Map<String, String> styleLanguages;

    // The paragraphs of each comment of the source as written, by comment id, with the text
    // the model read them as: {text, markup}. A writer repeats them while the comment's text is
    // that text. Carried by every copy.
    java.util.Map<String, String[]> sourceCommentBodies;

    // The blocks each comment of the source was read as, by comment id, for a comment whose
    // markup could not be kept as it was (it held a table or a drawing): a writer writes them
    // with their carried properties while the comment's text is the text they read as.
    // Carried by every copy.
    java.util.Map<String, List<Block>> sourceCommentBlocks;

    // For a comment in sourceCommentBlocks, the run holding its w:annotationRef as the source
    // wrote it (with its character style), by comment id. Carried by every copy.
    java.util.Map<String, String> sourceCommentRefRuns;

    // The character style a Word source gives the runs of its comment references, so the
    // references a save writes keep it. Carried by every copy.
    String sourceCommentStyle;

    // The run properties of each comment reference run as the source wrote them, by comment
    // id, so a save repeats each reference's formatting. Carried by every copy.
    java.util.Map<String, String> sourceCommentRefProps;

    // Each header and footer part of the source as written (its relationship ids marked kept),
    // with the blocks the model read it as: {Block[], markup}. A writer repeats a part while
    // its blocks are those very blocks. Carried by every copy.
    List<Object[]> sourceFurniture;

    // the Word parts the first section names for pages it does not show; see
    // HeaderFooters.hiddenDocx. Carried by every copy.
    String[] hiddenDocx;

    // whether the Word settings turned odd and even pages on. The model says so itself when
    // some section has an even header or footer; the writer repeats the setting from this
    // only while every header and footer is blank, where it changes nothing. Carried by
    // every copy.
    boolean sourceEvenAndOdd;
    /// Whether the source switched separate even-page headers off in so many words
    /// (`w:evenAndOddHeaders w:val="0"`), which a save repeats while they stay off.
    boolean sourceEvenAndOddOff;

    // the name of the OpenDocument master page the first paragraph starts, when it is not the
    // standard one: the document's own page and furniture are that page's, so the writer names
    // it again and the standard page is carried as the source had it. Carried by every copy.
    String odtFirstMaster;

    // the OpenDocument office:forms of the source, as read: the form model its kept controls
    // name by id. Carried by every copy; an unused form shows nothing.
    OdfFrames.Kept odtForms;

    // the OpenDocument text:user-field-decls of the source, as read: the declared names and
    // values its user fields show. Document level, so carried by every copy; a declaration
    // no field reads any more shows nothing.
    String odtUserFieldDecls;

    // the automatic list styles of the OpenDocument source no paragraph used, as markup each
    // renamed with OdfFrames.RENAMED; they format nothing, and are written back so a file
    // passed through keeps every list style it defined. Document level, so carried by every copy.
    String odtUnusedListStyles;

    // tracked deletions of the OpenDocument source that removed a list, keyed by the deleted
    // text: the deleted paragraphs and lists as kept markup. A writer puts one back for a
    // deletion whose text is still exactly that text, so the list structure survives; any
    // other deletion is written from the model's text.
    java.util.Map<String, OdfFrames.Kept> odtDeletionMarkup;

    // names of OpenDocument bookmarks the source wrote as a point (text:bookmark) rather than
    // a start/end pair; the writer writes them as points again. Carried by every copy.
    java.util.Set<String> odtPointBookmarks;

    // names of OpenDocument reference marks, held as bookmarks; the writer writes them, and
    // the references to them, as reference marks again. Carried by every copy.
    java.util.Set<String> odtReferenceMarks;

    // OpenDocument comment bodies as read, by comment id: {the text read, OdfFrames.Kept}. The
    // writer writes the kept body while the comment's text is still that text. Carried by
    // every copy.
    java.util.Map<String, Object[]> odtCommentBodies;

    // names the source's text:reference-ref elements point at, so a reference to a mark the
    // file lacks is still written as a reference-ref. Carried by every copy.
    java.util.Set<String> odtReferenceTargets;

    // the prefix the source wrote its first-page header and footer under: "loext" for an ODF
    // 1.3 file from LibreOffice, null for ODF 1.4's style:header-first. Carried by every copy.
    String odtFirstFurniturePrefix;

    // The area fill element (graphic-properties) of the OpenDocument source's "Standard"
    // paragraph style as written, or null. The model holds no fill for that style and no edit
    // of it, so a save repeats it. Carried by every copy.
    String odtStandardFill;

    private Document keep(Document d) {
        d.odtFirstMaster = odtFirstMaster;
        d.odtForms = odtForms;
        d.odtUserFieldDecls = odtUserFieldDecls;
        d.odtUnusedListStyles = odtUnusedListStyles;
        d.odtDeletionMarkup = odtDeletionMarkup;
        d.odtPointBookmarks = odtPointBookmarks;
        d.odtReferenceMarks = odtReferenceMarks;
        d.odtCommentBodies = odtCommentBodies;
        d.odtReferenceTargets = odtReferenceTargets;
        d.odtFirstFurniturePrefix = odtFirstFurniturePrefix;
        d.odtStandardFill = odtStandardFill;
        d.sourceFurniture = sourceFurniture;
        d.hiddenDocx = hiddenDocx;
        d.sourceEvenAndOdd = sourceEvenAndOdd;
        d.sourceEvenAndOddOff = sourceEvenAndOddOff;
        d.sourceDocDefaults = sourceDocDefaults;
        d.sourceLanguage = sourceLanguage;
        d.language = language;
        d.styleLanguages = styleLanguages;
        d.sourceCommentBodies = sourceCommentBodies;
        d.sourceCommentBlocks = sourceCommentBlocks;
        d.sourceCommentRefRuns = sourceCommentRefRuns;
        d.sourceCommentStyle = sourceCommentStyle;
        d.sourceCommentRefProps = sourceCommentRefProps;
        d.sourceNumbering = sourceNumbering;
        d.sourceStyleIds = sourceStyleIds;
        d.sourceStyleDefs = sourceStyleDefs;
        d.sourceBookmarkIds = sourceBookmarkIds;
        d.sourceSdt = sourceSdt;
        d.odtMaster = odtMaster;
        d.sourceAltChunks = sourceAltChunks;
        return d;
    }

    private Document(List<Block> blocks, PageSpec page, String title, long nextId,
            List<Comment> comments, boolean trackChanges, List<Block> header, List<Block> footer,
            List<Block> firstHeader, List<Block> firstFooter, List<Source> sources, String protection,
            List<StyleDef> styles, List<Block> evenHeader, List<Block> evenFooter, String watermark,
            DocTheme theme) {
        List<Block> b = new ArrayList<Block>(blocks == null ? Collections.<Block>emptyList()
                : blocks);
        long next = Math.max(1, nextId);
        if (b.isEmpty()) {
            b.add(new Paragraph("p" + next, RichText.EMPTY));
            next++;
        }
        for (int i = 0; i < b.size(); i++) {
            if (b.get(i) == null) {
                throw new IllegalArgumentException("Null block at " + i);
            }
            next = Math.max(next, numericId(b.get(i).id()) + 1);
        }
        this.blocks = Collections.unmodifiableList(b);
        this.page = page == null ? PageSpec.A4 : page;
        this.title = title == null ? "" : title;
        List<Comment> c = new ArrayList<Comment>();
        if (comments != null) {
            for (Comment x : comments) {
                if (x != null) {
                    c.add(x);
                    next = Math.max(next, numericId(x.id) + 1);
                }
            }
        }
        this.comments = Collections.unmodifiableList(c);
        this.trackChanges = trackChanges;
        this.header = furniture(header, false);
        this.footer = furniture(footer, false);
        this.firstHeader = furniture(firstHeader, true);
        this.firstFooter = furniture(firstFooter, true);
        this.evenHeader = furniture(evenHeader, true);
        this.evenFooter = furniture(evenFooter, true);
        this.watermark = watermark == null ? "" : watermark;
        this.theme = theme == null ? DocTheme.OFFICE : theme;
        this.nextId = next;
        List<Source> src = new ArrayList<Source>();
        if (sources != null) {
            for (Source x : sources) {
                if (x != null) {
                    src.add(x);
                }
            }
        }
        this.sources = Collections.unmodifiableList(src);
        this.protection = protection == null ? NO_PROTECTION : protection;
        List<StyleDef> st = new ArrayList<StyleDef>();
        if (styles != null) {
            for (StyleDef x : styles) {
                if (x != null && !StyleDef.isBuiltIn(x.name)) {
                    st.add(x);
                }
            }
        }
        this.styles = Collections.unmodifiableList(st);
    }

    private static List<Block> furniture(List<Block> value, boolean nullable) {
        if (value == null) {
            return nullable ? null : Collections.<Block>emptyList();
        }
        List<Block> out = new ArrayList<Block>();
        for (Block b : value) {
            if (b != null && !(b instanceof SectionBreak)) {
                out.add(b);
            }
        }
        return Collections.unmodifiableList(out);
    }

    /// A copy whose even pages have their own header and footer.
    ///
    /// #### Parameters
    ///
    /// - `evenPageHeader`: the even pages' header, or null for the same as odd pages
    ///
    /// - `evenPageFooter`: the even pages' footer, or null for the same as odd pages
    ///
    /// #### Returns
    ///
    /// the copy
    public Document withEvenHeaders(List<Block> evenPageHeader, List<Block> evenPageFooter) {
        return keep(new Document(blocks, page, title, nextId, comments, trackChanges, header, footer,
                firstHeader, firstFooter, sources, protection, styles, evenPageHeader,
                evenPageFooter, watermark, theme));
    }

    /// A copy with a different watermark.
    ///
    /// #### Parameters
    ///
    /// - `value`: the watermark text, or null or empty for none
    ///
    /// #### Returns
    ///
    /// the copy
    public Document withWatermark(String value) {
        return keep(new Document(blocks, page, title, nextId, comments, trackChanges, header, footer,
                firstHeader, firstFooter, sources, protection, styles, evenHeader, evenFooter,
                value, theme));
    }

    /// The document's own headers and footers: those of every section up to the first break
    /// that carries its own.
    ///
    /// #### Returns
    ///
    /// the set
    public HeaderFooters headerFooters() {
        return new HeaderFooters(header, footer, firstHeader, firstFooter, evenHeader, evenFooter);
    }

    /// A copy with different document headers and footers.
    ///
    /// #### Parameters
    ///
    /// - `value`: the set, or null for none
    ///
    /// #### Returns
    ///
    /// the copy
    public Document withHeaderFooters(HeaderFooters value) {
        HeaderFooters v = value == null ? new HeaderFooters(null, null, null, null, null, null)
                : value;
        return keep(new Document(blocks, page, title, nextId, comments, trackChanges, v.header,
                v.footer, v.firstHeader, v.firstFooter, sources, protection, styles,
                v.evenHeader, v.evenFooter, watermark, theme));
    }

    /// The headers and footers in force for each section: element 0 for the blocks before the
    /// first break, element k for those after the k-th break. A linked section repeats the
    /// set before it.
    ///
    /// #### Returns
    ///
    /// one set per section
    public List<HeaderFooters> sectionHeaderFooters() {
        List<HeaderFooters> out = new ArrayList<HeaderFooters>();
        HeaderFooters cur = headerFooters();
        out.add(cur);
        for (Block b : blocks) {
            if (b instanceof SectionBreak) {
                SectionBreak br = (SectionBreak) b;
                if (br.headers != null) {
                    cur = br.headers;
                }
                out.add(cur);
            }
        }
        return out;
    }

    /// A copy with different page headers and footers. Their paragraphs may hold `PAGE` and
    /// `NUMPAGES` fields, which show the number of the page they are drawn on.
    ///
    /// #### Parameters
    ///
    /// - `pageHeader`: the blocks at the top of every page, or null for none
    ///
    /// - `pageFooter`: the blocks at the bottom of every page, or null for none
    ///
    /// - `firstPageHeader`: the first page's header, or null to use `pageHeader`; an empty list
    /// leaves the first page without one
    ///
    /// - `firstPageFooter`: the first page's footer, or null to use `pageFooter`
    ///
    /// #### Returns
    ///
    /// the copy
    public Document withHeaders(List<Block> pageHeader, List<Block> pageFooter,
            List<Block> firstPageHeader, List<Block> firstPageFooter) {
        return keep(new Document(blocks, page, title, nextId, comments, trackChanges, pageHeader,
                pageFooter, firstPageHeader, firstPageFooter, sources, protection, styles, evenHeader,
                evenFooter, watermark, theme));
    }

    /// A copy under another theme. Text refers to the theme and restyles by itself; every
    /// floating shape whose fill, outline or text colour is an entry of the old palette takes
    /// the same entry of the new one, and the new theme's effects are applied to every shape.
    ///
    /// #### Parameters
    ///
    /// - `value`: the theme, or null for `DocTheme.OFFICE`
    ///
    /// #### Returns
    ///
    /// the copy
    public Document withTheme(DocTheme value) {
        DocTheme t = value == null ? DocTheme.OFFICE : value;
        List<Block> nb = new ArrayList<Block>(blocks.size());
        boolean changed = false;
        for (Block b : blocks) {
            Block r = rethemed(b, theme, t);
            changed |= r != b; //NOPMD CompareObjectsWithEquals - same copy
            nb.add(r);
        }
        return keep(new Document(changed ? nb : blocks, page, title, nextId, comments, trackChanges,
                header, footer, firstHeader, firstFooter, sources, protection, styles,
                evenHeader, evenFooter, watermark, t));
    }

    /// A copy under another theme that leaves every shape as it is, for readers that resolved
    /// the shapes' colours against that theme already.
    Document withThemeKept(DocTheme value) {
        return keep(new Document(blocks, page, title, nextId, comments, trackChanges, header, footer,
                firstHeader, firstFooter, sources, protection, styles, evenHeader, evenFooter,
                watermark, value));
    }

    private static Block rethemed(Block b, DocTheme from, DocTheme to) {
        if (b instanceof Picture) {
            Picture p = (Picture) b;
            return p.shape == null ? p : p.withShape(retheme(p.shape, from, to));
        }
        if (!(b instanceof Paragraph)) {
            return b;
        }
        Paragraph p = (Paragraph) b;
        RichText text = p.text;
        int at = 0;
        for (int r = 0; r < p.text.runCount(); r++) {
            Inline o = p.text.runObject(r);
            if (o instanceof Picture && ((Picture) o).shape != null) {
                Picture pic = (Picture) o;
                text = text.withObject(at, pic.withShape(retheme(pic.shape, from, to)));
            }
            at += p.text.runText(r).length();
        }
        return text == p.text ? p : p.withText(text); //NOPMD CompareObjectsWithEquals - same copy
    }

    private static DrawingShape retheme(DrawingShape s, DocTheme from, DocTheme to) {
        DrawingShape out = s;
        if (s.fill >= 0) {
            out = out.withFill(remap(s.fill, from, to));
        }
        out = out.withLine(s.line < 0 ? -1 : remap(s.line, from, to), s.lineWidth);
        out = out.withTextLook(remap(s.textColor, from, to),
                s.textOutline < 0 ? -1 : remap(s.textOutline, from, to), s.textSize, s.bold);
        return to.effect(out);
    }

    private static int remap(int rgb, DocTheme from, DocTheme to) {
        int i = from.indexOfColor(rgb);
        if (i < 0 && rgb == 0x2f528f) {
            // a new shape's outline: the first accent darkened, as Word draws it
            return darker(to.color(DocTheme.ACCENT1));
        }
        int k = from.indexOfColor(darkerInverse(rgb, from));
        if (i < 0 && k >= 0) {
            return darker(to.color(k));
        }
        return i < 0 ? rgb : to.color(i);
    }

    private static int darkerInverse(int rgb, DocTheme from) {
        for (int i = 0; i < DocTheme.COLORS; i++) {
            if (darker(from.color(i)) == rgb) {
                return from.color(i);
            }
        }
        return -1;
    }

    private static int darker(int rgb) {
        int r = (rgb >> 16 & 0xff) * 7 / 10;
        int g = (rgb >> 8 & 0xff) * 7 / 10;
        int b = (rgb & 0xff) * 7 / 10;
        return r << 16 | g << 8 | b;
    }

    private static List<Block> single(Block b) {
        List<Block> l = new ArrayList<Block>();
        l.add(b);
        return l;
    }

    static long numericId(String id) {
        if (id.length() < 2 || id.length() > 18) {
            return 0;
        }
        char k = id.charAt(0);
        if (k != 'p' && k != 't' && k != 'i') {
            return 0;
        }
        long v = 0;
        for (int i = 1; i < id.length(); i++) {
            char c = id.charAt(i);
            if (c < '0' || c > '9') {
                return 0;
            }
            v = v * 10 + (c - '0');
        }
        return v;
    }

    /// A fresh id of the form `prefix` + number that no block of this document uses. Use the
    /// document `withNextId(nextId + 1)` returns afterwards, or `DocumentModel.newId`, which
    /// does both.
    ///
    /// #### Parameters
    ///
    /// - `prefix`: `p` for a paragraph, `t` for a table, `i` for a picture
    ///
    /// #### Returns
    ///
    /// the id
    public String newId(char prefix) {
        return String.valueOf(prefix) + nextId;
    }

    /// The number of blocks.
    ///
    /// #### Returns
    ///
    /// the block count
    public int size() {
        return blocks.size();
    }

    /// One block.
    ///
    /// #### Parameters
    ///
    /// - `index`: from zero
    ///
    /// #### Returns
    ///
    /// the block
    public Block get(int index) {
        return blocks.get(index);
    }

    /// The index of the top-level block with an id.
    ///
    /// #### Parameters
    ///
    /// - `id`: the id
    ///
    /// #### Returns
    ///
    /// the index, or -1
    public int indexOf(String id) {
        for (int i = 0; i < blocks.size(); i++) {
            if (blocks.get(i).id().equals(id)) {
                return i;
            }
        }
        return -1;
    }

    /// A copy with a different body.
    ///
    /// #### Parameters
    ///
    /// - `value`: the blocks
    ///
    /// #### Returns
    ///
    /// the copy
    public Document withBlocks(List<Block> value) {
        return keep(new Document(value, page, title, nextId, comments, trackChanges, header, footer, firstHeader, firstFooter, sources, protection, styles, evenHeader, evenFooter, watermark, theme));
    }

    /// A copy with one block replaced.
    ///
    /// #### Parameters
    ///
    /// - `index`: the block to replace
    ///
    /// - `block`: its replacement
    ///
    /// #### Returns
    ///
    /// the copy
    public Document withBlock(int index, Block block) {
        List<Block> b = new ArrayList<Block>(blocks);
        b.set(index, block);
        return withBlocks(b);
    }

    /// A copy with a block inserted.
    ///
    /// #### Parameters
    ///
    /// - `index`: where, 0 to `size()`
    ///
    /// - `block`: the new block
    ///
    /// #### Returns
    ///
    /// the copy
    public Document insert(int index, Block block) {
        List<Block> b = new ArrayList<Block>(blocks);
        b.add(index, block);
        return withBlocks(b);
    }

    /// A copy without one block. Removing the last block leaves one empty paragraph.
    ///
    /// #### Parameters
    ///
    /// - `index`: the block to remove
    ///
    /// #### Returns
    ///
    /// the copy
    public Document remove(int index) {
        List<Block> b = new ArrayList<Block>(blocks);
        b.remove(index);
        return withBlocks(b);
    }

    /// A copy on a different page.
    ///
    /// #### Parameters
    ///
    /// - `value`: the page geometry
    ///
    /// #### Returns
    ///
    /// the copy
    public Document withPage(PageSpec value) {
        return keep(new Document(blocks, value, title, nextId, comments, trackChanges, header, footer, firstHeader, firstFooter, sources, protection, styles, evenHeader, evenFooter, watermark, theme));
    }

    /// A copy with a different title.
    ///
    /// #### Parameters
    ///
    /// - `value`: the title
    ///
    /// #### Returns
    ///
    /// the copy
    public Document withTitle(String value) {
        return keep(new Document(blocks, page, value, nextId, comments, trackChanges, header, footer, firstHeader, firstFooter, sources, protection, styles, evenHeader, evenFooter, watermark, theme));
    }

    /// A copy with a different next id.
    ///
    /// #### Parameters
    ///
    /// - `value`: the next free numeric id
    ///
    /// #### Returns
    ///
    /// the copy
    public Document withNextId(long value) {
        return keep(new Document(blocks, page, title, value, comments, trackChanges, header, footer, firstHeader, firstFooter, sources, protection, styles, evenHeader, evenFooter, watermark, theme));
    }

    /// A copy with different review comments.
    ///
    /// #### Parameters
    ///
    /// - `value`: the comments
    ///
    /// #### Returns
    ///
    /// the new document
    public Document withComments(List<Comment> value) {
        return keep(new Document(blocks, page, title, nextId, value, trackChanges, header, footer, firstHeader, firstFooter, sources, protection, styles, evenHeader, evenFooter, watermark, theme));
    }

    /// A copy with change tracking turned on or off.
    ///
    /// #### Parameters
    ///
    /// - `value`: whether edits are tracked
    ///
    /// #### Returns
    ///
    /// the new document
    public Document withTrackChanges(boolean value) {
        return keep(new Document(blocks, page, title, nextId, comments, value, header, footer, firstHeader, firstFooter, sources, protection, styles, evenHeader, evenFooter, watermark, theme));
    }

    /// A copy with different bibliography sources.
    ///
    /// #### Parameters
    ///
    /// - `value`: the sources, or null for none
    ///
    /// #### Returns
    ///
    /// the new document
    public Document withSources(List<Source> value) {
        return keep(new Document(blocks, page, title, nextId, comments, trackChanges, header, footer,
                firstHeader, firstFooter, value, protection, styles, evenHeader, evenFooter, watermark, theme));
    }

    /// A copy with a different editing restriction.
    ///
    /// #### Parameters
    ///
    /// - `value`: `NO_PROTECTION`, `READ_ONLY`, `COMMENTS_ONLY` or `TRACKED_ONLY`
    ///
    /// #### Returns
    ///
    /// the new document
    public Document withProtection(String value) {
        return keep(new Document(blocks, page, title, nextId, comments, trackChanges, header, footer,
                firstHeader, firstFooter, sources, value, styles, evenHeader, evenFooter, watermark, theme));
    }

    /// A copy with different named style definitions.
    ///
    /// #### Parameters
    ///
    /// - `value`: the definitions, or null for none; copied
    ///
    /// #### Returns
    ///
    /// the new document
    public Document withStyles(List<StyleDef> value) {
        return keep(new Document(blocks, page, title, nextId, comments, trackChanges, header, footer,
                firstHeader, firstFooter, sources, protection, value, evenHeader, evenFooter, watermark, theme));
    }

    /// The document's default language as a BCP 47 tag, such as `de-DE`: the language of every
    /// run whose own language and paragraph style state none.
    ///
    /// #### Returns
    ///
    /// the tag, or empty when the document states none
    public String getLanguage() {
        return language == null ? "" : language;
    }

    /// A copy with another default language.
    ///
    /// #### Parameters
    ///
    /// - `value`: a BCP 47 tag, or null or empty for none
    ///
    /// #### Returns
    ///
    /// the new document
    public Document withLanguage(String value) {
        Document d = keep(new Document(blocks, page, title, nextId, comments, trackChanges, header, footer,
                firstHeader, firstFooter, sources, protection, styles, evenHeader, evenFooter, watermark, theme));
        d.language = value == null || value.length() == 0 ? null : value;
        return d;
    }

    /// The language a paragraph's text is in when a run states none: its style's, else the
    /// document's.
    ///
    /// #### Parameters
    ///
    /// - `styleName`: the paragraph's style name, or null
    ///
    /// #### Returns
    ///
    /// the tag, or empty when neither states one
    public String languageFor(String styleName) {
        if (styleName != null && styleLanguages != null) {
            String l = styleLanguages.get(styleName);
            if (l != null && l.length() > 0) {
                return l;
            }
        }
        return getLanguage();
    }

    /// The value of the first line of a source header that starts with `key` (`lang:` in
    /// Markdown front matter, `:lang:` in an AsciiDoc header), trimmed and unquoted, or null.
    /// Only the first 60 lines are looked at, where a header lives.
    static String headerLanguage(String src, String key) {
        if (src == null) {
            return null;
        }
        int at = 0;
        for (int line = 0; line < 60 && at < src.length(); line++) {
            int end = src.indexOf('\n', at);
            if (end < 0) {
                end = src.length();
            }
            if (src.startsWith(key, at)) {
                String v = src.substring(at + key.length(), end).trim();
                if (v.length() > 1 && (v.charAt(0) == '"' || v.charAt(0) == '\'')
                        && v.charAt(v.length() - 1) == v.charAt(0)) {
                    v = v.substring(1, v.length() - 1).trim();
                }
                return v.length() == 0 ? null : v;
            }
            at = end + 1;
        }
        return null;
    }

    /// The main language of a LaTeX source's `babel` package, the last option of
    /// the babel usepackage line, as a tag for the languages hyphenation knows; null otherwise.
    static String babelLanguage(String tex) {
        int at = tex == null ? -1 : tex.indexOf("{babel}");
        if (at < 0) {
            return null;
        }
        int close = tex.lastIndexOf(']', at);
        int open = close < 0 ? -1 : tex.lastIndexOf('[', close);
        if (open < 0 || close != at - 1) {
            return null;
        }
        String opts = tex.substring(open + 1, close);
        String last = opts.substring(opts.lastIndexOf(',') + 1).trim();
        if ("ngerman".equals(last) || "german".equals(last)) {
            return "de";
        }
        if ("french".equals(last) || "francais".equals(last)) {
            return "fr";
        }
        if ("spanish".equals(last)) {
            return "es";
        }
        if ("english".equals(last) || "american".equals(last)) {
            return "en";
        }
        if ("british".equals(last)) {
            return "en-GB";
        }
        return null;
    }

    /// The style definition with a name.
    ///
    /// #### Parameters
    ///
    /// - `name`: the style name
    ///
    /// #### Returns
    ///
    /// the definition, or null when the document defines none
    public StyleDef styleDef(String name) {
        for (StyleDef x : styles) {
            if (x.name.equals(name)) {
                return x;
            }
        }
        return null;
    }

    /// The source with a tag.
    ///
    /// #### Parameters
    ///
    /// - `tag`: the tag
    ///
    /// #### Returns
    ///
    /// the source, or null
    public Source source(String tag) {
        for (Source x : sources) {
            if (x.tag.equals(tag)) {
                return x;
            }
        }
        return null;
    }

    /// The comment with an id.
    ///
    /// #### Parameters
    ///
    /// - `id`: the id
    ///
    /// #### Returns
    ///
    /// the comment, or null
    public Comment comment(String id) {
        for (Comment c : comments) {
            if (c.id.equals(id)) {
                return c;
            }
        }
        return null;
    }

    /// The whole text without formatting: paragraphs separated by newlines, table cells by tabs.
    ///
    /// #### Returns
    ///
    /// the characters
    public String plainText() {
        StringBuilder b = new StringBuilder();
        for (int i = 0; i < blocks.size(); i++) {
            if (i > 0) {
                b.append('\n');
            }
            appendPlainText(b, blocks.get(i));
        }
        return b.toString();
    }

    static void appendPlainText(StringBuilder b, Block block) {
        if (block instanceof Paragraph) {
            appendReadable(b, ((Paragraph) block).text);
        } else if (block instanceof Table) {
            Table t = (Table) block;
            for (int r = 0; r < t.rows(); r++) {
                if (r > 0) {
                    b.append('\n');
                }
                for (int c = 0; c < t.columns(); c++) {
                    if (c > 0) {
                        b.append('\t');
                    }
                    if (!t.covered(r, c)) {
                        b.append(t.cellText(r, c).replace('\n', ' ').replace('\t', ' '));
                    }
                }
            }
        } else if (block instanceof Picture) {
            b.append(((Picture) block).description);
        }
    }

    /// Appends text as a reader sees it: fields show results, deleted revisions are skipped.
    static void appendReadable(StringBuilder b, RichText t) {
        for (int i = 0; i < t.runCount(); i++) {
            TextStyle s = t.runStyle(i);
            if (s.revision != null && s.revision.isDeletion()) {
                continue;
            }
            Inline o = t.runObject(i);
            b.append(o == null ? t.runText(i) : o.displayText());
        }
    }

    /// Reads a document.
    ///
    /// #### Parameters
    ///
    /// - `in`: the stream; it is read to the end but not closed
    ///
    /// - `format`: what the stream holds
    ///
    /// #### Returns
    ///
    /// the document
    ///
    /// #### Throws
    ///
    /// - `IOException`: when the stream fails or does not hold a document of that format
    /// Whether a package starts with the stored `mimetype` entry of an OpenDocument text or
    /// text template, as ODF requires it to.
    static boolean isOdfText(byte[] d) {
        String name = "mimetype";
        String type = "application/vnd.oasis.opendocument.text";
        if (d.length < 30 + name.length() + type.length() || d[0] != 'P' || d[1] != 'K'
                || d[26] != name.length() || d[27] != 0) {
            return false;
        }
        int at = 30 + name.length() + (d[28] & 0xff) + ((d[29] & 0xff) << 8);
        for (int i = 0; i < name.length(); i++) {
            if (d[30 + i] != name.charAt(i)) {
                return false;
            }
        }
        if (at + type.length() > d.length) {
            return false;
        }
        for (int i = 0; i < type.length(); i++) {
            if (d[at + i] != type.charAt(i)) {
                return false;
            }
        }
        return true;
    }

    public static Document read(InputStream in, Format format) throws IOException {
        try {
            return readFormat(in, format);
        } catch (OutOfMemoryError ex) {
            throw ex;
        } catch (VirtualMachineError ex) {
            // A stack overflow (StackOverflowError is not in the CLDC library the core compiles
            // against; out of memory is rethrown above). The readers bound their nesting; this is
            // the backstop for a thread whose stack is smaller than those bounds assume
            IOException e = new IOException("The document is nested too deeply: " + ex);
            e.initCause(ex);
            throw e;
        }
    }

    /// Reads a document that may be password protected: an encrypted DOCX (Agile or Standard
    /// Encryption) or ODT. A file that is not encrypted is read as [#read(InputStream, Format)]
    /// reads it, and an encrypted DOCX is read whether `format` says DOCX or DOC.
    ///
    /// #### Parameters
    ///
    /// - `in`: the stream; it is read to the end but not closed
    /// - `format`: what the stream holds
    /// - `password`: the password, or null when none is known
    ///
    /// #### Returns
    ///
    /// the document
    ///
    /// #### Throws
    ///
    /// - `com.codename1.io.EncryptedFileException`: when the file is encrypted and the
    ///   password is missing or wrong
    /// - `IOException`: when the stream fails or does not hold a document of that format
    public static Document read(InputStream in, Format format, String password) throws IOException {
        if (format != Format.DOCX && format != Format.ODT && format != Format.DOC) {
            return read(in, format);
        }
        byte[] data = readAll(in);
        if (format == Format.DOC && !PackageCrypto.isEncryptedOoxml(data)) {
            return DocReader.read(data, password);
        }
        Format f = PackageCrypto.isEncryptedOoxml(data) ? Format.DOCX : format;
        return read(new ByteArrayInputStream(PackageCrypto.unlock(data, password)), f);
    }

    private static Document readFormat(InputStream in, Format format) throws IOException {
        if (format == Format.NATIVE) {
            return NativeFormat.read(in);
        }
        if (format == Format.DOCX) {
            byte[] data = PackageCrypto.unlock(readAll(in), null);
            // Word and LibreOffice open by content, not by name: a Word 97-2003 file or an
            // OpenDocument text saved under a .docx name reads as what it is
            if (com.codename1.impl.office.CompoundFile.hasSignature(data)) {
                return DocReader.read(data);
            }
            if (isOdfText(data)) {
                return OdtReader.read(new ByteArrayInputStream(data));
            }
            return DocxReader.read(new ByteArrayInputStream(data));
        }
        if (format == Format.ODT) {
            return OdtReader.read(new ByteArrayInputStream(PackageCrypto.unlock(readAll(in), null)));
        }
        if (format == Format.RTF) {
            return RtfReader.read(readAll(in));
        }
        if (format == Format.DOC) {
            byte[] doc = readAll(in);
            if (PackageCrypto.isEncryptedOoxml(doc)) {
                // an encrypted Word package named .doc: it opens only with Office's default
                // password (anything else throws), and inside is a DOCX, not a binary .doc
                return read(new ByteArrayInputStream(PackageCrypto.unlock(doc, null)), Format.DOCX);
            }
            return DocReader.read(doc);
        }
        if (format == Format.PDF) {
            throw new IOException("Reading PDF is not supported");
        }
        if (format == Format.PAGES) {
            // Pages keeps a paragraph's writing direction where the reader does not look yet:
            // a paragraph that starts in Hebrew or Arabic is taken as right to left, as Pages
            // sets it when such text is typed, or it would read left aligned and backwards
            List<Block> body = new ArrayList<Block>();
            for (Block b : com.codename1.presentation.Presentation.readPagesBody(readAll(in))) {
                if (b instanceof Paragraph && LayoutPainter.startsRtl(((Paragraph) b).text.toString())) {
                    body.add(((Paragraph) b).withRtl(true));
                } else {
                    body.add(b);
                }
            }
            return new Document(body, null, null, 0);
        }
        String text = StringUtil.newString(readAll(in));
        if (text.length() > 0 && text.charAt(0) == 0xfeff) {
            text = text.substring(1);
        }
        return fromString(text, format);
    }

    /// Reads a document from text in one of the text formats.
    ///
    /// #### Parameters
    ///
    /// - `text`: the document's text
    /// - `format`: `TEXT`, `HTML`, `MARKDOWN` or `ASCIIDOC`
    ///
    /// #### Returns
    ///
    /// the document
    ///
    /// #### Throws
    ///
    /// - `IOException`: when the format is not a text format
    public static Document fromString(String text, Format format) throws IOException {
        String t = text == null ? "" : text;
        switch (format) {
            case TEXT:
                return TextFormat.read(t);
            case HTML:
                return HtmlFormat.read(t);
            case MARKDOWN:
                return MarkdownFormat.read(t);
            case ASCIIDOC:
                return AsciiDocFormat.read(t);
            case TEX:
                return TexFormat.read(t);
            default:
                throw new IOException(format + " is not a text format; use read(InputStream, Format)");
        }
    }

    /// Writes this document protected by a password: DOCX with ECMA-376 Agile Encryption
    /// (AES-256, SHA-512), ODT with ODF wholesome encryption (AES-256-GCM, Argon2id), as LibreOffice writes it.
    ///
    /// #### Parameters
    ///
    /// - `out`: the stream; it is flushed but not closed
    ///
    /// - `format`: `DOCX` or `ODT`; any format when `password` is null
    ///
    /// - `password`: the password, or null to write the file unprotected
    ///
    /// #### Throws
    ///
    /// - `IOException`: when the stream fails or the format cannot carry a password
    public void write(OutputStream out, Format format, String password) throws IOException {
        if (password == null) {
            write(out, format);
            return;
        }
        if (format != Format.DOCX && format != Format.ODT) {
            throw PackageCrypto.unsupported(format.name());
        }
        ByteArrayOutputStream plain = new ByteArrayOutputStream();
        write(plain, format);
        PackageCrypto.lockTo(out, plain.toByteArray(), format == Format.ODT, password);
    }

    /// Writes the document in a format.
    ///
    /// #### Parameters
    ///
    /// - `out`: the stream; it is flushed but not closed
    ///
    /// - `format`: what to write
    ///
    /// #### Throws
    ///
    /// - `IOException`: when the stream fails
    public void write(OutputStream out, Format format) throws IOException {
        if (format == Format.NATIVE) {
            NativeFormat.write(this, out);
        } else if (format == Format.DOCX) {
            DocxWriter.write(this, out);
        } else if (format == Format.ODT) {
            OdtWriter.write(this, out);
        } else if (format == Format.RTF) {
            RtfWriter.write(this, out);
        } else if (format == Format.PDF) {
            PdfExport.write(this, out);
        } else if (format == Format.DOC) {
            throw new IOException("Writing DOC is not supported; write DOCX instead");
        } else if (format == Format.PAGES) {
            throw new IOException("Writing Pages is not supported; write DOCX instead");
        } else {
            String s;
            switch (format) {
                case TEXT:
                    s = TextFormat.write(this);
                    break;
                case HTML:
                    s = HtmlFormat.write(this);
                    break;
                case MARKDOWN:
                    s = MarkdownFormat.write(this);
                    break;
                case ASCIIDOC:
                    s = AsciiDocFormat.write(this);
                    break;
                case TEX:
                    s = TexFormat.write(this);
                    break;
                default:
                    throw new IOException("Unsupported format " + format);
            }
            out.write(StringUtil.getBytes(s));
        }
        out.flush();
    }

    /// This document in a text format, for clipboards and previews.
    ///
    /// #### Parameters
    ///
    /// - `format`: `TEXT`, `HTML`, `MARKDOWN` or `ASCIIDOC`
    ///
    /// #### Returns
    ///
    /// the text
    public String toString(Format format) {
        switch (format) {
            case TEXT:
                return TextFormat.write(this);
            case HTML:
                return HtmlFormat.write(this);
            case MARKDOWN:
                return MarkdownFormat.write(this);
            case ASCIIDOC:
                return AsciiDocFormat.write(this);
            case TEX:
                return TexFormat.write(this);
            default:
                throw new IllegalArgumentException(format + " is not a text format");
        }
    }

    /// Reads a LaTeX document, resolving its citations against a BibTeX database.
    ///
    /// `cite` becomes a citation field numbered in order of first use, and `bibliography`
    /// becomes a "References" heading followed by the cited entries in the plain numeric
    /// style. Everything the reader keeps verbatim is reported to `issues`.
    ///
    /// #### Parameters
    ///
    /// - `tex`: the LaTeX source
    ///
    /// - `bib`: the BibTeX source, or null when there is none
    ///
    /// - `issues`: receives what was kept verbatim or could not be resolved, or null
    ///
    /// #### Returns
    ///
    /// the document
    public static Document fromTex(String tex, String bib, List<MarkupIssue> issues) {
        return TexFormat.read(tex, bib, issues);
    }

    /// The BibTeX database for this document's sources, written over the one it was read with.
    ///
    /// While no source changed the result is `original` byte for byte; an edited source is
    /// rewritten in place, keeping the fields the model does not hold, and a new source is
    /// appended in BibTeX form. A source removed from the document stays in the database.
    ///
    /// #### Parameters
    ///
    /// - `original`: the BibTeX source given to `fromTex(String, String, List)`, or null
    ///
    /// #### Returns
    ///
    /// the BibTeX source
    public String toBib(String original) {
        return TexFormat.writeBib(this, original);
    }

    static byte[] readAll(InputStream in) throws IOException {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        byte[] buf = new byte[8192];
        int n;
        while ((n = in.read(buf)) > 0) {
            out.write(buf, 0, n);
        }
        return out.toByteArray();
    }

    /// Two documents are equal when their blocks, page and title are.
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
        if (!(o instanceof Document)) {
            return false;
        }
        Document d = (Document) o;
        return blocks.equals(d.blocks) && page.equals(d.page) && title.equals(d.title)
                && comments.equals(d.comments) && trackChanges == d.trackChanges
                && header.equals(d.header) && footer.equals(d.footer)
                && same(firstHeader, d.firstHeader) && same(firstFooter, d.firstFooter)
                && same(evenHeader, d.evenHeader) && same(evenFooter, d.evenFooter)
                && watermark.equals(d.watermark)
                && sources.equals(d.sources) && protection.equals(d.protection)
                && styles.equals(d.styles) && theme.equals(d.theme);
    }

    private static boolean same(List<Block> a, List<Block> b) {
        return a == null ? b == null : a.equals(b);
    }

    /// A hash consistent with `equals`.
    ///
    /// #### Returns
    ///
    /// the hash
    @Override
    public int hashCode() {
        return blocks.hashCode() * 31 + title.hashCode();
    }
}
