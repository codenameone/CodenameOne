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
import java.util.Map;

/// Master documents: sections whose content is another file, a sub-document.
///
/// A sub-document is held in the master as ordinary blocks between two section breaks, the
/// first of which names the file ([SectionBreak#getSubDocument()]). Its content is therefore
/// laid out, numbered and listed in a table of contents as if it were the master's own, so a
/// book's chapter numbering continues from one chapter file into the next, while the editor
/// keeps it read-only ([DocumentModel#isProtected(String)]). The blocks are the content as
/// last read from the file: when the file is missing the link and that content stay.
///
/// OpenDocument links a section with `text:section-source` (LibreOffice's master documents,
/// `.odm`, are made of such sections); Word links with `w:subDoc`, which holds no copy of the
/// content, so a sub-document read from Word shows a placeholder until it is updated. Reading
/// and writing the files is the caller's: a [Loader] turns a link into a document.
public final class SubDocuments {
    /// Reads the file a link names.
    public interface Loader {
        /// The document at `source`.
        ///
        /// #### Parameters
        ///
        /// - `source`: the link target, relative to the master document
        ///
        /// #### Returns
        ///
        /// the document, or null when there is none
        ///
        /// #### Throws
        ///
        /// - `IOException`: when it cannot be read
        Document load(String source) throws IOException;
    }

    /// One sub-document of a master document, as the indexes of its two section breaks.
    public static final class Link {
        /// The link target, a path or URL relative to the master document.
        public final String source;
        /// The section's name, or null.
        public final String name;
        /// The index of the section break that opens the sub-document.
        public final int start;
        /// The index of the section break that closes it; the content lies between.
        public final int end;

        Link(String source, String name, int start, int end) {
            this.source = source;
            this.name = name;
            this.start = start;
            this.end = end;
        }

        /// The file name the link ends in, for showing the link to a person.
        ///
        /// #### Returns
        ///
        /// the last path segment of `source`
        public String fileName() {
            int slash = Math.max(source.lastIndexOf('/'), source.lastIndexOf('\\'));
            return slash < 0 ? source : source.substring(slash + 1);
        }
    }

    private SubDocuments() {
    }

    /// The sub-documents of a document, in order.
    ///
    /// #### Parameters
    ///
    /// - `d`: the document
    ///
    /// #### Returns
    ///
    /// the links, empty when it is not a master document
    public static List<Link> list(Document d) {
        List<Link> out = new ArrayList<Link>();
        for (int i = 0; i < d.blocks.size(); i++) {
            Block b = d.blocks.get(i);
            if (b instanceof SectionBreak && ((SectionBreak) b).getSubDocument() != null) {
                int end = closeOf(d.blocks, i);
                SectionBreak open = (SectionBreak) b;
                out.add(new Link(open.getSubDocument(), open.getName(), i, end));
                i = end;
            }
        }
        return out;
    }

    // the index of the section break that closes the one at `open`: the next break, past the
    // nested ones an OpenDocument read made, or the end of the document
    private static int closeOf(List<Block> blocks, int open) {
        int depth = 0;
        for (int i = open + 1; i < blocks.size(); i++) {
            Block b = blocks.get(i);
            if (!(b instanceof SectionBreak)) {
                continue;
            }
            OdfFrames.Kept k = ((SectionBreak) b).odfSection;
            if (k != null && k.xml.startsWith(OdtReader.NESTED)) {
                depth += k.xml.length() > OdtReader.NESTED.length() ? 1 : -1;
                continue;
            }
            if (depth <= 0) {
                return i;
            }
        }
        return blocks.size();
    }

    /// The sub-document a block lies in, or is a break of.
    ///
    /// #### Parameters
    ///
    /// - `d`: the document
    /// - `index`: the block's index
    ///
    /// #### Returns
    ///
    /// the link, or null
    public static Link at(Document d, int index) {
        for (Link l : list(d)) {
            if (index >= l.start && index <= l.end) {
                return l;
            }
        }
        return null;
    }

    /// The headings of a sub-document, its chapters, as a table of contents would list them.
    ///
    /// #### Parameters
    ///
    /// - `d`: the document
    /// - `link`: one of its sub-documents
    ///
    /// #### Returns
    ///
    /// the heading paragraphs, in order
    public static List<Paragraph> chapters(Document d, Link link) {
        TableOfContents toc = TableOfContents.parse("TOC \\o \"1-9\" \\u");
        List<Paragraph> out = new ArrayList<Paragraph>();
        for (int i = link.start + 1; i < link.end && i < d.blocks.size(); i++) {
            Block b = d.blocks.get(i);
            if (b instanceof Paragraph && toc.levelOf((Paragraph) b) > 0) {
                out.add((Paragraph) b);
            }
        }
        return out;
    }

    /// Inserts a sub-document: a link to `source` with `content` as what it shows.
    ///
    /// #### Parameters
    ///
    /// - `d`: the master document
    /// - `at`: the block index to insert at
    /// - `source`: the link target
    /// - `content`: the file's document, or null for a placeholder until it is updated
    ///
    /// #### Returns
    ///
    /// the new document
    public static Document insert(Document d, int at, String source, Document content) {
        int index = Math.max(0, Math.min(at, d.blocks.size()));
        List<Block> blocks = new ArrayList<Block>(d.blocks);
        long next = d.nextId;
        PageSpec page = pageAt(d, index);
        String name = "Sub" + next;
        blocks.add(index, new SectionBreak("p" + next++, page, false).withSection(name, false, false,
                null, null).withSubDocument(source));
        blocks.add(index + 1, placeholder("p" + next++, source));
        blocks.add(index + 2, new SectionBreak("p" + next++, page, false));
        Document out = d.withBlocks(blocks).withNextId(next);
        return content == null ? out : update(out, list(out).get(indexOfStart(out, index)), content);
    }

    private static int indexOfStart(Document d, int start) {
        List<Link> l = list(d);
        for (int i = 0; i < l.size(); i++) {
            if (l.get(i).start == start) {
                return i;
            }
        }
        return 0;
    }

    // the page in force at block `index`
    private static PageSpec pageAt(Document d, int index) {
        PageSpec page = d.page;
        for (int i = 0; i < index && i < d.blocks.size(); i++) {
            if (d.blocks.get(i) instanceof SectionBreak) {
                page = ((SectionBreak) d.blocks.get(i)).page;
            }
        }
        return page == null ? d.page : page;
    }

    private static Paragraph placeholder(String id, String source) {
        int slash = Math.max(source.lastIndexOf('/'), source.lastIndexOf('\\'));
        return new Paragraph(id, RichText.of("[Sub-document: "
                + (slash < 0 ? source : source.substring(slash + 1)) + "]"));
    }

    /// Replaces what a sub-document shows with the content of its file, keeping the link.
    ///
    /// #### Parameters
    ///
    /// - `d`: the master document
    /// - `link`: one of its sub-documents, from [#list(Document)]
    /// - `content`: the file's document; null keeps the content shown (a missing file)
    ///
    /// #### Returns
    ///
    /// the new document
    public static Document update(Document d, Link link, Document content) {
        if (content == null) {
            return d;
        }
        List<Block> blocks = new ArrayList<Block>(d.blocks.subList(0, link.start + 1));
        long next = d.nextId;
        boolean any = false;
        for (Block b : content.blocks) {
            if (b instanceof SectionBreak) {
                // the file's own sections end at the sub-document's: its breaks are dropped
                continue;
            }
            blocks.add(b.withId("p" + next++));
            any = true;
        }
        if (!any) {
            blocks.add(new Paragraph("p" + next++, RichText.EMPTY));
        }
        if (link.end < d.blocks.size()) {
            blocks.addAll(d.blocks.subList(link.end, d.blocks.size()));
        }
        return d.withBlocks(blocks).withNextId(next);
    }

    /// Reads a sub-document's file through `loader` and shows its content. A file that cannot be
    /// read leaves the document as it is, link and last content both.
    ///
    /// #### Parameters
    ///
    /// - `d`: the master document
    /// - `link`: one of its sub-documents
    /// - `loader`: reads the file
    ///
    /// #### Returns
    ///
    /// the new document, `d` itself when the file is missing
    public static Document update(Document d, Link link, Loader loader) {
        Document content;
        try {
            content = loader.load(link.source);
        } catch (IOException e) {
            content = null;
        }
        return update(d, link, content);
    }

    /// Updates every sub-document; see [#update(Document, Link, Loader)].
    ///
    /// #### Parameters
    ///
    /// - `d`: the master document
    /// - `loader`: reads the files
    ///
    /// #### Returns
    ///
    /// the new document
    public static Document updateAll(Document d, Loader loader) {
        Document out = d;
        int count = list(d).size();
        for (int i = 0; i < count; i++) {
            List<Link> now = list(out);
            if (i < now.size()) {
                out = update(out, now.get(i), loader);
            }
        }
        return out;
    }

    /// Ends a link: the content shown becomes the master's own, editable text. A section that
    /// was only there to hold the link goes with it.
    ///
    /// #### Parameters
    ///
    /// - `d`: the master document
    /// - `link`: one of its sub-documents
    ///
    /// #### Returns
    ///
    /// the new document
    public static Document unlink(Document d, Link link) {
        List<Block> blocks = new ArrayList<Block>(d.blocks);
        SectionBreak open = (SectionBreak) blocks.get(link.start);
        if (open.odfSection == null && open.headers == null && !open.isProtected() && !open.isHidden()
                && link.end < blocks.size() && ((SectionBreak) blocks.get(link.end)).odfSection == null
                && (open.getName() == null || open.getName().startsWith("Sub"))) {
            blocks.remove(link.end);
            blocks.remove(link.start);
        } else {
            blocks.set(link.start, open.withSubDocument(null));
        }
        return d.withBlocks(blocks);
    }

    /// Wraps each placeholder paragraph a Word read made for a `w:subDoc` in a linked section.
    static Document wrapPlaceholders(Document d, Map<String, String> links) {
        List<Block> blocks = new ArrayList<Block>();
        long next = d.nextId;
        PageSpec page = d.page;
        for (Block b : d.blocks) {
            String source = links.get(b.id());
            if (b instanceof SectionBreak) {
                page = ((SectionBreak) b).page;
            }
            if (source == null) {
                blocks.add(b);
                continue;
            }
            blocks.add(new SectionBreak("p" + next++, page, false).withSubDocument(source));
            blocks.add(b);
            blocks.add(new SectionBreak("p" + next++, page, false));
        }
        return d.withBlocks(blocks).withNextId(next);
    }

    /// The document as Word holds a master: each sub-document's breaks and content replaced by
    /// one paragraph, whose id `links` maps to the link target, for a `w:subDoc`.
    static Document collapse(Document d, Map<String, String> links) {
        List<Link> all = list(d);
        if (all.isEmpty()) {
            return d;
        }
        List<Block> blocks = new ArrayList<Block>();
        int from = 0;
        for (Link l : all) {
            blocks.addAll(d.blocks.subList(from, l.start));
            String id = d.blocks.get(l.start).id();
            blocks.add(new Paragraph(id, RichText.EMPTY));
            links.put(id, l.source);
            from = Math.min(d.blocks.size(), l.end + 1);
        }
        blocks.addAll(d.blocks.subList(from, d.blocks.size()));
        return d.withBlocks(blocks);
    }
}
