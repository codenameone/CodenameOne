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

import com.codename1.components.SpanLabel;
import com.codename1.testing.junit.CodenameOneTest;
import com.codename1.ui.Button;
import com.codename1.ui.Dialog;
import com.codename1.ui.Display;
import com.codename1.ui.Form;
import com.codename1.ui.Label;
import com.codename1.ui.TextField;
import com.codenameone.office.e2ee.DeviceIdentity;
import com.codenameone.office.e2ee.RecoveryKey;
import com.codenameone.office.server.OfficeTestServer;
import com.codenameone.office.server.ServerStorageProvider;
import com.codenameone.office.ui.DeviceSetupForm;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/// The account-device steps after a sign-in. They were dialogs: the recovery key was typed
/// into one under the phone's keyboard, the confirming button sat on the left on iOS, the
/// key shown once could be neither copied nor read whole on a phone (it wrapped inside a
/// group), and "Done" left a waiting device unapproved without a word. They are a page now,
/// and every path through it is driven here against the in-memory server.
@CodenameOneTest
public class DeviceSetupPagesTest {
    private static Form home;

    // the app started as it starts for a person, so the pages get the forms it makes
    @BeforeAll
    public static void start() throws Exception {
        com.codenameone.office.ui.OfficeScreensTest.installTheme();
        UserInput.onEdt(() -> {
            OfficeApp app = new OfficeApp();
            app.init(null);
            app.start();
        });
        UserInput.settle();
        UserInput.onEdt(() -> home = Display.getInstance().getCurrent());
    }

    @AfterEach
    public void backHome() {
        UserInput.onEdt(() -> home.showBack());
        UserInput.settle();
    }

    @Test
    public void theFirstDeviceShowsItsRecoveryKeyOnAPageThatCopiesIt() {
        final ServerStorageProvider first = new OfficeTestServer().withKeys(user());
        Ran ran = show(first);
        assertOnAPage("Recovery key");
        String shown = ((SpanLabel) UserInput.byName("device.recoveryKey")).getText();
        // groups of four split by spaces, so a narrow screen wraps between groups, never in one
        String[] groups = shown.split(" ");
        assertEquals(16, groups.length, shown);
        for (String g : groups) {
            assertEquals(4, g.length(), shown);
        }
        assertNotNull(RecoveryKey.parse(shown), "the key as shown is not one that can be typed back");
        press("device.copy");
        final Object[] clip = new Object[1];
        UserInput.onEdt(() -> clip[0] = Display.getInstance().getPasteDataFromClipboard());
        // copied as it is written, dashes and all
        assertEquals(shown.replace(' ', '-'), clip[0]);
        assertEquals("Copied", ((Button) UserInput.byName("device.copy")).getText());
        assertEquals(0, ran.count, "carried on before the person said the key was kept");
        Button saved = (Button) UserInput.byName("device.continue");
        assertEquals("I saved it", saved.getText());
        assertTrue(saved.getAbsoluteY() > UserInput.byName("device.recoveryKey").getAbsoluteY());
        press("device.continue");
        assertEquals(1, ran.count);
    }

    @Test
    public void aNewDeviceTakesTheRecoveryKeyOnThePageAndRefusesAWrongOne() throws Exception {
        OfficeTestServer server = new OfficeTestServer();
        String user = user();
        final ServerStorageProvider first = server.withKeys(user);
        final String[] key = new String[1];
        UserInput.onEdt(() -> key[0] = recoveryKeyOf(first));
        final ServerStorageProvider next = server.withKeys(user);
        Ran ran = show(next);
        assertOnAPage("Approve this device");
        Label cardTitle = (Label) UserInput.byName("device.title");
        assertFalse("Approve this device".equals(cardTitle.getText()), "the card repeats the page's title");
        final int[] mm = new int[1];
        UserInput.onEdt(() -> mm[0] = Display.getInstance().convertToPixels(1f));
        assertTrue(cardTitle.getGap() >= mm[0], "the title's icon sits against its text: gap " + cardTitle.getGap());
        final String[] own = new String[1];
        UserInput.onEdt(() -> own[0] = next.ownApprovalCode());
        assertEquals(own[0].substring(0, 3) + " " + own[0].substring(3),
                ((Label) UserInput.byName("device.code")).getText());
        final String[] spoken = new String[1];
        UserInput.onEdt(() -> spoken[0] = DeviceSetupForm.arrival());
        String grouped = own[0].substring(0, 3) + " " + own[0].substring(3);
        // the card's title says where, not what, so a screen reader must hear the page's task and the code
        assertTrue(spoken[0] != null && spoken[0].startsWith("Approve this device") && spoken[0].contains(grouped),
                "a screen reader hears: " + spoken[0]);
        assertTrue(text("device.waiting").contains("cannot open your encrypted documents"));
        assertNull(UserInput.byName("device.problem"), "a problem before anything was typed");

        // a key of the right shape that is not this account's
        type("device.recoveryField", RecoveryKey.generate().text());
        press("device.useRecovery");
        SpanLabel problem = (SpanLabel) UserInput.byName("device.problem");
        assertNotNull(problem, "a wrong key was refused without a word");
        assertTrue(problem.getText().startsWith("That is not this account's recovery key"), problem.getText());
        assertEquals(0, ran.count);
        assertOnAPage("Approve this device");

        // the key as a note keeps it: four groups to a line, the way the page showed it
        String[] g = key[0].split("-");
        StringBuilder note = new StringBuilder();
        for (int i = 0; i < g.length; i++) {
            note.append(g[i]).append(i % 4 == 3 ? "\n" : " ");
        }
        type("device.recoveryField", note.toString());
        press("device.useRecovery");
        assertEquals(1, ran.count, "the recovery key did not approve the device");
        final int[] state = new int[1];
        UserInput.onEdt(() -> state[0] = setup(next));
        assertEquals(ServerStorageProvider.DEVICE_TRUSTED, state[0]);
    }

    @Test
    public void aWaitingDeviceCarriesOnByItselfOnceAnotherApprovesIt() throws Exception {
        OfficeTestServer server = new OfficeTestServer();
        String user = user();
        final ServerStorageProvider first = server.withKeys(user);
        UserInput.onEdt(() -> recoveryKeyOf(first));
        final ServerStorageProvider next = server.withKeys(user);
        final Ran ran = show(next);
        assertOnAPage("Approve this device");
        final boolean[] approved = new boolean[1];
        UserInput.onEdt(() -> {
            try {
                approved[0] = first.approvePendingDevice(next.ownApprovalCode());
            } catch (java.io.IOException e) {
                throw new IllegalStateException(e);
            }
        });
        assertTrue(approved[0]);
        long end = System.currentTimeMillis() + 15000;
        final int[] count = new int[1];
        while (count[0] == 0 && System.currentTimeMillis() < end) {
            Thread.sleep(100);
            UserInput.onEdt(() -> count[0] = ran.count);
        }
        assertEquals(1, count[0], "the page never noticed the approval");
    }

    @Test
    public void aTrustedDeviceApprovesTheOneThatWaitsWithTheConfirmingButtonFirst() {
        OfficeTestServer server = new OfficeTestServer();
        String user = user();
        final ServerStorageProvider first = server.withKeys(user);
        UserInput.onEdt(() -> recoveryKeyOf(first));
        final ServerStorageProvider next = server.withKeys(user);
        final String[] code = new String[1];
        UserInput.onEdt(() -> {
            assertEquals(ServerStorageProvider.DEVICE_WAITING, setup(next));
            code[0] = next.ownApprovalCode();
        });
        Ran ran = show(first);
        assertOnAPage("New device");
        assertEquals(code[0].substring(0, 3) + " " + code[0].substring(3),
                ((Label) UserInput.byName("device.code")).getText());
        Button yes = (Button) UserInput.byName("device.approve");
        Button no = (Button) UserInput.byName("device.decline");
        // the confirming action leads, full width, and the refusal follows it -- on every
        // platform, where the dialog put Approve on the left on iOS
        assertEquals("RaisedButton", yes.getUIID());
        assertTrue(no.getAbsoluteY() > yes.getAbsoluteY());
        press("device.approve");
        assertEquals(1, ran.count);
        final int[] state = new int[1];
        UserInput.onEdt(() -> state[0] = setup(next));
        assertEquals(ServerStorageProvider.DEVICE_TRUSTED, state[0]);
    }

    /// The order it happens in: a new device signs in and says to open the app on a device
    /// already signed in, and that app starts. Starting, it published its own keys over the
    /// account's one record, where the new device had left its keys to be approved: it never
    /// asked, and the new device waited for good.
    @Test
    public void aTrustedDeviceStartedAfterTheNewOneSignedInStillAsksToApproveIt() {
        OfficeTestServer server = new OfficeTestServer();
        String user = user();
        final DeviceIdentity phone = DeviceIdentity.generate(user);
        final ServerStorageProvider before = server.device(phone);
        UserInput.onEdt(() -> recoveryKeyOf(before));
        final ServerStorageProvider next = server.withKeys(user);
        final String[] code = new String[1];
        UserInput.onEdt(() -> {
            assertEquals(ServerStorageProvider.DEVICE_WAITING, setup(next));
            code[0] = next.ownApprovalCode();
        });
        // the same phone, its app started again
        Ran ran = show(server.device(phone));
        assertOnAPage("New device");
        assertEquals(code[0].substring(0, 3) + " " + code[0].substring(3),
                ((Label) UserInput.byName("device.code")).getText());
        press("device.approve");
        assertEquals(1, ran.count);
        final int[] state = new int[1];
        UserInput.onEdt(() -> state[0] = setup(next));
        assertEquals(ServerStorageProvider.DEVICE_TRUSTED, state[0], "the new device is still waiting");
    }

    /// "Not mine" used to leave the page and nothing else. The request stayed in the
    /// account's one record: every start of a trusted device asked again, and nobody could
    /// share a new document with the account, since shares are wrapped for that record.
    @Test
    public void notMineTakesTheRecordBackSoTheNextStartDoesNotAskAgain() {
        OfficeTestServer server = new OfficeTestServer();
        String user = user();
        final DeviceIdentity phone = DeviceIdentity.generate(user);
        final ServerStorageProvider before = server.device(phone);
        UserInput.onEdt(() -> recoveryKeyOf(before));
        final ServerStorageProvider next = server.withKeys(user);
        UserInput.onEdt(() -> assertEquals(ServerStorageProvider.DEVICE_WAITING, setup(next)));
        Ran ran = show(server.device(phone));
        assertOnAPage("New device");
        press("device.decline");
        assertEquals(1, ran.count);
        final boolean[] stands = new boolean[1];
        UserInput.onEdt(() -> stands[0] = stands(next));
        assertFalse(stands[0], "the turned-down request still stands");
        Ran again = show(server.device(phone));
        assertEquals(1, again.count, "a start after \"Not mine\" asked about the same device again");
    }

    /// A device turned down waited for an approval that could no longer come, spinning for
    /// good. It says so now, and asks again on request, with the same code.
    @Test
    public void aDeviceTurnedDownIsToldSoAndCanAskAgain() throws Exception {
        OfficeTestServer server = new OfficeTestServer();
        String user = user();
        final ServerStorageProvider first = server.withKeys(user);
        UserInput.onEdt(() -> recoveryKeyOf(first));
        final ServerStorageProvider next = server.withKeys(user);
        final Ran ran = show(next);
        assertOnAPage("Approve this device");
        assertNull(UserInput.byName("device.turnedDown"), "turned down before anyone did");
        UserInput.onEdt(() -> {
            try {
                first.declinePendingDevice(first.pendingDeviceCode());
            } catch (java.io.IOException e) {
                throw new IllegalStateException(e);
            }
        });
        long end = System.currentTimeMillis() + 15000;
        while (UserInput.byName("device.turnedDown") == null && System.currentTimeMillis() < end) {
            Thread.sleep(100);
        }
        assertNotNull(UserInput.byName("device.turnedDown"), "the page never noticed it was turned down");
        assertTrue(text("device.turnedDown").contains("turned it down"), text("device.turnedDown"));
        assertNull(UserInput.byName("device.waiting"), "still showing it waits");
        assertEquals(0, ran.count);

        press("device.askAgain");
        assertNotNull(UserInput.byName("device.waiting"));
        assertNull(UserInput.byName("device.turnedDown"));
        final String[] codes = new String[2];
        UserInput.onEdt(() -> {
            try {
                codes[0] = next.ownApprovalCode();
                codes[1] = first.pendingDeviceCode();
                assertTrue(first.approvePendingDevice(codes[1]));
            } catch (java.io.IOException e) {
                throw new IllegalStateException(e);
            }
        });
        assertEquals(codes[0], codes[1], "asked again under another code");
        end = System.currentTimeMillis() + 15000;
        final int[] count = new int[1];
        while (count[0] == 0 && System.currentTimeMillis() < end) {
            Thread.sleep(100);
            UserInput.onEdt(() -> count[0] = ran.count);
        }
        assertEquals(1, count[0], "the page never noticed the approval after asking again");
    }

    /// A trusted device that finds a device waiting publishes nothing that run, on every
    /// path: a list or an open before the start's own step used to publish too. Back on
    /// "New device" decides nothing, and the device works on meanwhile: what it creates,
    /// opens and converts stays readable to it, and it can still approve the device.
    @Test
    public void aDeviceLeftUndecidedKeepsItsRequestAndThisDevicesDocumentsStayReadable() {
        OfficeTestServer server = new OfficeTestServer();
        String user = user();
        final DeviceIdentity phone = DeviceIdentity.generate(user);
        final ServerStorageProvider before = server.device(phone);
        UserInput.onEdt(() -> recoveryKeyOf(before));
        final String[] ids = new String[3];
        io(() -> {
            ids[0] = before.save(null, "Old", utf8("old"));
            ids[1] = before.save(null, "Plain", utf8("plain"));
            before.setServerProcessing(ids[1], "Plain", true, utf8("plain"));
        });
        final ServerStorageProvider next = server.withKeys(user);
        io(() -> {
            assertEquals(ServerStorageProvider.DEVICE_WAITING, next.deviceSetup());
            assertNull(next.pendingDeviceCode(), "a waiting device was asked to approve itself");
        });

        // the phone started again lists and opens before its start's own step
        final ServerStorageProvider restarted = server.device(phone);
        io(() -> {
            restarted.list();
            assertEquals("old", text(restarted.load(ids[0])));
        });
        assertTrue(standsNow(next), "a list or an open replaced the request");
        Ran ran = show(restarted);
        assertOnAPage("New device");
        UserInput.onEdt(() -> Display.getInstance().getCurrent().getBackCommand()
                .actionPerformed(new com.codename1.ui.events.ActionEvent(null)));
        UserInput.settle();
        assertEquals(1, ran.count);
        io(() -> {
            ids[2] = restarted.save(null, "New", utf8("new"));
            restarted.setServerProcessing(ids[1], "Plain", false, utf8("plain"));
            assertEquals("old", text(restarted.load(ids[0])));
        });
        assertTrue(standsNow(next), "working on replaced the request left undecided");

        final ServerStorageProvider again = server.device(phone);
        io(() -> {
            assertEquals("new", text(again.load(ids[2])));
            assertEquals("plain", text(again.load(ids[1])));
            assertEquals("old", text(again.load(ids[0])));
            assertTrue(again.approvePendingDevice(next.ownApprovalCode()));
            assertEquals(0, again.handOverDocuments());
        });
        io(() -> assertEquals(ServerStorageProvider.DEVICE_TRUSTED, next.deviceSetup()));
        // and the device approved last opens what the phone wrote while it waited
        io(() -> {
            next.list();
            assertEquals("new", text(next.load(ids[2])));
            assertEquals("plain", text(next.load(ids[1])));
            assertEquals("old", text(next.load(ids[0])));
        });
    }

    /// A device already open -- a desktop, a phone that kept the app -- is asked about a
    /// device that signs in meanwhile, on the same page; the app does not ask twice.
    @Test
    public void anOpenDeviceIsAskedAboutADeviceThatSignsInMeanwhile() {
        OfficeTestServer server = new OfficeTestServer();
        String user = user();
        final ServerStorageProvider first = server.withKeys(user);
        UserInput.onEdt(() -> recoveryKeyOf(first));
        final ServerStorageProvider next = server.withKeys(user);
        final String[] code = new String[1];
        io(() -> {
            assertEquals(ServerStorageProvider.DEVICE_WAITING, next.deviceSetup());
            code[0] = first.pendingDeviceCode();
        });
        assertEquals(next.ownApprovalCode(), code[0]);
        assertFalse(DeviceSetupForm.wasAsked(code[0]));
        final Ran ran = new Ran();
        UserInput.onEdt(() -> DeviceSetupForm.askToApprove(first, code[0], ran));
        UserInput.settle();
        assertOnAPage("New device");
        assertTrue(DeviceSetupForm.wasAsked(code[0]), "the app would ask about it again");
        press("device.approve");
        assertEquals(1, ran.count);
        final int[] state = new int[1];
        UserInput.onEdt(() -> state[0] = setup(next));
        assertEquals(ServerStorageProvider.DEVICE_TRUSTED, state[0]);
    }

    @Test
    public void notNowLeavesAWaitingDeviceAfterSayingWhatThatMeans() {
        OfficeTestServer server = new OfficeTestServer();
        String user = user();
        final ServerStorageProvider first = server.withKeys(user);
        UserInput.onEdt(() -> recoveryKeyOf(first));
        Ran ran = show(server.withKeys(user));
        assertTrue(text("device.waiting").contains("cannot open your encrypted documents"));
        press("device.later");
        assertEquals(1, ran.count);
        // and a trusted device of an account nobody else waits on has no step: it carries
        // straight on, with no page
        final ServerStorageProvider alone = server.withKeys(user());
        UserInput.onEdt(() -> recoveryKeyOf(alone));
        Ran none = show(alone);
        assertEquals(1, none.count);
    }

    private static String user() {
        return "devices-" + System.nanoTime() + "@office.example";
    }

    // the account's first device, set up the way the page does it
    private static String recoveryKeyOf(ServerStorageProvider first) {
        try {
            assertEquals(ServerStorageProvider.DEVICE_FIRST, first.deviceSetup());
            return first.createRecoveryKey();
        } catch (java.io.IOException e) {
            throw new IllegalStateException(e);
        }
    }

    private interface Io {
        void run() throws Exception;
    }

    // on the EDT, as the app calls the provider
    private static void io(final Io r) {
        UserInput.onEdt(() -> {
            try {
                r.run();
            } catch (Exception e) {
                throw new IllegalStateException(e);
            }
        });
    }

    private static byte[] utf8(String s) {
        return s.getBytes(java.nio.charset.StandardCharsets.UTF_8);
    }

    private static String text(byte[] b) {
        return new String(b, java.nio.charset.StandardCharsets.UTF_8);
    }

    private static boolean standsNow(final ServerStorageProvider p) {
        final boolean[] out = new boolean[1];
        UserInput.onEdt(() -> out[0] = stands(p));
        return out[0];
    }

    private static boolean stands(ServerStorageProvider p) {
        try {
            return p.ownRequestStands();
        } catch (java.io.IOException e) {
            throw new IllegalStateException(e);
        }
    }

    private static int setup(ServerStorageProvider p) {
        try {
            return p.deviceSetup();
        } catch (java.io.IOException e) {
            throw new IllegalStateException(e);
        }
    }

    private static Ran show(final ServerStorageProvider p) {
        final Ran ran = new Ran();
        UserInput.onEdt(() -> DeviceSetupForm.show(p, ran));
        UserInput.settle();
        return ran;
    }

    private static void assertOnAPage(String title) {
        final Form[] shown = new Form[1];
        UserInput.onEdt(() -> shown[0] = Display.getInstance().getCurrent());
        assertFalse(shown[0] instanceof Dialog, "a dialog: " + shown[0].getTitle());
        assertEquals(title, shown[0].getTitle());
    }

    private static String text(String name) {
        com.codename1.ui.Container c = (com.codename1.ui.Container) UserInput.byName(name);
        assertNotNull(c, name);
        for (int i = 0; i < c.getComponentCount(); i++) {
            if (c.getComponentAt(i) instanceof SpanLabel) {
                return ((SpanLabel) c.getComponentAt(i)).getText();
            }
        }
        return "";
    }

    private static void press(String name) {
        final Button b = (Button) UserInput.byName(name);
        assertNotNull(b, name);
        UserInput.onEdt(() -> {
            b.pressed();
            b.released();
        });
        UserInput.settle();
    }

    private static void type(String name, final String text) {
        final TextField t = (TextField) UserInput.byName(name);
        assertNotNull(t, name);
        UserInput.onEdt(() -> t.setText(text));
    }

    private static final class Ran implements Runnable {
        int count;

        @Override
        public void run() {
            count++;
        }
    }
}
