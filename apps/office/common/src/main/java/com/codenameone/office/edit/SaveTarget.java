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

import com.codename1.impl.office.PackagePassthrough;
import com.codename1.io.FileSystemStorage;
import com.codename1.presentation.Presentation;
import com.codename1.presentation.Slide;
import com.codename1.spreadsheet.Sheet;
import com.codename1.spreadsheet.Workbook;
import com.codename1.wordprocessing.Document;
import com.codename1.wordprocessing.MarkupIssue;
import com.codename1.wordprocessing.MarkupProfile;
import com.codenameone.office.commands.Ask;
import com.codenameone.office.model.OfficeFile;
import com.codenameone.office.model.PartKind;
import com.codenameone.office.storage.LocalStorageProvider;
import com.codenameone.office.storage.StorageProvider;
import com.codenameone.office.workflow.ApprovalPart;
import java.io.IOException;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

/// Where Save writes a file that was opened from a format other than the native one: back
/// to that file, in that format, through the storage it came from. A file whose format can be
/// read but not written asks for a new name and a writable format on its first save, and
/// content the format cannot hold is named once before it is dropped.
public final class SaveTarget {
    private static final String[] DOCUMENT = {"docx", "odt", "rtf", "md", "adoc", "tex"};
    private static final String[] SHEET = {"xlsx", "ods", "csv"};
    private static final String[] DECK = {"pptx", "odp"};
    private static final String[] DRAWING = {"svg", "psd"};
    // macro-enabled files and templates save back as themselves, never offered for Save As
    private static final String[] OWN_DOCUMENT = {"docm", "dotx"};
    private static final String[] OWN_SHEET = {"xlsm"};
    private static final String[] OWN_DECK = {"pptm"};

    private final StorageProvider provider;
    private final PartKind kind;
    private String id;
    // the extension the file's name carries, and the format it is written in
    private String ext;
    private String format;
    // the format whose losses the person accepted, so they are told once
    private String accepted;
    // the file as it was opened, whose parts the writers do not know are carried into each save
    private byte[] source;
    // the file whose signed approvals each DOCX or XLSX save writes as a custom XML part
    private java.util.function.Supplier<List<String>> approvals;

    /// A file that saves back to where it was opened from.
    ///
    /// #### Parameters
    ///
    /// - `provider`: the storage the file is in
    /// - `id`: its id there (a path on the device)
    /// - `kind`: the kind of its content
    /// - `ext`: the extension of its name
    public SaveTarget(StorageProvider provider, String id, PartKind kind, String ext) {
        this.provider = provider;
        this.id = id;
        this.kind = kind;
        this.ext = ext;
        this.format = writable(kind, ext);
    }

    /// The format a kind is written in for an extension, or null when it cannot be written.
    ///
    /// #### Parameters
    ///
    /// - `kind`: the content's kind
    /// - `ext`: the extension, in any case
    ///
    /// #### Returns
    ///
    /// the canonical extension of the format, or null
    public static String writable(PartKind kind, String ext) {
        if (ext == null) {
            return null;
        }
        if (kind == PartKind.DOCUMENT && "markdown".equalsIgnoreCase(ext)) {
            return "md";
        }
        if (kind == PartKind.DOCUMENT && ("asciidoc".equalsIgnoreCase(ext) || "asc".equalsIgnoreCase(ext))) {
            return "adoc";
        }
        if (kind == PartKind.DOCUMENT && ("latex".equalsIgnoreCase(ext) || "ltx".equalsIgnoreCase(ext))) {
            return "tex";
        }
        for (String w : formats(kind)) {
            if (w.equalsIgnoreCase(ext)) {
                return w;
            }
        }
        String[] own = kind == PartKind.DOCUMENT ? OWN_DOCUMENT : kind == PartKind.SHEET ? OWN_SHEET
                : kind == PartKind.DECK ? OWN_DECK : new String[0];
        for (String w : own) {
            if (w.equalsIgnoreCase(ext)) {
                return w;
            }
        }
        return null;
    }

    /// Remembers the file as it was opened, so a save keeps what the writers cannot produce --
    /// custom XML, macros, embedded fonts, ODF macro libraries -- and names what it cannot keep.
    ///
    /// #### Parameters
    ///
    /// - `data`: the unencrypted package the file was opened from, or null
    public void setSource(byte[] data) {
        source = data == null ? null : data.clone();
    }

    /// Names the file whose signed approval records a DOCX or XLSX save writes into the
    /// package as a custom XML part, which Word and Excel keep, so the approval banner
    /// verifies when the saved file is opened again.
    ///
    /// #### Parameters
    ///
    /// - `file`: the open file, or null to write no approval part
    public void setApprovals(OfficeFile file) {
        approvals = file == null ? null : file::getApprovals;
    }

    /// The file as it was opened, as given to [#setSource(byte[])].
    ///
    /// #### Returns
    ///
    /// the bytes, or null
    public byte[] getSource() {
        return source == null ? null : source.clone();
    }

    /// The formats a kind can be saved back in, the default first.
    ///
    /// #### Parameters
    ///
    /// - `kind`: the kind
    ///
    /// #### Returns
    ///
    /// the extensions
    public static String[] formats(PartKind kind) {
        switch (kind) {
            case DOCUMENT:
                return DOCUMENT.clone();
            case SHEET:
                return SHEET.clone();
            case DECK:
                return DECK.clone();
            default:
                return DRAWING.clone();
        }
    }

    /// True when the next save first has to ask for a writable name and format.
    ///
    /// #### Returns
    ///
    /// true until a writable format is chosen
    public boolean needsName() {
        return format == null;
    }

    /// The storage id the file is written to.
    ///
    /// #### Returns
    ///
    /// the id, which a rename or a first save under a new name changes
    public String getId() {
        return id;
    }

    /// Points the target at the file's new place after it was moved, under the same name.
    ///
    /// #### Parameters
    ///
    /// - `newId`: its id there (a path on the device)
    public void relocate(String newId) {
        id = newId;
    }

    /// The format the file is written in.
    ///
    /// #### Returns
    ///
    /// the extension, or null before one is chosen
    public String getFormat() {
        return format;
    }

    /// Where the file is on this device.
    ///
    /// #### Returns
    ///
    /// an absolute path, or null when it is in a cloud
    public String getLocalPath() {
        return id == null ? null : provider.localPath(id);
    }

    /// The name of the storage the file is written to.
    ///
    /// #### Returns
    ///
    /// the name, for the save status
    public String getStorageName() {
        return provider.getName();
    }

    /// The Google product the file belongs to when it is a Google Docs, Sheets or Slides
    /// file: the title bar's badge, and the file is autosaved back into Google.
    ///
    /// #### Returns
    ///
    /// "Google Docs", "Google Sheets" or "Google Slides", or null
    public String googleKind() {
        if (!(provider instanceof com.codenameone.office.storage.GoogleDriveProvider) || id == null
                || !((com.codenameone.office.storage.GoogleDriveProvider) provider).isNative(id)) {
            return null;
        }
        return "xlsx".equalsIgnoreCase(ext) ? "Google Sheets" : "pptx".equalsIgnoreCase(ext) ? "Google Slides"
                : "Google Docs";
    }

    /// Whether edits are written back by themselves, as Google's own editors do: true for a
    /// Google file, whose online version is the only one.
    ///
    /// #### Returns
    ///
    /// true to autosave
    public boolean autosaves() {
        return googleKind() != null;
    }

    /// Whether a save cannot go back into the file and makes a copy instead: a Google file
    /// the account may only view or comment on.
    ///
    /// #### Returns
    ///
    /// true when saves go to `copyTitle`
    public boolean savesAsCopy() {
        return googleKind() != null
                && !((com.codenameone.office.storage.GoogleDriveProvider) provider).canEdit(id);
    }

    /// The name a copy of this file is saved under, when it cannot be written or both
    /// versions are kept.
    ///
    /// #### Parameters
    ///
    /// - `title`: the file's name
    ///
    /// #### Returns
    ///
    /// the copy's name
    public static String copyTitle(String title) {
        return com.codenameone.office.storage.GoogleDriveProvider.copyName(title);
    }

    // where the other change was made, as the person knows the place
    private String where() {
        String g = googleKind();
        return g != null ? g : provider.getName();
    }

    // this version as a file of its own beside the changed one: a Google file of the same
    // kind for a Google file, else the same format
    private String keepBoth(String title, byte[] data) throws IOException {
        if (provider instanceof com.codenameone.office.storage.GoogleDriveProvider && googleKind() != null) {
            return ((com.codenameone.office.storage.GoogleDriveProvider) provider).saveCopy(id,
                    copyTitle(title) + "." + ext, data);
        }
        return provider.saveAs(null, copyTitle(title) + "." + ext, data);
    }

    /// The person cancelled a question the save asked. That is a choice, not a failure: the
    /// caller leaves the file open and edited and reports nothing, where "Cannot save: Not
    /// saved" answered a Cancel with an error and a dead end.
    public static final class Cancelled extends IOException {
        private static final long serialVersionUID = 1L;

        /// Creates the cancellation.
        public Cancelled() {
            super("Not saved");
        }
    }

    /// Settles what the next save writes, asking when it must: a name and a format for a
    /// file that cannot be written as it is, and whether to drop what the format cannot hold.
    ///
    /// #### Parameters
    ///
    /// - `file`: the open file
    /// - `editor`: its editor
    /// - `title`: the title, which a new name starts from
    /// - `interactive`: false for an autosave, which never asks
    ///
    /// #### Returns
    ///
    /// true to write to this target, false to save as a native Codename One file instead
    ///
    /// #### Throws
    ///
    /// - `IOException`: when the save cannot go ahead without an answer, or was cancelled
    public boolean prepare(OfficeFile file, PartEditor editor, String title, boolean interactive) throws IOException {
        if (format == null) {
            if (!interactive) {
                throw new IOException("choose a name and format with Save");
            }
            String[] options = formats(kind);
            String name = Ask.value("Save as", "This ." + ext + " file cannot be saved in its own format. "
                    + "Choose a name, then a format to save it in.", "Name", title, "Continue");
            if (name == null) {
                throw new Cancelled();
            }
            String[] labels = new String[options.length];
            for (int i = 0; i < options.length; i++) {
                labels[i] = "." + options[i];
            }
            int pick = Ask.pick("Format", "Save " + name + " as", labels);
            if (pick < 0) {
                throw new Cancelled();
            }
            id = provider.renameTarget(id, name + "." + options[pick]);
            ext = options[pick];
            format = options[pick];
        }
        if (format.equals(accepted)) {
            return true;
        }
        List<String> lost = losses(file, editor, format);
        lost.addAll(packageLosses(editor));
        if (lost.isEmpty()) {
            accepted = format;
            return true;
        }
        if (!interactive) {
            throw new IOException("press Save to choose what to keep");
        }
        StringBuilder b = new StringBuilder("A .").append(format).append(" file cannot keep ");
        for (int i = 0; i < lost.size(); i++) {
            if (i > 0) {
                b.append(i == lost.size() - 1 ? " and " : ", ");
            }
            b.append(lost.get(i));
        }
        b.append('.');
        int pick = Ask.pick("Save as ." + format, b.toString(), new String[]{"Save", "Save as Codename One file"});
        if (pick == 0) {
            accepted = format;
            return true;
        }
        if (pick == 1) {
            return false;
        }
        throw new Cancelled();
    }

    /// Writes the editor's content to the file, in its format.
    ///
    /// #### Parameters
    ///
    /// - `editor`: the editor
    /// - `title`: the title, which names the file
    /// - `password`: the file's password, or null; an Office Open XML or OpenDocument file is
    ///   written encrypted with it, and a format with no protection refuses to save
    ///
    /// #### Throws
    ///
    /// - `IOException`: when writing fails, or the format cannot carry the password
    public void save(PartEditor editor, String title, String password) throws IOException {
        if (editor instanceof PartEditors.DeckEditor && ((PartEditors.DeckEditor) editor).streamsClips()) {
            saveStreamed(((PartEditors.DeckEditor) editor).getModel().getPresentation(), title, password);
            return;
        }
        byte[] data = withApprovals(carried(editor, writeToCarry(editor)));
        if (password != null && password.length() > 0) {
            data = Imports.protect(data, format, password);
        }
        try {
            id = provider.saveAs(id, title + "." + ext, data);
        } catch (com.codenameone.office.storage.RevisionConflictException conflict) {
            // changed in Google Docs, Office for the web or on another device since it was
            // opened. Never overwritten without asking, an autosave included: keep both (this
            // version becomes a file of its own beside theirs, which stays as they left it,
            // and editing goes on in it), or replace theirs with this one. An office file has
            // no operation log to merge from, so keeping both is the merge: the two are then
            // side by side to compare
            if (!(provider instanceof com.codenameone.office.storage.CloudProvider)) {
                throw conflict;
            }
            int pick = Ask.pick("Changed elsewhere", "\"" + title
                    + "\" was changed in " + where() + " since you opened it. Keep both saves your version as \""
                    + copyTitle(title) + "\" next to it and goes on editing that copy; theirs stays as it is. "
                    + "Replace puts your version in place of theirs.",
                    new String[]{"Keep both", "Replace with mine"});
            if (pick == 0) {
                id = keepBoth(title, data);
                saveBib(editor, data);
                return;
            }
            if (pick != 1) {
                throw new Cancelled(); //NOPMD PreserveStackTrace - cancelled, not a failure
            }
            ((com.codenameone.office.storage.CloudProvider) provider).overwriteNextSave(id);
            id = provider.saveAs(id, title + "." + ext, data);
        }
        saveBib(editor, data);
    }

    // A deck whose clips stay in the file it was opened from is written to a file, never to
    // memory: the clips stream from their file into the new one. The file a clip streams
    // from is never written to -- it is replaced, once the new file is whole, by a rename --
    // and the clips are then pointed at the new file, so playing and saving again work.
    // Nothing of the source package is carried: the source is not held (it would be the
    // whole file in memory), so what the writer cannot produce is not kept.
    private void saveStreamed(Presentation deck, String title, String password) throws IOException {
        Presentation.Format f = "odp".equalsIgnoreCase(format) ? Presentation.Format.ODP
                : "pptx".equalsIgnoreCase(format) ? Presentation.Format.PPTX : null;
        if (f == null) {
            throw new IOException("A deck that streams its clips is saved as .pptx or .odp, not ." + format);
        }
        boolean locked = password != null && password.length() > 0;
        FileSystemStorage fs = FileSystemStorage.getInstance();
        String name = title + "." + ext;
        String target = provider instanceof LocalStorageProvider
                ? provider.renameTarget(id, name) : null;
        if (locked) {
            saveLocked(deck, f, name, target, password);
            return;
        }
        if (target != null) {
            String old = provider.localPath(id);
            replaceWith(deck, f, target);
            deck.reattach(target, f);
            ((LocalStorageProvider) provider).remember(target);
            if (!target.equals(old) && fs.exists(old) && !streamsFrom(deck, old)) {
                // the title changed: the file follows it, unless a clip still plays from it
                fs.delete(old);
                ((LocalStorageProvider) provider).forget(old);
            }
            id = target;
            return;
        }
        // a cloud: written to a temporary file, then uploaded from it
        String temp = fs.getAppHomePath() + "office-save-" + System.currentTimeMillis() + "." + ext;
        try {
            write(deck, f, temp);
            id = provider.saveAsFile(id, name, temp);
        } finally {
            if (fs.exists(temp)) {
                fs.delete(temp);
            }
        }
    }

    // A password save of a deck that streams its clips. A .pptx is written into a sealed
    // spool (app-private, encrypted under a key held only in memory), encrypted from there in
    // 4096-byte segments into a temporary file beside the target, and that is renamed over
    // the target. An .odp needs no spool: OpenDocument encrypts entry by entry, so
    // Presentation.writeEncryptedOdp streams each entry -- a clip straight from the file it
    // plays from -- through deflate and AES-CBC into the temporary file (twice per clip, to
    // learn the stored size and CRC its header needs, rather than spooling it). The clips then decrypt from the protected target itself when they play:
    // no plain copy of the deck exists on storage at any moment.
    private void saveLocked(Presentation deck, Presentation.Format f, String name, String target, String password)
            throws IOException {
        FileSystemStorage fs = FileSystemStorage.getInstance();
        SealedSpool spool = f == Presentation.Format.PPTX ? SealedSpool.create() : null;
        String encrypted = null;
        try {
            if (spool != null) {
                java.io.OutputStream out = spool.openOutput();
                try {
                    deck.write(out, f);
                } finally {
                    out.close();
                }
            }
            if (target != null) {
                String old = provider.localPath(id);
                int slash = target.lastIndexOf('/');
                encrypted = target.substring(0, slash + 1) + "." + target.substring(slash + 1) + ".saving";
                if (fs.exists(encrypted)) {
                    fs.delete(encrypted);
                }
                encrypt(deck, spool, encrypted, password);
                swapIn(encrypted, target);
                ((LocalStorageProvider) provider).remember(target);
                // nothing plays between the rename and these: the clips that read the replaced
                // file move onto the same clips in the new one, decrypted on demand
                if (old != null && !old.equals(target)) {
                    deck.reattach(old, target, f, password);
                }
                deck.reattach(target, target, f, password);
                if (!target.equals(old) && old != null && fs.exists(old) && !streamsFrom(deck, old)) {
                    fs.delete(old);
                    ((LocalStorageProvider) provider).forget(old);
                }
                id = target;
            } else {
                encrypted = SealedSpool.tempDir() + "office-locked-" + System.currentTimeMillis() + "." + ext;
                encrypt(deck, spool, encrypted, password);
                id = provider.saveAsFile(id, name, encrypted);
            }
        } finally {
            if (encrypted != null && fs.exists(encrypted)) {
                fs.delete(encrypted);
            }
            if (spool != null) {
                spool.delete();
            }
        }
    }

    // the protected file: from the spool for a .pptx, streamed from the deck for an .odp
    private static void encrypt(Presentation deck, SealedSpool spool, String encrypted, String password)
            throws IOException {
        if (spool != null) {
            encrypt(spool, encrypted, password);
            return;
        }
        java.io.OutputStream out = FileSystemStorage.getInstance().openOutputStream(encrypted);
        try {
            deck.writeEncryptedOdp(out, password);
        } finally {
            out.close();
        }
    }

    // Agile encryption from the spool into a file, a segment at a time
    static void encrypt(SealedSpool spool, String encrypted, String password) throws IOException {
        FileSystemStorage fs = FileSystemStorage.getInstance();
        java.io.InputStream in = spool.openInput();
        try {
            java.io.OutputStream out = fs.openOutputStream(encrypted);
            try {
                com.codename1.impl.office.OoxmlCrypto.encrypt(in, spool.length(), out, password);
            } finally {
                out.close();
            }
        } finally {
            in.close();
        }
    }

    // writes the deck beside `target` and renames it over `target`. The old file is moved
    // aside first and removed only after the new one is in place, so at no moment is there
    // no whole copy at `target` or beside it. FileSystemStorage has no fsync; closing the
    // stream is the most it offers before the rename.
    static void replaceWith(Presentation deck, Presentation.Format f, String target) throws IOException {
        FileSystemStorage fs = FileSystemStorage.getInstance();
        int slash = target.lastIndexOf('/');
        String dir = target.substring(0, slash + 1);
        String base = target.substring(slash + 1);
        String temp = dir + "." + base + ".saving";
        if (fs.exists(temp)) {
            fs.delete(temp);
        }
        try {
            write(deck, f, temp);
        } catch (IOException e) {
            if (fs.exists(temp)) {
                fs.delete(temp);
            }
            throw e;
        }
        swapIn(temp, target);
    }

    // renames a finished `temp` (beside `target`) over `target`, moving the old file aside
    // first and removing it only once the new one is in place
    static void swapIn(String temp, String target) throws IOException {
        FileSystemStorage fs = FileSystemStorage.getInstance();
        int slash = target.lastIndexOf('/');
        String base = target.substring(slash + 1);
        String aside = target.substring(0, slash + 1) + "." + base + ".replaced";
        boolean had = fs.exists(target);
        if (had) {
            if (fs.exists(aside)) {
                fs.delete(aside);
            }
            fs.rename(target, aside.substring(slash + 1));
        }
        fs.rename(temp, target.substring(slash + 1));
        if (!fs.exists(target)) {
            if (had) {
                fs.rename(aside, base);
            }
            throw new IOException("Could not replace " + target);
        }
        if (had) {
            fs.delete(aside);
        }
    }

    private static void write(Presentation deck, Presentation.Format f, String path) throws IOException {
        java.io.OutputStream out = FileSystemStorage.getInstance().openOutputStream(path);
        try {
            deck.write(out, f);
        } finally {
            out.close();
        }
    }

    private static boolean streamsFrom(Presentation deck, String path) {
        // the slides' clips and the recorded narration: a Keynote deck whose narration plays
        // from the .key must keep that file after its first save as .pptx
        return deck.streamsFrom(path);
    }

    /// Writes the BibTeX database of a LaTeX document beside it when a source changed; an
    /// unchanged database is never touched. Only a device file has a beside: a cloud id
    /// names no folder, so a changed database there is refused by name rather than lost.
    void saveBib(PartEditor editor, byte[] tex) throws IOException {
        if (!(editor instanceof PartEditors.DocEditor) || !"tex".equals(format)) {
            return;
        }
        PartEditors.DocEditor ed = (PartEditors.DocEditor) editor;
        String bib = ed.changedBib();
        if (bib == null) {
            return;
        }
        if (!(provider instanceof LocalStorageProvider) || id == null) {
            throw new IOException("The document was saved, but its bibliography could not be: "
                    + provider.getName() + " has no folder to write the .bib file beside it");
        }
        String path = Imports.bibPath(id, new String(tex, "UTF-8"));
        java.io.OutputStream out = FileSystemStorage.getInstance().openOutputStream(path);
        try {
            out.write(bib.getBytes("UTF-8"));
        } finally {
            out.close();
        }
        ed.setBib(bib);
    }

    /// The package with the approval records written in; a part carried from the source is
    /// replaced, so a revoked or stale record never survives the save.
    byte[] withApprovals(byte[] data) throws IOException {
        if (approvals == null || !("docx".equalsIgnoreCase(format) || "xlsx".equalsIgnoreCase(format))) {
            return data;
        }
        return ApprovalPart.embed(data, approvals.get());
    }

    /// The file as written in the target format, ready for [#carried]: a deck saved over its own
    /// PowerPoint source marks its unedited elements for the carry, which removes the marks.
    /// Every other save, and every other path that writes a deck, writes no marks.
    private byte[] writeToCarry(PartEditor editor) throws IOException {
        if (source != null && format.equalsIgnoreCase(ext) && "pptx".equalsIgnoreCase(format)
                && editor instanceof PartEditors.DeckEditor) {
            java.io.ByteArrayOutputStream out = new java.io.ByteArrayOutputStream();
            ((PartEditors.DeckEditor) editor).getModel().getPresentation().writeForCarry(out);
            return out.toByteArray();
        }
        // a workbook saved over its own Excel source marks moved cells and sheets the same way
        if (source != null && format.equalsIgnoreCase(ext) && "xlsx".equalsIgnoreCase(format)
                && editor instanceof PartEditors.SheetEditor) {
            java.io.ByteArrayOutputStream out = new java.io.ByteArrayOutputStream();
            ((PartEditors.SheetEditor) editor).getWorkbook().writeForCarry(out);
            return out.toByteArray();
        }
        return write(editor, format);
    }

    /// The written package with the parts of the opened file it does not know about carried in.
    private byte[] carried(PartEditor editor, byte[] written) throws IOException {
        if (source == null || !format.equalsIgnoreCase(ext)) {
            return written;
        }
        // the sheets saved as they were read, which keep the pivot tables standing on them
        Set<String> unedited = new HashSet<String>();
        if (editor instanceof PartEditors.SheetEditor) {
            Workbook book = ((PartEditors.SheetEditor) editor).getWorkbook();
            for (int i = 0; i < book.getSheetCount(); i++) {
                if (book.getSheet(i).isUneditedSinceRead()) {
                    unedited.add(book.getSheet(i).getName());
                }
            }
        }
        // the source part each slide was read from, so kept frames follow a reordered slide
        List<String> slideSources = null;
        // and the slides saved as they were read, whose pages an OpenDocument save keeps whole
        Set<Integer> uneditedSlides = new HashSet<Integer>();
        if (editor instanceof PartEditors.DeckEditor) {
            slideSources = new ArrayList<String>();
            Presentation deck = ((PartEditors.DeckEditor) editor).getModel().getPresentation();
            for (Slide s : deck.slides) {
                if (s.isUneditedSinceRead(deck)) {
                    uneditedSlides.add(Integer.valueOf(slideSources.size()));
                }
                slideSources.add(s.getSource());
            }
        }
        return PackagePassthrough.carry(source, written, unedited, slideSources, uneditedSlides);
    }

    /// What a save over the opened file would lose that the model never held: parts and
    /// markup of the source the writer cannot produce and passthrough cannot keep.
    List<String> packageLosses(PartEditor editor) {
        List<String> out = new ArrayList<String>();
        if (source == null || !format.equalsIgnoreCase(ext)) {
            return out;
        }
        try {
            out.addAll(PackagePassthrough.losses(source, carried(editor, writeToCarry(editor))));
        } catch (IOException e) {
            // the save itself reports a package that cannot be written
            return out;
        }
        return out;
    }

    /// The content in a writable format.
    ///
    /// #### Parameters
    ///
    /// - `editor`: the editor
    /// - `format`: a format of `formats`
    ///
    /// #### Returns
    ///
    /// the bytes
    ///
    /// #### Throws
    ///
    /// - `IOException`: when writing fails
    public static byte[] write(PartEditor editor, String format) throws IOException {
        if (editor instanceof PartEditors.DocEditor && ((PartEditors.DocEditor) editor).getMarkup() != null
                && PartEditors.markupFormat(format) == ((PartEditors.DocEditor) editor).getMarkup()) {
            // the markup editor keeps untouched lines as they were
            return editor.save();
        }
        return Imports.export(editor, format);
    }

    /// What a format cannot hold of a file, each as a short phrase.
    ///
    /// #### Parameters
    ///
    /// - `file`: the file
    /// - `editor`: its editor
    /// - `format`: the format
    ///
    /// #### Returns
    ///
    /// the phrases, empty when nothing is lost
    public static List<String> losses(OfficeFile file, PartEditor editor, String format) {
        List<String> out = new ArrayList<String>();
        int embedded = file.getParts().size() - 1;
        if (embedded > 0) {
            out.add(embedded == 1 ? "the embedded object" : embedded + " embedded objects");
        }
        if (!file.getVersions().isEmpty()) {
            out.add("saved versions");
        }
        if (!file.getMacros().isEmpty()) {
            out.add("scripts");
        }
        String log = file.getCollabLog();
        if (log != null && log.length() > 0) {
            out.add("live editing history");
        }
        if (editor instanceof PartEditors.SheetEditor) {
            sheetLosses(((PartEditors.SheetEditor) editor).getWorkbook(), format, out);
        } else if (editor instanceof PartEditors.DocEditor) {
            docLosses((PartEditors.DocEditor) editor, format, out);
        }
        // Decks: PptxWriter and OdpWriter both write every slide feature the model holds
        // (transitions, animations, notes, media, tables, charts) and a recorded narration,
        // so nothing is named here.
        return out;
    }

    /// What each document writer drops of the document in hand. DOCX and ODT write every
    /// feature the model holds; RTF has no headers, footers or bibliography sources, and
    /// Markdown and AsciiDoc lose what the markup wizard lists.
    static void docLosses(PartEditors.DocEditor editor, String format, List<String> out) {
        Document doc = editor.getModel().getDocument();
        if ("rtf".equals(format)) {
            if (used(doc.header) || used(doc.footer) || used(doc.firstHeader) || used(doc.firstFooter)
                    || used(doc.evenHeader) || used(doc.evenFooter)) {
                out.add("headers and footers");
            }
            if (used(doc.sources)) {
                out.add("bibliography sources");
            }
            return;
        }
        Document.Format markup = PartEditors.markupFormat(format);
        if (markup == null || markup == editor.getMarkup()) {
            // the markup editor writes its own text back, untouched
            return;
        }
        Set<String> seen = new LinkedHashSet<String>();
        for (MarkupIssue i : MarkupProfile.forFormat(markup).check(doc)) {
            seen.add(i.getFeature().label());
        }
        out.addAll(seen);
    }

    private static boolean used(List<?> blocks) {
        return blocks != null && !blocks.isEmpty();
    }

    /// What each workbook writer drops of the workbook in hand: ODS has no charts, and CSV
    /// keeps the first sheet's values alone.
    static void sheetLosses(Workbook book, String format, List<String> out) {
        if ("ods".equals(format)) {
            for (int i = 0; i < book.getSheetCount(); i++) {
                if (!book.getSheet(i).getCharts().isEmpty()) {
                    out.add("charts");
                    return;
                }
            }
            return;
        }
        if (!"csv".equals(format)) {
            return;
        }
        if (book.getSheetCount() > 1) {
            out.add("sheets after the first");
        }
        Sheet s = book.getSheet(0);
        boolean formulas = false;
        boolean styled = false;
        for (int r = 0; r < s.getUsedRowCount() && !(formulas && styled); r++) {
            for (int c = 0; c < s.getUsedColumnCount(); c++) {
                formulas |= s.getCellFormula(r, c) != null;
                String f = s.getCellFormat(r, c);
                com.codename1.spreadsheet.CellStyle st = s.getCellStyle(r, c);
                styled |= st != null && !st.equals(com.codename1.spreadsheet.CellStyle.DEFAULT) || f != null && !"General".equals(f);
            }
        }
        if (formulas) {
            out.add("formulas (their values are kept)");
        }
        if (styled) {
            out.add("cell formatting");
        }
        if (s.getMergedRegionCount() > 0) {
            out.add("merged cells");
        }
        if (s.getAnnotatedCells().length > 0) {
            out.add("comments and links");
        }
        if (!s.getCharts().isEmpty()) {
            out.add("charts");
        }
        if (!s.getPictures().isEmpty()) {
            out.add("pictures");
        }
        if (!s.getDataValidations().isEmpty()) {
            out.add("data validation");
        }
        if (!s.getConditionalFormats().isEmpty()) {
            out.add("conditional formatting");
        }
        if (s.isProtected()) {
            out.add("sheet protection");
        }
    }
}
