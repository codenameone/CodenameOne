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
package com.codenameone.office.server;

import com.codename1.ui.Button;
import com.codename1.ui.Container;
import com.codename1.ui.FontImage;
import com.codename1.ui.Form;
import com.codename1.ui.Label;
import com.codename1.ui.layouts.BoxLayout;

/// The signed-in account: who you are on which server, your storage, and signing out.
/// A page with Back rather than a dialog, so Storage and the pages it leads to open
/// from it and come back to it.
public final class AccountPage {
    private AccountPage() {
    }

    /// The account page.
    ///
    /// #### Parameters
    ///
    /// - `accountName`: who is signed in
    /// - `server`: the server's name, or null when it has none yet
    /// - `openFiles`: shows the server's files, or null when they are already on show
    /// - `storage`: shows the storage page
    /// - `signOut`: signs out, after asking
    ///
    /// #### Returns
    ///
    /// the page, not yet shown
    public static Form build(String accountName, String server, final Runnable openFiles, final Runnable storage,
            final Runnable signOut) {
        Container column = new Container(BoxLayout.y());
        Form f = StoragePage.page(accountName == null ? "Account" : accountName, column, false);
        Container card = StoragePage.card(column);
        Label head = StoragePage.title(accountName == null ? "Account" : accountName, FontImage.MATERIAL_PERSON,
                "account.title");
        card.add(head);
        String text = "Signed in to " + (server == null ? "your server" : server) + ". Your files there sync to "
                + "every device you sign in on, and people you share with see you as you edit.";
        card.add(StoragePage.text(text, "account.text"));
        if (openFiles != null) {
            Button files = StoragePage.primary("Open your server files", "account.files");
            files.addActionListener(e -> openFiles.run());
            card.add(files);
        }
        Button space = StoragePage.secondary("Storage", "account.storage");
        space.setMaterialIcon(FontImage.MATERIAL_CLOUD);
        space.addActionListener(e -> storage.run());
        card.add(space);
        Button out = StoragePage.secondary("Sign out", "account.signOut");
        out.setMaterialIcon(FontImage.MATERIAL_LOGOUT);
        out.addActionListener(e -> signOut.run());
        card.add(out);
        StoragePage.announce(head, "Account. " + text);
        return f;
    }
}
