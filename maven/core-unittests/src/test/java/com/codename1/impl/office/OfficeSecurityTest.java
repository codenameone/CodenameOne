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

import com.codename1.io.EncryptedFileException;
import com.codename1.junit.UITestBase;
import com.codename1.presentation.Presentation;
import com.codename1.spreadsheet.Sheet;
import com.codename1.spreadsheet.Workbook;
import com.codename1.wordprocessing.Document;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.net.ServerSocket;
import java.net.Socket;
import java.net.SocketTimeoutException;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Random;
import java.util.zip.CRC32;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assertions.fail;

/// Known attacks on office file readers, each built by hand in the test: XML external
/// entities and entity expansion, zip bombs and zip-slip names, external references a reader
/// might fetch, links a viewer might launch, CSV formula injection, hostile compound files and
/// key derivation parameters chosen by the attacker.
///
/// Two oracles carry most of it. A local server socket counts connections, so anything that
/// reaches for a URL in the document is seen; and a canary file on disk holds a string that
/// must never appear in what a document reads or writes back.
class OfficeSecurityTest extends UITestBase {
    private static final String MARK = "HDMARK";
    private static final String CANARY = "CANARY-7c1e9a-should-never-be-read";
    private ServerSocket server;
    private File canary;

    @BeforeEach
    void openOracles() throws IOException {
        server = new ServerSocket(0);
        server.setSoTimeout(1);
        canary = File.createTempFile("hd-canary", ".txt");
        FileOutputStream out = new FileOutputStream(canary);
        out.write(CANARY.getBytes("UTF-8"));
        out.close();
    }

    @AfterEach
    void closeOracles() throws IOException {
        server.close();
        assertTrue(canary.delete() || !canary.exists());
    }

    private String url() {
        return "http://127.0.0.1:" + server.getLocalPort() + "/x";
    }

    private void assertNoConnection() throws IOException {
        try {
            Socket s = server.accept();
            s.close();
            fail("A document made a network connection");
        } catch (SocketTimeoutException expected) {
            // nothing connected
        }
    }

    // ------------------------------------------------------------------ packages

    private static byte[] docx() throws IOException {
        Document d = Document.read(new ByteArrayInputStream(MARK.getBytes("UTF-8")), Document.Format.TEXT);
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        d.write(out, Document.Format.DOCX);
        return out.toByteArray();
    }

    private static byte[] odt() throws IOException {
        Document d = Document.read(new ByteArrayInputStream(MARK.getBytes("UTF-8")), Document.Format.TEXT);
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        d.write(out, Document.Format.ODT);
        return out.toByteArray();
    }

    private static byte[] xlsx() throws IOException {
        Workbook w = new Workbook();
        Sheet s = w.addSheet("S");
        s.setValueAt(0, 0, MARK);
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        w.write(out, Workbook.Format.XLSX);
        return out.toByteArray();
    }

    private static byte[] pptx() throws IOException {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        new Presentation().write(out, Presentation.Format.PPTX);
        return out.toByteArray();
    }

    private static Map<String, byte[]> unzip(byte[] b) throws IOException {
        return new LinkedHashMap<String, byte[]>(ZipParts.read(new ByteArrayInputStream(b), "test"));
    }

    private static byte[] zip(Map<String, byte[]> parts) throws IOException {
        ByteArrayOutputStream bo = new ByteArrayOutputStream();
        ZipOutputStream z = new ZipOutputStream(bo);
        byte[] mime = parts.get("mimetype");
        if (mime != null) {
            stored(z, "mimetype", mime);
        }
        for (Map.Entry<String, byte[]> e : parts.entrySet()) {
            if (!"mimetype".equals(e.getKey())) {
                z.putNextEntry(new ZipEntry(e.getKey()));
                z.write(e.getValue());
                z.closeEntry();
            }
        }
        z.close();
        return bo.toByteArray();
    }

    private static void stored(ZipOutputStream z, String name, byte[] data) throws IOException {
        ZipEntry e = new ZipEntry(name);
        e.setMethod(ZipEntry.STORED);
        e.setSize(data.length);
        CRC32 crc = new CRC32();
        crc.update(data);
        e.setCrc(crc.getValue());
        z.putNextEntry(e);
        z.write(data);
        z.closeEntry();
    }

    private static String s(byte[] b) throws IOException {
        return new String(b, "UTF-8");
    }

    private static byte[] b(String s) throws IOException {
        return s.getBytes("UTF-8");
    }

    /// Puts a document type declaration after the XML declaration (or first) of a part.
    private static String withDoctype(String xml, String root, String subset) {
        String dt = "<!DOCTYPE " + root + " [" + subset + "]>";
        int decl = xml.startsWith("<?xml") ? xml.indexOf("?>") + 2 : 0;
        return xml.substring(0, decl) + dt + xml.substring(decl);
    }

    private static String rootName(String xml) {
        int i = xml.indexOf('<', xml.startsWith("<?xml") ? xml.indexOf("?>") + 2 : 0);
        int e = i + 1;
        while (e < xml.length() && " \t\r\n>/".indexOf(xml.charAt(e)) < 0) {
            e++;
        }
        return xml.substring(i + 1, e);
    }

    private enum Kind { DOCX, ODT, XLSX, PPTX }

    /// Reads a file and writes it back in its own format; answers the parts written.
    private static byte[] roundTrip(Kind k, byte[] file) throws IOException {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        switch (k) {
            case DOCX:
                Document.read(new ByteArrayInputStream(file), Document.Format.DOCX).write(out, Document.Format.DOCX);
                break;
            case ODT:
                Document.read(new ByteArrayInputStream(file), Document.Format.ODT).write(out, Document.Format.ODT);
                break;
            case XLSX:
                Workbook.read(new ByteArrayInputStream(file), Workbook.Format.XLSX).write(out, Workbook.Format.XLSX);
                break;
            default:
                Presentation.read(new ByteArrayInputStream(file), Presentation.Format.PPTX).write(out,
                        Presentation.Format.PPTX);
                break;
        }
        return out.toByteArray();
    }

    private static String allText(byte[] pkg) throws IOException {
        StringBuilder sb = new StringBuilder();
        for (byte[] v : unzip(pkg).values()) {
            sb.append(s(v));
        }
        return sb.toString();
    }

    private static byte[] base(Kind k) throws IOException {
        switch (k) {
            case DOCX:
                return docx();
            case ODT:
                return odt();
            case XLSX:
                return xlsx();
            default:
                return pptx();
        }
    }

    /// The parts of each kind that a reader certainly parses.
    private static String[] partsOf(Kind k, Map<String, byte[]> parts) {
        switch (k) {
            case DOCX:
                return new String[] {"word/document.xml", "[Content_Types].xml", "word/_rels/document.xml.rels"};
            case ODT:
                return new String[] {"content.xml", "styles.xml", "META-INF/manifest.xml"};
            case XLSX:
                return new String[] {"xl/workbook.xml", "xl/worksheets/sheet1.xml", "[Content_Types].xml"};
            default:
                return new String[] {"ppt/presentation.xml", "[Content_Types].xml", "ppt/_rels/presentation.xml.rels"};
        }
    }

    // ------------------------------------------------------------------ XML

    @Test
    void windowsSeparatorsReadAsZipSeparatorsAndStillCannotClimb() throws IOException {
        Map<String, byte[]> parts = new LinkedHashMap<String, byte[]>();
        parts.put("xl\\workbook.xml", new byte[] {'w'});
        parts.put("xl\\..\\..\\evil.xml", new byte[] {'e'});
        Map<String, byte[]> read = unzip(zip(parts));
        assertNotNull(read.get("xl/workbook.xml"), "a backslash is read as the ZIP separator");
        assertEquals(1, read.size(), "a backslash path that climbs out is still dropped");
    }

    @Test
    void externalEntitiesNeverResolve() throws IOException {
        String subset = "<!ENTITY xf SYSTEM \"" + canary.toURI() + "\"><!ENTITY xu SYSTEM \"" + url()
                + "\"><!ENTITY % pe SYSTEM \"" + url() + "\"> %pe;";
        for (Kind k : Kind.values()) {
            Map<String, byte[]> parts = unzip(base(k));
            for (String name : partsOf(k, parts)) {
                byte[] part = parts.get(name);
                assertNotNull(part, k + " " + name);
                String xml = s(part);
                String hostile = withDoctype(xml, rootName(xml), subset).replace(MARK, MARK + "&xf;&xu;");
                Map<String, byte[]> copy = new LinkedHashMap<String, byte[]>(parts);
                copy.put(name, b(hostile));
                try {
                    String written = allText(roundTrip(k, zip(copy)));
                    assertFalse(written.contains(CANARY), k + " " + name + " read a local file");
                } catch (IOException acceptable) {
                    // refusing the part is as good as ignoring the entity
                }
                assertNoConnection();
            }
        }
    }

    @Test
    void entityExpansionIsBounded() throws IOException {
        StringBuilder subset = new StringBuilder("<!ENTITY l0 \"lollollollollollollollollollol\">");
        for (int i = 1; i < 10; i++) {
            subset.append("<!ENTITY l").append(i).append(" \"");
            for (int j = 0; j < 10; j++) {
                subset.append("&l").append(i - 1).append(';');
            }
            subset.append("\">");
        }
        for (Kind k : Kind.values()) {
            Map<String, byte[]> parts = unzip(base(k));
            String name = partsOf(k, parts)[0];
            String xml = s(parts.get(name));
            String bomb = withDoctype(xml, rootName(xml), subset.toString());
            bomb = bomb.replace(MARK, "&l9;");
            parts.put(name, b(bomb));
            long t = System.currentTimeMillis();
            try {
                byte[] out = roundTrip(k, zip(parts));
                assertTrue(out.length < 4 * 1024 * 1024, k + " expanded the entities");
            } catch (IOException acceptable) {
                // a clean refusal
            }
            assertTrue(System.currentTimeMillis() - t < 5000, k + " spent too long on entities");
        }
    }

    @Test
    void deepNestingDoesNotOverflowTheStack() throws IOException {
        String[][] nest = {
            {"<w:sdt><w:sdtContent>", "</w:sdtContent></w:sdt>", "</w:body>"},
            {"<text:section text:name=\"s\">", "</text:section>", "</office:text>"},
            {"<x>", "</x>", "</sheetData>"},
            {"<p:grpSp><p:nvGrpSpPr><p:cNvPr id=\"9\" name=\"g\"/><p:cNvGrpSpPr/><p:nvPr/></p:nvGrpSpPr><p:grpSpPr/>",
                "</p:grpSp>", "</p:spTree>"},
        };
        Kind[] kinds = Kind.values();
        for (int i = 0; i < kinds.length; i++) {
            Map<String, byte[]> parts = unzip(base(kinds[i]));
            String name = kinds[i] == Kind.PPTX ? firstSlide(parts) : partsOf(kinds[i], parts)[kinds[i] == Kind.XLSX ? 1 : 0];
            if (name == null) {
                continue;
            }
            String xml = s(parts.get(name));
            int at = xml.lastIndexOf(nest[i][2]);
            assertTrue(at > 0, kinds[i] + " has no " + nest[i][2]);
            StringBuilder sb = new StringBuilder(xml.substring(0, at));
            for (int d = 0; d < 100000; d++) {
                sb.append(nest[i][0]);
            }
            for (int d = 0; d < 100000; d++) {
                sb.append(nest[i][1]);
            }
            sb.append(xml.substring(at));
            parts.put(name, b(sb.toString()));
            try {
                roundTrip(kinds[i], zip(parts));
            } catch (IOException acceptable) {
                // a clean refusal
            } catch (StackOverflowError e) {
                fail(kinds[i] + " overflowed the stack on deep nesting");
            }
        }
    }

    private static String firstSlide(Map<String, byte[]> parts) {
        for (String n : parts.keySet()) {
            if (n.startsWith("ppt/slides/slide") && n.endsWith(".xml")) {
                return n;
            }
        }
        return null;
    }

    // ------------------------------------------------------------------ ZIP

    @Test
    void zipBombsAreCapped() throws IOException {
        ByteArrayOutputStream bomb0 = new ByteArrayOutputStream();
        ZipOutputStream zb = new ZipOutputStream(bomb0);
        zb.putNextEntry(new ZipEntry("junk.bin"));
        byte[] zeros = new byte[1024 * 1024];
        for (long w = 0; w <= ZipParts.MAX_TOTAL; w += zeros.length) {
            zb.write(zeros);
        }
        zb.closeEntry();
        zb.close();
        byte[] bomb = bomb0.toByteArray();
        assertTrue(bomb.length < 1024 * 1024);

        ByteArrayOutputStream bo = new ByteArrayOutputStream();
        ZipOutputStream z = new ZipOutputStream(bo);
        for (int i = 0; i <= ZipParts.MAX_ENTRIES; i++) {
            z.putNextEntry(new ZipEntry("e" + i));
            z.closeEntry();
        }
        z.close();
        byte[] many = bo.toByteArray();
        for (int k = 0; k < 9; k++) {
            final int kind = k;
            IOException e = assertThrows(IOException.class, () -> readPackage(kind, bomb), "reader " + k);
            assertTrue(e.getMessage().indexOf("unpacks to more than") >= 0, k + ": " + e.getMessage());
            IOException e2 = assertThrows(IOException.class, () -> readPackage(kind, many), "reader " + k);
            assertTrue(e2.getMessage().indexOf("entries") >= 0, k + ": " + e2.getMessage());
        }

        // a ZIP inside the package is a part like any other: carried, never unpacked
        Map<String, byte[]> nested = unzip(docx());
        nested.put("word/embeddings/inner.zip", bomb);
        Document.read(new ByteArrayInputStream(zip(nested)), Document.Format.DOCX);
    }

    @Test
    void aLargePackageIsNotABomb() throws IOException {
        // a 45 MB text file was refused: its package unpacked past a flat 64 MB budget. A
        // bomb is told by its ratio, so a package as large as what it unpacks to reads
        byte[] body = new byte[(int) ZipParts.MAX_TOTAL + 1024 * 1024];
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        ZipOutputStream z = new ZipOutputStream(out);
        stored(z, "big.bin", body);
        z.close();
        byte[] pkg = out.toByteArray();
        assertEquals(body.length, ZipParts.read(new ByteArrayInputStream(pkg), "test").get("big.bin").length);
        ZipParts.Guard g = new ZipParts.Guard(new ByteArrayInputStream(pkg), "test");
        assertNotNull(g.next());
        long n = 0;
        byte[] buf = new byte[65536];
        for (int k = g.read(buf, 0, buf.length); k > 0; k = g.read(buf, 0, buf.length)) {
            n += k;
        }
        assertEquals(body.length, n);
    }

    @Test
    void plainParagraphsCarryNoDefaults() throws IOException {
        Document doc = Document.read(new ByteArrayInputStream("one\ntwo\n".getBytes("UTF-8")),
                Document.Format.TEXT);
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        doc.write(out, Document.Format.NATIVE);
        String xml = new String(unzip(out.toByteArray()).values().iterator().next(), "UTF-8");
        assertTrue(xml.indexOf("keepNext") < 0 && xml.indexOf("bold") < 0, xml);
        assertEquals(doc.blocks, Document.read(new ByteArrayInputStream(out.toByteArray()),
                Document.Format.NATIVE).blocks);
    }

    private static void readPackage(int k, byte[] b) throws IOException {
        ByteArrayInputStream in = new ByteArrayInputStream(b);
        switch (k) {
            case 0: Document.read(in, Document.Format.DOCX); break;
            case 1: Document.read(in, Document.Format.ODT); break;
            case 2: Document.read(in, Document.Format.NATIVE); break;
            case 3: Workbook.read(in, Workbook.Format.XLSX); break;
            case 4: Workbook.read(in, Workbook.Format.ODS); break;
            case 5: Presentation.read(in, Presentation.Format.PPTX); break;
            case 6: Presentation.read(in, Presentation.Format.ODP); break;
            case 7: Presentation.read(in, Presentation.Format.KEY); break;
            default: Presentation.read(in, Presentation.Format.NATIVE); break;
        }
    }

    @Test
    void zipSlipNamesAreDropped() {
        String[] bad = {"../a", "a/../../b", "..\\b", "C:/x", "a\\b", "x\u0000y", "", "..", "a/.."};
        for (String n : bad) {
            assertFalse(ZipParts.isSafeName(n), n);
        }
        String[] good = {"[Content_Types].xml", "word/document.xml", "a/..b/c", "..x", "Pictures/1.png", "a/./b"};
        for (String n : good) {
            assertTrue(ZipParts.isSafeName(n), n);
        }
    }

    @Test
    void zipSlipNamesStayInsideThePackage() throws IOException {
        File dir = canary.getParentFile();
        String[] names = {"../../hd-slip-a.xml", "/tmp/hd-slip-b.xml", "..\\..\\hd-slip-c.xml",
            "word/../../hd-slip-d.xml", "C:/hd-slip-e.xml"};
        for (Kind k : Kind.values()) {
            Map<String, byte[]> parts = unzip(base(k));
            for (String n : names) {
                parts.put(n, b("<x>" + MARK + "</x>"));
            }
            byte[] out = roundTrip(k, zip(parts));
            for (String name : unzip(out).keySet()) {
                assertFalse(name.startsWith("/") || name.indexOf("..") >= 0 || name.indexOf('\\') >= 0
                        || name.indexOf(':') >= 0, k + " wrote the entry name " + name);
            }
        }
        for (String n : new String[] {"hd-slip-a.xml", "hd-slip-b.xml", "hd-slip-c.xml", "hd-slip-d.xml",
            "hd-slip-e.xml"}) {
            assertFalse(new File(dir, n).exists() || new File(n).exists(), n + " was extracted");
        }
    }

    @Test
    void duplicateAndLyingEntriesFailCleanly() throws IOException {
        byte[] good = docx();
        Map<String, byte[]> parts = unzip(good);
        // two entries with one name: the reader keeps one and stays consistent
        ByteArrayOutputStream bo = new ByteArrayOutputStream();
        ZipOutputStream z = new ZipOutputStream(bo);
        for (Map.Entry<String, byte[]> e : parts.entrySet()) {
            stored(z, e.getKey(), e.getValue());
        }
        z.close();
        byte[] withDup = duplicate(bo.toByteArray(), "word/document.xml");
        try {
            Document.read(new ByteArrayInputStream(withDup), Document.Format.DOCX);
        } catch (IOException acceptable) {
            // refusing an ambiguous package is fine
        }
        // a stored entry whose local header lies about its size
        byte[] lying = bo.toByteArray();
        int at = indexOf(lying, b("word/document.xml"));
        assertTrue(at > 30);
        int hdr = at - 30;
        put32(lying, hdr + 18, 7);
        put32(lying, hdr + 22, 0x7ffffff0);
        assertThrows(IOException.class, () -> Document.read(new ByteArrayInputStream(lying), Document.Format.DOCX));
        // a ZIP64 extra field claiming an enormous size on an ordinary entry
        byte[] z64 = bo.toByteArray();
        put32(z64, hdr + 18, 0xffffffff);
        put32(z64, hdr + 22, 0xffffffff);
        assertThrows(IOException.class, () -> Document.read(new ByteArrayInputStream(z64), Document.Format.DOCX));
    }

    /// Appends a second local entry with the same name in front of the central directory, by
    /// building a fresh archive whose writer is fooled with a differently cased then patched
    /// name.
    private static byte[] duplicate(byte[] zipBytes, String name) throws IOException {
        Map<String, byte[]> parts = unzip(zipBytes);
        String twin = name.substring(0, name.length() - 1) + "Q";
        parts.put(twin, b("<w:document xmlns:w=\"http://schemas.openxmlformats.org/wordprocessingml/2006/main\">"
                + "<w:body><w:p><w:r><w:t>second</w:t></w:r></w:p></w:body></w:document>"));
        ByteArrayOutputStream bo = new ByteArrayOutputStream();
        ZipOutputStream z = new ZipOutputStream(bo);
        for (Map.Entry<String, byte[]> e : parts.entrySet()) {
            stored(z, e.getKey(), e.getValue());
        }
        z.close();
        byte[] out = bo.toByteArray();
        byte[] t = b(twin);
        for (int i = indexOf(out, t, 0); i >= 0; i = indexOf(out, t, i + 1)) {
            out[i + t.length - 1] = 'l';
        }
        return out;
    }

    private static int indexOf(byte[] h, byte[] n) {
        return indexOf(h, n, 0);
    }

    private static int indexOf(byte[] h, byte[] n, int from) {
        outer:
        for (int i = from; i <= h.length - n.length; i++) {
            for (int j = 0; j < n.length; j++) {
                if (h[i + j] != n[j]) {
                    continue outer;
                }
            }
            return i;
        }
        return -1;
    }

    private static void put32(byte[] b, int o, int v) {
        b[o] = (byte) v;
        b[o + 1] = (byte) (v >> 8);
        b[o + 2] = (byte) (v >> 16);
        b[o + 3] = (byte) (v >> 24);
    }

    // ------------------------------------------------------------------ external references

    @Test
    void externalReferencesAreNeverFetched() throws IOException {
        Map<String, byte[]> parts = unzip(docx());
        String rels = s(parts.get("word/_rels/document.xml.rels"));
        rels = rels.replace("</Relationships>",
                "<Relationship Id=\"rIdX1\" Type=\"http://schemas.openxmlformats.org/officeDocument/2006/relationships/image\""
                + " Target=\"" + url() + "\" TargetMode=\"External\"/>"
                + "<Relationship Id=\"rIdX2\" Type=\"http://schemas.openxmlformats.org/officeDocument/2006/relationships/oleObject\""
                + " Target=\"" + canary.toURI() + "\" TargetMode=\"External\"/>"
                + "<Relationship Id=\"rIdX3\" Type=\"http://schemas.openxmlformats.org/officeDocument/2006/relationships/hyperlink\""
                + " Target=\"javascript:alert(1)\" TargetMode=\"External\"/>"
                + "<Relationship Id=\"rIdX4\" Type=\"http://schemas.openxmlformats.org/officeDocument/2006/relationships/subDocument\""
                + " Target=\"" + url() + "\" TargetMode=\"External\"/>"
                + "</Relationships>");
        parts.put("word/_rels/document.xml.rels", b(rels));
        String fields = "<w:p><w:r><w:fldChar w:fldCharType=\"begin\"/></w:r><w:r><w:instrText>INCLUDEPICTURE \""
                + url() + "\" \\d</w:instrText></w:r><w:r><w:fldChar w:fldCharType=\"end\"/></w:r></w:p>"
                + "<w:p><w:fldSimple w:instr=\"INCLUDETEXT &quot;" + canary.getAbsolutePath().replace('\\', '/')
                + "&quot;\"><w:r><w:t>x</w:t></w:r></w:fldSimple></w:p>"
                + "<w:p><w:fldSimple w:instr=\"DDEAUTO c:\\\\windows\\\\system32\\\\cmd.exe &quot;/k calc&quot;\">"
                + "<w:r><w:t>y</w:t></w:r></w:fldSimple></w:p>"
                + "<w:p><w:hyperlink r:id=\"rIdX3\"><w:r><w:t>click</w:t></w:r></w:hyperlink></w:p>"
                + "<w:p><w:r><w:drawing><wp:inline xmlns:wp=\"http://schemas.openxmlformats.org/drawingml/2006/wordprocessingDrawing\">"
                + "<wp:extent cx=\"100\" cy=\"100\"/><wp:docPr id=\"5\" name=\"p\"/><a:graphic xmlns:a=\"http://schemas.openxmlformats.org/drawingml/2006/main\">"
                + "<a:graphicData uri=\"http://schemas.openxmlformats.org/drawingml/2006/picture\">"
                + "<pic:pic xmlns:pic=\"http://schemas.openxmlformats.org/drawingml/2006/picture\"><pic:nvPicPr><pic:cNvPr id=\"5\" name=\"p\"/><pic:cNvPicPr/></pic:nvPicPr>"
                + "<pic:blipFill><a:blip r:link=\"rIdX1\"/></pic:blipFill><pic:spPr/></pic:pic></a:graphicData></a:graphic></wp:inline></w:drawing></w:r></w:p>"
                + "<w:subDoc r:id=\"rIdX4\"/>";
        String doc = s(parts.get("word/document.xml"));
        if (doc.indexOf("xmlns:r=") < 0) {
            doc = doc.replaceFirst("<w:document ", "<w:document xmlns:r=\"http://schemas.openxmlformats.org/officeDocument/2006/relationships\" ");
        }
        int body = doc.lastIndexOf("</w:body>");
        int sect = doc.lastIndexOf("<w:sectPr", body);
        int at = sect > 0 ? sect : body;
        parts.put("word/document.xml", b(doc.substring(0, at) + fields + doc.substring(at)));
        // a remote template, the "template injection" phishing vector
        parts.put("word/settings.xml", b("<w:settings xmlns:w=\"http://schemas.openxmlformats.org/wordprocessingml/2006/main\""
                + " xmlns:r=\"http://schemas.openxmlformats.org/officeDocument/2006/relationships\"><w:attachedTemplate r:id=\"rIdT\"/></w:settings>"));
        parts.put("word/_rels/settings.xml.rels", b("<Relationships xmlns=\"http://schemas.openxmlformats.org/package/2006/relationships\">"
                + "<Relationship Id=\"rIdT\" Type=\"http://schemas.openxmlformats.org/officeDocument/2006/relationships/attachedTemplate\""
                + " Target=\"" + url() + "\" TargetMode=\"External\"/></Relationships>"));
        Document d = Document.read(new ByteArrayInputStream(zip(parts)), Document.Format.DOCX);
        assertTrue(d.plainText().indexOf(MARK) >= 0);
        assertFalse(d.plainText().indexOf(CANARY) >= 0);
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        d.write(out, Document.Format.DOCX);
        assertFalse(allText(out.toByteArray()).contains(CANARY));
        assertNoConnection();

        // the same for an external image in a spreadsheet and a presentation
        Map<String, byte[]> x = unzip(xlsx());
        x.put("xl/externalLinks/externalLink1.xml", b("<externalLink xmlns=\"http://schemas.openxmlformats.org/spreadsheetml/2006/main\">"
                + "<externalBook xmlns:r=\"http://schemas.openxmlformats.org/officeDocument/2006/relationships\" r:id=\"rId1\"/></externalLink>"));
        x.put("xl/externalLinks/_rels/externalLink1.xml.rels", b("<Relationships xmlns=\"http://schemas.openxmlformats.org/package/2006/relationships\">"
                + "<Relationship Id=\"rId1\" Type=\"http://schemas.openxmlformats.org/officeDocument/2006/relationships/externalLinkPath\""
                + " Target=\"" + url() + "\" TargetMode=\"External\"/></Relationships>"));
        roundTrip(Kind.XLSX, zip(x));
        assertNoConnection();
    }

    @Test
    void imagesSvgAndMathNeverReachTheDiskOrTheNetwork() throws IOException {
        String path = canary.getAbsolutePath().replace('\\', '/');
        String up = "../../../../../../../../../.." + path;
        String svg = "<?xml version=\"1.0\"?><!DOCTYPE svg [<!ENTITY xf SYSTEM \"" + canary.toURI() + "\">"
                + "<!ENTITY xu SYSTEM \"" + url() + "\">]><svg xmlns=\"http://www.w3.org/2000/svg\""
                + " xmlns:xlink=\"http://www.w3.org/1999/xlink\"><text>&xf;&xu;</text>"
                + "<image xlink:href=\"" + canary.toURI() + "\"/><image href=\"" + url() + "\"/>"
                + "<use xlink:href=\"" + url() + "#a\"/></svg>";
        String rel = "http://schemas.openxmlformats.org/officeDocument/2006/relationships/image";

        // DOCX: an SVG part with external entities and references, and internal image rels
        // aimed at a local file through file:, an absolute path and climbing out of the package
        Map<String, byte[]> d = unzip(docx());
        d.put("word/media/evil.svg", b(svg));
        String rels = s(d.get("word/_rels/document.xml.rels")).replace("</Relationships>",
                "<Relationship Id=\"rIdS\" Type=\"" + rel + "\" Target=\"media/evil.svg\"/>"
                + "<Relationship Id=\"rIdF\" Type=\"" + rel + "\" Target=\"" + canary.toURI() + "\"/>"
                + "<Relationship Id=\"rIdA\" Type=\"" + rel + "\" Target=\"" + path + "\"/>"
                + "<Relationship Id=\"rIdU\" Type=\"" + rel + "\" Target=\"" + up + "\"/>"
                + "<Relationship Id=\"rIdN\" Type=\"" + rel + "\" Target=\"" + url() + "\"/></Relationships>");
        d.put("word/_rels/document.xml.rels", b(rels));
        StringBuilder pics = new StringBuilder();
        String[] ids = {"rIdS", "rIdF", "rIdA", "rIdU", "rIdN"};
        for (int i = 0; i < ids.length; i++) {
            pics.append("<w:p><w:r><w:drawing><wp:inline xmlns:wp=\"http://schemas.openxmlformats.org/drawingml/2006/wordprocessingDrawing\">"
                    + "<wp:extent cx=\"100\" cy=\"100\"/><wp:docPr id=\"").append(10 + i).append("\" name=\"p\"/>"
                    + "<a:graphic xmlns:a=\"http://schemas.openxmlformats.org/drawingml/2006/main\">"
                    + "<a:graphicData uri=\"http://schemas.openxmlformats.org/drawingml/2006/picture\">"
                    + "<pic:pic xmlns:pic=\"http://schemas.openxmlformats.org/drawingml/2006/picture\"><pic:nvPicPr>"
                    + "<pic:cNvPr id=\"").append(10 + i).append("\" name=\"p\"/><pic:cNvPicPr/></pic:nvPicPr>"
                    + "<pic:blipFill><a:blip xmlns:r=\"http://schemas.openxmlformats.org/officeDocument/2006/relationships\" r:embed=\"")
                    .append(ids[i]).append("\"/></pic:blipFill><pic:spPr/></pic:pic></a:graphicData></a:graphic></wp:inline></w:drawing></w:r></w:p>");
        }
        String doc = s(d.get("word/document.xml"));
        int at = doc.lastIndexOf("</w:body>");
        int sect = doc.lastIndexOf("<w:sectPr", at);
        at = sect > 0 ? sect : at;
        d.put("word/document.xml", b(doc.substring(0, at) + pics + doc.substring(at)));
        assertNeverRead(Kind.DOCX, zip(d));

        // ODT: draw:image to file:, an absolute path, a climb and a URL; an SVG part; and a
        // MathML formula object with external entities
        Map<String, byte[]> o = unzip(odt());
        o.put("Pictures/evil.svg", b(svg));
        o.put("Formula/content.xml", b("<?xml version=\"1.0\"?><!DOCTYPE math [<!ENTITY xf SYSTEM \"" + canary.toURI()
                + "\"><!ENTITY xu SYSTEM \"" + url() + "\">]><math xmlns=\"http://www.w3.org/1998/Math/MathML\""
                + " xmlns:xlink=\"http://www.w3.org/1999/xlink\"><mi xlink:href=\"" + url() + "\">&xf;&xu;</mi></math>"));
        String[] hrefs = {canary.toURI().toString(), path, up, url(), "Pictures/evil.svg"};
        StringBuilder frames = new StringBuilder();
        for (int i = 0; i < hrefs.length; i++) {
            frames.append("<text:p><draw:frame draw:name=\"f").append(i).append("\" svg:width=\"1cm\" svg:height=\"1cm\">"
                    + "<draw:image xlink:href=\"").append(hrefs[i]).append("\" xlink:type=\"simple\"/></draw:frame></text:p>");
        }
        frames.append("<text:p><draw:frame draw:name=\"m\" svg:width=\"1cm\" svg:height=\"1cm\">"
                + "<draw:object xlink:href=\"./Formula\" xlink:type=\"simple\"/></draw:frame></text:p>");
        String content = s(o.get("content.xml"));
        int end = content.lastIndexOf("</office:text>");
        o.put("content.xml", b(content.substring(0, end) + frames + content.substring(end)));
        assertNeverRead(Kind.ODT, zip(o));

        // PPTX: the same image rels on a slide
        ByteArrayOutputStream pptOut = new ByteArrayOutputStream();
        new Presentation().withSlides(java.util.Collections.singletonList(new com.codename1.presentation.Slide("s1"))).write(pptOut, Presentation.Format.PPTX);
        Map<String, byte[]> p = unzip(pptOut.toByteArray());
        String slide = firstSlide(p);
        assertNotNull(slide, "a new presentation has a slide");
        String sr = "ppt/slides/_rels/" + slide.substring("ppt/slides/".length()) + ".rels";
        p.put("ppt/media/evil.svg", b(svg));
        String slideRels = p.get(sr) == null ? "<Relationships xmlns=\"http://schemas.openxmlformats.org/package/2006/relationships\"></Relationships>"
                : s(p.get(sr));
        p.put(sr, b(slideRels.replace("</Relationships>",
                "<Relationship Id=\"rIdS\" Type=\"" + rel + "\" Target=\"../media/evil.svg\"/>"
                + "<Relationship Id=\"rIdU\" Type=\"" + rel + "\" Target=\"" + up + "\"/>"
                + "<Relationship Id=\"rIdN\" Type=\"" + rel + "\" Target=\"" + url() + "\"/>"
                + "<Relationship Id=\"rIdF\" Type=\"" + rel + "\" Target=\"" + canary.toURI() + "\"/></Relationships>")));
        StringBuilder spics = new StringBuilder();
        String[] sids = {"rIdS", "rIdU", "rIdN", "rIdF"};
        for (int i = 0; i < sids.length; i++) {
            spics.append("<p:pic><p:nvPicPr><p:cNvPr id=\"").append(50 + i).append("\" name=\"p\"/><p:cNvPicPr/><p:nvPr/></p:nvPicPr>"
                    + "<p:blipFill><a:blip xmlns:r=\"http://schemas.openxmlformats.org/officeDocument/2006/relationships\" r:embed=\"")
                    .append(sids[i]).append("\"/></p:blipFill><p:spPr><a:xfrm><a:off x=\"0\" y=\"0\"/><a:ext cx=\"100\" cy=\"100\"/></a:xfrm>"
                    + "</p:spPr></p:pic>");
        }
        String sx = s(p.get(slide));
        int tree = sx.lastIndexOf("</p:spTree>");
        assertTrue(tree > 0, sx);
        String withPics = sx.substring(0, tree) + spics + sx.substring(tree);
        if (withPics.indexOf("xmlns:a=") < 0) {
            withPics = withPics.replaceFirst("<p:sld ", "<p:sld xmlns:a=\"http://schemas.openxmlformats.org/drawingml/2006/main\" ");
        }
        p.put(slide, b(withPics));
        assertNeverRead(Kind.PPTX, zip(p));

        // ODP: draw:image resolved by the presentation reader itself
        ByteArrayOutputStream odpOut = new ByteArrayOutputStream();
        new Presentation().withSlides(java.util.Collections.singletonList(new com.codename1.presentation.Slide("s1"))).write(odpOut, Presentation.Format.ODP);
        Map<String, byte[]> op = unzip(odpOut.toByteArray());
        op.put("Pictures/evil.svg", b(svg));
        StringBuilder oframes = new StringBuilder();
        for (int i = 0; i < hrefs.length; i++) {
            oframes.append("<draw:frame svg:x=\"0cm\" svg:y=\"0cm\" svg:width=\"1cm\" svg:height=\"1cm\"><draw:image xlink:href=\"")
                    .append(hrefs[i]).append("\" xlink:type=\"simple\"/></draw:frame>");
        }
        String oc = s(op.get("content.xml"));
        int page = oc.indexOf("</draw:page>");
        assertTrue(page > 0, "an ODP page");
        op.put("content.xml", b(oc.substring(0, page) + oframes + oc.substring(page)));
        ByteArrayOutputStream back = new ByteArrayOutputStream();
        Presentation.read(new ByteArrayInputStream(zip(op)), Presentation.Format.ODP).write(back, Presentation.Format.ODP);
        assertFalse(allText(back.toByteArray()).contains(CANARY), "ODP read a local file");
        assertNoConnection();

        // HTML: img sources that are files and URLs stay links nobody opens
        String html = "<html><body><p>" + MARK + "</p><img src=\"" + canary.toURI() + "\"><img src=\"" + path
                + "\"><img src=\"" + up + "\"><img src=\"" + url() + "\"><object data=\"" + url() + "\"></object>"
                + "<link rel=\"stylesheet\" href=\"" + url() + "\"><iframe src=\"" + url() + "\"></iframe></body></html>";
        Document h = Document.read(new ByteArrayInputStream(b(html)), Document.Format.HTML);
        assertFalse(h.plainText().indexOf(CANARY) >= 0);
        for (Document.Format f : new Document.Format[] {Document.Format.DOCX, Document.Format.ODT, Document.Format.HTML}) {
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            h.write(out, f);
            String written = f == Document.Format.HTML ? s(out.toByteArray()) : allText(out.toByteArray());
            assertFalse(written.contains(CANARY), f + " carried the local file");
        }
        assertNoConnection();
    }

    private void assertNeverRead(Kind k, byte[] file) throws IOException {
        // the document must open, or the test proves nothing about its references
        String written = allText(roundTrip(k, file));
        assertTrue(written.contains(MARK) || k == Kind.PPTX, k + " lost its text");
        assertFalse(written.contains(CANARY), k + " read a local file");
        assertNoConnection();
    }

    @Test
    void onlyWebMailAndPhoneLinksLeaveTheDocument() {
        assertTrue(OfficeLinks.isSafeExternal("https://www.codenameone.com/"));
        assertTrue(OfficeLinks.isSafeExternal("HTTP://example.com"));
        assertTrue(OfficeLinks.isSafeExternal("mailto:a@b.c"));
        assertTrue(OfficeLinks.isSafeExternal("tel:+1555"));
        String[] refused = {"javascript:alert(1)", "JavaScript:alert(1)", " javascript:x", "file:///etc/passwd",
            "file:///C:/Windows/System32/calc.exe", "data:text/html,<script>x</script>", "vbscript:x",
            "smb://host/share", "ms-word:ofe|u|http://x", "search-ms:query=x", "\\\\host\\share\\x.exe",
            "C:\\x.exe", "/etc/passwd", "relative/x.exe", "http:", "https://a\nb", "", null, "#bookmark"};
        for (String r : refused) {
            assertFalse(OfficeLinks.isSafeExternal(r), String.valueOf(r));
        }
    }

    // ------------------------------------------------------------------ formulas and CSV

    @Test
    void csvFormulaInjection() throws IOException {
        String csv = "=cmd|' /C calc'!A0,+1+1,-2+3,@SUM(A1),\"\tx\",\"\rq\",=HYPERLINK(\"http://x\")\n";
        Workbook w = Workbook.read(new ByteArrayInputStream(b(csv)), Workbook.Format.CSV);
        Sheet s = w.getSheet(0);
        assertEquals("=cmd|' /C calc'!A0", String.valueOf(s.getValueAt(0, 0)));
        assertEquals(null, s.getFormulaAt(0, 0));
        assertEquals(null, s.getFormulaAt(0, 3));
        assertEquals(null, s.getFormulaAt(0, 6));

        Workbook out = new Workbook();
        Sheet o = out.addSheet("S");
        String[] bad = {"=1+1", "+1+1", "-1+A1", "@SUM(A1)", "\tx", "\rx", "=cmd|' /C calc'!A0"};
        for (int i = 0; i < bad.length; i++) {
            o.setValueAt(i, 0, bad[i]);
        }
        ByteArrayOutputStream bo = new ByteArrayOutputStream();
        out.write(bo, Workbook.Format.CSV);
        String written = s(bo.toByteArray());
        int line = 0;
        for (int i = 0; i < written.length(); i++) {
            if (i == 0 || written.charAt(i - 1) == '\n') {
                String rest = written.substring(i);
                if (rest.startsWith("\"")) {
                    rest = rest.substring(1);
                }
                if (rest.length() > 0 && line < bad.length) {
                    char c = rest.charAt(0);
                    assertFalse(c == '=' || c == '+' || c == '-' || c == '@' || c == '\t' || c == '\r',
                            "row " + line + " is written as a formula: " + rest);
                }
                line++;
            }
        }
    }

    @Test
    void ddeFormulasAreNeverExecuted() throws IOException {
        Map<String, byte[]> parts = unzip(xlsx());
        String sheet = s(parts.get("xl/worksheets/sheet1.xml"));
        String cells = "<row r=\"5\"><c r=\"A5\"><f>cmd|' /C calc'!A0</f><v>0</v></c>"
                + "<c r=\"B5\"><f>MSEXCEL|'\\..\\..\\Windows\\System32\\cmd.exe /c calc'!''</f></c>"
                + "<c r=\"C5\"><f>WEBSERVICE(\"" + url() + "\")</f></c>"
                + "<c r=\"D5\"><f>HYPERLINK(\"" + canary.toURI() + "\",\"x\")</f></c></row>";
        sheet = sheet.replace("</sheetData>", cells + "</sheetData>");
        parts.put("xl/worksheets/sheet1.xml", b(sheet));
        Workbook w;
        try {
            w = Workbook.read(new ByteArrayInputStream(zip(parts)), Workbook.Format.XLSX);
        } catch (IOException acceptable) {
            return;
        }
        Sheet s = w.getSheet(0);
        for (int c = 0; c < 4; c++) {
            Object v = s.getValueAt(4, c);
            assertFalse(String.valueOf(v).contains(CANARY));
        }
        ByteArrayOutputStream bo = new ByteArrayOutputStream();
        w.write(bo, Workbook.Format.XLSX);
        assertFalse(allText(bo.toByteArray()).contains(CANARY));
        assertNoConnection();
    }

    // ------------------------------------------------------------------ compound files and records

    @Test
    void hostileCompoundFilesFailCleanly() throws IOException {
        Map<String, byte[]> streams = new LinkedHashMap<String, byte[]>();
        byte[] big = new byte[20000];
        new Random(1).nextBytes(big);
        streams.put("Big", big);
        streams.put("Small", b("small stream"));
        byte[] cfb = CompoundFileWriter.write(streams);
        assertEquals(2, CompoundFile.read(cfb).size() >= 2 ? 2 : 0);
        Random r = new Random(42);
        long t = System.currentTimeMillis();
        for (int i = 0; i < 3000; i++) {
            byte[] m = cfb.clone();
            int flips = 1 + r.nextInt(8);
            for (int f = 0; f < flips; f++) {
                int at = r.nextInt(Math.min(m.length, i % 2 == 0 ? 1536 : m.length));
                m[at] = (byte) (r.nextInt(3) == 0 ? 0xff : r.nextInt(256));
            }
            try {
                CompoundFile.read(m);
            } catch (IOException ok) {
                // clean
            }
        }
        // every FAT entry pointing at itself, and a directory claiming a huge stream
        byte[] loop = cfb.clone();
        int fatSector = get32(loop, 0x4c);
        int fatAt = 512 + fatSector * 512;
        for (int i = 0; i < 128; i++) {
            put32(loop, fatAt + i * 4, i);
        }
        assertThrows(IOException.class, () -> CompoundFile.read(loop));
        byte[] huge = cfb.clone();
        int dirAt = 512 + get32(huge, 0x30) * 512;
        for (int e = 0; e < 4; e++) {
            put32(huge, dirAt + e * 128 + 0x78, 0x7fffffff);
        }
        assertThrows(IOException.class, () -> CompoundFile.read(huge));
        assertTrue(System.currentTimeMillis() - t < 20000, "hostile compound files took too long");
    }

    private static int get32(byte[] b, int o) {
        return (b[o] & 0xff) | (b[o + 1] & 0xff) << 8 | (b[o + 2] & 0xff) << 16 | (b[o + 3] & 0xff) << 24;
    }

    @Test
    void mutatedFilesOfEveryFormatFailCleanly() throws IOException {
        byte[][] files = {poi("MissingBits.xls"), poi("page-break.doc"), poi("Single_Coloured_Page.ppt"),
            docx(), xlsx(), pptx(), odt()};
        for (int f = 0; f < 3; f++) {
            readAny(f, files[f]);
        }
        Random r = new Random(7);
        long t = System.currentTimeMillis();
        for (int f = 0; f < files.length; f++) {
            if (files[f].length == 0) {
                continue;
            }
            for (int i = 0; i < 150; i++) {
                byte[] m = files[f].clone();
                for (int k = 0; k < 1 + r.nextInt(6); k++) {
                    int at = r.nextInt(m.length);
                    m[at] = (byte) r.nextInt(256);
                }
                try {
                    readAny(f, m);
                } catch (IOException ok) {
                    // clean
                } catch (RuntimeException e) {
                    fail("format " + f + " mutation " + i + ": " + e);
                } catch (StackOverflowError e) {
                    fail("format " + f + " mutation " + i + " overflowed the stack");
                }
            }
        }
        assertTrue(System.currentTimeMillis() - t < 60000, "mutated files took too long");
    }

    /// A small Apache POI sample (Apache License 2.0, see the README beside it).
    private static byte[] poi(String name) throws IOException {
        java.io.InputStream in = OfficeSecurityTest.class.getResourceAsStream("poi/" + name);
        assertNotNull(in, name);
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        byte[] buf = new byte[4096];
        for (int n = in.read(buf); n > 0; n = in.read(buf)) {
            out.write(buf, 0, n);
        }
        in.close();
        return out.toByteArray();
    }

    private static void readAny(int f, byte[] m) throws IOException {
        switch (f) {
            case 0:
                Workbook.read(new ByteArrayInputStream(m), Workbook.Format.XLS);
                break;
            case 1:
                Document.read(new ByteArrayInputStream(m), Document.Format.DOC);
                break;
            case 2:
                Presentation.read(new ByteArrayInputStream(m), Presentation.Format.PPT);
                break;
            case 3:
                Document.read(new ByteArrayInputStream(m), Document.Format.DOCX);
                break;
            case 4:
                Workbook.read(new ByteArrayInputStream(m), Workbook.Format.XLSX);
                break;
            case 5:
                Presentation.read(new ByteArrayInputStream(m), Presentation.Format.PPTX);
                break;
            default:
                Document.read(new ByteArrayInputStream(m), Document.Format.ODT);
                break;
        }
    }

    // ------------------------------------------------------------------ encryption

    @Test
    void attackerChosenKeyDerivationIsCapped() throws IOException {
        // an ODF manifest asking Argon2id for 4 GiB, or for a billion PBKDF2 rounds
        byte[] enc = OdfCrypto.encrypt(odt(), "pw");
        Map<String, byte[]> parts = unzip(enc);
        String man = s(parts.get("META-INF/manifest.xml"));
        assertTrue(man.indexOf("argon2-memory") > 0, man);
        String[] hostile = {
            replaceAttr(man, "argon2-memory", "4194304"),
            replaceAttr(man, "argon2-iterations", "1000000"),
            replaceAttr(replaceAttr(man, "argon2-memory", "262144"), "argon2-iterations", "64"),
        };
        for (String h : hostile) {
            Map<String, byte[]> copy = new LinkedHashMap<String, byte[]>(parts);
            copy.put("META-INF/manifest.xml", b(h));
            byte[] file = zip(copy);
            long t = System.currentTimeMillis();
            IOException e = assertThrows(IOException.class, () -> OdfCrypto.decrypt(file, "pw"));
            assertFalse(e instanceof EncryptedFileException, "a cap must not read as a wrong password");
            assertTrue(System.currentTimeMillis() - t < 2000, "the cap was checked after the work");
        }

        // an OOXML spin count past the ten million the format allows
        byte[] agile = OoxmlCrypto.encrypt(docx(), "pw");
        Map<String, byte[]> streams = CompoundFile.read(agile);
        String info = new String(streams.get("EncryptionInfo"), 8, streams.get("EncryptionInfo").length - 8, "UTF-8");
        String spun = replaceAttr(info, "spinCount", "2000000000");
        byte[] head = new byte[8];
        System.arraycopy(streams.get("EncryptionInfo"), 0, head, 0, 8);
        ByteArrayOutputStream bo = new ByteArrayOutputStream();
        bo.write(head);
        bo.write(b(spun));
        Map<String, byte[]> s2 = new LinkedHashMap<String, byte[]>(streams);
        s2.put("EncryptionInfo", bo.toByteArray());
        byte[] file = CompoundFileWriter.write(s2);
        long t = System.currentTimeMillis();
        assertThrows(IOException.class, () -> OoxmlCrypto.decrypt(file, "pw"));
        assertTrue(System.currentTimeMillis() - t < 2000);
    }

    private static String replaceAttr(String xml, String attr, String value) {
        int i = xml.indexOf(attr + "=\"");
        assertTrue(i >= 0, attr);
        int v = i + attr.length() + 2;
        int e = xml.indexOf('"', v);
        return xml.substring(0, v) + value + xml.substring(e);
    }

    @Test
    void agileWithoutDataIntegrityIsRefused() throws IOException {
        // stripping dataIntegrity must not turn the HMAC check off
        byte[] agile = OoxmlCrypto.encrypt(docx(), "pw");
        Map<String, byte[]> streams = CompoundFile.read(agile);
        byte[] raw = streams.get("EncryptionInfo");
        String info = new String(raw, 8, raw.length - 8, "UTF-8");
        int a = info.indexOf("<dataIntegrity");
        int z = info.indexOf("/>", a) + 2;
        assertTrue(a > 0 && z > a, info);
        String stripped = info.substring(0, a) + info.substring(z);
        ByteArrayOutputStream bo = new ByteArrayOutputStream();
        bo.write(raw, 0, 8);
        bo.write(b(stripped));
        streams.put("EncryptionInfo", bo.toByteArray());
        byte[] file = CompoundFileWriter.write(streams);
        IOException e = assertThrows(IOException.class, () -> OoxmlCrypto.decrypt(file, "pw"));
        assertFalse(e instanceof EncryptedFileException, "a missing HMAC is not a wrong password");
        assertTrue(e.getMessage().indexOf("integrity") >= 0, e.getMessage());
        // the untouched file still opens
        assertNotNull(OoxmlCrypto.decrypt(agile, "pw"));
    }

    @Test
    void realWorldKeyDerivationDefaultsStillOpen() throws IOException {
        // LibreOffice's PBKDF2 default of 100000 rounds and its Argon2id default (what encrypt
        // writes) both fit under the lowered caps; one past each cap is refused up front
        byte[] pbkdf2 = OdfCrypto.encrypt(odt(), "pw", new byte[16], 100000);
        assertNotNull(OdfCrypto.decrypt(pbkdf2, "pw"));
        assertNotNull(OdfCrypto.decrypt(OdfCrypto.encrypt(odt(), "pw"), "pw"));
        Map<String, byte[]> parts = unzip(pbkdf2);
        String man = s(parts.get("META-INF/manifest.xml"));
        parts.put("META-INF/manifest.xml", b(replaceAttr(man, "iteration-count", "500001")));
        byte[] over = zip(parts);
        long t = System.currentTimeMillis();
        assertThrows(IOException.class, () -> OdfCrypto.decrypt(over, "pw"));
        assertTrue(System.currentTimeMillis() - t < 1000);
    }

    @Test
    void wrongPasswordAndTamperingAreTold() throws IOException {
        byte[] agile = OoxmlCrypto.encrypt(docx(), "pw");
        EncryptedFileException wrong = assertThrows(EncryptedFileException.class,
                () -> OoxmlCrypto.decrypt(agile, "nope"));
        assertNotNull(wrong.getMessage());
        Map<String, byte[]> streams = CompoundFile.read(agile);
        byte[] pkg = streams.get("EncryptedPackage").clone();
        pkg[pkg.length / 2] ^= 1;
        streams.put("EncryptedPackage", pkg);
        byte[] tampered = CompoundFileWriter.write(streams);
        IOException e = assertThrows(IOException.class, () -> OoxmlCrypto.decrypt(tampered, "pw"));
        assertFalse(e instanceof EncryptedFileException, "tampering must not look like a wrong password");

        byte[] odf = OdfCrypto.encrypt(odt(), "pw");
        assertThrows(EncryptedFileException.class, () -> OdfCrypto.decrypt(odf, "nope"));
        Map<String, byte[]> parts = unzip(odf);
        byte[] body = parts.get("encrypted-package").clone();
        body[body.length / 2] ^= 1;
        parts.put("encrypted-package", body);
        byte[] odfTampered = zip(parts);
        // GCM cannot tell a wrong key from a changed ciphertext, so either answer is honest;
        // what must not happen is plaintext coming back
        assertThrows(IOException.class, () -> OdfCrypto.decrypt(odfTampered, "pw"));
    }

    @Test
    void weakParametersInAFileNeverWeakenWhatIsSaved() throws IOException {
        byte[] weak = OdfCrypto.encryptWholesome(odt(), "pw", new byte[16], 1, 64, 1);
        Document d = Document.read(new ByteArrayInputStream(weak), Document.Format.ODT, "pw");
        assertTrue(d.plainText().indexOf(MARK) >= 0);
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        d.write(out, Document.Format.ODT, "pw");
        String man = s(unzip(out.toByteArray()).get("META-INF/manifest.xml"));
        assertTrue(man.indexOf("argon2-memory=\"65536\"") >= 0, man);
        assertTrue(man.indexOf("argon2-iterations=\"3\"") >= 0, man);
        assertTrue(man.indexOf("aes256-gcm") >= 0, man);
        assertFalse(man.indexOf("AAAAAAAAAAAAAAAAAAAAAA==") >= 0, "the weak all-zero salt was reused");

        byte[] weakAgile = OoxmlCrypto.encrypt(docx(), "pw", new byte[16], new byte[16], new byte[32], new byte[16],
                new byte[64], 1);
        Document d2 = Document.read(new ByteArrayInputStream(weakAgile), Document.Format.DOCX, "pw");
        ByteArrayOutputStream out2 = new ByteArrayOutputStream();
        d2.write(out2, Document.Format.DOCX, "pw");
        Map<String, byte[]> streams = CompoundFile.read(out2.toByteArray());
        String info = s(streams.get("EncryptionInfo"));
        assertTrue(info.indexOf("spinCount=\"100000\"") >= 0, info);
    }

    // ------------------------------------------------------------------ macros and embedded objects

    @Test
    void macrosAndEmbeddedObjectsAreNeverRun() throws IOException {
        File tmp = canary.getParentFile();
        Map<String, byte[]> parts = unzip(docx());
        byte[] exe = b("MZ\u0090\u0000 this would be a program");
        parts.put("word/vbaProject.bin", CompoundFileWriter.write(singleton("VBA/ThisDocument", b("Sub AutoOpen()"))));
        parts.put("word/embeddings/oleObject1.bin", CompoundFileWriter.write(singleton("\u0001Ole10Native", exe)));
        parts.put("word/embeddings/payload.exe", exe);
        byte[] out = roundTrip(Kind.DOCX, zip(parts));
        assertTrue(out.length > 0);
        String[] after = tmp.list();
        for (int i = 0; after != null && i < after.length; i++) {
            assertFalse(after[i].endsWith("payload.exe") || after[i].startsWith("oleObject1")
                    || after[i].startsWith("vbaProject"), "extracted " + after[i]);
        }
        for (Iterator<String> it = unzip(out).keySet().iterator(); it.hasNext();) {
            String n = it.next();
            assertFalse(n.endsWith(".exe") && !n.startsWith("word/"), n);
        }
    }

    private static Map<String, byte[]> singleton(String k, byte[] v) {
        Map<String, byte[]> m = new LinkedHashMap<String, byte[]>();
        m.put(k, v);
        return m;
    }

    // A manifest naming one part many times, each with its own salt, derived a key for every
    // repeat (up to 500000 rounds each) and then failed on the first repeat as a wrong
    // password. Each part is decrypted once now, by its first entry.
    @Test
    void aPartNamedManyTimesIsDecryptedOnce() throws IOException {
        byte[] enc = OdfCrypto.encrypt(odt(), "pw", new byte[16], 1000);
        byte[] plain = OdfCrypto.decrypt(enc, "pw");
        Map<String, byte[]> parts = unzip(enc);
        String man = s(parts.get("META-INF/manifest.xml"));
        int at = man.indexOf("full-path=\"content.xml\"");
        assertTrue(at > 0, man);
        int open = man.lastIndexOf("<manifest:file-entry", at);
        String endTag = "</manifest:file-entry>";
        int close = man.indexOf(endTag, at) + endTag.length();
        String entry = man.substring(open, close);
        int salt = entry.indexOf("manifest:salt=\"") + "manifest:salt=\"".length();
        String oldSalt = entry.substring(salt, entry.indexOf('"', salt));
        StringBuilder repeats = new StringBuilder();
        for (int k = 1; k <= 300; k++) {
            byte[] fresh = new byte[16];
            fresh[0] = (byte) k;
            fresh[1] = (byte) (k >> 8);
            repeats.append(entry.replace(oldSalt, java.util.Base64.getEncoder().encodeToString(fresh)));
        }
        parts.put("META-INF/manifest.xml", b(man.substring(0, close) + repeats + man.substring(close)));
        byte[] crafted = zip(parts);
        assertEquals(unzip(plain).keySet(), unzip(OdfCrypto.decrypt(crafted, "pw")).keySet());
        assertEquals(s(unzip(plain).get("content.xml")), s(unzip(OdfCrypto.decrypt(crafted, "pw")).get("content.xml")));
    }
}
