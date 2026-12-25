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

import com.codenameone.office.commands.Trouble;
import com.codename1.components.SpanLabel;
import com.codename1.l10n.L10NManager;
import com.codename1.ui.Button;
import com.codename1.ui.ComboBox;
import com.codename1.ui.Display;
import com.codename1.ui.CheckBox;
import com.codename1.ui.Command;
import com.codename1.ui.Container;
import com.codename1.ui.Dialog;
import com.codename1.ui.Label;
import com.codename1.ui.TextField;
import com.codename1.ui.layouts.BorderLayout;
import com.codename1.ui.layouts.BoxLayout;
import com.codenameone.office.api.LinkDto;
import com.codenameone.office.api.ShareDto;

import java.io.IOException;
import java.util.Date;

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
    private final Container linkRows = BoxLayout.encloseY();
    // the dialog while it shows: a person or a link added changes its height, and a dialog
    // keeps the size it opened with -- the new row was squeezed to nothing and its Remove
    // button lay over the Share button, so the next Share click removed that person
    private Dialog dialog;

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
        who.setName("share.email");
        Button add = new Button("Share");
        add.setName("share.add");
        add.addActionListener(e -> {
            share(who.getText());
            who.setText("");
        });
        Container body = BoxLayout.encloseY(processing, rows, who, add);
        // the server answers 403 to a public link the policy or the label forbids,
        // so the option is not offered at all then
        if (OrgPolicy.publicLinkOffered(OrgPolicy.labelOf(id))) {
            final ComboBox<String> expiry = new ComboBox<String>(EXPIRY_NAMES);
            final CheckBox editing = new CheckBox("Let link holders edit");
            Button create = new Button(CREATE_LINK);
            create.addActionListener(e -> createLink(editing.isSelected() ? "editor" : "reader",
                    EXPIRY_SECONDS[Math.max(0, expiry.getSelectedIndex())]));
            body.add(new Label(ANYONE_WITH_LINK));
            body.add(expiry);
            body.add(editing);
            body.add(create);
            body.add(linkRows);
        }
        body.setScrollableY(true);
        dialog = new Dialog("Share " + title, new BorderLayout());
        dialog.add(BorderLayout.CENTER, body);
        dialog.addCommand(new Command("Done"));
        refresh();
        dialog.showDialog();
        dialog = null;
    }

    // the rows changed under a showing dialog: it takes the size they need now
    private void relayout(Container changed) {
        if (dialog != null && dialog.isVisible()) {
            dialog.growOrShrink();
        } else {
            changed.revalidateLater();
        }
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
            Trouble.show("Cannot change", ex);
        }
        refresh();
    }

    /// The heading of the public link section.
    static final String ANYONE_WITH_LINK = "Anyone with the link";

    /// The button that makes a new public link.
    static final String CREATE_LINK = "Create link";

    /// How long a new link works, as offered, and the same in seconds (0 is never).
    static final String[] EXPIRY_NAMES = {"Never expires", "Expires in 1 day", "Expires in 7 days",
        "Expires in 30 days"};
    static final long[] EXPIRY_SECONDS = {0L, 86400L, 7L * 86400L, 30L * 86400L};

    private void createLink(String role, long seconds) {
        String url;
        try {
            url = storage.createLink(id, role, seconds);
        } catch (IOException ex) {
            Trouble.show("Cannot create link", ex);
            return;
        }
        refresh();
        // the server keeps only a hash of the token: this is the one time it can be shown
        TextField shown = new TextField(url);
        shown.setEditable(false);
        Button copy = new Button("Copy");
        final String copied = url;
        copy.addActionListener(e -> Display.getInstance().copyToClipboard(copied));
        Dialog.show("Link created", BoxLayout.encloseY(new SpanLabel("Anyone with this link can "
                + ("editor".equals(role) ? "edit" : "read") + " the document. Copy it now: it is not shown again."),
                shown, copy), new Command("Done"));
    }

    private void revokeLink(String link) {
        try {
            storage.revokeLink(id, link);
        } catch (IOException ex) {
            Trouble.show("Cannot revoke link", ex);
        }
        refresh();
    }

    private void refreshLinks() {
        linkRows.removeAll();
        try {
            for (final LinkDto l : storage.links(id)) {
                Button revoke = new Button("Revoke");
                revoke.addActionListener(e -> revokeLink(l.id()));
                String until = l.expiresAt() <= 0 ? "never expires"
                        : "until " + L10NManager.getInstance().formatDateShortStyle(new Date(l.expiresAt()));
                linkRows.add(BoxLayout.encloseY(new Label("Link (" + l.role() + ", " + until + ")"), revoke));
            }
        } catch (IOException ex) {
            linkRows.add(new SpanLabel(Trouble.explain(ex)));
        }
        relayout(linkRows);
    }

    private void share(String user) {
        if (user == null || user.length() == 0) {
            return;
        }
        try {
            // the strict level: nobody is given the key on keys the server merely claims
            // are theirs
            if (com.codename1.io.Preferences.get(ServerStorageProvider.VERIFY_FIRST_PREF, false)) {
                report(user, storage.shareVerified(id, user, "editor", (who, number) -> Dialog.show(
                        "Verify " + who, "You have not compared safety numbers with " + who + " yet. Compare "
                        + "this one with them in person or on a call; it is the same on their device when "
                        + "nobody is in between:\n\n" + number, "They match", "Cancel")));
                refresh();
                return;
            }
            report(user, storage.shareWith(id, user, "editor"));
        } catch (IOException ex) {
            Trouble.show("Cannot share", ex);
        }
        refresh();
    }

    private void report(String user, int result) throws IOException {
        if (result == ServerStorageProvider.NO_KEYS) {
            Dialog.show("Shared", user + " has not signed in to this server yet. Share again once they "
                    + "have, so their device gets the key.", "OK", null);
        } else if (result == ServerStorageProvider.CHANGED_WHILE_COMPARING) {
            Dialog.show("Not shared", user + "'s keys changed while you compared the safety number, so "
                    + "nothing was sent. Share again to compare the new number.", "OK", null);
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
        if (OrgPolicy.publicLinkOffered(OrgPolicy.labelOf(id))) {
            refreshLinks();
        }
        rows.removeAll();
        try {
            for (final ShareDto s : storage.members(id)) {
                if (s != null && s.username() != null) {
                    rows.add(row(s));
                }
            }
        } catch (IOException ex) {
            rows.add(new SpanLabel(Trouble.explain(ex)));
        }
        relayout(rows);
    }

    private Container row(ShareDto s) throws IOException {
        final String user = s.username();
        Container row = BoxLayout.encloseY(new Label(user + " (" + s.role() + ")"));
        String number = storage.safetyNumber(id, user);
        if (number != null) {
            row.add(new Label("Safety number: " + number));
        }
        if (storage.isKeyChanged(id, user)) {
            row.add(new SpanLabel("Keys changed: verify before they get access"));
            Button verify = new Button("Verify");
            verify.addActionListener(e -> {
                try {
                    confirmKeys(user);
                } catch (IOException ex) {
                    Trouble.show("Cannot share", ex);
                }
                refresh();
            });
            row.add(verify);
        }
        if (!"owner".equals(s.role())) {
            Button remove = new Button("Remove");
            remove.setName("share.remove." + user);
            remove.addActionListener(e -> {
                if (!Dialog.show("Remove " + user, user + " will no longer be able to open this document.",
                        "Remove", "Cancel")) {
                    return;
                }
                try {
                    storage.unshareWith(id, user);
                } catch (IOException ex) {
                    Trouble.show("Cannot remove", ex);
                }
                refresh();
            });
            row.add(remove);
        }
        return row;
    }
}
