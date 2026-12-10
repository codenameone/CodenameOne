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
package com.codename1.cloud.firebase;

/// A pointer to another document, stored by Firestore as a `referenceValue`.
///
/// The name is the full resource name, for example
/// `projects/my-app/databases/(default)/documents/cities/SF`.
public final class DocumentReference {
    private final String name;

    /// Creates a reference.
    ///
    /// #### Parameters
    ///
    /// - `name`: the full resource name of the document
    public DocumentReference(String name) {
        this.name = name;
    }

    /// #### Returns
    ///
    /// the full resource name of the document
    public String getName() {
        return name;
    }

    /// #### Returns
    ///
    /// the document path relative to the database, such as `cities/SF`
    public String getPath() {
        int i = name.indexOf("/documents/");
        return i < 0 ? name : name.substring(i + 11);
    }

    @Override
    public boolean equals(Object o) {
        return o instanceof DocumentReference && name.equals(((DocumentReference) o).name);
    }

    @Override
    public int hashCode() {
        return name.hashCode();
    }

    @Override
    public String toString() {
        return name;
    }
}
