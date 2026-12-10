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

import java.io.IOException;
import java.util.List;

/// Where Office files live: this device, an Office server, Google Drive, OneDrive.
///
/// Calls block, so the shell makes them off the EDT (`CN.invokeAndBlock`) and every
/// provider may do network I/O inside them.
public interface StorageProvider {
    /// The name shown in the sidebar.
    ///
    /// #### Returns
    ///
    /// the name
    String getName();

    /// The files, newest first.
    ///
    /// #### Returns
    ///
    /// the listing
    ///
    /// #### Throws
    ///
    /// - `IOException`: when the provider cannot be reached
    List<FileEntry> list() throws IOException;

    /// A file's bytes, in the `.cn1office` format.
    ///
    /// #### Parameters
    ///
    /// - `id`: the file
    ///
    /// #### Returns
    ///
    /// the bytes
    ///
    /// #### Throws
    ///
    /// - `IOException`: when it cannot be read
    byte[] load(String id) throws IOException;

    /// Writes a file, creating it when `id` is null.
    ///
    /// #### Parameters
    ///
    /// - `id`: the file, or null for a new one
    ///
    /// - `title`: its title
    ///
    /// - `data`: the `.cn1office` bytes
    ///
    /// #### Returns
    ///
    /// the file's id
    ///
    /// #### Throws
    ///
    /// - `IOException`: when it cannot be written
    String save(String id, String title, byte[] data) throws IOException;

    /// Deletes a file.
    ///
    /// #### Parameters
    ///
    /// - `id`: the file
    ///
    /// #### Throws
    ///
    /// - `IOException`: when it cannot be deleted
    void delete(String id) throws IOException;

    /// Writes a file in a format other than the native one, as its bytes are, under a name that
    /// carries the format's extension. A file whose name changed is renamed.
    ///
    /// #### Parameters
    ///
    /// - `id`: the file, or null for a new one
    /// - `name`: its name, with the extension
    /// - `data`: its content, already in that format
    ///
    /// #### Returns
    ///
    /// the file's id, which a rename may change
    ///
    /// #### Throws
    ///
    /// - `IOException`: when it cannot be written, or the storage keeps only native files
    String saveAs(String id, String name, byte[] data) throws IOException;

    /// The id a file opened in a format that cannot be written gets when it is saved under
    /// a new name: beside it on a device, a new file in a cloud.
    ///
    /// #### Parameters
    ///
    /// - `id`: the file it was opened from
    /// - `name`: the new name, with the extension
    ///
    /// #### Returns
    ///
    /// the id to pass to `saveAs`, null for a new file
    String renameTarget(String id, String name);

    /// Where a file is on this device, for the window's title and File > Get Info.
    ///
    /// #### Parameters
    ///
    /// - `id`: the file's id
    ///
    /// #### Returns
    ///
    /// an absolute path, or null when the file is not a file on this device (a cloud's)
    default String localPath(String id) {
        return null;
    }

    /// Saves a file written to a temporary file on this device, as [#saveAs] saves bytes.
    /// A deck whose clips stay in the file it was opened from is written this way, so it is
    /// never held in memory whole.
    ///
    /// The default reads the temporary file whole and hands it to [#saveAs]: a cloud
    /// provider uploads from memory today, so a deck larger than the heap cannot be saved
    /// to one until its upload streams from the file.
    ///
    /// #### Parameters
    ///
    /// - `id`: the file's id, or null for a new file
    /// - `name`: the file name, with its extension
    /// - `temp`: the written file, as `FileSystemStorage` names it; the caller deletes it
    ///
    /// #### Returns
    ///
    /// the file's id, which a rename may change
    ///
    /// #### Throws
    ///
    /// - `IOException`: when it cannot be read or written
    default String saveAsFile(String id, String name, String temp) throws IOException {
        java.io.InputStream in = com.codename1.io.FileSystemStorage.getInstance().openInputStream(temp);
        byte[] data;
        try {
            data = com.codename1.io.Util.readInputStream(in);
        } finally {
            in.close();
        }
        return saveAs(id, name, data);
    }
}
