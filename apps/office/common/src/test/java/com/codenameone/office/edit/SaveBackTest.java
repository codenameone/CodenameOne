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
package com.codenameone.office.edit;

import com.codename1.io.FileSystemStorage;
import com.codename1.io.Util;
import com.codename1.presentation.Presentation;
import com.codename1.spreadsheet.Workbook;
import com.codename1.testing.junit.CodenameOneTest;
import com.codename1.wordprocessing.Document;
import com.codenameone.office.commands.Ask;
import com.codenameone.office.model.OfficeFile;
import com.codenameone.office.model.PartKind;
import com.codenameone.office.storage.FileEntry;
import com.codenameone.office.storage.LocalStorageProvider;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assertions.fail;

/// A file opened in another format is saved back to that file, in that format, with no
/// native copy in the app's storage; a format that can only be read asks for a new name, and
/// content the format cannot hold is named before it is dropped.
@CodenameOneTest
public class SaveBackTest {
    private static final String EDIT = "Edited here";

    @AfterEach
    public void reset() {
        Ask.setAnswers(null);
    }

    private static String dir(String name) {
        String d = FileSystemStorage.getInstance().getAppHomePath() + "sv-" + name + "-" + System.nanoTime() + "/";
        FileSystemStorage.getInstance().mkdir(d);
        return d;
    }

    private static byte[] load(String path) throws IOException {
        try (InputStream in = FileSystemStorage.getInstance().openInputStream(path)) {
            return Util.readInputStream(in);
        }
    }

    private static void store(String path, byte[] data) throws IOException {
        try (OutputStream out = FileSystemStorage.getInstance().openOutputStream(path)) {
            out.write(data);
        }
    }

    // a file of the format, written by the same core writers the app exports with
    private static byte[] source(PartKind kind, String ext) throws IOException {
        if ("md".equals(ext)) {
            return "# Notes\n\nFirst line.\n".getBytes("UTF-8");
        }
        PartEditor ed = PartEditors.open(kind, kind.empty());
        if (kind == PartKind.DOCUMENT) {
            edit(ed, "First line");
        } else if (kind == PartKind.SHEET) {
            ((PartEditors.SheetEditor) ed).getWorkbook().getSheet(0).setCellValue(1, 0, "keep");
        }
        return Imports.export(ed, ext);
    }

    private static void edit(PartEditor ed) {
        edit(ed, EDIT);
    }

    private static void edit(PartEditor ed, String text) {
        if (ed instanceof PartEditors.DocEditor) {
            com.codename1.wordprocessing.DocumentModel m = ((PartEditors.DocEditor) ed).getModel();
            for (Object block : m.getDocument().blocks) {
                if (block instanceof com.codename1.wordprocessing.Paragraph) {
                    m.insertText(new com.codename1.wordprocessing.TextPosition(
                            ((com.codename1.wordprocessing.Paragraph) block).id, 0), text + " ", null);
                    break;
                }
            }
        } else if (ed instanceof PartEditors.SheetEditor) {
            ((PartEditors.SheetEditor) ed).getWorkbook().getSheet(0).setCellValue(0, 0, EDIT);
        } else {
            ToolStrips s = new ToolStrips(ed);
            s.build(ed::undo, ed::redo, k -> { });
            s.getCommands().run("slide.new", null);
        }
    }

    private static void roundTrip(PartKind kind, String ext) throws Throwable {
        DocCommandsTest.onEdt(() -> {
            String d = dir(ext);
            LocalStorageProvider local = new LocalStorageProvider(d + "store/");
            String path = d + "file." + ext;
            store(path, source(kind, ext));
            OfficeFile f = Imports.read(path, load(path));
            PartEditor ed = PartEditors.open(kind, f.getRoot().getData(), f.getMarkup());
            int slides = ed instanceof PartEditors.DeckEditor
                    ? ((PartEditors.DeckEditor) ed).getModel().getPresentation().getSlides().size() : 0;
            edit(ed);
            SaveTarget t = new SaveTarget(local, path, kind, ext);
            t.setSource(load(path));
            assertFalse(t.needsName());
            assertTrue(t.prepare(f, ed, "file", false), ext);
            t.save(ed, "file", null);
            assertEquals(path, t.getId());
            byte[] saved = load(path);
            if (kind == PartKind.DOCUMENT) {
                Document doc = Document.read(new ByteArrayInputStream(saved), Document.Format.forFileName(path));
                assertTrue(doc.toString(Document.Format.TEXT).indexOf(EDIT) >= 0, ext);
            } else if (kind == PartKind.SHEET) {
                byte[] head = new byte[Math.min(8, saved.length)];
                System.arraycopy(saved, 0, head, 0, head.length);
                assertEquals(Workbook.Format.detect(path, head), Workbook.Format.detect("x." + ext, head));
                Workbook wb = Workbook.read(new ByteArrayInputStream(saved), Workbook.Format.detect(path, head));
                assertEquals(EDIT, String.valueOf(wb.getSheet(0).getCellValue(0, 0)), ext);
            } else {
                assertEquals(Presentation.Format.forFileName(path), Presentation.detect(saved), ext);
                assertEquals(slides + 1, Presentation.read(saved).getSlides().size(), ext);
            }
            if (!"md".equals(ext) && !"csv".equals(ext)) {
                // a zip container, not the native format
                assertEquals('P', (char) saved[0], ext);
            }
            // the app's storage gained no native copy, and lists the file by its path
            for (FileEntry e : local.list()) {
                assertNotNull(e.getFormat(), e.getId());
            }
            String[] names = FileSystemStorage.getInstance().listFiles(d + "store/");
            if (names != null) {
                for (String n : names) {
                    assertFalse(n.endsWith(".cn1office"), n);
                }
            }
            // a new title renames the file
            t.save(ed, "renamed", null);
            assertTrue(FileSystemStorage.getInstance().exists(d + "renamed." + ext));
            assertFalse(FileSystemStorage.getInstance().exists(path));
        });
    }

    @Test
    public void docxSavesBackAsDocx() throws Throwable {
        roundTrip(PartKind.DOCUMENT, "docx");
    }

    @Test
    public void odtSavesBackAsOdt() throws Throwable {
        roundTrip(PartKind.DOCUMENT, "odt");
    }

    @Test
    public void markdownSavesBackAsMarkdown() throws Throwable {
        roundTrip(PartKind.DOCUMENT, "md");
    }

    @Test
    public void xlsxSavesBackAsXlsx() throws Throwable {
        roundTrip(PartKind.SHEET, "xlsx");
    }

    @Test
    public void odsSavesBackAsOds() throws Throwable {
        roundTrip(PartKind.SHEET, "ods");
    }

    @Test
    public void csvSavesBackAsCsv() throws Throwable {
        roundTrip(PartKind.SHEET, "csv");
    }

    @Test
    public void pptxSavesBackAsPptx() throws Throwable {
        roundTrip(PartKind.DECK, "pptx");
    }

    @Test
    public void odpSavesBackAsOdp() throws Throwable {
        roundTrip(PartKind.DECK, "odp");
    }

    private static List<String> answer(final String name, final int choice) {
        final List<String> asked = new ArrayList<String>();
        Ask.setAnswers(new Ask.Answers() {
            @Override
            public String value(String title) {
                asked.add(title);
                return name;
            }

            @Override
            public int choice(String title, String[] labels) {
                asked.add(title);
                return choice;
            }

            @Override
            public void told(String title, String text) {
                asked.add(title);
            }
        });
        return asked;
    }

    @Test
    public void protectedDocxSavesBackEncrypted() throws Throwable {
        DocCommandsTest.onEdt(() -> {
            String d = dir("enc");
            LocalStorageProvider local = new LocalStorageProvider(d + "store/");
            String path = d + "file.docx";
            store(path, source(PartKind.DOCUMENT, "docx"));
            OfficeFile f = Imports.read(path, load(path));
            PartEditor ed = PartEditors.open(PartKind.DOCUMENT, f.getRoot().getData(), f.getMarkup());
            edit(ed);
            SaveTarget t = new SaveTarget(local, path, PartKind.DOCUMENT, "docx");
            assertTrue(t.prepare(f, ed, "file", false));
            t.save(ed, "file", "s3cret");
            byte[] saved = load(path);
            // an OLE compound file holding the encrypted package, never a readable zip
            assertEquals((byte) 0xD0, saved[0]);
            try {
                Document.read(new ByteArrayInputStream(saved), Document.Format.DOCX);
                fail("an encrypted DOCX opened without its password");
            } catch (com.codename1.io.EncryptedFileException expected) {
                assertFalse(expected.isWrongPassword());
            }
            Document back = Document.read(new ByteArrayInputStream(saved), Document.Format.DOCX, "s3cret");
            assertTrue(back.toString(Document.Format.TEXT).indexOf(EDIT) >= 0);
            // a format with no protection refuses rather than writing the content in the clear
            SaveTarget csv = new SaveTarget(local, d + "file.md", PartKind.DOCUMENT, "md");
            try {
                csv.save(ed, "file", "s3cret");
                fail("a password was written to Markdown");
            } catch (java.io.IOException expected) {
                assertTrue(expected.getMessage().indexOf("password") >= 0);
            }
        });
    }

    // A protected file in a Drive for desktop folder opens with its password and saves back
    // in place: the one file there holds cipher text only, with no plaintext copy, temp or
    // backup beside it for the sync client to upload, and none in the save spool either
    @Test
    public void protectedDocxInASyncedFolderSavesInPlaceAsCipherTextOnly() throws Throwable {
        DocCommandsTest.onEdt(() -> {
            FileSystemStorage fs = FileSystemStorage.getInstance();
            String home = dir("synced");
            String drive = home + "Library/CloudStorage/GoogleDrive-pat@example.com/My Drive/";
            fs.mkdir(home + "Library/");
            fs.mkdir(home + "Library/CloudStorage/");
            fs.mkdir(home + "Library/CloudStorage/GoogleDrive-pat@example.com/");
            fs.mkdir(drive);
            com.codename1.ui.CN.setProperty("office.home", home);
            com.codename1.ui.CN.setProperty("office.os", "mac");
            try {
                com.codenameone.office.storage.SyncedFolders.Folder folder = null;
                for (com.codenameone.office.storage.SyncedFolders.Folder f
                        : com.codenameone.office.storage.SyncedFolders.detect()) {
                    if (f.getPath().equals(drive)) {
                        folder = f;
                    }
                }
                assertNotNull(folder, "the Drive folder is found");
                com.codenameone.office.storage.SyncedFolderProvider synced =
                        new com.codenameone.office.storage.SyncedFolderProvider(folder);
                String path = drive + "minutes.docx";
                store(path, Imports.protect(source(PartKind.DOCUMENT, "docx"), "docx", "s3cret"));
                Ask.setAnswers(new Ask.Answers() {
                    @Override
                    public String value(String title) {
                        return "s3cret";
                    }

                    @Override
                    public int choice(String title, String[] labels) {
                        return 0;
                    }

                    @Override
                    public void told(String title, String text) {
                    }
                });
                OfficeFile f = Imports.read(path, synced.load(path));
                assertEquals("s3cret", f.getPassword(), "it opened with its password");
                PartEditor ed = PartEditors.open(PartKind.DOCUMENT, f.getRoot().getData(), f.getMarkup());
                edit(ed);
                SaveTarget t = new SaveTarget(synced, path, PartKind.DOCUMENT, "docx");
                assertTrue(t.prepare(f, ed, "minutes", false));
                t.save(ed, "minutes", f.getPassword());

                String[] names = fs.listFiles(drive);
                assertEquals(1, names.length, java.util.Arrays.toString(names));
                assertEquals("minutes.docx", names[0]);
                byte[] saved = load(path);
                assertEquals((byte) 0xD0, saved[0]);
                assertEquals((byte) 0xCF, saved[1]);
                assertEquals((byte) 0x11, saved[2]);
                assertEquals((byte) 0xE0, saved[3]);
                byte[] marker = EDIT.getBytes("UTF-8");
                assertFalse(contains(saved, marker), "the edit is not readable on disk");
                Document back = Document.read(new ByteArrayInputStream(saved), Document.Format.DOCX, "s3cret");
                assertTrue(back.toString(Document.Format.TEXT).indexOf(EDIT) >= 0);
                String spool = SealedSpool.tempDir();
                if (fs.exists(spool)) {
                    for (String n : fs.listFiles(spool)) {
                        if (!fs.isDirectory(spool + n)) {
                            assertFalse(contains(load(spool + n), marker), "plaintext left in " + n);
                        }
                    }
                }
                OfficeFile again = Imports.read(path, synced.load(path));
                assertEquals("s3cret", again.getPassword(), "it opens again with the same password");
            } finally {
                com.codename1.ui.CN.setProperty("office.home", "");
                com.codename1.ui.CN.setProperty("office.os", "");
            }
        });
    }

    private static boolean contains(byte[] data, byte[] part) {
        for (int i = 0; i + part.length <= data.length; i++) {
            int j = 0;
            while (j < part.length && data[i + j] == part[j]) {
                j++;
            }
            if (j == part.length) {
                return true;
            }
        }
        return false;
    }

    @Test
    public void docFirstSaveAsksForANameAndFormat() throws Throwable {
        DocCommandsTest.onEdt(() -> {
            String d = dir("doc");
            LocalStorageProvider local = new LocalStorageProvider(d + "store/");
            String old = d + "legacy.doc";
            store(old, "not really a doc".getBytes("UTF-8"));
            PartEditor ed = PartEditors.open(PartKind.DOCUMENT, PartKind.DOCUMENT.empty());
            edit(ed);
            OfficeFile f = new OfficeFile(PartKind.DOCUMENT, "legacy");
            SaveTarget t = new SaveTarget(local, old, PartKind.DOCUMENT, "doc");
            assertTrue(t.needsName());
            // an autosave never asks
            assertThrows(IOException.class, () -> t.prepare(f, ed, "legacy", false));
            List<String> asked = answer("Fresh", 0);
            assertTrue(t.prepare(f, ed, "legacy", true));
            assertEquals("Save as", asked.get(0));
            assertEquals("Format", asked.get(1));
            t.save(ed, "Fresh", null);
            assertEquals(d + "Fresh.docx", t.getId());
            Document doc = Document.read(new ByteArrayInputStream(load(t.getId())), Document.Format.DOCX);
            assertTrue(doc.toString(Document.Format.TEXT).indexOf(EDIT) >= 0);
            // the original is left alone, and the next save asks nothing
            assertTrue(FileSystemStorage.getInstance().exists(old));
            asked.clear();
            assertTrue(t.prepare(f, ed, "Fresh", true));
            assertTrue(asked.isEmpty());
        });
    }

    @Test
    public void embeddedPartIsNamedBeforeItIsDropped() throws Throwable {
        DocCommandsTest.onEdt(() -> {
            String d = dir("loss");
            LocalStorageProvider local = new LocalStorageProvider(d + "store/");
            for (String ext : new String[]{"docx", "csv"}) {
                PartKind kind = "csv".equals(ext) ? PartKind.SHEET : PartKind.DOCUMENT;
                OfficeFile f = new OfficeFile(kind, "x");
                f.addPart(PartKind.DRAWING, PartKind.DRAWING.empty());
                PartEditor ed = PartEditors.open(kind, kind.empty());
                assertTrue(SaveTarget.losses(f, ed, ext).contains("the embedded object"), ext);
                SaveTarget t = new SaveTarget(local, d + "x." + ext, kind, ext);
                // an autosave does not drop it unasked
                assertThrows(IOException.class, () -> t.prepare(f, ed, "x", false));
                List<String> asked = answer(null, 1);
                // "Save as Codename One file" keeps everything
                assertFalse(t.prepare(f, ed, "x", true), ext);
                assertEquals("Save as ." + ext, asked.get(0));
                assertFalse(FileSystemStorage.getInstance().exists(d + "x." + ext));
                // "Save" writes the format, and is not asked again
                answer(null, 0);
                assertTrue(t.prepare(f, ed, "x", true), ext);
                asked = answer(null, -1);
                assertTrue(t.prepare(f, ed, "x", true), ext);
                assertTrue(asked.isEmpty());
            }
            assertNull(SaveTarget.writable(PartKind.DOCUMENT, "doc"));
            assertEquals("adoc", SaveTarget.writable(PartKind.DOCUMENT, "AsciiDoc"));
            assertEquals("tex", SaveTarget.writable(PartKind.DOCUMENT, "LaTeX"));
            assertEquals("tex", SaveTarget.writable(PartKind.DOCUMENT, "tex"));
            assertEquals(com.codename1.wordprocessing.Document.Format.TEX, PartEditors.markupFormat("tex"));
        });
    }

    @Test
    public void docmKeepsItsMacrosAndAsksBeforeLosingMarkup() throws Throwable {
        DocCommandsTest.onEdt(() -> {
            String d = dir("docm");
            LocalStorageProvider local = new LocalStorageProvider(d + "store/");
            java.util.Map<String, byte[]> p = unzip(source(PartKind.DOCUMENT, "docx"));
            String rels = new String(p.get("word/_rels/document.xml.rels"), "UTF-8");
            p.put("word/_rels/document.xml.rels", rels.replace("</Relationships>", "<Relationship Id=\"rIdVba\" "
                    + "Type=\"http://schemas.microsoft.com/office/2006/relationships/vbaProject\" "
                    + "Target=\"vbaProject.bin\"/></Relationships>").getBytes("UTF-8"));
            p.put("word/vbaProject.bin", new byte[]{1, 2, 3});
            String macro = "application/vnd.ms-word.document.macroEnabled.main+xml";
            String ct = new String(p.get("[Content_Types].xml"), "UTF-8")
                    .replace("application/vnd.openxmlformats-officedocument.wordprocessingml.document.main+xml", macro)
                    .replace("</Types>", "<Override PartName=\"/word/vbaProject.bin\" "
                            + "ContentType=\"application/vnd.ms-office.vbaProject\"/></Types>");
            p.put("[Content_Types].xml", ct.getBytes("UTF-8"));
            String body = new String(p.get("word/document.xml"), "UTF-8");
            p.put("word/document.xml", body.replace("<w:body>", "<w:body><w:p><w:permStart w:id=\"1\" "
                    + "w:edGrp=\"everyone\"/><w:permEnd w:id=\"1\"/></w:p>").getBytes("UTF-8"));
            String path = d + "file.docm";
            store(path, zip(p));
            OfficeFile f = Imports.read(path, load(path));
            PartEditor ed = PartEditors.open(PartKind.DOCUMENT, f.getRoot().getData(), f.getMarkup());
            edit(ed);
            SaveTarget t = new SaveTarget(local, path, PartKind.DOCUMENT, "docm");
            t.setSource(load(path));
            assertFalse(t.needsName());
            assertEquals("docm", t.getFormat());
            // autosave never overwrites a file whose save loses something until confirmed once
            assertThrows(IOException.class, () -> t.prepare(f, ed, "file", false));
            List<String> lost = t.packageLosses(ed);
            assertTrue(lost.contains("editing permissions"), lost.toString());
            assertFalse(lost.contains("macros"), lost.toString());
            List<String> asked = answer(null, 0);
            assertTrue(t.prepare(f, ed, "file", true));
            assertEquals("Save as .docm", asked.get(0));
            assertTrue(t.prepare(f, ed, "file", false));
            t.save(ed, "file", null);
            java.util.Map<String, byte[]> saved = unzip(load(path));
            assertTrue(saved.containsKey("word/vbaProject.bin"));
            assertTrue(new String(saved.get("[Content_Types].xml"), "UTF-8").indexOf(macro) >= 0);
            Document doc = Document.read(new ByteArrayInputStream(load(path)), Document.Format.DOCX);
            assertTrue(doc.toString(Document.Format.TEXT).indexOf(EDIT) >= 0);
        });
    }

    private static java.util.Map<String, byte[]> unzip(byte[] data) throws IOException {
        java.util.Map<String, byte[]> m = new java.util.LinkedHashMap<String, byte[]>();
        java.util.zip.ZipInputStream z = new java.util.zip.ZipInputStream(new ByteArrayInputStream(data));
        for (java.util.zip.ZipEntry e = z.getNextEntry(); e != null; e = z.getNextEntry()) {
            java.io.ByteArrayOutputStream b = new java.io.ByteArrayOutputStream();
            byte[] buf = new byte[8192];
            for (int n = z.read(buf); n > 0; n = z.read(buf)) {
                b.write(buf, 0, n);
            }
            m.put(e.getName(), b.toByteArray());
        }
        return m;
    }

    private static byte[] zip(java.util.Map<String, byte[]> parts) throws IOException {
        java.io.ByteArrayOutputStream out = new java.io.ByteArrayOutputStream();
        try (java.util.zip.ZipOutputStream z = new java.util.zip.ZipOutputStream(out)) {
            for (java.util.Map.Entry<String, byte[]> e : parts.entrySet()) {
                z.putNextEntry(new java.util.zip.ZipEntry(e.getKey()));
                z.write(e.getValue());
                z.closeEntry();
            }
        }
        return out.toByteArray();
    }

    private static PartEditor sheetEditor(Workbook book) throws IOException {
        java.io.ByteArrayOutputStream out = new java.io.ByteArrayOutputStream();
        book.write(out, Workbook.Format.XLSX);
        return PartEditors.open(PartKind.SHEET, out.toByteArray());
    }

    private static PartEditor docEditor(Document doc) throws IOException {
        java.io.ByteArrayOutputStream out = new java.io.ByteArrayOutputStream();
        doc.write(out, Document.Format.NATIVE);
        return PartEditors.open(PartKind.DOCUMENT, out.toByteArray());
    }

    @Test
    public void sheetLossesNameWhatTheWorkbookUses() throws Throwable {
        DocCommandsTest.onEdt(() -> {
            OfficeFile f = new OfficeFile(PartKind.SHEET, "x");
            Workbook plain = new Workbook();
            plain.addSheet("A").setCellValue(0, 0, "v");
            PartEditor ed = sheetEditor(plain);
            assertTrue(SaveTarget.losses(f, ed, "csv").isEmpty(), String.valueOf(SaveTarget.losses(f, ed, "csv")));
            assertTrue(SaveTarget.losses(f, ed, "ods").isEmpty());
            Workbook rich = new Workbook();
            com.codename1.spreadsheet.Sheet s = rich.addSheet("A");
            s.setCellValue(0, 0, Double.valueOf(2));
            s.setCellFormula(1, 0, "=A1*2");
            s.setCellComment(0, 0, "note");
            s.addMergedRegion(2, 0, 2, 1);
            s.setProtected(true);
            s.addChart(new com.codename1.spreadsheet.SheetChart(com.codename1.spreadsheet.SheetChart.BAR, 0, 0, 1, 0));
            rich.addSheet("B");
            ed = sheetEditor(rich);
            List<String> csv = SaveTarget.losses(f, ed, "csv");
            for (String want : new String[]{"sheets after the first", "formulas (their values are kept)",
                "merged cells", "comments and links", "charts", "sheet protection"}) {
                assertTrue(csv.contains(want), want + " in " + csv);
            }
            assertFalse(csv.contains("data validation"));
            assertEquals(1, SaveTarget.losses(f, ed, "ods").size());
            assertTrue(SaveTarget.losses(f, ed, "ods").contains("charts"));
            assertTrue(SaveTarget.losses(f, ed, "xlsx").isEmpty());
        });
    }

    @Test
    public void documentLossesNameWhatTheDocumentUses() throws Throwable {
        DocCommandsTest.onEdt(() -> {
            OfficeFile f = new OfficeFile(PartKind.DOCUMENT, "x");
            Document doc = Document.read(new ByteArrayInputStream(
                    "<p>plain <span style=\"color:#ff0000\">red</span></p>".getBytes("UTF-8")), Document.Format.HTML);
            PartEditor ed = docEditor(doc);
            assertTrue(SaveTarget.losses(f, ed, "docx").isEmpty());
            assertTrue(SaveTarget.losses(f, ed, "rtf").isEmpty());
            assertFalse(SaveTarget.losses(f, ed, "md").isEmpty());
            List<com.codename1.wordprocessing.Block> top = new ArrayList<com.codename1.wordprocessing.Block>();
            top.add(new com.codename1.wordprocessing.Paragraph("h9", com.codename1.wordprocessing.RichText.of("Top")));
            Document headed = doc.withHeaders(top, null, null, null);
            assertEquals(1, SaveTarget.losses(f, docEditor(headed), "rtf").size());
            assertTrue(SaveTarget.losses(f, docEditor(headed), "rtf").contains("headers and footers"));
            assertTrue(SaveTarget.losses(f, docEditor(headed), "odt").isEmpty());
        });
    }
}
