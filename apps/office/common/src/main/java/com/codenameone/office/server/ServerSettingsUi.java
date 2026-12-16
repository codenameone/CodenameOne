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

import com.codename1.components.ToastBar;
import com.codename1.io.rest.Response;
import com.codename1.ui.Button;
import com.codename1.ui.Command;
import com.codename1.ui.Container;
import com.codename1.ui.Dialog;
import com.codename1.ui.FontImage;
import com.codename1.ui.Label;
import com.codename1.ui.TextField;
import com.codename1.ui.events.ActionEvent;
import com.codename1.ui.layouts.BorderLayout;
import com.codename1.ui.layouts.BoxLayout;
import com.codenameone.office.api.LtiPlatformDto;
import com.codenameone.office.api.SecretDto;
import com.codenameone.office.api.ServerSettingsApi;
import com.codenameone.office.api.ServerSettingsDto;
import com.codenameone.office.commands.Ask;

import java.util.List;

/// The Server settings screen an administrator opens from the File menu: the server's
/// name, registration mode, sign-in providers and storage directory, the LTI platforms,
/// and the two secrets (LTI file links, SCIM), rotated or replaced and shown once. The
/// server refuses everyone else with 403, which this screen reports. Settings that a
/// property fixes are shown but cannot be changed here.
public final class ServerSettingsUi {
    private static final String TITLE = "Server settings";

    private ServerSettingsUi() {
    }

    private static ServerSettingsApi api() {
        ServerSettingsApi api = OfficeServer.isSignedIn() ? OfficeServer.serverSettings() : null;
        if (api == null) {
            Ask.tell(TITLE, "Sign in to a server to manage its settings.");
        }
        return api;
    }

    private static boolean failed(Response<?> r) {
        int code = r.getResponseCode();
        if (code / 100 == 2) {
            return false;
        }
        if (code == 403) {
            Ask.tell(TITLE, "Only an administrator of this server can change its settings.");
        } else if (code == 409) {
            Ask.tell(TITLE, "That setting is fixed by the server's configuration.");
        } else {
            Ask.tell(TITLE, com.codenameone.office.commands.Trouble.status(code));
        }
        return true;
    }

    private static Button button(String text, Runnable action) {
        return new Button(new Command(text) {
            @Override
            public void actionPerformed(ActionEvent ev) {
                action.run();
            }
        });
    }

    private static TextField field(Container form, String label, String value, String hint) {
        TextField f = new TextField(value == null ? "" : value);
        f.setHint(hint);
        form.add(new Label(label));
        form.add(f);
        return f;
    }

    /// Opens the screen.
    public static void show() {
        final ServerSettingsApi api = api();
        if (api == null) {
            return;
        }
        api.settings(r -> {
            if (!failed(r)) {
                api.platforms(p -> {
                    if (!failed(p)) {
                        open(api, r.getResponseData(), p.getResponseData());
                    }
                });
            }
        });
    }

    private static void open(ServerSettingsApi api, ServerSettingsDto s, List<LtiPlatformDto> platforms) {
        final Dialog d = new Dialog(TITLE, BoxLayout.y());
        Container form = new Container(BoxLayout.y());
        form.setScrollableY(true);
        final TextField name = field(form, "Server name", s.name(), "Quantum Office");
        final TextField registration = field(form, "Registration", s.registration(), "open, invite or closed");
        final TextField providers = field(form, "Sign-in providers", s.signInProviders(),
                "comma separated; empty offers every configured one");
        final TextField storage = field(form, "Storage directory", s.storageDir(), "data/blobs");
        final TextField address = field(form, "Public address", s.publicAddress(),
                "https://office.example.com; changing it signs everyone out");
        if (s.explicit() != null && s.explicit().length() > 0) {
            form.add(new Label("Fixed by configuration: " + s.explicit()));
        }
        form.add(button("Save", () -> api.update(new ServerSettingsDto(name.getText(), registration.getText(),
                providers.getText(), storage.getText(), "", address.getText()), rr -> {
                    if (!failed(rr)) {
                        ToastBar.showInfoMessage("Server settings saved");
                    }
                })));

        com.codenameone.office.api.PrivacyApi privacy = OfficeServer.privacy();
        com.codenameone.office.api.PrivacyDto policy = OrgPolicy.privacy();
        if (privacy != null && policy != null) {
            form.add(PrivacyUi.section(privacy, policy));
        }

        form.add(new Label("Secrets"));
        form.add(secretRow(api, "LTI file links", "lti-file"));
        form.add(secretRow(api, "SCIM token", "scim"));

        form.add(new Label("LTI platforms"));
        for (final LtiPlatformDto p : platforms) {
            Container row = new Container(new BorderLayout());
            row.add(BorderLayout.CENTER, new Label(p.issuer() + " (" + p.clientId() + ")"));
            Button remove = new Button("Remove", FontImage.MATERIAL_DELETE, "Label");
            remove.setAccessibilityText("Remove the platform " + p.issuer());
            remove.addActionListener(e -> api.removePlatform(p, rr -> {
                if (!failed(rr)) {
                    d.dispose();
                    show();
                }
            }));
            row.add(BorderLayout.EAST, remove);
            form.add(row);
        }
        final TextField issuer = field(form, "Issuer", "", "https://lms.example.edu");
        final TextField client = field(form, "Client id", "", "");
        final TextField token = field(form, "Token URL", "", "");
        final TextField jwks = field(form, "JWKS URL", "", "");
        form.add(button("Add platform", () -> api.savePlatform(new LtiPlatformDto(issuer.getText(),
                client.getText(), token.getText(), jwks.getText()), rr -> {
                    if (!failed(rr)) {
                        d.dispose();
                        show();
                    }
                })));
        d.add(form);
        d.add(button("Close", d::dispose));
        d.show();
    }

    private static Container secretRow(ServerSettingsApi api, String label, String secret) {
        Container row = new Container(new BorderLayout());
        row.add(BorderLayout.CENTER, new Label(label));
        Container actions = new Container(BoxLayout.x());
        actions.add(button("Rotate", () -> {
            if (Dialog.show(label, "Everything signed with the old secret stops working at once.", "Rotate",
                    "Cancel")) {
                set(api, label, secret, "");
            }
        }));
        actions.add(button("Set", () -> {
            TextField value = new TextField();
            value.setHint("at least 16 characters");
            Command ok = new Command("Set");
            if (Dialog.show(label, value, ok, new Command("Cancel")) == ok) { //NOPMD CompareObjectsWithEquals - which command was chosen
                set(api, label, secret, value.getText());
            }
        }));
        row.add(BorderLayout.EAST, actions);
        return row;
    }

    private static void set(ServerSettingsApi api, String label, String secret, String value) {
        api.secret(secret, new SecretDto(value), r -> {
            if (!failed(r)) {
                Ask.tell(label, "Copy it now; it is not shown again:\n" + r.getResponseData().value());
            }
        });
    }
}
