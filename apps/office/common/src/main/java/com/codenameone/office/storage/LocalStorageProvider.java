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
import com.codename1.io.Preferences;
import com.codename1.io.Util;
import com.codenameone.office.model.OfficeFile;
import com.codenameone.office.model.PartKind;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.List;

/// Files on this device, in a folder of the app's home directory. Works offline and on
/// every target, the browser included, where the file system is the port's own.
public final class LocalStorageProvider implements StorageProvider {
    static final String EXT = ".cn1office";
    private static final String RECENT = "recent-files.txt";
    private static final int MAX_RECENT = 50;
    // when each remembered file was opened, read from and written to the recent list
    private final java.util.Map<String, Long> openedAt = new java.util.HashMap<String, Long>();
    private static final Comparator<FileEntry> NEWEST_FIRST = new NewestFirst();
    private final String dir;

    /// The default folder, `Office` under the app home.
    public LocalStorageProvider() {
        this(FileSystemStorage.getInstance().getAppHomePath() + "Office/");
    }

    /// A provider over a folder.
    ///
    /// #### Parameters
    ///
    /// - `dir`: an absolute folder path ending in the separator
    public LocalStorageProvider(String dir) {
        this.dir = dir;
    }

    @Override
    public String getName() {
        return "On this device";
    }

    private FileSystemStorage fs() {
        FileSystemStorage fs = FileSystemStorage.getInstance();
        if (!fs.exists(dir)) {
            fs.mkdir(dir);
        }
        return fs;
    }

    private String path(String id) {
        return id.startsWith(dir) || isExternal(id) ? id : dir + id;
    }

    // a file opened from elsewhere on the device is known by its own path; files of this
    // storage are bare names inside its folder
    private boolean isExternal(String id) {
        return !id.startsWith(dir) && (id.indexOf('/') >= 0 || id.indexOf('\\') >= 0);
    }

    private static int lastSlash(String path) {
        return Math.max(path.lastIndexOf('/'), path.lastIndexOf('\\'));
    }

    /// Remembers a file opened from elsewhere on the device, so the file list shows it by its
    /// path and it reopens from that file.
    ///
    /// #### Parameters
    ///
    /// - `path`: the file's path
    public void remember(String path) {
        List<String> paths = recent();
        paths.remove(path);
        paths.add(0, path);
        openedAt.put(path, Long.valueOf(System.currentTimeMillis()));
        // a sandboxed Mac reopens a file outside the app's own folder after a restart only
        // through a grant made now, while the Open panel's (or the Finder's) choice stands
        if (!path.startsWith(fs().getAppHomePath())) {
            com.codename1.io.FileAccessGrants.retain(path);
        }
        while (paths.size() > MAX_RECENT) {
            com.codename1.io.FileAccessGrants.release(paths.remove(paths.size() - 1));
        }
        writeRecent(paths);
    }

    /// Drops a file from the recent list, after it was moved or deleted.
    ///
    /// #### Parameters
    ///
    /// - `path`: the file
    public void forget(String path) {
        List<String> paths = recent();
        if (paths.remove(path)) {
            writeRecent(paths);
        }
        com.codename1.io.FileAccessGrants.release(path);
        String look = lookFile(path);
        if (fs().exists(look)) {
            fs().delete(look);
        }
    }

    /// Keeps how a file opened from elsewhere looks on its card: its kind and a picture of
    /// it. A file in its own format carries neither (only a native file has a thumbnail
    /// inside), so without this every such card showed the same blank document.
    ///
    /// #### Parameters
    ///
    /// - `path`: the file's path
    ///
    /// - `kind`: the kind it opened as
    ///
    /// - `png`: the thumbnail, or null or empty for none
    public void rememberLook(String path, PartKind kind, byte[] png) {
        if (path == null || kind == null || !isExternal(path)) {
            return;
        }
        try (OutputStream out = fs().openOutputStream(lookFile(path))) {
            out.write((path + "\n" + kind.getId() + "\n").getBytes("UTF-8"));
            if (png != null) {
                out.write(png);
            }
        } catch (IOException e) {
            com.codename1.io.Log.e(e);
        }
    }

    // the card of a remembered file: what rememberLook kept, else the kind its extension
    // names and no picture
    private void describe(FileEntry entry, String path, String ext) {
        String look = lookFile(path);
        FileSystemStorage fs = fs();
        if (fs.exists(look)) {
            try (InputStream in = fs.openInputStream(look)) {
                byte[] data = Util.readInputStream(in);
                int a = indexOf(data, 0);
                int b = a < 0 ? -1 : indexOf(data, a + 1);
                // the path is kept too, so two paths that hash alike never share a card
                if (b > 0 && path.equals(new String(data, 0, a, "UTF-8"))) {
                    PartKind kind = PartKind.forId(new String(data, a + 1, b - a - 1, "UTF-8"));
                    byte[] png = null;
                    if (data.length > b + 1) {
                        png = new byte[data.length - b - 1];
                        System.arraycopy(data, b + 1, png, 0, png.length);
                    }
                    if (kind != null) {
                        entry.describe(kind, png);
                        return;
                    }
                }
            } catch (IOException e) {
                com.codename1.io.Log.e(e);
            }
        }
        entry.describe(kindOf(ext), null);
    }

    private static int indexOf(byte[] data, int from) {
        for (int i = from; i < data.length; i++) {
            if (data[i] == '\n') {
                return i;
            }
        }
        return -1;
    }

    /// The kind a file in a format opens as, from its extension.
    ///
    /// #### Parameters
    ///
    /// - `ext`: the extension, without the dot
    ///
    /// #### Returns
    ///
    /// the kind; a document for anything not known to be another
    static PartKind kindOf(String ext) {
        String[] decks = {"pptx", "ppt", "pps", "ppsx", "odp", "key", "cn1slides"};
        String[] sheets = {"xlsx", "xls", "xlsm", "ods", "csv", "tsv", "numbers"};
        String[] drawings = {"svg", "psd", "sketch", "fig", "png", "jpg", "jpeg", "gif", "webp", "cn1art"};
        if (in(ext, decks)) {
            return PartKind.DECK;
        }
        if (in(ext, sheets)) {
            return PartKind.SHEET;
        }
        if (in(ext, drawings)) {
            return PartKind.DRAWING;
        }
        return PartKind.DOCUMENT;
    }

    private static boolean in(String ext, String[] all) {
        for (String e : all) {
            if (e.equalsIgnoreCase(ext)) {
                return true;
            }
        }
        return false;
    }

    // one file per remembered path, named by a hash of it
    private String lookFile(String path) {
        return dir + "look-" + Integer.toHexString(path.hashCode()) + ".bin";
    }

    /// The files opened lately, newest first, for File > Open Recent.
    ///
    /// #### Returns
    ///
    /// their paths
    public List<String> recentPaths() {
        return recent();
    }

    private List<String> recent() {
        List<String> out = new ArrayList<String>();
        String index = dir + RECENT;
        FileSystemStorage fs = fs();
        if (!fs.exists(index)) {
            return out;
        }
        String text;
        try (InputStream in = fs.openInputStream(index)) {
            text = new String(Util.readInputStream(in), "UTF-8");
        } catch (IOException e) {
            return out;
        }
        int start = 0;
        while (start < text.length()) {
            int nl = text.indexOf('\n', start);
            int end = nl < 0 ? text.length() : nl;
            if (end > start) {
                // "path TAB time it was opened"; a line written before the time was kept
                // has the path alone
                String line = text.substring(start, end);
                int tab = line.indexOf('\t');
                String path = tab < 0 ? line : line.substring(0, tab);
                if (tab >= 0) {
                    try {
                        openedAt.put(path, Long.valueOf(Long.parseLong(line.substring(tab + 1))));
                    } catch (NumberFormatException badTime) {
                        openedAt.remove(path);
                    }
                }
                out.add(path);
            }
            start = end + 1;
        }
        return out;
    }

    // when a remembered file was last changed: its modification time where the platform
    // reports one, else when it was opened here. The iOS and Mac ports answer 0 for every
    // file (their modification-date call is compiled out unless the app declares Apple's
    // file timestamp API reason), and 0 is January 1, 1970
    static long recentTime(long modified, Long opened, long now) {
        if (modified > 0) {
            return modified;
        }
        return opened == null ? now : opened.longValue();
    }

    /// When a file opened from elsewhere on the device was opened here, as the recent
    /// list keeps it.
    ///
    /// #### Parameters
    ///
    /// - `path`: the file's path
    ///
    /// #### Returns
    ///
    /// milliseconds since the epoch, or 0 when it is not on the list
    public long openedAt(String path) {
        recent();
        Long t = openedAt.get(path);
        return t == null ? 0 : t.longValue();
    }

    private void writeRecent(List<String> paths) {
        StringBuilder b = new StringBuilder();
        for (String p : paths) {
            b.append(p);
            Long t = openedAt.get(p);
            if (t != null) {
                b.append('\t').append(t.longValue());
            }
            b.append('\n');
        }
        try (OutputStream out = fs().openOutputStream(dir + RECENT)) {
            out.write(b.toString().getBytes("UTF-8"));
        } catch (IOException e) {
            // the list of recent files is a convenience; the file itself was written
            com.codename1.io.Log.e(e);
        }
    }

    @Override
    public List<FileEntry> list() throws IOException {
        FileSystemStorage fs = fs();
        List<FileEntry> out = new ArrayList<FileEntry>();
        String[] names = fs.listFiles(dir);
        if (names != null) {
            for (String n : names) {
                String name = n.startsWith(dir) ? n.substring(dir.length()) : n;
                if (!name.endsWith(EXT)) {
                    continue;
                }
                String title;
                OfficeFile file = null;
                try {
                    file = OfficeFile.read(load(name));
                    title = file.getTitle();
                } catch (IOException e) {
                    title = name.substring(0, name.length() - EXT.length());
                }
                FileEntry entry = new FileEntry(name, title, modifiedTime(fs, path(name)));
                if (file != null) {
                    entry.describe(file.getRoot().getKind(), file.getThumbnail());
                }
                out.add(entry);
            }
        }
        for (String p : recent()) {
            if (fs.exists(p)) {
                String name = p.substring(lastSlash(p) + 1);
                int dot = name.lastIndexOf('.');
                // the card says "Edited" only for a real modification time; a platform that
                // reports none leaves the open time, which reads as "Opened"
                long modified = modifiedTime(fs, p);
                Long at = openedAt.get(p);
                FileEntry entry = new FileEntry(p, dot > 0 ? name.substring(0, dot) : name, Math.max(0, modified))
                        .opened(modified > 0 ? 0 : recentTime(modified, at, System.currentTimeMillis()));
                String ext = dot > 0 ? name.substring(dot + 1) : "";
                describe(entry, p, ext);
                out.add(entry.format(ext));
            }
        }
        Collections.sort(out, NEWEST_FIRST);
        return out;
    }

    @Override
    public String localPath(String id) {
        return id == null ? null : path(id);
    }

    @Override
    public byte[] load(String id) throws IOException {
        try (InputStream in = fs().openInputStream(path(id))) {
            return Util.readInputStream(in);
        }
    }

    @Override
    public String save(String id, String title, byte[] data) throws IOException {
        FileSystemStorage fs = fs();
        String name = id;
        if (name == null) {
            int n = 1;
            do {
                name = "file" + System.currentTimeMillis() + "-" + n++ + EXT;
            } while (fs.exists(path(name)));
        }
        try (OutputStream out = fs.openOutputStream(path(name))) {
            out.write(data);
        }
        saved(path(name));
        return name;
    }

    // iOS reads no modification time without a privacy-manifest reason and answers 0 for every
    // file, so a card said "Edited Jan 1, 1970": the provider keeps the time it last wrote each
    // of its files itself
    private static final String SAVED = "office.local.savedAt.";

    private static void saved(String path) {
        Preferences.set(SAVED + path, System.currentTimeMillis());
    }

    private static long modifiedTime(FileSystemStorage fs, String path) {
        return modifiedTime(fs.getLastModified(path), Preferences.get(SAVED + path, 0L));
    }

    /// When a file was last changed: what the platform says, or the time this provider last
    /// wrote it when the platform says nothing.
    static long modifiedTime(long platform, long saved) {
        return platform > 0 ? platform : Math.max(0, saved);
    }

    @Override
    public void delete(String id) {
        // a deleted file's passages must not keep turning up in search
        com.codenameone.office.search.LocalSearch.get().remove(id);
        if (isExternal(id)) {
            // the person's own file stays where it is; it only leaves the list
            forget(id);
            return;
        }
        fs().delete(path(id));
        Preferences.delete(SAVED + path(id));
    }

    @Override
    public String saveAs(String id, String name, byte[] data) throws IOException {
        String target = id == null ? dir + name : renameTarget(id, name);
        FileSystemStorage fs = fs();
        try (OutputStream out = fs.openOutputStream(target)) {
            out.write(data);
        }
        saved(target);
        if (id != null && !target.equals(path(id)) && fs.exists(path(id))) {
            // the title changed: the file follows it
            fs.delete(path(id));
            Preferences.delete(SAVED + path(id));
            forget(path(id));
        }
        remember(target);
        return target;
    }

    @Override
    public String renameTarget(String id, String name) {
        if (id == null) {
            return null;
        }
        String p = path(id);
        return p.substring(0, lastSlash(p) + 1) + name;
    }

    /// Orders entries by modification time, newest first.
    static final class NewestFirst implements Comparator<FileEntry> {
        @Override
        public int compare(FileEntry a, FileEntry b) {
            return Long.compare(b.getSortTime(), a.getSortTime());
        }
    }
}
