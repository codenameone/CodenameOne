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
import com.codename1.components.SpanLabel;
import com.codename1.ui.layouts.BorderLayout;
import com.codename1.ui.layouts.BoxLayout;

/// The Administration area of a Quantum Office server: one place an administrator
/// starts from, with the server's status at the top, then for an administrator the
/// [AdminDashboard] (health, storage, people), and each area explained before it is
/// opened. Every section opens a screen backed by the server's own endpoints:
/// groups, members and invites ([GroupsUi], `GroupsApi`), the server's name,
/// registration, sign-in providers and storage ([ServerSettingsUi],
/// `ServerSettingsApi`), API keys ([ApiKeysUi]) and the privacy audit ([PrivacyUi]).
///
/// [#panel()] is a plain container, so a Preferences pane can host it.
public final class AdminCenter {
    private AdminCenter() {
    }

    /// Opens Administration as a form of its own.
    public static void show() {
        final Form previous = com.codename1.ui.CN.getCurrentForm();
        Form f = new Form("Administration", new BorderLayout());
        f.add(BorderLayout.CENTER, panel());
        f.getContentPane().setScrollableY(true);
        if (previous != null) {
            f.getToolbar().setBackCommand("Back", e -> previous.showBack());
        }
        f.show();
    }

    /// The server's status, in one line a person can read.
    ///
    /// #### Parameters
    ///
    /// - `signedIn`: whether this device is signed in
    /// - `admin`: whether the account administers the server
    /// - `name`: the server's name
    /// - `user`: the signed-in account
    ///
    /// #### Returns
    ///
    /// the status
    public static String status(boolean signedIn, boolean admin, String name, String user) {
        if (!signedIn) {
            return "Not signed in to a Quantum Office server. Connect to one from Accounts first.";
        }
        if (!admin) {
            return "Signed in to " + name + " as " + user + ". This account is not an administrator, "
                    + "so only your own groups and API keys are shown.";
        }
        return "Signed in to " + name + " as " + user + ", an administrator of this server.";
    }

    /// Administration as a container.
    ///
    /// #### Returns
    ///
    /// the panel
    public static Container panel() {
        boolean in = OfficeServer.isSignedIn();
        boolean admin = OfficeServer.isAdmin();
        Container out = new Container(BoxLayout.y());
        out.setName("AdminCenter");
        SpanLabel st = new SpanLabel(status(in, admin, in ? OfficeServer.name() : null,
                in ? OfficeServer.user() : null));
        st.setName("ServerStatus");
        out.add(st);
        if (!in) {
            return out;
        }
        if (admin && OfficeServer.adminApi() != null) {
            Container dash = new Container(BoxLayout.y());
            dash.setName("AdminDashboard");
            out.add(dash);
            AdminDashboard.load(dash, OfficeServer.adminApi());
        }
        out.add(section(FontImage.MATERIAL_GROUP, "Users, groups and invites",
                "Organize people into groups and classes, see each member's role, and create invite "
                        + "codes that let a colleague join a group.", "Groups", true, GroupsUi::show));
        out.add(section(FontImage.MATERIAL_PERSON_ADD, "Join with an invite code",
                "Enter a code someone gave you to join their group.", "Invite", true, GroupsUi::joinWithCode));
        if (admin) {
            out.add(section(FontImage.MATERIAL_SETTINGS, "Server and organization",
                    "The server's name, who may register, the sign-in providers (OpenID Connect and "
                            + "SAML) people use, where documents are stored, and LTI platforms.",
                    "Settings", true, ServerSettingsUi::show));
            out.add(section(FontImage.MATERIAL_CHAT, "Support",
                    "Answer the messages people send from Help > Contact Us, or start a conversation "
                            + "with anyone who has an account.", "Support", true, SupportChat::inbox));
            out.add(section(FontImage.MATERIAL_POLICY, "Privacy and audit",
                    "Who opened, shared or exported what, for compliance reviews and holds.",
                    "Audit", true, PrivacyUi::audit));
        }
        out.add(section(FontImage.MATERIAL_KEY, "API keys",
                "Keys that let scripts and integrations reach documents on your behalf, each limited "
                        + "to the scopes you choose.", "Keys", true, ApiKeysUi::show));
        return out;
    }

    private static Container section(char icon, String title, String body, String name, boolean enabled,
            final Runnable open) {
        Container c = new Container(BoxLayout.y());
        c.setUIID("ChoiceCard");
        c.setName("Admin-" + name);
        Label t = new Label(title);
        t.setUIID("CardTitle");
        t.setMaterialIcon(icon);
        Button b = new Button("Open");
        b.setName("Open-" + name);
        b.setEnabled(enabled);
        b.addActionListener(e -> open.run());
        c.add(t).add(new SpanLabel(body)).add(b);
        return c;
    }
}
