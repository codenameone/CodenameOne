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
package com.codenameone.office.ui;

import com.codename1.ui.Button;
import com.codename1.ui.CN;
import com.codename1.ui.Container;
import com.codename1.ui.Dialog;
import com.codename1.ui.FontImage;
import com.codename1.ui.layouts.BorderLayout;
import com.codename1.ui.layouts.BoxLayout;
import com.codename1.ui.layouts.FlowLayout;
import com.codenameone.office.storage.SyncedFolderProvider;

/// What opening a Google Docs, Sheets or Slides shortcut (`.gdoc`, `.gsheet`, `.gslides`)
/// from Drive for desktop's folder shows. Such a file holds only the address of a document
/// that lives in Google's own format, online; this app edits office files and never reaches
/// Google's servers, so the sheet says where the document is, opens it in the person's own
/// browser, and says how to have a file that opens here: one saved as Word, Excel or
/// PowerPoint in the same folder, which Google Docs co-edits too.
public final class GoogleFormatSheet {
    /// Opens an address outside the app. The default browser; a test replaces it.
    public interface Browser {
        /// Opens the address.
        ///
        /// #### Parameters
        ///
        /// - `url`: the address
        void open(String url);
    }

    private static Browser browser;

    private GoogleFormatSheet() {
    }

    /// Replaces how the address is opened, so a test can see it without a browser.
    ///
    /// #### Parameters
    ///
    /// - `b`: the opener, null for the system's default browser
    public static void setBrowser(Browser b) {
        browser = b;
    }

    /// The sheet's explanation.
    ///
    /// #### Parameters
    ///
    /// - `ext`: the shortcut's extension
    ///
    /// #### Returns
    ///
    /// the text
    static String explanation(String ext) {
        String app = "Google " + SyncedFolderProvider.GoogleNativeFile.appName(ext);
        return "This file is in " + app + " format. It lives online in " + app
                + ", and the file in your Drive folder only points to it, so it opens in your browser.";
    }

    /// The hint under the explanation: how to have the same document open here.
    ///
    /// #### Parameters
    ///
    /// - `ext`: the shortcut's extension
    ///
    /// #### Returns
    ///
    /// the text
    static String hint(String ext) {
        String office = "gsheet".equalsIgnoreCase(ext) ? "Excel"
                : "gslides".equalsIgnoreCase(ext) ? "PowerPoint" : "Word";
        return "To edit it here, use File > Download > " + office + " in Google "
                + SyncedFolderProvider.GoogleNativeFile.appName(ext)
                + " and save it into your Drive folder. Word, Excel and PowerPoint files in the folder open here, "
                + "and Google Docs can still open and co-edit them.";
    }

    /// Shows the sheet for a shortcut.
    ///
    /// #### Parameters
    ///
    /// - `title`: the file's name, without its extension
    /// - `g`: the shortcut as it was read
    public static void show(String title, final SyncedFolderProvider.GoogleNativeFile g) {
        final Dialog d = new Dialog(title == null ? "Google file" : title, new BorderLayout());
        d.setName("GoogleFormatSheet");
        Container body = new Container(BoxLayout.y());
        body.add(new WrappingBanner(explanation(g.getExtension()), "DialogBody",
                FontImage.createMaterial(FontImage.MATERIAL_CLOUD, "DialogBody", 3.5f), "Container"));
        WrappingBanner tip = new WrappingBanner(hint(g.getExtension()), "StatusText",
                FontImage.createMaterial(FontImage.MATERIAL_INFO_OUTLINE, "StatusText", 3.5f), "Container");
        tip.setName("GoogleFormatHint");
        body.add(tip);
        d.add(BorderLayout.CENTER, body);
        Button open = new Button("Open in browser");
        open.setName("GoogleFormatOpen");
        Button close = new Button("Close");
        close.setName("GoogleFormatClose");
        open.addActionListener(e -> {
            d.dispose();
            Browser b = browser;
            if (b != null) {
                b.open(g.getUrl());
            } else {
                // the system's own browser, where the person is signed in to Google; never a
                // browser inside this app
                CN.execute(g.getUrl());
            }
        });
        close.addActionListener(e -> d.dispose());
        Container buttons = FlowLayout.encloseRight(close, open);
        d.add(BorderLayout.SOUTH, buttons);
        d.setDisposeWhenPointerOutOfBounds(true);
        d.showPacked(BorderLayout.CENTER, false);
    }
}
