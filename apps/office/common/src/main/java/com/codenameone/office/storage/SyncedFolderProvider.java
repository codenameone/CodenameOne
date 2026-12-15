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
package com.codenameone.office.storage;

import com.codename1.io.FileSystemStorage;
import com.codename1.io.JSONParser;
import com.codename1.io.Util;
import com.codenameone.office.model.PartKind;

import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.List;
import java.util.Map;

/// The files of a folder a cloud service's desktop app keeps in sync (see [SyncedFolders]).
/// It is a folder on this device, so opening reads the file and saving writes it, and the
/// service's app uploads the change. Ids are full paths.
///
/// Listing reads names, sizes and times only: on Google Drive, OneDrive and iCloud a file
/// can be a placeholder that downloads when read, so reading each one for its title would
/// download the whole drive.
public final class SyncedFolderProvider implements StorageProvider {
    /// How deep into subfolders the list looks.
    static final int MAX_DEPTH = 3;
    /// How many files the list shows at most.
    static final int MAX_FILES = 400;

    private static final String[] FORMATS = {"cn1office", "docx", "doc", "odt", "rtf", "txt", "md", "pdf",
        "xlsx", "xls", "xlsm", "ods", "csv", "tsv", "pptx", "ppt", "ppsx", "odp", "key", "pages", "numbers",
        "gdoc", "gsheet", "gslides", "gdraw"};

    private final SyncedFolders.Folder folder;

    /// A provider over a synced folder.
    ///
    /// #### Parameters
    ///
    /// - `folder`: the folder
    public SyncedFolderProvider(SyncedFolders.Folder folder) {
        this.folder = folder;
    }

    /// The folder this lists.
    ///
    /// #### Returns
    ///
    /// the folder
    public SyncedFolders.Folder getFolder() {
        return folder;
    }

    @Override
    public String getName() {
        return folder.getLabel();
    }

    @Override
    public List<FileEntry> list() throws IOException {
        List<FileEntry> out = new ArrayList<FileEntry>();
        scan(folder.getPath(), 0, out);
        Collections.sort(out, new NewestThenName());
        return out;
    }

    // newest first; the Mac and iOS ports report no modification times, so by name there
    static final class NewestThenName implements Comparator<FileEntry> {
        @Override
        public int compare(FileEntry a, FileEntry b) {
            int t = Long.compare(b.getSortTime(), a.getSortTime());
            return t != 0 ? t : a.getTitle().compareTo(b.getTitle());
        }
    }

    /// A fingerprint of the listing -- every file's path and size, plus its time where the
    /// port reports one -- for noticing a change another app made.
    ///
    /// #### Returns
    ///
    /// the fingerprint
    public String signature() {
        StringBuilder sb = new StringBuilder();
        FileSystemStorage fs = FileSystemStorage.getInstance();
        try {
            for (FileEntry e : list()) {
                sb.append(e.getId()).append('|').append(fs.getLength(e.getId())).append('|')
                        .append(e.getModified()).append('\n');
            }
        } catch (IOException ex) {
            sb.append("!").append(ex.getMessage());
        }
        return sb.toString();
    }

    private void scan(String dir, int depth, List<FileEntry> out) {
        FileSystemStorage fs = FileSystemStorage.getInstance();
        String[] names = SyncedFolders.deviceProbe().list(dir);
        for (String n : names) {
            if (out.size() >= MAX_FILES) {
                return;
            }
            if (n.length() == 0 || n.charAt(0) == '.' || n.charAt(0) == '~') {
                continue;
            }
            String p = dir + n;
            int dot = n.lastIndexOf('.');
            String ext = dot > 0 ? n.substring(dot + 1) : "";
            if (isFormat(ext)) {
                long modified = Math.max(0, fs.getLastModified(p));
                FileEntry e = new FileEntry(p, n.substring(0, dot), modified).format(ext);
                e.describe(kindOf(ext), null);
                if (isGoogleNative(ext)) {
                    e.nativeSuite("Google");
                }
                out.add(e);
            } else if (depth < MAX_DEPTH && dot < 0 && fs.isDirectory(p)) {
                scan(p + "/", depth + 1, out);
            }
        }
    }

    private static boolean isFormat(String ext) {
        for (String f : FORMATS) {
            if (f.equalsIgnoreCase(ext)) {
                return true;
            }
        }
        return false;
    }

    /// Whether a file is a Google Docs, Sheets or Slides shortcut: a small file holding only
    /// where the document lives online.
    ///
    /// #### Parameters
    ///
    /// - `ext`: the extension, without the dot
    ///
    /// #### Returns
    ///
    /// true for `gdoc`, `gsheet`, `gslides` and `gdraw`
    public static boolean isGoogleNative(String ext) {
        return "gdoc".equalsIgnoreCase(ext) || "gsheet".equalsIgnoreCase(ext)
                || "gslides".equalsIgnoreCase(ext) || "gdraw".equalsIgnoreCase(ext);
    }

    static PartKind kindOf(String ext) {
        if ("gsheet".equalsIgnoreCase(ext)) {
            return PartKind.SHEET;
        }
        if ("gslides".equalsIgnoreCase(ext)) {
            return PartKind.DECK;
        }
        if ("gdraw".equalsIgnoreCase(ext)) {
            return PartKind.DRAWING;
        }
        return LocalStorageProvider.kindOf(ext);
    }

    @Override
    public String localPath(String id) {
        return id;
    }

    @Override
    public byte[] load(String id) throws IOException {
        int dot = id.lastIndexOf('.');
        String ext = dot > 0 ? id.substring(dot + 1) : "";
        if (isGoogleNative(ext)) {
            throw new GoogleNativeFile(id, readShortcut(id), ext);
        }
        try (InputStream in = FileSystemStorage.getInstance().openInputStream(id)) {
            return Util.readInputStream(in);
        }
    }

    /// Reads a Google Docs, Sheets or Slides shortcut file.
    ///
    /// #### Parameters
    ///
    /// - `path`: the shortcut's path
    ///
    /// #### Returns
    ///
    /// where the document lives; Google Drive when the file does not say
    public static GoogleNativeFile shortcut(String path) {
        int dot = path.lastIndexOf('.');
        return new GoogleNativeFile(path, readShortcut(path), dot > 0 ? path.substring(dot + 1) : "gdoc");
    }

    private static Map<String, Object> readShortcut(String id) {
        try (InputStream in = FileSystemStorage.getInstance().openInputStream(id)) {
            return new JSONParser().parseJSON(new InputStreamReader(in, "UTF-8"));
        } catch (IOException e) {
            // the shortcut is not downloaded or not JSON: the explanation still opens
            return null;
        }
    }

    @Override
    public String save(String id, String title, byte[] data) throws IOException {
        String target = id;
        if (target == null) {
            FileSystemStorage fs = FileSystemStorage.getInstance();
            String base = folder.getPath() + safe(title);
            target = base + LocalStorageProvider.EXT;
            for (int n = 2; fs.exists(target); n++) {
                target = base + " " + n + LocalStorageProvider.EXT;
            }
        }
        write(target, data);
        return target;
    }

    // a title as a file name: no separators or characters the services refuse
    static String safe(String title) {
        String t = title == null || title.trim().length() == 0 ? "Untitled" : title.trim();
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < t.length(); i++) {
            char c = t.charAt(i);
            sb.append("/\\:*?\"<>|".indexOf(c) >= 0 || c < ' ' ? '-' : c);
        }
        return sb.toString();
    }

    private static void write(String path, byte[] data) throws IOException {
        try (OutputStream out = FileSystemStorage.getInstance().openOutputStream(path)) {
            out.write(data);
        }
    }

    @Override
    public void delete(String id) throws IOException {
        com.codenameone.office.search.LocalSearch.get().remove(id);
        // the service's app moves it to the drive's own trash
        FileSystemStorage.getInstance().delete(id);
    }

    @Override
    public String saveAs(String id, String name, byte[] data) throws IOException {
        String target = id == null ? folder.getPath() + name : renameTarget(id, name);
        write(target, data);
        FileSystemStorage fs = FileSystemStorage.getInstance();
        if (id != null && !target.equals(id) && fs.exists(id)) {
            fs.delete(id);
        }
        return target;
    }

    @Override
    public String renameTarget(String id, String name) {
        if (id == null) {
            return null;
        }
        int slash = Math.max(id.lastIndexOf('/'), id.lastIndexOf('\\'));
        return id.substring(0, slash + 1) + name;
    }

    /// Opening a Google Docs, Sheets or Slides shortcut: the document is online only, so
    /// the file on disk holds where it is, not its contents.
    public static final class GoogleNativeFile extends IOException {
        private static final long serialVersionUID = 1L;
        private final String path;
        private final String url;
        private final String docId;
        private final String ext;

        GoogleNativeFile(String path, Map<String, Object> json, String ext) {
            super("This is a Google " + appName(ext) + " file. It lives online, in Google " + appName(ext)
                    + "; the file in your Drive folder only points to it.");
            this.path = path;
            this.ext = ext;
            Object u = json == null ? null : json.get("url");
            Object d = json == null ? null : json.get("doc_id");
            String id = d instanceof String ? (String) d : null;
            String link = u instanceof String ? (String) u : null;
            if (id == null && link != null) {
                id = idOf(link);
            }
            this.docId = id;
            this.url = link != null ? link : id == null ? "https://drive.google.com/" : urlOf(ext, id);
        }

        /// The Google app the file belongs to.
        ///
        /// #### Parameters
        ///
        /// - `ext`: the shortcut's extension
        ///
        /// #### Returns
        ///
        /// Docs, Sheets, Slides or Drawings
        public static String appName(String ext) {
            if ("gsheet".equalsIgnoreCase(ext)) {
                return "Sheets";
            }
            if ("gslides".equalsIgnoreCase(ext)) {
                return "Slides";
            }
            if ("gdraw".equalsIgnoreCase(ext)) {
                return "Drawings";
            }
            return "Docs";
        }

        /// The document's address for a shortcut that names only its id.
        ///
        /// #### Parameters
        ///
        /// - `ext`: the shortcut's extension
        /// - `id`: the document id
        ///
        /// #### Returns
        ///
        /// the address that opens it in a browser
        public static String urlOf(String ext, String id) {
            String kind = "gsheet".equalsIgnoreCase(ext) ? "spreadsheets"
                    : "gslides".equalsIgnoreCase(ext) ? "presentation"
                    : "gdraw".equalsIgnoreCase(ext) ? "drawings" : "document";
            return "https://docs.google.com/" + kind + "/d/" + id + "/edit";
        }

        // ".../d/<id>/edit" or "...?id=<id>" -> the id
        static String idOf(String url) {
            int d = url.indexOf("/d/");
            if (d >= 0) {
                int end = url.indexOf('/', d + 3);
                return url.substring(d + 3, end < 0 ? url.length() : end);
            }
            int q = url.indexOf("id=");
            if (q >= 0) {
                int end = url.indexOf('&', q);
                return url.substring(q + 3, end < 0 ? url.length() : end);
            }
            return null;
        }

        /// The shortcut file.
        ///
        /// #### Returns
        ///
        /// its path
        public String getPath() {
            return path;
        }

        /// The address that opens the document in a browser.
        ///
        /// #### Returns
        ///
        /// the URL
        public String getUrl() {
            return url;
        }

        /// The document's Drive id, for converting it through the Drive API.
        ///
        /// #### Returns
        ///
        /// the id, or null when the shortcut did not say
        public String getDocId() {
            return docId;
        }

        /// The shortcut's extension.
        ///
        /// #### Returns
        ///
        /// `gdoc`, `gsheet`, `gslides` or `gdraw`
        public String getExtension() {
            return ext;
        }
    }
}
