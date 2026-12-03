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
package com.codename1.impl.office;

import com.codename1.presentation.Presentation;
import com.codename1.spreadsheet.Workbook;
import com.codename1.wordprocessing.Document;
import org.junit.jupiter.api.Test;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;
import java.util.zip.ZipOutputStream;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/// Save-back fidelity: an opened file read, written and saved over itself keeps the parts the
/// model does not hold, and what it cannot keep is named.
class PackagePassthroughTest {
    private static final String R = "http://schemas.openxmlformats.org/officeDocument/2006/relationships/";
    private static final String MS = "http://schemas.microsoft.com/office/";
    private static final String OD = "http://schemas.openxmlformats.org/officeDocument/2006/relationships/";

    @Test
    void commentsNothingAnchorsAreNotALoss() {
        Map<String, byte[]> p = new LinkedHashMap<String, byte[]>();
        p.put("word/comments.xml", "<w:comments><w:comment w:id=\"0\"/></w:comments>"
                .getBytes(StandardCharsets.UTF_8));
        p.put("word/document.xml", "<w:body><w:p/></w:body>".getBytes(StandardCharsets.UTF_8));
        assertFalse(PackagePassthrough.anchorsComments(p));
        p.put("word/footnotes.xml", "<w:r><w:commentReference w:id=\"0\"/></w:r>"
                .getBytes(StandardCharsets.UTF_8));
        assertTrue(PackagePassthrough.anchorsComments(p));
    }

    @Test
    void docmKeepsMacrosCustomXmlAndContentType() throws IOException {
        byte[] plain = docx(fixture("/wordprocessing/pages.docx"));
        Map<String, byte[]> p = unzip(plain);
        addRel(p, "word/_rels/document.xml.rels", MS + "2006/relationships/vbaProject", "vbaProject.bin");
        p.put("word/vbaProject.bin", new byte[]{1, 2, 3, 4});
        p.put("word/_rels/vbaProject.bin.rels", rels("<Relationship Id=\"rId1\" Type=\"" + MS
                + "2006/relationships/wordVbaData\" Target=\"vbaData.xml\"/>"));
        p.put("word/vbaData.xml", utf("<wne:vbaSuppData xmlns:wne=\"" + MS + "word/2006/wordml\"/>"));
        override(p, "/word/vbaProject.bin", "application/vnd.ms-office.vbaProject");
        override(p, "/word/vbaData.xml", "application/vnd.ms-word.vbaData+xml");
        addRel(p, "word/_rels/document.xml.rels", R + "customXml", "../customXml/item1.xml");
        p.put("customXml/item1.xml", utf("<data xmlns=\"urn:example\">kept</data>"));
        addRel(p, "word/_rels/document.xml.rels", MS + "2011/relationships/people", "people.xml");
        p.put("word/people.xml", utf("<w15:people xmlns:w15=\"" + MS + "word/2012/wordml\"/>"));
        override(p, "/word/people.xml", "application/vnd.openxmlformats-officedocument.wordprocessingml.people+xml");
        addRel(p, "_rels/.rels", R + "custom-properties", "docProps/custom.xml");
        p.put("docProps/custom.xml", utf("<Properties xmlns=\"" + "http://schemas.openxmlformats.org/"
                + "officeDocument/2006/custom-properties\"/>"));
        override(p, "/docProps/custom.xml", "application/vnd.openxmlformats-officedocument.custom-properties+xml");
        addRel(p, "_rels/.rels", MS + "2007/relationships/ui/extensibility", "customUI/customUI14.xml");
        p.put("customUI/customUI14.xml", utf("<customUI xmlns=\"" + MS + "2009/07/customui\"/>"));
        String macro = "application/vnd.ms-word.document.macroEnabled.main+xml";
        replace(p, "[Content_Types].xml",
                "application/vnd.openxmlformats-officedocument.wordprocessingml.document.main+xml", macro);
        // an editing permission range, which the model carries anchored to its paragraph
        replace(p, "word/document.xml", "<w:body>", "<w:body><w:p><w:permStart w:id=\"1\" w:edGrp=\"everyone\"/><w:r><w:t>x</w:t></w:r>"
                + "<w:permEnd w:id=\"1\"/></w:p>");
        byte[] source = zip(p);

        byte[] written = docx(source);
        String[] carried = {"word/vbaProject.bin", "word/vbaData.xml", "customXml/item1.xml",
            "word/people.xml", "docProps/custom.xml", "customUI/customUI14.xml"};
        report("docm", source, written, carried);
        byte[] saved = PackagePassthrough.carry(source, written);
        Map<String, byte[]> s = unzip(saved);
        for (String c : carried) {
            assertTrue(s.containsKey(c), c + " survives");
        }
        assertTrue(str(s.get("[Content_Types].xml")).contains(macro), "still macro-enabled");
        assertTrue(str(s.get("[Content_Types].xml")).contains("/word/vbaProject.bin"));
        assertTrue(str(s.get("word/_rels/document.xml.rels")).contains("vbaProject"));
        assertTrue(str(s.get("word/_rels/vbaProject.bin.rels")).contains("/word/vbaData.xml"));
        assertTrue(str(s.get("_rels/.rels")).contains("customUI/customUI14.xml"));
        // it still opens, and a second save is stable
        Document.read(new ByteArrayInputStream(saved), Document.Format.DOCX);
        List<String> lost = PackagePassthrough.losses(source, saved);
        assertFalse(lost.contains("editing permissions"), lost.toString());
        assertFalse(lost.contains("macros"), lost.toString());
        assertEquals(unzip(saved).keySet(), unzip(PackagePassthrough.carry(saved, docx(saved))).keySet());
    }

    @Test
    void emptyPropertiesAndUnenforcedProtectionAreNoLoss() throws IOException {
        Map<String, byte[]> p = unzip(docx(fixture("/wordprocessing/pages.docx")));
        replace(p, "word/document.xml", "<w:body>", "<w:body><w:tbl><w:tblGrid><w:gridCol w:w=\"2000\"/>"
                + "</w:tblGrid><w:tr><w:trPr></w:trPr><w:tc><w:p><w:r><w:rPr><w:rtl w:val=\"0\"/></w:rPr>"
                + "<w:t>cell</w:t></w:r></w:p></w:tc></w:tr></w:tbl>"
                + "<w:p><w:r><w:rPr><w:vanish w:val=\"false\"/></w:rPr><w:t>shown</w:t></w:r></w:p>");
        String settings = str(p.get("word/settings.xml"));
        int close = settings.lastIndexOf("</w:settings>");
        p.put("word/settings.xml", (settings.substring(0, close) + "<w:documentProtection w:edit=\"forms\"/>"
                + settings.substring(close)).getBytes("UTF-8"));
        byte[] source = zip(p);
        byte[] saved = PackagePassthrough.carry(source, docx(source));
        String lost = PackagePassthrough.losses(source, saved).toString();
        assertFalse(lost.indexOf("trPr") >= 0, lost);
        assertFalse(lost.indexOf("rtl") >= 0, lost);
        assertFalse(lost.indexOf("documentProtection") >= 0, lost);
        assertFalse(lost.indexOf("vanish") >= 0, lost);
        assertTrue(str(unzip(saved).get("word/document.xml")).indexOf("<w:rtl w:val=\"0\"/>") > 0);
    }

    @Test
    void defaultRowCellAndRunValuesAreNoLoss() throws IOException {
        Map<String, byte[]> p = unzip(docx(fixture("/wordprocessing/pages.docx")));
        replace(p, "word/document.xml", "<w:body>", "<w:body><w:tbl><w:tblGrid><w:gridCol w:w=\"2000\"/>"
                + "<w:tblCol/></w:tblGrid><w:tr><w:trPr><w:trHeight w:val=\"0\" w:hRule=\"atLeast\"/></w:trPr>"
                + "<w:tc><w:tcPr><w:vAlign w:val=\"top\"/></w:tcPr><w:p><w:r><w:rPr>"
                + "<w:dstrike w:val=\"0\"/></w:rPr><w:t>cell</w:t></w:r></w:p></w:tc></w:tr></w:tbl>"
                + "<w:p><w:r><w:fldChar w:fldCharType=\"begin\"/></w:r><w:r><w:rPr><w:position w:val=\"3\"/>"
                + "</w:rPr><w:instrText> PAGE </w:instrText></w:r><w:r><w:fldChar w:fldCharType=\"end\">"
                + "<w:numberingChange w:id=\"0\" w:author=\"a\" w:original=\"1.\"/></w:fldChar></w:r></w:p>");
        byte[] source = zip(p);
        byte[] saved = PackagePassthrough.carry(source, docx(source));
        String lost = PackagePassthrough.losses(source, saved).toString();
        assertEquals("[]", lost, lost);
    }

    @Test
    void emphasisMarksAndFormattingProtectionAreCarried() throws IOException {
        Map<String, byte[]> p = unzip(docx(fixture("/wordprocessing/pages.docx")));
        replace(p, "word/document.xml", "<w:body>", "<w:body><w:p><w:r><w:rPr><w:em w:val=\"dot\"/>"
                + "</w:rPr><w:t>dot</w:t></w:r><w:r><w:rPr><w:effect w:val=\"blinkBackground\"/></w:rPr>"
                + "<w:t>blink</w:t></w:r></w:p>");
        String settings = str(p.get("word/settings.xml"));
        int close = settings.lastIndexOf("</w:settings>");
        p.put("word/settings.xml", (settings.substring(0, close)
                + "<w:documentProtection w:formatting=\"1\" w:enforcement=\"1\"/>"
                + settings.substring(close)).getBytes("UTF-8"));
        byte[] source = zip(p);
        byte[] saved = PackagePassthrough.carry(source, docx(source));
        String lost = PackagePassthrough.losses(source, saved).toString();
        assertEquals("[]", lost, lost);
        Map<String, byte[]> s = unzip(saved);
        assertTrue(str(s.get("word/document.xml")).indexOf("<w:em w:val=\"dot\"/>") > 0);
        assertTrue(str(s.get("word/document.xml")).indexOf("<w:effect w:val=\"blinkBackground\"/>") > 0);
        assertTrue(str(s.get("word/settings.xml")).indexOf(
                "<w:documentProtection w:formatting=\"1\" w:enforcement=\"1\"/>") > 0);
    }

    @Test
    void aProtectionRestrictingEditsIsNotPutBackOnceRemoved() throws IOException {
        Map<String, byte[]> p = unzip(docx(fixture("/wordprocessing/pages.docx")));
        String settings = str(p.get("word/settings.xml"));
        int close = settings.lastIndexOf("</w:settings>");
        p.put("word/settings.xml", (settings.substring(0, close)
                + "<w:documentProtection w:edit=\"readOnly\" w:enforcement=\"1\"/>"
                + settings.substring(close)).getBytes("UTF-8"));
        byte[] source = zip(p);
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        Document.read(new ByteArrayInputStream(source), Document.Format.DOCX)
                .withProtection(Document.NO_PROTECTION).write(out, Document.Format.DOCX);
        byte[] saved = PackagePassthrough.carry(source, out.toByteArray());
        assertTrue(str(unzip(saved).get("word/settings.xml")).indexOf("documentProtection") < 0);
    }

    @Test
    void aPictureBackgroundWithNoColorIsCarried() throws IOException {
        Map<String, byte[]> p = unzip(docx(fixture("/wordprocessing/pages.docx")));
        replace(p, "word/document.xml", "<w:body>", "<w:background><v:background id=\"b\" "
                + "xmlns:v=\"urn:schemas-microsoft-com:vml\"><v:fill r:id=\"rIdBg\" color2=\"black\" type=\"frame\"/>"
                + "</v:background></w:background><w:body>");
        replace(p, "word/_rels/document.xml.rels", "</Relationships>", "<Relationship Id=\"rIdBg\" Type=\""
                + "http://schemas.openxmlformats.org/officeDocument/2006/relationships/image\" "
                + "Target=\"media/bg.png\"/></Relationships>");
        p.put("word/media/bg.png", new byte[] {(byte) 0x89, 'P', 'N', 'G', 13, 10, 26, 10});
        byte[] source = zip(p);
        byte[] saved = PackagePassthrough.carry(source, docx(source));
        String lost = PackagePassthrough.losses(source, saved).toString();
        assertEquals("[]", lost, lost);
        String doc = str(unzip(saved).get("word/document.xml"));
        assertTrue(doc.indexOf("color2=\"black\" type=\"frame\"/>") > doc.indexOf("<w:background"), doc);
        assertTrue(doc.indexOf("</w:background>") < doc.indexOf("<w:body"), doc);
    }

    @Test
    void commentReferenceKeepsItsCharacterStyle() throws IOException {
        Document d = new Document(java.util.Collections.<com.codename1.wordprocessing.Block>singletonList(
                new com.codename1.wordprocessing.Paragraph("p", com.codename1.wordprocessing.RichText.of("text",
                        com.codename1.wordprocessing.TextStyle.DEFAULT))), null, null, 10);
        d = d.withComments(java.util.Collections.singletonList(new com.codename1.wordprocessing.Comment(
                "c", "A", null, "note", false, "p", 0, "p", 4)));
        ByteArrayOutputStream first = new ByteArrayOutputStream();
        d.write(first, Document.Format.DOCX);
        Map<String, byte[]> p = unzip(first.toByteArray());
        replace(p, "word/document.xml", "<w:r><w:commentReference", "<w:r><w:rPr><w:rStyle "
                + "w:val=\"CommentReference\"/></w:rPr><w:commentReference");
        byte[] source = zip(p);
        byte[] saved = docx(source);
        assertTrue(str(unzip(saved).get("word/document.xml")).indexOf("<w:rStyle w:val=\"CommentReference\"/>"
                + "</w:rPr><w:commentReference") > 0);
    }

    @Test
    void keepsAnExplicitReferenceToTheDefaultParagraphStyle() throws IOException {
        Map<String, byte[]> p = unzip(docx(fixture("/wordprocessing/pages.docx")));
        replace(p, "word/document.xml", "<w:body>", "<w:body><w:p><w:pPr><w:pStyle w:val=\"Normal\"/></w:pPr>"
                + "<w:r><w:t>named default</w:t></w:r></w:p>");
        byte[] source = zip(p);
        byte[] saved = PackagePassthrough.carry(source, docx(source));
        String doc = new String(unzip(saved).get("word/document.xml"), "UTF-8");
        int at = doc.indexOf("named default");
        assertTrue(at > 0 && doc.lastIndexOf("<w:pStyle w:val=\"Normal\"/>", at) > doc.lastIndexOf("<w:p>", at), doc);
        assertFalse(PackagePassthrough.losses(source, saved).toString().indexOf("pStyle") >= 0);
    }

    @Test
    void anEmptyTextRunAndInertMarksAreNoLoss() throws IOException {
        Map<String, byte[]> p = unzip(docx(fixture("/wordprocessing/pages.docx")));
        replace(p, "word/document.xml", "<w:body>", "<w:body><w:p><w:r><w:t></w:t></w:r></w:p>"
                + "<w:bookmarkEnd w:id=\"77\"/><w:tbl><w:tblGrid><w:gridCol w:w=\"900\"/></w:tblGrid>"
                + "<w:tr><w:tc><w:tcPr><w:vMerge w:val=\"restart\"/></w:tcPr><w:p/></w:tc></w:tr></w:tbl>");
        byte[] source = zip(p);
        String lost = PackagePassthrough.losses(source, PackagePassthrough.carry(source, docx(source)))
                .toString();
        assertFalse(lost.indexOf("unsupported markup") >= 0, lost);
    }

    @Test
    void sourceTableBordersColumnBreaksAndTrackedFieldCodeSurviveASave() throws IOException {
        Map<String, byte[]> p = unzip(docx(fixture("/wordprocessing/pages.docx")));
        replace(p, "word/document.xml", "<w:body>", "<w:body>"
                + "<w:p><w:pPr><w:sectPr><w:type w:val=\"continuous\"/><w:cols w:num=\"2\"/></w:sectPr>"
                + "</w:pPr><w:r><w:br w:type=\"column\"/></w:r></w:p>"
                + "<w:p><w:r><w:fldChar w:fldCharType=\"begin\"/></w:r><w:ins w:id=\"1\" w:author=\"a\">"
                + "<w:r><w:instrText>HYPERLINK \"https://new.example/\"</w:instrText></w:r></w:ins>"
                + "<w:del w:id=\"2\" w:author=\"a\"><w:r><w:delInstrText>HYPERLINK \"https://old.example/\""
                + "</w:delInstrText></w:r></w:del><w:r><w:fldChar w:fldCharType=\"separate\"/></w:r>"
                + "<w:r><w:t>link</w:t></w:r><w:r><w:fldChar w:fldCharType=\"end\"/></w:r></w:p>"
                + "<w:tbl><w:tblPr><w:tblBorders><w:top w:val=\"single\" w:sz=\"4\" w:space=\"0\""
                + " w:color=\"AEAAAA\"/></w:tblBorders></w:tblPr><w:tblGrid><w:gridCol w:w=\"900\"/>"
                + "</w:tblGrid><w:tr><w:tc><w:p><w:r><w:t>cell</w:t></w:r></w:p></w:tc></w:tr></w:tbl>");
        String doc = new String(unzip(docx(zip(p))).get("word/document.xml"), "UTF-8");
        assertTrue(doc.indexOf("<w:br w:type=\"column\"/>") > 0, doc);
        assertTrue(doc.indexOf("w:color=\"AEAAAA\"") > 0, doc);
        // the old target stays the tracked deletion it was, never part of the live instruction
        int old = doc.indexOf("old.example");
        assertTrue(old > 0 && doc.lastIndexOf("<w:delInstrText>", old) > doc.lastIndexOf("<w:instrText", old), doc);
        assertEquals(old, doc.lastIndexOf("old.example"), doc);
        assertTrue(doc.indexOf("new.example") > 0, doc);
    }

    @Test
    void aContentFreeRunIsNoLoss() throws IOException {
        Map<String, byte[]> p = unzip(docx(fixture("/wordprocessing/pages.docx")));
        replace(p, "word/document.xml", "<w:body>", "<w:body><w:p><w:r w:rsidR=\"1\"><w:rPr>"
                + "<w:emboss/></w:rPr></w:r><w:r/></w:p><w:p><w:r><w:rPr/><w:cn1Unknown/></w:r></w:p>");
        byte[] source = zip(p);
        String lost = PackagePassthrough.losses(source, PackagePassthrough.carry(source, docx(source)))
                .toString();
        // nothing of the empty runs is named; a run with a child of its own still is
        assertFalse(lost.indexOf("emboss") >= 0, lost);
        assertTrue(lost.indexOf("cn1Unknown") >= 0, lost);
    }

    @Test
    void keepsABuiltInCharacterStyleReference() throws IOException {
        Map<String, byte[]> p = unzip(docx(fixture("/wordprocessing/pages.docx")));
        replace(p, "word/document.xml", "<w:body>", "<w:body><w:p><w:r><w:rPr><w:rStyle w:val=\"Hyperlink\"/>"
                + "</w:rPr><w:t>styled run</w:t></w:r></w:p>");
        byte[] source = zip(p);
        byte[] saved = PackagePassthrough.carry(source, docx(source));
        String doc = str(unzip(saved).get("word/document.xml"));
        int at = doc.indexOf("styled run");
        assertTrue(at > 0 && doc.lastIndexOf("<w:rStyle w:val=\"Hyperlink\"/>", at) > doc.lastIndexOf("<w:r>", at), doc);
        assertFalse(PackagePassthrough.losses(source, saved).toString().indexOf("rStyle") >= 0);
    }

    @Test
    void keepsAnUneditedHeaderDrawingWithItsRelationship() throws IOException {
        Map<String, byte[]> p = unzip(docx(fixture("/wordprocessing/pages.docx")));
        String vml = "<w:p><w:r><w:pict xmlns:v=\"urn:schemas-microsoft-com:vml\" xmlns:o=\"urn:schemas-microsoft-com:"
                + "office:office\"><v:shape id=\"cn1Logo\" style=\"width:20pt;height:10pt\"><v:imagedata r:id=\"rIdLogo\""
                + " o:title=\"\"/></v:shape></w:pict></w:r></w:p>";
        replace(p, "word/header1.xml", "</w:hdr>", vml + "</w:hdr>");
        p.put("word/_rels/header1.xml.rels", rels("<Relationship Id=\"rIdLogo\" Type=\"" + R + "image\""
                + " Target=\"media/cn1logo.png\"/>"));
        p.put("word/media/cn1logo.png", new byte[] {(byte) 0x89, 'P', 'N', 'G', 13, 10, 26, 10});
        if (str(p.get("[Content_Types].xml")).indexOf("Extension=\"png\"") < 0) {
            replace(p, "[Content_Types].xml", "</Types>", "<Default Extension=\"png\" ContentType=\"image/png\"/></Types>");
        }
        byte[] source = zip(p);
        byte[] saved = PackagePassthrough.carry(source, docx(source));
        Map<String, byte[]> s = unzip(saved);
        String header = null;
        String name = null;
        for (Map.Entry<String, byte[]> e : s.entrySet()) {
            if (str(e.getValue()).indexOf("cn1Logo") >= 0) {
                header = str(e.getValue());
                name = e.getKey();
            }
        }
        assertTrue(header != null && header.indexOf("<v:imagedata r:id=\"rIdCn1Kheader1.xml-rIdLogo\"") >= 0, header);
        String relPart = name.substring(0, name.lastIndexOf('/') + 1) + "_rels/" + name.substring(name.lastIndexOf('/') + 1) + ".rels";
        String r = str(s.get(relPart));
        int at = r.indexOf("Id=\"rIdCn1Kheader1.xml-rIdLogo\"");
        assertTrue(at >= 0, r);
        int t = r.indexOf("Target=\"/", at);
        String target = r.substring(t + 9, r.indexOf('"', t + 9));
        assertTrue(s.containsKey(target), target);
        String lost = PackagePassthrough.losses(source, saved).toString();
        assertFalse(lost.indexOf("pict") >= 0 || lost.indexOf("imagedata") >= 0, lost);
    }

    @Test
    void namesUnknownElementsButNotReEncodings() throws IOException {
        Map<String, byte[]> p = unzip(docx(fixture("/wordprocessing/pages.docx")));
        // an element no list knows about, and spelling bookkeeping that is only re-encoded
        replace(p, "word/document.xml", "<w:body>", "<w:body><w:p><w:r><w:t>x</w:t></w:r><w:proofErr w:type=\"spellStart\"/>"
                + "<w:r><w:rPr><w:fooBar/></w:rPr><w:t>y</w:t></w:r></w:p>");
        byte[] source = zip(p);
        List<String> lost = PackagePassthrough.losses(source, PackagePassthrough.carry(source, docx(source)));
        assertEquals(1, lost.size(), lost.toString());
        assertEquals("unsupported markup (fooBar)", lost.get(0));
    }

    @Test
    void ownDocxLosesNothing() throws IOException {
        byte[] own = docx(fixture("/wordprocessing/pages.docx"));
        byte[] again = PackagePassthrough.carry(own, docx(own));
        assertEquals(new ArrayList<String>(), PackagePassthrough.losses(own, again));
    }

    @Test
    void xlsxKeepsSheetProtectionAndSourceDxfs() throws IOException {
        Map<String, byte[]> p = unzip(fixture("/spreadsheet-fixtures/calc.xlsx"));
        String lock = "<sheetProtection algorithmName=\"SHA-512\" hashValue=\"aGFzaA==\" "
                + "saltValue=\"c2FsdA==\" spinCount=\"100000\" sheet=\"1\" formatCells=\"0\"/>";
        replace(p, "xl/worksheets/sheet1.xml", "</sheetData><mergeCells count=\"1\"><mergeCell ref=\"A15:B15\"/></mergeCells>",
                "</sheetData>" + lock + "<mergeCells count=\"1\"><mergeCell ref=\"A15:B15\"/></mergeCells>"
                + "<conditionalFormatting sqref=\"A1\"><cfRule type=\"cellIs\" dxfId=\"0\" priority=\"1\" "
                + "operator=\"greaterThan\"><formula>1</formula></cfRule></conditionalFormatting>");
        replace(p, "xl/styles.xml", "</styleSheet>", "<dxfs count=\"1\"><dxf><fill><patternFill>"
                + "<bgColor theme=\"4\" tint=\"0.39994506668294322\"/></patternFill></fill></dxf></dxfs></styleSheet>");
        byte[] source = zip(p);
        Workbook book = Workbook.read(new ByteArrayInputStream(source), Workbook.Format.XLSX);
        assertTrue(book.getSheet(0).isProtected());
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        book.write(out, Workbook.Format.XLSX);
        Map<String, byte[]> saved = unzip(out.toByteArray());
        // the password hash and every lock as read, not a passwordless default
        assertTrue(str(saved.get("xl/worksheets/sheet1.xml")).contains(lock));
        // the theme colour the model cannot hold is the source's record
        assertTrue(str(saved.get("xl/styles.xml")).contains("<bgColor theme=\"4\" tint=\"0.39994506668294322\"/>"));
        book.getSheet(0).setProtected(false);
        book.getSheet(0).setProtected(true);
        out = new ByteArrayOutputStream();
        book.write(out, Workbook.Format.XLSX);
        String again = str(unzip(out.toByteArray()).get("xl/worksheets/sheet1.xml"));
        assertTrue(again.contains("<sheetProtection") && !again.contains("hashValue"));
    }

    @Test
    void xlsxKeepsEveryRuleOfOneRangeWithItsOwnDxf() throws IOException {
        Map<String, byte[]> p = unzip(fixture("/spreadsheet-fixtures/calc.xlsx"));
        String cf = "<conditionalFormatting sqref=\"A1:A5\">"
                + "<cfRule type=\"cellIs\" dxfId=\"1\" priority=\"2\" operator=\"lessThanOrEqual\"><formula>1</formula></cfRule>"
                + "<cfRule type=\"cellIs\" dxfId=\"0\" priority=\"3\" operator=\"greaterThanOrEqual\"><formula>1000</formula></cfRule>"
                + "<cfRule type=\"cellIs\" dxfId=\"2\" priority=\"1\" stopIfTrue=\"1\" operator=\"lessThan\"><formula>0</formula></cfRule>"
                + "</conditionalFormatting>";
        replace(p, "xl/worksheets/sheet1.xml", "</sheetData>", "</sheetData>" + cf);
        String[] fills = {"theme=\"5\" tint=\"0.79998168889431442\"", "theme=\"8\" tint=\"0.79998168889431442\"",
            "theme=\"9\" tint=\"0.79998168889431442\""};
        StringBuilder dxfs = new StringBuilder("<dxfs count=\"3\">");
        for (String f : fills) {
            // the same number format on each: the records differ only where the model does not look
            dxfs.append("<dxf><numFmt numFmtId=\"2\" formatCode=\"0.00\"/><fill><patternFill><bgColor ")
                    .append(f).append("/></patternFill></fill></dxf>");
        }
        replace(p, "xl/styles.xml", "</styleSheet>", dxfs + "</dxfs></styleSheet>");
        Workbook book = Workbook.read(new ByteArrayInputStream(zip(p)), Workbook.Format.XLSX);
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        book.write(out, Workbook.Format.XLSX);
        Map<String, byte[]> saved = unzip(out.toByteArray());
        String sheet = str(saved.get("xl/worksheets/sheet1.xml"));
        String styles = str(saved.get("xl/styles.xml"));
        assertTrue(sheet.contains("operator=\"lessThanOrEqual\"") && sheet.contains("operator=\"greaterThanOrEqual\"")
                && sheet.contains("stopIfTrue=\"1\""), sheet);
        for (String f : fills) {
            assertTrue(styles.contains("<bgColor " + f + "/>"), f);
        }
        // the rule the model holds keeps its look, the theme colour resolved
        assertEquals(1, book.getSheet(0).getConditionalFormats().size());
        assertTrue(book.getSheet(0).getConditionalFormats().get(0).getFormat().getFillThemeColor() == 9);
        // edited, the rules are the model's
        book.getSheet(0).setConditionalFormats(new java.util.ArrayList<com.codename1.spreadsheet.ConditionalFormat>());
        out = new ByteArrayOutputStream();
        book.write(out, Workbook.Format.XLSX);
        assertFalse(str(unzip(out.toByteArray()).get("xl/worksheets/sheet1.xml")).contains("lessThanOrEqual"));
    }

    @Test
    void xlsxKeepsValidationAttributesWhileUnedited() throws IOException {
        Map<String, byte[]> p = unzip(fixture("/spreadsheet-fixtures/calc.xlsx"));
        String dv = "<dataValidations count=\"2\"><dataValidation type=\"list\" allowBlank=\"1\" showDropDown=\"1\" "
                + "showInputMessage=\"1\" promptTitle=\"Pick\" prompt=\"One of them\" sqref=\"B2 D4:D9\">"
                + "<formula1>$H$1:$H$4</formula1></dataValidation><dataValidation type=\"date\" operator=\"greaterThan\" "
                + "errorTitle=\"Late\" sqref=\"C3\"><formula1>40000</formula1></dataValidation></dataValidations>";
        replace(p, "xl/worksheets/sheet1.xml", "</sheetData>", "</sheetData>" + dv);
        Workbook book = Workbook.read(new ByteArrayInputStream(zip(p)), Workbook.Format.XLSX);
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        book.write(out, Workbook.Format.XLSX);
        assertTrue(str(unzip(out.toByteArray()).get("xl/worksheets/sheet1.xml")).contains(dv));
        book.getSheet(0).setDataValidations(new ArrayList<com.codename1.spreadsheet.DataValidation>());
        out = new ByteArrayOutputStream();
        book.write(out, Workbook.Format.XLSX);
        assertFalse(str(unzip(out.toByteArray()).get("xl/worksheets/sheet1.xml")).contains("promptTitle"));
    }

    @Test
    void xlsmKeepsMacrosAndNamesPivotTables() throws IOException {
        byte[] plain = xlsx(fixture("/spreadsheet-fixtures/calc.xlsx"));
        assertEquals(new ArrayList<String>(), PackagePassthrough.losses(plain,
                PackagePassthrough.carry(plain, xlsx(plain))));
        Map<String, byte[]> p = unzip(plain);
        addRel(p, "xl/_rels/workbook.xml.rels", MS + "2006/relationships/vbaProject", "vbaProject.bin");
        p.put("xl/vbaProject.bin", new byte[]{9, 8, 7});
        override(p, "/xl/vbaProject.bin", "application/vnd.ms-office.vbaProject");
        replace(p, "[Content_Types].xml", "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet.main+xml",
                "application/vnd.ms-excel.sheet.macroEnabled.main+xml");
        p.put("xl/pivotTables/pivotTable1.xml", utf("<pivotTableDefinition xmlns=\"http://schemas."
                + "openxmlformats.org/spreadsheetml/2006/main\"/>"));
        override(p, "/xl/pivotTables/pivotTable1.xml",
                "application/vnd.openxmlformats-officedocument.spreadsheetml.pivotTable+xml");
        byte[] source = zip(p);
        byte[] written = xlsx(source);
        report("xlsm", source, written, new String[]{"xl/vbaProject.bin"});
        byte[] saved = PackagePassthrough.carry(source, written);
        Map<String, byte[]> s = unzip(saved);
        assertTrue(s.containsKey("xl/vbaProject.bin"));
        assertTrue(str(s.get("[Content_Types].xml")).contains("sheet.macroEnabled.main+xml"));
        Workbook.read(new ByteArrayInputStream(saved), Workbook.Format.XLSX);
        assertTrue(PackagePassthrough.losses(source, saved).contains("pivot tables"));
    }

    private static java.util.Set<String> unedited(Workbook book) {
        java.util.Set<String> names = new java.util.HashSet<String>();
        for (int i = 0; i < book.getSheetCount(); i++) {
            if (book.getSheet(i).isUneditedSinceRead()) {
                names.add(book.getSheet(i).getName());
            }
        }
        return names;
    }

    @Test
    void pivotTablesStayWhileTheirSheetsAreUnedited() throws IOException {
        byte[] plain = xlsx(fixture("/spreadsheet-fixtures/calc.xlsx"));
        Map<String, byte[]> p = unzip(plain);
        String book = mainOf(p);
        String bookRels = "xl/_rels/workbook.xml.rels";
        String sheet = Workbook.read(new ByteArrayInputStream(plain), Workbook.Format.XLSX)
                .getSheet(0).getName();
        String cacheRel = "rIdTest" + p.size();
        addRel(p, bookRels, R + "pivotCacheDefinition", "pivotCache/pivotCacheDefinition1.xml");
        replace(p, book, "</workbook>", "<pivotCaches><pivotCache cacheId=\"7\" r:id=\"" + cacheRel
                + "\"/></pivotCaches></workbook>");
        p.put("xl/pivotCache/pivotCacheDefinition1.xml", utf("<pivotCacheDefinition xmlns=\"http://"
                + "schemas.openxmlformats.org/spreadsheetml/2006/main\"><cacheSource type=\"worksheet\">"
                + "<worksheetSource ref=\"A1:B2\" sheet=\"" + sheet + "\"/></cacheSource>"
                + "</pivotCacheDefinition>"));
        override(p, "/xl/pivotCache/pivotCacheDefinition1.xml",
                "application/vnd.openxmlformats-officedocument.spreadsheetml.pivotCacheDefinition+xml");
        p.put("xl/pivotTables/pivotTable1.xml", utf("<pivotTableDefinition xmlns=\"http://schemas."
                + "openxmlformats.org/spreadsheetml/2006/main\" cacheId=\"7\"/>"));
        override(p, "/xl/pivotTables/pivotTable1.xml",
                "application/vnd.openxmlformats-officedocument.spreadsheetml.pivotTable+xml");
        p.put("xl/pivotTables/_rels/pivotTable1.xml.rels", rels("<Relationship Id=\"rId1\" Type=\""
                + R + "pivotCacheDefinition\" Target=\"../pivotCache/pivotCacheDefinition1.xml\"/>"));
        addRel(p, "xl/worksheets/_rels/sheet1.xml.rels", R + "pivotTable", "../pivotTables/pivotTable1.xml");
        byte[] source = zip(p);
        ByteArrayOutputStream o = new ByteArrayOutputStream();
        Workbook same = Workbook.read(new ByteArrayInputStream(source), Workbook.Format.XLSX);
        same.write(o, Workbook.Format.XLSX);
        byte[] kept = PackagePassthrough.carry(source, o.toByteArray(), unedited(same));
        assertFalse(PackagePassthrough.losses(source, kept).contains("pivot tables"));
        assertTrue(str(unzip(kept).get(book)).contains("<pivotCache cacheId=\"7\""));
        Workbook.read(new ByteArrayInputStream(kept), Workbook.Format.XLSX);
        // plain already holds xlsx()'s own edit, so this one changes another cell
        Workbook changed = Workbook.read(new ByteArrayInputStream(source), Workbook.Format.XLSX);
        changed.getSheet(0).setCellValue(41, 0, "edited again");
        o.reset();
        changed.write(o, Workbook.Format.XLSX);
        byte[] edited = PackagePassthrough.carry(source, o.toByteArray(), unedited(changed));
        assertTrue(PackagePassthrough.losses(source, edited).contains("pivot tables"));
    }

    @Test
    void uneditedChartsComeBackVerbatimOnlyForUneditedSheets() throws IOException {
        Workbook made = new Workbook();
        com.codename1.spreadsheet.Sheet s = made.addSheet("Data");
        for (int r = 0; r < 4; r++) {
            s.setCellValue(r, 0, "row" + r);
            s.setCellValue(r, 1, Double.valueOf(r + 1));
        }
        s.addChart(new com.codename1.spreadsheet.SheetChart(com.codename1.spreadsheet.SheetChart.COLUMN,
                0, 0, 3, 1));
        s.addChart(new com.codename1.spreadsheet.SheetChart(com.codename1.spreadsheet.SheetChart.LINE,
                0, 0, 3, 1));
        ByteArrayOutputStream o = new ByteArrayOutputStream();
        made.write(o, Workbook.Format.XLSX);
        Map<String, byte[]> p = unzip(o.toByteArray());
        List<String> charts = new ArrayList<String>();
        for (String name : p.keySet()) {
            if (name.startsWith("xl/charts/chart") && name.endsWith(".xml")) {
                charts.add(name);
            }
        }
        assertEquals(2, charts.size());
        // a mark the chart model cannot hold, so only a verbatim carry keeps it
        for (String c : charts) {
            String x = str(p.get(c));
            int at = x.lastIndexOf("</");
            p.put(c, utf(x.substring(0, at) + "<!--source " + c + "-->" + x.substring(at)));
        }
        byte[] source = zip(p);

        Workbook same = Workbook.read(new ByteArrayInputStream(source), Workbook.Format.XLSX);
        assertTrue(same.getSheet(0).isUneditedSinceRead());
        o.reset();
        same.write(o, Workbook.Format.XLSX);
        byte[] written = o.toByteArray();
        Map<String, byte[]> kept = unzip(PackagePassthrough.carry(source, written, unedited(same)));
        for (String c : charts) {
            assertArrayEquals(p.get(c), kept.get(c), c);
        }

        Workbook changed = Workbook.read(new ByteArrayInputStream(source), Workbook.Format.XLSX);
        List<com.codename1.spreadsheet.SheetChart> list = new ArrayList<com.codename1.spreadsheet.SheetChart>(
                changed.getSheet(0).getCharts());
        list.set(0, list.get(0).withTitle("Edited"));
        changed.getSheet(0).setCharts(list);
        assertFalse(changed.getSheet(0).isUneditedSinceRead());
        o.reset();
        changed.write(o, Workbook.Format.XLSX);
        Map<String, byte[]> edited = unzip(PackagePassthrough.carry(source, o.toByteArray(),
                unedited(changed)));
        for (String c : charts) {
            assertFalse(str(edited.get(c)).contains("<!--source"), c);
        }

        // the writer's drawing names one chart fewer: nothing pairs, even for an unedited sheet
        Map<String, byte[]> fewer = unzip(written);
        String drawing = null;
        for (String name : fewer.keySet()) {
            if (name.startsWith("xl/drawings/drawing") && name.endsWith(".xml")) {
                drawing = name;
            }
        }
        String d = str(fewer.get(drawing));
        int last = d.lastIndexOf("<xdr:twoCellAnchor");
        int end = d.indexOf("</xdr:twoCellAnchor>", last);
        assertTrue(last >= 0 && end > last, d);
        fewer.put(drawing, utf(d.substring(0, last) + d.substring(end + "</xdr:twoCellAnchor>".length())));
        Map<String, byte[]> mismatched = unzip(PackagePassthrough.carry(source, zip(fewer),
                unedited(same)));
        for (String c : charts) {
            byte[] b = mismatched.get(c);
            assertTrue(b == null || !str(b).contains("<!--source"), c);
        }
    }

    @Test
    void carriedDrawingKeepsALinkToAPlaceInTheWorkbook() throws IOException {
        Workbook made = new Workbook();
        made.addSheet("Data").setCellValue(0, 0, "x");
        ByteArrayOutputStream o = new ByteArrayOutputStream();
        made.write(o, Workbook.Format.XLSX);
        Map<String, byte[]> p = unzip(o.toByteArray());
        String sheet = "xl/worksheets/sheet1.xml";
        // a shape whose click goes to a cell: its relationship names "#Data!A1", not a part
        String drawing = "<xdr:wsDr xmlns:xdr=\"http://schemas.openxmlformats.org/drawingml/2006/"
                + "spreadsheetDrawing\" xmlns:a=\"http://schemas.openxmlformats.org/drawingml/2006/main\" "
                + "xmlns:r=\"" + R.substring(0, R.length() - 1) + "\"><xdr:absoluteAnchor><xdr:pos x=\"0\" "
                + "y=\"0\"/><xdr:ext cx=\"10\" cy=\"10\"/><xdr:sp><xdr:nvSpPr><xdr:cNvPr id=\"2\" name=\"Go\">"
                + "<a:hlinkClick r:id=\"rIdL\"/></xdr:cNvPr><xdr:cNvSpPr/></xdr:nvSpPr><xdr:spPr/></xdr:sp>"
                + "<xdr:clientData/></xdr:absoluteAnchor></xdr:wsDr>";
        p.put("xl/drawings/drawing1.xml", utf(drawing));
        p.put("xl/drawings/_rels/drawing1.xml.rels", rels("<Relationship Id=\"rIdL\" Type=\"" + R
                + "hyperlink\" Target=\"#Data!A1\"/>"));
        override(p, "/xl/drawings/drawing1.xml", "application/vnd.openxmlformats-officedocument.drawing+xml");
        p.put("xl/worksheets/_rels/sheet1.xml.rels", rels("<Relationship Id=\"rIdD\" Type=\"" + R
                + "drawing\" Target=\"../drawings/drawing1.xml\"/>"));
        replace(p, sheet, "</worksheet>", "<drawing r:id=\"rIdD\"/></worksheet>");
        byte[] source = zip(p);

        Workbook same = Workbook.read(new ByteArrayInputStream(source), Workbook.Format.XLSX);
        o.reset();
        same.write(o, Workbook.Format.XLSX);
        Map<String, byte[]> kept = unzip(PackagePassthrough.carry(source, o.toByteArray(), unedited(same)));
        String carried = null;
        for (Map.Entry<String, byte[]> e : kept.entrySet()) {
            if (e.getKey().startsWith("xl/drawings/") && e.getKey().endsWith(".xml")
                    && str(e.getValue()).indexOf("name=\"Go\"") >= 0) {
                carried = e.getKey();
            }
        }
        assertTrue(carried != null, kept.keySet().toString());
        String relPath = "xl/drawings/_rels/" + carried.substring("xl/drawings/".length()) + ".rels";
        String linkRels = str(kept.get(relPath));
        assertTrue(linkRels.indexOf("Target=\"#Data!A1\"") >= 0, linkRels);
        assertFalse(kept.containsKey("xl/drawings/#Data!A1"));
    }

    @Test
    void uneditedSheetKeepsItsControlsVmlAndShapeDrawing() throws IOException {
        Workbook made = new Workbook();
        made.addSheet("Data").setCellValue(0, 0, "x");
        ByteArrayOutputStream o = new ByteArrayOutputStream();
        made.write(o, Workbook.Format.XLSX);
        Map<String, byte[]> p = unzip(o.toByteArray());
        String sheet = "xl/worksheets/sheet1.xml";
        String vml = "<xml xmlns:v=\"urn:schemas-microsoft-com:vml\" xmlns:x=\"urn:schemas-microsoft-com:"
                + "office:excel\"><v:shape id=\"_x0000_s1025\"><x:ClientData ObjectType=\"Checkbox\">"
                + "<x:Checked>1</x:Checked></x:ClientData></v:shape></xml>";
        String drawing = "<xdr:wsDr xmlns:xdr=\"http://schemas.openxmlformats.org/drawingml/2006/"
                + "spreadsheetDrawing\"><!--shapes the model does not hold--></xdr:wsDr>";
        p.put("xl/drawings/vmlDrawing1.vml", utf(vml));
        p.put("xl/drawings/drawing1.xml", utf(drawing));
        replace(p, "[Content_Types].xml", "</Types>", "<Default Extension=\"vml\" ContentType=\""
                + "application/vnd.openxmlformats-officedocument.vmlDrawing\"/></Types>");
        override(p, "/xl/drawings/drawing1.xml", "application/vnd.openxmlformats-officedocument.drawing+xml");
        p.put("xl/worksheets/_rels/sheet1.xml.rels", rels("<Relationship Id=\"rIdD\" Type=\"" + R
                + "drawing\" Target=\"../drawings/drawing1.xml\"/><Relationship Id=\"rIdV\" Type=\"" + R
                + "vmlDrawing\" Target=\"../drawings/vmlDrawing1.vml\"/>"));
        replace(p, sheet, "</worksheet>", "<drawing r:id=\"rIdD\"/><legacyDrawing r:id=\"rIdV\"/></worksheet>");
        byte[] source = zip(p);

        Workbook same = Workbook.read(new ByteArrayInputStream(source), Workbook.Format.XLSX);
        o.reset();
        same.write(o, Workbook.Format.XLSX);
        Map<String, byte[]> kept = unzip(PackagePassthrough.carry(source, o.toByteArray(), unedited(same)));
        String s = str(kept.get(sheet));
        assertTrue(s.indexOf("<drawing ") >= 0 && s.indexOf("<drawing ") < s.indexOf("<legacyDrawing "), s);
        boolean vmlKept = false;
        boolean drawingKept = false;
        for (Map.Entry<String, byte[]> e : kept.entrySet()) {
            vmlKept |= vml.equals(str(e.getValue()));
            drawingKept |= drawing.equals(str(e.getValue()));
        }
        assertTrue(vmlKept && drawingKept);
        Workbook.read(new ByteArrayInputStream(PackagePassthrough.carry(source, o.toByteArray(),
                unedited(same))), Workbook.Format.XLSX);

        Workbook changed = Workbook.read(new ByteArrayInputStream(source), Workbook.Format.XLSX);
        changed.getSheet(0).setCellValue(1, 0, "edited");
        o.reset();
        changed.write(o, Workbook.Format.XLSX);
        String e = str(unzip(PackagePassthrough.carry(source, o.toByteArray(), unedited(changed))).get(sheet));
        assertFalse(e.indexOf("<legacyDrawing ") >= 0, e);

        // a legacy drawing with comment boxes needs the comments the writer did not write
        p.put("xl/drawings/vmlDrawing1.vml", utf(vml.replace("Checkbox", "Note")));
        source = zip(p);
        Workbook notes = Workbook.read(new ByteArrayInputStream(source), Workbook.Format.XLSX);
        o.reset();
        notes.write(o, Workbook.Format.XLSX);
        String n = str(unzip(PackagePassthrough.carry(source, o.toByteArray(), unedited(notes))).get(sheet));
        assertFalse(n.indexOf("<legacyDrawing ") >= 0, n);
    }

    @Test
    void pptmKeepsMacros() throws IOException {
        byte[] plain = new Presentation().toBytes(Presentation.Format.PPTX);
        plain = pptx(plain);
        Map<String, byte[]> p = unzip(plain);
        String main = mainOf(p);
        String rels = main.substring(0, main.lastIndexOf('/') + 1) + "_rels/"
                + main.substring(main.lastIndexOf('/') + 1) + ".rels";
        addRel(p, rels, MS + "2006/relationships/vbaProject", "vbaProject.bin");
        p.put("ppt/vbaProject.bin", new byte[]{5});
        override(p, "/ppt/vbaProject.bin", "application/vnd.ms-office.vbaProject");
        addRel(p, "_rels/.rels", R + "extended-properties", "docProps/app.xml");
        p.put("docProps/app.xml", utf("<Properties xmlns=\"http://schemas.openxmlformats.org/officeDocument/"
                + "2006/extended-properties\"/>"));
        override(p, "/docProps/app.xml", "application/vnd.openxmlformats-officedocument.extended-properties+xml");
        replace(p, "[Content_Types].xml", "presentationml.presentation.main+xml",
                "MACRO_PLACEHOLDER");
        replace(p, "[Content_Types].xml", "application/vnd.openxmlformats-officedocument.MACRO_PLACEHOLDER",
                "application/vnd.ms-powerpoint.presentation.macroEnabled.main+xml");
        byte[] source = zip(p);
        byte[] written = pptx(source);
        report("pptm", source, written, new String[]{"ppt/vbaProject.bin", "docProps/app.xml"});
        byte[] saved = PackagePassthrough.carry(source, written);
        Map<String, byte[]> s = unzip(saved);
        assertTrue(s.containsKey("ppt/vbaProject.bin"));
        assertTrue(s.containsKey("docProps/app.xml"));
        assertTrue(str(s.get("[Content_Types].xml")).contains("presentation.macroEnabled.main+xml"));
        Presentation.read(new ByteArrayInputStream(saved), Presentation.Format.PPTX);
        assertEquals(new ArrayList<String>(), PackagePassthrough.losses(source, saved));
    }

    @Test
    void pptxKeepsSmartArtTheModelLeavesOut() throws IOException {
        Map<String, byte[]> p = unzip(pptx(new Presentation().withSlides(java.util.Collections.singletonList(
                new com.codename1.presentation.Slide("s1"))).toBytes(Presentation.Format.PPTX)));
        String slide = "ppt/slides/slide1.xml";
        String rels = "ppt/slides/_rels/slide1.xml.rels";
        assertTrue(p.containsKey(slide));
        String dgm = "application/vnd.openxmlformats-officedocument.drawingml.diagram";
        p.put(rels, utf(str(p.get(rels)).replace("</Relationships>",
                "<Relationship Id=\"rIdD\" Type=\"" + R + "diagramData\" Target=\"../diagrams/data1.xml\"/>"
                + "<Relationship Id=\"rIdL\" Type=\"" + R + "diagramLayout\" Target=\"../diagrams/layout1.xml\"/>"
                + "<Relationship Id=\"rIdW\" Type=\"" + MS + "2007/relationships/diagramDrawing\" "
                + "Target=\"../diagrams/drawing1.xml\"/></Relationships>")));
        p.put("ppt/diagrams/data1.xml", utf("<dgm:dataModel xmlns:dgm=\"http://schemas.openxmlformats.org/"
                + "drawingml/2006/diagram\"><dgm:extLst><a:ext xmlns:a=\"http://schemas.openxmlformats.org/"
                + "drawingml/2006/main\" uri=\"x\"><dsp:dataModelExt xmlns:dsp=\"" + MS + "drawing/2008/diagram\""
                + " relId=\"rIdW\"/></a:ext></dgm:extLst></dgm:dataModel>"));
        p.put("ppt/diagrams/layout1.xml", utf("<dgm:layoutDef xmlns:dgm=\"http://schemas.openxmlformats.org/"
                + "drawingml/2006/diagram\" uniqueId=\"urn:test\"/>"));
        p.put("ppt/diagrams/drawing1.xml", utf("<dsp:drawing xmlns:dsp=\"" + MS + "drawing/2008/diagram\"/>"));
        override(p, "/ppt/diagrams/data1.xml", dgm + "Data+xml");
        override(p, "/ppt/diagrams/layout1.xml", dgm + "Layout+xml");
        override(p, "/ppt/diagrams/drawing1.xml", "application/vnd.ms-office.drawingml.diagramDrawing+xml");
        String frame = "<p:graphicFrame><p:nvGraphicFramePr><p:cNvPr id=\"77\" name=\"Diagram 1\"/>"
                + "<p:cNvGraphicFramePr/><p:nvPr/></p:nvGraphicFramePr><p:xfrm><a:off x=\"1\" y=\"2\"/>"
                + "<a:ext cx=\"300\" cy=\"400\"/></p:xfrm><a:graphic><a:graphicData uri=\"http://schemas."
                + "openxmlformats.org/drawingml/2006/diagram\"><dgm:relIds xmlns:dgm=\"http://schemas."
                + "openxmlformats.org/drawingml/2006/diagram\" r:dm=\"rIdD\" r:lo=\"rIdL\"/></a:graphicData>"
                + "</a:graphic></p:graphicFrame>";
        replace(p, slide, "</p:spTree>", frame + "</p:spTree>");
        byte[] source = zip(p);
        byte[] written = pptx(source);
        assertFalse(str(unzip(written).get(slide)).contains("relIds"));
        byte[] saved = PackagePassthrough.carry(source, written);
        Map<String, byte[]> s = unzip(saved);
        String out = str(s.get(slide));
        // the frame comes back as it was read, its relationships renamed and copied with their parts
        assertTrue(out.contains("r:dm=\"rIdCn1KrIdD\" r:lo=\"rIdCn1KrIdL\""), out);
        assertTrue(out.contains("<a:off x=\"1\" y=\"2\"/><a:ext cx=\"300\" cy=\"400\"/>"), out);
        String outRels = str(s.get(rels));
        assertTrue(outRels.contains("Id=\"rIdCn1KrIdD\""), outRels);
        assertTrue(outRels.contains("Id=\"rIdCn1KrIdW\""), outRels);
        assertTrue(str(s.get("ppt/diagrams/data1.xml")).contains("relId=\"rIdCn1KrIdW\""));
        assertTrue(s.containsKey("ppt/diagrams/drawing1.xml"));
        assertTrue(str(s.get("[Content_Types].xml")).contains("diagramLayout+xml"));
        Presentation.read(new ByteArrayInputStream(saved), Presentation.Format.PPTX);
        for (String loss : PackagePassthrough.losses(source, saved)) {
            assertFalse(loss.indexOf("diagram") >= 0 || loss.indexOf("relIds") >= 0, loss);
        }
    }

    @Test
    void pptxKeptFramesFollowTheirSlideWhenReordered() throws IOException {
        java.util.List<com.codename1.presentation.Slide> two = new ArrayList<com.codename1.presentation.Slide>();
        two.add(new com.codename1.presentation.Slide("s1"));
        two.add(new com.codename1.presentation.Slide("s2"));
        Map<String, byte[]> p = unzip(pptx(new Presentation().withSlides(two).toBytes(Presentation.Format.PPTX)));
        for (int n = 1; n <= 2; n++) {
            replace(p, "ppt/slides/slide" + n + ".xml", "</p:spTree>", "<p:graphicFrame><p:nvGraphicFramePr>"
                    + "<p:cNvPr id=\"9" + n + "\" name=\"Object " + n + "\"/><p:cNvGraphicFramePr/><p:nvPr/>"
                    + "</p:nvGraphicFramePr><p:xfrm><a:off x=\"0\" y=\"0\"/><a:ext cx=\"10\" cy=\"10\"/>"
                    + "</p:xfrm><a:graphic><a:graphicData uri=\"http://schemas.openxmlformats.org/"
                    + "presentationml/2006/ole\"><p:oleObj progId=\"Prog" + n + "\"/></a:graphicData>"
                    + "</a:graphic></p:graphicFrame></p:spTree>");
        }
        byte[] source = zip(p);
        Presentation read = Presentation.read(new ByteArrayInputStream(source), Presentation.Format.PPTX);
        java.util.List<com.codename1.presentation.Slide> swapped = new ArrayList<com.codename1.presentation.Slide>();
        swapped.add(read.slides.get(1));
        swapped.add(read.slides.get(0));
        swapped.add(new com.codename1.presentation.Slide("s9"));
        java.util.List<String> sources = new ArrayList<String>();
        for (com.codename1.presentation.Slide sl : swapped) {
            sources.add(sl.getSource());
        }
        assertEquals("ppt/slides/slide2.xml", sources.get(0));
        byte[] written = read.withSlides(swapped).toBytes(Presentation.Format.PPTX);
        Map<String, byte[]> s = unzip(PackagePassthrough.carry(source, written, new HashSet<String>(), sources));
        String first = str(s.get("ppt/slides/slide1.xml"));
        String second = str(s.get("ppt/slides/slide2.xml"));
        assertTrue(first.contains("Prog2") && !first.contains("Prog1"), first);
        assertTrue(second.contains("Prog1") && !second.contains("Prog2"), second);
        assertFalse(str(s.get("ppt/slides/slide3.xml")).contains("oleObj"));
    }

    @Test
    void pptxKeepsUneditedTimingWithSourceShapeIds() throws IOException {
        Map<String, byte[]> p = unzip(pptx(new Presentation().withSlides(java.util.Collections.singletonList(
                new com.codename1.presentation.Slide("s1"))).toBytes(Presentation.Format.PPTX)));
        String slide = "ppt/slides/slide1.xml";
        String timing = "<p:timing><p:tnLst><p:par><p:cTn id=\"1\" dur=\"indefinite\" nodeType=\"tmRoot\">"
                + "<p:childTnLst><p:par><p:cTn id=\"2\" presetClass=\"emph\" presetSubtype=\"cn1test\">"
                + "<p:stCondLst><p:cond delay=\"0\"/></p:stCondLst><p:childTnLst><p:set><p:cBhvr>"
                + "<p:cTn id=\"3\" dur=\"1\"/><p:tgtEl><p:spTgt spid=\"57\"/></p:tgtEl></p:cBhvr>"
                + "<p:to><p:strVal val=\"visible\"/></p:to></p:set></p:childTnLst></p:cTn></p:par>"
                + "</p:childTnLst></p:cTn></p:par></p:tnLst></p:timing>";
        replace(p, slide, "</p:spTree>", "<p:sp><p:nvSpPr><p:cNvPr id=\"57\" name=\"Box\"/><p:cNvSpPr/>"
                + "<p:nvPr/></p:nvSpPr><p:spPr><a:xfrm><a:off x=\"0\" y=\"0\"/><a:ext cx=\"100\" cy=\"100\"/>"
                + "</a:xfrm><a:prstGeom prst=\"rect\"><a:avLst/></a:prstGeom></p:spPr></p:sp></p:spTree>");
        replace(p, slide, "</p:sld>", timing + "</p:sld>");
        byte[] source = zip(p);
        Presentation read = Presentation.read(new ByteArrayInputStream(source), Presentation.Format.PPTX);
        String kept = str(unzip(PackagePassthrough.carry(source, read.toBytes(Presentation.Format.PPTX))).get(slide));
        assertTrue(kept.contains("cNvPr id=\"57\""), kept);
        assertTrue(kept.contains(timing), kept);
        assertFalse(kept.contains("cn1-timing"), kept);
        // with its target gone the source timing would point at nothing, so it is not kept
        com.codename1.presentation.Slide edited = read.slides.get(0).remove(read.slides.get(0).indexOf("e57"));
        String fresh = str(unzip(PackagePassthrough.carry(source, read.withSlides(
                java.util.Collections.singletonList(edited)).toBytes(Presentation.Format.PPTX))).get(slide));
        assertFalse(fresh.contains("cn1test"), fresh);
    }

    @Test
    void odfKeepsMacroLibrariesAndSettings() throws IOException {
        byte[] odt = odf(Document.read(new ByteArrayInputStream(docx(fixture("/wordprocessing/pages.docx"))),
                Document.Format.DOCX), null, null);
        byte[] ods = odf(null, Workbook.read(new ByteArrayInputStream(fixture("/spreadsheet-fixtures/calc.ods")),
                Workbook.Format.ODS), null);
        byte[] odp = odf(null, null, new Presentation());
        String[] names = {"odt", "ods", "odp"};
        byte[][] all = {odt, ods, odp};
        for (int i = 0; i < all.length; i++) {
            byte[] plain = all[i];
            assertEquals(new ArrayList<String>(), PackagePassthrough.losses(plain,
                    PackagePassthrough.carry(plain, rewrite(names[i], plain))), names[i]);
            Map<String, byte[]> p = unzip(plain);
            p.put("Basic/Standard/Module1.xml", utf("<script:module xmlns:script=\"urn:s\"/>"));
            p.put("Basic/script-lc.xml", utf("<library:libraries xmlns:library=\"urn:l\"/>"));
            p.put("Configurations2/accelerator/current.xml", utf("<a/>"));
            replace(p, "META-INF/manifest.xml", "</manifest:manifest>",
                    "<manifest:file-entry manifest:full-path=\"Basic/\" manifest:media-type=\"\"/>"
                    + "<manifest:file-entry manifest:full-path=\"Basic/Standard/Module1.xml\" "
                    + "manifest:media-type=\"text/xml\"/></manifest:manifest>");
            byte[] source = zip(p);
            byte[] written = rewrite(names[i], source);
            String[] carried = {"Basic/Standard/Module1.xml", "Basic/script-lc.xml",
                "Configurations2/accelerator/current.xml"};
            report(names[i], source, written, carried);
            byte[] saved = PackagePassthrough.carry(source, written);
            Map<String, byte[]> s = unzip(saved);
            for (String c : carried) {
                assertTrue(s.containsKey(c), names[i] + " " + c);
            }
            assertTrue(str(s.get("META-INF/manifest.xml")).contains("Basic/Standard/Module1.xml"));
            assertEquals("mimetype", firstEntry(saved));
            assertEquals(new ArrayList<String>(), PackagePassthrough.losses(source, saved), names[i]);
        }
    }

    @Test
    void fixturesFromOtherProducersRoundTrip() throws IOException {
        byte[] docx = fixture("/wordprocessing/pages.docx");
        byte[] xlsx = fixture("/spreadsheet-fixtures/calc.xlsx");
        byte[] ods = fixture("/spreadsheet-fixtures/calc.ods");
        report("pages.docx", docx, docx(docx), new String[0]);
        report("calc.xlsx", xlsx, xlsx(xlsx), new String[0]);
        report("calc.ods", ods, rewrite("ods", ods), new String[0]);
        // whatever is named, the saved packages still open
        Document.read(new ByteArrayInputStream(PackagePassthrough.carry(docx, docx(docx))), Document.Format.DOCX);
        Workbook.read(new ByteArrayInputStream(PackagePassthrough.carry(xlsx, xlsx(xlsx))), Workbook.Format.XLSX);
        Workbook.read(new ByteArrayInputStream(PackagePassthrough.carry(ods, rewrite("ods", ods))), Workbook.Format.ODS);
    }

    // ------------------------------------------------------------------ helpers

    private static void report(String name, byte[] source, byte[] written, String[] carried) throws IOException {
        Map<String, byte[]> w = unzip(written);
        int gone = 0;
        for (String c : carried) {
            if (!w.containsKey(c)) {
                gone++;
            }
        }
        System.out.println("sf-measure " + name + ": parts lost without passthrough " + gone + "/"
                + carried.length + "; source parts " + unzip(source).size() + ", written " + w.size()
                + "; losses after " + PackagePassthrough.losses(source, PackagePassthrough.carry(source, written)));
    }

    private static byte[] rewrite(String kind, byte[] data) throws IOException {
        if ("odt".equals(kind)) {
            return odf(Document.read(new ByteArrayInputStream(data), Document.Format.ODT), null, null);
        }
        if ("ods".equals(kind)) {
            return odf(null, Workbook.read(new ByteArrayInputStream(data), Workbook.Format.ODS), null);
        }
        return odf(null, null, Presentation.read(new ByteArrayInputStream(data), Presentation.Format.ODP));
    }

    private static byte[] odf(Document d, Workbook w, Presentation p) throws IOException {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        if (d != null) {
            d.write(out, Document.Format.ODT);
        } else if (w != null) {
            w.write(out, Workbook.Format.ODS);
        } else {
            p.write(out, Presentation.Format.ODP);
        }
        return out.toByteArray();
    }

    @Test
    void docxStrayPartsAreNoLossAndEditorDataIsCarried() throws IOException {
        Map<String, byte[]> p = unzip(docx(fixture("/wordprocessing/pages.docx")));
        // a control no content names, a font table and a custom XML item nothing reaches
        addRel(p, "word/_rels/document.xml.rels", OD + "control", "activeX/activeX1.xml");
        p.put("word/activeX/activeX1.xml", utf("<ax:ocx xmlns:ax=\"" + MS + "2006/activeX\"/>"));
        override(p, "/word/activeX/activeX1.xml", "application/vnd.ms-office.activeX+xml");
        p.put("word/strayFonts.xml", utf("<w:fonts xmlns:w=\"http://schemas.openxmlformats.org/"
                + "wordprocessingml/2006/main\"/>"));
        override(p, "/word/strayFonts.xml",
                "application/vnd.openxmlformats-officedocument.wordprocessingml.fontTable+xml");
        p.put("customXml/item9.xml", utf("<x/>"));
        override(p, "/customXml/item9.xml", "application/xml");
        p.put("customXml/itemProps9.xml", utf("<ds:datastoreItem xmlns:ds=\"http://schemas."
                + "openxmlformats.org/officeDocument/2006/customXml\"/>"));
        override(p, "/customXml/itemProps9.xml",
                "application/vnd.openxmlformats-officedocument.customXmlProperties+xml");
        p.put("customXml/_rels/item9.xml.rels", utf("<Relationships xmlns=\"http://schemas.openxmlformats"
                + ".org/package/2006/relationships\"><Relationship Id=\"rId1\" Type=\"" + OD
                + "customXmlProps\" Target=\"itemProps9.xml\"/></Relationships>"));
        // Word's editor data, which only the main part's relationship reaches
        addRel(p, "word/_rels/document.xml.rels", MS + "2020/10/relationships/intelligence",
                "intelligence2.xml");
        p.put("word/intelligence2.xml", utf("<int2:intelligence xmlns:int2=\"" + MS
                + "intelligence/2020/intelligence\"/>"));
        override(p, "/word/intelligence2.xml", "application/vnd.ms-office.intelligence2+xml");
        byte[] source = zip(p);
        byte[] saved = PackagePassthrough.carry(source, docx(source));
        assertTrue(str(unzip(saved).get("word/_rels/document.xml.rels")).contains("intelligence2.xml"));
        assertTrue(unzip(saved).containsKey("word/intelligence2.xml"));
        assertEquals(new ArrayList<String>(), PackagePassthrough.losses(source, saved));
    }

    @Test
    void docxAltChunkIsShownAndCarriedUntilItsPlaceIsDeleted() throws IOException {
        Map<String, byte[]> p = unzip(fixture("/wordprocessing/pages.docx"));
        String main = mainOf(p);
        String rels = main.substring(0, main.lastIndexOf('/') + 1) + "_rels/"
                + main.substring(main.lastIndexOf('/') + 1) + ".rels";
        replace(p, rels, "</Relationships>", "<Relationship Id=\"rIdChunk\" Type=\"" + OD
                + "aFChunk\" Target=\"afchunk.htm\"/></Relationships>");
        String html = "<html><body><p>Imported words</p></body></html>";
        p.put(main.substring(0, main.lastIndexOf('/') + 1) + "afchunk.htm", utf(html));
        replace(p, "[Content_Types].xml", "</Types>", "<Default Extension=\"htm\" ContentType=\""
                + "text/html\"/></Types>");
        replace(p, main, "<w:body>", "<w:body><w:altChunk r:id=\"rIdChunk\"/>");
        byte[] source = zip(p);
        Document d = Document.read(new ByteArrayInputStream(source), Document.Format.DOCX);
        // the editor shows that the content is there
        String first = d.blocks.get(0) instanceof com.codename1.wordprocessing.Paragraph
                ? ((com.codename1.wordprocessing.Paragraph) d.blocks.get(0)).text.plainText() : "";
        assertTrue(first.contains("afchunk.htm"), first);
        byte[] saved = PackagePassthrough.carry(source, write(d));
        Map<String, byte[]> out = unzip(saved);
        String xml = str(out.get(mainOf(out)));
        assertEquals(1, count(xml, "<w:altChunk "), xml);
        assertFalse(xml.contains("afchunk.htm"), "the placeholder is not written as text: " + xml);
        String chunk = null;
        for (String k : out.keySet()) {
            if (k.endsWith("afchunk.htm")) {
                chunk = str(out.get(k));
            }
        }
        assertEquals(html, chunk);
        // nothing lost beyond what the fixture loses without the chunk
        byte[] plain = fixture("/wordprocessing/pages.docx");
        assertEquals(PackagePassthrough.losses(plain, PackagePassthrough.carry(plain, docx(plain))),
                PackagePassthrough.losses(source, saved));
        // deleting the placeholder deletes the chunk with it
        List<com.codename1.wordprocessing.Block> rest =
                new ArrayList<com.codename1.wordprocessing.Block>(d.blocks);
        rest.remove(0);
        String gone = str(unzip(write(d.withBlocks(rest))).get(main));
        assertFalse(gone.contains("altChunk"), gone);
    }

    private static byte[] write(Document d) throws IOException {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        d.write(out, Document.Format.DOCX);
        return out.toByteArray();
    }

    private static byte[] docx(byte[] data) throws IOException {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        Document.read(new ByteArrayInputStream(data), Document.Format.DOCX).write(out, Document.Format.DOCX);
        return out.toByteArray();
    }

    private static byte[] xlsx(byte[] data) throws IOException {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        Workbook book = Workbook.read(new ByteArrayInputStream(data), Workbook.Format.XLSX);
        book.getSheet(0).setCellValue(40, 0, "edited");
        book.write(out, Workbook.Format.XLSX);
        return out.toByteArray();
    }

    private static byte[] pptx(byte[] data) throws IOException {
        return Presentation.read(new ByteArrayInputStream(data), Presentation.Format.PPTX)
                .toBytes(Presentation.Format.PPTX);
    }

    private static String mainOf(Map<String, byte[]> p) {
        String r = str(p.get("_rels/.rels"));
        for (String rel : r.split("<Relationship ")) {
            if (rel.contains("/officeDocument\"")) {
                int t = rel.indexOf("Target=\"") + 8;
                String target = rel.substring(t, rel.indexOf('"', t));
                return target.startsWith("/") ? target.substring(1) : target;
            }
        }
        throw new AssertionError("no main part");
    }

    private static byte[] fixture(String name) throws IOException {
        InputStream in = PackagePassthroughTest.class.getResourceAsStream(name);
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        byte[] buf = new byte[8192];
        for (int n = in.read(buf); n > 0; n = in.read(buf)) {
            out.write(buf, 0, n);
        }
        in.close();
        return out.toByteArray();
    }

    private static void addRel(Map<String, byte[]> p, String rels, String type, String target) {
        byte[] cur = p.get(rels);
        if (cur == null) {
            cur = rels("");
        }
        String id = "rIdTest" + p.size();
        p.put(rels, utf(str(cur).replace("</Relationships>", "<Relationship Id=\"" + id + "\" Type=\""
                + type + "\" Target=\"" + target + "\"/></Relationships>")));
    }

    private static byte[] rels(String body) {
        return utf("<?xml version=\"1.0\"?><Relationships xmlns=\"http://schemas.openxmlformats.org/"
                + "package/2006/relationships\">" + body + "</Relationships>");
    }

    private static void override(Map<String, byte[]> p, String part, String type) {
        replace(p, "[Content_Types].xml", "</Types>", "<Override PartName=\"" + part + "\" ContentType=\""
                + type + "\"/></Types>");
    }

    private static void replace(Map<String, byte[]> p, String part, String from, String to) {
        String s = str(p.get(part));
        assertTrue(s.contains(from), part + " has " + from);
        p.put(part, utf(s.replace(from, to)));
    }

    private static byte[] utf(String s) {
        return s.getBytes(StandardCharsets.UTF_8);
    }

    private static String str(byte[] b) {
        return b == null ? "" : new String(b, StandardCharsets.UTF_8);
    }

    private static Map<String, byte[]> unzip(byte[] data) throws IOException {
        Map<String, byte[]> m = new LinkedHashMap<String, byte[]>();
        ZipInputStream z = new ZipInputStream(new ByteArrayInputStream(data));
        for (ZipEntry e = z.getNextEntry(); e != null; e = z.getNextEntry()) {
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            byte[] buf = new byte[8192];
            for (int n = z.read(buf); n > 0; n = z.read(buf)) {
                out.write(buf, 0, n);
            }
            m.put(e.getName(), out.toByteArray());
        }
        return m;
    }

    private static final String ODF_NS = " xmlns:office=\"urn:oasis:names:tc:opendocument:xmlns:office:1.0\""
            + " xmlns:style=\"urn:oasis:names:tc:opendocument:xmlns:style:1.0\""
            + " xmlns:fo=\"urn:oasis:names:tc:opendocument:xmlns:xsl-fo-compatible:1.0\""
            + " xmlns:xlink=\"http://www.w3.org/1999/xlink\"";

    private static Map<String, byte[]> odt(String styles, String manifestExtra) throws IOException {
        Map<String, byte[]> m = new LinkedHashMap<String, byte[]>();
        m.put("mimetype", "application/vnd.oasis.opendocument.text".getBytes("UTF-8"));
        m.put("META-INF/manifest.xml", ("<manifest:manifest xmlns:manifest=\"urn:oasis:names:tc:opendocument:xmlns:manifest:1.0\">"
                + "<manifest:file-entry manifest:full-path=\"/\" manifest:media-type=\"application/vnd.oasis.opendocument.text\"/>"
                + manifestExtra + "</manifest:manifest>").getBytes("UTF-8"));
        m.put("content.xml", ("<office:document-content" + ODF_NS + "><office:body><office:text/></office:body>"
                + "</office:document-content>").getBytes("UTF-8"));
        m.put("styles.xml", ("<office:document-styles" + ODF_NS + "><office:styles>" + styles
                + "</office:styles></office:document-styles>").getBytes("UTF-8"));
        return m;
    }

    @Test
    void odtStylesKeepTabStopsBackgroundPicturesAndUnusedStyles() throws IOException {
        String heading = "<style:style style:name=\"H1\" style:family=\"paragraph\"><style:paragraph-properties"
                + " fo:keep-with-next=\"always\"><style:tab-stops><style:tab-stop style:position=\"2in\"/>"
                + "</style:tab-stops><style:background-image xlink:href=\"Pictures/bg.png\" xlink:type=\"simple\"/>"
                + "</style:paragraph-properties><style:text-properties fo:font-size=\"12pt\"/></style:style>";
        String spare = "<style:style style:name=\"Spare\" style:family=\"paragraph\"><style:paragraph-properties"
                + " fo:margin-left=\"1in\"/></style:style>";
        String gone = "<style:style style:name=\"Gone\" style:family=\"paragraph\"><style:background-image"
                + " xlink:href=\"Pictures/none.png\"/></style:style>";
        Map<String, byte[]> src = odt(heading + spare + gone,
                "<manifest:file-entry manifest:full-path=\"Pictures/bg.png\" manifest:media-type=\"image/png\"/>");
        src.put("Pictures/bg.png", new byte[] {1, 2, 3});
        Map<String, byte[]> out = odt("<style:style style:name=\"H1\" style:family=\"paragraph\">"
                + "<style:text-properties fo:font-size=\"20pt\"/></style:style>", "");
        Map<String, byte[]> saved = unzip(PackagePassthrough.carry(zip(src), zip(out)));
        String styles = new String(saved.get("styles.xml"), "UTF-8");
        assertTrue(styles.indexOf("style:position=\"2in\"") > 0, styles);
        assertTrue(styles.indexOf("fo:keep-with-next=\"always\"") > 0, styles);
        assertTrue(styles.indexOf("fo:font-size=\"20pt\"") > 0, styles);
        assertTrue(styles.indexOf("fo:font-size=\"12pt\"") < 0, styles);
        assertTrue(styles.indexOf("style:name=\"Spare\"") > 0, styles);
        assertEquals(1, count(styles, "style:name=\"H1\""));
        assertArrayEquals(new byte[] {1, 2, 3}, saved.get("Pictures/bg.png"));
        assertTrue(new String(saved.get("META-INF/manifest.xml"), "UTF-8").indexOf("Pictures/bg.png") > 0);
        // a picture the source itself lacked is never invented
        assertFalse(saved.containsKey("Pictures/none.png"));
    }

    private static int count(String s, String what) {
        int n = 0;
        for (int i = s.indexOf(what); i >= 0; i = s.indexOf(what, i + 1)) {
            n++;
        }
        return n;
    }

    private static String firstEntry(byte[] data) throws IOException {
        return new ZipInputStream(new ByteArrayInputStream(data)).getNextEntry().getName();
    }

    private static byte[] zip(Map<String, byte[]> parts) throws IOException {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        ZipOutputStream z = new ZipOutputStream(out);
        for (Map.Entry<String, byte[]> e : parts.entrySet()) {
            z.putNextEntry(new ZipEntry(e.getKey()));
            z.write(e.getValue());
            z.closeEntry();
        }
        z.close();
        return out.toByteArray();
    }

    @Test
    void noteMarkRunsComeBackPairedByReferenceOrder() {
        String src = "<w:footnotes><w:footnote w:type=\"separator\" w:id=\"0\"><w:p/></w:footnote>"
                + "<w:footnote w:id=\"7\"><w:p><w:pPr><w:pStyle w:val=\"FN\"/></w:pPr><w:r><w:rPr>"
                + "<w:rStyle w:val=\"FootnoteReference\"/></w:rPr><w:footnoteRef/></w:r><w:r><w:t>a</w:t>"
                + "</w:r></w:p></w:footnote></w:footnotes>";
        String out = "<w:footnotes><w:footnote w:type=\"separator\" w:id=\"-1\"><w:p/></w:footnote>"
                + "<w:footnote w:id=\"1\"><w:p><w:pPr><w:pStyle w:val=\"FN\"/></w:pPr><w:r><w:t>a</w:t>"
                + "</w:r></w:p></w:footnote></w:footnotes>";
        String r = PackagePassthrough.noteMarks(src, out, "<w:footnoteReference w:id=\"7\"/>",
                "<w:footnoteReference w:id=\"1\"/>", "footnote");
        assertTrue(r.indexOf("</w:pPr><w:r><w:rPr><w:rStyle w:val=\"FootnoteReference\"/></w:rPr>"
                + "<w:footnoteRef/></w:r><w:r><w:t>a") > 0, r);
        assertEquals(r, PackagePassthrough.noteMarks(src, r, "<w:footnoteReference w:id=\"7\"/>",
                "<w:footnoteReference w:id=\"1\"/>", "footnote"));
        // a note added by an edit pairs nothing
        assertEquals(out, PackagePassthrough.noteMarks(src, out, "<w:footnoteReference w:id=\"7\"/>",
                "<w:footnoteReference w:id=\"1\"/><w:footnoteReference w:id=\"2\"/>", "footnote"));
    }

    @Test
    void noteMarkRunsPairByIdWhenTheCountsDiffer() {
        String mark = "<w:r><w:rPr><w:rStyle w:val=\"FR\"/></w:rPr><w:footnoteRef/></w:r>";
        String src = "<w:footnotes><w:footnote w:id=\"2\"><w:p>" + mark + "<w:r><w:t>a</w:t></w:r></w:p>"
                + "</w:footnote><w:footnote w:id=\"3\"><w:p>" + mark + "<w:r><w:t>b</w:t></w:r></w:p>"
                + "</w:footnote></w:footnotes>";
        String out = "<w:footnotes><w:footnote w:id=\"2\"><w:p><w:r><w:t>changed</w:t></w:r></w:p>"
                + "</w:footnote><w:footnote w:id=\"3\"><w:p><w:r><w:t>b</w:t></w:r></w:p></w:footnote>"
                + "<w:footnote w:id=\"4\"><w:p><w:r><w:t>new</w:t></w:r></w:p></w:footnote></w:footnotes>";
        String r = PackagePassthrough.noteMarks(src, out,
                "<w:footnoteReference w:id=\"2\"/><w:footnoteReference w:id=\"3\"/>",
                "<w:footnoteReference w:id=\"2\"/><w:footnoteReference w:id=\"3\"/>"
                + "<w:footnoteReference w:id=\"4\"/>", "footnote");
        assertTrue(r.indexOf("<w:p>" + mark + "<w:r><w:t>b<") > 0, r);
        // a note whose text changed, and one with no source, get no mark
        assertTrue(r.indexOf("<w:p><w:r><w:t>changed<") > 0 && r.indexOf("<w:p><w:r><w:t>new<") > 0, r);
    }

    @Test
    void pptxTransitionSoundKeptAsReadBringsItsRelationship() throws IOException {
        Map<String, byte[]> p = unzip(pptx(new Presentation().withSlides(java.util.Collections.singletonList(
                new com.codename1.presentation.Slide("s1"))).toBytes(Presentation.Format.PPTX)));
        String slide = "ppt/slides/slide1.xml";
        String rels = "ppt/slides/_rels/slide1.xml.rels";
        p.put("ppt/media/applause.wav", new byte[] {1, 2, 3});
        replace(p, "[Content_Types].xml", "</Types>", "<Default Extension=\"wav\" ContentType=\"audio/wav\"/></Types>");
        replace(p, rels, "</Relationships>", "<Relationship Id=\"rIdS1\" Type=\"" + R + "audio\" "
                + "Target=\"../media/applause.wav\"/><Relationship Id=\"rIdS2\" Type=\"" + R + "audio\" "
                + "Target=\"../media/applause.wav\"/></Relationships>");
        String snd = "<p:sndAc><p:stSnd><p:snd r:embed=\"%s\" name=\"applause.wav\"/></p:stSnd></p:sndAc>";
        replace(p, slide, "</p:sld>", "<mc:AlternateContent xmlns:mc=\"http://schemas.openxmlformats.org/"
                + "markup-compatibility/2006\"><mc:Choice xmlns:p14=\"" + MS + "powerpoint/2010/main\" "
                + "Requires=\"p14\"><p:transition spd=\"slow\" p14:dur=\"1500\"><p:split orient=\"vert\"/>"
                + String.format(snd, "rIdS1") + "</p:transition></mc:Choice><mc:Fallback><p:transition "
                + "spd=\"slow\"><p:split orient=\"vert\"/>" + String.format(snd, "rIdS2")
                + "</p:transition></mc:Fallback></mc:AlternateContent></p:sld>");
        byte[] source = zip(p);
        Map<String, byte[]> s = unzip(PackagePassthrough.carry(source, pptx(source)));
        String out = str(s.get(slide));
        String outRels = str(s.get(rels));
        assertTrue(out.contains("applause.wav"), out);
        for (String id : new String[] {"rIdS1", "rIdS2"}) {
            if (out.contains("r:embed=\"" + id + "\"")) {
                assertTrue(outRels.contains("Id=\"" + id + "\""), outRels);
            }
        }
        assertIntact(s);
    }

    @Test
    void pptxSlideMarkupFollowsItsSlideWhenReordered() throws IOException {
        java.util.List<com.codename1.presentation.Slide> two = new ArrayList<com.codename1.presentation.Slide>();
        two.add(new com.codename1.presentation.Slide("s1"));
        two.add(new com.codename1.presentation.Slide("s2"));
        Map<String, byte[]> p = unzip(pptx(new Presentation().withSlides(two).toBytes(Presentation.Format.PPTX)));
        for (int n = 1; n <= 2; n++) {
            replace(p, "ppt/slides/slide" + n + ".xml", "</p:sld>", "<p:extLst><p:ext uri=\"{CN1-TEST-" + n
                    + "}\"/></p:extLst></p:sld>");
        }
        byte[] source = zip(p);
        Presentation read = Presentation.read(new ByteArrayInputStream(source), Presentation.Format.PPTX);
        java.util.List<com.codename1.presentation.Slide> swapped = new ArrayList<com.codename1.presentation.Slide>();
        swapped.add(read.slides.get(1));
        swapped.add(read.slides.get(0));
        java.util.List<String> sources = new ArrayList<String>();
        for (com.codename1.presentation.Slide sl : swapped) {
            sources.add(sl.getSource());
        }
        byte[] written = read.withSlides(swapped).toBytes(Presentation.Format.PPTX);
        Map<String, byte[]> s = unzip(PackagePassthrough.carry(source, written, new HashSet<String>(), sources));
        String first = str(s.get("ppt/slides/slide1.xml"));
        String second = str(s.get("ppt/slides/slide2.xml"));
        assertTrue(first.contains("CN1-TEST-2") && !first.contains("CN1-TEST-1"), first);
        assertTrue(second.contains("CN1-TEST-1") && !second.contains("CN1-TEST-2"), second);
    }

    @Test
    void pptxCarriedMasterDropsLayoutsTheSourceLacks() throws IOException {
        Map<String, byte[]> p = unzip(pptx(new Presentation().withSlides(java.util.Collections.singletonList(
                new com.codename1.presentation.Slide("s1"))).toBytes(Presentation.Format.PPTX)));
        String master = "ppt/slideMasters/slideMaster1.xml";
        replace(p, "ppt/slideMasters/_rels/slideMaster1.xml.rels", "</Relationships>", "<Relationship "
                + "Id=\"rIdGone\" Type=\"" + R + "slideLayout\" Target=\"../slideLayouts/slideLayout99.xml\"/>"
                + "</Relationships>");
        replace(p, master, "</p:sldLayoutIdLst>", "<p:sldLayoutId id=\"2147483700\" r:id=\"rIdGone\"/>"
                + "</p:sldLayoutIdLst>");
        byte[] source = zip(p);
        Map<String, byte[]> s = unzip(PackagePassthrough.carry(source, pptx(source)));
        for (Map.Entry<String, byte[]> e : s.entrySet()) {
            if (e.getKey().startsWith("ppt/slideMasters/") && e.getKey().endsWith(".xml")) {
                assertFalse(str(e.getValue()).contains("rIdGone"), e.getKey());
            }
        }
        assertIntact(s);
    }

    @Test
    void pptxShapeKeepsItsUneditedExtensionLists() {
        String ext = "<a:extLst><a:ext uri=\"{FF2B5EF4-FFF2-40B4-BE49-F238E27FC236}\"><a16:creationId "
                + "xmlns:a16=\"http://schemas.microsoft.com/office/drawing/2014/main\" id=\"{1234}\"/></a:ext></a:extLst>";
        String nv = "<p:extLst><p:ext uri=\"{D42A27DB-BD31-4B8C-83A1-F6EECF244321}\"><p14:modId "
                + "xmlns:p14=\"http://schemas.microsoft.com/office/powerpoint/2010/main\" val=\"42\"/></p:ext></p:extLst>";
        String src = "<p:graphicFrame><p:nvGraphicFramePr><p:cNvPr id=\"4\" name=\"Table 3\">" + ext
                + "</p:cNvPr><p:cNvGraphicFramePr/><p:nvPr>" + nv + "</p:nvPr></p:nvGraphicFramePr></p:graphicFrame>"
                + "<p:sp><p:nvSpPr><p:cNvPr id=\"5\" name=\"Other\"><a:extLst><x:y/></a:extLst></p:cNvPr>"
                + "<p:cNvSpPr/><p:nvPr/></p:nvSpPr></p:sp>";
        String out = "<p:graphicFrame><p:nvGraphicFramePr><p:cNvPr id=\"4\" name=\"Table 3\"/>"
                + "<p:cNvGraphicFramePr/><p:nvPr/></p:nvGraphicFramePr></p:graphicFrame>"
                + "<p:sp><p:nvSpPr><p:cNvPr id=\"5\" name=\"Other\"/><p:cNvSpPr/><p:nvPr/></p:nvSpPr></p:sp>"
                + "<p:sp><p:nvSpPr><p:cNvPr id=\"6\" name=\"New\"/><p:cNvSpPr/><p:nvPr/></p:nvSpPr></p:sp>";
        String kept = PackagePassthrough.shapeExtensions(src, out);
        assertTrue(kept.contains("<p:cNvPr id=\"4\" name=\"Table 3\">" + ext + "</p:cNvPr>"), kept);
        assertTrue(kept.contains("<p:nvPr>" + nv + "</p:nvPr>"), kept);
        // an undeclared prefix would not parse, and a new shape takes nothing
        assertTrue(kept.contains("<p:cNvPr id=\"5\" name=\"Other\"/>"), kept);
        assertTrue(kept.contains("<p:cNvPr id=\"6\" name=\"New\"/><p:cNvSpPr/><p:nvPr/>"), kept);
        assertEquals(out, PackagePassthrough.shapeExtensions(out, out));
    }

    /// Every internal relationship target of the package exists.
    private static void assertIntact(Map<String, byte[]> s) {
        for (Map.Entry<String, byte[]> e : s.entrySet()) {
            if (!e.getKey().endsWith(".rels")) {
                continue;
            }
            String dir = e.getKey().substring(0, e.getKey().lastIndexOf("_rels/"));
            for (String rel : str(e.getValue()).split("<Relationship ")) {
                int t = rel.indexOf("Target=\"");
                if (t < 0 || rel.contains("External")) {
                    continue;
                }
                String target = rel.substring(t + 8, rel.indexOf('"', t + 8));
                String path = target.startsWith("/") ? target.substring(1)
                        : java.net.URI.create("x:/" + dir + target).normalize().getPath().substring(1);
                assertTrue(s.containsKey(path), e.getKey() + " -> " + path);
            }
        }
    }

    private static final String ODS_HEAD = "<office:document-content><office:automatic-styles>";

    @Test
    void uneditedOdsSheetGoesBackVerbatimWithRenamedStyles() {
        String src = ODS_HEAD + "<style:style style:name=\"ce1\" style:family=\"table-cell\""
                + " style:data-style-name=\"N1\"/><number:number-style style:name=\"N1\"/>"
                + "</office:automatic-styles><office:body><office:spreadsheet>"
                + "<table:table table:name=\"A\"><table:table-row><table:table-cell table:style-name=\"ce1\">"
                + "<draw:frame draw:name=\"Chart 1\"/></table:table-cell></table:table-row></table:table>"
                + "<table:table table:name=\"B\"><table:table-row/></table:table>"
                + "</office:spreadsheet></office:body></office:document-content>";
        String out = ODS_HEAD + "<style:style style:name=\"ce1\" style:family=\"table-cell\"/>"
                + "</office:automatic-styles><office:body><office:spreadsheet>"
                + "<table:table table:name=\"A\"><table:table-row><table:table-cell table:style-name=\"ce1\"/>"
                + "</table:table-row></table:table><table:table table:name=\"B\"><table:table-row>"
                + "<table:table-cell/></table:table-row></table:table>"
                + "</office:spreadsheet></office:body></office:document-content>";
        Set<String> unedited = new HashSet<String>();
        unedited.add("A");
        String r = PackagePassthrough.odsSheets(src, out, unedited);
        assertTrue(r.indexOf("<draw:frame draw:name=\"Chart 1\"/>") > 0, r);
        assertTrue(r.indexOf("table:style-name=\"cn1sce1\"") > 0, r);
        assertTrue(r.indexOf("style:name=\"cn1sce1\"") > 0 && r.indexOf("style:name=\"cn1sN1\"") > 0, r);
        assertTrue(r.indexOf("style:data-style-name=\"cn1sN1\"") > 0, r);
        // the edited sheet stays the model's
        assertTrue(r.indexOf("<table:table table:name=\"B\"><table:table-row><table:table-cell/>") > 0, r);
        unedited.add("B");
        String all = PackagePassthrough.odsSheets(src, out, unedited);
        assertTrue(all.indexOf("<table:table table:name=\"B\"><table:table-row/></table:table>") > 0, all);
        assertEquals(out, PackagePassthrough.odsSheets(src, out, new HashSet<String>()));
    }

    @Test
    void emptyOdpNotesComeBackButNotesWithTextDoNot() {
        String src = "<office:document-content><office:automatic-styles><style:style style:name=\"gr1\""
                + " style:family=\"graphic\"/></office:automatic-styles><office:body><office:presentation>"
                + "<draw:page draw:name=\"page1\"><presentation:notes><draw:page-thumbnail"
                + " draw:style-name=\"gr1\"/><draw:frame><draw:text-box/></draw:frame></presentation:notes></draw:page>"
                + "<draw:page draw:name=\"page2\"><presentation:notes><draw:frame><draw:text-box><text:p>Hi"
                + "</text:p></draw:text-box></draw:frame></presentation:notes></draw:page>"
                + "</office:presentation></office:body></office:document-content>";
        String out = "<office:document-content><office:automatic-styles><style:style style:name=\"gr1\""
                + " style:family=\"graphic\"><x/></style:style></office:automatic-styles><office:body>"
                + "<office:presentation><draw:page draw:name=\"page1\"></draw:page>"
                + "<draw:page draw:name=\"page2\"></draw:page></office:presentation></office:body>"
                + "</office:document-content>";
        String r = PackagePassthrough.odpNotes(src, out);
        assertTrue(r.indexOf("<draw:page draw:name=\"page1\"><presentation:notes><draw:page-thumbnail"
                + " draw:style-name=\"cn1ngr1\"/>") > 0, r);
        assertTrue(r.indexOf("<style:style style:name=\"cn1ngr1\" style:family=\"graphic\"/>") > 0, r);
        assertTrue(r.indexOf("<draw:page draw:name=\"page2\"></draw:page>") > 0, r);
    }

    private static Map<String, byte[]> odtWithAutomaticStyle(String body) throws IOException {
        Map<String, byte[]> m = odt("", "");
        m.put("content.xml", ("<office:document-content" + ODF_NS + "><office:automatic-styles>"
                + "<style:style style:name=\"gr1\" style:family=\"graphic\"><style:graphic-properties"
                + " fo:background-color=\"#ff0000\"/></style:style></office:automatic-styles><office:body>"
                + body + "</office:body></office:document-content>").getBytes("UTF-8"));
        return m;
    }

    @Test
    void odtUnreferencedAutomaticStyleIsNoLossButAReferencedOneIs() throws IOException {
        Map<String, byte[]> out = odt("", "");
        String unused = String.valueOf(PackagePassthrough.losses(zip(odtWithAutomaticStyle("<office:text/>")),
                zip(out)));
        assertTrue(unused.indexOf("graphic-properties") < 0, unused);
        String used = String.valueOf(PackagePassthrough.losses(zip(odtWithAutomaticStyle(
                "<office:text style:name-ref=\"gr1\"/>")), zip(out)));
        assertTrue(used.indexOf("graphic-properties") >= 0, used);
    }

    @Test
    void xlsxWithDamagedRootRelationshipsStillCarriesPageSetup() throws IOException {
        Workbook book = new Workbook();
        book.addSheet("S").setCellValue(0, 0, "a");
        ByteArrayOutputStream o = new ByteArrayOutputStream();
        book.write(o, Workbook.Format.XLSX);
        Map<String, byte[]> src = unzip(o.toByteArray());
        String sheet = new String(src.get("xl/worksheets/sheet1.xml"), StandardCharsets.UTF_8);
        sheet = sheet.replace("</worksheet>", "<pageMargins left=\"0.7\" right=\"0.7\" top=\"1\""
                + " bottom=\"1\" header=\"0.3\" footer=\"0.3\"/></worksheet>");
        src.put("xl/worksheets/sheet1.xml", sheet.getBytes(StandardCharsets.UTF_8));
        src.put("_rels/.rels", "<?xml version=\"1.0\"?>\nCORRUPTED".getBytes(StandardCharsets.UTF_8));
        byte[] source = zip(src);
        Workbook read = Workbook.read(new ByteArrayInputStream(source), Workbook.Format.XLSX);
        ByteArrayOutputStream w = new ByteArrayOutputStream();
        read.write(w, Workbook.Format.XLSX);
        byte[] carried = PackagePassthrough.carry(source, w.toByteArray(), new HashSet<String>());
        String out = new String(unzip(carried).get("xl/worksheets/sheet1.xml"), StandardCharsets.UTF_8);
        assertTrue(out.indexOf("<pageMargins left=\"0.7\"") >= 0, out);
    }
}

