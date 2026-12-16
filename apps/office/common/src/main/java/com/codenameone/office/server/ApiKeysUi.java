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

import com.codename1.components.SpanLabel;
import com.codename1.components.ToastBar;
import com.codename1.io.rest.Response;
import com.codename1.ui.Button;
import com.codename1.ui.CheckBox;
import com.codename1.ui.Command;
import com.codename1.ui.Container;
import com.codename1.ui.Dialog;
import com.codename1.ui.Display;
import com.codename1.ui.FontImage;
import com.codename1.ui.Label;
import com.codename1.ui.TextField;
import com.codename1.ui.layouts.BorderLayout;
import com.codename1.ui.layouts.BoxLayout;
import com.codenameone.office.api.ApiKeyDto;
import com.codenameone.office.api.ApiKeysApi;
import com.codenameone.office.commands.Ask;

import java.util.List;

/// Account settings for API keys: the keys this account owns, creating one with
/// scopes and an optional document, and revoking one.
///
/// The server returns a new key's secret exactly once, so the dialog that shows it
/// offers to copy it and says it will not be shown again; the list shows only the
/// last four characters.
public final class ApiKeysUi {
    /// The scopes a key can be given, in the order the dialog lists them. `admin`
    /// is offered only to administrators by the server; asking without the role is
    /// refused there, not here.
    static final String[] SCOPES = {"documents:read", "documents:write", "workflows", "admin"};

    private ApiKeysUi() {
    }

    /// Joins the chosen scopes the way the server reads them: space separated.
    ///
    /// #### Parameters
    ///
    /// - `chosen`: one flag per entry of [#SCOPES]
    ///
    /// #### Returns
    ///
    /// the scope list, empty when nothing was chosen
    public static String scopes(boolean[] chosen) {
        StringBuilder out = new StringBuilder();
        for (int i = 0; i < SCOPES.length && i < chosen.length; i++) {
            if (chosen[i]) {
                if (out.length() > 0) {
                    out.append(' ');
                }
                out.append(SCOPES[i]);
            }
        }
        return out.toString();
    }

    /// The line a key is listed with.
    ///
    /// #### Parameters
    ///
    /// - `k`: the key
    ///
    /// #### Returns
    ///
    /// its name, scopes, document restriction and state, never the secret
    public static String describe(ApiKeyDto k) {
        String name = k.name() == null || k.name().length() == 0 ? "Unnamed key" : k.name();
        StringBuilder out = new StringBuilder(name).append(" (...").append(k.lastFour()).append(") - ")
                .append(k.scopes());
        if (k.documentId() != null && k.documentId().length() > 0) {
            out.append(", one document");
        }
        if (k.revoked()) {
            out.append(", revoked");
        }
        return out.toString();
    }

    private static ApiKeysApi api() {
        ApiKeysApi api = OfficeServer.isSignedIn() ? OfficeServer.apiKeys() : null;
        if (api == null) {
            Ask.tell("API keys", "Sign in to a server to manage API keys.");
        }
        return api;
    }

    private static boolean failed(Response<?> r, String title) {
        if (r.getResponseCode() / 100 == 2) {
            return false;
        }
        Ask.tell(title, "The server refused (" + r.getResponseCode() + ").");
        return true;
    }

    /// Opens the API keys screen.
    public static void show() {
        final ApiKeysApi api = api();
        if (api == null) {
            return;
        }
        api.list(r -> {
            if (failed(r, "API keys")) {
                return;
            }
            final Dialog d = new Dialog("API keys", BoxLayout.y());
            List<ApiKeyDto> keys = r.getResponseData();
            Container list = new Container(BoxLayout.y());
            list.setScrollableY(true);
            if (keys.isEmpty()) {
                list.add(new Label("No API keys yet."));
            }
            for (final ApiKeyDto k : keys) {
                Container row = new Container(new BorderLayout());
                row.add(BorderLayout.CENTER, new Label(describe(k)));
                if (!k.revoked()) {
                    Button revoke = new Button("Revoke", FontImage.MATERIAL_DELETE, "Label");
                    revoke.addActionListener(e -> {
                        if (Dialog.show("Revoke key", "Programs using " + describe(k)
                                + " stop working at once.", "Revoke", "Cancel")) {
                            api.revoke(k.id(), rr -> {
                                if (!failed(rr, "Revoke key")) {
                                    d.dispose();
                                    show();
                                }
                            });
                        }
                    });
                    row.add(BorderLayout.EAST, revoke);
                }
                list.add(row);
            }
            d.add(list);
            d.add(new Button(new Command("New key") {
                @Override
                public void actionPerformed(com.codename1.ui.events.ActionEvent ev) {
                    d.dispose();
                    ApiKeysUi.create(api, null);
                }
            }));
            d.add(new Button(new Command("Close") {
                @Override
                public void actionPerformed(com.codename1.ui.events.ActionEvent ev) {
                    d.dispose();
                }
            }));
            d.show();
        });
    }

    /// Asks for a name, scopes and an optional document, creates the key and shows
    /// its secret once.
    ///
    /// #### Parameters
    ///
    /// - `api`: the client
    /// - `documentId`: a document to suggest restricting the key to, or null
    public static void create(final ApiKeysApi api, String documentId) {
        TextField name = new TextField("", "Name, e.g. CI export");
        CheckBox[] boxes = new CheckBox[SCOPES.length];
        Container form = BoxLayout.encloseY(name);
        for (int i = 0; i < SCOPES.length; i++) {
            boxes[i] = new CheckBox(SCOPES[i]);
            form.add(boxes[i]);
        }
        boxes[0].setSelected(true);
        TextField doc = new TextField(documentId == null ? "" : documentId,
                "Limit to one document id (optional)");
        form.add(doc);
        Command go = new Command("Create");
        Command answer = Dialog.show("New API key", form, go, new Command("Cancel"));
        if (answer != go) { //NOPMD CompareObjectsWithEquals - the dialog answers with the command instance
            return;
        }
        boolean[] chosen = new boolean[SCOPES.length];
        for (int i = 0; i < SCOPES.length; i++) {
            chosen[i] = boxes[i].isSelected();
        }
        String scopes = scopes(chosen);
        if (scopes.length() == 0) {
            Ask.tell("New API key", "Choose at least one scope.");
            return;
        }
        api.create(new ApiKeyDto(null, name.getText().trim(), null, scopes, doc.getText().trim(),
                null, null, false, null), r -> {
                    if (!failed(r, "New API key")) {
                        showSecret(r.getResponseData().secret());
                    }
                });
    }

    private static void showSecret(final String secret) {
        TextField shown = new TextField(secret);
        shown.setEditable(false);
        Command copy = new Command("Copy");
        Command answer = Dialog.show("Your new API key", BoxLayout.encloseY(
                new SpanLabel("Copy it now: it is not shown again."), shown), copy, new Command("Done"));
        if (answer == copy) { //NOPMD CompareObjectsWithEquals - the dialog answers with the command instance
            Display.getInstance().copyToClipboard(secret);
            ToastBar.showInfoMessage("Copied");
        }
    }
}
