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

import com.codename1.impl.office.PackagePassthrough;
import com.codename1.junit.UITestBase;
import org.junit.jupiter.api.Test;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/// A symbol glyph, a stated outline level, the mail merge settings and a page background fill:
/// what the file says that a save writes back.
class DocxSymbolAndPageCarryTest extends UITestBase {
    private static final String NS = " xmlns:w=\"http://schemas.openxmlformats.org/wordprocessingml/2006/main\""
            + " xmlns:r=\"http://schemas.openxmlformats.org/officeDocument/2006/relationships\"";
    private static final String VNS = " xmlns:v=\"urn:schemas-microsoft-com:vml\""
            + " xmlns:o=\"urn:schemas-microsoft-com:office:office\"";
    private static final String RELS = "<Relationships xmlns=\"http://schemas.openxmlformats.org/package/2006/relationships\">";
    private static final String REL = "http://schemas.openxmlformats.org/officeDocument/2006/relationships/";
    private static final String TYPES = "<Types xmlns=\"http://schemas.openxmlformats.org/package/2006/content-types\">"
            + "<Default Extension=\"rels\" ContentType=\"application/vnd.openxmlformats-package."
            + "relationships+xml\"/><Default Extension=\"png\" ContentType=\"image/png\"/>"
            + "<Override PartName=\"/word/document.xml\" ContentType=\""
            + "application/vnd.openxmlformats-officedocument.wordprocessingml.document.main+xml\"/>"
            + "<Override PartName=\"/word/settings.xml\" ContentType=\"application/vnd."
            + "openxmlformats-officedocument.wordprocessingml.settings+xml\"/></Types>";
    private static final String ROOT = RELS + "<Relationship Id=\"rId1\" Type=\"" + REL + "officeDocument\" "
            + "Target=\"word/document.xml\"/></Relationships>";
    private static final String SETTINGS = "<w:settings" + NS + "><w:zoom w:percent=\"100\"/>"
            + "<w:defaultTabStop w:val=\"720\"/></w:settings>";

    private static byte[] save(Document d) throws IOException {
        ByteArrayOutputStream o = new ByteArrayOutputStream();
        d.write(o, Document.Format.DOCX);
        return o.toByteArray();
    }

    private static String part(byte[] zip, String name) throws IOException {
        ZipInputStream z = new ZipInputStream(new ByteArrayInputStream(zip));
        for (ZipEntry e = z.getNextEntry(); e != null; e = z.getNextEntry()) {
            if (e.getName().equals(name)) {
                ByteArrayOutputStream b = new ByteArrayOutputStream();
                byte[] buf = new byte[4096];
                for (int n = z.read(buf); n > 0; n = z.read(buf)) {
                    b.write(buf, 0, n);
                }
                return new String(b.toByteArray(), "UTF-8");
            }
        }
        return null;
    }

    private static byte[] pack(String body, String docRels, String settings, boolean picture) throws IOException {
        String rels = RELS + "<Relationship Id=\"rId1\" Type=\"" + REL + "settings\" Target=\"settings.xml\"/>"
                + docRels + "</Relationships>";
        if (picture) {
            return DocxFormatTest.zip(new String[] {"[Content_Types].xml", "_rels/.rels", "word/document.xml",
                    "word/_rels/document.xml.rels", "word/settings.xml", "word/media/bg.png"},
                    new String[] {TYPES, ROOT, body, rels, settings, "PNG"});
        }
        return DocxFormatTest.zip(new String[] {"[Content_Types].xml", "_rels/.rels", "word/document.xml",
                "word/_rels/document.xml.rels", "word/settings.xml"},
                new String[] {TYPES, ROOT, body, rels, settings});
    }

    @Test
    void symbolKeepsItsFontAndIsWrittenBackAsSym() throws IOException {
        String body = "<w:document" + NS + "><w:body><w:p><w:r><w:t>a</w:t><w:sym w:font=\"Wingdings\" "
                + "w:char=\"F0E7\"/><w:t>b</w:t></w:r></w:p></w:body></w:document>";
        String s = part(save(DocxFormatTest.read(pack(body, "", SETTINGS, false))), "word/document.xml");
        assertTrue(s.indexOf("<w:sym w:font=\"Wingdings\" w:char=\"F0E7\"/>") >= 0, s);
        assertTrue(s.indexOf("Wingdings\"") < s.indexOf("<w:sym"), s);
        assertTrue(s.indexOf(">a<") >= 0 && s.indexOf(">b<") >= 0, s);
    }

    @Test
    void privateUseTextInATextElementStaysText() throws IOException {
        // a w:t holding U+F020 is typed text, not a symbol: it must not come back as a w:sym
        String body = "<w:document" + NS + "><w:body><w:p><w:r><w:t>a\uf020b</w:t></w:r>"
                + "<w:r><w:sym w:font=\"Symbol\" w:char=\"F0B7\"/></w:r></w:p></w:body></w:document>";
        Document d = DocxFormatTest.read(pack(body, "", SETTINGS, false));
        Paragraph p = (Paragraph) d.blocks.get(0);
        assertTrue(!p.text.styleAt(1).has(TextStyle.SYMBOL));
        assertTrue(p.text.styleAt(3).has(TextStyle.SYMBOL));
        String s = part(save(d), "word/document.xml");
        assertTrue(s.indexOf("a\uf020b</w:t>") >= 0, s);
        assertTrue(s.indexOf("w:char=\"F020\"") < 0, s);
        assertTrue(s.indexOf("<w:sym w:font=\"Symbol\" w:char=\"F0B7\"/>") >= 0, s);
        // typing after the glyph continues its font, never its symbol bit
        assertTrue(!DocumentModel.typingStyle(p, 4).has(TextStyle.SYMBOL));
    }

    @Test
    void emptyContentControlIsKeptWithItsProperties() throws IOException {
        String body = "<w:document" + NS + "><w:body><w:sdt><w:sdtPr><w:id w:val=\"701672912\"/>"
                + "<w:placeholder><w:docPart w:val=\"E1A4\"/></w:placeholder></w:sdtPr><w:sdtEndPr/></w:sdt>"
                + "<w:p><w:r><w:t>x</w:t></w:r></w:p></w:body></w:document>";
        String s = part(save(DocxFormatTest.read(pack(body, "", SETTINGS, false))), "word/document.xml");
        int sdt = s.indexOf("<w:sdtPr><w:id w:val=\"701672912\"/>");
        assertTrue(sdt >= 0, s);
        assertTrue(s.indexOf("<w:docPart w:val=\"E1A4\"/>") > sdt, s);
        assertTrue(s.indexOf("</w:sdt>") < s.indexOf(">x<"), s);
    }

    @Test
    void statedOutlineLevelOnAHeadingIsKept() throws IOException {
        String body = "<w:document" + NS + "><w:body><w:p><w:pPr><w:pStyle w:val=\"Heading3\"/>"
                + "<w:outlineLvl w:val=\"2\"/></w:pPr><w:r><w:t>h</w:t></w:r></w:p>"
                + "<w:p><w:pPr><w:outlineLvl w:val=\"9\"/></w:pPr><w:r><w:t>t</w:t></w:r></w:p>"
                + "</w:body></w:document>";
        String s = part(save(DocxFormatTest.read(pack(body, "", SETTINGS, false))), "word/document.xml");
        assertTrue(s.indexOf("<w:outlineLvl w:val=\"2\"/>") >= 0, s);
        assertTrue(s.indexOf("<w:outlineLvl w:val=\"9\"/>") >= 0, s);
    }

    @Test
    void mailMergeSettingsAreCarried() throws IOException {
        String body = "<w:document" + NS + "><w:body><w:p><w:r><w:t>x</w:t></w:r></w:p></w:body></w:document>";
        String settings = "<w:settings" + NS + "><w:zoom w:percent=\"100\"/><w:mailMerge><w:mainDocumentType "
                + "w:val=\"formLetters\"/><w:dataType w:val=\"textFile\"/><w:query w:val=\"SELECT * FROM t\"/>"
                + "</w:mailMerge><w:defaultTabStop w:val=\"720\"/></w:settings>";
        byte[] src = pack(body, "", settings, false);
        String s = part(PackagePassthrough.carry(src, save(DocxFormatTest.read(src))), "word/settings.xml");
        int at = s.indexOf("<w:mailMerge>");
        assertTrue(at >= 0, s);
        assertTrue(s.indexOf("<w:query w:val=\"SELECT * FROM t\"/>") > at, s);
        int tab = s.indexOf("<w:defaultTabStop");
        assertTrue(tab < 0 || tab > at, s);
    }

    @Test
    void mailMergeNamingARelationshipIsLeftOut() throws IOException {
        String body = "<w:document" + NS + "><w:body><w:p><w:r><w:t>x</w:t></w:r></w:p></w:body></w:document>";
        String settings = "<w:settings" + NS + "><w:mailMerge><w:mainDocumentType w:val=\"formLetters\"/>"
                + "<w:dataSource r:id=\"rId9\"/></w:mailMerge></w:settings>";
        byte[] src = pack(body, "", settings, false);
        String s = part(PackagePassthrough.carry(src, save(DocxFormatTest.read(src))), "word/settings.xml");
        assertTrue(s == null || s.indexOf("<w:mailMerge") < 0, s);
    }

    @Test
    void pageBackgroundFillIsCarriedWithItsPicture() throws IOException {
        String body = "<w:document" + NS + VNS + "><w:background w:color=\"FFFFCC\"><v:background "
                + "id=\"_x0000_s1025\" o:bwmode=\"white\" fillcolor=\"#ffc\"><v:fill r:id=\"rId2\" type=\"tile\"/>"
                + "</v:background></w:background><w:body><w:p><w:r><w:t>x</w:t></w:r></w:p><w:sectPr/></w:body></w:document>";
        String rel = "<Relationship Id=\"rId2\" Type=\"" + REL + "image\" Target=\"media/bg.png\"/>";
        byte[] src = pack(body, rel, SETTINGS, true);
        byte[] out = PackagePassthrough.carry(src, save(DocxFormatTest.read(src)));
        String s = part(out, "word/document.xml");
        int at = s.indexOf("<w:background w:color=\"");
        assertTrue(at >= 0 && s.indexOf("<v:fill r:id=\"", at) > at, s);
        assertTrue(s.indexOf("xmlns:v=\"urn:schemas-microsoft-com:vml\"") >= 0, s);
        int idAt = s.indexOf("r:id=\"", s.indexOf("<v:fill")) + 6;
        String id = s.substring(idAt, s.indexOf('"', idAt));
        String r = part(out, "word/_rels/document.xml.rels");
        int relAt = r.indexOf("Id=\"" + id + "\"");
        assertTrue(relAt >= 0, r);
        int tAt = r.indexOf("Target=\"/", relAt) + 9;
        String target = r.substring(tAt, r.indexOf('"', tAt));
        assertEquals("PNG", part(out, target));
    }

    /// A drawing in the body that declares the VML namespace on its own element must not stand
    /// in for a declaration in scope of the background: the carried background sits outside that drawing, and
    /// its `v:` prefix was left unbound (a malformed part) when any declaration in the part
    /// counted.
    @Test
    void backgroundDeclaresVmlOnTheRootWhenOnlyADrawingDoes() throws IOException {
        String body = "<w:document" + NS + "><w:background w:color=\"FFFFCC\"><v:background" + VNS
                + " id=\"_x0000_s1025\" o:bwmode=\"white\" fillcolor=\"#ffc\"><v:fill r:id=\"rId2\" type=\"tile\"/>"
                + "</v:background></w:background><w:body><w:p><w:r><w:pict><v:rect" + VNS
                + " style=\"width:10pt;height:10pt\"/></w:pict></w:r></w:p><w:sectPr/></w:body></w:document>";
        String rel = "<Relationship Id=\"rId2\" Type=\"" + REL + "image\" Target=\"media/bg.png\"/>";
        byte[] src = pack(body, rel, SETTINGS, true);
        byte[] out = PackagePassthrough.carry(src, save(DocxFormatTest.read(src)));
        String s = part(out, "word/document.xml");
        assertTrue(s.indexOf("<v:fill") >= 0, s);
        // declared on w:background itself, the nearest element holding the fill
        int bgAt = s.indexOf("<w:background");
        String bg = s.substring(bgAt, s.indexOf('>', bgAt));
        assertTrue(bg.indexOf("xmlns:v=\"urn:schemas-microsoft-com:vml\"") >= 0, bg);
    }

    @Test
    void movesStayMovesWithTheirRangeName() throws IOException {
        String body = "<w:document" + NS + "><w:body><w:p><w:moveFromRangeStart w:id=\"1\" w:name=\"move1\""
                + " w:author=\"A\"/><w:moveFrom w:id=\"2\" w:author=\"A\" w:date=\"2020-01-01T00:00:00Z\"><w:r>"
                + "<w:t>gone</w:t></w:r></w:moveFrom><w:moveFromRangeEnd w:id=\"1\"/></w:p><w:p>"
                + "<w:moveToRangeStart w:id=\"3\" w:name=\"move1\" w:author=\"A\"/><w:moveTo w:id=\"4\" w:author=\"A\">"
                + "<w:r><w:t>gone</w:t></w:r></w:moveTo><w:moveToRangeEnd w:id=\"3\"/></w:p><w:sectPr/></w:body></w:document>";
        byte[] src = pack(body, "", SETTINGS, false);
        Document d = DocxFormatTest.read(src);
        Paragraph from = (Paragraph) d.blocks.get(0);
        Revision r = from.text.styleAt(0).revision;
        assertEquals(Revision.MOVE_FROM, r.kind);
        assertTrue(r.isDeletion());
        assertEquals("move1", r.name);
        String s = part(save(d), "word/document.xml");
        assertTrue(s.indexOf("<w:moveFromRangeStart") >= 0 && s.indexOf("w:name=\"move1\"") >= 0, s);
        assertTrue(s.indexOf("<w:moveFrom w:id=") >= 0 && s.indexOf("<w:moveTo w:id=") >= 0, s);
        assertTrue(s.indexOf("<w:moveToRangeEnd") >= 0 && s.indexOf("<w:delText") >= 0, s);
    }

    @Test
    void aDeletionInsideMovedTextKeepsTheMoveAroundIt() throws IOException {
        String body = "<w:document" + NS + "><w:body><w:p><w:moveToRangeStart w:id=\"1\" w:name=\"mv\""
                + " w:author=\"A\"/><w:moveTo w:id=\"2\" w:author=\"A\"><w:del w:id=\"3\" w:author=\"B\">"
                + "<w:r><w:delText>x</w:delText></w:r></w:del></w:moveTo><w:moveToRangeEnd w:id=\"1\"/></w:p>"
                + "<w:sectPr/></w:body></w:document>";
        Document d = DocxFormatTest.read(pack(body, "", SETTINGS, false));
        Revision r = ((Paragraph) d.blocks.get(0)).text.styleAt(0).revision;
        assertEquals(Revision.DELETE, r.kind);
        assertEquals(Revision.MOVE_TO, r.move.kind);
        assertEquals("mv", r.move.name);
        String s = part(save(d), "word/document.xml");
        int mv = s.indexOf("<w:moveTo w:id=");
        int del = s.indexOf("<w:del w:id=");
        assertTrue(mv >= 0 && del > mv && s.indexOf("</w:del></w:moveTo>") > del, s);
        assertTrue(s.indexOf("<w:moveToRangeStart") >= 0 && s.indexOf("<w:moveToRangeEnd") >= 0, s);
    }

    @Test
    void aDeletedFieldLeftOpenStaysDeleted() throws IOException {
        String body = "<w:document" + NS + "><w:body><w:p><w:del w:id=\"7\" w:author=\"X\"><w:r>"
                + "<w:fldChar w:fldCharType=\"begin\"/></w:r><w:r><w:delInstrText> HYPERLINK </w:delInstrText>"
                + "</w:r><w:r><w:fldChar w:fldCharType=\"separate\"/></w:r></w:del></w:p><w:p><w:r><w:t>after"
                + "</w:t></w:r></w:p><w:sectPr/></w:body></w:document>";
        String s = part(save(DocxFormatTest.read(pack(body, "", SETTINGS, false))), "word/document.xml");
        int del = s.indexOf("<w:del w:id=");
        assertTrue(del >= 0 && del < s.indexOf("fldCharType=\"begin\""), s);
        assertTrue(s.indexOf("<w:delInstrText") >= 0 && s.indexOf("<w:instrText") < 0, s);
    }

    @Test
    void formattingChangesAreCarriedOnUneditedText() throws IOException {
        String body = "<w:document" + NS + " xmlns:w16du=\"http://schemas.microsoft.com/office/word/2023/wordml/"
                + "word16du\"><w:body><w:p><w:pPr><w:jc w:val=\"center\"/><w:pPrChange w:id=\"5\" w:author=\"B\">"
                + "<w:pPr/></w:pPrChange></w:pPr><w:r><w:rPr><w:b/><w:rPrChange w:id=\"6\" w:author=\"B\""
                + " w16du:dateUtc=\"2025-01-01T00:00:00Z\"><w:rPr/></w:rPrChange></w:rPr><w:t>bold</w:t></w:r>"
                + "</w:p><w:sectPr/></w:body></w:document>";
        byte[] src = pack(body, "", SETTINGS, false);
        byte[] out = PackagePassthrough.carry(src, save(DocxFormatTest.read(src)));
        String s = part(out, "word/document.xml");
        int pc = s.indexOf("<w:pPrChange w:id=\"5\"");
        assertTrue(pc >= 0 && pc < s.indexOf("</w:pPr>"), s);
        int rc = s.indexOf("<w:rPrChange w:id=\"6\" w:author=\"B\">");
        assertTrue(rc >= 0 && rc < s.indexOf("<w:t>bold"), s);
        assertTrue(s.indexOf("w16du:") < 0, s);
    }

    @Test
    void formattingChangesStayOnTheirOwnParagraphAmongIdenticalOnes() throws IOException {
        String plain = "<w:p><w:pPr><w:jc w:val=\"center\"/></w:pPr><w:r><w:rPr><w:b/></w:rPr><w:t>same</w:t></w:r></w:p>";
        String body = "<w:document" + NS + "><w:body>" + plain + "<w:p><w:pPr><w:jc w:val=\"center\"/>"
                + "<w:pPrChange w:id=\"5\" w:author=\"B\" w:date=\"2020-01-01T00:00:00Z\"><w:pPr/></w:pPrChange></w:pPr>"
                + "<w:r><w:rPr><w:b/><w:rPrChange w:id=\"6\" w:author=\"B\"><w:rPr/></w:rPrChange></w:rPr>"
                + "<w:t>same</w:t></w:r></w:p>" + plain + "<w:sectPr/></w:body></w:document>";
        Document d = DocxFormatTest.read(pack(body, "", SETTINGS, false));
        Paragraph a = (Paragraph) d.blocks.get(0);
        Paragraph b = (Paragraph) d.blocks.get(1);
        assertEquals("", a.formatChange());
        assertEquals("", a.text.styleAt(0).formatChange);
        assertTrue(b.formatChange().indexOf("w:id=\"5\"") >= 0, b.formatChange());
        assertTrue(b.text.styleAt(0).formatChange.indexOf("w:id=\"6\"") >= 0);
        String s = part(save(d), "word/document.xml");
        assertEquals(1, count(s, "<w:pPrChange"), s);
        assertEquals(1, count(s, "<w:rPrChange"), s);
        int first = s.indexOf("same");
        int pc = s.indexOf("<w:pPrChange");
        int rc = s.indexOf("<w:rPrChange");
        int second = s.indexOf("same", first + 4);
        assertTrue(pc > first && pc < second && rc > first && rc < second, s);
        assertTrue(s.indexOf("w:date=\"2020-01-01T00:00:00Z\"") > 0, s);
        // a later change of that formatting drops the record; a new id does not
        assertEquals("", b.withAlign(Paragraph.RIGHT).formatChange());
        assertEquals("", b.text.styleAt(0).withBold(false).formatChange);
        assertEquals(b.formatChange(), b.withId("other").formatChange());
    }

    @Test
    void hyperlinkFieldsAreWrittenBackAsFields() throws IOException {
        String body = "<w:document" + NS + "><w:body><w:p><w:r><w:fldChar w:fldCharType=\"begin\"/></w:r>"
                + "<w:r><w:instrText xml:space=\"preserve\"> HYPERLINK \"http://x.org/\" \\o \"tip\" </w:instrText></w:r>"
                + "<w:r><w:fldChar w:fldCharType=\"separate\"/></w:r><w:r><w:t>link</w:t></w:r>"
                + "<w:r><w:fldChar w:fldCharType=\"end\"/></w:r></w:p><w:sectPr/></w:body></w:document>";
        Document d = DocxFormatTest.read(pack(body, "", SETTINGS, false));
        Paragraph p = (Paragraph) d.blocks.get(0);
        TextStyle st = p.text.styleAt(0);
        assertEquals("http://x.org/", st.link);
        assertTrue(st.linkField.indexOf("\\o \"tip\"") > 0, st.linkField);
        String s = part(save(d), "word/document.xml");
        assertTrue(s.indexOf("<w:hyperlink") < 0, s);
        int in = s.indexOf("HYPERLINK &quot;http://x.org/&quot; \\o &quot;tip&quot;");
        if (in < 0) {
            in = s.indexOf("HYPERLINK \"http://x.org/\" \\o \"tip\"");
        }
        assertTrue(in > 0 && in < s.indexOf("separate") && s.indexOf("separate") < s.indexOf(">link<"), s);
        assertTrue(s.indexOf("fldCharType=\"end\"") > s.indexOf(">link<"), s);
        // relinked: a plain link, never the stale field
        assertEquals("", st.withLink("http://y.org/").linkField);
    }

    @Test
    void gridBeforeIsWrittenBackInsteadOfEmptyCells() throws IOException {
        String body = "<w:document" + NS + "><w:body><w:tbl><w:tblGrid><w:gridCol w:w=\"1000\"/><w:gridCol w:w=\"1000\"/>"
                + "</w:tblGrid><w:tr><w:tc><w:p><w:r><w:t>a</w:t></w:r></w:p></w:tc><w:tc><w:p><w:r><w:t>b</w:t></w:r>"
                + "</w:p></w:tc></w:tr><w:tr><w:trPr><w:gridBefore w:val=\"1\"/><w:wBefore w:w=\"1000\" w:type=\"dxa\"/>"
                + "</w:trPr><w:tc><w:p><w:r><w:t>c</w:t></w:r></w:p></w:tc></w:tr></w:tbl><w:p/><w:sectPr/></w:body></w:document>";
        byte[] src = pack(body, "", SETTINGS, false);
        Document d = DocxFormatTest.read(src);
        Table t = null;
        for (Block b : d.blocks) {
            if (b instanceof Table) {
                t = (Table) b;
            }
        }
        assertEquals(1, t.gridBefore(1));
        assertEquals(0, t.gridBefore(0));
        String s = part(save(d), "word/document.xml");
        int row = s.indexOf("<w:gridBefore w:val=\"1\"/>");
        assertTrue(row >= 0 && s.indexOf("<w:wBefore w:w=\"1000\"", row) > row, s);
        assertEquals(3, count(s, "<w:tc>") + count(s, "<w:tc "), s);
        Table filled = t.withCell(1, 0, java.util.Collections.<Block>singletonList(new Paragraph("px", RichText.of("x"))));
        assertEquals(0, filled.gridBefore(1));
    }

    private static int count(String s, String what) {
        int n = 0;
        for (int at = s.indexOf(what); at >= 0; at = s.indexOf(what, at + 1)) {
            n++;
        }
        return n;
    }

    @Test
    void changedBackgroundColorDropsTheFill() throws IOException {
        String body = "<w:document" + NS + VNS + "><w:background w:color=\"FFFFCC\"><v:background "
                + "id=\"_x0000_s1025\"><v:fill type=\"tile\" color2=\"black\"/></v:background></w:background>"
                + "<w:body><w:p><w:r><w:t>x</w:t></w:r></w:p><w:sectPr/></w:body></w:document>";
        byte[] src = pack(body, "", SETTINGS, false);
        Document d = DocxFormatTest.read(src);
        d = d.withPage(d.page.withPageColor(0x112233));
        String s = part(PackagePassthrough.carry(src, save(d)), "word/document.xml");
        assertTrue(s.indexOf("<v:background") < 0, s);
    }
}
