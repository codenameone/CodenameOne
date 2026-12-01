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
package com.codenameone.office.model;

import java.util.List;

/// Where saved versions of a document are kept. `OfficeFile` is one: its versions travel
/// inside the `.cn1office` zip, so they are there again when the file is reopened.
public interface VersionStore {
    /// The client property of a document view that holds its store.
    String KEY = "office.versionStore";

    /// One saved version.
    final class Version {
        /// The name the person gave it, or "Version N".
        public final String name;
        /// When it was saved, in milliseconds since the epoch.
        public final long time;
        /// The document in its native format.
        public final byte[] data;

        /// A version.
        ///
        /// #### Parameters
        ///
        /// - `name`: its name
        ///
        /// - `time`: when it was saved
        ///
        /// - `data`: the native document
        public Version(String name, long time, byte[] data) {
            this.name = name;
            this.time = time;
            this.data = data;
        }
    }

    /// The versions, oldest first.
    ///
    /// #### Returns
    ///
    /// a copy of the list
    List<Version> getVersions();

    /// Keeps one more version.
    ///
    /// #### Parameters
    ///
    /// - `v`: the version
    void addVersion(Version v);
}
