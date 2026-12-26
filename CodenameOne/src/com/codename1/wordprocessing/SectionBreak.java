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

/// Starts a new section: the blocks after it, up to the next break, are laid out on the page
/// this break gives, with its margins, orientation and columns. The blocks before the first
/// break use the document's own page.
///
/// A break that does not start a new page (`continuous`) only changes the columns; the text
/// before it is balanced across its own columns first, as a word processor does, so a page can
/// carry a one-column heading over three-column text.
public final class SectionBreak implements Block {
    /// A copy with a different id.
    ///
    /// #### Parameters
    ///
    /// - `value`: the new id
    ///
    /// #### Returns
    ///
    /// the copy
    @Override
    public SectionBreak withId(String value) {
        SectionBreak b = carry(new SectionBreak(value, page, newPage, headers));
        b.sectionMark = sectionMark;
        b.odfSection = odfSection;
        return b;
    }

    /// The OpenDocument `text:section` this break opened when it was read, as its start tag and
    /// styles, or a kept form with no markup for the break that closed one. Written back as it
    /// was; any change to the break makes a new one without it, which the writer then writes
    /// from the model.
    OdfFrames.Kept odfSection;

    /// A copy carrying the OpenDocument section it was read from; see `odfSection`.
    SectionBreak withOdfSection(OdfFrames.Kept value) {
        SectionBreak b = carry(new SectionBreak(id, page, newPage, headers));
        b.odfSection = value;
        b.sectionMark = sectionMark;
        return b;
    }

    /// The empty Word paragraph that held this section's properties when it was read, with
    /// its style and paragraph mark formatting, so a save writes the section's properties in
    /// a paragraph formatted as the source's was. Null for a break the model made. The
    /// paragraph is not one of the document's blocks, so no edit can make it stale.
    Paragraph sectionMark;

    /// A copy carrying `mark` as the paragraph that holds the section's properties.
    SectionBreak withSectionMark(Paragraph mark) {
        SectionBreak b = carry(new SectionBreak(id, page, newPage, headers));
        b.odfSection = odfSection;
        b.sectionMark = mark;
        return b;
    }

    // the named section that starts here: see getName()
    private String name;
    private boolean protectedSection;
    private boolean hidden;
    private String protectionKey;
    private String protectionAlgorithm;

    private SectionBreak carry(SectionBreak b) {
        b.name = name;
        b.protectedSection = protectedSection;
        b.hidden = hidden;
        b.protectionKey = protectionKey;
        b.protectionAlgorithm = protectionAlgorithm;
        b.subDocument = subDocument;
        return b;
    }

    // the source file of the sub-document this break opens, see getSubDocument()
    private String subDocument;

    /// The file this section is linked to as a sub-document of a master document, or null for
    /// a section with its own content. The blocks up to the next section break are the
    /// sub-document's content as last read from that file: shown in place and kept read-only,
    /// replaced by [SubDocuments#update(Document, SubDocuments.Link, Document)] and kept as
    /// they are when the file cannot be read. OpenDocument writes it as the section's
    /// `text:section-source`, Word as a `w:subDoc` in place of the content.
    ///
    /// #### Returns
    ///
    /// the link target, a path or URL relative to the master document, or null
    public String getSubDocument() {
        return subDocument;
    }

    /// A copy linked to another sub-document file, or unlinked.
    ///
    /// #### Parameters
    ///
    /// - `source`: the link target, or null to unlink
    ///
    /// #### Returns
    ///
    /// the copy
    public SectionBreak withSubDocument(String source) {
        SectionBreak b = carry(new SectionBreak(id, page, newPage, headers));
        b.odfSection = odfSection;
        b.sectionMark = sectionMark;
        b.subDocument = source == null || source.length() == 0 ? null : source;
        return b;
    }

    /// The name of the section that starts here, as OpenDocument's `text:section` carries it,
    /// or null for a section with none. Word has no section names: a DOCX save drops the
    /// name, and a DOCX read gives null.
    ///
    /// #### Returns
    ///
    /// the name or null
    public String getName() {
        return name;
    }

    /// Whether the section that starts here is protected: an editor refuses changes inside
    /// it. OpenDocument stores this as `text:protected`, Word as the section's `w:formProt`.
    ///
    /// #### Returns
    ///
    /// true when protected
    public boolean isProtected() {
        return protectedSection;
    }

    /// Whether the section that starts here is hidden (`text:display="none"`): its blocks
    /// stay in the document but are not laid out. Word has no hidden sections; a DOCX save
    /// writes the section shown.
    ///
    /// #### Returns
    ///
    /// true when hidden
    public boolean isHidden() {
        return hidden;
    }

    /// The hash of the password that lifts the protection, base64, as OpenDocument's
    /// `text:protection-key` stores it, or null when protection has no password.
    ///
    /// #### Returns
    ///
    /// the key or null
    public String getProtectionKey() {
        return protectionKey;
    }

    /// The digest `getProtectionKey()` was made with, as
    /// `text:protection-key-digest-algorithm` names it (a URI), or null for the ODF default,
    /// SHA-1.
    ///
    /// #### Returns
    ///
    /// the algorithm or null
    public String getProtectionAlgorithm() {
        return protectionAlgorithm;
    }

    /// A copy whose section has these properties. A copy that changes them is written from
    /// the model, not as the section's start tag was read.
    ///
    /// #### Parameters
    ///
    /// - `sectionName`: the name, or null for none
    ///
    /// - `isProtected`: whether edits inside the section are refused
    ///
    /// - `isHidden`: whether the section is not laid out
    ///
    /// - `key`: the base64 password hash, or null for protection without a password
    ///
    /// - `algorithm`: the digest URI of `key`, or null for SHA-1
    ///
    /// #### Returns
    ///
    /// the copy
    public SectionBreak withSection(String sectionName, boolean isProtected, boolean isHidden,
            String key, String algorithm) {
        SectionBreak b = new SectionBreak(id, page, newPage, headers);
        b.sectionMark = sectionMark;
        b.name = sectionName;
        b.protectedSection = isProtected;
        b.hidden = isHidden;
        b.protectionKey = key;
        b.protectionAlgorithm = algorithm;
        b.subDocument = subDocument;
        if (odfSection != null && odfSection.xml.length() == 0) {
            // a close carries no start tag, so nothing it keeps can go stale
            b.odfSection = odfSection;
        }
        return b;
    }

    /// Whether the section has any of the named-section properties.
    boolean isNamedSection() {
        return name != null || protectedSection || hidden || protectionKey != null;
    }

    /// The block id.
    public final String id;

    /// The page of the section that starts here.
    public final PageSpec page;

    /// Whether the section starts on a new page; false continues on the current one.
    public final boolean newPage;

    /// The headers and footers of the section that starts here, or null when it is linked to
    /// the previous section and repeats its headers and footers.
    public final HeaderFooters headers;

    /// Creates a break.
    ///
    /// #### Parameters
    ///
    /// - `id`: the block id
    ///
    /// - `page`: the page of the section that starts here, or null for A4
    ///
    /// - `newPage`: whether the section starts on a new page
    public SectionBreak(String id, PageSpec page, boolean newPage) {
        this(id, page, newPage, null);
    }

    /// Creates a break with its own headers and footers.
    ///
    /// #### Parameters
    ///
    /// - `id`: the block id
    ///
    /// - `page`: the page of the section that starts here, or null for A4
    ///
    /// - `newPage`: whether the section starts on a new page
    ///
    /// - `headers`: the section's headers and footers, or null to link to the previous section
    public SectionBreak(String id, PageSpec page, boolean newPage, HeaderFooters headers) {
        if (id == null || id.length() == 0) {
            throw new IllegalArgumentException("Section break id is required");
        }
        this.id = id;
        this.page = page == null ? PageSpec.A4 : page;
        this.newPage = newPage;
        this.headers = headers;
    }

    /// A copy with different headers and footers.
    ///
    /// #### Parameters
    ///
    /// - `value`: the section's own headers and footers, or null to link to the previous section
    ///
    /// #### Returns
    ///
    /// the copy
    public SectionBreak withHeaders(HeaderFooters value) {
        SectionBreak b = carry(new SectionBreak(id, page, newPage, value));
        b.sectionMark = sectionMark;
        return b;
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

    /// Two breaks are equal when their id, page and start are.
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
        if (!(o instanceof SectionBreak)) {
            return false;
        }
        SectionBreak b = (SectionBreak) o;
        return id.equals(b.id) && page.equals(b.page) && newPage == b.newPage
                && (headers == null ? b.headers == null : headers.equals(b.headers))
                && same(name, b.name) && protectedSection == b.protectedSection
                && hidden == b.hidden && same(protectionKey, b.protectionKey)
                && same(protectionAlgorithm, b.protectionAlgorithm)
                && same(subDocument, b.subDocument);
    }

    private static boolean same(String a, String b) {
        return a == null ? b == null : a.equals(b);
    }

    /// A hash consistent with `equals`.
    ///
    /// #### Returns
    ///
    /// the hash
    @Override
    public int hashCode() {
        return id.hashCode() * 31 + page.hashCode() + (newPage ? 1 : 0);
    }
}
