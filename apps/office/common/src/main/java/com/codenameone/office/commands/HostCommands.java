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
package com.codenameone.office.commands;

import com.codenameone.office.server.OrgPolicy;
import com.codename1.ui.FontImage;
import com.codenameone.office.edit.Imports;
import com.codenameone.office.model.PartKind;
import com.codenameone.office.ui.Appearance;

/// Registers what the application, not the editor, does with an open file -- new, open, save,
/// export, share, close, the dark page -- into the editor's [CommandSet], so the menus, the
/// command search and the MCP tools all run the one command instead of each wiring its own.
public final class HostCommands {
    /// What the application does for the commands; the editor knows none of it.
    public interface Host {
        /// Creates a new file.
        ///
        /// #### Parameters
        ///
        /// - `kind`: what to create
        void newFile(PartKind kind);

        /// Asks for a file and opens it.
        void open();

        /// Saves the open file.
        void save();

        /// Saves a copy of the open file under another title, beside it in the same place; the
        /// file being edited stays open.
        ///
        /// #### Parameters
        ///
        /// - `title`: the copy's title
        void saveCopy(String title);

        /// Writes the open file in another format.
        ///
        /// #### Parameters
        ///
        /// - `ext`: the extension, one of [Imports#exportFormats(PartKind)]
        void export(String ext);

        /// Prints the open file, through the platform's print dialog where there is one.
        void print();

        /// Shares the open file.
        void share();

        /// The open document as the approval screens see it, or null when approvals do not
        /// apply (a host with no server document).
        ///
        /// #### Returns
        ///
        /// the document
        default com.codenameone.office.workflow.ApprovalsUi.Doc approvalDoc() {
            return null;
        }

        /// Closes the open file.
        void close();

        /// Opens the file's scripts.
        void scripts();

        /// Saves the file under `password` from now on; empty removes the protection.
        ///
        /// #### Parameters
        ///
        /// - `password`: the password, or empty
        ///
        /// #### Returns
        ///
        /// an error, or null
        String protect(String password);

        /// Whether the file opens only after a biometric confirmation.
        ///
        /// #### Returns
        ///
        /// true in privacy mode
        boolean privacyMode();

        /// Turns privacy mode on or off and saves.
        ///
        /// #### Parameters
        ///
        /// - `on`: the new setting
        ///
        /// #### Returns
        ///
        /// an error, or null
        String privacyMode(boolean on);
    }

    private HostCommands() {
    }

    /// The command id that exports in `ext`, such as `file.exportPdf`.
    ///
    /// #### Parameters
    ///
    /// - `ext`: the extension
    ///
    /// #### Returns
    ///
    /// the id
    public static String exportId(String ext) {
        return "file.export" + Character.toUpperCase(ext.charAt(0)) + ext.substring(1);
    }

    /// Adds the host commands to `set`, hidden from the command bar: they are in the menus,
    /// the command search and the MCP tools.
    ///
    /// #### Parameters
    ///
    /// - `set`: the editor's commands
    ///
    /// - `kind`: the kind of the open file, which decides the export formats
    ///
    /// - `host`: what runs them
    public static void register(CommandSet set, PartKind kind, final Host host) {
        set.add(new OfficeCommand("file.new", "File", "File", "New " + kind.getLabel(),
                FontImage.MATERIAL_NOTE_ADD, a -> host.newFile(kind)).hide()
                .arg("document, spreadsheet, presentation or drawing", v -> {
                    for (PartKind k : PartKind.values()) {
                        if (k.getLabel().equalsIgnoreCase(v.trim()) || k.name().equalsIgnoreCase(v.trim())) {
                            host.newFile(k);
                            return null;
                        }
                    }
                    return "Unknown kind: " + v;
                }).keywords("create blank"));
        set.add(new OfficeCommand("file.open", "File", "File", "Open", FontImage.MATERIAL_FOLDER_OPEN,
                a -> host.open()).hide());
        set.add(new OfficeCommand("file.save", "File", "File", "Save", FontImage.MATERIAL_SAVE,
                a -> host.save()).hide());
        set.add(new OfficeCommand("file.saveAs", "File", "File", "Save a copy", FontImage.MATERIAL_FILE_COPY,
                a -> {
                    String t = Ask.value("Save a copy", "The copy's title", null);
                    if (t != null && t.trim().length() > 0) {
                        host.saveCopy(t.trim());
                    }
                }).hide().arg("the copy's title", v -> {
                    if (v == null || v.trim().length() == 0) {
                        return "A copy needs a title";
                    }
                    host.saveCopy(v.trim());
                    return null;
                }).keywords("save as duplicate copy"));
        for (String[] fmt : Imports.exportFormats(kind)) {
            final String ext = fmt[1];
            set.add(new OfficeCommand(exportId(ext), "File", "Export", "Download as " + fmt[0],
                    FontImage.MATERIAL_DOWNLOAD, a -> com.codenameone.office.server.PrivacyUi.guard(docId(host), "export",
                            () -> host.export(ext)))
                    .enabledWhen(() -> OrgPolicy.exportRefusal(null) == null, "Your organization does not allow exporting")
                    .hide().keywords("export save as " + ext));
        }
        {
            // every editor prints through the shared Print dialog, Draw too (as one page)
            set.add(new OfficeCommand("file.print", "File", "File", "Print", FontImage.MATERIAL_PRINT,
                    a -> host.print())
                    .enabledWhen(() -> OrgPolicy.printRefusal(null) == null, "Your organization does not allow printing")
                    .hide().keywords("printer paper preview handouts copies"));
        }
        set.add(new OfficeCommand("file.encrypt", "File", "Info", "Encrypt with password", FontImage.MATERIAL_LOCK,
                a -> Ask.choose(a, "Encrypt with password", new String[]{"Set a password", "Remove the password"}, -1,
                        new Runnable[]{() -> {
                            String pw = Ask.password("Encrypt with password", "Password");
                            if (pw != null) {
                                String err = host.protect(pw);
                                Ask.tell("Encrypt with password", err != null ? err : "The file is saved under the password.");
                            }
                        }, () -> {
                            String err = host.protect("");
                            Ask.tell("Encrypt with password", err != null ? err : "The file is no longer protected.");
                        },
                        })).hide().arg("the password, or empty to remove it", host::protect)
                .keywords("password protect lock encrypt"));
        set.add(new OfficeCommand("file.share", "File", "File", "Share", FontImage.MATERIAL_IOS_SHARE,
                a -> host.share()).hide());
        set.add(new OfficeCommand("file.startApproval", "File", "File", "Start approval",
                FontImage.MATERIAL_APPROVAL, a -> {
                    com.codenameone.office.workflow.ApprovalsUi.Doc d = host.approvalDoc();
                    if (d == null) {
                        Ask.tell("Start approval", "Open a document saved on a server to start an approval.");
                    } else {
                        com.codenameone.office.workflow.ApprovalsUi.start(d);
                    }
                }).hide().keywords("workflow approve review sign off"));
        set.add(new OfficeCommand("file.approvals", "File", "File", "My approvals", FontImage.MATERIAL_TASK_ALT,
                a -> com.codenameone.office.workflow.ApprovalsUi.inbox(host.approvalDoc()))
                .hide().keywords("workflow inbox pending approve reject"));
        set.add(new OfficeCommand("file.submissions", "File", "File", "Submissions",
                FontImage.MATERIAL_ASSIGNMENT_TURNED_IN, a -> com.codenameone.office.workflow.ApprovalsUi.submissions())
                .hide().keywords("hand in assignment turned in class group students status"));
        set.add(new OfficeCommand("file.apiKeys", "File", "File", "API keys", FontImage.MATERIAL_KEY,
                a -> com.codenameone.office.server.ApiKeysUi.show())
                .hide().keywords("account settings token integration automation"));
        set.add(new OfficeCommand("file.groups", "File", "File", "Groups", FontImage.MATERIAL_GROUPS,
                a -> com.codenameone.office.server.GroupsUi.show())
                .hide().keywords("class team members roster invite join requests csv import"));
        set.add(new OfficeCommand("file.joinGroup", "File", "File", "Join a group", FontImage.MATERIAL_GROUP_ADD,
                a -> com.codenameone.office.server.GroupsUi.joinWithCode())
                .hide().keywords("class code invite enrol enroll"));
        set.add(new OfficeCommand("file.label", "File", "File", "Sensitivity label", FontImage.MATERIAL_SHIELD,
                a -> com.codenameone.office.server.PrivacyUi.chooseLabel(docId(host), null))
                .hide().keywords("label classify confidential restricted internal public sensitivity"));
        set.add(new OfficeCommand("file.audit", "File", "File", "Audit log", FontImage.MATERIAL_HISTORY,
                a -> com.codenameone.office.server.PrivacyUi.audit())
                .enabledWhen(com.codenameone.office.server.OfficeServer::isAdmin,
                        "Only an administrator of this server can read its audit log")
                .hide().keywords("audit log admin dlp export csv"));
        set.add(new OfficeCommand("file.serverSettings", "File", "File", "Server settings", FontImage.MATERIAL_ADMIN_PANEL_SETTINGS,
                a -> com.codenameone.office.server.ServerSettingsUi.show())
                .enabledWhen(com.codenameone.office.server.OfficeServer::isAdmin,
                        "Only an administrator of this server can open its settings")
                .hide().keywords("admin administrator secret lti scim registration sign-in storage"));
        com.codenameone.office.ui.CloudOnboarding.registerSettings();
        set.add(new OfficeCommand("file.privacyMode", "File", "File", "Privacy mode", FontImage.MATERIAL_FINGERPRINT,
                a -> {
                    boolean on = !host.privacyMode();
                    if (on && !Ask.confirm("Turn privacy mode on?", "This document will open only after a "
                            + "fingerprint or face confirmation, on every device. A device without one cannot "
                            + "open it.", "Turn on")) {
                        return;
                    }
                    String err = host.privacyMode(on);
                    Ask.tell("Privacy mode", err != null ? err : on
                            ? "On. The document asks who is there every time it opens."
                            : "Off. The document opens without asking.");
                }).hide().keywords("biometric fingerprint face touch id identity confirm lock private"));
        set.add(new OfficeCommand("file.signOut", "File", "File", "Sign out", FontImage.MATERIAL_LOGOUT,
                a -> com.codenameone.office.server.AccountUi.signOut())
                .enabledWhen(com.codenameone.office.server.OfficeServer::isSignedIn,
                        "You are not signed in to a server")
                .hide().keywords("log out logout leave account server"));
        set.add(new OfficeCommand("file.deleteAccount", "File", "File", "Delete my account",
                FontImage.MATERIAL_PERSON_REMOVE, a -> com.codenameone.office.server.AccountUi.deleteAccount())
                .enabledWhen(com.codenameone.office.server.OfficeServer::isSignedIn,
                        "Sign in to the server whose account you want to delete")
                .hide().keywords("delete remove close erase account data privacy gdpr"));
        set.add(new OfficeCommand("file.administration", "File", "File", "Administration",
                FontImage.MATERIAL_ADMIN_PANEL_SETTINGS, a -> com.codenameone.office.server.AdminCenter.show())
                .enabledWhen(com.codenameone.office.server.OfficeServer::isSignedIn,
                        "Sign in to a Quantum Office server to administer it")
                .hide().keywords("admin administration users groups invites roles storage server status"));
        set.add(new OfficeCommand("file.submit", "File", "File", "Submit", FontImage.MATERIAL_SEND, a -> {
            com.codenameone.office.workflow.ApprovalsUi.Doc d = host.approvalDoc();
            if (d == null) {
                Ask.tell("Submit", "Open a document to submit it.");
            } else {
                com.codenameone.office.server.PrivacyUi.guard(d.id(), "submit", () -> {
                    try {
                        com.codenameone.office.workflow.ApprovalsUi.submit(d, d.file().getTitle() + ".cn1office",
                                "application/octet-stream", d.file().toBytes());
                    } catch (java.io.IOException err) {
                        Trouble.show("The file could not be exported", err);
                    }
                });
            }
        }).hide().keywords("submit webhook lms assignment hand in"));
        set.add(new OfficeCommand("file.close", "File", "File", "Close", FontImage.MATERIAL_CLOSE,
                a -> host.close()).hide());
        final CommandSet all = set;
        set.add(new OfficeCommand("tools.search", "Tools", "Tools", "Search commands", FontImage.MATERIAL_SEARCH,
                a -> TellMe.show(all)).hide().keywords("find command palette tell me"));
        set.add(new OfficeCommand("tools.macros", "Tools", "Tools", "Scripts...", FontImage.MATERIAL_CODE,
                a -> host.scripts()).hide().keywords("macros automation javascript python"));
        // a recording runs until the command is run again, then opens in the script editor
        // to be named, saved with the file and replayed
        set.add(new OfficeCommand("tools.recordMacro", "Tools", "Tools", "Record macro",
                FontImage.MATERIAL_FIBER_MANUAL_RECORD, a -> {
                    com.codenameone.office.edit.MacroRecorder r = com.codenameone.office.edit.MacroRecorder.recording();
                    if (r == null) {
                        com.codenameone.office.edit.MacroRecorder.setRecording(
                                com.codenameone.office.edit.MacroRecorder.commands(all));
                    } else {
                        host.scripts();
                    }
                }).on(() -> com.codenameone.office.edit.MacroRecorder.recording() != null).hide()
                .keywords("macro record actions stop recording"));
        set.add(new OfficeCommand("view.darkMode", "View", "Appearance", "Dark mode", FontImage.MATERIAL_DARK_MODE,
                a -> {
                    Appearance.setMode(Appearance.isDark() ? Appearance.LIGHT : Appearance.DARK);
                }).on(Appearance::isDark).hide().keywords("theme night light"));
    }

    /// The server id of the open document, or null when it is not on a server.
    private static String docId(Host host) {
        com.codenameone.office.workflow.ApprovalsUi.Doc d = host.approvalDoc();
        return d == null ? null : d.id();
    }

}
