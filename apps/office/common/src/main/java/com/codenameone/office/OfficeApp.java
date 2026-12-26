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

import com.codenameone.office.commands.Trouble;
import com.codename1.io.FileSystemStorage;
import com.codename1.printing.Printer;
import com.codename1.system.Lifecycle;
import com.codename1.ui.CN;
import com.codename1.ui.Command;
import com.codename1.ui.Dialog;
import com.codename1.ui.Display;
import com.codename1.ui.FontImage;
import com.codename1.ui.Form;
import com.codename1.ui.layouts.BorderLayout;
import com.codename1.wordprocessing.DocumentView;
import com.codenameone.office.edit.DocFormat;
import com.codenameone.office.edit.Embeds;
import com.codenameone.office.commands.CommandSet;
import com.codenameone.office.commands.HostCommands;
import com.codenameone.office.edit.Imports;
import com.codenameone.office.edit.SaveTarget;
import com.codenameone.office.edit.ToolStrips;
import com.codenameone.office.edit.PartEditor;
import com.codenameone.office.edit.PartEditors;
import com.codenameone.office.edit.MarkupExportWizard;
import com.codename1.wordprocessing.Document;
import com.codenameone.office.model.OfficeFile;
import com.codenameone.office.model.PartKind;
import com.codenameone.office.ai.AiPanel;
import com.codenameone.office.ai.AiSettings;
import com.codenameone.office.edit.EditorTools;
import com.codenameone.office.script.OfficeScripting;
import com.codenameone.office.script.ScriptConsole;
import com.codenameone.office.server.OfficeServer;
import com.codenameone.office.server.LiveEditing;
import com.codenameone.office.server.RelayTransport;
import com.codenameone.office.server.ServerStorageProvider;
import com.codenameone.office.server.PrivacyUi;
import com.codenameone.office.server.ShareDialog;
import com.codenameone.office.e2ee.DocumentCrypto;
import com.codenameone.office.storage.CloudAccounts;
import com.codenameone.office.storage.FileEntry;
import com.codenameone.office.storage.LocalStorageProvider;
import com.codenameone.office.storage.StorageProvider;
import com.codenameone.office.sync.CollabSession;
import com.codenameone.office.sync.OpLog;
import com.codenameone.office.ui.AppMenus;
import com.codenameone.office.ui.Appearance;
import com.codenameone.office.ui.CommentCommands;
import com.codenameone.office.ui.EditorShell;
import com.codenameone.office.ui.HomeScreen;
import com.codenameone.office.voice.VoiceControl;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/// Quantum Office: the file list and the editor shell.
public class OfficeApp extends Lifecycle implements com.codename1.system.URLCallback {
    private static final java.util.Random RANDOM = new java.util.Random();
    // made in runApp: the simulator constructs the main class before Codename One
    // starts, and local storage asks the platform for the app's home directory
    private StorageProvider storage;
    private final EditorTools.Current current = new EditorTools.Current();
    // how long after the last change an open file is written
    private static final int AUTOSAVE_DELAY = 1500;
    // the file open in an editor, written before the app goes to the background
    private OpenDoc openDoc;

    /// Where File > Export To asks for a place to write the export: the platform's save
    /// dialog. A journey test answers it in place of the native dialog the simulator would open.
    interface SaveDialogs {
        void show(com.codename1.io.filechooser.SaveFileRequest req,
                com.codename1.util.SuccessCallback<com.codename1.io.filechooser.FileDialogResult> done);
    }

    static SaveDialogs saveDialogs = (req, done) -> Display.getInstance().showSaveDialog(req, done);
    private final List<com.codename1.ai.Tool> tools = EditorTools.create(current, this::openPath);

    // the tools above, as the desktop MCP server offers them
    List<com.codename1.ai.Tool> agentTools() {
        return tools;
    }
    // documents Finder (or another app) asks this one to open, cold launch and warm
    private final ExternalOpens externalOpens = new ExternalOpens(this::openPath);

    /// A URL the platform asks the app to handle: a document opened from Finder or
    /// with `open -a` arrives here as a `file://` URL. Called off the EDT on some
    /// ports, so the open itself is moved onto it.
    @Override
    public boolean shouldApplicationHandleURL(final String url, String caller) {
        if (ExternalOpens.toPath(url) == null) {
            return false;
        }
        CN.callSerially(() -> externalOpens.deliver(url));
        return true;
    }

    /// Installs the tooltip manager on a desktop, where a pointer hovers; a touch screen has
    /// no hover and shows the names in the command search instead.
    static void enableTooltips() {
        if (CN.isDesktop()) {
            com.codename1.ui.TooltipManager.enableTooltips();
        }
    }

    /// Installs crash protection and logs an exception the EDT did not handle and carries on,
    /// in place of Codename One's "An internal application error occurred" dialog. Opening a
    /// deck once ended in that dialog naming a NullPointerException; whatever goes wrong
    /// while a document is open, the document stays open and the trace goes to the log,
    /// where it can be read.
    ///
    /// `Lifecycle.init` calls this, never `start`, as `CrashProtection.install` asks. The
    /// crash reporter `CrashReports.install` registers runs before this handler on every
    /// EDT exception (see `Display`), so a crash consumed here is still captured -- stored,
    /// and uploaded only once the person agreed. The handler does not capture it again.
    /// Reports from a local build are dropped by the cloud endpoint, which accepts only
    /// builds the Codename One cloud build server made for a Pro account.
    @Override
    protected void bindCrashProtection() {
        com.codenameone.office.crash.CrashReports.install(this::crashSecrets, this::crashBanner);
        bindEdtHandler();
    }

    // one handler for the process, however many times a test builds the app
    private static boolean edtHandlerBound;

    private static void bindEdtHandler() {
        if (edtHandlerBound) {
            return;
        }
        edtHandlerBound = true;
        Display.getInstance().addEdtErrorHandler(e -> {
            Object err = e.getSource();
            if (err instanceof Throwable) {
                com.codename1.io.Log.e((Throwable) err);
                // a journey run (CN1_OFFICE_JOURNEY) counts it as a failure
                Journey.uncaught((Throwable) err);
            }
            e.consume();
        });
    }

    // what a crash report must not carry, read when the report is scrubbed
    private void crashSecrets(List<String> out) {
        OpenDoc d = openDoc;
        if (d != null && d.shell != null) {
            out.add(d.shell.getTitle());
        }
        out.add(OfficeServer.user());
        // a server named without its scheme, as a failed connection names it
        out.add(com.codenameone.office.crash.OfficeCrashScrubber.hostOf(OfficeServer.socketUrl()));
        out.add(com.codenameone.office.crash.OfficeCrashScrubber.hostOf(OfficeServer.hostedServer()));
        out.add(CN.getProperty("user.name", null));
    }

    // the crash banner goes where the tour banner does while an editor is open
    private boolean crashBanner(com.codename1.ui.Component banner) {
        OpenDoc d = openDoc;
        if (d == null || d.shell == null) {
            return false;
        }
        d.shell.setBanner(banner);
        return true;
    }

    @Override
    public void start() {
        com.codenameone.office.server.SupportChat.signInWith(() -> useStorage(SERVER));
        // coming back from the background: the administrator may have changed the
        // policy meanwhile, so fetch it again (a first start fetches it on restore)
        boolean resuming = CN.getCurrentForm() != null;
        if (!resuming) {
            // on a sandboxed Mac, recent files and connected synced folders are readable again
            // only once their grants are resolved; before anything lists or opens a file
            com.codename1.io.FileAccessGrants.restore();
            // a clip file a slide show played, or a spool a save wrote, that a crash or a kill
            // left behind
            com.codenameone.office.edit.SealedSpool.sweep();
            // clips a shared deck fetched in a session the app never closed
            com.codenameone.office.sync.ClipBlobs.sweepCache();
            // the search key lives in the keychain, which may prompt: fetch it off the EDT
            // now so a save never waits on it
            com.codenameone.office.search.LocalSearch.get().warmUp();
        }
        super.start();
        if (resuming) {
            OfficeServer.refreshPolicy();
            // back from the background on the server's files: a device that signed in
            // meanwhile is asked about now, as its page told the person, not at the next look
            final Form shown = CN.getCurrentForm();
            if (shown != null && shown == homeForm && storage instanceof ServerStorageProvider) { //NOPMD CompareObjectsWithEquals - the file list itself
                final ServerStorageProvider p = (ServerStorageProvider) storage;
                CN.callSerially(() -> askAboutWaitingDevice(shown, p));
            }
        }
    }

    @Override
    public void stop() {
        // the app may be killed in the background: what was typed is written now
        if (openDoc != null && openDoc.edited) {
            openDoc.autosaveNow();
        }
        super.stop();
    }

    @Override
    public void destroy() {
        com.codenameone.office.edit.SealedSpool.sweep();
        super.destroy();
    }

    // see runApp: consumed when the person cancels quitting over unsaved changes
    private final com.codename1.ui.events.ActionListener exitGate = e -> {
        // logged: a quit that silently does nothing is otherwise impossible to diagnose
        com.codename1.io.Log.p("Quit requested; open file: " + (openDoc != null), com.codename1.io.Log.INFO);
        if (!mayExit()) {
            com.codename1.io.Log.p("Quit declined by the open file", com.codename1.io.Log.INFO);
            e.consume();
        }
    };

    /// Whether the app may quit now: the open file's unsaved changes are saved, or the
    /// person chose not to keep them. False when they chose Cancel.
    /// Closes the open file as File > Close (Cmd-W) does: asking first about unsaved changes.
    void closeOpenFile() {
        if (openDoc != null) {
            openDoc.close();
        }
    }

    // The name of a file in the app's home whose content is a port number. Only a
    // development build reads it: the app then serves its own MCP on that loopback port,
    // so an agent can read and drive a phone or simulator build the way it drives the
    // desktop simulator. Nothing writes it; a person who wants this puts it there (on the
    // iOS simulator, in the app's data container).
    static final String AGENT_PORT_FILE = "office-agent-port";

    private static void startAgentPort() {
        if (!Display.getInstance().isDebuggableBuild() || CN.isDesktop()) {
            // a desktop build has the MCP menu and cn1:agent for this
            return;
        }
        FileSystemStorage fs = FileSystemStorage.getInstance();
        String path = fs.getAppHomePath() + AGENT_PORT_FILE;
        if (!fs.exists(path)) {
            return;
        }
        try {
            java.io.InputStream in = fs.openInputStream(path);
            byte[] text;
            try {
                text = com.codename1.io.Util.readInputStream(in);
            } finally {
                in.close();
            }
            int port = Integer.parseInt(new String(text, "UTF-8").trim());
            com.codename1.mcp.MCP.startSocketServer(port);
            com.codename1.io.Log.p("Agent MCP on loopback port " + port, com.codename1.io.Log.INFO);
        } catch (IOException | NumberFormatException ex) {
            com.codename1.io.Log.e(ex);
        }
    }

    // final: the exit gate built in the constructor calls it
    final boolean mayExit() {
        OpenDoc d = openDoc;
        if (d == null) {
            return true;
        }
        if (d.writing) {
            // a quit while a save is on its way quits once it is done, asking then
            d.exitAfterWrite = true;
            return false;
        }
        if (d.asksBeforeLeaving()) {
            // the window's close button closed the window before the app was asked: it comes
            // back for the question
            Display.getInstance().restoreMinimizedApplication();
        }
        return d.flush();
    }

    @Override
    public void runApp() {
        remember(this);
        // the tool rows are icons: every tool carries its name as a tooltip, which core shows
        // only once a tooltip manager is installed - nothing installed one, so none ever showed
        enableTooltips();
        // a large workbook opens when there is memory for it, not at core's fixed million
        PartEditors.sizeCellLimit();
        startAgentPort();
        // the window's close button, Cmd-Q, the Dock's Quit and the app menu's Quit all ask
        // here first: an open file with unsaved changes gets Save / Don't Save / Cancel
        Display.getInstance().removeExitRequestListener(exitGate);
        Display.getInstance().addExitRequestListener(exitGate);
        // a document that launched the app; consumed so a later start does not reopen it
        String launchArg = CN.getProperty("AppArg", null);
        if (ExternalOpens.toPath(launchArg) != null) {
            externalOpens.launch(launchArg);
            CN.setProperty("AppArg", null);
        }
        fitWindow();
        storage = new LocalStorageProvider();
        Appearance.apply();
        com.codenameone.office.ui.OfficePreferences.install();
        // Settings, Accounts, "Where documents live..." opens the same server connection
        com.codenameone.office.ui.CloudOnboarding.setOpener(this::connectToServer);
        com.codenameone.office.ui.CloudOnboarding.setDriveOpener(this::useStorage);
        // signed out, or the account deleted: back to the files on this device
        com.codenameone.office.server.AccountUi.setAfterLeaving(() -> useStorage("local"));
        // "Free up space" on the storage pages: the file list, and the server's trash
        com.codenameone.office.server.StoragePage.setConnectFlow(
                com.codenameone.office.server.StorageConnect::start);
        com.codenameone.office.server.StoragePage.setPlaces(this::showFiles, () -> {
            if (storage instanceof ServerStorageProvider) {
                showTrashOf((ServerStorageProvider) storage);
            } else {
                showFiles();
            }
        });
        // the server stopped accepting this device's sign-in: say so and offer it again
        OfficeServer.setOnRefused(this::signInEnded);
        // prompts open over the editor like the menus do, in the app's own look, rather
        // than as separate desktop windows styled apart from everything else
        Dialog.setDefaultNativeWindowMode(false);
        // the same tools the assistant uses, offered to an agent on the desktop through
        // the app's MCP server; mobile and web reach them through the backend instead
        for (com.codename1.ai.Tool t : tools) {
            com.codename1.mcp.MCP.addTool(t);
        }
        // an install with no server is governed by its signed IT policy file, if any; a
        // server's policy replaces it once signed in
        final String policyNote = com.codenameone.office.server.LocalPolicy.applyInstalled();
        if (policyNote != null) {
            CN.callSerially(() -> com.codename1.components.ToastBar.showErrorMessage(policyNote));
        }
        String chosen = com.codename1.io.Preferences.get("office.storage", "local");
        CloudAccounts acct = account(chosen);
        if (acct != null && acct.isConfigured() && acct.isSignedIn()) {
            storage = acct.provider();
        }
        com.codenameone.office.storage.SyncedFolderProvider synced = syncedProvider(chosen);
        if (synced != null) {
            storage = synced;
        } else if (com.codenameone.office.storage.SyncedFolders.needsGrant()
                && com.codenameone.office.storage.SyncedFolders.serviceOfKey(chosen) != null) {
            // the folder chosen last time is out of reach until it is picked again: say so
            // and guide the pick, rather than show this Mac's files as if Dropbox were empty
            final String service = com.codenameone.office.storage.SyncedFolders.serviceOfKey(chosen);
            CN.callSerially(() -> com.codenameone.office.ui.ConnectDrive.showReconnect(service, this::useStorage));
        }
        if (!OfficeServer.isKnown()) {
            // the app is connected to its default server without anyone choosing it (the
            // server that served the page, the one the build names, or the default), and is
            // offered as Server among the places; Connect to Server remains for any other.
            // Nothing answering there leaves the app as it was, with nothing to dismiss
            OfficeServer.connect(OfficeServer.defaultServer(), () -> {
                if (homeForm != null && CN.getCurrentForm() == homeForm) { //NOPMD CompareObjectsWithEquals
                    showFiles();
                }
            }, (status, message) -> {
            });
        }
        if (!SERVER.equals(chosen) && OfficeServer.isKnown()) {
            // files kept elsewhere, and a sign-in kept from last time: picked up, so the
            // places say who this device is signed in as and the server's files open at once
            OfficeServer.restore(signedIn -> {
                if (signedIn.booleanValue() && homeForm != null && CN.getCurrentForm() == homeForm) { //NOPMD CompareObjectsWithEquals
                    showFiles();
                }
            });
        }
        if (SERVER.equals(chosen) && OfficeServer.isKnown()) {
            final int refusalsBefore = refusals;
            OfficeServer.restore(signedIn -> {
                Runnable home = () -> homeAfterRestore(refusalsBefore);
                if (signedIn.booleanValue()) {
                    storage = new ServerStorageProvider();
                    // a device still waiting for approval, or one another device waits on, is
                    // asked the moment the app is back, before the files
                    setUpDevice(home);
                } else {
                    home.run();
                }
            });
            return;
        }
        showFiles();
        externalOpens.ready();
        // a scripted journey (CN1_OFFICE_JOURNEY names its script) drives the app instead of a
        // person; it must not be interrupted by the default-app question
        if (Journey.startIfAsked(this)) {
            return;
        }
        // a desktop asks once to open the office formats, after the first form has settled;
        // Default App in the Office menu offers it again whenever the person wants
        DefaultApps.offerWhenShown(CN.getCurrentForm());
    }

    // ---- read by Journey, the scripted user journey, and by the end-to-end collaboration
    // client (e2e-tests); nothing else calls these ----

    // the app that runApp started last, for a screen tour that has no other way to reach it
    private static OfficeApp running;

    private static void remember(OfficeApp app) {
        running = app;
    }

    static OfficeApp journeyRunning() {
        return running;
    }

    // the assistant, as the editor's Assistant entry opens it, over the current form
    void journeyAssistant() {
        new AiPanel(tools).show(CN.getCurrentForm());
    }

    EditorShell journeyShell() {
        return openDoc == null ? null : openDoc.shell;
    }

    CommandSet journeyCommands() {
        return openDoc == null ? null : openDoc.commands;
    }

    PartEditor journeyEditor() {
        return openDoc == null ? null : openDoc.editor;
    }

    String journeyTitle() {
        return openDoc == null ? null : openDoc.file.getTitle();
    }

    String journeyLocalPath() {
        return openDoc == null ? null : openDoc.localPath();
    }

    List<String> journeyRecent() {
        return deviceStorage().recentPaths();
    }

    LiveEditing journeyLive() {
        return openDoc == null ? null : openDoc.live;
    }

    RelayTransport journeyRelay() {
        return openDoc == null ? null : openDoc.relay;
    }

    CollabSession journeySession() {
        return openDoc == null ? null : openDoc.session[0];
    }

    private static final String SERVER = "server";
    // the file list as last shown, refreshed when the default server answers while it is up
    private Form homeForm;

    /// A phone's or a tablet's way out of a document and back to the file list: an arrow at
    /// the start of the title bar and Android's Back, both closing the file as Close does.
    /// Back alone left an iPhone, which has no Back key, inside the document with its only way
    /// out a Close under File in the side menu. With no back command at all, Android's Back put
    /// the whole app away from inside a document. Not on a desktop: there Escape is the back
    /// key, and it must not close the file.
    static void closeOnBack(Form f, Runnable close) {
        f.getToolbar().setBackCommand(Command.create("Close", null, e -> close.run()),
                com.codename1.ui.Toolbar.BackCommandPolicy.AS_ARROW);
    }

    // a desktop window big enough for a page and its tools; a window the person made
    // bigger stays as it is, and devices have no window to size
    private static void fitWindow() {
        if (!CN.isDesktop()) {
            return;
        }
        com.codename1.ui.geom.Dimension screen = CN.getDesktopSize();
        com.codename1.ui.geom.Rectangle now = CN.getWindowBounds();
        if (screen == null || now == null) {
            return;
        }
        int w = screen.getWidth() * 78 / 100;
        int h = screen.getHeight() * 86 / 100;
        if (now.getWidth() < w || now.getHeight() < h) {
            CN.setWindowSize(Math.max(w, now.getWidth()), Math.max(h, now.getHeight()));
        }
    }

    // the guided choice: this device, an organization's server or the hosted one, each
    // explained, with the address tested before sign-in is asked for
    void connectToServer() {
        final Form back = CN.getCurrentForm();
        com.codenameone.office.ui.CloudOnboarding.show(new com.codenameone.office.ui.CloudOnboarding.Listener() {
            @Override
            public void localOnly() {
                useStorage("local");
            }

            @Override
            public void connected() {
                if (back != null) {
                    back.showBack();
                }
                signInToServer();
            }

            @Override
            public void cloudDrive(String key) {
                useStorage(key);
            }
        });
    }

    void signInToServer() {
        signInToServer(null);
    }

    // `after` runs once signed in, in place of opening the server's files: a sign-in that ended
    // under an open document carries on where it was. Sign-in and account creation are pages
    // of their own (SignInForm), the same on every platform.
    private void signInToServer(final Runnable after) {
        final Form previous = CN.getCurrentForm();
        com.codenameone.office.ui.SignInForm.show(null, new com.codenameone.office.ui.SignInForm.Listener() {
            @Override
            public ServerStorageProvider accepted() {
                if (after == null) {
                    storage = new ServerStorageProvider();
                    com.codename1.io.Preferences.set("office.storage", SERVER);
                }
                return storage instanceof ServerStorageProvider ? (ServerStorageProvider) storage : null;
            }

            @Override
            public void proceed() {
                if (after == null) {
                    setUpDevice(() -> showFiles());
                    return;
                }
                // back where the sign-in was asked for: an open document, or the places --
                // after this device's step, which is a page of its own and does not wait
                setUpDevice(() -> {
                    if (previous != null) {
                        previous.showBack();
                    }
                    after.run();
                });
            }
        });
    }

    // The account row at the top of the places. Signed out it is the way in (a sign-in this
    // device kept is picked up before a password is asked for); signed in it says who you are
    // on which server, and is where you sign out.
    private void accountChosen() {
        if (!OfficeServer.isSignedIn()) {
            useStorage(SERVER);
            return;
        }
        com.codenameone.office.server.AccountPage.build(OfficeServer.accountName(), OfficeServer.name(),
                storage instanceof ServerStorageProvider ? null : () -> useStorage(SERVER),
                com.codenameone.office.server.StoragePage::show,
                com.codenameone.office.server.AccountUi::signOut).show();
    }

    // the places once a kept sign-in was picked up at start and this device's step is done. A
    // refusal on the way (a server that was reset answers this device's step with 401) has
    // already shown the sign-in page, or this device's files: the list must not cover them.
    // Found on the phone, where "Sign in" on "Signed out" showed the page and the files
    // replaced it a moment later, when this device's step finished
    private void homeAfterRestore(int refusalsBefore) {
        if (refusals == refusalsBefore) {
            showFiles();
            externalOpens.ready();
            DefaultApps.offerWhenShown(CN.getCurrentForm());
        } else {
            // a file opened from outside still opens; the default-app question waits for a start
            // that is not interrupted by a sign-in
            externalOpens.ready();
        }
    }

    // how many times the server refused this device's sign-in since the app started
    private int refusals;

    // the server refused this device's sign-in (it expired or was revoked): the app shows itself
    // signed out and offers the sign-in, rather than failing every save with the account on show
    private void signInEnded() {
        refusals++;
        String server = OfficeServer.name();
        final OpenDoc d = openDoc;
        final boolean onServer = storage instanceof ServerStorageProvider;
        boolean again = com.codenameone.office.commands.Ask.confirm(
                "Signed out of " + (server == null ? "the server" : server),
                "The server no longer accepts this device's sign-in. Sign in again to keep your files"
                + " in sync and edit with others.", "Sign in");
        if (again) {
            // an open document stays open; a list of files elsewhere stays where it was
            signInToServer(d != null ? () -> { } : onServer ? null : this::showHomeAgain);
        } else if (d == null && onServer) {
            useStorage("local");
        } else {
            showHomeAgain();
        }
    }

    // the places again, when they are on show: the account row says who is signed in
    private void showHomeAgain() {
        if (homeForm != null && CN.getCurrentForm() == homeForm) { //NOPMD CompareObjectsWithEquals
            showFiles();
        }
    }

    // after sign-in: a new device shows its code and waits, a trusted one approves
    // a device that waits, the account's first device shows its recovery key once;
    // `then` runs when that is done, or at once when there is nothing to do
    private void setUpDevice(Runnable then) {
        if (storage instanceof ServerStorageProvider) {
            com.codenameone.office.ui.DeviceSetupForm.show((ServerStorageProvider) storage, then);
        } else {
            then.run();
        }
    }

    private static CloudAccounts account(String key) {
        if ("microsoft".equals(key)) {
            return CloudAccounts.microsoft();
        }
        return null;
    }

    // the synced folder a place key names, while it is still on this device
    private static com.codenameone.office.storage.SyncedFolderProvider syncedProvider(String key) {
        if (key == null || !key.startsWith(com.codenameone.office.storage.SyncedFolders.KEY_PREFIX)) {
            return null;
        }
        for (com.codenameone.office.storage.SyncedFolders.Folder f
                : com.codenameone.office.storage.SyncedFolders.detect()) {
            if (f.getKey().equals(key)) {
                return new com.codenameone.office.storage.SyncedFolderProvider(f);
            }
        }
        return null;
    }

    /// Switches the file list to another place, signing in first when it needs it.
    private void useStorage(final String key) {
        com.codenameone.office.storage.SyncedFolderProvider synced = syncedProvider(key);
        if (synced != null) {
            storage = synced;
            com.codename1.io.Preferences.set("office.storage", key);
            showFiles();
            return;
        }
        if (SERVER.equals(key)) {
            if (OfficeServer.isSignedIn()) {
                storage = new ServerStorageProvider();
                com.codename1.io.Preferences.set("office.storage", SERVER);
                showFiles();
            } else if (OfficeServer.isKnown()) {
                // a server the app is already connected to (its default one, or one chosen
                // before) asks only for the sign-in, after picking up any tokens it kept
                OfficeServer.restore(signedIn -> {
                    if (signedIn.booleanValue()) {
                        storage = new ServerStorageProvider();
                        com.codename1.io.Preferences.set("office.storage", SERVER);
                        showFiles();
                    } else {
                        signInToServer();
                    }
                });
            } else {
                connectToServer();
            }
            return;
        }
        if (com.codenameone.office.ui.CloudLocations.GOOGLE.equals(key)) {
            // Google Drive is Drive for desktop's folder, which is a place of its own once it
            // exists; until then this entry walks through installing it and watches for it
            com.codenameone.office.ui.ConnectDrive.showGoogleDesktop(this::useSyncedGoogle);
            return;
        }
        if (com.codenameone.office.ui.CloudLocations.ADD_ACCOUNT.equals(key)) {
            addAccount();
            return;
        }
        if (com.codenameone.office.ui.CloudLocations.CONNECT_FOLDER.equals(key)) {
            // a sandboxed Mac: a synced folder is connected once with a guided pick
            com.codenameone.office.ui.ConnectDrive.showSyncedFolders(this::useStorage);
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
        if (acct.isConfigured() && acct.isSignedIn()) {
            switched.run();
        } else {
            // never a dead end: the browser with a waiting screen when this copy has a client
            // id, else a guide that registers the person's own, then the browser
            com.codenameone.office.ui.ConnectDrive.show(acct, switched);
        }
    }

    // Drive for desktop's folder, once the guide found it: its first place becomes the storage
    private void useSyncedGoogle() {
        for (com.codenameone.office.storage.SyncedFolders.Folder f
                : com.codenameone.office.storage.SyncedFolders.detect()) {
            if (com.codenameone.office.storage.SyncedFolders.GOOGLE.equals(f.getService())) {
                useStorage(f.getKey());
                return;
            }
        }
        showFiles();
    }

    // a synced folder changed by another app -- the service's own, syncing -- lists again;
    // the file names and sizes are compared, since the Mac ports report no modified times
    private void watch(final Form f, final com.codenameone.office.storage.SyncedFolderProvider p) {
        final String[] last = {p.signature()};
        com.codename1.ui.util.UITimer.timer(3000, true, f, () -> {
            if (storage != p || CN.getCurrentForm() != f) { //NOPMD CompareObjectsWithEquals - the same provider and form still showing
                return;
            }
            String now = p.signature();
            if (!now.equals(last[0])) {
                last[0] = now;
                showFiles();
            }
        });
    }

    // how often the server's file list looks for a device of the account waiting for approval
    private static final int DEVICE_CHECK_MILLIS = 10000;
    private boolean checkingDevices;

    // while the server's files are on show, a device of the account that signs in meanwhile
    // is asked about here. Its page says to open the app on a device already signed in, and
    // on a desktop, or a phone that kept the app, that app is open already: the step a start
    // takes would not come before the next start.
    private void watchDevices(final Form f, final ServerStorageProvider p) {
        com.codename1.ui.util.UITimer.timer(DEVICE_CHECK_MILLIS, true, f,
                () -> CN.callSerially(() -> askAboutWaitingDevice(f, p)));
    }

    private void askAboutWaitingDevice(Form f, ServerStorageProvider p) {
        if (checkingDevices || storage != p || CN.getCurrentForm() != f || !OfficeServer.isSignedIn()) { //NOPMD CompareObjectsWithEquals - the same provider and form still showing
            return;
        }
        checkingDevices = true;
        String code;
        try {
            code = p.pendingDeviceCode();
        } catch (IOException e) {
            // offline for now; the next look asks again
            code = null;
        } finally {
            checkingDevices = false;
        }
        // the look waited on the server: the list may have been left meanwhile
        // one already asked about -- by the start's own step too -- and left undecided waits
        // for the next start rather than being asked about every few seconds
        if (code == null || com.codenameone.office.ui.DeviceSetupForm.wasAsked(code) || storage != p || CN.getCurrentForm() != f) { //NOPMD CompareObjectsWithEquals - the same provider and form still showing
            return;
        }
        com.codenameone.office.ui.DeviceSetupForm.askToApprove(p, code, this::showFiles);
    }

    // a Google Docs, Sheets or Slides shortcut (Drive for desktop's .gdoc and the like): the
    // document lives online in Google's format, so the sheet says so and opens it in the
    // person's own browser
    private void openGoogleNative(FileEntry fe, com.codenameone.office.storage.SyncedFolderProvider.GoogleNativeFile g) {
        com.codenameone.office.ui.GoogleFormatSheet.show(fe == null ? null : fe.getTitle(), g);
    }

    // the sidebar's Add Account: the services a person can keep files in, each signing in
    private void addAccount() {
        Command google = new Command("Google Drive");
        Command onedrive = new Command("OneDrive");
        Command server = new Command("Quantum Office server");
        Command cancel = new Command("Cancel");
        // a page the server served is already on it, so the server is not another place to add
        Command[] offered = OfficeServer.servesThisPage() ? new Command[]{google, onedrive, cancel}
                : new Command[]{google, onedrive, server, cancel};
        Command picked = Dialog.show("Add Account", "Open and save files in another place. "
                + "Google Drive works through its Drive for desktop folder; OneDrive holds Office 365 files.",
                offered);
        if (picked == google) { //NOPMD CompareObjectsWithEquals - the dialog answers with the command instance
            useStorage(com.codenameone.office.ui.CloudLocations.GOOGLE);
        } else if (picked == onedrive) { //NOPMD CompareObjectsWithEquals - the dialog answers with the command instance
            useStorage(com.codenameone.office.ui.CloudLocations.MICROSOFT);
        } else if (picked == server) { //NOPMD CompareObjectsWithEquals - the dialog answers with the command instance
            connectToServer();
        }
    }

    // opens a file of a place's list in its editor; an office file is saved back to itself
    /// Opens the listed file whose id ends with `idSuffix` as choosing it in the file browser
    /// does. For the native journey (`Journey`), which cannot click.
    ///
    /// #### Parameters
    ///
    /// - `idSuffix`: the end of the file's id, a path for a synced folder
    ///
    /// #### Returns
    ///
    /// whether the current storage lists such a file
    boolean openFromBrowser(String idSuffix) {
        StorageProvider sp = storage;
        try {
            for (FileEntry fe : sp.list()) {
                if (fe.getId().endsWith(idSuffix)) {
                    openEntry(sp, fe);
                    return true;
                }
            }
        } catch (IOException ex) {
            com.codename1.io.Log.e(ex);
        }
        return false;
    }

    private void openEntry(StorageProvider sp, FileEntry fe) {
        try {
            String ext = fe.getFormat();
            if (sp instanceof com.codenameone.office.storage.SyncedFolderProvider
                    && com.codenameone.office.storage.SyncedFolderProvider.isGoogleNative(ext)) {
                sp.load(fe.getId());
            }
            // a deck in a file on this device opens with its clips left in that file
            String local = ext == null ? null : sp.localPath(fe.getId());
            OfficeFile deck = local == null ? null : Imports.readDeck(local);
            if (deck == null && local == null && ("pptx".equalsIgnoreCase(ext) || "odp".equalsIgnoreCase(ext))
                    && sp instanceof com.codenameone.office.storage.CloudProvider) {
                // a cloud deck streams to a cache file and opens from there, so a deck of
                // large clips is never a byte[]
                String cached = ((com.codenameone.office.storage.CloudProvider) sp)
                        .loadToFile(fe.getId(), ext);
                deck = cached == null ? null : Imports.readDeck(cached);
            }
            if (deck != null) {
                SaveTarget back = new SaveTarget(sp, fe.getId(), PartKind.DECK, ext);
                targets.put(deck, back);
                open(null, deck);
                return;
            }
            byte[] data = sp.load(fe.getId());
            if (ext == null) {
                open(fe.getId(), Imports.unlock(data));
            } else {
                // a Word, Excel or other office file is saved back to itself, in its format
                OfficeFile opened = Imports.read(fe.getTitle() + "." + ext, data);
                SaveTarget back = new SaveTarget(sp, fe.getId(), opened.getRoot().getKind(), ext);
                back.setApprovals(opened);
                if (opened.getPassword() == null) {
                    back.setSource(data);
                }
                targets.put(opened, back);
                open(null, opened);
            }
        } catch (com.codenameone.office.storage.SyncedFolderProvider.GoogleNativeFile g) {
            openGoogleNative(fe, g);
        } catch (IOException ex) {
            Trouble.show("Cannot open", ex);
        }
    }

    // the server among the places: by the name it gives itself, or just Server when that is
    // the product's own name (a place called Quantum Office in Quantum Office says nothing);
    // Connect to server only while there is none, not even the default one
    static String serverPlaceName() {
        if (!OfficeServer.isKnown()) {
            return "Connect to server";
        }
        String name = OfficeServer.name();
        if (name == null || name.trim().length() == 0 || "Quantum Office".equals(name.trim())) {
            return "Server";
        }
        return name.trim();
    }

    private static void afterSideMenu(Form f, Runnable r) {
        com.codename1.ui.Toolbar tb = f.getToolbar();
        if (tb != null && tb.isSideMenuShowing()) {
            tb.closeSideMenu(r);
        } else {
            r.run();
        }
    }

    /// Shows the file list.
    void showFiles() {
        Form f = new Form("Quantum Office", new BorderLayout());
        List<HomeScreen.Place> places = new ArrayList<HomeScreen.Place>();
        places.add(new HomeScreen.Place("local", "This device", FontImage.MATERIAL_LAPTOP_MAC));
        // signed out, the server says what it takes to reach it, as the clouds do
        places.add(new HomeScreen.Place(SERVER, OfficeServer.isKnown() && !OfficeServer.isSignedIn()
                ? serverPlaceName() + " (sign in)" : serverPlaceName(), FontImage.MATERIAL_DNS));
        // always offered, configured or not: hidden until a deployment set a client id, the
        // clouds were a feature nobody could find; an unconfigured one says how to set it up
        places.addAll(com.codenameone.office.ui.CloudLocations.places(
                CloudAccounts.microsoft().isSignedIn(), com.codenameone.office.storage.SyncedFolders.detect()));
        List<FileEntry> files = null;
        String error = null;
        final Form shownBefore = CN.getCurrentForm();
        try {
            files = storage.list();
        } catch (IOException ex) {
            error = Trouble.explain(ex);
        }
        if (CN.getCurrentForm() != shownBefore) { //NOPMD CompareObjectsWithEquals - the form on show
            // the list waits on the server with the event queue running, and something showed
            // a page meanwhile: a refused sign-in's "Sign in" page, a list of its own. It stays;
            // this list, often only "Cannot list files", covered it on the phone
            return;
        }
        String key = storage instanceof LocalStorageProvider ? "local"
                : com.codename1.io.Preferences.get("office.storage", "local");
        if (storage instanceof com.codenameone.office.storage.SyncedFolderProvider) {
            watch(f, (com.codenameone.office.storage.SyncedFolderProvider) storage);
        }
        if (storage instanceof ServerStorageProvider) {
            watchDevices(f, (ServerStorageProvider) storage);
        }
        if (storage instanceof ServerStorageProvider && ((ServerStorageProvider) storage).keysPending()) {
            // until this device's keys come, the list shows a new file kept on the device and
            // an encrypted title it cannot open yet; it is shown again with what they open
            final ServerStorageProvider p = (ServerStorageProvider) storage;
            p.whenKeysReady(() -> {
                if (storage == p && CN.getCurrentForm() == f) { //NOPMD CompareObjectsWithEquals - the same provider and form still showing
                    showFiles();
                }
            });
        }
        HomeScreen.build(f, new HomeScreen.Host() {
            @Override
            public void create(PartKind kind) {
                newFile(kind);
            }

            @Override
            public void searchContents(String query) {
                com.codenameone.office.search.SearchView.show(query, hit -> {
                    open(new FileEntry(hit.getDocumentId(), hit.getTitle(), 0));
                    // land on the passage, not the top of the file
                    OpenDoc d = openDoc;
                    if (d != null && (hit.getDocumentId().equals(d.fileId[0])
                            || d.target != null && hit.getDocumentId().equals(d.target.getId()))) {
                        d.editor.reveal(hit.getField(), hit.getLocation(), hit.getText());
                    }
                });
            }

            @Override
            public void open(FileEntry fe) {
                openEntry(storage, fe);
            }

            @Override
            public void useStorage(String k) {
                // a narrow window picks the place in the side menu: it closes before a sign-in
                // or a guide opens, not left open behind it
                afterSideMenu(f, () -> OfficeApp.this.useStorage(k));
            }

            @Override
            public String signedInAs() {
                return OfficeServer.accountName();
            }

            @Override
            public void account() {
                afterSideMenu(f, OfficeApp.this::accountChosen);
            }

            @Override
            public void openFile() {
                OfficeApp.this.openFile();
            }

            @Override
            public void delete(FileEntry fe) {
                String note = storage instanceof ServerStorageProvider
                        ? "Move \"" + fe.getTitle() + "\" to the trash?"
                        : "Delete \"" + fe.getTitle() + "\" from this device? This cannot be undone.";
                if (!Dialog.show("Delete", note, "Delete", "Cancel")) {
                    return;
                }
                try {
                    // the provider also drops the file from the private search index
                    storage.delete(fe.getId());
                    if (storage instanceof ServerStorageProvider) {
                        // its space is free now: whatever waited for room tries again
                        com.codenameone.office.server.StorageSpace.freed();
                    }
                } catch (IOException ex) {
                    Trouble.show("Cannot delete", ex);
                }
                showFiles();
            }

            @Override
            public boolean hasTrash() {
                return storage instanceof ServerStorageProvider;
            }

            @Override
            public void showTrash() {
                showTrashOf((ServerStorageProvider) storage);
            }

            @Override
            public void retry() {
                showFiles();
            }
        }, places, key, storage.getName(), files, error);
        AppMenus m = new AppMenus();
        appMenu(m, f);
        fileMenu(m, null);
        m.menu("Edit")
                .system("Cut", Command.DESKTOP_ROLE_CUT, 'x', AppMenus.CMD, null)
                .system("Copy", Command.DESKTOP_ROLE_COPY, 'c', AppMenus.CMD, null)
                .system("Paste", Command.DESKTOP_ROLE_PASTE, 'v', AppMenus.CMD, null);
        viewMenu(m, null);
        windowMenu(m);
        helpMenu(m, null, f, null);
        m.install(f);
        // a desktop window dragged narrower than a phone's width (or wider again) gets the
        // other layout: built wide, the sidebar kept its 44mm and left the files a sliver
        final boolean builtNarrow = HomeScreen.isNarrow();
        f.addSizeChangedListener(e -> {
            if (HomeScreen.isNarrow() != builtNarrow && CN.getCurrentForm() == f) { //NOPMD CompareObjectsWithEquals
                CN.callSerially(this::showFiles);
            }
        });
        homeForm = f;
        f.show();
        // a sign-in started from Help > Contact Us goes back to the chat
        com.codenameone.office.server.SupportChat.resumeAfterSignIn();
    }

    // the open file's macros and signatures, where a sheet app finds its submit macro
    static final class FileMacros implements com.codenameone.office.edit.SheetApps.MacroSource {
        private final OfficeFile file;

        FileMacros(OfficeFile file) {
            this.file = file;
        }

        @Override
        public String source(String name) {
            return file.getMacros().get(name);
        }

        @Override
        public String signature(String name) {
            return file.getMacroSignature(name);
        }
    }

    /// Shows a server's trash; restoring a file refreshes it.
    void showTrashOf(final ServerStorageProvider server) {
        List<FileEntry> trashed;
        try {
            trashed = server.trash();
        } catch (IOException ex) {
            Trouble.show("Cannot list the trash", ex);
            return;
        }
        com.codenameone.office.ui.TrashView.show(trashed, fe -> {
            try {
                server.restore(fe.getId());
            } catch (com.codenameone.office.server.StorageFullException full) {
                // restoring takes space the account does not have: the guide, every time
                com.codenameone.office.server.StoragePage.full(full.getFull(), false).show();
                return;
            } catch (IOException ex) {
                Trouble.show("Cannot restore", ex);
            }
            showTrashOf(server);
        }, this::showFiles);
    }

    // where a file opened in another format is saved back to, handed from opening to its editor
    private final Map<OfficeFile, SaveTarget> targets = new java.util.IdentityHashMap<OfficeFile, SaveTarget>();

    // the files of the device itself, which a file opened from the device is written back through
    final LocalStorageProvider deviceStorage() {
        return storage instanceof LocalStorageProvider ? (LocalStorageProvider) storage : new LocalStorageProvider();
    }

    /// The open file's title, or null when none is open.
    ///
    /// #### Returns
    ///
    /// the title
    // the sheets in the open workbook, for the menu tests
    int openSheetCount() {
        return openDoc == null ? -1 : PartEditors.sheetCount(openDoc.editor);
    }

    String openDocTitle() {
        return openDoc == null ? null : openDoc.file.getTitle();
    }

    void newFile(PartKind kind) {
        open(null, new OfficeFile(kind, "Untitled " + kind.getLabel()));
    }

    /// Opens or imports a file from the device through the platform's Open dialog.
    void openFile() {
        com.codename1.io.filechooser.OpenFileRequest req = new com.codename1.io.filechooser.OpenFileRequest()
                .title("Open");
        for (com.codename1.io.filechooser.FileTypeFilter filter : Imports.openFilters()) {
            req.addFilter(filter);
        }
        Display.getInstance().showOpenDialog(req, result -> {
            if (result == null || result.isCancelled() || result.getPath() == null) {
                return;
            }
            String problem = openPath(result.getPath());
            if (problem != null) {
                Dialog.show("Cannot open", problem, "OK", null);
            }
        });
    }

    // opens a file from the device, edited in place: Save writes it back in its own format, or
    // asks for a writable one when its format can only be read. Null when opened, else why not
    final String openPath(String path) {
        // a package (a .key folder) can arrive with its trailing separator
        while (path.length() > 1 && (path.endsWith("/") || path.endsWith("\\"))) {
            path = path.substring(0, path.length() - 1);
        }
        // a bare absolute path (a command line's argument, a script's) is the file it names;
        // the file system answers only for its file:// form and refused it as invalid
        if (path.startsWith("/")) {
            path = "file://" + path;
        }
        try {
            String ext = Imports.extension(path);
            if (com.codenameone.office.storage.SyncedFolderProvider.isGoogleNative(ext)) {
                // a Google Docs, Sheets or Slides shortcut opened from the Finder or File > Open
                com.codenameone.office.storage.SyncedFolderProvider.GoogleNativeFile g =
                        com.codenameone.office.storage.SyncedFolderProvider.shortcut(path);
                String file = path.substring(Math.max(path.lastIndexOf('/'), path.lastIndexOf('\\')) + 1);
                openGoogleNative(new FileEntry(path, file.substring(0, Math.max(0, file.length() - ext.length() - 1)), 0),
                        g);
                return null;
            }
            // a deck opens with its movies and sounds left in the file, never read whole
            OfficeFile deck = Imports.readDeck(path);
            if (deck != null) {
                LocalStorageProvider device = deviceStorage();
                SaveTarget target = new SaveTarget(device, path, PartKind.DECK, ext);
                // a .key it cannot write back is still a file the person opened
                device.remember(path);
                targets.put(deck, target);
                open(null, deck);
                return null;
            }
            byte[] data = readAll(path);
            OfficeFile opened = Imports.read(path, data);
            if (!"cn1office".equalsIgnoreCase(ext) && opened.getPassword() == null) {
                LocalStorageProvider device = deviceStorage();
                SaveTarget target = new SaveTarget(device, path, opened.getRoot().getKind(), ext);
                target.setSource(data);
                target.setApprovals(opened);
                targets.put(opened, target);
            }
            // every file opened from the device is on the recent list, as Keynote lists a
            // .pptx it opened: one it cannot write back is still a file the person opened
            deviceStorage().remember(path);
            open(null, opened);
            return null;
        } catch (IOException ex) {
            return Trouble.explain(ex);
        } catch (RuntimeException ex) {
            // a reader that fails on a file it should have read: logged with its trace, and
            // said plainly rather than as an internal error naming the exception
            com.codename1.io.Log.e(ex);
            return "This file could not be read.";
        }
    }

    // copies a file, or a folder (a .key package) with all it holds
    static void copyTree(FileSystemStorage fs, String from, String to) throws IOException {
        if (fs.isDirectory(from)) {
            fs.mkdir(to);
            for (String child : fs.listFiles(from)) {
                String c = child.endsWith("/") ? child.substring(0, child.length() - 1) : child;
                copyTree(fs, from + "/" + c, to + "/" + c);
            }
            return;
        }
        byte[] data = readAll(from);
        try (java.io.OutputStream out = fs.openOutputStream(to)) {
            out.write(data);
        }
    }

    static void deleteTree(FileSystemStorage fs, String path) throws IOException {
        if (fs.isDirectory(path)) {
            for (String child : fs.listFiles(path)) {
                String c = child.endsWith("/") ? child.substring(0, child.length() - 1) : child;
                deleteTree(fs, path + "/" + c);
            }
        }
        fs.delete(path);
    }

    private static byte[] readAll(String path) throws IOException {
        java.io.InputStream in = FileSystemStorage.getInstance().openInputStream(path);
        try {
            return com.codename1.io.Util.readInputStream(in);
        } finally {
            in.close();
        }
    }

    private void appMenu(AppMenus m, final Form f) {
        // Services, Hide Others and Show All are AppKit's own on the Mac (the native port adds
        // them to this menu); the roles below are the same entries on Windows, Linux and the web
        m.menu("Quantum Office")
                .system("About Quantum Office", Command.DESKTOP_ROLE_ABOUT, (char) 0, 0, () -> about())
                .separator()
                .system("Settings...", Command.DESKTOP_ROLE_SETTINGS, ',', AppMenus.CMD,
                        () -> com.codenameone.office.ui.OfficePreferences.show(f))
                .item("Default App...", () -> DefaultApps.showSettings())
                .separator()
                .system("Hide Quantum Office", Command.DESKTOP_ROLE_HIDE_APP, 'h', AppMenus.CMD,
                        () -> Display.getInstance().minimizeApplication())
                .system("Quit Quantum Office", Command.DESKTOP_ROLE_QUIT, 'q', AppMenus.CMD,
                        () -> {
                            com.codename1.io.Log.p("Quit chosen from the menu", com.codename1.io.Log.INFO);
                            if (Display.getInstance().requestExit()) {
                                Display.getInstance().exitApplication();
                            }
                        });
    }

    static void about() {
        String text = "Documents, spreadsheets, presentations and drawings, on every device, online "
                + "or offline.\n\n" + OfficeVersion.describe() + "\n\nLicense: " + OfficeVersion.LICENSE;
        if (Dialog.show("Quantum Office", text, "OK", "Notices")) {
            return;
        }
        Dialog.show("Third-party notices", OfficeVersion.NOTICES, "OK", null);
    }

    // the File menu; `doc` is null on the file list
    private void fileMenu(AppMenus m, final OpenDoc doc) {
        m.menu("File").submenu("New");
        for (final PartKind k : PartKind.values()) {
            // Cmd+N makes the kind Settings, General names
            char key = k == com.codenameone.office.ui.OfficePreferences.defaultKind() ? 'n' : (char) 0;
            m.item(k.getLabel(), key, AppMenus.CMD, () -> newFile(k));
        }
        m.end()
                .item("Open...", 'o', AppMenus.CMD, this::openFile)
                // where a person looks for a Google Docs or Office 365 file: the File menu
                .item(com.codenameone.office.ui.CloudLocations.openTitle(com.codenameone.office.ui.CloudLocations.GOOGLE),
                        () -> useStorage(com.codenameone.office.ui.CloudLocations.GOOGLE))
                .item(com.codenameone.office.ui.CloudLocations.openTitle(com.codenameone.office.ui.CloudLocations.MICROSOFT),
                        () -> useStorage(com.codenameone.office.ui.CloudLocations.MICROSOFT));
        final List<String> recent = deviceStorage().recentPaths();
        final int recentCount = com.codenameone.office.ui.OfficePreferences.recentCount();
        if (!recent.isEmpty() && recentCount > 0) {
            m.submenu("Open Recent");
            for (int i = 0; i < Math.min(recentCount, recent.size()); i++) {
                final String path = recent.get(i);
                m.item(path.substring(path.lastIndexOf('/') + 1), () -> {
                    String problem = openPath(path);
                    if (problem != null) {
                        Dialog.show("Cannot open", problem, "OK", null);
                    }
                });
            }
            m.end();
        }
        if (doc == null && storage instanceof com.codenameone.office.storage.CloudProvider) {
            // an invitation to someone's encrypted drive session opens a new editor
            m.item("Join Encrypted Session...", (char) 0, 0, () -> joinDriveSession(null));
        }
        m.separator();
        if (doc != null) {
            // the registered host commands, so the menu, the command search and the MCP
            // tools run one and the same thing
            CommandSet set = doc.commands;
            m.command(set, "file.close", "Close", 'w', AppMenus.CMD)
                    .command(set, "file.save", "Save", 's', AppMenus.CMD).enabledWhen(() -> doc.edited)
                    .item("Duplicate", 's', AppMenus.CMD | AppMenus.SHIFT,
                            () -> doc.saveCopy(doc.file.getTitle() + " copy"))
                    .item("Rename...", () -> doc.shell.startRename())
                    .item("Move To...", doc::moveTo)
                    .enabledWhen(() -> storage instanceof com.codenameone.office.storage.CloudProvider);
            m
                    .submenu("Revert To")
                    .command(set, "file.recover", "Last Opened", (char) 0, 0)
                    .command(set, "file.versions", "Browse All Versions...", (char) 0, 0)
                    .end()
                    .separator()
                    .submenu("Export To");
            boolean deck = doc.editor.getKind() == PartKind.DECK;
            for (final String[] fmt : Imports.exportFormats(doc.editor.getKind())) {
                if (deck) {
                    // Keynote's Export To opens one dialog of choices on that format's tab; the
                    // export commands (command search, automation) keep writing the defaults
                    m.item(exportTitle(fmt[1]), () -> doc.exportDialog(fmt[1]));
                } else {
                    m.command(set, HostCommands.exportId(fmt[1]), exportTitle(fmt[1]), (char) 0, 0);
                }
            }
            if (deck) {
                m.item("Movie...", () -> doc.exportDialog("movie"));
            }
            m.end()
                    .separator()
                    .command(set, "file.share", "Share...", (char) 0, 0)
                    .command(set, "file.print", "Print...", 'p', AppMenus.CMD)
                    .separator()
                    // Cmd-I is Get Info on a Mac, except where a word processor's Italic has it
                    .command(set, "file.info", "Get Info", doc.editor.getKind() == PartKind.DOCUMENT ? (char) 0 : 'i',
                            AppMenus.CMD | (doc.editor.getKind() == PartKind.DOCUMENT ? 0 : AppMenus.ALT));
        } else {
            if (!OfficeServer.servesThisPage()) {
                // a page the server served is already on it: there is no other to connect to
                m.item("Connect to Server...", this::connectToServer);
            }
            m.item("Connect Google Drive...", () -> useStorage(com.codenameone.office.ui.CloudLocations.GOOGLE));
            m.item("Connect OneDrive...", () -> useStorage(com.codenameone.office.ui.CloudLocations.MICROSOFT));
        }
    }

    // a format's entry as Keynote and Pages name them: by the application a person knows
    static String exportTitle(String ext) {
        if ("pdf".equalsIgnoreCase(ext)) {
            return "PDF...";
        }
        if ("docx".equalsIgnoreCase(ext) || "doc".equalsIgnoreCase(ext)) {
            return "Word...";
        }
        if ("xlsx".equalsIgnoreCase(ext) || "xls".equalsIgnoreCase(ext)) {
            return "Excel...";
        }
        if ("pptx".equalsIgnoreCase(ext) || "ppt".equalsIgnoreCase(ext)) {
            return "PowerPoint...";
        }
        if ("odt".equalsIgnoreCase(ext) || "ods".equalsIgnoreCase(ext) || "odp".equalsIgnoreCase(ext)
                || "odg".equalsIgnoreCase(ext)) {
            return "OpenDocument (." + ext + ")...";
        }
        StringBuilder up = new StringBuilder();
        for (int i = 0; i < ext.length(); i++) {
            char c = ext.charAt(i);
            up.append(c >= 'a' && c <= 'z' ? (char) (c - 32) : c);
        }
        return up.append("...").toString();
    }

    // Window: AppKit draws its own on the Mac (Minimize, Zoom, Bring All to Front and the
    // window list), so these are roles the native port leaves to it
    private static void windowMenu(AppMenus m) {
        m.menu("Window")
                .system("Minimize", Command.DESKTOP_ROLE_MINIMIZE, 'm', AppMenus.CMD,
                        () -> Display.getInstance().minimizeApplication());
    }

    // every toolbar section in the menu bar: the rest of View and Insert in theirs, Review in
    // its own menu as Word has it, Layout under Format and References under Insert, and any
    // other section of an editor (Mailings, Design) under Tools. Contextual sections (a
    // table's, a picture's) follow the selection and stay on the toolbar.
    private static void sectionMenus(AppMenus m, CommandSet cmds) {
        m.menu("View").rest(cmds, "View");
        m.menu("Insert").rest(cmds, "Insert");
        if (!cmds.groups("Layout").isEmpty()) {
            m.menu("Format").submenu("Layout").rest(cmds, "Layout").end();
        }
        if (!cmds.groups("References").isEmpty()) {
            m.menu("Insert").submenu("References").rest(cmds, "References").end();
        }
        if (!cmds.groups("Review").isEmpty()) {
            m.menu("Review").rest(cmds, "Review");
        }
        for (String t : cmds.tabs()) {
            if (cmds.isContextual(t) || cmds.groups(t).isEmpty() || "Home".equals(t) || "File".equals(t)
                    || "Edit".equals(t) || "View".equals(t) || "Insert".equals(t) || "Layout".equals(t)
                    || "References".equals(t) || "Review".equals(t) || "Tools".equals(t)) {
                continue;
            }
            m.menu("Tools").submenu(t).rest(cmds, t).end();
        }
    }

    private void viewMenu(AppMenus m, final OpenDoc doc) {
        m.menu("View");
        // Light, Dark or Automatic in every window's menus, the file list's and a part's too:
        // the same choice as Settings and the title-bar switch, and the way a phone, whose bar
        // has no room for the switch, reaches it from its side menu
        m.submenu("Appearance")
                .radio("appearance", "Light", () -> Appearance.getMode() == Appearance.LIGHT,
                        () -> Appearance.setMode(Appearance.LIGHT))
                .radio("appearance", "Dark", () -> Appearance.getMode() == Appearance.DARK,
                        () -> Appearance.setMode(Appearance.DARK))
                .radio("appearance", "Automatic", () -> Appearance.getMode() == Appearance.SYSTEM,
                        () -> Appearance.setMode(Appearance.SYSTEM))
                .end();
        if (doc != null) {
            m.command(doc.commands, CommentCommands.VIEW, "Comments",
                    (char) 0, 0);
            // Pages' "Use Dark Background for Documents": the look itself (Light, Dark or
            // Automatic) is in Settings, Appearance, as the Mac keeps it in System Settings
            m.separator()
                    .toggle("Dark Page While Dark", Appearance::isInvertEditing, () -> {
                        Appearance.setInvertEditing(!Appearance.isInvertEditing());
                        Appearance.decorate(doc.editor.getComponent());
                    });
            // the same zoom entries in every editor, over whichever view it shows
            final com.codenameone.office.ui.ZoomControl zoom =
                    com.codenameone.office.ui.ZoomControl.find(doc.editor.getComponent());
            if (zoom != null) {
                m.separator();
                zoom.menu(m);
            } else {
                m.separator()
                        .command(doc.commands, "view.zoomIn", "Zoom In", '=', AppMenus.CMD)
                        .command(doc.commands, "view.zoomOut", "Zoom Out", '-', AppMenus.CMD);
            }
            // the panes beside the content, as Keynote's View menu lists its sidebars
            m.separator()
                    .command(doc.commands, "view.outline", "Outline", (char) 0, 0)
                    .command(doc.commands, "view.sorter", "Light Table", (char) 0, 0)
                    .command(doc.commands, "view.notes", "Presenter Notes", (char) 0, 0)
                    .command(doc.commands, "view.format", "Format", '1', AppMenus.CMD | AppMenus.ALT)
                    .command(doc.commands, "view.animate", "Animate", '2', AppMenus.CMD | AppMenus.ALT)
                    .command(doc.commands, "view.document", "Document", '3', AppMenus.CMD | AppMenus.ALT)
                    .command(doc.commands, "view.formulas", "Show Formulas", (char) 0, 0)
                    .command(doc.commands, "view.gridlines", "Gridlines", (char) 0, 0)
                    .command(doc.commands, "view.guides", "Guides", (char) 0, 0);
            m.separator().command(doc.commands, "view.customizeToolbar", "Customize Toolbar...", (char) 0, 0)
                    .system("Enter Full Screen", Command.DESKTOP_ROLE_FULL_SCREEN, (char) 0, 0,
                            CN.isFullScreenSupported() ? () -> {
                                if (CN.isInFullScreenMode()) {
                                    CN.exitFullScreen();
                                } else {
                                    CN.requestFullScreen();
                                }
                            } : null);
            // A Markdown or other markup document has three panes, and the Mac menu bar is where
            // a desktop user looks for them; the tool strip alone kept them on the View tab.
            final com.codenameone.office.edit.MarkupPane pane = PartEditors.markupPane(doc.editor);
            if (pane != null) {
                m.separator()
                        .radio("markup", "Page", () -> pane.getMode() == com.codenameone.office.edit.MarkupPane.Mode.PAGE,
                                () -> pane.setMode(com.codenameone.office.edit.MarkupPane.Mode.PAGE))
                        .radio("markup", "Source and Page", () -> pane.getMode() == com.codenameone.office.edit.MarkupPane.Mode.SPLIT,
                                () -> pane.setMode(com.codenameone.office.edit.MarkupPane.Mode.SPLIT))
                        .radio("markup", "Source", () -> pane.getMode() == com.codenameone.office.edit.MarkupPane.Mode.SOURCE,
                                () -> pane.setMode(com.codenameone.office.edit.MarkupPane.Mode.SOURCE));
            }
        }
    }

    // Help: on the Mac, AppKit puts its search field at the top of this menu, and it searches
    // the menus' titles, so every guide is an entry of the Guides submenu to be found there.
    // Search Commands finds and runs any of the editor's commands by name; `kind` is the open
    // editor's, null on the file list and in a part opened from inside a document
    private void helpMenu(AppMenus m, final CommandSet cmds, final Form f, final PartKind kind) {
        m.menu("Help");
        if (cmds != null) {
            m.item("Search Commands...", '/', AppMenus.CMD,
                    () -> com.codenameone.office.commands.TellMe.show(cmds)).separator();
        }
        m.item("Quantum Office Help", () -> com.codenameone.office.ui.HelpViewer.show(f, kind, this::showMe));
        if (kind != null) {
            m.item(kind.getAppName() + " Tour", () -> com.codenameone.office.ui.Tours.play(f, kind, null));
        }
        m.item("What's New...", () -> com.codenameone.office.ui.HelpViewer.whatsNew(f, kind, this::showMe))
                .submenu("Guides");
        for (final com.codenameone.office.ui.HelpGuides.Guide g : com.codenameone.office.ui.HelpGuides.all()) {
            m.item(g.getTitle(), () -> com.codenameone.office.ui.HelpViewer.show(f, kind, this::showMe).guide(g));
        }
        m.end()
                .separator()
                .item("Developer Guide", () -> Display.getInstance()
                        .execute("https://www.codenameone.com/developer-guide/"))
                // a question or a problem goes to the people who run the server, in the app: the
                // framework's issue tracker was no place for an Office user's report
                .item("Contact Us...", com.codenameone.office.server.SupportChat::show);
    }

    // a help guide's "Show me": its step of the tour, in the open editor when it is of the
    // guide's kind, else in a new file of that kind
    private void showMe(com.codenameone.office.ui.HelpGuides.Guide g) {
        PartKind kind = g.getKind();
        if (openDoc != null && (kind == null || openDoc.editor.getKind() == kind)) {
            final Form f = openDoc.form;
            final PartKind k = openDoc.editor.getKind();
            CN.callSerially(() -> com.codenameone.office.ui.Tours.play(f, k, g.getTourStep()));
            return;
        }
        final PartKind k = kind == null ? PartKind.DOCUMENT : kind;
        newFile(k);
        final Form f = Display.getInstance().getCurrent();
        CN.callSerially(() -> com.codenameone.office.ui.Tours.play(f, k, g.getTourStep()));
    }

    // an open file's versions: kept in the file, and adding one marks it edited so it is saved
    private static final class FileVersions implements com.codenameone.office.model.VersionStore {
        private final OfficeFile file;
        private final OpenDoc doc;

        FileVersions(OfficeFile file, OpenDoc doc) {
            this.file = file;
            this.doc = doc;
        }

        @Override
        public List<Version> getVersions() {
            return file.getVersions();
        }

        @Override
        public void addVersion(Version v) {
            CollabSession live = doc.session[0];
            if (live != null) {
                // the person behind this device's replica, so the history can name them
                file.putReplicaName(live.getDocument().getReplica(),
                        OfficeServer.user());
            }
            if (live != null && v.clock == null) {
                // the version's place in the operation history, so a later comparison can say
                // in which version each edit was first saved
                v = v.stamped(v.author != null ? v.author : live.getDocument().getReplica(),
                        com.codenameone.office.model.VersionHistory.encodeClock(live.getDocument().getVersion()));
            }
            file.addVersion(v);
            doc.edited();
        }

        @Override
        public List<com.codename1.collab.Op> getHistory() {
            CollabSession live = doc.session[0];
            return live != null ? live.getDocument().getLog() : file.getHistory();
        }

        @Override
        public Map<String, String> getReplicaNames() {
            return file.getReplicaNames();
        }

        @Override
        public String getLocalReplica() {
            CollabSession live = doc.session[0];
            return live != null ? live.getDocument().getReplica() : null;
        }
    }

    /// An open file and what its menus and tools act on.
    // keeps the kind and a picture of a file that saves back to a file of its own on the
    // device, for its card in the file list
    private void rememberLook(OpenDoc doc) {
        if (doc == null || doc.target == null || doc.target.getId() == null) {
            return;
        }
        // a password-protected file keeps no picture: the card cache is plaintext on disk, and
        // a picture of the first page is the content the password protects
        // nor does one in privacy mode, whose picture would show without the confirmation
        byte[] png = doc.file.getPassword() != null || doc.file.isConfirmIdentity() ? null
                : com.codenameone.office.ui.Thumbnails.render(doc.editor);
        deviceStorage().rememberLook(doc.target.getId(), doc.editor.getKind(), png);
    }

    // what the title says after the name when a file opens: nothing for a file that came
    // from somewhere, "Not saved yet" for a new one only
    static String saveStatusOnOpen(String id, SaveTarget target) {
        return id == null && target == null ? "Not saved yet" : "";
    }

    // what the title says after the name once a save is done. A live document says nothing
    // there: its bar says "All changes saved", and the title said "Saved to ..." beside it,
    // two save states at once. That holds for the save that puts a file on the server too,
    // as it goes live straight after.
    static String saveStatusAfterSave(boolean live, boolean kept, String where) {
        if (kept) {
            return "Saved on this device; it goes to " + where + " when encryption is set up";
        }
        return live ? "" : "Saved to " + where;
    }

    private final class OpenDoc {
        final OfficeFile file;
        final PartEditor editor;
        final String[] fileId;
        final CollabSession[] session = new CollabSession[1];
        // the encrypted drive session's dialog, for a file on OneDrive
        com.codenameone.office.sync.drive.DriveSessionUi drive;
        final Form form;
        EditorShell shell;
        // the editor's commands with the host's (file, appearance) registered among them
        CommandSet commands = new CommandSet();
        LiveEditing live;
        RelayTransport relay;
        // the provider tells an open encrypted document its members changed from this device
        Runnable membersChanged;
        ServerStorageProvider membersServer;
        String membersId;
        // content changed since it was last written, and the timer that writes it
        boolean edited;
        // the file this one saves back to in its own format, or null for a native file
        SaveTarget target;
        private boolean closed;
        private com.codename1.ui.util.UITimer pending;

        OpenDoc(String id, OfficeFile file, PartEditor editor, Form form) {
            this.file = file;
            this.form = form;
            this.editor = editor;
            this.fileId = new String[]{id};
            this.savedState = editor.getEditState();
        }

        // the editor's edit state when the file was opened or last saved: undoing back to it
        // shows the file as saved again, and redoing away from it shows it edited
        int savedState;

        void markSaved() {
            edited = false;
            savedState = editor.getEditState();
        }

        DocumentView documentView() {
            return EditorTools.documentView(editor);
        }

        // where the file is on this device, or null for an unsaved or cloud file
        String localPath() {
            if (target != null) {
                return target.getLocalPath();
            }
            return fileId[0] == null ? null : storage.localPath(fileId[0]);
        }

        String storageName() {
            return target != null ? target.getStorageName() : storage.getName();
        }

        // the folder a device file is in, else the storage's name, for the rename popover
        String where() {
            String p = localPath();
            if (p != null && p.lastIndexOf('/') > 0) {
                String folder = p.substring(0, p.lastIndexOf('/'));
                return folder.substring(folder.lastIndexOf('/') + 1) + " \u2014 " + storageName();
            }
            return storageName();
        }

        // the folder of a file opened from the device, which the rename popover can move it
        // out of; null for a file in the app's own storage or in a cloud
        String folder() {
            String p = target == null ? null : target.getLocalPath();
            if (p == null || !p.startsWith("file:/")) {
                return null;
            }
            while (p.length() > 8 && p.endsWith("/")) {
                p = p.substring(0, p.length() - 1);
            }
            int slash = p.lastIndexOf('/');
            return slash <= 7 ? null : p.substring(0, slash);
        }

        // moves a file on the device into another folder under the same name: copied there
        // first and only then taken from where it was, so a failure leaves it where it is
        String moveInto(String dest) {
            String from = target == null ? null : target.getLocalPath();
            if (from == null || folder() == null) {
                return "This file cannot be moved.";
            }
            while (from.length() > 8 && from.endsWith("/")) {
                from = from.substring(0, from.length() - 1);
            }
            if (PartEditors.streamsClips(editor)) {
                return "This presentation plays its movies from the file. Close it, then move it in the Finder.";
            }
            String to = dest + from.substring(from.lastIndexOf('/'));
            if (to.equals(from)) {
                return null;
            }
            FileSystemStorage fs = FileSystemStorage.getInstance();
            if (fs.exists(to)) {
                return "\"" + from.substring(from.lastIndexOf('/') + 1) + "\" is already in that folder.";
            }
            try {
                copyTree(fs, from, to);
                deleteTree(fs, from);
            } catch (IOException ex) {
                return "Cannot move. " + Trouble.explain(ex);
            }
            target.relocate(to);
            deviceStorage().forget(from);
            deviceStorage().remember(to);
            com.codenameone.office.ui.DocumentWindow.renamed(form, to);
            shell.setLocation(where());
            shell.setFolder(folder());
            return null;
        }

        void info() {
            com.codenameone.office.edit.FileInfo.of(file, editor, localPath(), storageName()).show();
        }

        // in a collaborative file undo is per person: it reverts this replica's own last
        // step through the operation log, never a collaborator's edit
        void undo() {
            if (session[0] != null) {
                session[0].undo();
            } else {
                editor.undo();
            }
        }

        void redo() {
            if (session[0] != null) {
                session[0].redo();
            } else {
                editor.redo();
            }
        }

        /// The content changed. The file says so and is written a moment after the
        /// last change, as a modern editor saves without being asked; a live file is the
        /// server's to keep, and its edits reach it as they are made.
        void edited() {
            if (closed || live != null) {
                return;
            }
            if (editor.getEditState() == savedState) {
                backToSaved();
                return;
            }
            edited = true;
            if (shell != null) {
                shell.setSaveStatus("Edited");
            }
            com.codenameone.office.ui.DocumentWindow.edited(form);
            AppMenus menus = AppMenus.of(form);
            if (menus != null) {
                // Save is enabled now
                menus.sync();
            }
            if (pending != null) {
                pending.cancel();
                pending = null;
            }
            // File > AutoSave (the word processor's file.autosave) turns this off; the edit is
            // then written by Save or when the file is closed
            // a file opened from the device is the person's own file in its own format: it is
            // written back only when they save, never behind their back as they type
            if (autosaves() && com.codename1.io.Preferences.get("office.autosave", true)) {
                pending = com.codename1.ui.util.UITimer.timer(AUTOSAVE_DELAY, false, form, this::autosave);
            }
        }

        // undo reached the state the file was saved in: nothing is left to save
        private void backToSaved() {
            if (!edited) {
                return;
            }
            edited = false;
            if (pending != null) {
                pending.cancel();
                pending = null;
            }
            if (shell != null) {
                shell.setSaveStatus("");
            }
            form.setDocumentModified(false);
            AppMenus menus = AppMenus.of(form);
            if (menus != null) {
                menus.sync();
            }
        }

        /// Keeps a version automatically when the file is saved, shared or exported, unless
        /// the document is unchanged since the last version.
        void autoVersion(String name, String kind) {
            DocumentView page = documentView();
            // a Word or ODF file opened from the disk holds no versions: one kept automatically
            // made every Save ask whether to drop "saved versions", and an export mark the
            // untouched file Edited
            if (page == null || target != null) {
                return;
            }
            java.io.ByteArrayOutputStream bo = new java.io.ByteArrayOutputStream();
            try {
                page.getModel().getDocument().write(bo, Document.Format.NATIVE);
            } catch (IOException ex) {
                return;
            }
            byte[] data = bo.toByteArray();
            List<com.codenameone.office.model.VersionStore.Version> all = file.getVersions();
            if (!all.isEmpty() && java.util.Arrays.equals(all.get(all.size() - 1).data, data)) {
                return;
            }
            new FileVersions(file, this).addVersion(new com.codenameone.office.model.VersionStore.Version(
                    name, System.currentTimeMillis(), data, null, kind, null));
        }

        void autosaveNow() {
            if (pending != null) {
                pending.cancel();
            }
            autosave();
        }

        private void autosave() {
            pending = null;
            if (!closed && edited && autosaves()) {
                try {
                    write(false);
                } catch (SaveTarget.Cancelled ex) {
                    // the person left a conflict unanswered: still edited, asked again next time
                    shell.setSaveStatus("Edited");
                } catch (com.codenameone.office.server.StorageFullException full) {
                    // a full account is a limit with next steps: the guide, once until there is
                    // room again; write() already said "Storage full" in the status, which the
                    // catch below used to replace with "Not saved yet", naming no reason
                    com.codenameone.office.server.StoragePage.guide(full);
                } catch (IOException ex) {
                    // no dialog for a save nobody asked for: the status says it, the edit is
                    // kept and the next change or Save tries again
                    shell.setSaveStatus("Not saved yet; it tries again on the next change");
                }
            }
        }

        /// Writes what is not written yet, before the file is closed or the app goes to
        /// the background. A failure is reported here, where the person can still act.
        // the plan of a full account whose last save this close was refused; close() shows
        // the guide over the file list
        private com.codenameone.office.server.StorageFull leftFull;

        boolean flush() {
            if (writing) {
                // not now: the write on its way would be nested in, and this could not
                // return before it did
                return false;
            }
            if (pending != null) {
                pending.cancel();
                pending = null;
            }
            // a cell still being typed into is part of what is saved, or asked about
            commitTyping();
            if (!edited || live != null) {
                return true;
            }
            if (asksBeforeLeaving()) {
                int answer = com.codenameone.office.commands.Ask.pick("Save changes?",
                        "Do you want to save the changes you made to "
                        + (target != null ? target.getStorageName() : file.getTitle()) + "?",
                        new String[]{"Save", "Don't Save"});
                if (answer == 1) {
                    // nothing writes them later either: not stop(), not a pending autosave
                    edited = false;
                    return true;
                }
                if (answer != 0) {
                    return false;
                }
            }
            try {
                write(true);
                return true;
            } catch (SaveTarget.Cancelled ex) {
                // a Cancel in Save As (a .key has no format of its own) keeps the file open
                return false;
            } catch (com.codenameone.office.server.StorageFullException full) {
                if (full.getKeptAs() != null) {
                    // the refused edit is kept on this device and syncs when there is room, so
                    // nothing is lost by leaving: the file closes, and the guide follows the
                    // file list that leaving shows -- every time, since the edit is now off screen.
                    // Shown by close() once the list is up: the list waits on the server with the
                    // event queue running, so a guide queued from here showed and was covered
                    leftFull = full.getFull();
                    return true;
                }
                return Dialog.show("Cannot save", Trouble.explain(full) + "\n\nLeave without the latest changes?",
                        "Leave", "Keep editing");
            } catch (IOException ex) {
                return Dialog.show("Cannot save", Trouble.explain(ex) + "\n\nLeave without the latest changes?",
                        "Leave", "Keep editing");
            }
        }

        /// Whether leaving the file now asks Save / Don't Save / Cancel: it has unsaved changes
        /// that nothing writes by itself. A file opened from the device in its own format
        /// (XLSX, DOCX...) is written only when the person saves; a native file is written
        /// by AutoSave unless File > AutoSave is off.
        boolean asksBeforeLeaving() {
            commitTyping();
            return edited && live == null
                    && (!autosaves() || !com.codename1.io.Preferences.get("office.autosave", true));
        }

        // whether edits are written by AutoSave: a native file
        private boolean autosaves() {
            return target == null;
        }

        // ends a cell edit in progress so its text reaches the sheet (and marks the file edited)
        private void commitTyping() {
            commitGrids(editor.getComponent());
        }

        private void commitGrids(com.codename1.ui.Component c) {
            if (c instanceof com.codename1.ui.table.DataGrid) {
                com.codename1.ui.table.DataGrid g = (com.codename1.ui.table.DataGrid) c;
                if (g.isEditing()) {
                    g.commitEdit();
                }
            }
            if (c instanceof com.codename1.ui.Container) {
                com.codename1.ui.Container k = (com.codename1.ui.Container) c;
                for (int i = 0; i < k.getComponentCount(); i++) {
                    commitGrids(k.getComponentAt(i));
                }
            }
        }

        // Whether a file with this id is on the server to edit live: not one kept on this
        // device until its keys exist.
        boolean canGoLive(String id) {
            return id != null && storage instanceof ServerStorageProvider
                    && !((ServerStorageProvider) storage).isKept(id);
        }

        // Starts live editing of the server document `id`: the relay, its key state and
        // the hooks that follow the document's members and form. On open, and again on the
        // save that first puts a new file (or one kept for its keys) on the server -- that
        /// Shows the file under a new name, without saving: the shell's title, the window's
        /// and the file's own, which the next save sends.
        void showTitle(String title) {
            file.setTitle(title);
            if (AppMenus.hasNativeMenuBar() && !HomeScreen.isNarrow()
                    && !form.getToolbar().isWindowTitleBar()) {
                // the window's own title; where the form's bar shows, its title is
                // the shell's top bar, which setTitle would replace with a label
                form.setTitle(title);
            }
            if (shell != null) {
                shell.setTitle(title);
            }
        }

        // file said "Saved to" the server and still could not be shared until reopened.
        void goLive(final String id) {
            if (session[0] != null && canGoLive(id)) {
                // a session this device ran by itself before the file reached the server:
                // the relay's session takes over the editor, seeded from what it shows
                session[0].close();
                session[0] = null;
            }
            live = canGoLive(id) ? new LiveEditing(form, shell.getLiveSlot(), editor, session) : null;
            DocumentCrypto crypto = null;
            if (live != null && storage instanceof ServerStorageProvider) {
                try {
                    // an end-to-end encrypted document's operations and presence are sealed
                    // with its key; the load already proved this device holds one
                    crypto = ((ServerStorageProvider) storage).liveCrypto(id);
                } catch (IOException ex) {
                    live = null;
                    Trouble.show("Live editing is off", ex);
                }
            }
            if (live != null && crypto != null && ((ServerStorageProvider) storage).isOwner(id)) {
                // the server cannot fold an end-to-end encrypted document's sealed edits into
                // its content, so the owner's app writes the session back, sealed
                final ServerStorageProvider server = (ServerStorageProvider) storage;
                final CollabSession[] sessions = session;
                live.setWriteBack(new com.codenameone.office.server.SnapshotWriteBack(() -> {
                    file.setPartData(file.getRoot().getId(), editor.save());
                    if (sessions[0] != null) {
                        sessions[0].prepareSave();
                        file.setCollabSnapshot(sessions[0].getDocument().snapshot());
                    }
                    server.save(id, file.getTitle(), file.toBytes());
                }));
            }
            relay = live == null ? null : startRelay(id, file, editor, live, crypto);
            if (relay != null) {
                final ServerStorageProvider server = (ServerStorageProvider) storage;
                final RelayTransport transport = relay;
                // access taken away: after the copy is offered, the document closes rather than
                // taking edits that can reach nobody
                live.setOnEnded(this::close);
                // shared to view: nothing that changes the document runs, on the page or from a
                // command, and the owner changing the access mid-session applies at once
                live.setOnViewOnly(v -> {
                    commands.setViewOnly(v.booleanValue() ? LiveEditing.VIEW_ONLY_REASON : null);
                    editor.setViewOnly(v.booleanValue());
                });
                // made an editor after something was typed here while only viewing: the
                // document opens again from the server, without what nobody took
                live.setOnReopen(() -> {
                    close();
                    CN.callSerially(() -> {
                        try {
                            open(id, Imports.unlock(server.load(id)));
                        } catch (IOException ex) {
                            Trouble.show("Cannot open", ex);
                        }
                    });
                });
                // renamed by somebody else: shown here too, and kept, or this copy's next save
                // would send the old name back over the new one
                live.setOnRetitled(stored -> {
                    String shown = server.titleShown(id, stored);
                    if (shown != null && !shown.equals(file.getTitle())) {
                        showTitle(shown);
                        current.retitle(editor, shown);
                    }
                });
                // somebody shared in or out while this is open: the session's key state still
                // knows only the old members, so it refused the newcomer's edits as a stranger's
                // and kept sealing for the one removed. It takes a fresh state and reconnects,
                // and what it refused arrives again
                membersChanged = () -> {
                    try {
                        transport.rekey(server.liveCrypto(id));
                    } catch (IOException ex) {
                        Trouble.show("Live editing is off", ex);
                    }
                };
                server.addMembersListener(id, membersChanged);
                transport.setOnStaleKeys(membersChanged);
                membersServer = server;
                membersId = id;
                // the owner turned server processing on or off: the session reconnects under
                // the document's new form, and the edits made meanwhile go out once it has
                transport.setOnChanged(() -> CN.callSerially(() -> rekeyAfterChange(server, id, transport)));
            }
        }

        void save() {
            if (writing) {
                // a Save while a write is on its way is a Save after it
                saveAfterWrite = true;
                return;
            }
            autoVersion("Saved", com.codenameone.office.model.VersionStore.SAVE);
            if (pending != null) {
                pending.cancel();
                pending = null;
            }
            try {
                write(true);
            } catch (SaveTarget.Cancelled ex) {
                // the person cancelled the name or format: still "Edited", and Save asks again
            } catch (IOException ex) {
                Trouble.show("Cannot save", ex);
            }
        }

        // True while a write is on its way. A save to a server waits for the answer with the
        // EDT still serving events, and an autosave or a tap on the back arrow that came
        // meanwhile wrote again inside it: a save nested in a save, and a close that could
        // return only after the save beneath it had -- which, with the keys never coming,
        // was never. Nothing nests now; what was asked meanwhile runs when it is done.
        private boolean writing;
        // a close, or a Save, asked for while a write was on its way
        private boolean closeAfterWrite;
        private boolean saveAfterWrite;
        // a quit asked for while a write was on its way
        boolean exitAfterWrite;

        private void write(boolean interactive) throws IOException {
            if (writing) {
                // an autosave: the write on its way marks what was typed since as edited,
                // and that is saved next
                return;
            }
            writing = true;
            try {
                writeNow(interactive);
            } finally {
                writing = false;
                if (exitAfterWrite) {
                    exitAfterWrite = false;
                    CN.callSerially(() -> {
                        // asked again, as the menu asks: what was typed since is saved first
                        if (Display.getInstance().requestExit()) {
                            Display.getInstance().exitApplication();
                        }
                    });
                } else if (closeAfterWrite) {
                    closeAfterWrite = false;
                    saveAfterWrite = false;
                    CN.callSerially(this::close);
                } else if (saveAfterWrite) {
                    saveAfterWrite = false;
                    CN.callSerially(this::save);
                }
            }
        }

        private void writeNow(boolean interactive) throws IOException {
            String t = shell.getTitle();
            if (t.length() > 0) {
                file.setTitle(t);
            }
            if (target != null) {
                if (target.prepare(file, editor, file.getTitle(), interactive)) {
                    // written back to its own file, in its format; no native copy is kept
                    int before = editor.getEditState();
                    target.save(editor, file.getTitle(), file.getPassword());
                    // a Word, Excel, PowerPoint or ODF save is searchable like a native one
                    file.setPartData(file.getRoot().getId(), editor.save());
                    com.codenameone.office.search.LocalSearch.get().update(target.getId(), file, false);
                    markSaved();
                    if (savedState != before) {
                        // typed while a cloud save was on its way (the EDT keeps running while
                        // it waits, as it does for a conflict question): that is not in the
                        // file yet, so the file stays edited and saves again
                        savedState = before;
                        edited();
                    }
                    // saved as it stands: the title names nothing after it, as Keynote shows a saved file
                    shell.setSaveStatus("");
                    AppMenus saved = AppMenus.of(form);
                    if (saved != null) {
                        saved.sync();
                    }
                    com.codenameone.office.ui.DocumentWindow.saved(form, localPath());
                    return;
                }
                // the person chose to keep everything: a native file from now on
                target = null;
            }
            if (PartEditors.streamsClips(editor)) {
                // a native file holds its clips as Base64 in memory, which is what leaving
                // them in the opened file avoids: such a deck is saved as .pptx or .odp
                throw new IOException("this deck plays its clips from the file it was opened from; "
                        + "save it as .pptx or .odp");
            }
            int before = editor.getEditState();
            byte[] content = editor.save();
            file.setPartData(file.getRoot().getId(), content);
            byte[] thumb = file.isConfirmIdentity() ? new byte[0]
                    : com.codenameone.office.ui.Thumbnails.render(editor);
            if (file.isConfirmIdentity()) {
                // privacy mode: no picture of the first page travels in the file
                file.setThumbnail(null);
            } else if (thumb.length > 0) {
                file.setThumbnail(thumb);
            }
            if (session[0] != null) {
                session[0].prepareSave();
            }
            final boolean wasLiveable = canGoLive(fileId[0]);
            try {
                fileId[0] = storage.save(fileId[0], file.getTitle(), file.toBytes());
            } catch (com.codenameone.office.server.StorageFullException full) {
                // kept on this device: later saves go to the same copy, and it syncs when
                // there is room
                if (full.getKeptAs() != null) {
                    fileId[0] = full.getKeptAs();
                }
                shell.setSaveStatus("Storage full - " + com.codenameone.office.server.StorageText.KEPT);
                throw full;
            }
            // only this file is re-indexed, on the device and sealed under its key
            com.codenameone.office.search.LocalSearch.get().update(fileId[0], file,
                    storage instanceof ServerStorageProvider && ((ServerStorageProvider) storage).isEndToEnd(fileId[0]));
            // a live document's edits are safe only once the relay confirms them
            // (RelayTransport's ack); saving the content does not reach the peers
            if (session[0] != null && relay == null) {
                session[0].saved();
            }
            markSaved();
            boolean kept = storage instanceof ServerStorageProvider
                    && ((ServerStorageProvider) storage).isKept(fileId[0]);
            // kept on the device while this device's encryption keys are made, and sent
            // sealed when they are: the status says where the file is, not where it will be
            boolean goesLive = !wasLiveable && live == null && canGoLive(fileId[0]);
            shell.setSaveStatus(saveStatusAfterSave(live != null || goesLive, kept, storage.getName()));
            com.codenameone.office.ui.DocumentWindow.saved(form, localPath());
            if (goesLive) {
                // the first save that put it on the server: live from now on, once this
                // write is done, as if it had been opened from there
                final String id = fileId[0];
                CN.callSerially(() -> {
                    if (!closed && live == null && id.equals(fileId[0])) {
                        goLive(id);
                        AppMenus menus = AppMenus.of(form);
                        if (menus != null) {
                            menus.sync();
                        }
                    }
                });
            }
            if (savedState != before) {
                // typed while the save was on its way: not in what was sent, so still edited
                savedState = before;
                edited();
            }
        }

        // the file as it is now, as a new file of the same storage; the open one keeps its id,
        // its live session and its unsaved state
        void saveCopy(String title) {
            try {
                byte[] content = editor.save();
                OfficeFile copy = OfficeFile.read(file.toBytes(), file.getPassword());
                copy.setPartData(copy.getRoot().getId(), content);
                copy.setTitle(title);
                final byte[] bytes = copy.toBytes();
                if (storage instanceof com.codenameone.office.storage.CloudProvider) {
                    // on a drive the copy goes into a folder the person picks
                    final com.codenameone.office.storage.CloudProvider cloud =
                            (com.codenameone.office.storage.CloudProvider) storage;
                    com.codenameone.office.storage.FolderPicker.pick(cloud, folder -> {
                        try {
                            if (folder == null) {
                                cloud.save(null, title, bytes);
                            } else {
                                cloud.saveInto(folder, title + com.codenameone.office.storage.CloudProvider.EXTENSION,
                                        bytes);
                            }
                            shell.setSaveStatus("Saved a copy as " + title);
                        } catch (IOException ex) {
                            Trouble.show("Cannot save a copy", ex);
                        }
                    });
                    return;
                }
                storage.save(null, title, bytes);
                shell.setSaveStatus("Saved a copy as " + title);
            } catch (IOException ex) {
                Trouble.show("Cannot save a copy", ex);
            }
        }

        // File > Move To: on a drive, into a folder the person picks. Written there first and
        // only then taken from where it was, so a failure leaves the file where it is
        void moveTo() {
            if (!(storage instanceof com.codenameone.office.storage.CloudProvider)) {
                return;
            }
            final com.codenameone.office.storage.CloudProvider cloud =
                    (com.codenameone.office.storage.CloudProvider) storage;
            com.codenameone.office.storage.FolderPicker.pick(cloud, folder -> {
                try {
                    String t = shell.getTitle().length() > 0 ? shell.getTitle() : file.getTitle();
                    file.setTitle(t);
                    file.setPartData(file.getRoot().getId(), editor.save());
                    byte[] bytes = file.toBytes();
                    String moved = folder == null ? cloud.save(null, t, bytes)
                            : cloud.saveInto(folder, t + com.codenameone.office.storage.CloudProvider.EXTENSION, bytes);
                    String old = fileId[0];
                    if (old != null && !old.equals(moved)) {
                        cloud.delete(old);
                    }
                    fileId[0] = moved;
                    markSaved();
                    shell.setSaveStatus("Moved");
                    AppMenus menus = AppMenus.of(form);
                    if (menus != null) {
                        menus.sync();
                    }
                } catch (IOException ex) {
                    Trouble.show("Cannot move", ex);
                }
            });
        }

        // printed as the PDF it exports to; where the platform cannot print, that PDF is offered
        // as a download, which the system viewer prints
        void print() {
            // the shared Print dialog: preview, range, copies, paper and the editor's own options
            com.codenameone.office.ui.PrintDialog.show(file.getTitle(),
                    com.codenameone.office.edit.PrintJobs.of(editor, exportWatermark()), this::printPdf);
        }

        void printPdf(byte[] data) {
            String path = FileSystemStorage.getInstance().getAppHomePath() + "print-" + System.currentTimeMillis() + ".pdf";
            try {
                try (java.io.OutputStream out = FileSystemStorage.getInstance().openOutputStream(path)) {
                    out.write(data);
                }
            } catch (IOException ex) {
                Trouble.show("Cannot print", ex);
                return;
            }
            if (!Printer.isPrintingSupported()) {
                // where the platform cannot print, the PDF is kept for the system viewer to print
                Dialog.show("Print", "Saved the PDF to print at " + path, "OK", null);
                return;
            }
            Printer.printPDF(path, result -> FileSystemStorage.getInstance().delete(path));
        }

        // the organization's export watermark for this document, or "" (privacy settings)
        private String exportWatermark() {
            String id = serverId();
            return id == null ? "" : com.codenameone.office.server.PrivacyModel.exportWatermark(
                    com.codenameone.office.server.OrgPolicy.privacy(),
                    com.codenameone.office.server.OrgPolicy.labelOf(id),
                    OfficeServer.user(), new java.util.Date().toString());
        }

        void export(final String ext) {
            final Document.Format markup = PartEditors.markupFormat(ext);
            DocumentView page = documentView();
            if (markup != null && page != null) {
                // what Markdown or AsciiDoc cannot hold is listed and shown before anything
                // is written, instead of vanishing from the file without a word
                MarkupExportWizard.run(page, markup, () -> writeExport(ext));
                return;
            }
            writeExport(ext);
        }

        // File > Export To on a deck: the dialog of PDF, movie and image choices
        void exportDialog(String format) {
            com.codename1.presentation.SlideView slides = EditorTools.slideView(editor);
            if (slides == null) {
                export(format);
                return;
            }
            com.codenameone.office.edit.SlideExportDialog.show(slides.getModel().getPresentation(), format,
                    new com.codenameone.office.edit.SlideExportDialog.Handler() {
                        @Override
                        public void save(String ext, byte[] data) {
                            autoVersion("Exported as ." + ext, com.codenameone.office.model.VersionStore.EXPORT);
                            byte[] out = data;
                            String pw = file.getPassword();
                            if (pw != null && pw.length() > 0 && Imports.canProtect(ext)) {
                                try {
                                    out = Imports.protect(data, ext, pw);
                                } catch (IOException ex) {
                                    Trouble.show("Cannot export", ex);
                                    return;
                                }
                            }
                            saveExport(ext, out);
                        }

                        @Override
                        public void plain(String ext) {
                            writeExport(ext);
                        }
                    });
        }

        private void writeExport(final String format) {
            autoVersion("Exported as ." + format, com.codenameone.office.model.VersionStore.EXPORT);
            // slide images download as one zip of PNGs
            final String ext = "images".equals(format) ? "zip" : format;
            final byte[] data;
            try {
                data = Imports.export(editor, format, file.getPassword(), exportWatermark());
            } catch (IOException ex) {
                Trouble.show("Cannot export", ex);
                return;
            }
            saveExport(ext, data);
        }

        private void saveExport(final String ext, final byte[] data) {
            com.codename1.io.filechooser.SaveFileRequest req = new com.codename1.io.filechooser.SaveFileRequest()
                    .suggestedName(shell.getTitle() + "." + ext)
                    .content((result, out) -> out.write(data));
            req.title("Download as ." + ext);
            req.addFilter(new com.codename1.io.filechooser.FileTypeFilter("." + ext).extensions(ext));
            saveDialogs.show(req, result -> {
                if (result != null && result.getError() != null) {
                    Trouble.show("Cannot export", result.getError());
                }
            });
        }

        // the document's id on the server: none while it is kept on this device for its keys
        String serverId() {
            return storage instanceof ServerStorageProvider
                    ? ((ServerStorageProvider) storage).serverIdOf(fileId[0]) : null;
        }

        boolean ownsServerDocument() {
            return storage instanceof ServerStorageProvider
                    && ((ServerStorageProvider) storage).isOwner(fileId[0]);
        }

        void share() {
            if (live != null && storage instanceof ServerStorageProvider && fileId[0] != null) {
                // DLP first: a warning is answered (and audited) before the dialog opens
                PrivacyUi.guard(fileId[0], "share", () -> ShareDialog.show((ServerStorageProvider) storage,
                        fileId[0], file.getTitle(), () -> {
                            file.setPartData(file.getRoot().getId(), editor.save());
                            return file.toBytes();
                        }));
                return;
            }
            if (storage instanceof com.codenameone.office.storage.CloudProvider) {
                if (session[0] == null) {
                    session[0] = startSession(fileId[0], file, editor);
                }
                if (drive == null) {
                    final String id = fileId[0];
                    drive = new com.codenameone.office.sync.drive.DriveSessionUi(form,
                            (com.codenameone.office.storage.CloudProvider) storage, file.getTitle(), id,
                            file.getRoot().getKind().name(), session[0].getDocument(),
                            () -> joinDriveSession(com.codenameone.office.sync.drive.DriveSessionUi.resumeCodeFor(id)),
                            blobs -> session[0].shareClips(blobs));
                }
                drive.show();
                return;
            }
            if (live != null) {
                Dialog.show("Share", "This file is on " + storage.getName()
                        + " and everyone with access edits it live.", "OK", null);
                return;
            }
            if (session[0] == null) {
                session[0] = startSession(fileId[0], file, editor);
            }
            autoVersion("Shared", com.codenameone.office.model.VersionStore.SHARE);
            Dialog.show("Share", OfficeServer.isSignedIn()
                    ? "Live editing is on. Save the file to " + OfficeServer.name()
                    + " to share it with others."
                    : "Live editing is on for this file. Connect to a server from the file list to share it "
                    + "with others.", "OK", null);
        }

        void close() {
            if (closed) {
                // left already: a close asked for while its own save was on its way
                return;
            }
            if (writing) {
                // leaves as soon as the save on its way is done, and saves what came since
                closeAfterWrite = true;
                shell.setSaveStatus("Saving...");
                return;
            }
            if (!flush()) {
                return;
            }
            closed = true;
            if (drive != null) {
                drive.leave();
            }
            Runnable leave = () -> {
                if (relay != null) {
                    relay.stop();
                }
                if (membersServer != null) {
                    membersServer.removeMembersListener(membersId, membersChanged);
                }
                if (session[0] != null) {
                    session[0].close();
                }
                Embeds.bind(null);
                if (openDoc == this) { //NOPMD CompareObjectsWithEquals - an open file is an identity
                    openDoc = null;
                }
                current.set(null, null);
                current.setFile(null);
                current.setSource(null);
                rememberLook(this);
                // the home screen names no file in the window title
                com.codenameone.office.ui.DocumentWindow.closed(form);
                showFiles();
                if (leftFull != null) {
                    com.codenameone.office.server.StoragePage.full(leftFull, true).show();
                }
            };
            if (live != null) {
                // blocked until the server has every edit, or the person chooses to
                // leave them waiting on the device
                live.leave(leave);
            } else {
                leave.run();
            }
        }
    }

    /// Opens a file's root part in its editor.
    void open(final String id, final OfficeFile file) {
        // a document in privacy mode asks who is there before anything of it is shown
        if (!com.codenameone.office.ui.IdentityGate.pass(file)) {
            return;
        }
        final PartEditor editor;
        try {
            editor = PartEditors.open(file);
        } catch (IOException ex) {
            Trouble.show("Cannot open", ex);
            return;
        } catch (RuntimeException ex) {
            com.codename1.io.Log.e(ex);
            Dialog.show("Cannot open", "This file could not be read.", "OK", null);
            return;
        }
        Embeds.bind(file);
        current.set(editor, file.getTitle());
        current.setFile(file);
        SaveTarget openedFrom = targets.get(file);
        current.setSource(openedFrom == null ? null : openedFrom.getSource());
        final Form f = new Form(file.getTitle(), new BorderLayout());
        final OpenDoc doc = new OpenDoc(id, file, editor, f);
        doc.target = targets.remove(file);
        // a Docs view resolves its sub-document links against the file it shows, and opens
        // one in a tab of its own as File > Open does
        PartEditors.bindDocumentFile(editor,
                doc.target == null ? null : doc.target.getId(), this::openPath);
        // a file of its own on the device gets its card's picture now, not only when it is
        // closed: an app quit with the file open would otherwise never take one
        CN.callSerially(() -> rememberLook(doc));
        openDoc = doc;
        JoinedSession joined = joinedSessions.remove(file);
        if (joined != null) {
            // an editor opened over a joined (or resumed) drive session: it loads the
            // session's document and never seeds it from its own empty content
            doc.session[0] = CollabSession.attach(file, editor, joined.doc, joined.session.getClipBlobs());
            doc.drive = new com.codenameone.office.sync.drive.DriveSessionUi(f, joined.session, joined.code);
        }
        final ToolStrips strips = new ToolStrips(editor);
        List<com.codename1.ui.Component> strip = strips.build(doc::undo, doc::redo, k -> insert(editor, k));
        final OfficeScripting scripting = new OfficeScripting(tools);
        final Runnable installFunctions = () -> {
            if (scripting.hasSheetFunctions()) {
                EditorTools.installFunctions(editor, scripting.sheetFunctions());
            }
        };
        if (strips.getCommands() != null) {
            doc.commands = strips.getCommands();
        }
        com.codenameone.office.edit.EditorContextMenu.install(editor, strips.getCommands());
        com.codenameone.office.nearby.NearbyUi.register(doc.commands, () -> file, received -> open(null, received), () -> {
            // co-editing nearby joins the document's collaboration session, starting one
            // for a file that has none yet
            if (doc.session[0] == null && doc.relay == null) {
                doc.session[0] = startSession(doc.fileId[0], file, editor);
            }
            return doc.session[0];
        });
        com.codenameone.office.edit.SheetAppBuilder.register(doc.commands, editor, file::getMacros, scripting,
                new FileMacros(file));
        // File > Get Info, in the command search and the menus, and choosable for the top bar
        doc.commands.add(new com.codenameone.office.commands.OfficeCommand("file.info", "File", "File",
                "Get Info", FontImage.MATERIAL_INFO_OUTLINE, a -> doc.info()));
        // comments: ToolStrips registers the shared comment commands for every editor
        HostCommands.register(doc.commands, editor.getKind(), new HostCommands.Host() {
            @Override
            public void newFile(PartKind kind) {
                OfficeApp.this.newFile(kind);
            }

            @Override
            public void open() {
                openFile();
            }

            @Override
            public void save() {
                doc.save();
            }

            @Override
            public void saveCopy(String title) {
                doc.saveCopy(title);
            }

            @Override
            public void export(String ext) {
                // a protected file's copy is protected too: Office Open XML and OpenDocument
                // copies are encrypted with its password (Imports.export), and a format that
                // cannot carry one is refused there with a message
                doc.export(ext);
            }

            @Override
            public String protect(String password) {
                if (password.length() > 0 && doc.target != null && !Imports.canProtect(doc.target.getFormat())) {
                    // the file is written back in its own format, and that format has no protection
                    return "This file is saved back as ." + doc.target.getFormat()
                            + ", which cannot be protected with a password. Save it as DOCX, XLSX, PPTX, ODT, ODS,"
                            + " ODP or a Codename One file first.";
                }
                file.setPassword(password);
                doc.edited();
                doc.save();
                return null;
            }

            @Override
            public boolean privacyMode() {
                return file.isConfirmIdentity();
            }

            @Override
            public String privacyMode(boolean on) {
                String err = com.codenameone.office.ui.IdentityGate.set(file, on);
                if (err == null) {
                    if (on) {
                        // now, and not with the save that follows, which may fail or be
                        // cancelled: the picture and the searchable text are content
                        file.setThumbnail(null);
                        if (doc.target != null) {
                            deviceStorage().rememberLook(doc.target.getId(), doc.editor.getKind(), null);
                            com.codenameone.office.search.LocalSearch.get().remove(doc.target.getId());
                        }
                    }
                    doc.edited();
                    doc.save();
                }
                return err;
            }

            @Override
            public void share() {
                doc.share();
            }

            @Override
            public com.codenameone.office.workflow.ApprovalsUi.Doc approvalDoc() {
                return new com.codenameone.office.workflow.ApprovalsUi.Doc() {
                    @Override
                    public String id() {
                        // a workflow runs on the server's copy; none while it is kept on the device
                        return doc.serverId();
                    }

                    @Override
                    public OfficeFile file() {
                        return file;
                    }

                    @Override
                    public byte[] content() {
                        try {
                            return editor.save();
                        } catch (IOException unsaved) {
                            return file.getRoot().getData();
                        }
                    }

                    @Override
                    public void saved() {
                        doc.edited();
                        doc.save();
                    }
                };
            }

            @Override
            public void print() {
                doc.print();
            }

            @Override
            public void close() {
                doc.close();
            }

            @Override
            public void scripts() {
                ScriptConsole.show(f, file, editor, scripting, installFunctions);
            }
        });
        current.setCommands(doc.commands);
        if (!file.getApprovals().isEmpty()) {
            // signed approvals travel in the file and verify here with no server
            com.codenameone.office.workflow.ApprovalsUi.banner(file, file.getRoot().getData());
        }
        DocumentView versionsView = doc.documentView();
        if (versionsView != null) {
            // saved versions travel inside the .cn1office file, so they survive reopening
            versionsView.putClientProperty(com.codenameone.office.model.VersionStore.KEY, new FileVersions(file, doc));
        }
        doc.shell = new EditorShell(f, editor.getKind(), file.getTitle(), editor.getComponent(), strip,
                new EditorShell.Host() {
                    @Override
                    public void home() {
                        doc.close();
                    }

                    @Override
                    public void rename(String title) {
                        doc.showTitle(title);
                        current.set(editor, title);
                        // a rename is the file's, now: saving writes it under the new name and
                        // takes the old one away (StorageProvider.saveAs), as the Finder would
                        doc.edited();
                        doc.save();
                        com.codenameone.office.ui.DocumentWindow.renamed(f, doc.localPath());
                        doc.shell.setLocation(doc.where());
                        doc.shell.setFolder(doc.folder());
                    }

                    @Override
                    public String move(String folder) {
                        return doc.moveInto(folder);
                    }

                    @Override
                    public void assistant() {
                        new AiPanel(tools).show(f);
                    }

                    @Override
                    public void share() {
                        doc.share();
                    }

                    @Override
                    public String serverId() {
                        return doc.serverId();
                    }

                    @Override
                    public boolean ownsServerDocument() {
                        return doc.ownsServerDocument();
                    }

                    @Override
                    public void voice() {
                        VoiceControl.listen(doc.commands, phrase -> {
                            if (!AiSettings.ensureConsent() || AiSettings.client() == null) {
                                return false;
                            }
                            AiPanel panel = new AiPanel(tools);
                            panel.show(f);
                            panel.ask(phrase);
                            return true;
                        });
                    }
                });
        doc.shell.setLocation(doc.where());
        doc.shell.setFolder(doc.folder());
        // a file opened from the device or the storage is saved as it stands, so its title names
        // nothing after it, as Keynote and Pages show it; a foreign format (a .key, a .doc) that
        // will be written as another type says so only when it is saved, never "Not saved yet"
        doc.shell.setSaveStatus(saveStatusOnOpen(id, doc.target));
        // the window's file and unsaved dot (a Mac title's proxy icon and folder menu)
        com.codenameone.office.ui.DocumentWindow.opened(f, doc.localPath());
        final String barKind = editor.getKind().name();
        final Runnable fillBar = () -> com.codenameone.office.ui.TopBarCommands.fill(doc.shell.getQuickSlot(),
                barKind, doc.commands);
        fillBar.run();
        doc.shell.onBarContextMenu(f, () -> com.codenameone.office.ui.TopBarCommands.customize(barKind,
                doc.commands, fillBar));
        doc.commands.add(new com.codenameone.office.commands.OfficeCommand("view.customizeToolbar", "View",
                "Window", "Customize Toolbar...", FontImage.MATERIAL_TUNE,
                a -> com.codenameone.office.ui.TopBarCommands.customize(barKind, doc.commands, fillBar)));
        editor.addEditListener(doc::edited);
        // a canvas that answers Cmd+Z itself undoes what the Edit menu would
        editor.setHistoryActions(doc::undo, doc::redo);
        strips.setStatusChanged(() -> doc.shell.setStatus(strips.status()));
        Appearance.decorate(editor.getComponent());
        DocumentView view = doc.documentView();
        if (view != null) {
            // Settings, Editing, Check spelling while typing
            com.codenameone.office.ui.OfficePreferences.applySpelling(view);
            // a phone has no keyboard shortcut to offer, and no room for a printed page: its
            // text reflows to the screen, as a phone's word processor shows it
            String openKey = com.codenameone.office.ui.OfficePreferences.isMac() ? "Cmd" : "Ctrl";
            view.setHint(CN.isDesktop() ? "Start writing, or press " + openKey + "+O to open a file" : "Start writing");
            view.setReflow(HomeScreen.isNarrow());
            final DocumentView page = view;
            view.setEmbedListener((at, embedded) -> editEmbed(doc, page, embedded.state));
        }
        doc.goLive(id);
        if (doc.relay == null && file.isCollaborative()) {
            doc.session[0] = startSession(id, file, editor);
        }
        if (!file.getMacros().isEmpty()) {
            // a file's scripts run only when the person opening it says so: a file from
            // someone else is someone else's code
            CN.callSerially(() -> {
                if (Dialog.show("Scripts", "This file has " + file.getMacros().size()
                        + " script(s). Run them? They can change this file.", "Run", "Not now")) {
                    for (Map.Entry<String, String> m : file.getMacros().entrySet()) {
                        String out = scripting.run(m.getKey(), m.getValue(), file.getMacroSignature(m.getKey()));
                        if (out.length() > 0) {
                            com.codename1.io.Log.p(m.getKey() + ": " + out);
                        }
                    }
                    installFunctions.run();
                }
            });
        }

        AppMenus m = new AppMenus();
        final CommandSet cmds = doc.commands;
        appMenu(m, f);
        fileMenu(m, doc);
        final DocumentView sel = view;
        m.menu("Edit")
                .item("Undo", 'z', AppMenus.CMD, doc::undo).enabledWhen(() -> commandOn(cmds, "edit.undo"))
                .item("Redo", 'z', AppMenus.CMD | AppMenus.SHIFT, doc::redo)
                .enabledWhen(() -> commandOn(cmds, "edit.redo"))
                .separator()
                .system("Cut", Command.DESKTOP_ROLE_CUT, 'x', AppMenus.CMD,
                        view == null ? (cmds.get("edit.cut") == null ? null : () -> cmds.run("edit.cut", null))
                                : view::cutSelection)
                .enabledWhen(() -> AppMenus.editingText() || (sel != null ? sel.getSelection() != null
                        : commandOn(cmds, "edit.cut")))
                .system("Copy", Command.DESKTOP_ROLE_COPY, 'c', AppMenus.CMD,
                        view == null ? (cmds.get("edit.copy") == null ? null : () -> cmds.run("edit.copy", null))
                                : view::copySelection)
                .enabledWhen(() -> AppMenus.editingText() || (sel != null ? sel.getSelection() != null
                        : commandOn(cmds, "edit.copy")))
                .system("Paste", Command.DESKTOP_ROLE_PASTE, 'v', AppMenus.CMD,
                        view == null ? (cmds.get("edit.paste") == null ? null : () -> cmds.run("edit.paste", null))
                                : view::pasteClipboard)
                .enabledWhen(() -> AppMenus.editingText() || AppMenus.clipboardFull() && commandOn(cmds, "edit.paste"))
                // a sheet's values without the source's formats, as Paste and Match Style is
                .command(cmds, "edit.pasteValues", "Paste and Match Style", 'v', AppMenus.CMD | AppMenus.ALT
                        | AppMenus.SHIFT)
                .command(cmds, "edit.delete", "Delete", (char) 0, 0);
        if (view != null) {
            m.system("Select All", Command.DESKTOP_ROLE_SELECT_ALL, 'a', AppMenus.CMD, view::selectAll);
        } else {
            m.command(cmds, "edit.selectAll", "Select All", 'a', AppMenus.CMD);
        }
        m.separator().submenu("Find")
                .command(cmds, "edit.find", "Find...", 'f', AppMenus.CMD)
                .command(cmds, "edit.replace", "Find and Replace...", 'f', AppMenus.CMD | AppMenus.ALT)
                .command(cmds, "edit.findNext", "Find Next", 'g', AppMenus.CMD)
                .command(cmds, "edit.findPrevious", "Find Previous", 'g', AppMenus.CMD | AppMenus.SHIFT)
                .command(cmds, "edit.goTo", "Go to Cell...", 'g', AppMenus.CMD | AppMenus.ALT)
                .end();
        if (cmds.get("review.spelling") != null) {
            // the word processor's proofreader (com.codename1.spellcheck), as Pages lists it
            m.submenu("Spelling and Grammar")
                    .command(cmds, "review.spelling", "Check Document Now", ';', AppMenus.CMD)
                    .end();
        }
        if (Display.getInstance().isCharacterPaletteSupported()) {
            // the system's Character Viewer; AppKit's own entry is suppressed so it shows once
            m.separator().item("Emoji & Symbols", () -> Display.getInstance().showCharacterPalette());
        }
        if (view != null) {
            // a text selection or a typed word changes what Cut, Copy and the commands offer
            final AppMenus caretMenus = m;
            view.addCaretListener(e -> caretMenus.sync());
        }
        m.menu("Insert");
        // Alt-Cmd-A in every editor, as in Pages
        m.command(cmds, CommentCommands.INSERT, "Comment",
                CommentCommands.SHORTCUT_KEY, CommentCommands.SHORTCUT_MODIFIERS).separator();
        if (view != null) {
            final DocumentView v = view;
            m.item("Image...", () -> com.codenameone.office.edit.DocInserts.image(v))
                    .item("Table...", () -> com.codenameone.office.edit.DocInserts.askTable(v))
                    .item("Link...", 'k', AppMenus.CMD, () -> com.codenameone.office.edit.DocInserts.link(v))
                    .item("Today's Date", () -> com.codenameone.office.edit.DocInserts.date(v))
                    .separator();
        } else {
            m.command(cmds, "insert.image", "Image...", (char) 0, 0)
                    .command(cmds, "insert.chart", "Chart...", (char) 0, 0)
                    .command(cmds, "chart.insert", "Chart...", (char) 0, 0)
                    .command(cmds, "insert.textBox", "Text Box", (char) 0, 0)
                    .command(cmds, "cell.insertFunction", "Function...", (char) 0, 0)
                    .command(cmds, "cell.comment", "Comment", 'm', AppMenus.CMD | AppMenus.ALT)
                    .submenu("Shape")
                    .command(cmds, "insert.rect", "Rectangle", (char) 0, 0)
                    .command(cmds, "insert.ellipse", "Ellipse", (char) 0, 0)
                    .command(cmds, "insert.triangle", "Triangle", (char) 0, 0)
                    .command(cmds, "insert.line", "Line", (char) 0, 0)
                    .command(cmds, "insert.arrow", "Arrow", (char) 0, 0)
                    .end()
                    .separator();
        }
        m.submenu("Live Part");
        for (final PartKind k : PartKind.values()) {
            if (view == null || k != PartKind.DOCUMENT) {
                m.item(k.getLabel(), () -> insert(editor, k));
            }
        }
        m.end();
        if (view != null) {
            final DocumentView v = view;
            formatMenu(m, v, strips);
        } else {
            m.menu("Format").submenu("Font")
                    .command(cmds, "format.bold", "Bold", 'b', AppMenus.CMD)
                    .command(cmds, "format.italic", "Italic", 'i', AppMenus.CMD)
                    .command(cmds, "format.underline", "Underline", 'u', AppMenus.CMD)
                    .command(cmds, "format.font", "Font...", 't', AppMenus.CMD)
                    .command(cmds, "format.size", "Size...", (char) 0, 0)
                    .command(cmds, "format.color", "Color...", (char) 0, 0)
                    .end()
                    .submenu("Text")
                    .command(cmds, "format.bullets", "Bulleted List", '8', AppMenus.CMD | AppMenus.SHIFT)
                    .command(cmds, "format.numbering", "Numbered List", '7', AppMenus.CMD | AppMenus.SHIFT)
                    .command(cmds, "format.lineSpacing", "Line Spacing...", (char) 0, 0)
                    .end()
                    .command(cmds, "edit.clearFormat", "Clear Formatting", (char) 0, 0);
        }
        final com.codename1.ui.table.DataGrid grid = EditorTools.grid(editor);
        if (grid != null) {
            m.menu("Format").submenu("Number");
            for (final String[] fmt : ToolStrips.numberFormats()) {
                m.item(fmt[0], () -> ToolStrips.format(grid, fmt[1]));
            }
            m.end()
                    .command(cmds, "cell.merge", "Merge Cells", (char) 0, 0)
                    .command(cmds, "cell.unmerge", "Unmerge Cells", (char) 0, 0);
            m.menu("Table")
                    .command(cmds, "row.insertAbove", "Insert Row Above", (char) 0, 0)
                    .command(cmds, "row.insertBelow", "Insert Row Below", (char) 0, 0)
                    .command(cmds, "column.insertLeft", "Insert Column Left", (char) 0, 0)
                    .command(cmds, "column.insertRight", "Insert Column Right", (char) 0, 0)
                    .separator()
                    .command(cmds, "row.delete", "Delete Row", (char) 0, 0)
                    .command(cmds, "column.delete", "Delete Column", (char) 0, 0)
                    .separator()
                    .command(cmds, "row.hide", "Hide Rows", (char) 0, 0)
                    .command(cmds, "row.unhide", "Unhide Rows", (char) 0, 0)
                    .command(cmds, "column.hide", "Hide Columns", (char) 0, 0)
                    .command(cmds, "column.unhide", "Unhide Columns", (char) 0, 0)
                    .command(cmds, "column.autoFit", "Fit Column to Contents", (char) 0, 0)
                    .separator()
                    .command(cmds, "data.sortAsc", "Sort Ascending", (char) 0, 0)
                    .command(cmds, "data.sortDesc", "Sort Descending", (char) 0, 0)
                    .command(cmds, "data.filter", "Filter by This Cell", (char) 0, 0)
                    .command(cmds, "data.clearFilter", "Show All Rows", (char) 0, 0);
            m.menu("Sheet")
                    .command(cmds, "sheet.new", "New Sheet", (char) 0, 0)
                    .command(cmds, "sheet.duplicate", "Duplicate Sheet", (char) 0, 0)
                    .command(cmds, "sheet.rename", "Rename Sheet...", (char) 0, 0)
                    .command(cmds, "sheet.color", "Tab Color...", (char) 0, 0)
                    .separator()
                    .command(cmds, "sheet.moveLeft", "Move Sheet Left", (char) 0, 0)
                    .command(cmds, "sheet.move", "Move Sheet Right", (char) 0, 0)
                    .separator()
                    .command(cmds, "sheet.protect", "Protect Sheet...", (char) 0, 0)
                    .command(cmds, "sheet.delete", "Delete Sheet", (char) 0, 0);
        }
        // Arrange: what has a stacking order -- a slide's objects and a drawing's shapes
        if (cmds.get("arrange.front") != null || cmds.get("arrange.back") != null) {
            m.menu("Arrange")
                    .command(cmds, "arrange.front", "Bring to Front", 'f', AppMenus.CMD | AppMenus.SHIFT)
                    .command(cmds, "arrange.back", "Send to Back", 'b', AppMenus.CMD | AppMenus.SHIFT)
                    .separator()
                    .command(cmds, "arrange.group", "Group", 'g', AppMenus.CMD | AppMenus.ALT)
                    .command(cmds, "edit.duplicate", "Duplicate", 'd', AppMenus.CMD);
        }
        viewMenu(m, doc);
        final com.codename1.presentation.SlideView slides = EditorTools.slideView(editor);
        if (slides != null) {
            m.menu("Slide")
                    .item("Play Slideshow", 'p', AppMenus.CMD | AppMenus.ALT,
                            () -> ToolStrips.present(slides.getModel(), slides.getSlideIndex()))
                    .item("Play from Start", 'p', AppMenus.CMD | AppMenus.ALT | AppMenus.SHIFT,
                            () -> ToolStrips.present(slides.getModel(), 0))
                    .item("Play Recording", () -> play(slides, false, true))
                    .enabledWhen(() -> slides.getModel().getPresentation().hasRecording())
                    .item("Record Slideshow", () -> com.codenameone.office.edit.Presenting.record(
                            slides.getModel(), slides.getSlideIndex()))
                    .item("Clear Recording", () -> slides.getModel().setPresentation(
                            slides.getModel().getPresentation().withoutRecording()))
                    .enabledWhen(() -> slides.getModel().getPresentation().hasRecording())
                    .item("Rehearse Slideshow", () -> play(slides, true, false))
                    .command(cmds, "slide.hide", "Skip Slide", (char) 0, 0)
                    .separator()
                    .item("New Slide", 'n', AppMenus.CMD | AppMenus.SHIFT,
                            () -> ToolStrips.addSlide(slides, slides.getModel()))
                    .item("Duplicate Slide", () -> {
                        slides.getModel().duplicateSlide(slides.getSlideIndex());
                        slides.setSlideIndex(slides.getSlideIndex() + 1);
                    })
                    .item("Delete Slide", () -> ToolStrips.deleteSlide(slides, slides.getModel()))
                    .separator()
                    .command(cmds, "slide.layout", "Layout...", (char) 0, 0)
                    .command(cmds, "slide.background", "Background...", (char) 0, 0)
                    .command(cmds, "slide.transition", "Transition...", (char) 0, 0)
                    .command(cmds, "slide.size", "Slide Size...", (char) 0, 0)
                    .separator()
                    .item("Text Box", slides::addTextBox);
        }
        m.menu("Tools");
        if (strips.getCommands() != null) {
            // the user's key bindings, from Customize the keyboard
            com.codenameone.office.commands.Customizations.install(f, strips.getCommands());
        }
        // Cmd-J is Justify, as in Word, so the assistant takes Cmd-Shift-J
        m.item("Assistant...", 'j', AppMenus.CMD | AppMenus.SHIFT, () -> new AiPanel(tools).show(f))
                .item("Scripts...", () -> ScriptConsole.show(f, file, editor, scripting, installFunctions))
                .command(cmds, "tools.autocorrect", "AutoCorrect...", (char) 0, 0)
                .command(cmds, "tools.customizeKeyboard", "Customize Keyboard...", (char) 0, 0);
        // after Tools, so what Tools lists by name is not listed again under Review
        sectionMenus(m, cmds);
        windowMenu(m);
        helpMenu(m, strips.getCommands(), f, editor.getKind());
        m.install(f);
        if (!CN.isDesktop()) {
            closeOnBack(f, doc::close);
        }
        f.show();
        strips.refresh();
        // the first open of each editor offers its tour, once; Help keeps it after that
        final PartKind tourKind = editor.getKind();
        com.codenameone.office.ui.TourBanner.offer(doc.shell, tourKind,
                () -> CN.callSerially(() -> com.codenameone.office.ui.Tours.play(f, tourKind, null)));
        // the page itself takes the keyboard, so the caret blinks where typing goes
        final com.codename1.ui.Component focus = view != null ? view : editor.getComponent();
        CN.callSerially(focus::requestFocus);
    }

    // Format, grouped as Pages groups it: Font, Text (alignment and direction), Paragraph
    private void formatMenu(AppMenus m, final DocumentView v, final ToolStrips tools) {
        m.menu("Format").submenu("Font")
                .item("Bold", 'b', AppMenus.CMD, () -> fmt(v, DocFormat.BOLD, tools))
                .item("Italic", 'i', AppMenus.CMD, () -> fmt(v, DocFormat.ITALIC, tools))
                .item("Underline", 'u', AppMenus.CMD, () -> fmt(v, DocFormat.UNDERLINE, tools))
                .item("Strikethrough", 'x', AppMenus.CMD | AppMenus.SHIFT, () -> fmt(v, DocFormat.STRIKE, tools))
                .end()
                .submenu("Text");
        String[] labels = {"Align Left", "Center", "Align Right", "Justify"};
        String[] aligns = {com.codename1.wordprocessing.Paragraph.LEFT, com.codename1.wordprocessing.Paragraph.CENTER,
            com.codename1.wordprocessing.Paragraph.RIGHT, com.codename1.wordprocessing.Paragraph.JUSTIFY};
        char[] keys = {'l', 'e', 'r', 'j'};
        for (int i = 0; i < labels.length; i++) {
            final String a = aligns[i];
            // Cmd-L/E/R/J, Word's own alignment keys; Right is the margin, not the
            // reading direction, which is "Right to Left Paragraph" below
            m.item(labels[i], keys[i], AppMenus.CMD, () -> {
                DocFormat.setAlign(v, a);
                tools.refresh();
            });
        }
        m.separator()
                .item("Right to Left Paragraph", () -> {
                    v.setParagraphDirection(!v.isRightToLeftAtCaret());
                    tools.refresh();
                })
                .end()
                .submenu("Paragraph");
        for (int i = 0; i < DocFormat.styleCount(); i++) {
            final int n = i;
            char key = i == 0 ? '0' : i >= 2 && i <= 4 ? (char) ('1' + i - 2) : (char) 0;
            m.item(DocFormat.styleLabel(i), key, AppMenus.CMD | AppMenus.ALT, () -> {
                DocFormat.setStyle(v, n);
                tools.refresh();
            });
        }
        m.separator()
                .item("Bulleted List", '8', AppMenus.CMD | AppMenus.SHIFT, () -> {
                    DocFormat.toggleList(v, com.codename1.wordprocessing.Paragraph.BULLET);
                    tools.refresh();
                })
                .item("Numbered List", '7', AppMenus.CMD | AppMenus.SHIFT, () -> {
                    DocFormat.toggleList(v, com.codename1.wordprocessing.Paragraph.NUMBERED);
                    tools.refresh();
                })
                .end();
    }

    private static void fmt(DocumentView v, int attr, ToolStrips tools) {
        DocFormat.toggle(v, attr);
        tools.refresh();
    }

    /// Opens a part embedded in the open document in a full editor of its own: the page
    /// shows the part as a picture, so this is where it is drawn, typed or calculated in.
    /// Done writes it back into the file and redraws its picture.
    private void editEmbed(final OpenDoc doc, final DocumentView page, final String partId) {
        final OfficeFile.Part part = doc.file.getPart(partId);
        if (part == null) {
            return;
        }
        final PartEditor sub;
        try {
            sub = PartEditors.open(part.getKind(), part.getData());
        } catch (IOException ex) {
            Trouble.show("Cannot open", ex);
            return;
        }
        final Form f = new Form(part.getKind().getLabel(), new BorderLayout());
        final Runnable done = () -> {
            try {
                doc.file.setPartData(partId, sub.save());
            } catch (IOException ex) {
                Trouble.show("Cannot keep the changes", ex);
                return;
            }
            page.refreshEmbeds();
            doc.edited();
            doc.form.showBack();
            CN.callSerially(page::requestFocus);
        };
        ToolStrips subTools = new ToolStrips(sub);
        List<com.codename1.ui.Component> strip = subTools.build(
                () -> sub.undo(), () -> sub.redo(), k -> insert(sub, k));
        EditorShell shell = new EditorShell(f, part.getKind(), part.getKind().getLabel() + " in "
                + doc.file.getTitle(), sub.getComponent(), strip, EditorShell.embedded(done));
        shell.setSaveStatus("Changes go into the document when you press Done");
        Appearance.decorate(sub.getComponent());
        AppMenus m = new AppMenus();
        appMenu(m, f);
        m.menu("File").item("Done", 'w', AppMenus.CMD, done);
        m.menu("Edit")
                .item("Undo", 'z', AppMenus.CMD, () -> sub.undo())
                .item("Redo", 'z', AppMenus.CMD | AppMenus.SHIFT, () -> sub.redo());
        // a part's window has its own View menu for the look, as every other window does
        viewMenu(m, null);
        helpMenu(m, null, f, null);
        m.install(f);
        f.addKeyListener(27, e -> done.run());
        f.show();
        subTools.refresh();
        CN.callSerially(sub.getComponent()::requestFocus);
    }

    // whether an editor command can run now; true when the editor has no such command, so
    // an entry without one is left to its own action
    private static boolean commandOn(CommandSet cmds, String id) {
        com.codenameone.office.commands.OfficeCommand c = cmds.get(id);
        return c == null || c.isEnabled();
    }

    // the Slide menu's Rehearse (the presenter's view: next slide, notes and the clock) and
    // Play Recording (the deck's recorded narration from the start) go through the same
    // Presenting entry point as Play Slideshow, so they get its windows, control bar and clock
    private static void play(com.codename1.presentation.SlideView slides, boolean rehearse, boolean recording) {
        com.codenameone.office.edit.Presenting.start(slides.getModel(),
                recording ? 0 : slides.getSlideIndex(), rehearse);
    }

    private static void insert(PartEditor editor, PartKind k) {
        if (!editor.embed(k)) {
            Dialog.show("Insert", k.getLabel() + " parts cannot be placed inside this kind of file yet.",
                    "OK", null);
        }
    }

    /// Starts collaboration on an open file, with an offline log keyed by its storage id.
    private static String newReplica() {
        return Long.toString(System.currentTimeMillis(), 36) + Integer.toString(RANDOM.nextInt(1 << 30), 36);
    }

    /// A drive session whose content arrived, waiting for its editor to open.
    private static final class JoinedSession {
        final com.codenameone.office.sync.drive.DriveSession session;
        final com.codename1.collab.CollabDocument doc;
        final String code;

        JoinedSession(com.codenameone.office.sync.drive.DriveSession session, com.codename1.collab.CollabDocument doc,
                String code) {
            this.session = session;
            this.doc = doc;
            this.code = code;
        }
    }

    private final Map<OfficeFile, JoinedSession> joinedSessions = new java.util.IdentityHashMap<OfficeFile, JoinedSession>();

    // joins an encrypted drive session by its code (null asks for it): a new empty editor
    // of the kind the code names is opened once the session's snapshot has arrived
    private void joinDriveSession(String code) {
        if (!(storage instanceof com.codenameone.office.storage.CloudProvider)) {
            return;
        }
        com.codenameone.office.sync.drive.DriveSessionUi.showJoin(
                (com.codenameone.office.storage.CloudProvider) storage, newReplica(), code,
                (kind, session, cdoc, joinCode) -> {
                    PartKind k = PartKind.DOCUMENT;
                    for (PartKind p : PartKind.values()) {
                        if (p.name().equals(kind)) {
                            k = p;
                        }
                    }
                    OfficeFile file = new OfficeFile(k, "Shared " + k.getLabel());
                    joinedSessions.put(file, new JoinedSession(session, cdoc, joinCode));
                    open(null, file);
                });
    }

    private static CollabSession startSession(String id, OfficeFile file, PartEditor editor) {
        OpLog log = id == null ? null : new OpLog("office-pending-" + id);
        return CollabSession.start(file, editor, newReplica(), log);
    }

    // the server says the document changed form under an open session: find out whether it
    // is still encrypted and reconnect with the matching key state
    static void rekeyAfterChange(ServerStorageProvider server, String id, RelayTransport relay) {
        try {
            boolean wasSealed = relay.isSealed();
            boolean sealedNow = server.refreshEncryption(id);
            if (wasSealed && !sealedNow && !server.isOwner(id)
                    && !Dialog.show("Server processing is on", "The owner let the server read this document, "
                    + "so what you type from now on is no longer end-to-end encrypted. Your edits wait on this "
                    + "device until you continue.", "Continue", "Not now")) {
                // the edits stay in the local log and go out the next time it is opened
                relay.goOffline();
                return;
            }
            relay.rekey(sealedNow ? server.liveCrypto(id) : null);
        } catch (IOException ex) {
            relay.goOffline();
            Trouble.show("Live editing is off", ex);
        }
    }

    // a server document is always live: the relay starts the session once the server has
    // said whether anyone seeded it (see CollabSession.join)
    private static RelayTransport startRelay(String id, final OfficeFile file, final PartEditor editor,
            final LiveEditing live, DocumentCrypto crypto) {
        final String replica = newReplica();
        // every edit is written here before it is sent, and leaves only when the server
        // confirms it stored it; edits from an earlier visit that never got through are
        // still here and go out on this connection
        final OpLog log = new OpLog("office-pending-server-" + id);
        // a deck's clips travel as blobs beside the session, sealed under the document key
        // when the document is end-to-end encrypted; a joiner fetches each when it is played
        final com.codenameone.office.sync.ClipBlobs blobs = new com.codenameone.office.sync.ClipBlobs(
                new com.codenameone.office.server.RelayClipStore(OfficeServer.documents(), id),
                crypto == null ? null : crypto.clipSealer(replica));
        RelayTransport relay = new RelayTransport(id,
                (snap, ops, owner) -> CollabSession.join(file, editor, replica, log, snap, ops, owner, blobs), live);
        live.setOnSaveCopy(() -> {
            try {
                file.setPartData(file.getRoot().getId(), editor.save());
                byte[] thumb = file.isConfirmIdentity() ? new byte[0]
                        : com.codenameone.office.ui.Thumbnails.render(editor);
                if (thumb.length > 0) {
                    file.setThumbnail(thumb);
                }
                new LocalStorageProvider().save(null, file.getTitle() + " (copy)", file.toBytes());
                Dialog.show("Saved", "A copy is in the files on this device", "OK", null);
            } catch (IOException ex) {
                Trouble.show("Cannot save", ex);
            }
        });
        if (crypto != null) {
            relay.setCrypto(crypto, replica);
        }
        live.start(relay);
        return relay;
    }
}
