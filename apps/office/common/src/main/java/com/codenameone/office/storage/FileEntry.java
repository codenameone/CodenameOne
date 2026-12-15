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

import com.codenameone.office.model.PartKind;

/// A file in a storage provider's listing.
public final class FileEntry {
    private final String id;
    private final String title;
    private final long modified;
    private PartKind kind;
    private byte[] thumbnail;
    private String format;

    /// An entry.
    ///
    /// #### Parameters
    ///
    /// - `id`: the provider's id for the file
    ///
    /// - `title`: the name shown to people
    ///
    /// - `modified`: last change, milliseconds since the epoch, or 0 when unknown
    public FileEntry(String id, String title, long modified) {
        this.id = id;
        this.title = title;
        this.modified = modified;
    }

    /// The provider's id for the file.
    ///
    /// #### Returns
    ///
    /// the id
    public String getId() {
        return id;
    }

    /// The name shown to people.
    ///
    /// #### Returns
    ///
    /// the title
    public String getTitle() {
        return title;
    }

    /// Last change, milliseconds since the epoch, or 0 when unknown.
    ///
    /// #### Returns
    ///
    /// the time
    public long getModified() {
        return modified;
    }

    /// What the file is, when the place it is listed from knows.
    ///
    /// #### Returns
    ///
    /// the root part's kind, or null
    public PartKind getKind() {
        return kind;
    }

    /// A picture of the first page, when the place it is listed from has one.
    ///
    /// #### Returns
    ///
    /// PNG bytes, or null
    public byte[] getThumbnail() {
        return thumbnail == null ? null : thumbnail.clone();
    }

    /// Adds what a listing learned about the file.
    ///
    /// #### Parameters
    ///
    /// - `kind`: the root part's kind, or null
    ///
    /// - `thumbnail`: PNG bytes, or null
    ///
    /// #### Returns
    ///
    /// this entry
    public FileEntry describe(PartKind kind, byte[] thumbnail) {
        this.kind = kind;
        this.thumbnail = thumbnail == null ? null : thumbnail.clone();
        return this;
    }

    /// The extension of the format the file is stored in, or null for a native file.
    ///
    /// #### Returns
    ///
    /// the extension
    public String getFormat() {
        return format;
    }

    /// Records the format the file is stored in.
    ///
    /// #### Parameters
    ///
    /// - `ext`: the extension, null for a native file
    ///
    /// #### Returns
    ///
    /// this entry
    public FileEntry format(String ext) {
        this.format = ext;
        return this;
    }

    private String nativeSuite;

    /// The suite whose own file this is (`"Google"` for a Google Doc, Sheet or Slides
    /// file), which the file browser marks; it opens through an export and saves back
    /// into the same native file.
    ///
    /// #### Returns
    ///
    /// the suite's name, or null for an ordinary file
    public String getNativeSuite() {
        return nativeSuite;
    }

    /// Marks the entry as another suite's own file.
    ///
    /// #### Parameters
    ///
    /// - `suite`: the suite's name
    ///
    /// #### Returns
    ///
    /// this entry
    public FileEntry nativeSuite(String suite) {
        this.nativeSuite = suite;
        return this;
    }

    private String folderName;

    /// Names the folder that holds the file, for a service whose ids are not paths (a
    /// Google Drive file's id says nothing of where it is).
    ///
    /// #### Parameters
    ///
    /// - `name`: the folder's name, or null
    ///
    /// #### Returns
    ///
    /// this entry
    public FileEntry location(String name) {
        this.folderName = name;
        return this;
    }

    /// Whether the folder was named by the service (`location`) rather than read from a path.
    ///
    /// #### Returns
    ///
    /// true when `location` named it
    public boolean isFolderNamed() {
        return folderName != null;
    }

    private long opened;

    /// When the file was last opened here, for a file whose modification time the platform
    /// does not report.
    ///
    /// #### Returns
    ///
    /// milliseconds since the epoch, or 0 when unknown
    public long getOpened() {
        return opened;
    }

    /// Records when the file was last opened here. Opening is never an edit: the card says
    /// "Opened" for this time and "Edited" only for a real modification time.
    ///
    /// #### Parameters
    ///
    /// - `time`: milliseconds since the epoch
    ///
    /// #### Returns
    ///
    /// this entry
    public FileEntry opened(long time) {
        this.opened = time;
        return this;
    }

    /// The time the file list sorts by: the modification time, else the open time.
    ///
    /// #### Returns
    ///
    /// milliseconds since the epoch
    public long getSortTime() {
        return modified > 0 ? modified : opened;
    }

    /// Where the file lives, for telling apart two files of one name: the folder that holds
    /// it, or null for a file in the app's own storage.
    ///
    /// #### Returns
    ///
    /// the folder's name, or null
    public String getLocation() {
        if (folderName != null) {
            return folderName;
        }
        if (id == null) {
            return null;
        }
        int slash = Math.max(id.lastIndexOf('/'), id.lastIndexOf('\\'));
        if (slash <= 0) {
            return null;
        }
        String dir = id.substring(0, slash);
        int prev = Math.max(dir.lastIndexOf('/'), dir.lastIndexOf('\\'));
        String name = dir.substring(prev + 1);
        return name.length() == 0 ? null : name;
    }
}
