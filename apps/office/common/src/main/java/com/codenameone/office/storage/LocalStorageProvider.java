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
import com.codename1.io.Util;
import com.codenameone.office.model.OfficeFile;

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
        return id.startsWith(dir) ? id : dir + id;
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
                FileEntry entry = new FileEntry(name, title, fs.getLastModified(path(name)));
                if (file != null) {
                    entry.describe(file.getRoot().getKind(), file.getThumbnail());
                }
                out.add(entry);
            }
        }
        Collections.sort(out, NEWEST_FIRST);
        return out;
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
        return name;
    }

    @Override
    public void delete(String id) {
        fs().delete(path(id));
    }

    /// Orders entries by modification time, newest first.
    static final class NewestFirst implements Comparator<FileEntry> {
        @Override
        public int compare(FileEntry a, FileEntry b) {
            return Long.compare(b.getModified(), a.getModified());
        }
    }
}
