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
package com.codenameone.office;

import com.codename1.system.Lifecycle;
import com.codename1.ui.CN;
import com.codename1.ui.Command;
import com.codename1.ui.Container;
import com.codename1.ui.Dialog;
import com.codename1.ui.FontImage;
import com.codename1.ui.Form;
import com.codename1.ui.Label;
import com.codename1.ui.layouts.BorderLayout;
import com.codename1.ui.layouts.BoxLayout;
import com.codename1.components.MultiButton;
import com.codenameone.office.edit.Embeds;
import com.codenameone.office.edit.PartEditor;
import com.codenameone.office.edit.PartEditors;
import com.codenameone.office.model.OfficeFile;
import com.codenameone.office.model.PartKind;
import com.codenameone.office.ai.AiPanel;
import com.codenameone.office.ai.AiSetup;
import com.codenameone.office.edit.EditorTools;
import com.codenameone.office.script.OfficeScripting;
import com.codenameone.office.script.ScriptConsole;
import com.codenameone.office.server.OfficeServer;
import com.codenameone.office.server.LiveEditing;
import com.codenameone.office.server.RelayTransport;
import com.codenameone.office.server.ServerStorageProvider;
import com.codenameone.office.storage.CloudAccounts;
import com.codenameone.office.storage.FileEntry;
import com.codenameone.office.storage.LocalStorageProvider;
import com.codenameone.office.storage.StorageProvider;
import com.codenameone.office.sync.CollabSession;
import com.codenameone.office.sync.OpLog;
import com.codenameone.office.ui.Appearance;

import java.io.IOException;
import java.util.List;

/// Codename One Office: the file list and the editor shell.
public class OfficeApp extends Lifecycle {
    private static final java.util.Random RANDOM = new java.util.Random();
    // made in runApp: the simulator constructs the main class before Codename One
    // starts, and local storage asks the platform for the app's home directory
    private StorageProvider storage;
    private final EditorTools.Current current = new EditorTools.Current();
    private final List<com.codename1.ai.Tool> tools = EditorTools.create(current);

    @Override
    public void runApp() {
        storage = new LocalStorageProvider();
        Appearance.apply();
        // the same tools the assistant uses, offered to an agent on the desktop through
        // the app's MCP server; mobile and web reach them through the backend instead
        for (com.codename1.ai.Tool t : tools) {
            com.codename1.mcp.MCP.addTool(t);
        }
        String chosen = com.codename1.io.Preferences.get("office.storage", "local");
        CloudAccounts acct = account(chosen);
        if (acct != null && acct.isConfigured() && acct.isSignedIn()) {
            storage = acct.provider();
        }
        if (SERVER.equals(chosen) && OfficeServer.isKnown()) {
            OfficeServer.restore(signedIn -> {
                if (signedIn.booleanValue()) {
                    storage = new ServerStorageProvider();
                }
                showFiles();
            });
            return;
        }
        showFiles();
    }

    private static final String SERVER = "server";

    // host name, then the account: the server decides who may open what
    private void connectToServer() {
        final com.codename1.ui.TextField host = new com.codename1.ui.TextField("", "office.example.com");
        Command connect = new Command("Connect");
        if (Dialog.show("Connect to server", host, connect, new Command("Cancel")) != connect) { //NOPMD CompareObjectsWithEquals - the dialog answers with the command instance
            return;
        }
        OfficeServer.connect(host.getText(), this::signInToServer,
                (status, message) -> Dialog.show("Cannot connect", message, "OK", null));
    }

    private void signInToServer() {
        com.codename1.ui.TextField email = new com.codename1.ui.TextField("", "E-mail");
        com.codename1.ui.TextField password = new com.codename1.ui.TextField("", "Password",
                20, com.codename1.ui.TextArea.PASSWORD);
        Command signIn = new Command("Sign in");
        // the server's own page: every identity provider it is configured with,
        // OpenID Connect and SAML alike
        Command browser = new Command("Organization sign-in");
        Command register = new Command("Create account");
        Command picked = Dialog.show("Sign in to " + OfficeServer.name(), BoxLayout.encloseY(email, password),
                signIn, browser, register, new Command("Cancel"));
        Runnable done = () -> {
            storage = new ServerStorageProvider();
            com.codename1.io.Preferences.set("office.storage", SERVER);
            showFiles();
        };
        OfficeServer.Failed failed = (status, message) -> Dialog.show("Cannot sign in", message, "OK", null);
        if (picked == signIn) { //NOPMD CompareObjectsWithEquals - the dialog answers with the command instance
            OfficeServer.signIn(email.getText(), password.getText(), done, failed);
        } else if (picked == browser) { //NOPMD CompareObjectsWithEquals - the dialog answers with the command instance
            OfficeServer.signInWithBrowser(done, failed);
        } else if (picked == register) { //NOPMD CompareObjectsWithEquals - the dialog answers with the command instance
            // the server applies its registration rules there; then sign in here
            CN.execute(OfficeServer.registerUrl());
        }
    }

    private static CloudAccounts account(String key) {
        if ("google".equals(key)) {
            return CloudAccounts.google();
        }
        if ("microsoft".equals(key)) {
            return CloudAccounts.microsoft();
        }
        return null;
    }

    /// Switches the file list to another place, signing in first when it needs it.
    private void useStorage(final String key) {
        if (SERVER.equals(key)) {
            if (OfficeServer.isSignedIn()) {
                storage = new ServerStorageProvider();
                com.codename1.io.Preferences.set("office.storage", SERVER);
                showFiles();
            } else {
                connectToServer();
            }
            return;
        }
        final CloudAccounts acct = account(key);
        if (acct == null) {
            storage = new LocalStorageProvider();
            com.codename1.io.Preferences.set("office.storage", "local");
            showFiles();
            return;
        }
        Runnable switched = () -> {
            storage = acct.provider();
            com.codename1.io.Preferences.set("office.storage", key);
            showFiles();
        };
        if (acct.isSignedIn()) {
            switched.run();
        } else {
            acct.signIn(switched);
        }
    }

    /// Shows the file list with a button per kind of new file.
    void showFiles() {
        Form f = new Form("Office - " + storage.getName(), new BorderLayout());
        Container list = new Container(BoxLayout.y());
        list.setScrollableY(true);
        Container create = new Container(BoxLayout.x());
        for (final PartKind k : PartKind.values()) {
            MultiButton b = new MultiButton("New " + k.getLabel());
            FontImage.setMaterialIcon(b, k.getIcon());
            b.addActionListener(e -> open(null, new OfficeFile(k, "Untitled " + k.getLabel())));
            create.add(b);
        }
        f.add(BorderLayout.NORTH, create);
        f.add(BorderLayout.CENTER, list);
        f.getToolbar().addMaterialCommandToOverflowMenu("Light", FontImage.MATERIAL_LIGHT_MODE,
                e -> Appearance.setMode(Appearance.LIGHT));
        f.getToolbar().addMaterialCommandToOverflowMenu("Dark", FontImage.MATERIAL_DARK_MODE,
                e -> Appearance.setMode(Appearance.DARK));
        f.getToolbar().addMaterialCommandToOverflowMenu("Follow system", FontImage.MATERIAL_SETTINGS,
                e -> Appearance.setMode(Appearance.SYSTEM));
        f.getToolbar().addMaterialCommandToOverflowMenu("On this device", FontImage.MATERIAL_PHONE_ANDROID,
                e -> useStorage("local"));
        if (CloudAccounts.google().isConfigured()) {
            f.getToolbar().addMaterialCommandToOverflowMenu("Google Drive", FontImage.MATERIAL_CLOUD,
                    e -> useStorage("google"));
        }
        if (CloudAccounts.microsoft().isConfigured()) {
            f.getToolbar().addMaterialCommandToOverflowMenu("OneDrive", FontImage.MATERIAL_CLOUD_QUEUE,
                    e -> useStorage("microsoft"));
        }
        f.getToolbar().addMaterialCommandToOverflowMenu("Connect to server...", FontImage.MATERIAL_DNS,
                e -> connectToServer());
        if (OfficeServer.isSignedIn()) {
            f.getToolbar().addMaterialCommandToOverflowMenu(String.valueOf(OfficeServer.name()),
                    FontImage.MATERIAL_CLOUD_DONE, e -> useStorage(SERVER));
        }
        try {
            List<FileEntry> files = storage.list();
            if (files.isEmpty()) {
                list.add(new Label("No files yet"));
            }
            for (final FileEntry fe : files) {
                MultiButton b = new MultiButton(fe.getTitle());
                b.addActionListener(e -> {
                    try {
                        open(fe.getId(), OfficeFile.read(storage.load(fe.getId())));
                    } catch (IOException ex) {
                        Dialog.show("Cannot open", ex.getMessage(), "OK", null);
                    }
                });
                list.add(b);
            }
        } catch (IOException ex) {
            list.add(new Label("Cannot list files: " + ex.getMessage()));
        }
        f.show();
    }

    /// Opens a file's root part in its editor.
    void open(final String id, final OfficeFile file) {
        final PartEditor editor;
        try {
            editor = PartEditors.open(file.getRoot().getKind(), file.getRoot().getData());
        } catch (IOException ex) {
            Dialog.show("Cannot open", ex.getMessage(), "OK", null);
            return;
        }
        Embeds.bind(file);
        current.set(editor, file.getTitle());
        final String[] fileId = {id};
        final Form f = new Form(file.getTitle(), new BorderLayout());
        f.add(BorderLayout.CENTER, editor.getComponent());
        Appearance.decorate(editor.getComponent());
        final CollabSession[] session = new CollabSession[1];
        final LiveEditing live = id != null && storage instanceof ServerStorageProvider
                ? new LiveEditing(f, editor, session) : null;
        final RelayTransport relay = live == null ? null : startRelay(id, file, editor, live);
        if (relay == null && file.getCollabLog() != null) {
            session[0] = startSession(id, file, editor);
        }
        // in a collaborative file undo is per person: it reverts this replica's own last
        // step through the operation log, never a collaborator's edit
        f.getToolbar().addMaterialCommandToRightBar("", FontImage.MATERIAL_UNDO,
                e -> {
                    if (session[0] != null) {
                        session[0].undo();
                    } else {
                        editor.undo();
                    }
                });
        f.getToolbar().addMaterialCommandToRightBar("", FontImage.MATERIAL_REDO,
                e -> {
                    if (session[0] != null) {
                        session[0].redo();
                    } else {
                        editor.redo();
                    }
                });
        f.getToolbar().addMaterialCommandToRightBar("", FontImage.MATERIAL_AUTO_AWESOME,
                e -> new AiPanel(tools).show(f));
        final OfficeScripting scripting = new OfficeScripting(tools);
        final Runnable installFunctions = () -> {
            if (scripting.hasSheetFunctions()) {
                EditorTools.installFunctions(editor, scripting.sheetFunctions());
            }
        };
        f.getToolbar().addMaterialCommandToOverflowMenu("Scripts", FontImage.MATERIAL_CODE,
                e -> ScriptConsole.show(f, file, editor, scripting, installFunctions));
        if (!file.getMacros().isEmpty()) {
            // a file's scripts run only when the person opening it says so: a file from
            // someone else is someone else's code
            CN.callSerially(() -> {
                if (Dialog.show("Scripts", "This file has " + file.getMacros().size()
                        + " script(s). Run them? They can change this file.", "Run", "Not now")) {
                    for (java.util.Map.Entry<String, String> m : file.getMacros().entrySet()) {
                        String out = scripting.run(m.getKey(), m.getValue());
                        if (out.length() > 0) {
                            com.codename1.io.Log.p(m.getKey() + ": " + out);
                        }
                    }
                    installFunctions.run();
                }
            });
        }
        f.getToolbar().addMaterialCommandToOverflowMenu("Assistant settings", FontImage.MATERIAL_TUNE,
                e -> AiSetup.show(f));
        f.getToolbar().addMaterialCommandToOverflowMenu("Collaborate", FontImage.MATERIAL_GROUP, e -> {
            if (session[0] == null && relay == null) {
                session[0] = startSession(fileId[0], file, editor);
            }
        });
        f.getToolbar().addMaterialCommandToRightBar("", FontImage.MATERIAL_SAVE, e -> {
            try {
                file.setPartData(file.getRoot().getId(), editor.save());
                if (session[0] != null) {
                    session[0].prepareSave();
                }
                fileId[0] = storage.save(fileId[0], file.getTitle(), file.toBytes());
                // a live document's edits are safe only once the relay confirms them
                // (RelayTransport's ack); saving the content does not reach the peers
                if (session[0] != null && relay == null) {
                    session[0].saved();
                }
            } catch (IOException ex) {
                Dialog.show("Cannot save", ex.getMessage(), "OK", null);
            }
        });
        for (final PartKind k : PartKind.values()) {
            f.getToolbar().addMaterialCommandToOverflowMenu("Insert " + k.getLabel(), k.getIcon(), e -> {
                if (!editor.embed(k)) {
                    Dialog.show("Insert", "This editor cannot hold embedded parts", "OK", null);
                }
            });
        }
        f.getToolbar().addMaterialCommandToOverflowMenu("Inverted editing",
                FontImage.MATERIAL_INVERT_COLORS, e -> {
                    Appearance.setInvertEditing(!Appearance.isInvertEditing());
                    Appearance.decorate(editor.getComponent());
                });
        f.getToolbar().setBackCommand(new Command("Files") {
            @Override
            public void actionPerformed(com.codename1.ui.events.ActionEvent ev) {
                Runnable leave = () -> {
                    if (relay != null) {
                        relay.stop();
                    }
                    if (session[0] != null) {
                        session[0].close();
                    }
                    Embeds.bind(null);
                    current.set(null, null);
                    showFiles();
                };
                if (live != null) {
                    // blocked until the server has every edit, or the person chooses to
                    // leave them waiting on the device
                    live.leave(leave);
                } else {
                    leave.run();
                }
            }
        });
        f.show();
        CN.callSerially(() -> editor.getComponent().requestFocus());
    }

    /// Starts collaboration on an open file, with an offline log keyed by its storage id.
    private static String newReplica() {
        return Long.toString(System.currentTimeMillis(), 36) + Integer.toString(RANDOM.nextInt(1 << 30), 36);
    }

    private static CollabSession startSession(String id, OfficeFile file, PartEditor editor) {
        OpLog log = id == null ? null : new OpLog("office-pending-" + id);
        return CollabSession.start(file, editor, newReplica(), log);
    }

    // a server document is always live: the relay starts the session once the server has
    // said whether anyone seeded it (see CollabSession.join)
    private static RelayTransport startRelay(String id, final OfficeFile file, final PartEditor editor,
            final LiveEditing live) {
        final String replica = newReplica();
        // every edit is written here before it is sent, and leaves only when the server
        // confirms it stored it; edits from an earlier visit that never got through are
        // still here and go out on this connection
        final OpLog log = new OpLog("office-pending-server-" + id);
        RelayTransport relay = new RelayTransport(id,
                (snap, ops, owner) -> CollabSession.join(file, editor, replica, log, snap, ops, owner), live);
        live.setOnSaveCopy(() -> {
            try {
                file.setPartData(file.getRoot().getId(), editor.save());
                new LocalStorageProvider().save(null, file.getTitle() + " (copy)", file.toBytes());
                Dialog.show("Saved", "A copy is in the files on this device", "OK", null);
            } catch (IOException ex) {
                Dialog.show("Cannot save", ex.getMessage(), "OK", null);
            }
        });
        live.start(relay);
        return relay;
    }
}
