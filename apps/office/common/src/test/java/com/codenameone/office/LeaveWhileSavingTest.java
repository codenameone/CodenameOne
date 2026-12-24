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

import com.codename1.testing.junit.CodenameOneTest;
import com.codename1.ui.CN;
import com.codename1.ui.Display;
import com.codename1.ui.Form;
import com.codename1.ui.table.DataGrid;
import com.codenameone.office.commands.Ask;
import com.codenameone.office.e2ee.DeviceIdentity;
import com.codenameone.office.e2ee.NeverAnsweringSecureStorage;
import com.codenameone.office.model.OfficeFile;
import com.codenameone.office.model.PartKind;
import com.codenameone.office.server.OfficeTestServer;
import com.codenameone.office.server.ServerStorageProvider;
import com.codenameone.office.server.StoragePage;
import com.codenameone.office.storage.LocalStorageProvider;
import com.codenameone.office.storage.StorageProvider;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import java.lang.reflect.Field;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/// A new file on the Office server, closed with the back arrow (Cmd-W and Android's Back
/// close it the same way). After a first sign-in on an iPhone the arrow did nothing: the
/// save waited for this device's encryption keys, which never came, and every later tap
/// saved again inside the save before it -- the editor could not be left at all.
@CodenameOneTest
public class LeaveWhileSavingTest {
    private static OfficeApp app;

    @BeforeAll
    public static void start() throws Exception {
        // the autosave tests wait for one, so autosave is on here whatever an earlier
        // class left behind
        autosaveWas = com.codename1.io.Preferences.get("office.autosave", true);
        com.codename1.io.Preferences.set("office.autosave", true);
        com.codenameone.office.ui.OfficeScreensTest.installTheme();
        UserInput.onEdt(() -> {
            app = new OfficeApp();
            app.init(null);
            app.start();
        });
        UserInput.settle();
        // a question nobody expected is answered Save rather than left open forever
        Ask.setAnswers(new Ask.Answers() {
            @Override
            public String value(String title) {
                return null;
            }

            @Override
            public int choice(String title, String[] labels) {
                return 0;
            }

            @Override
            public void told(String title, String text) {
            }
        });
    }

    @AfterAll
    public static void stopAnswering() {
        Ask.setAnswers(null);
        com.codename1.io.Preferences.set("office.autosave", autosaveWas);
    }

    private static boolean autosaveWas;

    @AfterEach
    public void backToTheDevice() throws Exception {
        use(new LocalStorageProvider());
    }

    // the file list shows `p`, as choosing it in Locations does once signed in
    private static void use(final StorageProvider p) throws Exception {
        final Field f = OfficeApp.class.getDeclaredField("storage");
        f.setAccessible(true);
        UserInput.onEdt(() -> {
            try {
                f.set(app, p);
            } catch (IllegalAccessException ex) {
                throw new IllegalStateException(ex);
            }
            app.showFiles();
        });
        UserInput.settle();
    }

    // a new sheet with something typed into its first cell
    private static Form newSheetWithAnEdit(String title) {
        UserInput.onEdt(() -> app.open(null, new OfficeFile(PartKind.SHEET, title)));
        UserInput.settle();
        DataGrid grid = UserInput.byType(DataGrid.class);
        assertNotNull(grid, "the sheet is shown");
        int[] p = UserInput.centre(grid);
        UserInput.click(p[0], p[1]);
        UserInput.key(Display.getInstance().getKeyCode(Display.GAME_FIRE));
        UserInput.key('Z');
        UserInput.key('q');
        UserInput.click(p[0], p[1] + 120);
        UserInput.settle();
        return CN.getCurrentForm();
    }

    // what a wait for the guide saw instead: the form, whether a save went out at all,
    // and the settings and screen an earlier test class could have left behind
    private static String onShow(OfficeTestServer server) {
        Form f = CN.getCurrentForm();
        return f.getTitle() + " (" + f.getClass().getName() + "), saves refused: " + server.refusedSaves()
                + ", autosave: " + com.codename1.io.Preferences.get("office.autosave", true)
                + ", screen " + CN.getDisplayWidth() + "x" + CN.getDisplayHeight()
                + ", focus: " + (f.getFocused() == null ? "none" : f.getFocused().getClass().getName());
    }

        private interface Check {
        boolean holds();
    }

    // true once `c` holds on the EDT, polled for up to `ms`
    private static boolean within(long ms, final Check c) throws InterruptedException {
        long end = System.currentTimeMillis() + ms;
        final boolean[] seen = new boolean[1];
        while (System.currentTimeMillis() < end) {
            CN.callSeriallyAndWait(() -> seen[0] = c.holds(), 5000);
            if (seen[0]) {
                return true;
            }
            Thread.sleep(50);
        }
        return false;
    }

    @Test
    public void aNewFileClosesWhileThisDevicesKeysAreStillBeingMade() throws Exception {
        final String user = "leave-" + System.nanoTime() + "@example.com";
        final OfficeTestServer server = new OfficeTestServer();
        final NeverAnsweringSecureStorage keychain = new NeverAnsweringSecureStorage();
        final ServerStorageProvider[] p = new ServerStorageProvider[1];
        UserInput.onEdt(() -> DeviceIdentity.useStorage(keychain));
        try {
            UserInput.onEdt(() -> p[0] = server.keysPending(user));
            use(p[0]);
            final Form doc = newSheetWithAnEdit("Plan");
            final boolean[] returned = new boolean[1];
            CN.callSeriallyAndWait(() -> {
                app.closeOpenFile();
                returned[0] = true;
            }, 5000);
            assertTrue(returned[0], "closing waited for the encryption keys");
            assertTrue(within(5000, () -> CN.getCurrentForm() != doc), "the file list is back"); //NOPMD CompareObjectsWithEquals - the form shown
            assertEquals(0, server.documents(), "nothing reached the server before it could be sealed");
            assertTrue(within(1000, () -> p[0].keysPending()), "the keychain has still not answered");
        } finally {
            keychain.release();
        }
        assertTrue(within(20000, () -> !p[0].keysPending() && server.documents() == 1),
                "sent once the keys came");
        assertTrue(server.allSealed(), "and sealed");
        final String[] title = new String[1];
        UserInput.onEdt(() -> {
            try {
                title[0] = OfficeFile.read(p[0].load(server.onlyId())).getTitle();
            } catch (java.io.IOException ex) {
                throw new IllegalStateException(ex);
            }
            DeviceIdentity.useStorage(null);
        });
        assertEquals("Plan", title[0]);
    }

    @Test
    public void closingAgainWhileTheSaveIsOnItsWaySavesOnceAndLeaves() throws Exception {
        final String user = "slow-" + System.nanoTime() + "@example.com";
        final OfficeTestServer server = new OfficeTestServer();
        final ServerStorageProvider[] p = new ServerStorageProvider[1];
        UserInput.onEdt(() -> p[0] = server.withKeys(user));
        use(p[0]);
        final Form doc = newSheetWithAnEdit("Budget");
        server.hold(true);
        try {
            // the save waits for the server with the EDT still serving taps
            CN.callSerially(() -> app.closeOpenFile());
            assertTrue(within(5000, () -> server.heldCount() == 1), "the save went out");
            // a second tap on the arrow while it is on its way
            CN.callSerially(() -> app.closeOpenFile());
            UserInput.settle();
            assertEquals(1, server.heldCount(), "the second tap did not save again inside the first save");
        } finally {
            server.hold(false);
            UserInput.onEdt(server::release);
            // whatever a nested save sent meanwhile is answered too, so nothing is left waiting
            UserInput.settle();
            UserInput.onEdt(server::release);
        }
        assertTrue(within(5000, () -> CN.getCurrentForm() != doc), "it leaves once the save is done"); //NOPMD CompareObjectsWithEquals - the form shown
        UserInput.settle();
        assertEquals(1, server.documents(), "one file on the server, not one per tap");
    }

    // A full account refused the save made on closing. The close used to stop on "Cannot save:
    // this file is larger than the server accepts... Leave without the latest changes?" --
    // the wrong reason, and an untrue warning, since the refused edit is kept on the device.
    @Test
    public void aFullAccountLeavesTheFileForTheGuideAndKeepsTheEdit() throws Exception {
        final String user = "full-" + System.nanoTime() + "@example.com";
        final OfficeTestServer server = new OfficeTestServer();
        final ServerStorageProvider[] p = new ServerStorageProvider[1];
        UserInput.onEdt(() -> p[0] = server.full(user));
        use(p[0]);
        UserInput.onEdt(OfficeTestServer::resetStorageGuide);
        final Form doc = newSheetWithAnEdit("Quota");
        CN.callSerially(() -> app.closeOpenFile());
        assertTrue(within(5000, () -> StoragePage.FULL_TITLE.equals(CN.getCurrentForm().getTitle())),
                "the storage-full guide, not a dialog: " + CN.getCurrentForm().getTitle());
        Form guide = CN.getCurrentForm();
        // and it stays: on the phone it showed while the file list loaded, then the list covered it
        Thread.sleep(1500);
        UserInput.onEdt(() -> { });
        assertTrue(CN.getCurrentForm() == guide, "the guide stays on show, not covered by: " //NOPMD CompareObjectsWithEquals - the form shown
                + CN.getCurrentForm().getTitle());
        assertNotNull(UserInput.byName("full.kept"), "the guide says the edit is kept");
        assertEquals(0, server.documents(), "nothing reached the full account");
        final java.util.List<com.codenameone.office.storage.FileEntry> listed = new java.util.ArrayList<>();
        UserInput.onEdt(() -> {
            try {
                listed.addAll(p[0].list());
            } catch (java.io.IOException ex) {
                throw new IllegalStateException(ex);
            }
        });
        assertEquals(1, listed.size(), "the refused file is still listed, from the device");
        assertTrue(guide != doc); //NOPMD CompareObjectsWithEquals - the form shown
    }

    // found on the phone: the autosave a full account refused said "Not saved yet; it tries
    // again on the next change" -- no reason, no way out -- and the guide never came
    @Test
    public void aFullAccountsAutosaveBringsTheGuideOnceAndBackReturnsToTheFile() throws Exception {
        final String user = "fullauto-" + System.nanoTime() + "@example.com";
        final OfficeTestServer server = new OfficeTestServer();
        final ServerStorageProvider[] p = new ServerStorageProvider[1];
        UserInput.onEdt(() -> p[0] = server.full(user));
        use(p[0]);
        UserInput.onEdt(OfficeTestServer::resetStorageGuide);
        final Form doc = newSheetWithAnEdit("Autosaved");
        assertTrue(within(6000, () -> StoragePage.FULL_TITLE.equals(CN.getCurrentForm().getTitle())),
                "the autosave's refusal brings the guide: " + onShow(server));
        assertNotNull(UserInput.byName("full.kept"), "the guide says the edit is kept");
        final Form guide = CN.getCurrentForm();
        UserInput.onEdt(() -> guide.getBackCommand().actionPerformed(null));
        assertTrue(within(5000, () -> CN.getCurrentForm() == doc), "Back returns to the file"); //NOPMD CompareObjectsWithEquals - the form shown
        // a second refusal meanwhile is the status's alone
        DataGrid grid = UserInput.byType(DataGrid.class);
        int[] at = UserInput.centre(grid);
        UserInput.click(at[0], at[1]);
        UserInput.key(Display.getInstance().getKeyCode(Display.GAME_FIRE));
        UserInput.key('w');
        UserInput.click(at[0], at[1] + 120);
        Thread.sleep(3500);
        UserInput.onEdt(() -> { });
        assertTrue(CN.getCurrentForm() == doc, "once until there is room: " //NOPMD CompareObjectsWithEquals - the form shown
                + CN.getCurrentForm().getTitle());
        assertEquals(0, server.documents(), "nothing reached the full account");
    }

    // found on the phone after the server was reset: the refused sign-in's "Sign in" page came
    // up while the file list was loading, and the list -- reading only "Cannot list files" --
    // was shown over it
    @Test
    public void aPageShownWhileTheListLoadsIsNotCoveredByTheList() throws Exception {
        final Form[] signIn = new Form[1];
        final LocalStorageProvider real = new LocalStorageProvider();
        use((StorageProvider) java.lang.reflect.Proxy.newProxyInstance(StorageProvider.class.getClassLoader(),
                new Class<?>[]{StorageProvider.class}, (proxy, m, args) -> {
                    if ("list".equals(m.getName())) {
                        signIn[0] = new Form("Sign in");
                        signIn[0].show();
                        throw new java.io.IOException("Sign in to the server again");
                    }
                    try {
                        return m.invoke(real, args);
                    } catch (java.lang.reflect.InvocationTargetException ex) {
                        throw ex.getCause();
                    }
                }));
        UserInput.settle();
        assertTrue(CN.getCurrentForm() == signIn[0], "the page stays: " //NOPMD CompareObjectsWithEquals - the form shown
                + CN.getCurrentForm().getTitle());
        use(new LocalStorageProvider());
    }

    // found on the phone: a server reset refuses the kept sign-in while this device's step runs
    // at start; "Sign in" on "Signed out" showed the page, and the step finishing then showed
    // the files over it
    @Test
    public void aRefusalWhileStartingLeavesTheSignInPageOnShow() throws Exception {
        final java.lang.reflect.Method home = OfficeApp.class.getDeclaredMethod("homeAfterRestore", int.class);
        home.setAccessible(true);
        final Field refusals = OfficeApp.class.getDeclaredField("refusals");
        refusals.setAccessible(true);
        final Field homeForm = OfficeApp.class.getDeclaredField("homeForm");
        homeForm.setAccessible(true);
        final Form[] signIn = new Form[1];
        final Object[] files = new Object[3];
        UserInput.onEdt(() -> {
            try {
                files[0] = homeForm.get(app);
                int before = refusals.getInt(app);
                // what the refusal does: counted, and its sign-in page shown
                refusals.setInt(app, before + 1);
                signIn[0] = new Form("Sign in");
                signIn[0].show();
                home.invoke(app, before);
                files[1] = homeForm.get(app);
            } catch (ReflectiveOperationException ex) {
                throw new IllegalStateException(ex);
            }
        });
        UserInput.settle();
        assertTrue(CN.getCurrentForm() == signIn[0], "the sign-in page stays: " //NOPMD CompareObjectsWithEquals - the form shown
                + CN.getCurrentForm().getTitle());
        assertTrue(files[1] == files[0], "and no file list was built over it"); //NOPMD CompareObjectsWithEquals - the same form
        // with no refusal on the way, the step ends on the files as before
        UserInput.onEdt(() -> {
            try {
                home.invoke(app, refusals.getInt(app));
                files[2] = homeForm.get(app);
            } catch (ReflectiveOperationException ex) {
                throw new IllegalStateException(ex);
            }
        });
        UserInput.settle();
        assertTrue(files[2] != files[0], "no refusal: the files are shown"); //NOPMD CompareObjectsWithEquals - a new form
        if (CN.getCurrentForm() instanceof com.codename1.ui.Dialog) {
            UserInput.onEdt(((com.codename1.ui.Dialog) CN.getCurrentForm())::dispose);
            UserInput.settle();
        }
    }

    // found on the phone: with room again, "Try again" sent every kept file up and the guide
    // stayed, still saying "Your storage is full"; with no room it said nothing at all
    @Test
    public void tryAgainSaysWhenThereIsStillNoRoomAndLeavesOnceTheEditWentUp() throws Exception {
        final String user = "retry-" + System.nanoTime() + "@example.com";
        final OfficeTestServer server = new OfficeTestServer();
        final ServerStorageProvider[] p = new ServerStorageProvider[1];
        UserInput.onEdt(() -> p[0] = server.full(user));
        use(p[0]);
        UserInput.onEdt(OfficeTestServer::resetStorageGuide);
        final Form doc = newSheetWithAnEdit("Retried");
        assertTrue(within(6000, () -> StoragePage.FULL_TITLE.equals(CN.getCurrentForm().getTitle())),
                "the guide: " + onShow(server));
        final Form guide = CN.getCurrentForm();
        int[] retry = UserInput.centre(UserInput.byName("full.retry"));
        UserInput.click(retry[0], retry[1]);
        UserInput.settle();
        assertTrue(CN.getCurrentForm() == guide, "still full: the guide stays, not " + CN.getCurrentForm().getTitle()); //NOPMD CompareObjectsWithEquals - the form shown
        com.codename1.ui.Component still = UserInput.byName("full.still");
        assertTrue(still != null && still.isVisible() && !still.isHidden() && still.getHeight() > 0,
                "and says there is still no room");

        server.room();
        retry = UserInput.centre(UserInput.byName("full.retry"));
        UserInput.click(retry[0], retry[1]);
        assertTrue(within(5000, () -> CN.getCurrentForm() == doc), "room again: back to the file, not " //NOPMD CompareObjectsWithEquals - the form shown
                + CN.getCurrentForm().getTitle());
        assertEquals(1, server.documents(), "the kept edit went up");
    }
}
