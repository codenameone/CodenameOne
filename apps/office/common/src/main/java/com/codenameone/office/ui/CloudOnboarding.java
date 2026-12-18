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
import com.codename1.ui.Container;
import com.codename1.ui.FontImage;
import com.codename1.ui.Form;
import com.codename1.ui.Label;
import com.codename1.components.SpanLabel;
import com.codename1.ui.TextField;
import com.codename1.ui.layouts.BoxLayout;
import com.codenameone.office.server.OfficeServer;
import com.codenameone.office.storage.CloudAccounts;

/// The guided way to choose where documents live: on this device, on an
/// organization's Quantum Office server, or on the hosted one, each explained before
/// anything is asked. Choosing a server tests the address first and says, in words a
/// person can act on, why a connection failed. Google Drive and OneDrive are offered
/// in every choice, because they never need a server.
///
/// [#panel(Listener)] is a plain container, so a Preferences pane can host it as well
/// as [#show(Listener)]'s own form.
public final class CloudOnboarding {
    /// Where each choice leads.
    public interface Listener {
        /// The person chose to keep documents on this device only.
        void localOnly();

        /// A server answered and is connected; sign-in comes next.
        void connected();

        /// The person chose a cloud drive (`google` or `microsoft`).
        ///
        /// #### Parameters
        ///
        /// - `key`: the service
        void cloudDrive(String key);
    }

    /// What the server step tests, behind an interface so tests answer it.
    public interface Connector {
        /// Tests and connects to `host`.
        ///
        /// #### Parameters
        ///
        /// - `host`: the address typed
        /// - `done`: runs once connected
        /// - `failed`: runs with the HTTP status (0 when unreachable) and the server's message
        void connect(String host, Runnable done, OfficeServer.Failed failed);
    }

    private static Connector connector = new Connector() {
        @Override
        public void connect(String host, Runnable done, OfficeServer.Failed failed) {
            OfficeServer.connect(host, done, failed);
        }
    };

    private CloudOnboarding() {
    }

    /// Replaces the connector; for tests.
    ///
    /// #### Parameters
    ///
    /// Puts "Where documents live" and Administration in the Accounts section of
    /// Settings, so both are found where people look for accounts. Safe to call twice.
    public static void registerSettings() {
        if (settingsRegistered) {
            return;
        }
        settingsRegistered = true;
        OfficePreferences.registerPane(OfficePreferences.ACCOUNTS, new com.codename1.settings.ActionSetting(
                "office.accounts.cloud", "Where documents live...", () -> {
                    if (opener != null) {
                        opener.run();
                    }
                })
                .setDescription("This device, your organization's server, or hosted Quantum Office"));
        OfficePreferences.registerPane(OfficePreferences.ACCOUNTS, new com.codename1.settings.ActionSetting(
                "office.accounts.google", "Google Drive...", () -> openDrive(CloudLocations.GOOGLE))
                .setDescription("Connect your Drive; a short guide sets it up if needed"));
        OfficePreferences.registerPane(OfficePreferences.ACCOUNTS, new com.codename1.settings.ActionSetting(
                "office.accounts.microsoft", "OneDrive...", () -> openDrive(CloudLocations.MICROSOFT))
                .setDescription("Connect your OneDrive; a short guide sets it up if needed"));
        OfficePreferences.registerPane(OfficePreferences.ACCOUNTS, new com.codename1.settings.ActionSetting(
                "office.accounts.admin", "Administration...", com.codenameone.office.server.AdminCenter::show)
                .setDescription("Server health, storage and people, for a server you administer"));
        OfficePreferences.registerPane(OfficePreferences.ACCOUNTS, new com.codename1.settings.ActionSetting(
                "office.accounts.signOut", "Sign out...", com.codenameone.office.server.AccountUi::signOut)
                .setDescription("Leave the server on this device; your documents stay there"));
        OfficePreferences.registerPane(OfficePreferences.ACCOUNTS, new com.codename1.settings.ActionSetting(
                "office.accounts.delete", "Delete my account...",
                com.codenameone.office.server.AccountUi::deleteAccount)
                .setDescription("Delete your account on the server and everything it owns, for good"));
    }

    private static boolean settingsRegistered;
    private static Runnable opener;
    private static com.codename1.util.SuccessCallback<String> driveOpener;

    /// What the Settings rows for Google Drive and OneDrive run: the app's guided connection.
    ///
    /// #### Parameters
    ///
    /// - `r`: called with `google` or `microsoft`, or `null` to leave the rows inert
    public static void setDriveOpener(com.codename1.util.SuccessCallback<String> r) {
        driveOpener = r;
    }

    private static void openDrive(String key) {
        if (driveOpener != null) {
            driveOpener.onSucess(key);
        }
    }

    /// What "Where documents live" in Settings runs: the app's own connect flow, which
    /// owns the [Listener] that switches storage and signs in.
    ///
    /// #### Parameters
    ///
    /// - `r`: the flow, or `null` to leave the row inert
    public static void setOpener(Runnable r) {
        opener = r;
    }

    /// - `c`: the connector, or null for the real one
    public static void use(Connector c) {
        connector = c != null ? c : new Connector() {
            @Override
            public void connect(String host, Runnable done, OfficeServer.Failed failed) {
                OfficeServer.connect(host, done, failed);
            }
        };
    }

    /// A failed connection explained: what happened and what to try.
    ///
    /// #### Parameters
    ///
    /// - `host`: the address typed
    /// - `status`: the HTTP status, 0 when nothing answered
    ///
    /// #### Returns
    ///
    /// the explanation
    public static String explain(String host, int status) {
        if (host == null || host.trim().length() == 0) {
            return "Type the address your administrator gave you, such as office.example.com.";
        }
        if (status == 0) {
            return "Nothing answered at " + host + ". Check the address and your network; if the "
                    + "server is inside your organization, connect to its network or VPN first.";
        }
        if (status == 404) {
            return host + " answered, but it is not a Quantum Office server (it has no "
                    + "/.well-known/cn1-office). Check the address with your administrator.";
        }
        if (status == 401 || status == 403) {
            return host + " refused the connection (HTTP " + status + "). A proxy or firewall in front "
                    + "of the server may need you to sign in to it first.";
        }
        if (status >= 500) {
            return host + " is a server but failed (HTTP " + status + "). It may be starting or "
                    + "misconfigured; try again shortly or tell your administrator.";
        }
        return host + " answered with HTTP " + status + " and is not a Quantum Office server.";
    }

    /// Opens the onboarding as a form of its own.
    ///
    /// #### Parameters
    ///
    /// - `l`: where each choice leads
    public static void show(Listener l) {
        final Form previous = com.codename1.ui.CN.getCurrentForm();
        // a column that scrolls: in a BorderLayout's centre the cards were squeezed into the
        // window's height, and the last card's buttons came out at a negative height
        Form f = new Form("Where your documents live", BoxLayout.y());
        Container p = panel(l);
        if (!HomeScreen.isNarrow()) {
            // a readable column on a wide window, not cards and buttons 1200 pixels wide
            int side = Math.max(0, (com.codename1.ui.Display.getInstance().getDisplayWidth() - Shell.mm(170)) / 2);
            p.getAllStyles().setPaddingUnit(com.codename1.ui.plaf.Style.UNIT_TYPE_PIXELS);
            p.getAllStyles().setPadding(0, 0, side, side);
        }
        f.add(p);
        f.getContentPane().setScrollableY(true);
        if (previous != null) {
            f.getToolbar().setBackCommand("Back", e -> previous.showBack());
        }
        f.show();
    }

    /// The onboarding as a container.
    ///
    /// #### Parameters
    ///
    /// - `l`: where each choice leads
    ///
    /// #### Returns
    ///
    /// the panel
    public static Container panel(final Listener l) {
        Container out = new Container(BoxLayout.y());
        out.setName("CloudOnboarding");
        SpanLabel intro = new SpanLabel("Quantum Office works on its own. A Quantum Office server adds "
                + "what one device cannot: documents shared with colleagues and edited together, "
                + "end-to-end encrypted; your organization's sign-in; and policies your "
                + "administrator sets. Choose one; you can change it later.");
        // inset like the cards under it; bare, it ran into the window's edge
        intro.setUIID("OnboardingIntro");
        out.add(intro);

        out.add(card(FontImage.MATERIAL_LAPTOP, "On this device only",
                "Documents stay in this device's files. No account and no server. You can still "
                        + "open Google Drive and OneDrive files below.",
                "Use this device", "Local", e -> l.localOnly()));

        final TextField host = new TextField("", "office.example.com", 30, TextField.URL);
        host.setName("ServerAddress");
        final SpanLabel result = new SpanLabel("");
        result.setName("ConnectionResult");
        Button test = new Button("Test and connect");
        test.setName("TestConnection");
        test.addActionListener(e -> {
            final String h = host.getText().trim();
            if (h.length() == 0) {
                result.setText(explain("", 0));
                out.revalidate();
                return;
            }
            result.setText("Testing " + h + "...");
            out.revalidate();
            connector.connect(h, () -> {
                result.setText("Connected to " + OfficeServer.name() + ". Next: sign in with your "
                        + "e-mail and password, or with your organization's sign-in page.");
                out.revalidate();
                l.connected();
            }, (status, message) -> {
                result.setText(explain(h, status));
                out.revalidate();
            });
        });
        Container server = card(FontImage.MATERIAL_BUSINESS, "Your organization's server",
                "Your administrator runs Quantum Office for your team and gives you its address. "
                        + "Sign in with the account they created, or your organization's sign-in "
                        + "(Google Workspace, Microsoft Entra, Okta and others) if they set one up.",
                null, "Org", null);
        server.add(host).add(test).add(result);
        out.add(server);

        // offered only when this build names a hosted server; never the development default
        final String hosted = OfficeServer.hostedServer();
        if (hosted != null) {
            out.add(card(FontImage.MATERIAL_CLOUD, "Hosted Quantum Office",
                    "A server run for you at " + hosted + ". Create an account there "
                            + "with your e-mail; its first user can invite others.",
                    "Use the hosted server", "Hosted", e -> {
                        host.setText(hosted);
                        test.pressed();
                        test.released();
                    }));
        }

        Container drives = card(FontImage.MATERIAL_FOLDER_SHARED, "Google Drive and OneDrive",
                "Open and save files in your own Drive or OneDrive. Google Drive works through the folder "
                        + "Google Drive for desktop keeps on this computer; Word, Excel and PowerPoint files there "
                        + "open here and can be co-edited in Google Docs. Nothing passes through a Quantum Office "
                        + "server.", null, "Drives", null);
        Button g = new Button("Connect Google Drive");
        g.setName("Drive-google");
        g.addActionListener(e -> l.cloudDrive("google"));
        drives.add(g);
        addDrive(drives, "microsoft", "OneDrive", CloudAccounts.microsoft(), l);
        out.add(drives);
        return out;
    }

    private static void addDrive(Container drives, final String key, String name, CloudAccounts acct,
            final Listener l) {
        // always a button: without a built-in client id the connection is a guided setup
        Button b = new Button((acct.isConfigured() && acct.isSignedIn() ? "Open " : "Connect ") + name);
        b.setName("Drive-" + key);
        b.addActionListener(e -> l.cloudDrive(key));
        drives.add(b);
    }

    private static Container card(char icon, String title, String body, String action, String name,
            com.codename1.ui.events.ActionListener onAction) {
        Container c = new Container(BoxLayout.y());
        c.setName("Choice-" + name);
        c.setUIID("PageCard");
        Label t = new Label(title);
        t.setUIID("CardTitle");
        t.setMaterialIcon(icon);
        c.add(t).add(new SpanLabel(body));
        if (action != null) {
            Button b = new Button(action);
            b.setName("Action-" + name);
            b.addActionListener(onAction);
            c.add(b);
        }
        return c;
    }
}
