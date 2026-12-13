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

import com.codename1.impl.office.OdfText;
import com.codename1.util.StringUtil;
import com.codename1.io.zip.ZipArchiveOutputStream;

import java.io.IOException;
import java.io.OutputStream;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.zip.CRC32;
import java.util.zip.ZipEntry;

/// Writes a document as OpenDocument text (`.odt`).
///
/// Every span carries an automatic style with its complete formatting. Fields ODF has no
/// element for are written as their result; embedded components as their snapshot.
final class OdtWriter {
    private static final String MIME = "application/vnd.oasis.opendocument.text";
    private static final String MASTER_MIME = "application/vnd.oasis.opendocument.text-master";

    // a master document read as one stays one
    private String mime() {
        return doc.odtMaster ? MASTER_MIME : MIME;
    }

    /// Writes a linked section's `text:section-source` after its start tag.
    private static void sectionSource(StringBuilder b, SectionBreak br) {
        if (br.getSubDocument() != null) {
            b.append("<text:section-source");
            attribute(b, "xlink:href", br.getSubDocument());
            b.append(" xlink:type=\"simple\"/>");
        }
    }

    private static final String XML = "<?xml version=\"1.0\" encoding=\"UTF-8\"?>\n";
    private static final String NS = " xmlns:office=\"urn:oasis:names:tc:opendocument:xmlns:office:1.0\""
            + " xmlns:style=\"urn:oasis:names:tc:opendocument:xmlns:style:1.0\""
            + " xmlns:text=\"urn:oasis:names:tc:opendocument:xmlns:text:1.0\""
            + " xmlns:table=\"urn:oasis:names:tc:opendocument:xmlns:table:1.0\""
            + " xmlns:draw=\"urn:oasis:names:tc:opendocument:xmlns:drawing:1.0\""
            + " xmlns:fo=\"urn:oasis:names:tc:opendocument:xmlns:xsl-fo-compatible:1.0\""
            + " xmlns:xlink=\"http://www.w3.org/1999/xlink\""
            + " xmlns:dc=\"http://purl.org/dc/elements/1.1/\""
            + " xmlns:meta=\"urn:oasis:names:tc:opendocument:xmlns:meta:1.0\""
            + " xmlns:svg=\"urn:oasis:names:tc:opendocument:xmlns:svg-compatible:1.0\""
            + " xmlns:config=\"urn:oasis:names:tc:opendocument:xmlns:config:1.0\""
            // the RDFa attributes a text:meta keeps (xhtml:about, xhtml:property)
            + " xmlns:xhtml=\"http://www.w3.org/1999/xhtml\""
            + " xmlns:cn1=\"https://www.codenameone.com/ns/wordprocessing\""
            + " xmlns:loext=\"urn:org:documentfoundation:names:experimental:office:xmlns:loext:1.0\""
            + OdfFrames.EXTRA_NS + " office:version=\"1.3\"";

    /// The namespace prefix of a field kept as its element: LibreOffice's page count of a
    /// section is an extension element, every other one is ODF's own.
    private static String odfPrefix(Field f) {
        return "page-count-range".equals(f.odfElement) ? "loext:" : "text:";
    }

    private static final String[] FIELDS = {"PAGE", "page-number", "NUMPAGES", "page-count",
        "DATE", "date", "TIME", "time", "TITLE", "title", "AUTHOR", "author-name",
        "FILENAME", "file-name", "NUMWORDS", "word-count", "SUBJECT", "subject",
        "MERGEFIELD", "database-display", "ADDRESSBLOCK", "database-display", "GREETINGLINE", "database-display",
        "SKIPIF", "database-display", "REF", "bookmark-ref", "PAGEREF", "bookmark-ref",
        "SAVEDATE", "modification-date", "CREATEDATE", "creation-date",
        "SET", "variable-set", "ASK", "variable-input", "DOCVARIABLE", "variable-get"};

    private final Document doc;
    private final Map<TextStyle, String> textStyles = new LinkedHashMap<TextStyle, String>();
    private final Map<String, String> paraStyles = new LinkedHashMap<String, String>();
    private final Map<String, String> namedStyles = new LinkedHashMap<String, String>();
    private final List<String> pictureNames = new ArrayList<String>();
    private final List<byte[]> pictureData = new ArrayList<byte[]>();
    private final List<String> pictureTypes = new ArrayList<String>();
    private final Set<String> usedParts = new HashSet<String>();
    // unedited frames read from an OpenDocument file, with their styles and parts
    private final OdfFrames.Sink kept = new OdfFrames.Sink(usedParts);
    private final StringBuilder changes = new StringBuilder(); //NOPMD AvoidStringBufferField - a single-use writer owns its output
    private int changeCount;
    private int noteCount;
    private int frameCount;
    private int tableCount;
    private boolean lastSpace;
    private final Map<String, String> graphicStyles = new LinkedHashMap<String, String>();
    /// Table column styles by width (`12.5pt`), written to both parts like the graphic ones
    /// since a table can sit in a header too.
    private final Map<String, String> columnStyles = new LinkedHashMap<String, String>();
    // kept OpenDocument table and column style markup, to the style name written for it
    private final Map<String, String> keptTableStyles = new LinkedHashMap<String, String>();
    private final Map<String, String> keptColumnStyles = new LinkedHashMap<String, String>();
    // cell and row automatic styles: properties element -> style name
    private final Map<String, String> cellStyles = new LinkedHashMap<String, String>();
    private final Map<String, String> rowStyles = new LinkedHashMap<String, String>();
    private final Map<String, String> keptRowStyles = new LinkedHashMap<String, String>();
    // the data styles fields name, by name, as the file gave them
    private final Map<String, String> dataStyles = new LinkedHashMap<String, String>();
    // automatic ruby styles: the style:ruby-properties read with a ruby, to the name written
    private final Map<String, String> rubyStyles = new LinkedHashMap<String, String>();
    /// The page of every section that starts on a new page, by its master page's name.
    private final Map<String, PageSpec> masters = new LinkedHashMap<String, PageSpec>();
    private final List<String> sectionStyles = new ArrayList<String>();
    /// The master page the next paragraph starts, or null.
    private String pendingMaster;
    private String headerXml = "";
    /// The header and footer elements of each master page by name; ODF has no "same as
    /// previous", so a linked section's master page repeats the set in force.
    private final Map<String, String> masterHeaders = new HashMap<String, String>();

    private OdtWriter(Document doc) {
        this.doc = doc;
    }

    static void write(Document doc, OutputStream out) throws IOException {
        new OdtWriter(doc).write(out);
    }

    private void write(OutputStream out) throws IOException {
        HeaderFooters current = doc.headerFooters();
        headerXml = furniture(current);
        // the first page keeps its source master page's name, so the standard page the source
        // also had is carried back as it was rather than overwritten by the first page's
        String firstMaster = doc.odtFirstMaster == null ? "Standard" : doc.odtFirstMaster;
        masters.put(firstMaster, doc.page);
        masterHeaders.put(firstMaster, headerXml);
        if (!"Standard".equals(firstMaster)) {
            pendingMaster = firstMaster;
        }
        StringBuilder forms = new StringBuilder();
        if (doc.odtForms != null) {
            kept.write(forms, doc.odtForms);
        }
        StringBuilder body = new StringBuilder();
        // a section on a new page is a master page its first paragraph names; one that
        // continues on the page is a text:section with its own columns
        List<Block> section = new ArrayList<Block>();
        boolean inSection = false;
        // kept sections open inside the kept section in force
        int nestedOpen = 0;
        // the end of the kept element in force: a section, or an index (its body read as blocks)
        String sectionEnd = "</text:section>";
        for (Block block : doc.blocks) {
            if (!(block instanceof SectionBreak)) {
                section.add(block);
                continue;
            }
            blocks(body, section);
            section.clear();
            SectionBreak nb = (SectionBreak) block;
            if (nb.odfSection != null && !nb.newPage
                    && nb.odfSection.xml.startsWith(OdtReader.NESTED)) {
                // a kept section inside the kept section in force: opens or closes only itself
                if (nb.odfSection.xml.length() > OdtReader.NESTED.length()) {
                    kept.write(body, new OdfFrames.Kept(nb.odfSection.xml.substring(
                            OdtReader.NESTED.length()), nb.odfSection.styles,
                            nb.odfSection.parts, nb.odfSection.types));
                    nestedOpen++;
                } else if (nestedOpen > 0) {
                    body.append("</text:section>");
                    nestedOpen--;
                }
                continue;
            }
            while (nestedOpen > 0) {
                body.append("</text:section>");
                nestedOpen--;
            }
            if (inSection) {
                body.append(sectionEnd);
                sectionEnd = "</text:section>";
                inSection = false;
            }
            SectionBreak br = (SectionBreak) block;
            if (br.odfSection != null && !br.newPage) {
                // a section read from OpenDocument, unedited: its own start tag, or only the close
                if (br.odfSection.xml.startsWith(OdtReader.INDEX_REST)) {
                    // the rest of an index whose title just closed
                    sectionEnd = indexEnd(br.odfSection.xml.substring(OdtReader.INDEX_REST.length()));
                    inSection = true;
                } else if (br.odfSection.xml.length() > 0) {
                    kept.write(body, br.odfSection);
                    sectionSource(body, br);
                    sectionEnd = indexEnd(br.odfSection.xml);
                    inSection = true;
                }
                continue;
            }
            // a continuous section cannot change the master page, so its own headers start
            // with the next section that does
            if (br.headers != null) {
                current = br.headers;
            }
            if (br.newPage && body.length() == 0) {
                // a page section before any text: OpenDocument names a master page only on a
                // paragraph, so the first section needs one of its own (Word's mark paragraph)
                paragraph(body, br.sectionMark != null ? br.sectionMark
                        : new Paragraph("odt-start", RichText.EMPTY));
            }
            if (br.newPage) {
                String name = "M" + (masters.size() + 1);
                masters.put(name, br.page);
                masterHeaders.put(name, furniture(current));
                pendingMaster = name;
            } else {
                String name = "Sect" + (sectionStyles.size() + 1);
                // the section's own name; a section with none still needs one, which
                // OpenDocument requires unique, so it gets LibreOffice's "SectionN"
                String sectionName = br.getName() != null ? br.getName()
                        : "Section" + (sectionStyles.size() + 1);
                sectionStyles.add("<style:style style:name=\"" + name + "\" style:family=\"section\">"
                        + "<style:section-properties text:dont-balance-text-columns=\"false\">"
                        + columns(br.page) + "</style:section-properties></style:style>");
                body.append("<text:section text:style-name=\"").append(name).append('"');
                attribute(body, "text:name", sectionName);
                if (br.isProtected()) {
                    body.append(" text:protected=\"true\"");
                }
                attribute(body, "text:protection-key", nonNull(br.getProtectionKey()));
                attribute(body, "text:protection-key-digest-algorithm",
                        nonNull(br.getProtectionAlgorithm()));
                if (br.isHidden()) {
                    body.append(" text:display=\"none\"");
                }
                body.append('>');
                sectionSource(body, br);
                inSection = true;
            }
        }
        blocks(body, section);
        while (nestedOpen > 0) {
            body.append("</text:section>");
            nestedOpen--;
        }
        if (pendingMaster != null) {
            // a break with nothing after it still starts its page
            Paragraph empty = new Paragraph("odt-end", RichText.EMPTY);
            paragraph(body, empty);
        }
        if (inSection) {
            body.append(sectionEnd);
        }
        StringBuilder content = new StringBuilder(XML);
        content.append("<office:document-content").append(NS).append("><office:automatic-styles>");
        for (Map.Entry<String, String> e : paraStyles.entrySet()) {
            content.append(e.getValue());
        }
        for (Map.Entry<TextStyle, String> e : textStyles.entrySet()) {
            textStyle(content, e.getValue(), e.getKey(), charParent(e.getKey()));
        }
        listStyle(content, "L1", true, "");
        listStyle(content, "L2", false, "");
        content.append(keptListXml);
        if (doc.odtUnusedListStyles != null) {
            content.append(doc.odtUnusedListStyles);
        }
        for (int i = 0; i < listFormats.size(); i++) {
            String k = listFormats.get(i);
            int colon = k.indexOf(':');
            listStyle(content, "LF" + (i + 1), Paragraph.BULLET.equals(k.substring(0, colon)),
                    k.substring(colon + 1));
        }
        for (Map.Entry<String, String> g : graphicStyles.entrySet()) {
            content.append("<style:style style:name=\"").append(g.getValue()).append('"')
                    .append(g.getKey());
        }
        columnStyles(content);
        for (Map.Entry<String, String> r : rubyStyles.entrySet()) {
            content.append("<style:style style:name=\"").append(r.getValue())
                    .append("\" style:family=\"ruby\">").append(r.getKey()).append("</style:style>");
        }
        for (String d : dataStyles.values()) {
            content.append(d);
        }
        for (String g : sectionStyles) {
            content.append(g);
        }
        kept.styles(content);
        content.append("</office:automatic-styles><office:body><office:text>");
        content.append(forms);
        String decls = doc.odtUserFieldDecls;
        if (changes.length() > 0) {
            content.append("<text:tracked-changes text:track-changes=\"")
                    .append(doc.trackChanges).append("\">").append(changes)
                    .append("</text:tracked-changes>");
        } else if (doc.trackChanges) {
            // recording switched on with nothing recorded yet: the empty log is the switch
            content.append("<text:tracked-changes text:track-changes=\"true\"/>");
        }
        if (decls != null) {
            // after the change log, before the first paragraph, as the schema orders them
            content.append(decls);
        }
        content.append(body).append("</office:text></office:body></office:document-content>");

        ZipArchiveOutputStream zip = new ZipArchiveOutputStream(out);
        byte[] mime = StringUtil.getBytes(mime());
        ZipEntry first = new ZipEntry("mimetype");
        first.setMethod(ZipArchiveOutputStream.STORED);
        first.setSize(mime.length);
        first.setCompressedSize(mime.length);
        CRC32 crc = new CRC32();
        crc.update(mime, 0, mime.length);
        first.setCrc(crc.getValue());
        zip.putNextEntry(first);
        zip.write(mime, 0, mime.length);
        zip.closeEntry();
        entry(zip, "content.xml", content.toString());
        entry(zip, "styles.xml", styles());
        entry(zip, "meta.xml", meta());
        entry(zip, "settings.xml", XML + "<office:document-settings" + NS + "><office:settings>"
                + "<config:config-item-set config:name=\"ooo:configuration-settings\">"
                + "<config:config-item config:name=\"RecordChanges\" config:type=\"boolean\">"
                + doc.trackChanges + "</config:config-item></config:config-item-set>"
                + "</office:settings></office:document-settings>");
        for (int i = 0; i < pictureNames.size(); i++) {
            byte[] data = pictureData.get(i);
            zip.putNextEntry(new ZipEntry(pictureNames.get(i)));
            zip.write(data, 0, data.length);
            zip.closeEntry();
        }
        for (Map.Entry<String, byte[]> e : kept.parts().entrySet()) {
            byte[] data = e.getValue();
            zip.putNextEntry(new ZipEntry(e.getKey()));
            zip.write(data, 0, data.length);
            zip.closeEntry();
        }
        entry(zip, "META-INF/manifest.xml", manifest());
        zip.finish();
    }

    private static void entry(ZipArchiveOutputStream zip, String name, String content)
            throws IOException {
        byte[] b = StringUtil.getBytes(content);
        zip.putNextEntry(new ZipEntry(name));
        zip.write(b, 0, b.length);
        zip.closeEntry();
    }

    static String pt(float v) {
        return Ids.fmt(v) + "pt";
    }

    // ------------------------------------------------------------------ package parts

    private String manifest() {
        StringBuilder b = new StringBuilder(XML);
        b.append("<manifest:manifest xmlns:manifest=\"urn:oasis:names:tc:opendocument:xmlns:")
                .append("manifest:1.0\" manifest:version=\"1.3\"><manifest:file-entry ")
                .append("manifest:full-path=\"/\" manifest:version=\"1.3\" manifest:media-type=\"")
                .append(mime()).append("\"/>");
        String[] xml = {"content.xml", "styles.xml", "meta.xml", "settings.xml"};
        for (String part : xml) {
            b.append("<manifest:file-entry manifest:full-path=\"").append(part)
                    .append("\" manifest:media-type=\"text/xml\"/>");
        }
        for (int i = 0; i < pictureNames.size(); i++) {
            b.append("<manifest:file-entry manifest:full-path=\"").append(pictureNames.get(i))
                    .append("\" manifest:media-type=\"").append(pictureTypes.get(i))
                    .append("\"/>");
        }
        for (Map.Entry<String, String> e : kept.types().entrySet()) {
            b.append("<manifest:file-entry manifest:full-path=\"");
            DocxWriter.esc(b, e.getKey());
            b.append("\" manifest:media-type=\"");
            DocxWriter.esc(b, e.getValue());
            b.append("\"/>");
        }
        return b.append("</manifest:manifest>").toString();
    }

    private String meta() {
        StringBuilder b = new StringBuilder(XML);
        b.append("<office:document-meta").append(NS).append("><office:meta>")
                .append("<meta:generator>Codename One</meta:generator>");
        if (doc.title != null && doc.title.length() > 0) {
            b.append("<dc:title>");
            DocxWriter.esc(b, doc.title);
            b.append("</dc:title>");
        }
        return b.append("</office:meta></office:document-meta>").toString();
    }

    private static String columns(PageSpec p) {
        if (p.columns < 2) {
            return "";
        }
        return "<style:columns fo:column-count=\"" + p.columns + "\" fo:column-gap=\""
                + pt(p.columnGap) + "\"/>";
    }

    /// The prefix of the first-page header and footer: the source's own, since an ODF 1.3 file
    /// from LibreOffice carries them in its extension namespace and ODF 1.4 in style.
    private String firstPrefix() {
        return doc.odtFirstFurniturePrefix == null ? "style" : doc.odtFirstFurniturePrefix;
    }

    /// The header and footer elements every master page carries. They are written first, so
    /// the automatic styles they use are in the maps when styles.xml copies them.
    private String furniture(HeaderFooters h) {
        StringBuilder b = new StringBuilder();
        boolean mark = doc.watermark.length() > 0;
        if (!h.header.isEmpty() || mark) {
            b.append("<style:header>");
            watermark(b);
            blocks(b, h.header);
            b.append("</style:header>");
        }
        if (h.evenHeader != null) {
            b.append("<style:header-left>");
            watermark(b);
            blocks(b, h.evenHeader);
            b.append("</style:header-left>");
        }
        if (h.firstHeader != null) {
            b.append("<" + firstPrefix() + ":header-first>");
            watermark(b);
            blocks(b, h.firstHeader);
            b.append("</" + firstPrefix() + ":header-first>");
        }
        if (!h.footer.isEmpty()) {
            b.append("<style:footer>");
            blocks(b, h.footer);
            b.append("</style:footer>");
        }
        if (h.evenFooter != null) {
            b.append("<style:footer-left>");
            blocks(b, h.evenFooter);
            b.append("</style:footer-left>");
        }
        if (h.firstFooter != null) {
            b.append("<" + firstPrefix() + ":footer-first>");
            blocks(b, h.firstFooter);
            b.append("</" + firstPrefix() + ":footer-first>");
        }
        return b.toString();
    }

    /// The watermark the way LibreOffice writes one: a fontwork shape in the header, turned
    /// 45 degrees, run through the page behind the text.
    private void watermark(StringBuilder b) {
        if (doc.watermark.length() == 0) {
            return;
        }
        b.append("<text:p><draw:custom-shape draw:name=\"PowerPlusWaterMarkObject1\" ")
                .append("text:anchor-type=\"char\" draw:z-index=\"0\" style:wrap=\"run-through\" ")
                .append("style:run-through=\"background\" svg:width=\"16cm\" svg:height=\"4cm\" ")
                .append("draw:transform=\"rotate(0.785398163397448) translate(1.5cm 14cm)\">")
                .append("<text:p>");
        DocxWriter.esc(b, doc.watermark);
        b.append("</text:p><draw:enhanced-geometry svg:viewBox=\"0 0 21600 21600\" ")
                .append("draw:text-path=\"true\" draw:text-path-mode=\"shape\" ")
                .append("draw:type=\"fontwork-plain-text\"/></draw:custom-shape></text:p>");
    }

    /// The default style's widow and orphan count: "0" when every paragraph of the body
    /// has widow control off (as a source whose default style turned it off reads),
    /// otherwise "2", the model's default of on.
    private String widowDefault() {
        boolean any = false;
        for (Block block : doc.blocks) {
            if (block instanceof Paragraph) {
                if (((Paragraph) block).widowControl) {
                    return "2";
                }
                any = true;
            }
        }
        return any ? "0" : "2";
    }

    /// The document's default language as default-style attributes, or nothing.
    private String defaultLanguage() {
        String lang = doc.getLanguage();
        if (lang.length() == 0) {
            return "";
        }
        int dash = lang.indexOf('-');
        StringBuilder b = new StringBuilder(" fo:language=\"");
        DocxWriter.esc(b, dash < 0 ? lang : lang.substring(0, dash));
        b.append("\" fo:country=\"");
        DocxWriter.esc(b, dash < 0 ? "none" : lang.substring(dash + 1));
        b.append('"');
        return b.toString();
    }

    private static void notesConfiguration(StringBuilder b, String kind, NoteNumbering n) {
        if (n == null) {
            return;
        }
        // ODF has no symbol format here: those notes are written as numbers
        String[] fmts = {"1", "i", "I", "a", "A", "1"};
        b.append("<text:notes-configuration text:note-class=\"").append(kind)
                .append("\" style:num-format=\"").append(fmts[n.format]).append("\" text:start-value=\"")
                .append(n.start - 1).append("\" text:start-numbering-at=\"")
                .append(n.restart == NoteNumbering.RESTART_PAGE ? "page"
                        : n.restart == NoteNumbering.RESTART_SECTION ? "chapter" : "document").append('"');
        if ("footnote".equals(kind)) {
            b.append(" text:footnotes-position=\"page\"");
        }
        b.append("/>");
    }

    private String styles() {
        StringBuilder b = new StringBuilder(XML);
        b.append("<office:document-styles").append(NS).append("><office:styles>")
                // the model's default is widow control on; ODF's, with no fo:widows or
                // fo:orphans anywhere in the style chain, is none, so the default style says it
                .append("<style:default-style style:family=\"paragraph\">")
                // open and closed, so a source document's own children of it come back
                .append("<style:paragraph-properties fo:widows=\"").append(widowDefault())
                .append("\" fo:orphans=\"").append(widowDefault()).append("\">")
                .append("</style:paragraph-properties><style:text-properties ")
                .append("fo:font-family=\"'Times New Roman'\" fo:font-size=\"12pt\"")
                .append(defaultLanguage()).append("/>")
                .append("</style:default-style>")
                .append("<style:style style:name=\"Standard\" style:family=\"paragraph\"");
        if (doc.odtStandardFill != null) {
            // the source's own area for the base style, which the model does not hold
            b.append('>').append(doc.odtStandardFill).append("</style:style>");
        } else {
            b.append("/>");
        }
        String[] sizes = {"", "20pt", "16pt", "14pt", "13pt", "12pt", "11pt"};
        for (int i = 1; i <= 6; i++) {
            b.append("<style:style style:name=\"Heading_20_").append(i)
                    .append("\" style:display-name=\"Heading ").append(i)
                    .append("\" style:family=\"paragraph\" style:parent-style-name=\"Standard\" ")
                    .append("style:default-outline-level=\"").append(i)
                    .append("\"><style:text-properties fo:font-size=\"").append(sizes[i])
                    .append("\" fo:font-weight=\"bold\"/></style:style>");
        }
        b.append("<style:style style:name=\"Title\" style:family=\"paragraph\" ")
                .append("style:parent-style-name=\"Standard\"><style:text-properties ")
                .append("fo:font-size=\"28pt\"/></style:style>")
                .append("<style:style style:name=\"Quotations\" style:family=\"paragraph\" ")
                .append("style:parent-style-name=\"Standard\"/>")
                .append("<style:style style:name=\"Preformatted_20_Text\" style:display-name=")
                .append("\"Preformatted Text\" style:family=\"paragraph\" ")
                .append("style:parent-style-name=\"Standard\"/>");
        for (StyleDef d : doc.styles) {
            parentName(d.name);
        }
        for (Map.Entry<String, String> e : namedStyles.entrySet()) {
            b.append("<style:style style:name=\"");
            DocxWriter.esc(b, e.getValue());
            b.append("\" style:display-name=\"");
            DocxWriter.esc(b, e.getKey());
            StyleDef d = doc.styleDef(e.getKey());
            b.append(d != null && d.character ? "\" style:family=\"text\""
                    : "\" style:family=\"paragraph\" style:parent-style-name=\"Standard\"");
            if (d == null) {
                b.append("/>");
                continue;
            }
            b.append("><style:text-properties");
            if (d.font != null) {
                b.append(" fo:font-family=\"");
                DocxWriter.esc(b, d.font.indexOf(' ') >= 0 ? "'" + d.font + "'" : d.font);
                b.append('"');
            }
            if (d.size > 0) {
                b.append(" fo:font-size=\"").append(d.size).append("pt\"");
            }
            if (d.color != StyleDef.NO_COLOR) {
                String h = Integer.toHexString(d.color | 0x1000000);
                b.append(" fo:color=\"#").append(h.substring(1)).append('"');
            }
            if (d.bold) {
                b.append(" fo:font-weight=\"bold\"");
            }
            if (d.italic) {
                b.append(" fo:font-style=\"italic\"");
            }
            if (d.underline) {
                b.append(" style:text-underline-style=\"solid\"")
                        .append(" style:text-underline-width=\"auto\"");
            }
            b.append("/></style:style>");
        }
        if (doc.page.lineNumbers > 0) {
            b.append("<text:linenumbering-configuration text:number-lines=\"true\" text:increment=\"")
                    .append(doc.page.lineNumbers)
                    .append("\" text:number-position=\"left\" text:offset=\"9pt\" text:restart-on-page=\"true\"/>");
        }
        if (!doc.theme.isDefault()) {
            // the document theme, as a paragraph style nothing uses: its fonts are the
            // heading font, and the whole theme rides in an attribute other readers skip
            b.append("<style:style style:name=\"Cn1Theme\" style:display-name=\"Theme ");
            DocxWriter.esc(b, doc.theme.name);
            b.append("\" style:family=\"paragraph\" xmlns:cn1=\"urn:codenameone:theme\"")
                    .append(" cn1:theme=\"");
            DocxWriter.esc(b, doc.theme.encode());
            b.append("\"><style:text-properties fo:font-family=\"");
            DocxWriter.esc(b, doc.theme.majorFont);
            b.append("\"/></style:style>");
        }
        notesConfiguration(b, "footnote", doc.page.footnoteNumbering());
        notesConfiguration(b, "endnote", doc.page.endnoteNumbering());
        b.append("</office:styles><office:automatic-styles>");
        // the header's paragraphs name automatic styles, and styles.xml cannot see those of
        // content.xml: the same definitions are written into both
        for (Map.Entry<String, String> e : paraStyles.entrySet()) {
            b.append(e.getValue());
        }
        for (Map.Entry<TextStyle, String> e : textStyles.entrySet()) {
            textStyle(b, e.getValue(), e.getKey(), charParent(e.getKey()));
        }
        for (Map.Entry<String, String> g : graphicStyles.entrySet()) {
            b.append("<style:style style:name=\"").append(g.getValue()).append('"')
                    .append(g.getKey());
        }
        columnStyles(b);
        for (String d : dataStyles.values()) {
            b.append(d);
        }
        int n = 0;
        for (PageSpec p : masters.values()) {
            n++;
            b.append("<style:page-layout style:name=\"pm").append(n).append("\">")
                    .append("<style:page-layout-properties fo:page-width=\"").append(pt(p.width))
                    .append("\" fo:page-height=\"").append(pt(p.height))
                    .append("\" style:print-orientation=\"")
                    .append(p.width > p.height ? "landscape" : "portrait")
                    .append("\" fo:margin-top=\"").append(pt(p.top))
                    .append("\" fo:margin-right=\"").append(pt(p.right))
                    .append("\" fo:margin-bottom=\"").append(pt(p.bottom))
                    .append("\" fo:margin-left=\"").append(pt(p.left)).append('"');
            if (p.pageColor >= 0) {
                b.append(" fo:background-color=\"#").append(hex6(p.pageColor)).append('"');
            }
            if (p.borderWidth > 0) {
                b.append(" fo:border=\"").append(pt(p.borderWidth)).append(" solid #")
                        .append(hex6(p.borderColor)).append('"');
            }
            if (p.numberFormat != PageSpec.NUMBER_DECIMAL) {
                String[] f = {"1", "i", "I", "a", "A"};
                b.append(" style:num-format=\"").append(f[p.numberFormat]).append('"');
            }
            if (p.numberStart != 1) {
                b.append(" style:first-page-number=\"").append(p.numberStart).append('"');
            }
            if (p.verticalAlign != PageSpec.VALIGN_TOP) {
                b.append(" style:vertical-align=\"")
                        .append(p.verticalAlign == PageSpec.VALIGN_CENTER ? "middle" : "bottom").append('"');
            }
            if (p.linesPerPage > 0 || p.charsPerLine > 0) {
                b.append(" style:layout-grid-mode=\"").append(p.charsPerLine > 0 ? "both" : "line")
                        .append("\" style:layout-grid-lines=\"").append(Math.max(1, p.linesPerPage))
                        .append('"');
                if (p.charsPerLine > 0) {
                    b.append(" style:layout-grid-base-width=\"")
                            .append(pt(p.contentWidth() / p.charsPerLine)).append('"');
                }
            }
            if (p.has(PageSpec.HYPHENATE)) {
                // kept on the page layout: the document-wide switch this reader takes back
                b.append(" fo:hyphenate=\"true\"");
            }
            if (p.has(PageSpec.COMPRESS_PUNCTUATION)) {
                b.append(" loext:compress-punctuation=\"true\"");
            }
            if (p.has(PageSpec.RTL)) {
                b.append(" style:writing-mode=\"rl-tb\"");
            }
            b.append('>').append(columns(p)).append("</style:page-layout-properties>");
            // ODF measures the header from the top margin down; the gap below it stands for
            // the distance Word measures from the paper's edge
            if (p.headerDistance >= 0) {
                b.append("<style:header-style><style:header-footer-properties fo:margin-bottom=\"")
                        .append(pt(Math.max(0, p.top - p.headerDistance)))
                        .append("\"/></style:header-style>");
            }
            if (p.footerDistance >= 0) {
                b.append("<style:footer-style><style:header-footer-properties fo:margin-top=\"")
                        .append(pt(Math.max(0, p.bottom - p.footerDistance)))
                        .append("\"/></style:footer-style>");
            }
            b.append("</style:page-layout>");
        }
        b.append("</office:automatic-styles><office:master-styles>");
        n = 0;
        for (String name : masters.keySet()) {
            n++;
            b.append("<style:master-page style:name=\"").append(name)
                    .append("\" style:page-layout-name=\"pm").append(n).append("\">")
                    .append(masterHeaders.containsKey(name) ? masterHeaders.get(name) : headerXml)
                    .append("</style:master-page>");
        }
        b.append("</office:master-styles>");
        return b.append("</office:document-styles>").toString();
    }

    private final List<String> listFormats = new ArrayList<String>();
    // list styles kept as markup (picture bullets): the name each is written under, and the markup
    private final Map<OdfFrames.KeptList, String> keptListNames = new HashMap<OdfFrames.KeptList, String>();
    private final StringBuilder keptListXml = new StringBuilder(); //NOPMD AvoidStringBufferField - one writer per save

    // The name a kept list style is written under, writing it the first time it is used. The
    // source name may be one this writer gives its own lists, so it is always renamed.
    private String keptListName(OdfFrames.KeptList k) {
        String name = keptListNames.get(k);
        if (name == null) {
            name = OdfFrames.RENAMED + "L" + (keptListNames.size() + 1);
            keptListNames.put(k, name);
            String xml = k.kept.xml;
            String mark = "style:name=\"";
            int at = xml.indexOf(mark);
            int gt = xml.indexOf('>');
            if (at > 0 && at < gt) {
                int end = xml.indexOf('"', at + mark.length());
                xml = xml.substring(0, at + mark.length()) + name + xml.substring(end);
            }
            kept.write(keptListXml, new OdfFrames.Kept(xml, k.kept.styles, k.kept.parts, k.kept.types));
        }
        return name;
    }

    // The list style a list of this kind and format is written with.
    private String listName(String kind, String format) {
        if (format.length() == 0) {
            return Paragraph.BULLET.equals(kind) ? "L1" : "L2";
        }
        String key = kind + ":" + format;
        int i = listFormats.indexOf(key);
        if (i < 0) {
            i = listFormats.size();
            listFormats.add(key);
        }
        return "LF" + (i + 1);
    }

    private static String odfNumFormat(String format) {
        return Paragraph.FORMAT_LOWER_LETTER.equals(format) ? "a" : Paragraph.FORMAT_UPPER_LETTER.equals(format)
                ? "A" : Paragraph.FORMAT_LOWER_ROMAN.equals(format) ? "i" : Paragraph.FORMAT_UPPER_ROMAN.equals(format)
                ? "I" : Paragraph.FORMAT_NONE.equals(format) ? "" : "1";
    }

    /// Whether `raw` is one of the two list styles every file this writer makes holds, as it
    /// writes them; a reader does not carry those as unused, or each pass would add a copy.
    static boolean ownListStyle(String raw) {
        StringBuilder b = new StringBuilder();
        listStyle(b, "L1", true, "");
        if (b.toString().equals(raw)) {
            return true;
        }
        b.setLength(0);
        listStyle(b, "L2", false, "");
        return b.toString().equals(raw);
    }

    private static void listStyle(StringBuilder b, String name, boolean bullet, String format) {
        String[] bullets = {"\u2022", "\u25e6", "\u25aa"};
        String[] formats = {"1", "a", "i"};
        boolean multi = Paragraph.FORMAT_MULTILEVEL.equals(format);
        b.append("<text:list-style style:name=\"").append(name).append("\">");
        for (int l = 1; l <= 10; l++) {
            if (bullet) {
                b.append("<text:list-level-style-bullet text:level=\"").append(l)
                        .append("\" text:bullet-char=\"");
                DocxWriter.esc(b, format.length() > 0 ? format : bullets[(l - 1) % 3]);
                b.append('"');
            } else {
                b.append("<text:list-level-style-number text:level=\"").append(l)
                        .append(Paragraph.FORMAT_NONE.equals(format) ? "\"" : "\" style:num-suffix=\".\"")
                        .append(" style:num-format=\"")
                        .append(format.length() == 0 ? formats[(l - 1) % 3] : odfNumFormat(format)).append('"');
                if (multi && l > 1) {
                    b.append(" text:display-levels=\"").append(l).append('"');
                }
            }
            b.append("><style:list-level-properties text:list-level-position-and-space-mode=")
                    .append("\"label-alignment\"><style:list-level-label-alignment ")
                    .append("text:label-followed-by=\"listtab\" fo:text-indent=\"-18pt\" ")
                    .append("fo:margin-left=\"").append(18 * l).append("pt\"/>")
                    .append("</style:list-level-properties>")
                    .append(bullet ? "</text:list-level-style-bullet>"
                            : "</text:list-level-style-number>");
        }
        b.append("</text:list-style>");
    }

    /// The internal name of a run's character style, or null when it has none.
    private String charParent(TextStyle s) {
        return s.charStyle.length() == 0 ? null : parentName(s.charStyle);
    }

    private static void textStyle(StringBuilder b, String name, TextStyle s, String parent) {
        b.append("<style:style style:name=\"").append(name).append("\" style:family=\"text\"");
        if (parent != null) {
            b.append(" style:parent-style-name=\"");
            DocxWriter.esc(b, parent);
            b.append('"');
        }
        b.append('>');
        int at = b.length();
        OdfText.textProperties(b, s);
        StringBuilder extra = new StringBuilder();
        if (s.enclose != TextStyle.ENCLOSE_NONE) {
            // ODF has no enclosed characters: kept as an attribute this reader takes back
            extra.append(s.enclose == TextStyle.ENCLOSE_CIRCLE
                    ? " loext:char-enclose=\"circle\"" : " loext:char-enclose=\"square\"");
        }
        // ODF colours are plain RGB, which fo:color already holds resolved; the theme reference
        // rides along so a document saved as ODT and opened again keeps following the theme
        String lang = s.getLanguage();
        if (lang.length() > 0) {
            int dash = lang.indexOf('-');
            extra.append(" fo:language=\"");
            DocxWriter.esc(extra, dash < 0 ? lang : lang.substring(0, dash));
            extra.append("\" fo:country=\"");
            DocxWriter.esc(extra, dash < 0 ? "none" : lang.substring(dash + 1));
            extra.append('"');
        }
        if (s.themeColor.length() > 0) {
            extra.append(" loext:cn1-theme-color=\"");
            DocxWriter.esc(extra, s.themeColor);
            extra.append('"');
        }
        if (s.themeFill.length() > 0) {
            extra.append(" loext:cn1-theme-fill=\"");
            DocxWriter.esc(extra, s.themeFill);
            extra.append('"');
        }
        if (extra.length() > 0) {
            int close = -1;
            for (int i = b.length() - 2; i >= at; i--) {
                if (b.charAt(i) == '/' && b.charAt(i + 1) == '>') {
                    close = i;
                    break;
                }
            }
            if (close >= 0) {
                b.insert(close, extra.toString());
            }
        }
        b.append("</style:style>");
    }

    private String textStyleName(TextStyle s) {
        TextStyle key = s.withLink(null).withRevision(null).withRuby(null);
        String name = textStyles.get(key);
        if (name == null) {
            name = "T" + (textStyles.size() + 1);
            textStyles.put(key, name);
        }
        return name;
    }

    // a style as a \t switch spells it ("Heading 1", "My Style") to the model's id, which
    // Word writes without the spaces
    private static String styleId(String name) {
        StringBuilder b = new StringBuilder();
        for (int i = 0; i < name.length(); i++) {
            if (name.charAt(i) != ' ') {
                b.append(name.charAt(i));
            }
        }
        return b.toString();
    }

    private String parentName(String style) {
        if ("Normal".equals(style)) {
            return "Standard";
        }
        if (style.length() == 8 && style.startsWith("Heading")) {
            char c = style.charAt(7);
            if (c >= '1' && c <= '6') {
                return "Heading_20_" + c;
            }
        }
        if ("Title".equals(style)) {
            return "Title";
        }
        if ("Quote".equals(style)) {
            return "Quotations";
        }
        if ("Code".equals(style)) {
            return "Preformatted_20_Text";
        }
        String name = namedStyles.get(style);
        if (name == null) {
            StringBuilder b = new StringBuilder("U");
            for (int i = 0; i < style.length(); i++) {
                char c = style.charAt(i);
                if (c < 0x80 && Character.isLetterOrDigit(c)) {
                    b.append(c);
                } else {
                    b.append('_').append(Integer.toHexString(c)).append('_');
                }
            }
            name = b.toString();
            namedStyles.put(style, name);
        }
        return name;
    }

    private String paraStyleName(Paragraph p, String master) {
        return paraStyleName(p, master, null);
    }

    /// The automatic style of `p`; `breakKind`, when set, replaces the paragraph's own break
    /// with a break before of that kind, for the continuation after an inline [TextBreak].
    private String paraStyleName(Paragraph p, String master, String breakKind) {
        StringBuilder key = new StringBuilder();
        key.append(" style:parent-style-name=\"");
        DocxWriter.esc(key, parentName(p.style));
        key.append("\"><style:paragraph-properties fo:margin-top=\"").append(pt(p.before))
                .append("\" fo:margin-bottom=\"").append(pt(p.after))
                .append("\" fo:margin-left=\"").append(pt(p.indent))
                .append("\" fo:margin-right=\"").append(pt(p.rightIndent))
                .append("\" fo:text-indent=\"").append(pt(p.firstLine))
                .append("\" fo:line-height=\"").append(Math.round(p.lineSpacing * 100))
                .append("%\" fo:text-align=\"")
                .append(Paragraph.CENTER.equals(p.align) ? "center" : Paragraph.RIGHT.equals(p.align)
                        ? "end" : Paragraph.JUSTIFY.equals(p.align) || Paragraph.DISTRIBUTE.equals(p.align)
                        ? "justify" : "start")
                .append('"');
        if (Paragraph.DISTRIBUTE.equals(p.align)) {
            key.append(" fo:text-align-last=\"justify\"");
        }
        if (p.keepLines) {
            key.append(" fo:keep-together=\"always\"");
        }
        if (!p.widowControl) {
            key.append(" fo:widows=\"0\" fo:orphans=\"0\"");
        }
        if (p.rtl) {
            key.append(" style:writing-mode=\"rl-tb\"");
        } else if (p.ltr) {
            key.append(" style:writing-mode=\"lr-tb\"");
        }
        if (p.shading >= 0) {
            key.append(" fo:background-color=\"#").append(hex6(p.shading)).append('"');
        }
        String[] sides = {"top", "bottom", "left", "right"};
        for (int i = 0; i < 4; i++) {
            if ((p.borders & 1 << i) != 0) {
                key.append(" fo:border-").append(sides[i]).append("=\"").append(pt(p.borderWidth))
                        .append(" solid #").append(hex6(p.borderColor)).append('"');
            }
        }
        if (breakKind != null) {
            key.append(" fo:break-before=\"").append(TextBreak.COLUMN.equals(breakKind)
                    ? "column" : "page").append('"');
        } else if (p.pageBreak) {
            key.append(" fo:break-before=\"page\"");
        } else if (p.columnBreak) {
            key.append(" fo:break-before=\"column\"");
        }
        if (p.keepNext) {
            key.append(" fo:keep-with-next=\"always\"");
        }
        boolean noTabs = p.tabs.isEmpty() && p.odfNoTabs;
        if (p.tabs.isEmpty() && p.dropCapLines <= 0 && !noTabs) {
            key.append("/></style:style>");
        } else {
            key.append('>');
            if (noTabs) {
                // the source cleared the tab stops its style gives
                key.append("<style:tab-stops/>");
            }
            if (p.dropCapLines > 0) {
                // ODF has no margin drop cap; the distance records it, read back as in-margin
                key.append("<style:drop-cap style:lines=\"").append(p.dropCapLines)
                        .append("\" style:length=\"1\"").append(p.dropCapMargin
                        ? " style:distance=\"-0.001in\"" : "").append("/>");
            }
        }
        if (p.tabs.isEmpty() && (p.dropCapLines > 0 || noTabs)) {
            key.append("</style:paragraph-properties></style:style>");
        } else if (!p.tabs.isEmpty()) {
            key.append("<style:tab-stops>");
            for (TabStop t : p.tabs) {
                key.append("<style:tab-stop style:position=\"").append(pt(t.position))
                        .append("\" style:type=\"").append(TabStop.DECIMAL.equals(t.alignment)
                        ? "char" : t.alignment).append('"');
                if (TabStop.DECIMAL.equals(t.alignment)) {
                    key.append(" style:char=\".\"");
                }
                if (t.leader != 0) {
                    key.append(" style:leader-style=\"").append(t.leader == '.' ? "dotted"
                            : "solid").append("\" style:leader-text=\"").append(t.leader)
                            .append('"');
                }
                key.append("/>");
            }
            key.append("</style:tab-stops></style:paragraph-properties></style:style>");
        }
        if (p.odfNoImage) {
            // the source said "no background picture" outright
            String close = "</style:paragraph-properties>";
            int at = key.indexOf(close);
            if (at >= 0) {
                key.insert(at, "<style:background-image/>");
            } else {
                key.setLength(key.length() - "/></style:style>".length());
                key.append("><style:background-image/>").append(close).append("</style:style>");
            }
        }
        String keptFill = p.keptOdfFill();
        if (keptFill != null) {
            // the source's own area, while the shading is unedited
            key.insert(key.length() - "</style:style>".length(), keptFill);
        } else if (p.shading >= 0) {
            // LibreOffice reads a paragraph's area from its fill; fo:background-color alone is
            // the legacy spelling it keeps for older consumers
            key.insert(key.length() - "</style:style>".length(),
                    "<loext:graphic-properties draw:fill=\"solid\" draw:fill-color=\"#"
                    + hex6(p.shading) + "\"/>");
        }
        String keptText = p.keptOdfMarkText();
        if (keptText != null) {
            // an empty paragraph's own character formatting, which no run carries
            key.insert(key.length() - "</style:style>".length(), keptText);
        }
        if (master != null) {
            key.insert(0, " style:master-page-name=\"" + master + "\"");
        }
        if (p.outlineLevel > 0 && !p.isHeading()) {
            key.insert(0, " style:default-outline-level=\"" + p.outlineLevel + "\"");
        }
        String k = key.toString();
        String name = null;
        for (Map.Entry<String, String> e : paraStyles.entrySet()) {
            if (e.getKey().equals(k)) {
                // the value opens with <style:style style:name=" -- 25 characters
                int from = "<style:style style:name=\"".length();
                name = e.getValue().substring(from, e.getValue().indexOf('"', from));
                break;
            }
        }
        if (name == null) {
            name = "P" + (paraStyles.size() + 1);
            paraStyles.put(k, "<style:style style:name=\"" + name
                    + "\" style:family=\"paragraph\"" + k);
        }
        return name;
    }

    // ------------------------------------------------------------------ blocks

    private static List<Block> paragraphsOnly(List<Block> list) {
        List<Block> out = new ArrayList<Block>();
        for (Block blk : list) {
            if (blk instanceof Table) {
                Table t = (Table) blk;
                for (int r = 0; r < t.rows(); r++) {
                    for (int c = 0; c < t.columns(); c++) {
                        if (!t.covered(r, c)) {
                            out.addAll(paragraphsOnly(t.cell(r, c)));
                        }
                    }
                }
            } else {
                out.add(blk);
            }
        }
        return out;
    }

    // the names of the linked text-box chains: chain name -> their boxes' places
    private Map<String, Set<Integer>> chains;

    private String chainName(String chain, int seq) {
        if (chains == null) {
            chainHas(chain, seq);
        }
        int k = 0;
        for (String c : chains.keySet()) {
            if (c.equals(chain)) {
                break;
            }
            k++;
        }
        return "Chain" + k + "." + seq;
    }

    private boolean chainHas(String chain, int seq) {
        if (chains == null) {
            chains = new LinkedHashMap<String, Set<Integer>>();
            collectChains(doc.blocks, 0);
        }
        Set<Integer> places = chains.get(chain);
        return places != null && places.contains(Integer.valueOf(seq));
    }

    private void collectChains(List<Block> list, int depth) {
        if (list == null || depth > 32) {
            return;
        }
        for (Block blk : list) {
            if (blk instanceof Paragraph) {
                RichText t = ((Paragraph) blk).text;
                for (int i = 0; i < t.runCount(); i++) {
                    Inline o = t.runObject(i);
                    if (o instanceof Picture) {
                        collectChain((Picture) o, depth);
                    }
                }
            } else if (blk instanceof Table) {
                Table t = (Table) blk;
                for (int r = 0; r < t.rows(); r++) {
                    for (int c = 0; c < t.columns(); c++) {
                        collectChains(t.cell(r, c), depth + 1);
                    }
                }
            } else if (blk instanceof Picture) {
                collectChain((Picture) blk, depth);
            }
        }
    }

    private void collectChain(Picture p, int depth) {
        DrawingShape d = p.shape;
        if (d == null) {
            return;
        }
        if (d.chain() != null) {
            Set<Integer> places = chains.get(d.chain());
            if (places == null) {
                places = new HashSet<Integer>();
                chains.put(d.chain(), places);
            }
            places.add(Integer.valueOf(d.chainSequence()));
        }
        collectChains(d.content(), depth + 1);
    }

    /// Writes blocks that are not the body's own: a note's, a cell's, a text box's or a
    /// header's. A section kept from OpenDocument inside one (a bibliography in an endnote, a
    /// section in a cell) is written back as it was read; a page section cannot occur there.
    private void blocks(StringBuilder b, List<Block> list) {
        int from = 0;
        int nested = 0;
        boolean inSection = false;
        String end = "</text:section>";
        for (int i = 0; i < list.size(); i++) {
            Block block = list.get(i);
            if (!(block instanceof SectionBreak)) {
                continue;
            }
            flatBlocks(b, list.subList(from, i));
            from = i + 1;
            OdfFrames.Kept k = ((SectionBreak) block).odfSection;
            if (k == null || ((SectionBreak) block).newPage) {
                continue;
            }
            if (k.xml.startsWith(OdtReader.NESTED)) {
                if (k.xml.length() > OdtReader.NESTED.length()) {
                    kept.write(b, new OdfFrames.Kept(k.xml.substring(OdtReader.NESTED.length()),
                            k.styles, k.parts, k.types));
                    nested++;
                } else if (nested > 0) {
                    b.append("</text:section>");
                    nested--;
                }
                continue;
            }
            for (; nested > 0; nested--) {
                b.append("</text:section>");
            }
            if (inSection) {
                b.append(end);
                end = "</text:section>";
                inSection = false;
            }
            if (k.xml.startsWith(OdtReader.INDEX_REST)) {
                end = indexEnd(k.xml.substring(OdtReader.INDEX_REST.length()));
                inSection = true;
            } else if (k.xml.length() > 0) {
                kept.write(b, k);
                sectionSource(b, (SectionBreak) block);
                end = indexEnd(k.xml);
                inSection = true;
            }
        }
        flatBlocks(b, from == 0 ? list : list.subList(from, list.size()));
        for (; nested > 0; nested--) {
            b.append("</text:section>");
        }
        if (inSection) {
            b.append(end);
        }
    }

    private void flatBlocks(StringBuilder b, List<Block> list) {
        // open lists, one entry per level: the kind of the list at that level
        List<String> open = new ArrayList<String>();
        // per open level, the item element: list-item or list-header
        List<String> items = new ArrayList<String>();
        // a table of contents made here, open over the blocks up to and including tocLast
        Block tocLast = null;
        Block prev = null;
        for (int bi = 0; bi < list.size(); bi++) {
            Block block = list.get(bi);
            Paragraph p = block instanceof Paragraph ? (Paragraph) block : null;
            if (tocLast != null && prev == tocLast) { //NOPMD CompareObjectsWithEquals - the same block
                closeLists(b, open, items, 0);
                b.append("</text:index-body></text:table-of-content>");
                tocLast = null;
            }
            prev = block;
            FieldMark toc = p == null || tocLast != null ? null : TableOfContents.tocBegin(p);
            if (toc != null && toc.odfXml == null) {
                int end = TableOfContents.endOf(list, bi);
                if (end >= 0 && !tracked(list, bi, end)) {
                    closeLists(b, open, items, 0);
                    tocOpen(b, toc, list.get(end));
                    tocLast = list.get(end);
                }
            }
            boolean listed = p != null && !Paragraph.NO_LIST.equals(p.list);
            if (!listed) {
                closeLists(b, open, items, 0);
            } else {
                int level = p.listLevel;
                closeLists(b, open, items, level + 1);
                OdfFrames.KeptList kl = p.odfList != null
                        && p.odfList.matches(p.list, p.listFormat, level) ? p.odfList : null;
                String keptName = kl == null ? null : keptListName(kl);
                String key = (keptName == null ? "" : keptName + "#") + p.list + ":" + p.listFormat;
                if (open.size() == level + 1 && (!open.get(level).equals(key)
                        || p.listStart > 0)) {
                    closeLists(b, open, items, level);
                }
                String item = p.listHeader ? "text:list-header" : "text:list-item";
                if (open.size() == level + 1) {
                    b.append("</").append(items.get(level)).append("><").append(item).append('>');
                    items.set(level, item);
                } else {
                    while (open.size() <= level) {
                        boolean last = open.size() == level;
                        String kind = last ? p.list : Paragraph.BULLET;
                        b.append("<text:list text:style-name=\"")
                                .append(keptName != null ? keptName
                                        : listName(kind, last ? p.listFormat : "")).append('"');
                        if (last && Paragraph.NUMBERED.equals(kind) && p.listStart == 0) {
                            b.append(" text:continue-numbering=\"true\"");
                        }
                        String opened = last ? item : "text:list-item";
                        b.append("><").append(opened);
                        if (last && p.listStart > 0 && !p.listHeader) {
                            b.append(" text:start-value=\"").append(p.listStart).append('"');
                        }
                        b.append('>');
                        open.add(last ? key : kind + ":");
                        items.add(opened);
                    }
                }
            }
            if (p != null) {
                paragraph(b, p);
            } else if (block instanceof Table) {
                table(b, (Table) block);
            } else if (block instanceof Picture && ((Picture) block).odfKept != null
                    && ((Picture) block).odfKept.xml.indexOf("text:anchor-type=\"page\"") >= 0) {
                kept.write(b, ((Picture) block).odfKept);
            } else if (block instanceof Picture) {
                int at = b.length();
                paragraph(b, new Paragraph(block.id() + "-p", RichText.of((Picture) block,
                        TextStyle.DEFAULT)));
                // marked so our reader makes it a picture block again; any other paragraph
                // holding only a picture stays a paragraph
                if (b.length() > at + 7 && b.indexOf("<text:p", at) == at) {
                    b.insert(at + 7, " cn1:picture-block=\"true\"");
                }
            }
        }
        closeLists(b, open, items, 0);
        if (tocLast != null) {
            b.append("</text:index-body></text:table-of-content>");
        }
    }

    // whether blocks carry tracked changes: an index body cannot hold a change region that
    // runs past it, so such a table stays as its field marks around plain paragraphs
    private static boolean tracked(List<Block> list, int from, int to) {
        for (int i = from; i <= to; i++) {
            Block b = list.get(i);
            if (!(b instanceof Paragraph)) {
                return true;
            }
            Paragraph p = (Paragraph) b;
            for (int r = 0; r < p.text.runCount(); r++) {
                if (p.text.runStyle(r).revision != null) {
                    return true;
                }
            }
        }
        return false;
    }

    // opens a text:table-of-content for a TOC field made here: its source from the switches
    // OpenDocument has (the outline levels, explicit levels, links) and the whole instruction
    // in cn1:instruction so a read gives the same field back; the marks write nothing
    private void tocOpen(StringBuilder b, FieldMark begin, Block last) {
        TableOfContents t = TableOfContents.parse(begin.instruction);
        tocMarks.add(begin);
        if (last instanceof Paragraph) {
            RichText rt = ((Paragraph) last).text;
            for (int r = 0; r < rt.runCount(); r++) {
                Inline o = rt.runObject(r);
                if (o instanceof FieldMark && !((FieldMark) o).isBegin()) {
                    tocMarks.add((FieldMark) o);
                }
            }
        }
        int levels = t.getToLevel() > 0 ? t.getToLevel() : 10;
        b.append("<text:table-of-content text:name=\"Table of Contents").append(++tocCount)
                .append("\" text:protected=\"true\"><text:table-of-content-source text:outline-level=\"")
                .append(levels).append("\" text:use-index-marks=\"false\"");
        if (t.isOutlineLevels()) {
            b.append(" text:use-outline-level=\"true\"");
        }
        if (t.getStyleCount() > 0) {
            b.append(" text:use-index-source-styles=\"true\"");
        }
        attribute(b, "cn1:instruction", begin.instruction);
        b.append("><text:index-title-template/>");
        for (int lv = 1; lv <= levels && lv <= 10; lv++) {
            b.append("<text:table-of-content-entry-template text:outline-level=\"").append(lv)
                    .append("\" text:style-name=\"Contents_20_").append(lv).append("\">");
            if (t.isHyperlinks()) {
                b.append("<text:index-entry-link-start/>");
            }
            b.append("<text:index-entry-text/>");
            if (!t.omitsPageNumber(lv)) {
                if (t.getSeparator() == null) {
                    b.append("<text:index-entry-tab-stop style:type=\"right\" style:leader-char=\".\"/>");
                } else {
                    b.append("<text:index-entry-span>");
                    DocxWriter.esc(b, t.getSeparator());
                    b.append("</text:index-entry-span>");
                }
                b.append("<text:index-entry-page-number/>");
            }
            if (t.isHyperlinks()) {
                b.append("<text:index-entry-link-end/>");
            }
            b.append("</text:table-of-content-entry-template>");
        }
        // the \t style list: one text:index-source-styles per level, after the templates
        for (int lv = 1; lv <= 10; lv++) {
            boolean open = false;
            for (int i = 0; i < t.getStyleCount(); i++) {
                if (t.getStyleLevel(i) != lv) {
                    continue;
                }
                if (!open) {
                    b.append("<text:index-source-styles text:outline-level=\"").append(lv).append("\">");
                    open = true;
                }
                b.append("<text:index-source-style text:style-name=\"")
                        .append(parentName(styleId(t.getStyle(i)))).append("\"/>");
            }
            if (open) {
                b.append("</text:index-source-styles>");
            }
        }
        b.append("</text:table-of-content-source><text:index-body>");
    }

    private static void closeLists(StringBuilder b, List<String> open, List<String> items,
            int keep) {
        while (open.size() > keep) {
            b.append("</").append(items.remove(items.size() - 1)).append("></text:list>");
            open.remove(open.size() - 1);
        }
    }

    /// The end tags that close a kept start: a table of contents or other index is kept as its
    /// start tag, its source and the start of its body, so its end closes both.
    private static String indexEnd(String head) {
        if (head.endsWith(">") && head.lastIndexOf("<text:index-title") > head.lastIndexOf("<text:index-body")
                && head.lastIndexOf("<text:index-body") >= 0) {
            // a kept index start that ends opening its title: the title closes alone
            return "</text:index-title>";
        }
        if (head.startsWith("<text:section")) {
            return "</text:section>";
        }
        int sp = head.indexOf(' ');
        int gt = head.indexOf('>');
        int end = sp > 0 && sp < gt ? sp : gt;
        return "</text:index-body></" + head.substring(1, end) + ">";
    }

    private static String hex6(int rgb) {
        String h = Integer.toHexString(rgb & 0xffffff);
        while (h.length() < 6) {
            h = "0" + h;
        }
        return h;
    }

    private void paragraph(StringBuilder b, Paragraph p) {
        // a custom style with an outline level is a text:h too, keeping its own style name
        int heading = p.style.length() == 8 && p.style.startsWith("Heading")
                ? p.headingLevel() : p.outlineLevel > 0 && !p.isHeading() && !"Normal".equals(p.style)
                && !"Quote".equals(p.style) && !"Code".equals(p.style) ? p.outlineLevel : 0;
        String element = heading > 0 ? "text:h" : "text:p";
        String master = pendingMaster;
        pendingMaster = null;
        b.append('<').append(element).append(" text:style-name=\"").append(paraStyleName(p,
                master)).append('"');
        if (heading > 0) {
            b.append(" text:outline-level=\"").append(heading).append('"');
        }
        b.append('>');
        lastSpace = true;
        for (String n : p.bookmarks) {
            boolean mark = referenceMark(n);
            b.append(pointBookmark(n) ? (mark ? "<text:reference-mark" : "<text:bookmark")
                    : mark ? "<text:reference-mark-start" : "<text:bookmark-start");
            attribute(b, "text:name", n);
            b.append("/>");
        }
        Map<Integer, StringBuilder> anchors = anchors(p.id);
        RichText t = p.text;
        int offset = 0;
        for (int i = 0; i < t.runCount(); i++) {
            String s = t.runText(i);
            TextStyle style = t.runStyle(i);
            Inline object = t.runObject(i);
            int start = 0;
            while (start < s.length()) {
                StringBuilder a = anchors.remove(Integer.valueOf(offset + start));
                if (a != null) {
                    b.append(a);
                }
                int end = s.length();
                for (Integer k : anchors.keySet()) {
                    int rel = k.intValue() - offset;
                    if (rel > start && rel < end) {
                        end = rel;
                    }
                }
                if (object instanceof TextBreak) {
                    // ODF breaks only between paragraphs: close this one and continue the text
                    // in a paragraph with the same properties that breaks before itself
                    b.append("</").append(element).append('>');
                    b.append('<').append(element).append(" text:style-name=\"")
                            .append(paraStyleName(p, null, ((TextBreak) object).kind)).append('"');
                    if (heading > 0) {
                        b.append(" text:outline-level=\"").append(heading).append('"');
                    }
                    b.append('>');
                    lastSpace = true;
                } else if (object != null && style.revision != null && style.revision.isDeletion()) {
                    // a deleted field, field mark or note goes inside its deletion region, as
                    // itself, beside the deleted text around it
                    StringBuilder inner = new StringBuilder();
                    inline(inner, object, style.withRevision(null));
                    deleted(b, style.revision, inner.toString(), true);
                } else if (object != null) {
                    // an inserted field or picture is wrapped in its change marks, as text is
                    String change = style.revision == null || style.revision.isDeletion() ? null
                            : change(style.revision, null);
                    if (change != null) {
                        b.append("<text:change-start text:change-id=\"").append(change).append("\"/>");
                    }
                    inline(b, object, change == null ? style : style.withRevision(null));
                    if (change != null) {
                        b.append("<text:change-end text:change-id=\"").append(change).append("\"/>");
                    }
                } else {
                    span(b, s.substring(start, end), style);
                }
                start = end;
            }
            offset += s.length();
        }
        for (StringBuilder rest : anchors.values()) {
            b.append(rest);
        }
        for (String n : p.bookmarks) {
            if (pointBookmark(n)) {
                continue;
            }
            b.append(referenceMark(n) ? "<text:reference-mark-end" : "<text:bookmark-end");
            attribute(b, "text:name", n);
            b.append("/>");
        }
        b.append("</").append(element).append('>');
    }

    /// Writes the reference fields ODF has elements for: a citation as a bibliography mark
    /// carrying its source, a caption number as a sequence, an index entry as an index mark.
    /// Word fields ODF has no element for go in a `text:meta` holding the instruction.
    private boolean referenceField(StringBuilder b, Field f, TextStyle style) {
        String type = f.type();
        if (!"CITATION".equals(type) && !"SEQ".equals(type) && !"XE".equals(type)
                && !"TA".equals(type) && !"INDEX".equals(type) && !"TOA".equals(type)
                && !"BIBLIOGRAPHY".equals(type)) {
            return false;
        }
        String arg = fieldArgument(f.instruction);
        b.append("<text:span text:style-name=\"").append(textStyleName(style)).append("\">");
        if ("CITATION".equals(type)) {
            Source src = doc.source(arg);
            b.append("<text:bibliography-mark text:identifier=\"");
            DocxWriter.esc(b, arg);
            b.append("\" text:bibliography-type=\"")
                    .append(src == null ? "book" : bibliographyType(src.type)).append('"');
            if (src != null) {
                attribute(b, "text:author", src.author);
                attribute(b, "text:title", src.title);
                attribute(b, "text:year", src.year);
                attribute(b, "text:publisher", src.publisher);
                attribute(b, "text:url", src.url);
            }
            cn1Instruction(b, f);
            b.append('>');
            DocxWriter.esc(b, f.result);
            b.append("</text:bibliography-mark>");
        } else if ("SEQ".equals(type)) {
            if (f.odfAttributes != null && arg.equals(odfAttribute(f.odfAttributes, "text:name"))) {
                // the sequence as read, with its format and the name its references use
                b.append("<text:sequence").append(f.odfAttributes);
            } else {
                b.append("<text:sequence text:name=\"");
                DocxWriter.esc(b, arg);
                b.append("\" style:num-format=\"1\"");
            }
            cn1Instruction(b, f);
            b.append('>');
            DocxWriter.esc(b, f.result);
            b.append("</text:sequence>");
        } else if ("XE".equals(type)) {
            b.append("<text:alphabetical-index-mark text:string-value=\"");
            DocxWriter.esc(b, arg);
            b.append('"');
            cn1Instruction(b, f);
            b.append("/>");
        } else {
            b.append("<text:meta");
            cn1Instruction(b, f);
            b.append('>');
            DocxWriter.esc(b, f.result);
            b.append("</text:meta>");
        }
        b.append("</text:span>");
        return true;
    }

    // the ids of the index ranges whose start this writer wrote, so an end is written only
    // after its start: a start edited into a plain index entry leaves its end unwritten
    private final Set<String> indexRanges = new HashSet<String>();

    /// Whether field `f`, kept as the OpenDocument element it was read from, is written; an
    /// index range's end is written only when its start was.
    /// The `text:label` entries of a list field, from the list entries and the selection of
    /// its Word form data (`formData`, escaped as written), so the list both formats show is
    /// one list.
    /// `s` escaped, every space after the first of a run (and a leading one) a `text:s`, every
    /// tab a `text:tab`, so the text of a `text:meta` reads back as it was.
    static void metaText(StringBuilder b, String s) {
        boolean space = true;
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            if (c == ' ') {
                b.append(space ? "<text:s/>" : " ");
                space = true;
            } else if (c == '\t') {
                b.append("<text:tab/>");
                space = false;
            } else {
                DocxWriter.esc(b, String.valueOf(c));
                space = false;
            }
        }
    }

    static void dropDownLabels(StringBuilder b, String formData) {
        if (formData == null) {
            return;
        }
        int selected = -1;
        String key = "<w:result w:val=\"";
        int r = formData.indexOf(key);
        if (r >= 0) {
            int end = formData.indexOf('"', r + key.length());
            try {
                selected = Integer.parseInt(formData.substring(r + key.length(), end));
            } catch (NumberFormatException e) {
                selected = -1;
            }
        }
        key = "<w:listEntry w:val=\"";
        int index = 0;
        for (int at = formData.indexOf(key); at >= 0; at = formData.indexOf(key, at + 1)) {
            int end = formData.indexOf('"', at + key.length());
            if (end < 0) {
                break;
            }
            b.append("<text:label text:value=\"").append(formData.substring(at + key.length(), end));
            if (index == selected) {
                b.append("\" text:current-selected=\"true");
            }
            b.append("\"/>");
            index++;
        }
    }

    private boolean keepOdfMark(Field f) {
        boolean toc = "toc-mark-start".equals(f.odfElement) || "toc-mark-end".equals(f.odfElement);
        boolean start = "alphabetical-index-mark-start".equals(f.odfElement)
                || "toc-mark-start".equals(f.odfElement);
        if (!start && !toc && !"alphabetical-index-mark-end".equals(f.odfElement)) {
            return true;
        }
        // a range end is written only after its start; toc ranges are keyed apart, since the
        // two kinds of mark number their ids independently
        String id = (toc ? "toc:" : "")
                + OdfFrames.attr(f.odfAttributes == null ? "" : f.odfAttributes, "text:id");
        if (start) {
            indexRanges.add(id);
            return true;
        }
        return indexRanges.contains(id);
    }

    // point field marks (check boxes) written for a Word begin mark, whose end writes nothing
    private int pointMarks;

    private static boolean isFormField(String type) {
        return "FORMTEXT".equals(type) || "FORMCHECKBOX".equals(type) || "FORMDROPDOWN".equals(type);
    }

    /// Writes one end of a field mark: the markup it was read with, or one built from the Word
    /// field it stands for -- a form field by its type and form data, any other field as
    /// LibreOffice keeps a field it does not handle, by its code.
    private void fieldMark(StringBuilder b, FieldMark m) {
        if (tocMarks.contains(m)) {
            // the marks of a table of contents written as text:table-of-content
            return;
        }
        if (m.span != null) {
            // a Word field whose code runs over two paragraphs: OpenDocument has no such
            // mark, so its result stays as the plain text the paragraphs hold
            return;
        }
        if (m.odfXml != null) {
            b.append(m.odfXml);
            return;
        }
        if (!m.isBegin()) {
            if (pointMarks > 0) {
                pointMarks--;
            } else {
                b.append("<field:fieldmark-end/>");
            }
            return;
        }
        String type = new Field(m.instruction, "", false).type();
        String data = m.formData == null ? "" : m.formData;
        boolean box = "FORMCHECKBOX".equals(type);
        String name = ffValue(data, "w:name");
        b.append(box ? "<field:fieldmark" : "<field:fieldmark-start");
        attribute(b, "text:name", name.length() > 0 ? name : "__Fieldmark__" + (++fieldMarkCount));
        b.append(" field:type=\"vnd.oasis.opendocument.field.")
                .append(isFormField(type) ? type : "UNHANDLED").append("\">");
        if (box) {
            pointMarks++;
            fieldParam(b, "Checkbox_Name", name);
            fieldParam(b, "Checkbox_HelpText", ffValue(data, "w:helpText"));
            boolean on = data.indexOf("<w:checked/>") >= 0 || data.indexOf("<w:checked w:val=\"1\"") >= 0
                    || data.indexOf("<w:checked w:val=\"true\"") >= 0
                    || data.indexOf("<w:checked") < 0 && data.indexOf("<w:default w:val=\"1\"") >= 0;
            fieldParam(b, "Checkbox_Checked", on ? "true" : "false");
            b.append("</field:fieldmark>");
            return;
        }
        if (isFormField(type)) {
            fieldParam(b, "Name", name);
            fieldParam(b, "Description", ffValue(data, "w:helpText"));
            if ("FORMDROPDOWN".equals(type)) {
                int at = data.indexOf("<w:listEntry ");
                while (at >= 0) {
                    b.append("<field:param field:name=\"Dropdown_ListEntry\" field:value=\"")
                            .append(ffValue(data.substring(at), "w:listEntry")).append("\"/>");
                    at = data.indexOf("<w:listEntry ", at + 1);
                }
                String sel = ffValue(data, "w:result");
                if (sel.length() > 0) {
                    fieldParam(b, "Dropdown_Selected", sel);
                }
            }
        } else {
            b.append("<field:param field:name=\"vnd.oasis.opendocument.field.code\" field:value=\"");
            DocxWriter.esc(b, m.instruction);
            b.append("\"/>");
        }
        b.append("</field:fieldmark-start>");
    }

    private int fieldMarkCount;
    // the table of contents marks written as text:table-of-content, and how many were
    private final Set<FieldMark> tocMarks = new HashSet<FieldMark>();
    private int tocCount;

    /// A field held whole as a field mark around its result, marked `cn1:whole` so our reader
    /// makes it the one field again rather than two marks around text.
    private void wholeField(StringBuilder b, Field f, TextStyle style) {
        int at = b.length();
        fieldMark(b, new FieldMark(f.instruction, f.locked, f.docxFormData));
        int tag = b.indexOf("<field:fieldmark", at);
        if (tag >= 0) {
            int end = tag + "<field:fieldmark".length();
            if (b.indexOf("-start", end) == end) {
                end += "-start".length();
            }
            b.insert(end, " cn1:whole=\"true\"");
        }
        span(b, f.result == null ? "" : f.result, style);
        fieldMark(b, new FieldMark(null, false, null));
        lastSpace = false;
    }

    // a parameter whose value is already escaped markup
    private static void fieldParam(StringBuilder b, String name, String escaped) {
        b.append("<field:param field:name=\"").append(name).append("\" field:value=\"").append(escaped)
                .append("\"/>");
    }

    /// The w:val of the first `element` in Word form field data, still escaped; empty when none.
    private static String ffValue(String data, String element) {
        int at = data.indexOf("<" + element + " ");
        if (at < 0) {
            return "";
        }
        int end = data.indexOf('>', at);
        int v = data.indexOf("w:val=\"", at);
        if (v < 0 || end < 0 || v > end) {
            return "";
        }
        int q = data.indexOf('"', v + 7);
        return q < 0 ? "" : data.substring(v + 7, q);
    }

    private static void cn1Instruction(StringBuilder b, Field f) {
        b.append(" cn1:instruction=\"");
        DocxWriter.esc(b, f.instruction);
        b.append('"');
    }

    /// The value of attribute `name` in attribute markup as written, still escaped; null when
    /// absent.
    static String odfAttribute(String attrs, String name) {
        String key = " " + name + "=\"";
        int at = attrs.indexOf(key);
        if (at < 0) {
            return null;
        }
        int q = attrs.indexOf('"', at + key.length());
        return q < 0 ? null : attrs.substring(at + key.length(), q);
    }

    private static String nonNull(String s) {
        return s == null ? "" : s;
    }

    private static void attribute(StringBuilder b, String name, String value) {
        if (value.length() > 0) {
            b.append(' ').append(name).append("=\"");
            DocxWriter.esc(b, value);
            b.append('"');
        }
    }

    private static String bibliographyType(String type) {
        if (Source.ARTICLE.equals(type)) {
            return "article";
        }
        if (Source.WEB.equals(type)) {
            return "www";
        }
        return Source.CASE.equals(type) ? "custom1" : "book";
    }

    /// The first argument of a field instruction, unquoted: the tag of `CITATION tag`, the
    /// name of `SEQ Figure`, the term of `XE "term"`.
    static String fieldArgument(String instruction) {
        int i = 0;
        int n = instruction.length();
        while (i < n && instruction.charAt(i) > ' ') {
            i++;
        }
        while (i < n && instruction.charAt(i) <= ' ') {
            i++;
        }
        if (i < n && instruction.charAt(i) == '"') {
            int end = instruction.indexOf('"', i + 1);
            return end < 0 ? instruction.substring(i + 1) : instruction.substring(i + 1, end);
        }
        int start = i;
        while (i < n && instruction.charAt(i) > ' ') {
            i++;
        }
        return instruction.substring(start, i);
    }

    private Map<Integer, StringBuilder> anchors(String paragraphId) {
        Map<Integer, StringBuilder> out = new LinkedHashMap<Integer, StringBuilder>();
        int n = 0;
        // the change region the previous comment closed, so comments one insertion added
        // together share a region again
        StringBuilder lastMarker = null;
        Revision lastRevision = null;
        String lastChange = null;
        for (Comment c : doc.comments) {
            n++;
            String name = "__Annotation__" + n;
            boolean ranged = c.odfRanged || !(c.startId.equals(c.endId) && c.start == c.end);
            if (paragraphId.equals(c.startId)) {
                StringBuilder a = marker(out, c.start);
                String change = null;
                if (c.revision != null && Revision.INSERT.equals(c.revision.kind)) {
                    // a tracked insertion of the comment alone: a change region around it
                    String close = lastChange == null ? null
                            : "<text:change-end text:change-id=\"" + lastChange + "\"/>";
                    if (a == lastMarker && c.revision.equals(lastRevision) //NOPMD CompareObjectsWithEquals - the same marker buffer
                            && a.length() >= close.length()
                            && a.substring(a.length() - close.length()).equals(close)) {
                        a.setLength(a.length() - close.length());
                        change = lastChange;
                    } else {
                        change = change(c.revision, null);
                        a.append("<text:change-start text:change-id=\"").append(change)
                                .append("\"/>");
                    }
                }
                a.append("<office:annotation");
                // every annotation is named, so a reply can name its parent as LibreOffice does
                a.append(" office:name=\"").append(name).append('"');
                if (c.parentId != null) {
                    int parent = 0;
                    for (int k = 0; k < doc.comments.size(); k++) {
                        if (doc.comments.get(k).id.equals(c.parentId)) {
                            parent = k + 1;
                        }
                    }
                    if (parent > 0) {
                        a.append(" loext:parent-name=\"__Annotation__").append(parent).append('"');
                    }
                }
                if (c.resolved) {
                    a.append(" loext:resolved=\"true\"");
                }
                a.append('>');
                if (c.author != null) {
                    a.append("<dc:creator>");
                    DocxWriter.esc(a, c.author);
                    a.append("</dc:creator>");
                }
                if (c.date != null) {
                    a.append("<dc:date>");
                    DocxWriter.esc(a, c.date);
                    a.append("</dc:date>");
                }
                String text = c.text == null ? "" : c.text;
                Object[] read = doc.odtCommentBodies == null ? null : doc.odtCommentBodies.get(c.id);
                int from = 0;
                if (read != null && text.equals(read[0]) && read[1] instanceof OdfFrames.Kept) {
                    // unedited: its paragraphs as read, with their styles, links and lists
                    kept.write(a, (OdfFrames.Kept) read[1]);
                    from = -1;
                }
                while (from >= 0) {
                    int nl = text.indexOf('\n', from);
                    a.append("<text:p>");
                    DocxWriter.esc(a, nl < 0 ? text.substring(from) : text.substring(from, nl));
                    a.append("</text:p>");
                    if (nl < 0) {
                        break;
                    }
                    from = nl + 1;
                }
                a.append("</office:annotation>");
                if (change != null) {
                    a.append("<text:change-end text:change-id=\"").append(change).append("\"/>");
                    lastMarker = a;
                    lastRevision = c.revision;
                    lastChange = change;
                }
            }
            if (ranged && paragraphId.equals(c.endId)) {
                marker(out, c.end).append("<office:annotation-end office:name=\"").append(name)
                        .append("\"/>");
            }
        }
        return out;
    }

    // the deletion region written last, which deleted content right after it joins
    private StringBuilder mergeTarget; //NOPMD AvoidStringBufferField - the builder a deletion was written into, compared by identity
    private Revision mergeRevision;
    private int mergeEnd;
    private int mergeAt;
    private boolean mergeObject;

    /// Writes deleted markup `inner` (paragraph content) as a deletion of `r` at the end of
    /// `b`. Content deleted by the same revision right after a deletion joins its region, so a
    /// deletion of text and a field is one region again, as it was read.
    private void deleted(StringBuilder b, Revision r, String inner, boolean object) {
        // deleted text beside deleted text stays a region per run, which keeps each run apart
        // the same builder and the same revision object: identity is the point
        if (mergeTarget == b && mergeRevision == r && mergeEnd == b.length() //NOPMD CompareObjectsWithEquals - identity
                && (object || mergeObject)) {
            changes.insert(mergeAt, inner);
            mergeAt += inner.length();
            mergeObject = object;
            return;
        }
        String id = "ct" + ++changeCount;
        changes.append("<text:changed-region text:id=\"").append(id).append("\"><text:deletion>")
                .append("<office:change-info><dc:creator>");
        DocxWriter.esc(changes, r.author == null ? "" : r.author);
        changes.append("</dc:creator><dc:date>");
        DocxWriter.esc(changes, r.date == null ? "1970-01-01T00:00:00" : r.date);
        changes.append("</dc:date></office:change-info><text:p>").append(inner);
        int at = changes.length();
        changes.append("</text:p></text:deletion></text:changed-region>");
        b.append("<text:change text:change-id=\"").append(id).append("\"/>");
        mergeTarget = b;
        mergeRevision = r;
        mergeEnd = b.length();
        mergeAt = at;
        mergeObject = object;
    }

    private static StringBuilder marker(Map<Integer, StringBuilder> m, int offset) {
        Integer k = Integer.valueOf(Math.max(0, offset));
        StringBuilder b = m.get(k);
        if (b == null) {
            b = new StringBuilder();
            m.put(k, b);
        }
        return b;
    }

    private String change(Revision r, String deletedText) {
        return change(r, deletedText, null);
    }

    /// Whether `r` is a tracked formatting change, which ODF records as a format-change region
    /// around text that stays, never as an insertion.
    private static boolean formatChange(Revision r) {
        return Revision.PROPERTY_CHANGE.equals(r.kind);
    }

    /// Records a changed region; deleted text that was a link keeps its link.
    private String change(Revision r, String deletedText, String link) {
        String id = "ct" + ++changeCount;
        changes.append("<text:changed-region text:id=\"").append(id).append("\">")
                .append(r.isDeletion() ? "<text:deletion>" : formatChange(r) ? "<text:format-change>"
                        : "<text:insertion>")
                .append("<office:change-info><dc:creator>");
        DocxWriter.esc(changes, r.author == null ? "" : r.author);
        changes.append("</dc:creator><dc:date>");
        DocxWriter.esc(changes, r.date == null ? "1970-01-01T00:00:00" : r.date);
        changes.append("</dc:date></office:change-info>");
        OdfFrames.Kept whole = r.isDeletion() && doc.odtDeletionMarkup != null
                && (link == null || link.length() == 0) && deletedText != null
                ? doc.odtDeletionMarkup.get(deletedText) : null;
        if (whole != null) {
            // the deleted paragraphs and lists as read, while the deleted text is unchanged
            kept.write(changes, whole);
            changes.append("</text:deletion>");
        } else if (r.isDeletion()) {
            changes.append("<text:p>");
            boolean linked = link != null && link.length() > 0;
            if (linked) {
                changes.append("<text:a xlink:type=\"simple\" xlink:href=\"");
                DocxWriter.esc(changes, link);
                changes.append("\">");
            }
            DocxWriter.esc(changes, deletedText);
            if (linked) {
                changes.append("</text:a>");
            }
            changes.append("</text:p></text:deletion>");
        } else if (formatChange(r)) {
            changes.append("</text:format-change>");
        } else {
            changes.append("</text:insertion>");
        }
        changes.append("</text:changed-region>");
        return id;
    }

    /// Whether field `f` sits inside a link of its own: a field run carrying a link (an
    /// e-mail field inside its `mailto:` link), except the empty link that is itself a field.
    private static boolean linkedField(TextStyle style, Field f) {
        return style.link != null && style.link.length() > 0 && !"a".equals(f.odfElement);
    }

    private static void linkOpen(StringBuilder b, TextStyle style, Field f) {
        if (linkedField(style, f)) {
            b.append("<text:a xlink:type=\"simple\" xlink:href=\"");
            DocxWriter.esc(b, style.link);
            b.append("\">");
        }
    }

    private static void linkClose(StringBuilder b, TextStyle style, Field f) {
        if (linkedField(style, f)) {
            b.append("</text:a>");
        }
    }

    private void span(StringBuilder b, String s, TextStyle style) {
        if (style.revision != null && style.revision.isDeletion()) {
            OdfFrames.Kept whole = doc.odtDeletionMarkup != null
                    && (style.link == null || style.link.length() == 0)
                    ? doc.odtDeletionMarkup.get(s) : null;
            if (whole != null) {
                b.append("<text:change text:change-id=\"").append(change(style.revision, s, style.link))
                        .append("\"/>");
                mergeTarget = null;
                return;
            }
            StringBuilder inner = new StringBuilder();
            boolean linked = style.link != null && style.link.length() > 0;
            if (linked) {
                inner.append("<text:a xlink:type=\"simple\" xlink:href=\"");
                DocxWriter.esc(inner, style.link);
                inner.append("\">");
            }
            DocxWriter.esc(inner, s);
            if (linked) {
                inner.append("</text:a>");
            }
            deleted(b, style.revision, inner.toString(), false);
            return;
        }
        String change = style.revision == null ? null : change(style.revision, null);
        if (change != null) {
            b.append("<text:change-start text:change-id=\"").append(change).append("\"/>");
        }
        boolean link = style.link != null && style.link.length() > 0;
        if (link) {
            b.append("<text:a xlink:type=\"simple\" xlink:href=\"");
            DocxWriter.esc(b, style.link);
            b.append("\">");
        }
        if (style.ruby.length() > 0 && style.rubyOdf.length() > 0) {
            String name = rubyStyles.get(style.rubyOdf);
            if (name == null) {
                name = "Cn1Ru" + (rubyStyles.size() + 1);
                rubyStyles.put(style.rubyOdf, name);
            }
            b.append("<text:ruby text:style-name=\"").append(name).append("\"><text:ruby-base>");
        } else if (style.ruby.length() > 0) {
            b.append("<text:ruby><text:ruby-base>");
        }
        b.append("<text:span text:style-name=\"").append(textStyleName(style)).append("\">");
        int i = 0;
        while (i < s.length()) {
            char c = s.charAt(i);
            if (c == ' ') {
                int j = i;
                while (j < s.length() && s.charAt(j) == ' ') {
                    j++;
                }
                int count = j - i;
                if (!lastSpace) {
                    b.append(' ');
                    count--;
                }
                if (count > 0) {
                    b.append("<text:s");
                    if (count > 1) {
                        b.append(" text:c=\"").append(count).append('"');
                    }
                    b.append("/>");
                }
                lastSpace = true;
                i = j;
                continue;
            }
            if (c == '\t') {
                b.append("<text:tab/>");
                lastSpace = false;
            } else if (c == '\n') {
                b.append("<text:line-break/>");
                lastSpace = true;
            } else {
                int at = b.length();
                DocxWriter.esc(b, String.valueOf(c));
                if (b.length() == at) {
                    b.append(' ');
                }
                lastSpace = false;
            }
            i++;
        }
        b.append("</text:span>");
        if (style.ruby.length() > 0) {
            b.append("</text:ruby-base><text:ruby-text>");
            DocxWriter.esc(b, style.ruby);
            b.append("</text:ruby-text></text:ruby>");
        }
        if (link) {
            b.append("</text:a>");
        }
        if (change != null) {
            b.append("<text:change-end text:change-id=\"").append(change).append("\"/>");
        }
    }

    private void inline(StringBuilder b, Inline o, TextStyle style) {
        if (o instanceof Equation) {
            Equation e = (Equation) o;
            b.append("<draw:frame text:anchor-type=\"as-char\" draw:name=\"Equation\">"
                    + "<draw:object><math:math xmlns:math=\"http://www.w3.org/1998/Math/MathML\" display=\"")
                    .append(e.display ? "block" : "inline").append("\"><math:semantics>");
            MathXml.mathml(b, MathNode.row(new MathNode[] {e.tree()}));
            b.append("<math:annotation encoding=\"UnicodeMath\">");
            DocxWriter.esc(b, e.linear);
            b.append("</math:annotation></math:semantics></math:math></draw:object></draw:frame>");
            lastSpace = false;
        } else if (o instanceof ContentControl
                && ((ContentControl) o).odfStartAttributes() != null) {
            // a LibreOffice content control read from this format, its settings unchanged
            ContentControl c = (ContentControl) o;
            b.append("<loext:content-control").append(c.odfStartAttributes())
                    .append("><text:span text:style-name=\"").append(textStyleName(style))
                    .append("\">");
            DocxWriter.esc(b, c.valueText());
            b.append("</text:span></loext:content-control>");
            lastSpace = false;
        } else if (o instanceof ContentControl) {
            // an ODF text input field, the control's settings kept in cn1: attributes
            ContentControl c = (ContentControl) o;
            b.append("<text:span text:style-name=\"").append(textStyleName(style))
                    .append("\"><text:text-input text:description=\"");
            DocxWriter.esc(b, c.title);
            String[] attrs = {"control", c.typeName(), "tag", c.tag, "text", c.text,
                "placeholder", c.placeholder, "items", ContentControl.joinItems(c.items()),
                "date-format", c.dateFormat, "gallery", c.gallery,
                "checked", String.valueOf(c.checked), "lock-content", String.valueOf(c.lockContent),
                "lock-control", String.valueOf(c.lockControl)};
            for (int i = 0; i < attrs.length; i += 2) {
                b.append("\" cn1:").append(attrs[i]).append("=\"");
                DocxWriter.esc(b, attrs[i + 1]);
            }
            b.append("\">");
            DocxWriter.esc(b, c.valueText());
            b.append("</text:text-input></text:span>");
            lastSpace = false;
        } else if (o instanceof PositionalTab) {
            b.append("<text:tab/>");
            lastSpace = false;
        } else if (o instanceof TextBreak) {
            // ODF has no break inline in a paragraph; until the writer splits the paragraph with
            // a break-before style, keep at least the line break the text had
            b.append("<text:line-break/>");
            lastSpace = false;
        } else if (o instanceof FieldMark) {
            fieldMark(b, (FieldMark) o);
            lastSpace = false;
        } else if (o instanceof Field && ((Field) o).odfElement != null) {
            // a field read from an element the instruction cannot name, unedited
            Field f = (Field) o;
            if (!keepOdfMark(f)) {
                return;
            }
            linkOpen(b, style, f);
            b.append("<text:span text:style-name=\"").append(textStyleName(style))
                    .append("\"><").append(odfPrefix(f)).append(f.odfElement);
            if (f.locked) {
                b.append(" text:fixed=\"true\"");
            }
            if (f.odfDataStyleName != null) {
                dataStyles.put(f.odfDataStyleName, f.odfDataStyle);
                attribute(b, "style:data-style-name", f.odfDataStyleName);
            }
            if (f.odfAttributes != null) {
                b.append(f.odfAttributes);
            }
            b.append('>');
            if (f.odfContent != null) {
                // the macro binding of an execute-macro field, as read; never run here
                b.append(f.odfContent);
            }
            if ("drop-down".equals(f.odfElement)) {
                dropDownLabels(b, f.docxFormData);
            }
            if ("meta".equals(f.odfElement) || "meta-field".equals(f.odfElement)) {
                // its white space as read: a consumer collapses a bare run of spaces
                metaText(b, f.result);
            } else {
                DocxWriter.esc(b, f.result);
            }
            b.append("</").append(odfPrefix(f)).append(f.odfElement).append("></text:span>");
            linkClose(b, style, f);
            lastSpace = false;
        } else if (o instanceof Field && isFormField(((Field) o).type())) {
            // a Word form field held whole: a field mark around its result
            Field f = (Field) o;
            wholeField(b, f, style);
        } else if (o instanceof Field && referenceField(b, (Field) o, style)) {
            lastSpace = false;
        } else if (o instanceof Field) {
            Field f = (Field) o;
            String element = null;
            String type = f.type();
            for (int i = 0; i < FIELDS.length; i += 2) {
                if (FIELDS[i].equals(type)) {
                    element = FIELDS[i + 1];
                }
            }
            if (element == null) {
                if (f.instruction.trim().length() > 0) {
                    // a Word field ODF has no element for (DOCPROPERTY, IF, EQ, SECTIONPAGES):
                    // a field mark holding its code around the result, as LibreOffice keeps one
                    wholeField(b, f, style);
                } else {
                    span(b, f.result == null ? "" : f.result, style);
                }
                return;
            }
            String target = fieldArgument(f.instruction);
            if ("bookmark-ref".equals(element) && doc.odtReferenceTargets != null
                    && doc.odtReferenceTargets.contains(OdtReader.SEQUENCE_TARGET + target)) {
                element = "sequence-ref";
            } else if ("bookmark-ref".equals(element) && (referenceMark(target)
                    || doc.odtReferenceTargets != null && doc.odtReferenceTargets.contains(target))) {
                element = "reference-ref";
            }
            linkOpen(b, style, f);
            b.append("<text:span text:style-name=\"").append(textStyleName(style))
                    .append("\"><text:").append(element);
            if (f.locked) {
                b.append(" text:fixed=\"true\"");
            }
            if (f.odfDataStyleName != null) {
                dataStyles.put(f.odfDataStyleName, f.odfDataStyle);
                attribute(b, "style:data-style-name", f.odfDataStyleName);
            }
            if ("database-display".equals(element)) {
                // a mail merge column, which LibreOffice reads from its own data source
                b.append(" text:table-name=\"\" text:table-type=\"table\" text:column-name=\"");
                DocxWriter.esc(b, fieldArgument(f.instruction));
                b.append('"');
            }
            if (element.startsWith("variable-")) {
                if (f.odfAttributes != null) {
                    b.append(f.odfAttributes);
                } else {
                    // a variable named by the instruction alone; a value set is a string
                    attribute(b, "text:name", fieldArgument(f.instruction));
                    if (!"variable-get".equals(element)) {
                        b.append(" office:value-type=\"string\"");
                    }
                }
            }
            if ("bookmark-ref".equals(element) || "reference-ref".equals(element)
                    || "sequence-ref".equals(element)) {
                if (f.odfAttributes != null) {
                    b.append(f.odfAttributes);
                } else {
                    b.append(" text:reference-format=\"").append("PAGEREF".equals(type) ? "page"
                            : f.instruction.indexOf("\\r") >= 0 ? "number" : "text").append('"');
                }
                attribute(b, "text:ref-name", fieldArgument(f.instruction));
            }
            if (!f.instruction.equals(type)) {
                // ODF has no place for Word's switches; keep them for our own reader
                b.append(" cn1:instruction=\"");
                DocxWriter.esc(b, f.instruction);
                b.append('"');
            }
            b.append('>');
            DocxWriter.esc(b, f.result);
            b.append("</text:").append(element).append("></text:span>");
            linkClose(b, style, f);
            lastSpace = false;
        } else if (o instanceof Note) {
            Note n = (Note) o;
            int id = ++noteCount;
            boolean end = Note.ENDNOTE.equals(n.kind);
            b.append("<text:span text:style-name=\"").append(textStyleName(style))
                    .append("\"><text:note text:id=\"").append(end ? "edn" : "ftn").append(id)
                    .append("\" text:note-class=\"").append(end ? "endnote" : "footnote")
                    .append("\"><text:note-citation");
            if (n.mark != null && n.mark.length() > 0) {
                b.append(" text:label=\"");
                DocxWriter.esc(b, n.mark);
                b.append("\">");
                DocxWriter.esc(b, n.mark);
            } else {
                b.append('>').append(id);
            }
            b.append("</text:note-citation><text:note-body>");
            boolean saved = lastSpace;
            if (n.blocks.isEmpty()) {
                b.append("<text:p/>");
            } else {
                blocks(b, n.blocks);
            }
            lastSpace = saved;
            b.append("</text:note-body></text:note></text:span>");
            lastSpace = false;
        } else if (o instanceof Picture) {
            if (style.link != null && style.link.length() > 0) {
                b.append("<text:a xlink:type=\"simple\" xlink:href=\"");
                DocxWriter.esc(b, style.link);
                b.append("\">");
                frame(b, (Picture) o);
                b.append("</text:a>");
            } else {
                frame(b, (Picture) o);
            }
            lastSpace = false;
        } else if (o instanceof EmbeddedComponent) {
            Picture p = ((EmbeddedComponent) o).toPicture("component");
            if (p != null) {
                inline(b, p, style);
            }
        }
    }

    private String graphicStyle(Picture p) {
        StringBuilder k = new StringBuilder();
        k.append(" style:family=\"graphic\"><style:graphic-properties style:wrap=\"")
                .append(Picture.SQUARE.equals(p.wrap) ? "parallel" : Picture.TOP_BOTTOM
                        .equals(p.wrap) ? "none" : "run-through").append('"');
        if (Picture.BEHIND.equals(p.wrap) || Picture.IN_FRONT.equals(p.wrap)) {
            k.append(" style:run-through=\"").append(Picture.BEHIND.equals(p.wrap)
                    ? "background" : "foreground").append('"');
        }
        k.append(" style:horizontal-pos=\"").append(horizontalPos(p))
                .append("\" style:horizontal-rel=\"paragraph\" style:vertical-pos=\"from-top\"")
                .append(" style:vertical-rel=\"paragraph\" fo:margin-left=\"").append(pt(p.distance))
                .append("\" fo:margin-right=\"").append(pt(p.distance))
                .append("\" fo:margin-bottom=\"").append(pt(p.distance))
                .append('"').append(PictureFormatXml.odtProperties(p.format, p.width, p.height))
                .append("/></style:style>");
        return graphicStyleName(k.toString());
    }

    private String graphicStyleName(String key) {
        String name = graphicStyles.get(key);
        if (name == null) {
            name = "fr" + (graphicStyles.size() + 1);
            graphicStyles.put(key, name);
        }
        return name;
    }

    /// Whether bookmark `n` was read from an OpenDocument reference mark.
    private boolean referenceMark(String n) {
        return doc.odtReferenceMarks != null && doc.odtReferenceMarks.contains(n);
    }

    /// Whether the source wrote bookmark `n` as a point, so it goes back as one.
    private boolean pointBookmark(String n) {
        return doc.odtPointBookmarks != null && doc.odtPointBookmarks.contains(n);
    }

    // a preset name and the ODF draw:type that draws it
    static final String[] ODF_TYPES = {"rect", "rectangle", "roundRect", "round-rectangle",
        "triangle", "isosceles-triangle", "rtTriangle", "right-triangle", "rightArrow",
        "right-arrow", "leftArrow", "left-arrow", "upArrow", "up-arrow", "downArrow", "down-arrow",
        "leftRightArrow", "left-right-arrow", "homePlate", "pentagon-right", "plus", "cross",
        "wedgeRectCallout", "rectangular-callout", "wedgeRoundRectCallout",
        "round-rectangular-callout", "donut", "ring"};

    static String odfType(String preset, boolean toOdf) {
        for (int i = 0; i < ODF_TYPES.length; i += 2) {
            if ((toOdf ? ODF_TYPES[i] : ODF_TYPES[i + 1]).equals(preset)) {
                return toOdf ? ODF_TYPES[i + 1] : ODF_TYPES[i];
            }
        }
        return preset;
    }

    // a drawing: a draw:frame holding a text box, or a draw:custom-shape
    private static void desc(StringBuilder b, Picture p) {
        if (p.description.length() > 0) {
            b.append("<svg:desc>");
            DocxWriter.esc(b, p.description);
            b.append("</svg:desc>");
        }
    }

    private void shapeFrame(StringBuilder b, Picture p) {
        DrawingShape s = p.shape;
        StringBuilder k = new StringBuilder(" style:family=\"graphic\"><style:graphic-properties");
        if (p.isFloating()) {
            k.append(" style:wrap=\"").append(Picture.SQUARE.equals(p.wrap) ? "parallel"
                    : Picture.TOP_BOTTOM.equals(p.wrap) ? "none" : "run-through").append('"');
            if (Picture.BEHIND.equals(p.wrap) || Picture.IN_FRONT.equals(p.wrap)) {
                k.append(" style:run-through=\"").append(Picture.BEHIND.equals(p.wrap)
                        ? "background" : "foreground").append('"');
            }
            k.append(" style:horizontal-pos=\"").append(horizontalPos(p))
                    .append("\" style:horizontal-rel=\"paragraph\" style:vertical-pos=\"from-top\"")
                    .append(" style:vertical-rel=\"paragraph\" fo:margin-left=\"").append(pt(p.distance))
                    .append("\" fo:margin-right=\"").append(pt(p.distance)).append('"');
        }
        boolean filled = s.fill >= 0 && !s.isLine();
        k.append(" draw:fill=\"").append(filled ? "solid" : "none").append('"');
        if (filled) {
            k.append(" draw:fill-color=\"#").append(DrawingShape.hex(s.fill)).append('"');
        }
        k.append(" draw:stroke=\"").append(s.line >= 0 ? "solid" : "none").append('"');
        if (s.line >= 0) {
            k.append(" svg:stroke-color=\"#").append(DrawingShape.hex(s.line))
                    .append("\" svg:stroke-width=\"").append(pt(s.lineWidth)).append('"');
        }
        if (s.verticalText) {
            k.append(" style:writing-mode=\"").append(s.upwardText ? "bt-lr" : "tb-rl").append('"');
        }
        k.append(" draw:textarea-vertical-align=\"").append(s.anchor).append("\" draw:shadow=\"")
                .append(s.shadow ? "visible" : "hidden").append("\"/><style:text-properties fo:color=\"#")
                .append(DrawingShape.hex(s.textColor)).append("\" fo:font-size=\"").append(pt(s.textSize))
                .append("\" fo:font-weight=\"").append(s.bold ? "bold" : "normal")
                .append("\"/></style:style>");
        int n = ++frameCount;
        String extra = s.extraValue();
        float originY = p.isFloating() ? p.offsetY : 0;
        if (s.graphic != null) {
            // SmartArt, a chart or ink: a group carrying the editable source, its first member
            // the shape this reader takes back, then the shapes the painter draws so other
            // applications show the content instead of an empty box
            b.append("<draw:g draw:name=\"Graphic").append(n)
                    .append("\" xmlns:cn1=\"urn:codenameone:drawing\" cn1:cn1drawing=\"");
            DocxWriter.esc(b, extra);
            b.append(p.isFloating() ? "\" text:anchor-type=\"paragraph\">" : "\" text:anchor-type=\"as-char\">");
        }
        // a custom shape takes no table in ODF: a shape whose text holds one is written as a
        // text box frame, as LibreOffice keeps a shape's text box, its outline beside it
        boolean tableBox = !s.textBox && s.graphic == null && s.content() != null
                && paragraphsOnly(s.content()).size() != s.content().size();
        boolean box = s.textBox || tableBox;
        if (s.textBox && s.chain() != null) {
            b.append("<draw:frame draw:name=\"").append(chainName(s.chain(), s.chainSequence()));
        } else {
            b.append(box ? "<draw:frame draw:name=\"Text" : "<draw:custom-shape draw:name=\"Shape")
                    .append(n);
        }
        int attrs = b.length();
        b.append("\" draw:style-name=\"").append(graphicStyleName(k.toString()));
        if (extra != null) {
            // the editable source of SmartArt, a chart or ink, and the rotation
            b.append("\" xmlns:cn1=\"urn:codenameone:drawing\" cn1:cn1drawing=\"");
            DocxWriter.esc(b, extra);
        }
        if (p.isFloating()) {
            b.append("\" text:anchor-type=\"paragraph\" svg:y=\"").append(pt(p.offsetY));
            if (p.hasOffsetX()) {
                b.append("\" svg:x=\"").append(pt(p.offsetX));
            }
        } else {
            b.append("\" text:anchor-type=\"as-char");
        }
        b.append("\" svg:width=\"").append(pt(p.width)).append("\" svg:height=\"").append(pt(p.height))
                .append("\" draw:z-index=\"0\">");
        String frameAttributes = b.substring(attrs);
        if (box) {
            b.append("<draw:text-box");
            if (s.chain() != null && chainHas(s.chain(), s.chainSequence() + 1)) {
                // the box the text continues in when it overflows this one
                b.append(" draw:chain-next-name=\"").append(chainName(s.chain(), s.chainSequence() + 1))
                        .append('"');
            }
            b.append('>');
        } else {
            // a custom shape's svg:desc comes before its text, a frame's after its text box
            desc(b, p);
        }
        int start = 0;
        // a later box of a chain writes nothing: the text is the first box's
        boolean plain = s.content() == null && (!s.textBox || s.chain() == null || s.chainSequence() == 0);
        if (s.content() != null) {
            // a shape's text is the same flow as a text box's; a custom shape takes no table
            // in ODF, so a table there is written as its paragraphs
            blocks(b, box ? s.content() : paragraphsOnly(s.content()));
        }
        while (plain && s.text.length() > 0) {
            int nl = s.text.indexOf('\n', start);
            b.append("<text:p>");
            DocxWriter.esc(b, nl < 0 ? s.text.substring(start) : s.text.substring(start, nl));
            b.append("</text:p>");
            if (nl < 0) {
                break;
            }
            start = nl + 1;
        }
        if (box) {
            b.append("</draw:text-box>");
            desc(b, p);
            b.append("</draw:frame>");
            String type = odfType(s.geometry, true);
            if (tableBox && !"rectangle".equals(type)) {
                // the outline, without text, where the box is
                b.append("<draw:custom-shape draw:name=\"Shape").append(n).append(frameAttributes)
                        .append("<draw:enhanced-geometry svg:viewBox=\"0 0 21600 21600\" draw:type=\"")
                        .append(type).append("\"/></draw:custom-shape>");
            }
        } else {
            b.append("<draw:enhanced-geometry svg:viewBox=\"0 0 21600 21600\" draw:type=\"")
                    .append(odfType(s.geometry, true)).append("\"/></draw:custom-shape>");
        }
        if (s.graphic != null) {
            for (DrawingGraphic.Mark m : s.graphic.marks(p.width, p.height, 1)) {
                markShape(b, m, originY);
            }
            b.append("</draw:g>");
        }
    }

    // one painted mark of SmartArt, a chart or ink: a draw:path, or a frameless shape with text
    private void markShape(StringBuilder b, DrawingGraphic.Mark m, float originY) {
        StringBuilder k = new StringBuilder(" style:family=\"graphic\"><style:graphic-properties");
        if (m.text != null) {
            k.append(" draw:fill=\"none\" draw:stroke=\"none\" draw:textarea-vertical-align=")
                    .append("\"middle\" draw:textarea-horizontal-align=\"center\" fo:padding=\"0pt\"/>")
                    .append("<style:paragraph-properties fo:text-align=\"center\"/>")
                    .append("<style:text-properties fo:color=\"#").append(DrawingShape.hex(m.textColor))
                    .append("\" fo:font-size=\"").append(pt(m.textSize)).append("\"/></style:style>");
            b.append("<draw:custom-shape draw:style-name=\"").append(graphicStyleName(k.toString()))
                    .append("\" svg:x=\"").append(pt(m.tx)).append("\" svg:y=\"").append(pt(originY + m.ty))
                    .append("\" svg:width=\"").append(pt(Math.max(0.01f, m.tw))).append("\" svg:height=\"")
                    .append(pt(Math.max(0.01f, m.th))).append("\">");
            int start = 0;
            while (true) {
                int nl = m.text.indexOf('\n', start);
                b.append("<text:p>");
                DocxWriter.esc(b, nl < 0 ? m.text.substring(start) : m.text.substring(start, nl));
                b.append("</text:p>");
                if (nl < 0) {
                    break;
                }
                start = nl + 1;
            }
            b.append("<draw:enhanced-geometry svg:viewBox=\"0 0 21600 21600\" draw:type=\"rectangle\"/>")
                    .append("</draw:custom-shape>");
            return;
        }
        k.append(" draw:fill=\"").append(m.fill >= 0 ? "solid" : "none").append('"');
        if (m.fill >= 0) {
            k.append(" draw:fill-color=\"#").append(DrawingShape.hex(m.fill)).append('"');
        }
        k.append(" draw:stroke=\"").append(m.line >= 0 ? "solid" : "none").append('"');
        if (m.line >= 0) {
            k.append(" svg:stroke-color=\"#").append(DrawingShape.hex(m.line))
                    .append("\" svg:stroke-width=\"").append(pt(m.lineWidth))
                    .append("\" svg:stroke-linecap=\"round\" draw:stroke-linejoin=\"round\"");
        }
        if (m.alpha < 1) {
            int pc = Math.round(m.alpha * 100);
            k.append(" draw:opacity=\"").append(pc).append("%\" svg:stroke-opacity=\"").append(pc)
                    .append("%\"");
        }
        k.append("/></style:style>");
        com.codename1.ui.geom.GeneralPath path = m.path;
        if (path == null) {
            return;
        }
        float[] box = DrawingGraphic.pathBounds(path);
        float w = Math.max(0.01f, box[2] - box[0]);
        float h = Math.max(0.01f, box[3] - box[1]);
        b.append("<draw:path draw:style-name=\"").append(graphicStyleName(k.toString()))
                .append("\" svg:x=\"").append(pt(box[0])).append("\" svg:y=\"").append(pt(originY + box[1]))
                .append("\" svg:width=\"").append(pt(w)).append("\" svg:height=\"").append(pt(h))
                .append("\" svg:viewBox=\"0 0 ").append(Math.max(1, Math.round(w * 100))).append(' ')
                .append(Math.max(1, Math.round(h * 100))).append("\" svg:d=\"")
                .append(DrawingGraphic.svgPath(path, box[0], box[1])).append("\"/>");
    }

    private void frame(StringBuilder b, Picture p) {
        if (p.odfKept != null) {
            kept.write(b, p.odfKept);
            return;
        }
        if (p.shape != null) {
            shapeFrame(b, p);
            return;
        }
        String name;
        if (p.isLinked()) {
            // a linked picture has no bytes to embed: the frame links its image instead
            StringBuilder href = new StringBuilder();
            DocxWriter.esc(href, p.source);
            name = href.toString();
        } else {
            String ext = "image/png".equals(p.mimeType) ? "png" : "image/jpeg".equals(p.mimeType)
                    ? "jpg" : "image/gif".equals(p.mimeType) ? "gif" : "bin";
            name = "Pictures/image" + pictureNames.size() + "." + ext;
            for (int k = 1; usedParts.contains(name); k++) {
                name = "Pictures/image" + pictureNames.size() + "-" + k + "." + ext;
            }
            usedParts.add(name);
            pictureNames.add(name);
            pictureData.add(p.data());
            pictureTypes.add(p.mimeType);
        }
        int n = ++frameCount;
        b.append("<draw:frame draw:name=\"Image").append(n);
        if (p.isFloating()) {
            b.append("\" draw:style-name=\"").append(graphicStyle(p))
                    .append("\" text:anchor-type=\"paragraph\" svg:y=\"").append(pt(p.offsetY));
            if (p.hasOffsetX()) {
                b.append("\" svg:x=\"").append(pt(p.offsetX));
            }
        } else if (!p.format.isNone()) {
            b.append("\" draw:style-name=\"").append(graphicStyleName(" style:family=\"graphic\">"
                    + "<style:graphic-properties" + PictureFormatXml.odtProperties(p.format, p.width,
                    p.height) + "/></style:style>")).append("\" text:anchor-type=\"as-char");
        } else {
            b.append("\" text:anchor-type=\"as-char");
        }
        b.append("\" svg:width=\"").append(pt(p.width))
                .append("\" svg:height=\"").append(pt(p.height))
                .append("\" draw:z-index=\"0\"><draw:image xlink:href=\"").append(name)
                .append("\" xlink:type=\"simple\" xlink:show=\"embed\" xlink:actuate=\"onLoad\"/>");
        if (p.description.length() > 0) {
            b.append("<svg:desc>");
            DocxWriter.esc(b, p.description);
            b.append("</svg:desc>");
        }
        b.append("</draw:frame>");
    }

    // ------------------------------------------------------------------ tables

    private void columnStyles(StringBuilder b) {
        for (Map.Entry<String, String> c : keptTableStyles.entrySet()) {
            b.append("<style:style style:name=\"").append(c.getValue())
                    .append("\" style:family=\"table\">").append(c.getKey()).append("</style:style>");
        }
        for (Map.Entry<String, String> c : keptColumnStyles.entrySet()) {
            b.append("<style:style style:name=\"").append(c.getValue())
                    .append("\" style:family=\"table-column\">").append(c.getKey())
                    .append("</style:style>");
        }
        for (Map.Entry<String, String> c : columnStyles.entrySet()) {
            b.append("<style:style style:name=\"").append(c.getValue())
                    .append("\" style:family=\"table-column\"><style:table-column-properties")
                    .append(" style:column-width=\"").append(c.getKey()).append("\"/></style:style>");
        }
        for (Map.Entry<String, String> c : keptRowStyles.entrySet()) {
            b.append("<style:style style:name=\"").append(c.getValue())
                    .append("\" style:family=\"table-row\">").append(c.getKey())
                    .append("</style:style>");
        }
        for (Map.Entry<String, String> c : rowStyles.entrySet()) {
            b.append("<style:style style:name=\"").append(c.getValue())
                    .append("\" style:family=\"table-row\"><style:table-row-properties")
                    .append(" style:min-row-height=\"").append(c.getKey()).append("\"/></style:style>");
        }
        for (Map.Entry<String, String> c : cellStyles.entrySet()) {
            b.append("<style:style style:name=\"").append(c.getValue())
                    .append("\" style:family=\"table-cell\"").append(c.getKey()).append("</style:style>");
        }
    }

    private String cellProperties(Table.CellFormat f) {
        StringBuilder p = new StringBuilder();
        if (f.odfDataStyleName != null) {
            dataStyles.put(f.odfDataStyleName, f.odfDataStyle);
            attribute(p, "style:data-style-name", f.odfDataStyleName);
        }
        p.append("><style:table-cell-properties");
        if (f.shading >= 0) {
            p.append(" fo:background-color=\"#").append(Ids.hex(f.shading)).append('"');
        }
        if (f.borderWidth == 0) {
            p.append(" fo:border=\"none\"");
        } else if (f.borderWidth > 0) {
            p.append(" fo:border=\"").append(pt(f.borderWidth)).append(" solid #").append(Ids.hex(f.borderColor))
                    .append('"');
        }
        if (f.margin >= 0) {
            p.append(" fo:padding=\"").append(pt(f.margin)).append('"');
        }
        if (f.isVertical()) {
            p.append(" style:writing-mode=\"")
                    .append(f.textDirection == Table.CellFormat.TOP_TO_BOTTOM ? "tb-rl" : "bt-lr").append('"');
        } else if (f.getWritingMode() != null) {
            // the mode the file stated for a horizontal cell ("page" follows the page)
            attribute(p, "style:writing-mode", f.getWritingMode());
        }
        if (f.verticalAlign != Table.CellFormat.TOP) {
            p.append(" style:vertical-align=\"")
                    .append(f.verticalAlign == Table.CellFormat.CENTER ? "middle" : "bottom").append('"');
        }
        // the element's tail, so a background picture the file gave is part of the style's key
        if (f.odfChildren.length() == 0) {
            p.append("/>");
        } else {
            p.append('>').append(f.odfChildren).append("</style:table-cell-properties>");
        }
        return p.toString();
    }

    private static String styleName(Map<String, String> styles, String key, String prefix) {
        String name = styles.get(key);
        if (name == null) {
            name = prefix + (styles.size() + 1);
            styles.put(key, name);
        }
        return name;
    }

    private static void flag(StringBuilder b, String name, boolean on) {
        b.append(" table:").append(name).append("=\"").append(on ? "true" : "false").append('"');
    }

    private void table(StringBuilder b, Table t) {
        int columns = t.columns();
        b.append("<table:table table:name=\"Table").append(++tableCount).append('"');
        if (t.odtProps().length() > 0) {
            b.append(" table:style-name=\"").append(styleName(keptTableStyles, t.odtProps(), "cnt"))
                    .append('"');
        }
        if (t.style().length() > 0 || t.look() != Table.LOOK_DEFAULT) {
            if (t.style().length() > 0) {
                b.append(" table:template-name=\"");
                DocxWriter.esc(b, t.style());
                b.append('"');
            }
            int look = t.look();
            flag(b, "use-first-row-styles", (look & Table.LOOK_FIRST_ROW) != 0);
            flag(b, "use-last-row-styles", (look & Table.LOOK_LAST_ROW) != 0);
            flag(b, "use-first-column-styles", (look & Table.LOOK_FIRST_COLUMN) != 0);
            flag(b, "use-last-column-styles", (look & Table.LOOK_LAST_COLUMN) != 0);
            flag(b, "use-banding-rows-styles", (look & Table.LOOK_NO_ROW_BANDS) == 0);
            flag(b, "use-banding-columns-styles", (look & Table.LOOK_NO_COLUMN_BANDS) == 0);
        }
        // ODF keeps a template's fills in a table:table-template of cell styles; a custom style
        // and the column direction ride on the table itself so they come back exactly
        String colors = t.customStyleSpec();
        if (colors != null) {
            b.append(" loext:cn1-style-colors=\"").append(colors).append('"');
        }
        if (t.rtl()) {
            b.append(" loext:cn1-rtl=\"true\"");
        }
        b.append('>');
        if (t.caption().length() > 0) {
            b.append("<table:title>");
            DocxWriter.esc(b, t.caption());
            b.append("</table:title>");
        }
        if (t.description().length() > 0) {
            b.append("<table:desc>");
            DocxWriter.esc(b, t.description());
            b.append("</table:desc>");
        }
        List<Float> widths = t.columnWidths();
        String[] keptColumns = t.odtColumns();
        if (t.odtColumnGroup()) {
            b.append("<table:table-columns>");
        }
        if (widths.size() != columns && keptColumns != null) {
            for (String k : keptColumns) {
                b.append("<table:table-column");
                if (k != null) {
                    b.append(" table:style-name=\"").append(styleName(keptColumnStyles, k, "cnc"))
                            .append('"');
                }
                b.append("/>");
            }
        } else if (widths.size() == columns) {
            for (Float w : widths) {
                String key = pt(w.floatValue());
                String name = columnStyles.get(key);
                if (name == null) {
                    name = "co" + (columnStyles.size() + 1);
                    columnStyles.put(key, name);
                }
                b.append("<table:table-column table:style-name=\"").append(name).append("\"/>");
            }
        } else {
            b.append("<table:table-column table:number-columns-repeated=\"")
                    .append(Math.max(1, columns)).append("\"/>");
        }
        if (t.odtColumnGroup()) {
            b.append("</table:table-columns>");
        }
        for (int r = 0; r < t.rows(); r++) {
            if (r == 0 && t.headerRows > 0) {
                b.append("<table:table-header-rows>");
            }
            b.append("<table:table-row");
            String keptRow = t.odtRowMarkup(r);
            int lf = keptRow.indexOf('\n');
            if (lf >= 0 && keptRow.substring(0, lf).equals(pt(t.rowHeight(r) > 0
                    ? t.rowHeight(r) : 0))) {
                // the row's own properties, while the height they hold is still the model's
                b.append(" table:style-name=\"").append(styleName(keptRowStyles,
                        keptRow.substring(lf + 1), "cnr")).append('"');
            } else if (t.rowHeight(r) > 0) {
                b.append(" table:style-name=\"").append(styleName(rowStyles, pt(t.rowHeight(r)), "ro")).append('"');
            }
            b.append('>');
            for (int c = 0; c < columns; c++) {
                if (t.covered(r, c)) {
                    // a covered cell keeps what it holds (Word's merged-away paragraphs), as
                    // LibreOffice writes it
                    List<Block> hidden = t.cell(r, c);
                    if (hidden == null || hidden.isEmpty()) {
                        b.append("<table:covered-table-cell/>");
                    } else {
                        b.append("<table:covered-table-cell>");
                        blocks(b, hidden);
                        b.append("</table:covered-table-cell>");
                    }
                    continue;
                }
                Table.Merge m = t.span(r, c);
                b.append("<table:table-cell office:value-type=\"string\"");
                Table.CellFormat f = t.cellFormat(r, c);
                if (!f.isDefault() || f.getWritingMode() != null) {
                    b.append(" table:style-name=\"").append(styleName(cellStyles, cellProperties(f), "ce")).append('"');
                }
                if (m != null && m.columns > 1) {
                    b.append(" table:number-columns-spanned=\"").append(m.columns).append('"');
                }
                if (m != null && m.rows > 1) {
                    b.append(" table:number-rows-spanned=\"").append(m.rows).append('"');
                }
                b.append('>');
                List<Block> cell = t.cell(r, c);
                if (cell.isEmpty()) {
                    b.append("<text:p/>");
                } else {
                    blocks(b, cell);
                }
                b.append("</table:table-cell>");
            }
            b.append("</table:table-row>");
            if (r == t.headerRows - 1) {
                b.append("</table:table-header-rows>");
            }
        }
        b.append("</table:table>");
    }

    // an explicit offset is measured from the paragraph's left edge, which ODF spells
    // "from-left"; LibreOffice ignores svg:x under any other horizontal position
    private static String horizontalPos(Picture p) {
        return Float.isNaN(p.offsetX) ? p.align : "from-left";
    }

}
