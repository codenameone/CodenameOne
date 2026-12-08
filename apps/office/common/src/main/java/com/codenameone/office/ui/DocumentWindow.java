/*
 * Copyright (c) 2026, Codename One and/or its affiliates. All rights reserved.
 * DO NOT ALTER OR REMOVE COPYRIGHT NOTICES OR THIS FILE HEADER.
 *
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
package com.codenameone.office.ui;

import com.codename1.ui.Form;

/// Tells the window which file an editor shows and whether it has unsaved changes,
/// through `Form.setDocumentFile(String)` and `Form.setDocumentModified(boolean)`. On a
/// Mac the title then carries the file's icon, a Command-click on it lists the folders
/// the file is in, and the close button shows the unsaved dot; elsewhere nothing shows.
public final class DocumentWindow {
    private DocumentWindow() {
    }

    /// A file was opened.
    ///
    /// #### Parameters
    ///
    /// - `form`: the editor's form
    /// - `path`: its path on the device, or null for a file that has none (unsaved,
    ///   or kept in a cloud)
    public static void opened(Form form, String path) {
        form.setDocumentFile(path);
        form.setDocumentModified(false);
    }

    /// The file was saved, possibly under a new path (a first save, a Save As).
    ///
    /// #### Parameters
    ///
    /// - `form`: the editor's form
    /// - `path`: its path on the device, or null
    public static void saved(Form form, String path) {
        form.setDocumentFile(path);
        form.setDocumentModified(false);
    }

    /// The file was renamed.
    ///
    /// #### Parameters
    ///
    /// - `form`: the editor's form
    /// - `path`: its path on the device after the rename, or null
    public static void renamed(Form form, String path) {
        form.setDocumentFile(path);
    }

    /// The content changed and is not saved yet.
    ///
    /// #### Parameters
    ///
    /// - `form`: the editor's form
    public static void edited(Form form) {
        form.setDocumentModified(true);
    }

    /// The editor closed: the window shows no file.
    ///
    /// #### Parameters
    ///
    /// - `form`: the editor's form
    public static void closed(Form form) {
        form.setDocumentFile(null);
        form.setDocumentModified(false);
    }
}
