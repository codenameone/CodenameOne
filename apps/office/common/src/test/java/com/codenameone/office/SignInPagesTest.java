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
import com.codename1.ui.AutofillHint;
import com.codename1.ui.Button;
import com.codename1.ui.Component;
import com.codename1.ui.Dialog;
import com.codename1.ui.Display;
import com.codename1.ui.Form;
import com.codename1.ui.TextField;
import com.codenameone.office.e2ee.DeviceIdentity;
import com.codenameone.office.server.OfficeServer;
import com.codenameone.office.server.OfficeTestServer;
import com.codenameone.office.server.ServerStorageProvider;
import com.codenameone.office.ui.SignInForm;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/// Signing in and opening an account. They were dialogs: on a phone the keyboard covered
/// half of one, the confirming button sat on the left on iOS, a refusal reopened an empty
/// dialog, and a new account ended with nothing to say it worked. They are pages now, the
/// same on every platform.
@CodenameOneTest
public class SignInPagesTest {
    private static OfficeApp app;
    private static Form home;

    @BeforeAll
    public static void start() throws Exception {
        com.codenameone.office.ui.OfficeScreensTest.installTheme();
        UserInput.onEdt(() -> {
            app = new OfficeApp();
            app.init(null);
            app.start();
        });
        UserInput.settle();
        UserInput.onEdt(() -> home = Display.getInstance().getCurrent());
    }

    @AfterEach
    public void backHome() {
        SignInForm.use(null);
        UserInput.onEdt(() -> {
            Form f = Display.getInstance().getCurrent();
            if (f instanceof Dialog) {
                ((Dialog) f).dispose();
            }
            home.showBack();
        });
        UserInput.settle();
    }

    @Test
    public void signingInFromTheAppIsAPageNotADialog() {
        // asked for the way the menu asks: from the EDT, without waiting for an answer
        Display.getInstance().callSerially(() -> app.signInToServer());
        UserInput.settle();
        final Form[] shown = new Form[1];
        UserInput.onEdt(() -> shown[0] = Display.getInstance().getCurrent());
        assertFalse(shown[0] instanceof Dialog, "sign-in opened as a dialog");
        TextField mail = (TextField) UserInput.byName("account.email");
        TextField password = (TextField) UserInput.byName("account.password");
        Button submit = (Button) UserInput.byName("account.submit");
        assertNotNull(mail, "an e-mail field");
        assertNotNull(password, "a password field");
        assertNotNull(submit, "the sign-in button");
        assertEquals("Sign in", submit.getText());
        // the platform's password manager fills and saves these two
        assertEquals(AutofillHint.USERNAME, mail.getAutofillHint());
        assertEquals(AutofillHint.CURRENT_PASSWORD, password.getAutofillHint());
        // a screen reader names each field by the label over it
        assertNotNull(mail.getLabelForComponent());
        assertEquals("Password", password.getLabelForComponent().getText());
        // the button follows the fields, in reading order and on the page, not in a corner
        assertTrue(submit.getAbsoluteY() > password.getAbsoluteY());
        assertNotNull(UserInput.byName("account.create"), "a way to open an account");
        assertNotNull(UserInput.byName("account.browser"), "the organization's sign-in");
    }

    @Test
    public void aRefusedAccountKeepsWhatWasTypedAndSaysWhy() {
        final List<String> asked = new ArrayList<String>();
        SignInForm.use(new Fake() {
            @Override
            public void register(String email, String password, Runnable done, OfficeServer.Failed failed) {
                asked.add(email);
                failed.failed(409, "That e-mail already has an account.");
            }
        });
        Recorder r = new Recorder();
        open(r);
        press("account.create");
        type("account.email", "ada@office.example");
        type("account.password", "correct horse");
        type("account.again", "correct horse");
        press("account.submit");
        assertEquals(1, asked.size());
        assertEquals("ada@office.example", asked.get(0));
        // the same page, the reason under the fields, everything still typed
        assertEquals("Create account", currentTitle());
        SpanLabel problem = (SpanLabel) UserInput.byName("account.problem");
        assertNotNull(problem, "the reason is shown");
        assertEquals("That e-mail already has an account.", problem.getText());
        assertEquals("ada@office.example", ((TextField) UserInput.byName("account.email")).getText());
        assertEquals("correct horse", ((TextField) UserInput.byName("account.password")).getText());
        Button submit = (Button) UserInput.byName("account.submit");
        assertTrue(submit.isEnabled());
        assertEquals("Create account", submit.getText());
        // under the reason, at its full height, not squeezed by text that wrapped late
        assertTrue(submit.getAbsoluteY() >= problem.getAbsoluteY() + problem.getHeight(),
                "the button overlaps the reason");
        assertTrue(submit.getHeight() >= submit.getPreferredH(), "the button was squeezed");
        assertEquals(0, r.accepted);
    }

    @Test
    public void passwordsThatDifferSendNothing() {
        final List<String> asked = new ArrayList<String>();
        SignInForm.use(new Fake() {
            @Override
            public void register(String email, String password, Runnable done, OfficeServer.Failed failed) {
                asked.add(email);
            }
        });
        open(new Recorder());
        press("account.create");
        type("account.email", "ada@office.example");
        type("account.password", "one");
        type("account.again", "two");
        press("account.submit");
        assertTrue(asked.isEmpty());
        assertEquals("The two passwords are not the same.",
                ((SpanLabel) UserInput.byName("account.problem")).getText());
    }

    @Test
    public void theButtonSaysWhatIsUnderWayAndCannotBePressedTwice() {
        final List<Runnable> pending = new ArrayList<Runnable>();
        final List<OfficeServer.Failed> refusals = new ArrayList<OfficeServer.Failed>();
        SignInForm.use(new Fake() {
            @Override
            public void signIn(String email, String password, Runnable done, OfficeServer.Failed failed) {
                pending.add(done);
                refusals.add(failed);
            }
        });
        open(new Recorder());
        type("account.email", "ada@office.example");
        type("account.password", "secret");
        press("account.submit");
        Button submit = (Button) UserInput.byName("account.submit");
        assertEquals("Signing in...", submit.getText());
        assertFalse(submit.isEnabled());
        assertFalse(UserInput.byName("account.email").isEnabled());
        press("account.submit");
        assertEquals(1, pending.size(), "a second press sent a second request");
        UserInput.onEdt(() -> refusals.get(0).failed(0, "Could not reach the server. Check your connection."));
        UserInput.settle();
        assertTrue(submit.isEnabled());
        assertEquals("Sign in", submit.getText());
        assertEquals("Could not reach the server. Check your connection.",
                ((SpanLabel) UserInput.byName("account.problem")).getText());
    }

    @Test
    public void aSignInCarriesOnAtOnce() {
        SignInForm.use(new Fake() {
            @Override
            public void signIn(String email, String password, Runnable done, OfficeServer.Failed failed) {
                done.run();
            }
        });
        Recorder r = new Recorder();
        open(r);
        type("account.email", "ada@office.example");
        type("account.password", "secret");
        press("account.submit");
        assertEquals(1, r.accepted);
        assertEquals(1, r.proceeded);
        assertNull(UserInput.byName("account.ready"), "a sign-in needs no page to say it worked");
    }

    @Test
    public void aNewAccountSaysWhoIsSignedInWhere() {
        SignInForm.use(new Fake() {
            @Override
            public void register(String email, String password, Runnable done, OfficeServer.Failed failed) {
                done.run();
            }
        });
        Recorder r = new Recorder();
        open(r);
        press("account.create");
        type("account.email", "ada@office.example");
        type("account.password", "correct horse");
        type("account.again", "correct horse");
        press("account.submit");
        assertEquals(1, r.accepted);
        assertEquals(0, r.proceeded, "the page that says it worked was skipped");
        Component ready = UserInput.byName("account.ready");
        assertNotNull(ready, "a page that says the account is ready");
        String summary = ((SpanLabel) UserInput.byName("account.summary")).getText();
        assertTrue(summary.contains("ada@office.example"), summary);
        // nothing was sent, so nothing is promised
        assertTrue(summary.contains("no confirmation e-mail"), summary);
        Button go = (Button) UserInput.byName("account.continue");
        assertNotNull(go, "a way onward");
        assertTrue(go.getHeight() >= go.getPreferredH(), "Continue was squeezed");
        press("account.continue");
        assertEquals(1, r.proceeded);
        // Back once it is done is the way onward, and never a second time
        UserInput.onEdt(() -> Display.getInstance().getCurrent().getBackCommand()
                .actionPerformed(new com.codename1.ui.events.ActionEvent(null)));
        assertEquals(1, r.proceeded);
    }

    @Test
    public void aDeviceThatCannotKeepKeysSaysSoAndNeverClaimsEncryption() throws Exception {
        SignInForm.use(new Fake() {
            @Override
            public void register(String email, String password, Runnable done, OfficeServer.Failed failed) {
                done.run();
            }
        });
        final String user = "nokeys-" + System.nanoTime() + "@office.example";
        final OfficeTestServer server = new OfficeTestServer();
        // the base class: no secure storage, every write refused -- an unsigned simulator
        // build, a keychain the person denied, a port without one
        final com.codename1.security.SecureStorage none = new com.codename1.security.SecureStorage() {
        };
        UserInput.onEdt(() -> DeviceIdentity.useStorage(none));
        try {
            final ServerStorageProvider[] made = new ServerStorageProvider[1];
            Recorder r = new Recorder() {
                @Override
                public ServerStorageProvider accepted() {
                    accepted++;
                    made[0] = server.keysPending(user);
                    return made[0];
                }
            };
            open(r);
            press("account.create");
            type("account.email", user);
            type("account.password", "correct horse");
            type("account.again", "correct horse");
            press("account.submit");
            long end = System.currentTimeMillis() + 30000;
            final boolean[] waiting = {true};
            while (waiting[0] && System.currentTimeMillis() < end) {
                Thread.sleep(50);
                UserInput.onEdt(() -> waiting[0] = made[0].keysPending());
            }
            assertFalse(waiting[0], "the keys never finished");
            UserInput.settle();
            // keys made and not kept would be published as this device's, documents sealed
            // for them, and lost at the next start: the device has none, and knows it
            final boolean[] missing = new boolean[1];
            UserInput.onEdt(() -> missing[0] = made[0].keysMissing());
            assertTrue(missing[0], "keys this device could not keep were used");
            SpanLabel note = (SpanLabel) UserInput.byName("account.nokeys");
            assertNotNull(note, "the page reads as encrypted");
            assertTrue(note.getText().startsWith("End-to-end encryption could not be set up on this device"),
                    note.getText());
            assertTrue(note.getText().contains("the server can read"), note.getText());
            Button go = (Button) UserInput.byName("account.continue");
            assertTrue(go.isEnabled());
            assertTrue(go.getAbsoluteY() >= note.getAbsoluteY() + note.getHeight(), "Continue overlaps the note");
            assertEquals(0, r.proceeded, "carried on past what the person has to know");
        } finally {
            UserInput.onEdt(() -> DeviceIdentity.useStorage(null));
        }
    }

    @Test
    public void goingBackWhileTheServerAnswersStillSignsIn() {
        final List<Runnable> pending = new ArrayList<Runnable>();
        SignInForm.use(new Fake() {
            @Override
            public void signIn(String email, String password, Runnable done, OfficeServer.Failed failed) {
                pending.add(done);
            }
        });
        Recorder r = new Recorder();
        open(r);
        type("account.email", "ada@office.example");
        type("account.password", "secret");
        press("account.submit");
        UserInput.onEdt(() -> home.showBack());
        UserInput.settle();
        UserInput.onEdt(() -> pending.get(0).run());
        assertEquals(1, r.accepted);
        assertEquals(1, r.proceeded);
    }

    private static void open(final SignInForm.Listener l) {
        UserInput.onEdt(() -> SignInForm.show(null, l));
        UserInput.settle();
    }

    private static void press(String name) {
        final Button b = (Button) UserInput.byName(name);
        if (b == null) {
            final StringBuilder all = new StringBuilder();
            UserInput.onEdt(() -> dump(Display.getInstance().getCurrent(), all));
            assertNotNull(b, name + " in " + all);
        }
        UserInput.onEdt(() -> {
            b.pressed();
            b.released();
        });
        UserInput.settle();
    }

    private static void dump(com.codename1.ui.Container c, StringBuilder out) {
        for (int i = 0; i < c.getComponentCount(); i++) {
            Component k = c.getComponentAt(i);
            out.append(k.getClass().getSimpleName()).append('/').append(k.getName()).append('/')
                    .append(k.getUIID()).append(' ').append(k.getWidth()).append('x').append(k.getHeight())
                    .append(k.isVisible() ? "" : " hidden").append("; ");
            if (k instanceof com.codename1.ui.Container) {
                dump((com.codename1.ui.Container) k, out);
            }
        }
    }

    private static void type(String name, final String text) {
        final TextField t = (TextField) UserInput.byName(name);
        assertNotNull(t, name);
        UserInput.onEdt(() -> t.setText(text));
    }

    private static String currentTitle() {
        final String[] t = new String[1];
        UserInput.onEdt(() -> t[0] = Display.getInstance().getCurrent().getTitle());
        return t[0];
    }

    private static class Recorder implements SignInForm.Listener {
        int accepted;
        int proceeded;

        @Override
        public ServerStorageProvider accepted() {
            accepted++;
            return null;
        }

        @Override
        public void proceed() {
            proceeded++;
        }
    }

    private static class Fake implements SignInForm.Auth {
        @Override
        public void signIn(String email, String password, Runnable done, OfficeServer.Failed failed) {
        }

        @Override
        public void register(String email, String password, Runnable done, OfficeServer.Failed failed) {
        }

        @Override
        public void browser(Runnable done, OfficeServer.Failed failed) {
        }
    }
}
