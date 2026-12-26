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

import com.codename1.io.zip.ZipArchiveOutputStream;
import com.codename1.junit.UITestBase;
import org.junit.jupiter.api.Test;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.zip.ZipEntry;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/// DOCX reading and writing.
class DocxFormatTest extends UITestBase {
    static byte[] docx(Document d) throws IOException {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        d.write(out, Document.Format.DOCX);
        return out.toByteArray();
    }

    static Document read(byte[] b) throws IOException {
        return Document.read(new ByteArrayInputStream(b), Document.Format.DOCX);
    }

    static Document roundTrip(Document d) throws IOException {
        return read(docx(d));
    }

    static List<Block> list(Block... b) {
        return new ArrayList<Block>(Arrays.asList(b));
    }

    @Test
    void paragraphFormattingSurvives() throws IOException {
        TextStyle bold = TextStyle.DEFAULT.withBold(true).withColor(0xff0000).withSize(14);
        RichText text = new RichText.Builder().append("Hello ", TextStyle.DEFAULT)
                .append("bold", bold).append(" and ", TextStyle.DEFAULT)
                .append("link", TextStyle.DEFAULT.withLink("https://example.com/a?b=1&c"))
                .append("\tx\ny", TextStyle.DEFAULT.withFont("Monospace").withItalic(true)
                        .withBackground(0x00ff00).withUnderline(true).withStrike(true))
                .append("2", TextStyle.DEFAULT.withScript(TextStyle.SUBSCRIPT)).build();
        Paragraph p = new Paragraph("p1", "Heading2", Paragraph.CENTER, Paragraph.NO_LIST, 0, 0,
                6, 12, 18, 1.5f, true, true, text);
        Paragraph custom = new Paragraph("p2", RichText.of("x")).withStyle("My Fancy Style");
        Document d = new Document(list(p, custom), PageSpec.LETTER, "Title & more", 3,
                new ArrayList<Comment>(), false);
        Document back = roundTrip(d);
        assertEquals("Title & more", back.title);
        assertEquals(PageSpec.LETTER, back.page);
        Paragraph q = (Paragraph) back.get(0);
        assertEquals("Heading2", q.style);
        assertEquals(Paragraph.CENTER, q.align);
        assertEquals(6, q.before, 0.01);
        assertEquals(12, q.after, 0.01);
        assertEquals(18, q.indent, 0.01);
        assertEquals(1.5f, q.lineSpacing, 0.001);
        assertTrue(q.pageBreak);
        assertTrue(q.keepNext);
        assertEquals(text.plainText(), q.text.plainText());
        assertEquals(text.styles(), q.text.styles());
        assertEquals("My Fancy Style", ((Paragraph) back.get(1)).style);
    }

    @Test
    void listsAndRestartsSurvive() throws IOException {
        Paragraph a = new Paragraph("p1", RichText.of("a")).withList(Paragraph.BULLET, 0);
        Paragraph b = new Paragraph("p2", RichText.of("b")).withList(Paragraph.BULLET, 1);
        Paragraph c = new Paragraph("p3", RichText.of("c")).withList(Paragraph.NUMBERED, 0);
        Paragraph e = new Paragraph("p4", RichText.of("d")).withList(Paragraph.NUMBERED, 0);
        Paragraph f = new Paragraph("p5", RichText.of("e")).withList(Paragraph.NUMBERED, 0)
                .withListStart(5);
        Paragraph g = new Paragraph("p6", RichText.of("f")).withList(Paragraph.NUMBERED, 0);
        Document back = roundTrip(new Document(list(a, b, c, e, f, g), null, null, 100));
        String[] kinds = {Paragraph.BULLET, Paragraph.BULLET, Paragraph.NUMBERED,
            Paragraph.NUMBERED, Paragraph.NUMBERED, Paragraph.NUMBERED};
        int[] starts = {0, 0, 0, 0, 5, 0};
        for (int i = 0; i < kinds.length; i++) {
            Paragraph p = (Paragraph) back.get(i);
            assertEquals(kinds[i], p.list, "paragraph " + i);
            assertEquals(starts[i], p.listStart, "paragraph " + i);
        }
        assertEquals(1, ((Paragraph) back.get(1)).listLevel);
    }

    @Test
    void tablesWithMergesSurvive() throws IOException {
        List<List<List<Block>>> cells = new ArrayList<List<List<Block>>>();
        for (int r = 0; r < 3; r++) {
            List<List<Block>> row = new ArrayList<List<Block>>();
            for (int c = 0; c < 3; c++) {
                row.add(list(new Paragraph("p" + r + c, RichText.of("r" + r + "c" + c))));
            }
            cells.add(row);
        }
        List<Table.Merge> merges = new ArrayList<Table.Merge>();
        merges.add(new Table.Merge(0, 0, 1, 2));
        merges.add(new Table.Merge(1, 2, 2, 1));
        Table t = new Table("t1", cells, merges, 1);
        Document back = roundTrip(new Document(list(t), null, null, 100));
        Table u = (Table) back.get(0);
        assertEquals(3, u.rows());
        assertEquals(3, u.columns());
        assertEquals(1, u.headerRows);
        assertEquals(t.merges, u.merges);
        assertEquals("r0c0", u.cellText(0, 0));
        assertEquals("r1c2", u.cellText(1, 2));
        assertEquals("r2c1", u.cellText(2, 1));
    }

    @Test
    void inlineObjectsRevisionsAndCommentsSurvive() throws IOException {
        Document d = DocumentInlineTest.rich();
        Document back = roundTrip(d);
        assertTrue(back.trackChanges);
        Paragraph p = (Paragraph) back.get(0);
        RichText t = p.text;
        Field field = (Field) t.objectAt(5);
        assertEquals("PAGE", field.instruction);
        assertEquals("3", field.result);
        Note note = null;
        int pictures = 0;
        boolean sawDeleted = false;
        for (int i = 0; i < t.length(); i++) {
            Inline o = t.objectAt(i);
            if (o instanceof Note) {
                note = (Note) o;
            } else if (o instanceof Picture) {
                pictures++;
            }
            Revision r = t.styleAt(i).revision;
            sawDeleted |= r != null && r.isDeletion() && "Ada".equals(r.author);
        }
        assertNotNull(note);
        assertEquals("See the appendix.", note.plainText());
        assertEquals(2, pictures, "the picture and the component's snapshot");
        assertTrue(sawDeleted);
        assertEquals(d.plainText().trim(), back.plainText().trim());
        assertEquals(1, back.comments.size());
        Comment c = back.comments.get(0);
        assertEquals("Bob", c.author);
        assertEquals("Check this\nplease", c.text);
        assertEquals(p.id, c.startId);
        assertEquals(0, c.start);
        assertEquals(4, c.end);
    }

    @Test
    void pictureBlockSurvives() throws IOException {
        Picture pic = new Picture("i1", DocumentInlineTest.PNG, "image/png", 30, 20, "alt");
        Document back = roundTrip(new Document(list(pic), null, null, 100));
        Picture q = (Picture) back.get(0);
        assertEquals(30, q.width, 0.01);
        assertEquals(20, q.height, 0.01);
        assertEquals("alt", q.description);
        assertEquals(DocumentInlineTest.PNG.length, q.dataLength());
    }

    @Test
    void customNoteMarkAndLockedField() throws IOException {
        RichText text = new RichText.Builder().append("x", TextStyle.DEFAULT)
                .append(new Note("n1", Note.ENDNOTE, "*", list(new Paragraph("q",
                        RichText.of("end")))), TextStyle.DEFAULT)
                .append(new Field("DATE \\@ \"yyyy\"", "2026", true), TextStyle.DEFAULT)
                .build();
        Document back = roundTrip(new Document(list(new Paragraph("p1", text)), null, null, 100));
        RichText t = ((Paragraph) back.get(0)).text;
        Note n = (Note) t.objectAt(1);
        assertEquals(Note.ENDNOTE, n.kind);
        assertEquals("*", n.mark);
        Field f = (Field) t.objectAt(2);
        assertTrue(f.locked);
        assertEquals("DATE \\@ \"yyyy\"", f.instruction);
        assertEquals("x*2026", back.plainText().trim().replace(" ", ""));
    }

    @Test
    void readsAFileAnotherProgramWrote() throws IOException {
        // written by macOS textutil from a small HTML page
        Document d = Document.read(DocxFormatTest.class.getResourceAsStream(
                "/wordprocessing/textutil.docx"), Document.Format.DOCX);
        String plain = d.plainText();
        assertTrue(plain.startsWith("Big Title"), plain);
        assertTrue(plain.contains("Plain bold and italic link."), plain);
        Paragraph title = (Paragraph) d.get(0);
        assertTrue(title.text.runStyle(0).bold);
        assertEquals(24, title.text.runStyle(0).size, 0.01);
        boolean bullet = false;
        boolean numbered = false;
        Table table = null;
        String link = null;
        for (Block b : d.blocks) {
            if (b instanceof Paragraph) {
                Paragraph p = (Paragraph) b;
                bullet |= Paragraph.BULLET.equals(p.list);
                numbered |= Paragraph.NUMBERED.equals(p.list);
                for (TextStyle s : p.text.styles()) {
                    if (s.link != null && s.link.length() > 0) {
                        link = s.link;
                    }
                }
            } else if (b instanceof Table) {
                table = (Table) b;
            }
        }
        // textutil writes list markers as literal text, without numbering definitions
        assertTrue(!bullet && !numbered && plain.contains("one") && plain.contains("second"));
        // textutil keeps only the look of a link: underlined and blue, no target
        assertEquals(null, link);
        RichText body = ((Paragraph) d.get(1)).text;
        TextStyle linkLook = body.styleAt(body.plainText().indexOf("link"));
        assertTrue(linkLook.underline);
        assertEquals(0x0000e9, linkLook.color);
        // and flattens tables into paragraphs
        assertEquals(null, table);
        assertTrue(plain.contains("wide"), plain);
    }

    @Test
    void readsAFilePagesWrote() throws IOException {
        // exported by Apple Pages: lists through list styles (numStyleLink), a fixed-width table
        Document d = Document.read(DocxFormatTest.class.getResourceAsStream(
                "/wordprocessing/pages.docx"), Document.Format.DOCX);
        int bullets = 0;
        int numbered = 0;
        Table table = null;
        for (Block b : d.blocks) {
            if (b instanceof Paragraph) {
                Paragraph p = (Paragraph) b;
                bullets += Paragraph.BULLET.equals(p.list) ? 1 : 0;
                numbered += Paragraph.NUMBERED.equals(p.list) ? 1 : 0;
            } else if (b instanceof Table) {
                table = (Table) b;
            }
        }
        assertEquals(2, bullets);
        assertEquals(2, numbered);
        assertNotNull(table);
        assertEquals(3, table.rows());
        assertEquals("Region", table.cellText(0, 0));
        assertEquals("98", table.cellText(2, 1));
        assertEquals(Arrays.asList(40f, 22f), table.columnWidths());
        RichText body = ((Paragraph) d.get(1)).text;
        assertTrue(body.styleAt(body.plainText().indexOf("another")).bold);
        assertTrue(body.styleAt(body.plainText().indexOf("italic")).italic);
        // the list paragraphs of textutil's file hang their marker, written as first-line
        Document t = Document.read(DocxFormatTest.class.getResourceAsStream(
                "/wordprocessing/textutil.docx"), Document.Format.DOCX);
        boolean hanging = false;
        for (Block b : t.blocks) {
            hanging |= b instanceof Paragraph && ((Paragraph) b).firstLine < 0;
        }
        assertTrue(hanging);
    }

    static byte[] zip(String[] names, String[] contents) throws IOException {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        ZipArchiveOutputStream zip = new ZipArchiveOutputStream(out);
        for (int i = 0; i < names.length; i++) {
            zip.putNextEntry(new ZipEntry(names[i]));
            byte[] b = contents[i].getBytes("UTF-8");
            zip.write(b, 0, b.length);
            zip.closeEntry();
        }
        zip.finish();
        return out.toByteArray();
    }

    @Test
    void hostileFilesFailCleanly() throws IOException {
        assertThrows(IOException.class, () -> read("not a zip at all".getBytes("UTF-8")));
        assertThrows(IOException.class, () -> read(new byte[0]));
        byte[] good = docx(DocumentInlineTest.rich());
        assertThrows(IOException.class, () -> read(Arrays.copyOf(good, good.length / 2)));
        assertThrows(IOException.class, () -> read(zip(new String[] {"a.txt"},
                new String[] {"x"})));
        assertThrows(IOException.class, () -> read(zip(new String[] {"word/document.xml"},
                new String[] {"<w:document><w:body><w:p><w:r><w:t>unterminated"})));
        // a merge chain that overlaps itself and runaway spans are clamped, not thrown
        String body = "<w:document xmlns:w=\"x\"><w:body><w:tbl><w:tr><w:tc><w:tcPr>"
                + "<w:gridSpan w:val=\"99999\"/><w:vMerge w:val=\"restart\"/></w:tcPr><w:p/>"
                + "</w:tc></w:tr><w:tr><w:tc><w:tcPr><w:vMerge/></w:tcPr><w:p/></w:tc><w:tc>"
                + "<w:p/></w:tc></w:tr></w:tbl></w:body></w:document>";
        Document d = read(zip(new String[] {"word/document.xml"}, new String[] {body}));
        Table t = (Table) d.get(0);
        // the reader's column cap is 1024 (real documents carry 94-column tables);
        // a 99999 span must be clamped to it, never honoured
        assertTrue(t.columns() >= 1 && t.columns() <= 1024, "columns " + t.columns());
    }

    @Test
    void customStylesAndBookmarksKeepTheirSourceIdsOnSave() throws IOException {
        String w = "xmlns:w=\"http://schemas.openxmlformats.org/wordprocessingml/2006/main\"";
        String styles = "<w:styles " + w + "><w:style w:type=\"paragraph\" w:customStyle=\"1\" "
                + "w:styleId=\"FootnoteText\"><w:name w:val=\"footnote text\"/></w:style>"
                + "<w:style w:type=\"character\" w:customStyle=\"1\" w:styleId=\"KeyTerm\">"
                + "<w:name w:val=\"Key Term\"/><w:rPr><w:b/></w:rPr></w:style></w:styles>";
        String body = "<w:document " + w + "><w:body><w:p><w:pPr><w:pStyle w:val=\"FootnoteText\"/>"
                + "</w:pPr><w:bookmarkStart w:id=\"7\" w:name=\"_Ref1\"/><w:r><w:rPr><w:rStyle "
                + "w:val=\"KeyTerm\"/></w:rPr><w:t>Note</w:t></w:r><w:bookmarkEnd w:id=\"7\"/>"
                + "</w:p></w:body></w:document>";
        String rels = "<Relationships xmlns=\"http://schemas.openxmlformats.org/package/2006/relationships\">"
                + "<Relationship Id=\"rId1\" Type=\"http://schemas.openxmlformats.org/officeDocument/2006/"
                + "relationships/styles\" Target=\"styles.xml\"/></Relationships>";
        Document d = read(zip(new String[] {"word/document.xml", "word/styles.xml",
            "word/_rels/document.xml.rels"}, new String[] {body, styles, rels}));
        java.util.zip.ZipInputStream z = new java.util.zip.ZipInputStream(
                new ByteArrayInputStream(docx(d)));
        StringBuilder all = new StringBuilder();
        byte[] buf = new byte[4096];
        for (java.util.zip.ZipEntry e = z.getNextEntry(); e != null; e = z.getNextEntry()) {
            if ("word/document.xml".equals(e.getName()) || "word/styles.xml".equals(e.getName())) {
                for (int n = z.read(buf); n > 0; n = z.read(buf)) {
                    all.append(new String(buf, 0, n, "UTF-8"));
                }
            }
        }
        String xml = all.toString();
        assertTrue(xml.indexOf("<w:pStyle w:val=\"FootnoteText\"/>") >= 0, xml);
        assertTrue(xml.indexOf("<w:rStyle w:val=\"KeyTerm\"/>") >= 0, xml);
        assertTrue(xml.indexOf("w:styleId=\"FootnoteText\"") >= 0, xml);
        assertTrue(xml.indexOf("w:styleId=\"S") < 0, xml);
        assertTrue(xml.indexOf("<w:bookmarkStart w:id=\"7\" w:name=\"_Ref1\"/>") >= 0, xml);
        assertTrue(xml.indexOf("<w:bookmarkEnd w:id=\"7\"/>") >= 0, xml);
    }

    @Test
    void runPropertiesTheModelDoesNotHoldAreWrittenBackInOrder() throws IOException {
        String body = "<w:document xmlns:w=\"x\"><w:body><w:p><w:bookmarkStart w:id=\"0\" "
                + "w:name=\"_GoBack\"/><w:r><w:rPr><w:lang w:val=\"de-DE\"/><w:b/>"
                + "<w:szCs w:val=\"30\"/></w:rPr><w:t>Hallo</w:t></w:r><w:bookmarkEnd "
                + "w:id=\"0\"/></w:p></w:body></w:document>";
        Document d = read(zip(new String[] {"word/document.xml"}, new String[] {body}));
        Paragraph p = (Paragraph) d.get(0);
        assertTrue(p.text.styles().get(0).bold);
        assertTrue(p.bookmarks.contains("_GoBack"));
        java.util.zip.ZipInputStream z = new java.util.zip.ZipInputStream(
                new ByteArrayInputStream(docx(d)));
        String xml = null;
        for (java.util.zip.ZipEntry e = z.getNextEntry(); e != null; e = z.getNextEntry()) {
            if ("word/document.xml".equals(e.getName())) {
                ByteArrayOutputStream o = new ByteArrayOutputStream();
                byte[] buf = new byte[4096];
                for (int n = z.read(buf); n > 0; n = z.read(buf)) {
                    o.write(buf, 0, n);
                }
                xml = new String(o.toByteArray(), "UTF-8");
            }
        }
        int b = xml.indexOf("<w:b/>");
        int cs = xml.indexOf("<w:szCs w:val=\"30\"/>");
        int lang = xml.indexOf("<w:lang w:val=\"de-DE\"/>");
        assertTrue(b >= 0 && cs > b && lang > cs, xml);
        assertTrue(xml.indexOf("w:name=\"_GoBack\"") > 0);
    }

    @Test
    void sourceListsAndUnmodeledParagraphAndTablePropertiesSurviveASave() throws IOException {
        String body = "<w:document xmlns:w=\"x\"><w:body><w:p><w:pPr><w:numPr><w:ilvl w:val=\"0\"/>"
                + "<w:numId w:val=\"5\"/></w:numPr><w:contextualSpacing/><w:jc w:val=\"center\"/>"
                + "</w:pPr><w:r><w:t>One</w:t></w:r></w:p><w:tbl><w:tblPr><w:tblInd w:w=\"99\" "
                + "w:type=\"dxa\"/></w:tblPr><w:tblGrid><w:gridCol w:w=\"500\"/></w:tblGrid><w:tr>"
                + "<w:tc><w:p/></w:tc></w:tr></w:tbl></w:body></w:document>";
        String numbering = "<w:numbering xmlns:w=\"x\"><w:abstractNum w:abstractNumId=\"7\">"
                + "<w:nsid w:val=\"1234ABCD\"/><w:lvl w:ilvl=\"0\"><w:start w:val=\"1\"/>"
                + "<w:numFmt w:val=\"decimal\"/><w:lvlText w:val=\"%1)\"/></w:lvl></w:abstractNum>"
                + "<w:num w:numId=\"5\"><w:abstractNumId w:val=\"7\"/></w:num></w:numbering>";
        Document d = read(zip(new String[] {"word/document.xml", "word/numbering.xml"},
                new String[] {body, numbering}));
        java.util.zip.ZipInputStream z = new java.util.zip.ZipInputStream(
                new ByteArrayInputStream(docx(d)));
        String xml = "";
        String num = "";
        for (java.util.zip.ZipEntry e = z.getNextEntry(); e != null; e = z.getNextEntry()) {
            ByteArrayOutputStream o = new ByteArrayOutputStream();
            byte[] buf = new byte[4096];
            for (int n = z.read(buf); n > 0; n = z.read(buf)) {
                o.write(buf, 0, n);
            }
            if ("word/document.xml".equals(e.getName())) {
                xml = new String(o.toByteArray(), "UTF-8");
            } else if ("word/numbering.xml".equals(e.getName())) {
                num = new String(o.toByteArray(), "UTF-8");
            }
        }
        assertTrue(xml.indexOf("<w:numId w:val=\"5\"/>") > 0, xml);
        int cs = xml.indexOf("<w:contextualSpacing/>");
        assertTrue(cs > 0 && xml.indexOf("<w:jc w:val=\"center\"/>") > cs, xml);
        assertTrue(xml.indexOf("<w:tblInd w:w=\"99\"") > 0, xml);
        assertTrue(num.indexOf("1234ABCD") > 0, num);
        assertTrue(num.lastIndexOf("<w:abstractNum ") < num.indexOf("<w:num "), num);
    }

    @Test
    void blockContentControlsAndExplicitParagraphPropertiesSurviveASave() throws IOException {
        String body = "<w:document xmlns:w=\"x\"><w:body><w:sdt><w:sdtPr><w:id w:val=\"-42\"/>"
                + "<w:docPartObj><w:docPartGallery w:val=\"Table of Contents\"/><w:docPartUnique/>"
                + "</w:docPartObj></w:sdtPr><w:sdtEndPr/><w:sdtContent><w:p><w:r><w:t>Contents"
                + "</w:t></w:r></w:p><w:p><w:r><w:t>Intro</w:t></w:r></w:p></w:sdtContent></w:sdt>"
                + "<w:p><w:pPr><w:pStyle w:val=\"Normal\"/><w:jc w:val=\"left\"/></w:pPr><w:r>"
                + "<w:t>Body</w:t></w:r></w:p></w:body></w:document>";
        Document d = read(zip(new String[] {"word/document.xml"}, new String[] {body}));
        assertEquals("Contents", ((Paragraph) d.get(0)).text.plainText());
        String xml = DocxSmartArtTest.part(docx(d), "word/document.xml");
        int open = xml.indexOf("<w:sdt");
        assertTrue(open >= 0 && xml.indexOf("<w:id w:val=\"-42\"/>") > open, xml);
        assertTrue(xml.indexOf("<w:docPartUnique/>") > 0 && xml.indexOf("<w:sdtEndPr/>") > 0, xml);
        // the wrapper closes after the last block it held, before the body paragraph
        int close = xml.indexOf("</w:sdtContent></w:sdt>");
        assertTrue(close > xml.indexOf("Intro") && close < xml.indexOf("Body"), xml);
        assertTrue(xml.indexOf("<w:pStyle w:val=\"Normal\"/>") > close, xml);
        assertTrue(xml.indexOf("<w:jc w:val=\"left\"/>") > close, xml);
        // realigned after reading, the carried left alignment gives way to the new one
        Paragraph p = (Paragraph) d.get(2);
        Document e = d.withBlock(2, p.withAlign(Paragraph.CENTER));
        String edited = DocxSmartArtTest.part(docx(e), "word/document.xml");
        assertTrue(edited.indexOf("<w:jc w:val=\"left\"/>") < 0, edited);
        assertTrue(edited.indexOf("<w:jc w:val=\"center\"/>") > 0, edited);
    }
}
