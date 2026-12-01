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

import com.codenameone.office.commands.Ask;
import com.codenameone.office.model.OfficeFile;
import com.codenameone.office.model.PartKind;
import com.codenameone.office.storage.StorageProvider;
import java.io.IOException;
import java.util.ArrayList;
import java.util.List;

/// Where Save writes a file that was opened from a format other than the native one: back
/// to that file, in that format, through the storage it came from. A file whose format can be
/// read but not written asks for a new name and a writable format on its first save, and
/// content the format cannot hold is named once before it is dropped.
public final class SaveTarget {
    private static final String[] DOCUMENT = {"docx", "odt", "rtf", "md", "adoc"};
    private static final String[] SHEET = {"xlsx", "ods", "csv"};
    private static final String[] DECK = {"pptx", "odp"};
    private static final String[] DRAWING = {"svg", "psd"};

    private final StorageProvider provider;
    private final PartKind kind;
    private String id;
    // the extension the file's name carries, and the format it is written in
    private String ext;
    private String format;
    // the format whose losses the person accepted, so they are told once
    private String accepted;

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
        for (String w : formats(kind)) {
            if (w.equalsIgnoreCase(ext)) {
                return w;
            }
        }
        return null;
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

    /// The format the file is written in.
    ///
    /// #### Returns
    ///
    /// the extension, or null before one is chosen
    public String getFormat() {
        return format;
    }

    /// The name of the storage the file is written to.
    ///
    /// #### Returns
    ///
    /// the name, for the save status
    public String getStorageName() {
        return provider.getName();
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
            String name = Ask.value("Save as", "This ." + ext + " file cannot be saved in its own format. New name",
                    title);
            if (name == null) {
                throw new IOException("Not saved");
            }
            String[] labels = new String[options.length];
            for (int i = 0; i < options.length; i++) {
                labels[i] = "." + options[i];
            }
            int pick = Ask.pick("Format", "Save " + name + " as", labels);
            if (pick < 0) {
                throw new IOException("Not saved");
            }
            id = provider.renameTarget(id, name + "." + options[pick]);
            ext = options[pick];
            format = options[pick];
        }
        if (format.equals(accepted)) {
            return true;
        }
        List<String> lost = losses(file, editor, format);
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
        throw new IOException("Not saved");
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
        byte[] data = password == null || password.length() == 0 ? write(editor, format)
                : Imports.export(editor, format, password);
        id = provider.saveAs(id, title + "." + ext, data);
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
        if ("csv".equals(format) && editor instanceof PartEditors.SheetEditor
                && ((PartEditors.SheetEditor) editor).getWorkbook().getSheetCount() > 1) {
            out.add("sheets after the first");
        }
        return out;
    }
}
