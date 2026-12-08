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

/// One folder of small files in a user's cloud drive, used as a relay: the
/// encrypted shared editing in `com.codenameone.office.sync.drive` writes each batch
/// of operations as a new file here and reads the others' files back. Google Drive
/// ([GoogleDriveProvider#folder(String)]) and OneDrive
/// ([OneDriveProvider#folder(String)]) implement it over their REST APIs; tests
/// implement it in memory.
///
/// Files are addressed by name. Operation batches are written once under a name only
/// their sender uses, so two clients never write the same file and the services'
/// last-writer-wins never loses an edit; `put` replaces a file only for the few names
/// a single client owns (its presence, its public key).
public interface BlobFolder {
    /// The files in the folder.
    ///
    /// #### Returns
    ///
    /// every file, in no particular order
    ///
    /// #### Throws
    ///
    /// - `IOException`: on a network or service error
    List<Blob> list() throws IOException;

    /// Reads a file.
    ///
    /// #### Parameters
    ///
    /// - `blob`: a file from `list()`
    ///
    /// #### Returns
    ///
    /// its bytes
    ///
    /// #### Throws
    ///
    /// - `IOException`: on a network or service error
    byte[] read(Blob blob) throws IOException;

    /// Creates or replaces the file with a name.
    ///
    /// #### Parameters
    ///
    /// - `name`: the file name
    /// - `data`: its bytes
    ///
    /// #### Throws
    ///
    /// - `IOException`: on a network or service error
    void put(String name, byte[] data) throws IOException;

    /// Deletes a file; one already gone is not an error.
    ///
    /// #### Parameters
    ///
    /// - `blob`: a file from `list()`
    ///
    /// #### Throws
    ///
    /// - `IOException`: on a network or service error
    void delete(Blob blob) throws IOException;

    /// A file in a folder.
    final class Blob {
        private final String id;
        private final String name;

        /// A file.
        ///
        /// #### Parameters
        ///
        /// - `id`: the service's id for it
        /// - `name`: its name
        public Blob(String id, String name) {
            this.id = id;
            this.name = name;
        }

        /// The service's id.
        ///
        /// #### Returns
        ///
        /// the id
        public String getId() {
            return id;
        }

        /// The name.
        ///
        /// #### Returns
        ///
        /// the name
        public String getName() {
            return name;
        }
    }
}
