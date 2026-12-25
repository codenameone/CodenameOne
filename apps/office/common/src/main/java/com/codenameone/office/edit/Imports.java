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

import com.codename1.art.ArtFormats;
import com.codename1.impl.office.OdfCrypto;
import com.codename1.impl.office.PackageCrypto;
import com.codename1.io.EncryptedFileException;
import com.codename1.art.NativeFormat;
import com.codename1.io.filechooser.FileTypeFilter;
import com.codename1.presentation.Presentation;
import com.codename1.io.zip.ZipArchiveOutputStream;
import java.util.zip.ZipEntry;
import com.codename1.presentation.SlideRenderer;
import com.codename1.ui.Image;
import com.codename1.ui.util.ImageIO;
import com.codename1.spreadsheet.SheetPdfExport;
import com.codename1.spreadsheet.Workbook;
import com.codename1.ui.Graphics;
import com.codename1.wordprocessing.Document;
import com.codename1.wordprocessing.DocumentLayout;
import com.codename1.wordprocessing.LayoutPage;
import com.codename1.wordprocessing.LayoutPainter;
import com.codename1.wordprocessing.ScreenMeasurer;
import com.codenameone.office.model.FileCrypto;
import com.codenameone.office.model.OfficeFile;
import com.codenameone.office.model.PartKind;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;

/// Opening files made elsewhere, and exporting to them.
public final class Imports {
    private Imports() {
    }

    private static final String[] DOCUMENT_EXT = {"docx", "docm", "dotx", "doc", "pages", "odt", "rtf", "txt", "md", "markdown",
        "adoc", "asciidoc", "asc", "tex", "latex", "ltx", "html", "htm", "cn1doc"};
    private static final String[] SHEET_EXT = {"xlsx", "xlsm", "xls", "ods", "csv", "tsv"};
    private static final String[] DECK_EXT = {"pptx", "pptm", "odp", "key", "ppt", "cn1slides"};
    private static final String[] DRAWING_EXT = {"svg", "psd", "psb", "sketch", "cn1gfx"};
    // offered by the Open dialog only so that choosing one says how to open it: a Numbers
    // spreadsheet could not be picked at all, so nothing said what to do with it
    private static final String[] EXPLAINED_EXT = {"numbers"};

    /// The filters of the Open dialog: every file that can be opened, then each kind.
    ///
    /// #### Returns
    ///
    /// the filters
    public static FileTypeFilter[] openFilters() {
        String[] all = concat(new String[]{"cn1office"}, DOCUMENT_EXT, SHEET_EXT, EXPLAINED_EXT, DECK_EXT, DRAWING_EXT);
        return new FileTypeFilter[]{
            new FileTypeFilter("All documents").extensions(all),
            new FileTypeFilter("Office files").extensions("cn1office"),
            new FileTypeFilter("Documents").extensions(DOCUMENT_EXT),
            new FileTypeFilter("Spreadsheets").extensions(concat(SHEET_EXT, EXPLAINED_EXT)),
            new FileTypeFilter("Presentations").extensions(DECK_EXT),
            new FileTypeFilter("Drawings").extensions(DRAWING_EXT)
        };
    }

    private static String[] concat(String[]... parts) {
        int n = 0;
        for (String[] p : parts) {
            n += p.length;
        }
        String[] out = new String[n];
        int at = 0;
        for (String[] p : parts) {
            System.arraycopy(p, 0, out, at, p.length);
            at += p.length;
        }
        return out;
    }

    /// The extension of a file name, without the dot.
    ///
    /// #### Parameters
    ///
    /// - `name`: the file's path or name
    ///
    /// #### Returns
    ///
    /// the extension, empty when there is none
    public static String extension(String name) {
        int slash = Math.max(name.lastIndexOf('/'), name.lastIndexOf('\\'));
        int dot = name.lastIndexOf('.');
        return dot <= slash ? "" : name.substring(dot + 1);
    }

    private static boolean in(String ext, String[] list) {
        for (String e : list) {
            if (e.equalsIgnoreCase(ext)) {
                return true;
            }
        }
        return false;
    }

    /// The title a file gets from its name: the name without folder or extension.
    ///
    /// #### Parameters
    ///
    /// - `path`: the file's path or name
    ///
    /// #### Returns
    ///
    /// the title
    public static String title(String path) {
        int slash = Math.max(path.lastIndexOf('/'), path.lastIndexOf('\\'));
        String name = path.substring(slash + 1);
        int dot = name.lastIndexOf('.');
        return dot > 0 ? name.substring(0, dot) : name;
    }

    /// Reads a saved Office file, asking for its password when it is protected. A wrong
    /// password asks again, three times at most; cancelling or running out of tries is an
    /// `IOException` that says so, never a crash.
    ///
    /// #### Parameters
    ///
    /// - `data`: the saved bytes
    ///
    /// #### Returns
    ///
    /// the file, which keeps its password so it is saved protected again
    ///
    /// #### Throws
    ///
    /// - `IOException`: when the password is not given or the file is damaged
    public static OfficeFile unlock(byte[] data) throws IOException {
        if (!FileCrypto.isEncrypted(data)) {
            return OfficeFile.read(data);
        }
        String hint = "This file is protected. Its password";
        for (int i = 0; i < 3; i++) {
            String pw = com.codenameone.office.commands.Ask.password("Password", hint);
            if (pw == null) {
                throw new IOException("The file was not opened: it is protected by a password.");
            }
            try {
                return OfficeFile.read(data, pw);
            } catch (FileCrypto.WrongPasswordException ex) {
                hint = "Wrong password. Try again";
            }
        }
        throw new IOException("Wrong password. The file was not opened.");
    }

    /// Reads a password-protected DOCX, XLSX, PPTX, ODT, ODS or ODP, asking for the password
    /// three times at most. The file keeps the password, so it stays protected when saved or
    /// exported again.
    private static OfficeFile readProtected(String path, byte[] data) throws IOException {
        String hint = "This file is protected. Its password";
        for (int i = 0; i < 3; i++) {
            String pw = com.codenameone.office.commands.Ask.password("Password", hint);
            if (pw == null) {
                throw new IOException("The file was not opened: it is protected by a password.");
            }
            byte[] plain;
            try {
                plain = PackageCrypto.unlock(data, pw);
            } catch (EncryptedFileException ex) {
                hint = "Wrong password. Try again";
                plain = null;
            }
            if (plain != null) {
                OfficeFile f = read(plainPath(path, data), plain);
                f.setPassword(pw);
                return f;
            }
        }
        throw new IOException("Wrong password. The file was not opened.");
    }

    /// An encrypted Office Open XML file is a compound file whatever it is called; once
    /// decrypted, a `.doc`, `.xls` or `.ppt` name is read as its XML twin.
    static String plainPath(String path, byte[] data) {
        if (!PackageCrypto.isEncryptedOoxml(data)) {
            return path;
        }
        String ext = extension(path);
        String twin = "doc".equalsIgnoreCase(ext) ? "docx" : "xls".equalsIgnoreCase(ext) ? "xlsx"
                : "ppt".equalsIgnoreCase(ext) ? "pptx" : null;
        return twin == null ? path : path.substring(0, path.length() - ext.length()) + twin;
    }

    /// Reads a file of any supported kind into an Office file.
    ///
    /// #### Parameters
    ///
    /// - `path`: the file's name, for its extension and title
    /// - `data`: its content
    ///
    /// #### Returns
    ///
    /// the file, not yet stored anywhere
    ///
    /// #### Throws
    ///
    /// - `IOException`: when the file is not one that can be opened, or is damaged
    /// The path of the BibTeX database a LaTeX file names: the file `\\bibliography{name}`
    /// names (the first of several) beside it, or else the file's own name with `.bib`.
    ///
    /// #### Parameters
    ///
    /// - `texPath`: the LaTeX file's path
    ///
    /// - `tex`: its source
    ///
    /// #### Returns
    ///
    /// the database's path
    public static String bibPath(String texPath, String tex) {
        int slash = Math.max(texPath.lastIndexOf('/'), texPath.lastIndexOf('\\'));
        String dir = texPath.substring(0, slash + 1);
        int at = tex.indexOf("\\bibliography{");
        while (at > 0 && lineCommented(tex, at)) {
            at = tex.indexOf("\\bibliography{", at + 1);
        }
        if (at >= 0) {
            int open = at + 14;
            int close = tex.indexOf('}', open);
            String names = close < 0 ? "" : tex.substring(open, close);
            int comma = names.indexOf(',');
            String name = (comma < 0 ? names : names.substring(0, comma)).trim();
            if (name.length() > 0) {
                return dir + (name.endsWith(".bib") ? name : name + ".bib");
            }
        }
        int dot = texPath.lastIndexOf('.');
        return (dot > slash ? texPath.substring(0, dot) : texPath) + ".bib";
    }

    private static boolean lineCommented(String s, int at) {
        for (int i = at - 1; i >= 0 && s.charAt(i) != '\n'; i--) {
            if (s.charAt(i) == '%' && (i == 0 || s.charAt(i - 1) != '\\')) {
                return true;
            }
        }
        return false;
    }

    // The BibTeX database beside a LaTeX file on the device, or null when there is none.
    private static String siblingBib(String path, byte[] data) {
        try {
            String p = bibPath(path, new String(data, "UTF-8"));
            com.codename1.io.FileSystemStorage fs = com.codename1.io.FileSystemStorage.getInstance();
            if (!fs.exists(p)) {
                return null;
            }
            java.io.InputStream in = fs.openInputStream(p);
            try {
                ByteArrayOutputStream out = new ByteArrayOutputStream();
                byte[] buf = new byte[8192];
                int n;
                while ((n = in.read(buf)) > 0) {
                    out.write(buf, 0, n);
                }
                return new String(out.toByteArray(), "UTF-8");
            } finally {
                in.close();
            }
        } catch (IOException | RuntimeException ex) {
            // a path the file system does not answer for (a cloud title): no database
            return null;
        }
    }

    public static OfficeFile read(String path, byte[] data) throws IOException {
        String ext = extension(path);
        if ("cn1office".equalsIgnoreCase(ext) || FileCrypto.isEncrypted(data)) {
            return unlock(data);
        }
        if (PackageCrypto.isEncryptedOoxml(data) || OdfCrypto.isEncrypted(data)) {
            return readProtected(path, data);
        }
        String title = title(path);
        if (PartEditors.markupFormat(ext) != null) {
            // kept as the text it is: the document opens restricted to what the format
            // can say and saves back as the same file, untouched lines unchanged
            OfficeFile f = wrap(PartKind.DOCUMENT, title, data);
            f.setMarkup(PartEditors.markupFormat(ext).extension());
            if (PartEditors.markupFormat(ext) == Document.Format.TEX) {
                f.setBib(siblingBib(path, data));
            }
            return f;
        }
        if (in(ext, DOCUMENT_EXT)) {
            Document.Format f = Document.Format.forFileName(path);
            if (f == null) {
                throw new IOException("Not a document: " + path);
            }
            Document doc = Document.read(new ByteArrayInputStream(data), f);
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            doc.write(out, Document.Format.NATIVE);
            return withApprovals(wrap(PartKind.DOCUMENT, title, out.toByteArray()), data);
        }
        if (in(ext, SHEET_EXT)) {
            byte[] head = new byte[Math.min(8, data.length)];
            System.arraycopy(data, 0, head, 0, head.length);
            Workbook wb = Workbook.read(new ByteArrayInputStream(data), Workbook.Format.detect(path, head));
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            wb.write(out, Workbook.Format.XLSX);
            return withApprovals(wrap(PartKind.SHEET, title, out.toByteArray()), data);
        }
        if (in(ext, DECK_EXT)) {
            return wrap(PartKind.DECK, title, Presentation.read(data).toBytes(Presentation.Format.NATIVE));
        }
        if (in(ext, DRAWING_EXT)) {
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            NativeFormat.write(ArtFormats.read(data), out);
            return wrap(PartKind.DRAWING, title, out.toByteArray());
        }
        if ("numbers".equalsIgnoreCase(ext)) {
            throw new IOException("Numbers spreadsheets cannot be opened yet. In Numbers, choose File > Export To > "
                    + "Excel, then open the exported file.");
        }
        throw new IOException("Office cannot open ." + ext + " files");
    }

    /// The format a deck is read from its path in, or null when the path is not a deck that
    /// [#readDeck] opens: Keynote, PowerPoint and OpenDocument presentations.
    ///
    /// #### Parameters
    ///
    /// - `path`: the file
    ///
    /// #### Returns
    ///
    /// the format, or null
    public static Presentation.Format deckFormat(String path) {
        String ext = extension(path);
        if ("key".equalsIgnoreCase(ext)) {
            return Presentation.Format.KEY;
        }
        if ("pptx".equalsIgnoreCase(ext)) {
            return Presentation.Format.PPTX;
        }
        if ("odp".equalsIgnoreCase(ext)) {
            return Presentation.Format.ODP;
        }
        return null;
    }

    /// Opens a deck from a file on this device without reading its movies and sounds: they
    /// stay in the file and stream when played or saved, so a deck of a gigabyte of clips
    /// opens in a small heap. The file's part data is the deck without those clips, which
    /// is what search, previews and thumbnails read; the editor gets the deck itself (see
    /// [PartEditors#open(OfficeFile)]). The file must stay as it is while the deck is open,
    /// which is why [SaveTarget] replaces it only by renaming a finished copy over it.
    ///
    /// #### Parameters
    ///
    /// - `path`: the file or Keynote package directory
    ///
    /// #### Returns
    ///
    /// the file, or null when the deck needs the whole-file read: a password protected one,
    /// or a path that is not a deck
    ///
    /// #### Throws
    ///
    /// - `IOException`: when the file cannot be read
    public static OfficeFile readDeck(String path) throws IOException {
        Presentation.Format format = deckFormat(path);
        if (format == null) {
            return null;
        }
        Presentation deck;
        try {
            deck = Presentation.read(path, format);
        } catch (IOException e) {
            if (format == Presentation.Format.KEY) {
                throw e;
            }
            // a protected PowerPoint or OpenDocument file: the whole-file read asks for its
            // password, and a file that cannot be read says why there
            return null;
        }
        OfficeFile f = wrap(PartKind.DECK, title(path),
                PartEditors.withoutStreamedClips(deck).toBytes(Presentation.Format.NATIVE));
        PartEditors.attachDeck(f, deck);
        return f;
    }

    /// The file with the signed approval records its DOCX or XLSX package carries, so the
    /// banner verifies them on open.
    private static OfficeFile withApprovals(OfficeFile f, byte[] data) {
        for (String r : com.codenameone.office.workflow.ApprovalPart.extract(data)) {
            f.addApproval(r);
        }
        return f;
    }

    private static OfficeFile wrap(PartKind kind, String title, byte[] data) {
        OfficeFile f = new OfficeFile(kind, title);
        f.setPartData(f.getRoot().getId(), data);
        return f;
    }

    /// The formats a kind can be exported to: label and extension.
    ///
    /// #### Parameters
    ///
    /// - `kind`: the kind
    ///
    /// #### Returns
    ///
    /// pairs of label and extension
    public static String[][] exportFormats(PartKind kind) {
        switch (kind) {
            case DOCUMENT:
                return new String[][]{{"Word document", "docx"}, {"PDF", "pdf"}, {"OpenDocument text", "odt"},
                    {"Rich text", "rtf"}, {"Markdown", "md"}, {"AsciiDoc", "adoc"}, {"LaTeX", "tex"}, {"Web page", "html"}, {"Plain text", "txt"}, {"Page images", "png"}};
            case SHEET:
                return new String[][]{{"Excel workbook", "xlsx"}, {"OpenDocument spreadsheet", "ods"},
                    {"PDF", "pdf"}, {"Comma-separated values", "csv"}};
            case DECK:
                return new String[][]{{"PowerPoint", "pptx"}, {"PDF", "pdf"}, {"OpenDocument presentation", "odp"},
                    {"Slide images", "images"}};
            default:
                return new String[][]{{"SVG image", "svg"}, {"PNG image", "png"}, {"Photoshop", "psd"}};
        }
    }

    /// The width slide images are drawn at, in pixels.
    static final int SLIDE_IMAGE_WIDTH = 1920;

    // each slide as Slide<n>.png, in a zip
    private static void slideImages(Presentation p, ByteArrayOutputStream out) throws IOException {
        ZipArchiveOutputStream zip = new ZipArchiveOutputStream(out);
        SlideRenderer r = new SlideRenderer();
        for (int i = 0; i < p.slides.size(); i++) {
            Image img = r.toImage(p, p.slides.get(i), SLIDE_IMAGE_WIDTH);
            zip.putNextEntry(new ZipEntry("Slide" + (i + 1) + ".png"));
            ImageIO.getImageIO().save(img, zip, ImageIO.FORMAT_PNG, 1);
            zip.closeEntry();
        }
        zip.finish();
    }

    // each page as Page<n>.png, in a zip, drawn at the slide images' width
    static void pageImages(Document doc, ByteArrayOutputStream out) throws IOException {
        DocumentLayout layout = new DocumentLayout(doc, new ScreenMeasurer());
        LayoutPainter painter = new LayoutPainter(layout.getMeasurer());
        ZipArchiveOutputStream zip = new ZipArchiveOutputStream(out);
        for (int i = 0; i < layout.getPageCount(); i++) {
            LayoutPage page = layout.getPage(i);
            float scale = SLIDE_IMAGE_WIDTH / page.getWidth();
            Image img = Image.createImage(SLIDE_IMAGE_WIDTH, Math.round(page.getHeight() * scale), 0xffffffff);
            Graphics g = img.getGraphics();
            g.setAntiAliased(true);
            g.setAntiAliasedText(true);
            painter.paint(g, page.getItems(), 0, 0, scale);
            zip.putNextEntry(new ZipEntry("Page" + (i + 1) + ".png"));
            ImageIO.getImageIO().save(img, zip, ImageIO.FORMAT_PNG, 1);
            zip.closeEntry();
        }
        zip.finish();
    }

    /// Writes an editor's content in another format.
    ///
    /// #### Parameters
    ///
    /// - `editor`: the editor
    /// - `ext`: the extension of the format, one of `exportFormats`
    ///
    /// #### Returns
    ///
    /// the file's content
    ///
    /// #### Throws
    ///
    /// - `IOException`: when writing fails
    public static byte[] export(PartEditor editor, String ext, String password) throws IOException {
        return export(editor, ext, password, "");
    }

    /// As `export(PartEditor, String, String)`, stamped with `watermark` ("" for none).
    ///
    /// #### Parameters
    ///
    /// - `editor`: the editor
    /// - `ext`: the extension of the format
    /// - `password`: the password, or null
    /// - `watermark`: the stamp
    ///
    /// #### Returns
    ///
    /// the file's content
    ///
    /// #### Throws
    ///
    /// - `IOException`: when writing fails
    public static byte[] export(PartEditor editor, String ext, String password, String watermark)
            throws IOException {
        byte[] plain = exportMarked(editor, ext, watermark);
        if (password == null || password.length() == 0) {
            return plain;
        }
        return protect(plain, ext, password);
    }

    /// Encrypts a written package with a password.
    ///
    /// #### Parameters
    ///
    /// - `plain`: the package as written
    ///
    /// - `ext`: its format
    ///
    /// - `password`: what opens it
    ///
    /// #### Returns
    ///
    /// the encrypted file
    ///
    /// #### Throws
    ///
    /// - `IOException`: when the format has no password protection
    public static byte[] protect(byte[] plain, String ext, String password) throws IOException {
        boolean odf = "odt".equals(ext) || "ods".equals(ext) || "odp".equals(ext);
        if (!canProtect(ext)) {
            throw new IOException("A password-protected file cannot be saved as ." + ext
                    + ": the format has no password protection, so the copy would be readable by anyone."
                    + " Choose DOCX, XLSX, PPTX, ODT, ODS or ODP, or remove the password first.");
        }
        return PackageCrypto.lock(plain, odf, password);
    }

    /// Whether a format can carry a password: Office Open XML and OpenDocument are written
    /// encrypted, every other format would be readable by anyone.
    ///
    /// #### Parameters
    ///
    /// - `ext`: the extension of the format
    ///
    /// #### Returns
    ///
    /// true for DOCX, XLSX, PPTX, ODT, ODS and ODP
    public static boolean canProtect(String ext) {
        return "docx".equals(ext) || "xlsx".equals(ext) || "pptx".equals(ext) || "docm".equals(ext)
                || "dotx".equals(ext) || "xlsm".equals(ext) || "pptm".equals(ext) || "odt".equals(ext)
                || "ods".equals(ext) || "odp".equals(ext);
    }

    /// Writes an editor's content in another format, unprotected.
    ///
    /// #### Parameters
    ///
    /// - `editor`: the editor
    /// - `ext`: the extension of the format, one of `exportFormats`
    ///
    /// #### Returns
    ///
    /// the file's content
    ///
    /// #### Throws
    ///
    /// - `IOException`: when writing fails
    public static byte[] export(PartEditor editor, String ext) throws IOException {
        return exportMarked(editor, ext, "");
    }

    /// Writes an editor's content in another format, stamped with an organization
    /// watermark (see `PrivacyModel.exportWatermark`). A text document carries it as the
    /// page watermark of the copy only; the open document is untouched. Workbooks, decks
    /// and drawings have no page watermark and are written as they are.
    ///
    /// #### Parameters
    ///
    /// - `editor`: the editor
    /// - `ext`: the extension of the format
    /// - `watermark`: the stamp, or "" for none
    ///
    /// #### Returns
    ///
    /// the file's content
    ///
    /// #### Throws
    ///
    /// - `IOException`: when writing fails
    public static byte[] exportMarked(PartEditor editor, String ext, String watermark) throws IOException {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        if ("pdf".equals(ext)) {
            PdfFonts.install();
        }
        if (editor instanceof PartEditors.DocEditor) {
            PartEditors.DocEditor d = (PartEditors.DocEditor) editor;
            d.save();
            Document doc = d.getModel().getDocument();
            if (watermark != null && watermark.length() > 0) {
                doc = doc.withWatermark(watermark);
            }
            if ("png".equals(ext)) {
                pageImages(doc, out);
                return out.toByteArray();
            }
            Document.Format f = Document.Format.forFileName("x." + ext);
            doc.write(out, f == null ? Document.Format.DOCX : f);
        } else if (editor instanceof PartEditors.SheetEditor) {
            Workbook.Format f = "ods".equals(ext) ? Workbook.Format.ODS : "csv".equals(ext) ? Workbook.Format.CSV
                    : Workbook.Format.XLSX;
            if ("pdf".equals(ext)) {
                SheetPdfExport.toPdf(((PartEditors.SheetEditor) editor).getWorkbook()).save(out);
            } else {
                ((PartEditors.SheetEditor) editor).getWorkbook().write(out, f);
            }
        } else if (editor instanceof PartEditors.DeckEditor) {
            if ("images".equals(ext)) {
                slideImages(((PartEditors.DeckEditor) editor).getModel().getPresentation(), out);
                return out.toByteArray();
            }
            Presentation.Format f = Presentation.Format.forFileName("x." + ext);
            ((PartEditors.DeckEditor) editor).getModel().getPresentation().write(out,
                    f == null ? Presentation.Format.PPTX : f);
        } else if (editor instanceof PartEditors.DrawingEditor) {
            com.codename1.art.ArtEditor a = ((PartEditors.DrawingEditor) editor).getEditor();
            if ("png".equals(ext)) {
                a.exportPng(out, 1);
            } else if ("psd".equals(ext)) {
                a.exportPsd(out);
            } else {
                a.exportSvg(out);
            }
        }
        return out.toByteArray();
    }
}
