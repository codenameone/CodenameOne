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
import com.codename1.ui.CheckBox;
import com.codename1.ui.Command;
import com.codename1.ui.Container;
import com.codename1.ui.Dialog;
import com.codename1.ui.Label;
import com.codename1.ui.TextField;
import com.codename1.ui.layouts.BoxLayout;
import com.codenameone.office.api.ShareDto;

import java.io.IOException;

/// The share dialog of a document on an Office server: who it is shared with, each
/// member's safety number when it is end-to-end encrypted, and the owner's per-document
/// "Allow server processing" switch.
///
/// A member whose keys changed since this device pinned them gets no document key until
/// the user compares the new safety number with them and confirms; until then the row
/// carries the warning and the confirmation button, and sharing with them stops at the
/// same question.
public final class ShareDialog {
    /// The document as it is now, for re-uploading it in its new form.
    public interface Content {
        /// The document's bytes.
        ///
        /// #### Returns
        ///
        /// the file
        byte[] get() throws IOException;
    }

    private final ServerStorageProvider storage;
    private final String id;
    private final String title;
    private final Content content;
    private final Container rows = BoxLayout.encloseY();

    private ShareDialog(ServerStorageProvider storage, String id, String title, Content content) {
        this.storage = storage;
        this.id = id;
        this.title = title;
        this.content = content;
    }

    /// Shows the dialog for document `id`.
    ///
    /// #### Parameters
    ///
    /// - `storage`: the server the document is on
    /// - `id`: the document
    /// - `title`: its title
    /// - `content`: the document as it is now
    public static void show(ServerStorageProvider storage, String id, String title, Content content) {
        new ShareDialog(storage, id, title, content).open();
    }

    private void open() {
        final CheckBox processing = new CheckBox("Allow server processing");
        processing.setSelected(!storage.isEndToEnd(id));
        processing.addActionListener(e -> toggleProcessing(processing));
        final TextField who = new TextField("", "E-mail");
        Button add = new Button("Share");
        add.addActionListener(e -> {
            share(who.getText());
            who.setText("");
        });
        Container body = BoxLayout.encloseY(processing, rows, who, add);
        // the server answers 403 to a public link the policy or the label forbids,
        // so the option is not offered at all then
        if (OrgPolicy.publicLinkOffered(OrgPolicy.labelOf(id))) {
            Button anyone = new Button(ANYONE_WITH_LINK);
            anyone.addActionListener(e -> shareWithAnyone());
            body.add(anyone);
        }
        refresh();
        Dialog.show("Share " + title, body, new Command("Done"));
    }

    private void toggleProcessing(CheckBox box) {
        boolean allow = box.isSelected();
        if (allow && !Dialog.show("Allow server processing",
                "The server will store this document unencrypted and be able to read it, so its "
                + "search, assistant and conversions work. Continue?", "Allow", "Cancel")) {
            box.setSelected(false);
            return;
        }
        try {
            storage.setServerProcessing(id, title, allow, content.get());
        } catch (IOException ex) {
            box.setSelected(!allow);
            Dialog.show("Cannot change", ex.getMessage(), "OK", null);
        }
        refresh();
    }

    /// The label of the option that makes a document readable by anyone who
    /// has its link.
    static final String ANYONE_WITH_LINK = "Anyone with the link";

    /// The share target the server reads as "anyone with the link".
    static final String ANYONE = "anyone";

    private void shareWithAnyone() {
        try {
            storage.shareWith(id, ANYONE, "reader");
        } catch (IOException ex) {
            Dialog.show("Cannot share", ex.getMessage(), "OK", null);
        }
        refresh();
    }

    private void share(String user) {
        if (user == null || user.length() == 0) {
            return;
        }
        try {
            report(user, storage.shareWith(id, user, "editor"));
        } catch (IOException ex) {
            Dialog.show("Cannot share", ex.getMessage(), "OK", null);
        }
        refresh();
    }

    private void report(String user, int result) throws IOException {
        if (result == ServerStorageProvider.NO_KEYS) {
            Dialog.show("Shared", user + " has not signed in to this server yet. Share again once they "
                    + "have, so their device gets the key.", "OK", null);
        } else if (result == ServerStorageProvider.KEY_CHANGED) {
            confirmKeys(user);
        }
    }

    private void confirmKeys(String user) throws IOException {
        String number = storage.safetyNumber(id, user);
        if (Dialog.show("Keys changed", user + "'s keys changed since you last shared with them. That "
                + "happens with a new device, and also when someone impersonates them. Compare this "
                + "safety number with " + user + " in person or on a call before continuing:\n\n" + number,
                "They match", "Cancel")) {
            report(user, storage.acceptKeys(id, user));
        }
    }

    private void refresh() {
        rows.removeAll();
        try {
            for (final ShareDto s : storage.members(id)) {
                if (s != null && s.username() != null) {
                    rows.add(row(s));
                }
            }
        } catch (IOException ex) {
            rows.add(new Label(ex.getMessage()));
        }
        rows.revalidateLater();
    }

    private Container row(ShareDto s) throws IOException {
        final String user = s.username();
        Container row = BoxLayout.encloseY(new Label(user + " (" + s.role() + ")"));
        String number = storage.safetyNumber(id, user);
        if (number != null) {
            row.add(new Label("Safety number: " + number));
        }
        if (storage.isKeyChanged(id, user)) {
            row.add(new Label("Keys changed: verify before they get access"));
            Button verify = new Button("Verify");
            verify.addActionListener(e -> {
                try {
                    confirmKeys(user);
                } catch (IOException ex) {
                    Dialog.show("Cannot share", ex.getMessage(), "OK", null);
                }
                refresh();
            });
            row.add(verify);
        }
        if (!"owner".equals(s.role())) {
            Button remove = new Button("Remove");
            remove.addActionListener(e -> {
                try {
                    storage.unshareWith(id, user);
                } catch (IOException ex) {
                    Dialog.show("Cannot remove", ex.getMessage(), "OK", null);
                }
                refresh();
            });
            row.add(remove);
        }
        return row;
    }
}
