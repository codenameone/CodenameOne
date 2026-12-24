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

import com.codename1.components.InfiniteProgress;
import com.codename1.components.SpanLabel;
import com.codename1.ui.AutofillHint;
import com.codename1.ui.Button;
import com.codename1.ui.CN;
import com.codename1.ui.Component;
import com.codename1.ui.Container;
import com.codename1.ui.Display;
import com.codename1.ui.FontImage;
import com.codename1.ui.Form;
import com.codename1.ui.Label;
import com.codename1.ui.TextArea;
import com.codename1.ui.TextField;
import com.codename1.ui.layouts.BorderLayout;
import com.codename1.ui.layouts.BoxLayout;
import com.codenameone.office.server.OfficeServer;
import com.codenameone.office.server.ServerStorageProvider;
import java.util.ArrayList;
import java.util.List;

/// Signing in to a Quantum Office server, and opening an account on it, as pages of their
/// own on every platform. A dialog left a phone's keyboard covering half of it, put the
/// confirming button wherever the platform puts a dialog's first command, and closed the
/// moment the request went out, so a refusal reopened an empty dialog and a success said
/// nothing at all.
///
/// Here a refusal is written under the fields, which keep what was typed; the button says
/// what is under way while the request runs; and a new account ends on a page that says
/// which account is signed in where, and waits there while this device makes its
/// end-to-end keys.
public final class SignInForm {
    /// What a sign-in leads to.
    public interface Listener {
        /// The server accepted the sign-in. Switches the app to the server before anything
        /// is shown about it.
        ///
        /// #### Returns
        ///
        /// the provider whose end-to-end keys the page waits for, or null when none are made
        ServerStorageProvider accepted();

        /// Signed in and the keys are ready: the page is done, and whatever comes next is
        /// shown.
        void proceed();
    }

    /// The requests the pages make, behind an interface so tests answer them.
    public interface Auth {
        /// Signs in with an e-mail and password.
        ///
        /// #### Parameters
        ///
        /// - `email`: the account
        /// - `password`: its password
        /// - `done`: runs once signed in
        /// - `failed`: runs with the HTTP status (0 when unreachable) and the server's message
        void signIn(String email, String password, Runnable done, OfficeServer.Failed failed);

        /// Opens an account and signs it in.
        ///
        /// #### Parameters
        ///
        /// - `email`: the account
        /// - `password`: its password
        /// - `done`: runs once signed in
        /// - `failed`: runs with the HTTP status and the server's reason
        void register(String email, String password, Runnable done, OfficeServer.Failed failed);

        /// Signs in on the server's own page: every identity provider it is configured with.
        ///
        /// #### Parameters
        ///
        /// - `done`: runs once signed in
        /// - `failed`: runs with the HTTP status and the server's message
        void browser(Runnable done, OfficeServer.Failed failed);
    }

    private static final Auth SERVER = new Auth() {
        @Override
        public void signIn(String email, String password, Runnable done, OfficeServer.Failed failed) {
            OfficeServer.signIn(email, password, done, failed);
        }

        @Override
        public void register(String email, String password, Runnable done, OfficeServer.Failed failed) {
            OfficeServer.register(email, password, done, failed);
        }

        @Override
        public void browser(Runnable done, OfficeServer.Failed failed) {
            OfficeServer.signInWithBrowser(done, failed);
        }
    };

    private static Auth auth = SERVER;

    private SignInForm() {
    }

    /// Replaces the requests; for tests.
    ///
    /// #### Parameters
    ///
    /// - `a`: the requests, or null for the server's
    public static void use(Auth a) {
        auth = a != null ? a : SERVER;
    }

    /// Shows the sign-in page. Back returns to the form showing now.
    ///
    /// #### Parameters
    ///
    /// - `email`: the e-mail to start with, or null
    /// - `l`: what signing in leads to
    public static void show(String email, Listener l) {
        signIn(email, CN.getCurrentForm(), l).show();
    }

    // "your server" for a server that has not said its name yet (an address typed, not tested)
    static final String UNPROTECTED = "End-to-end encryption could not be set up on this device, so "
            + "the server can read the documents you save from it. Quantum Office tries again the next "
            + "time it starts.";

    // a gap over the page's own button and over a card with no intro above it: the theme's
    // RaisedButton margin is sized for buttons in a row, and PageCard's for a card that
    // follows an intro
    static void spaceAbove(Component c, float mm) {
        com.codename1.ui.plaf.Style st = c.getAllStyles();
        st.setMarginUnitTop(com.codename1.ui.plaf.Style.UNIT_TYPE_DIPS);
        st.setMarginTop(mm);
    }

    /// An account page: cards in a column that scrolls, kept to a readable width on a wide
    /// window rather than fields 1200 pixels wide. DeviceSetupForm's and the storage pages
    /// are built the same.
    ///
    /// #### Parameters
    ///
    /// - `title`: the page title
    /// - `column`: the cards
    ///
    /// #### Returns
    ///
    /// the page, not yet shown
    public static Form page(String title, Container column) {
        Form form = new Form(title, BoxLayout.y());
        form.getContentPane().setScrollableY(true);
        if (!HomeScreen.isNarrow()) {
            int side = Math.max(0, (Display.getInstance().getDisplayWidth() - Shell.mm(130)) / 2);
            column.getAllStyles().setPaddingUnit(com.codename1.ui.plaf.Style.UNIT_TYPE_PIXELS);
            column.getAllStyles().setPadding(0, 0, side, side);
        }
        form.add(column);
        return form;
    }

    // Wrapping text is measured at the width it was last laid out at. Text shown on a page
    // already on screen has had none, so the first pass measures it as one line and then
    // wraps it, and the button under it got what was left: nothing, on a phone. The
    // second pass measures every row it wraps to.
    static void relayout(Form form) {
        form.revalidate();
        form.revalidate();
    }

    private static boolean missing(ServerStorageProvider p) {
        return p != null && p.keysMissing();
    }

    private static String server() {
        String name = OfficeServer.name();
        return name == null ? "your server" : name;
    }

    static Form signIn(String email, final Form back, final Listener l) {
        final Page p = new Page("Sign in", back);
        p.intro("Sign in to " + server() + " to sync your files to every device you use, and to see the "
                + "people you share with as you edit together.");
        final TextField mail = p.field("E-mail", "account.email", email, "name@example.com",
                TextArea.EMAILADDR, AutofillHint.USERNAME);
        final TextField password = p.field("Password", "account.password", null, null,
                TextArea.PASSWORD, AutofillHint.CURRENT_PASSWORD);
        p.submit("Sign in", "account.submit", () -> {
            final String typed = mail.getText().trim();
            String problem = typed.indexOf('@') < 1 ? "Enter the e-mail address of your account."
                    : password.getText().length() == 0 ? "Enter your password." : null;
            if (problem != null) {
                p.failed(problem);
                return;
            }
            p.busy("Signing in...");
            auth.signIn(typed, password.getText(), () -> p.accepted(typed, false, l),
                    (status, message) -> p.failed(message));
        });
        password.setDoneListener(e -> p.submitNow());

        Container other = p.section("Other ways in");
        p.other(other, "Sign in with your organization", "account.browser", () -> {
            p.busy("Waiting for your organization's sign-in...");
            auth.browser(() -> p.accepted(OfficeServer.accountName(), false, l),
                    (status, message) -> p.failed(message));
        });
        p.other(other, "Create an account", "account.create", () ->
                create(mail.getText().trim(), p.form, l).show());
        return p.form;
    }

    // An account opened here, not on a web page the person then has to come back from: the
    // server applies its own rules (who may register, how long a password must be) and its
    // reason for a refusal is shown as it wrote it. The new account is then signed in.
    static Form create(String email, final Form signIn, final Listener l) {
        final Page p = new Page("Create account", signIn);
        p.intro("An account on " + server() + " keeps your files in sync on every device you sign in "
                + "on, end-to-end encrypted, and shows you to the people you share with as you edit.");
        final TextField mail = p.field("E-mail", "account.email", email, "name@example.com",
                TextArea.EMAILADDR, AutofillHint.USERNAME);
        final TextField password = p.field("Password", "account.password", null, null,
                TextArea.PASSWORD, AutofillHint.NEW_PASSWORD);
        final TextField again = p.field("Password again", "account.again", null, null,
                TextArea.PASSWORD, AutofillHint.NEW_PASSWORD);
        p.submit("Create account", "account.submit", () -> {
            final String typed = mail.getText().trim();
            String problem = typed.indexOf('@') < 1 ? "Enter the e-mail address the account is for."
                    : password.getText().length() == 0 ? "Choose a password."
                    : !password.getText().equals(again.getText()) ? "The two passwords are not the same."
                    : null;
            if (problem != null) {
                p.failed(problem);
                return;
            }
            p.busy("Creating your account...");
            auth.register(typed, password.getText(), () -> p.accepted(typed, true, l),
                    (status, message) -> p.failed(message));
        });
        again.setDoneListener(e -> p.submitNow());
        Container have = p.section("Already have an account?");
        p.other(have, "Sign in instead", "account.signIn", () -> {
            if (signIn != null) {
                signIn.showBack();
            }
        });
        return p.form;
    }

    /// One page: a readable column of fields, the button that sends them, and the
    /// controls that are off while a request runs.
    private static final class Page {
        final Form form;
        final Container column = new Container(BoxLayout.y());
        final Container card = new Container(BoxLayout.y());
        final SpanLabel problem = new SpanLabel("");
        final List<Component> controls = new ArrayList<Component>();
        final Button submit = new Button("", "RaisedButton");
        String submitText;
        // a request is out: an accessibility or agent "activate" reaches a disabled button's
        // action too, so the page refuses a second request itself
        boolean busy;
        boolean done;

        Page(String title, final Form back) {
            form = page(title, column);
            if (back != null) {
                form.getToolbar().setBackCommand("Back", e -> back.showBack());
            }
            card.setUIID("PageCard");
            problem.setName("account.problem");
            problem.setTextUIID("AccountProblem");
            problem.setHidden(true);
        }

        void intro(String text) {
            SpanLabel s = new SpanLabel(text);
            s.setUIID("OnboardingIntro");
            column.add(s);
            column.add(card);
        }

        TextField field(String label, String name, String text, String hint, int constraint,
                String autofill) {
            Label l = new Label(label, "FieldLabel");
            TextField t = new TextField(text == null ? "" : text, hint == null ? "" : hint, 30, constraint);
            t.setName(name);
            t.setAutofillHint(autofill);
            // a screen reader names the field by its label, not by the hint inside it
            t.setLabelForComponent(l);
            card.add(l).add(t);
            controls.add(t);
            return t;
        }

        void submit(String text, String name, final Runnable action) {
            submitText = text;
            submit.setText(text);
            submit.setName(name);
            submit.addActionListener(e -> {
                if (!busy) {
                    action.run();
                }
            });
            // the refusal sits between the fields and the button, where the eye already is
            spaceAbove(submit, 2.5f);
            card.add(problem).add(submit);
            controls.add(submit);
        }

        // the keyboard's Done on the last field: the same as the button, never twice
        void submitNow() {
            if (submit.isEnabled()) {
                submit.pressed();
                submit.released();
            }
        }

        Container section(String title) {
            Container section = new Container(BoxLayout.y());
            section.setUIID("PageCard");
            section.add(new Label(title, "CardTitle"));
            column.add(section);
            return section;
        }

        void other(Container section, String text, String name, final Runnable action) {
            Button b = new Button(text);
            b.setName(name);
            b.addActionListener(e -> {
                if (!busy) {
                    action.run();
                }
            });
            section.add(b);
            controls.add(b);
        }

        void busy(String text) {
            busy = true;
            problem.setHidden(true);
            for (Component c : controls) {
                c.setEnabled(false);
            }
            submit.setText(text);
            form.revalidate();
        }

        // the server's words are already written for a person: shown as they are, with
        // everything typed still in place
        void failed(String message) {
            busy = false;
            for (Component c : controls) {
                c.setEnabled(true);
            }
            submit.setText(submitText);
            problem.setText(message);
            problem.setHidden(false);
            relayout();
            CN.announceForAccessibility(problem, message);
        }

        // Signed in. A sign-in to an account this device already has keys for carries on at
        // once; otherwise the page says who is signed in where and waits while this device
        // makes its keys, which it then needs before anything can be opened or shared.
        void accepted(String email, final boolean created, final Listener l) {
            Display.getInstance().commitAutofill();
            final ServerStorageProvider provider = l.accepted();
            boolean pending = provider != null && provider.keysPending();
            if (CN.getCurrentForm() != form) { //NOPMD CompareObjectsWithEquals - this page is no longer the one showing
                // the person went back while the request ran; the server accepted it anyway, so
                // carry on without a page nobody sees
                if (pending) {
                    provider.whenKeysReady(() -> finish(l));
                } else {
                    finish(l);
                }
                return;
            }
            if (!created && !pending && !missing(provider)) {
                finish(l);
                return;
            }
            // a card of its own: the fields' card, emptied and refilled, kept the height it had
            // been measured at and laid the last button out at no height at all
            final Container ready = new Container(BoxLayout.y());
            ready.setUIID("PageCard");
            // the theme spaces a card from the intro over it, and this one has none
            spaceAbove(ready, 4);
            Label title = new Label(created ? "Your account is ready" : "Signed in", "CardTitle");
            title.setMaterialIcon(FontImage.MATERIAL_CHECK_CIRCLE);
            title.setName("account.ready");
            String who = email == null ? "" : " as " + email;
            SpanLabel body = new SpanLabel("You are signed in to " + server() + who + "."
                    + (created ? " Sign in with the same e-mail and password on your other devices; there "
                    + "is no confirmation e-mail to wait for." : ""));
            body.setName("account.summary");
            final Container making = new Container(new BorderLayout());
            making.setName("account.keys");
            making.add(BorderLayout.WEST, new InfiniteProgress());
            making.add(BorderLayout.CENTER, new SpanLabel("Setting up end-to-end encryption on this "
                    + "device. This takes a moment on a new device."));
            final Button go = new Button("Continue", "RaisedButton");
            go.setName("account.continue");
            spaceAbove(go, 2.5f);
            go.addActionListener(e -> finish(l));
            ready.add(title).add(body);
            // Back after signing in is the way onward, not back to a page whose work is done;
            // while the keys are made it waits with the button, rather than block unexplained
            form.getToolbar().setBackCommand("Back", e -> {
                if (go.isEnabled()) {
                    finish(l);
                }
            });
            if (pending) {
                ready.add(making);
                go.setEnabled(false);
                provider.whenKeysReady(() -> {
                    making.remove();
                    go.setEnabled(true);
                    boolean none = missing(provider);
                    if (none) {
                        ready.addComponent(ready.getComponentIndex(go), unprotected());
                    }
                    relayout();
                    if (none) {
                        CN.announceForAccessibility(go, UNPROTECTED);
                    } else if (created) {
                        CN.announceForAccessibility(go, "Encryption is set up");
                    } else {
                        finish(l);
                    }
                });
            } else if (missing(provider)) {
                ready.add(unprotected());
            }
            ready.add(go);
            column.removeAll();
            column.add(ready);
            relayout();
            CN.announceForAccessibility(title, title.getText());
        }

        // what the page says when this device could not make or keep its keys: never a page
        // that reads as encrypted, since what it saves goes up readable to the server
        private SpanLabel unprotected() {
            SpanLabel s = new SpanLabel(UNPROTECTED);
            s.setName("account.nokeys");
            s.setTextUIID("AccountProblem");
            return s;
        }

        void relayout() {
            SignInForm.relayout(form);
        }

        void finish(Listener l) {
            if (done) {
                return;
            }
            done = true;
            l.proceed();
        }
    }
}
