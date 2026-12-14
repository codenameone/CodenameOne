/*
 * Copyright (c) 2026, Codename One and/or its affiliates.
 *
 * Permission is hereby granted, free of charge, to any person obtaining a copy
 * of this software and associated documentation files (the "Software"), to
 * deal in the Software without restriction, including without limitation the
 * rights to use, copy, modify, merge, publish, distribute, sublicense, and/or
 * sell copies of the Software, and to permit persons to whom the Software is
 * furnished to do so.
 *
 * THE SOFTWARE IS PROVIDED "AS IS", WITHOUT WARRANTY OF ANY KIND, EXPRESS OR
 * IMPLIED, INCLUDING BUT NOT LIMITED TO THE WARRANTIES OF MERCHANTABILITY,
 * FITNESS FOR A PARTICULAR PURPOSE AND NONINFRINGEMENT. IN NO EVENT SHALL THE
 * AUTHORS OR COPYRIGHT HOLDERS BE LIABLE FOR ANY CLAIM, DAMAGES OR OTHER
 * LIABILITY, WHETHER IN AN ACTION OF CONTRACT, TORT OR OTHERWISE, ARISING
 * FROM, OUT OF OR IN CONNECTION WITH THE SOFTWARE OR THE USE OR OTHER DEALINGS
 * IN THE SOFTWARE.
 */
package com.codenameone.examples.bastion;

import com.codename1.components.SpanLabel;
import com.codename1.io.FileSystemStorage;
import com.codename1.testing.AbstractTest;
import com.codename1.ui.Button;
import com.codename1.ui.CN;
import com.codename1.ui.Command;
import com.codename1.ui.Component;
import com.codename1.ui.Container;
import com.codename1.ui.Display;
import com.codename1.ui.Form;
import com.codename1.ui.Image;
import com.codename1.ui.Label;
import com.codename1.ui.TextArea;
import com.codename1.ui.events.ActionEvent;
import com.codename1.ui.events.ActionListener;
import com.codename1.ui.spinner.Picker;
import com.codename1.ui.util.ImageIO;
import java.io.OutputStream;
import java.util.ArrayList;
import java.util.List;
import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;

/// The Python edition's journey, driven the way a customer drives it: by
/// the words on the buttons and the titles of the screens, from the Python
/// main module the entry class runs.
///
/// Nothing here names a client class, because the client is Python. Every
/// screen past sign-in is filled from the server through the generated REST
/// clients, called from Python, and a payment reaches the server signed by
/// the device key the Python code made, so the receipt is the proof that
/// path works end to end. The customer goes through the dashboard, an
/// account, its statement, a card, a payee, a payment, the exchange, a
/// crypto withdrawal, the Security Center, the settings and the lock; an
/// administrator and an auditor go through the console.
public class PythonJourneyTest extends AbstractTest {
    private static final String PASSWORD = "bastion-demo-password";
    private static final String CUSTOMER = "customer@bastion.example";
    private static final String STAFF_TOTP_SECRET = "BASTIONDEMOSTAFFAUTHENTICATOR234";
    private long lastStaffStep = Long.MIN_VALUE;

    @Override
    public int getTimeoutMillis() {
        return 30 * 60 * 1000;
    }

    @Override
    public boolean shouldExecuteOnEDT() {
        return false;
    }

    @Override
    public boolean runTest() throws Exception {
        // A fresh install: the last run's device key, PIN and session stay in
        // the simulator's storage, and the server they belong to is gone.
        com.codename1.io.Storage.getInstance().clearStorage();
        com.codename1.io.Storage.getInstance().clearCache();
        com.codename1.io.Preferences.clearAll();
        CN.callSeriallyAndWait(() -> com.codename1.generated.python.PythonModules.runMain());
        until(() -> button("Sign in") != null || title("Bastion") || title("Locked"), 30000,
                "the first screen");
        if (title("Locked")) {
            // A key a previous run left in the simulator's keychain: start over.
            press("Sign in again");
            waitFor(800);
            if (button("Sign in again") != null) {
                press("Sign in again");
            }
            until(() -> button("Sign in") != null, 30000, "the sign-in form");
        } else if (!onScreen("Sign in")) {
            signOut();
        }
        waitFor(800);
        shot("sign-in");
        signIn(CUSTOMER);
        until(() -> onScreen("Total balance"), 30000, "the dashboard");
        shot("dashboard-unregistered");
        // A password-only sign-in registers no device: the app asks for a
        // second factor first, and the dashboard stays as it is.
        press("Register this device");
        until(() -> onScreen("Set up a second factor"), 30000, "the second-factor prompt");
        press("Not now");
        until(() -> onScreen("Where your money is"), 30000, "the dashboard charts");
        waitFor(1500);
        shot("dashboard");

        named("account-checking");
        until(() -> onScreen("Money in"), 30000, "the history");
        waitFor(2000);
        shot("account-history");
        press("Statement");
        until(() -> onScreen("Opening balance"), 30000, "the statement");
        waitFor(500);
        shot("statement");
        back();
        until(() -> button("Order a card") != null, 30000, "the account");
        row("Money in");
        until(() -> onScreen("Balance after"), 30000, "the transaction");
        shot("transaction");
        back();
        until(() -> button("Order a card") != null, 30000, "the account");
        back();
        until(() -> onScreen("Total balance"), 30000, "the dashboard");

        // Turning an authenticator app on, then signing in with its code:
        // only then may this device register and sign payments.
        menu("Settings");
        row("Authenticator app");
        until(() -> onScreen("Confirm it is you"), 30000, "the password prompt");
        type(0, PASSWORD);
        press("Continue");
        until(() -> button("Turn on") != null, 30000, "the authenticator screen");
        waitFor(500);
        shot("totp-enrolment");
        String secret = secret();
        long enrolled = System.currentTimeMillis() / 30000L;
        type(0, totp(secret, enrolled));
        press("Turn on");
        press("I have saved them");
        signOut();
        signIn(CUSTOMER);
        until(() -> button("Continue") != null, 30000, "the code screen");
        while (System.currentTimeMillis() / 30000L <= enrolled) {
            waitFor(1000);
        }
        type(0, totp(secret, System.currentTimeMillis() / 30000L));
        shot("sign-in-code");
        press("Continue");
        until(() -> onScreen("Total balance"), 30000, "the dashboard");

        named("account-checking");
        press("Order a card");
        until(() -> onScreen("Sign with this device"), 30000, "the device prompt");
        press("Register");
        until(() -> onScreen("Daily limit"), 30000, "the cards screen");
        until(() -> onScreen("Recent card payments"), 30000, "the card payments");
        waitFor(1000);
        shot("cards");

        menu("Payees");
        press("Add a payee");
        type(0, "customer2@bastion.example");
        type(1, "Robin");
        press("Add");
        until(() -> onScreen("Cooling off"), 30000, "the payee");
        shot("payees");

        menu("Accounts");
        press("Pay someone");
        type(0, "20.00");
        waitFor(500);
        shot("transfer");
        press("Review");
        until(() -> onScreen("Send ") && onScreen(" to "), 30000, "the confirmation");
        waitFor(500);
        shot("transfer-confirm");
        press("Send");
        until(() -> onScreen("Sent"), 30000, "the receipt");
        waitFor(2000);
        shot("receipt");
        press("Done");
        until(() -> onScreen("Total balance"), 30000, "the dashboard");

        menu("Exchange");
        until(() -> onScreen("BTC / USD"), 30000, "the markets");
        waitFor(1000);
        shot("exchange");
        row("BTC / USD");
        until(() -> onScreen("Last price"), 30000, "the order book");
        waitFor(3000);
        shot("order-book");
        press("Market");
        type(0, "100.00");
        press("Place order");
        press("Place");
        until(() -> onScreen("No open orders"), 30000, "the fill");
        waitFor(1500);
        shot("order-filled");

        menu("Send crypto");
        press("Add an address");
        type(0, "bc1qar0srrr7xfkvy5l643lydnw9re59gtzzwf5mdq");
        type(1, "Hardware wallet");
        press("Add");
        press("OK");
        until(() -> onScreen("Hardware wallet"), 30000, "the address");
        waitFor(500);
        shot("withdraw");

        menu("Security Center");
        waitFor(1000);
        shot("security-center");

        menu("Settings");
        waitFor(1500);
        shot("settings");
        row("Unlock PIN");
        type(0, "480261");
        type(1, "480261");
        press("Set PIN");
        until(() -> onScreen("Opens the lock"), 30000, "the PIN to be on");
        // Two minutes without a touch lock the app (AppConfig.IDLE_LOCK_MILLIS).
        until(() -> onScreen("Bastion is locked"), 200000, "the idle lock");
        waitFor(1500);
        shot("lock");

        // The back office: maker, checker and auditor.
        signOutFromLock();
        signInStaff("admin@bastion.example");
        until(() -> onScreen("Awaiting approval"), 30000, "the console");
        press("Verify the audit log");
        press("Verify the ledger");
        until(() -> onScreen("Intact") || onScreen("Problems found"), 30000, "the verification");
        waitFor(1500);
        shot("console-overview");
        section("Journal");
        until(() -> onScreen("Tap an entry"), 30000, "the journal");
        shot("console-journal");
        rowStarting("Order hold");
        until(() -> onScreen("Journal entry"), 30000, "the entry");
        shot("console-entry");
        section("Audit chain");
        until(() -> onScreen("Links checked"), 30000, "the audit chain");
        waitFor(500);
        shot("audit-grid");
        section("General ledger");
        press("Raise an adjustment");
        type(0, "1500.00");
        type(1, "Goodwill credit, case 4471");
        type(2, PASSWORD);
        press("Request adjustment");
        waitFor(4000);
        press("Show as a T-account");
        // The closing balance is the last line the T-account adds: the test
        // thread reads the tree while the EDT builds it, so waiting on an
        // earlier line shot the page before its layout ran.
        until(() -> onScreen("Closing balance"), 30000, "the T-account");
        waitFor(1000);
        shot("console-t-account");
        section("Evidence");
        press("CSV");
        until(() -> onScreen("Saved"), 30000, "the evidence");
        shot("console-evidence");

        signOut();
        signInStaff("admin2@bastion.example");
        // The console opens where the last staff member left it.
        until(() -> title("Administration"), 30000, "the console");
        section("Approvals");
        until(() -> onScreen("Maker-checker"), 30000, "the queue");
        shot("console-approvals");
        row("Pending");
        type(0, "Checked against the customer file");
        type(1, PASSWORD);
        shot("console-approve");
        press("Approve");
        waitFor(1500);

        signOut();
        signInStaff("auditor@bastion.example");
        until(() -> onScreen("Read-only"), 30000, "the console");
        section("Access log");
        until(() -> onScreen("Staff member"), 30000, "the access log");
        waitFor(500);
        shot("console-auditor");
        section("Overview");
        waitFor(1500);
        shot("console-phone");
        return true;
    }

    /// Unlocks with the PIN, then signs out from the menu.
    private void signOutFromLock() {
        type(0, "480261");
        press("Unlock with PIN");
        until(() -> !onScreen("Bastion is locked"), 30000, "the unlock");
        signOut();
    }

    /// Opens a console section: the side list on a wide screen, the picker
    /// on a narrow one.
    private void section(String name) {
        if (button(name) != null) {
            press(name);
            return;
        }
        CN.callSeriallyAndWait(() -> {
            Picker p = (Picker) find(Display.getInstance().getCurrent(),
                    c -> c instanceof Picker && "console-section".equals(c.getName()));
            p.setSelectedString(name);
            // The app's listener only: the picker's own opens its popup, and
            // closing that later would open the section a second time.
            for (Object l : p.getListeners()) {
                if (!l.getClass().getName().startsWith("com.codename1.ui.")) {
                    ((ActionListener) l).actionPerformed(new ActionEvent(p));
                }
            }
        });
        waitFor(800);
    }

    /// The authenticator key the enrolment screen shows, in groups.
    private String secret() {
        StringBuilder out = new StringBuilder();
        List<Component> groups = new ArrayList<Component>();
        all(Display.getInstance().getCurrent(), c -> c instanceof Label
                && "BnKeyGroup".equals(c.getUIID()), groups);
        for (Component c : groups) {
            out.append(((Label) c).getText());
        }
        return out.toString();
    }

    /// Taps the component given that name, or the lead of the row it is in.
    private void named(String name) {
        until(() -> find(Display.getInstance().getCurrent(), c -> name.equals(c.getName())) != null, 30000,
                "a component " + name);
        // Not AndWait: a tap that opens a modal dialog returns only when it closes.
        CN.callSerially(() -> {
            Button b = leadOf(find(Display.getInstance().getCurrent(), x -> name.equals(x.getName())));
            b.pressed();
            b.released();
        });
        waitFor(400);
    }

    private void rowStarting(String text) {
        Match m = c -> c instanceof Label && ((Label) c).getText() != null && ((Label) c).getText().startsWith(text);
        until(() -> rowMatching(m) != null, 30000, "a row " + text);
        // Not AndWait: a tap that opens a modal dialog returns only when it closes.
        CN.callSerially(() -> {
            Button b = rowMatching(m);
            b.pressed();
            b.released();
        });
        waitFor(400);
    }

    // ---- the steps ---------------------------------------------------

    private void signIn(String email) {
        until(() -> button("Sign in") != null, 30000, "the sign-in form");
        type(0, email);
        type(1, PASSWORD);
        press("Sign in");
    }

    /// Signs a staff member in: the password, then the authenticator code. A
    /// code is good once, so a second sign-in in the same half minute waits
    /// for the next one.
    private void signInStaff(String email) throws Exception {
        signIn(email);
        until(() -> button("Continue") != null, 30000, "the code screen");
        long step = System.currentTimeMillis() / 30000L;
        while (step <= lastStaffStep) {
            waitFor(1000);
            step = System.currentTimeMillis() / 30000L;
        }
        lastStaffStep = step;
        type(0, totp(STAFF_TOTP_SECRET, step));
        press("Continue");
    }

    /// Runs a side-menu entry. A screen opened from another one has a back
    /// arrow instead of the menu, so the journey goes back until it has one.
    private void menu(String entry) {
        for (int tries = 0; tries < 4 && menuCommand(entry) == null; tries++) {
            back();
            waitFor(400);
        }
        Command c = menuCommand(entry);
        if (c == null) {
            shot("timed-out");
            throw new RuntimeException("No menu entry " + entry);
        }
        CN.callSerially(() -> c.actionPerformed(new com.codename1.ui.events.ActionEvent(c)));
        waitFor(800);
    }

    private Command menuCommand(String entry) {
        Form f = Display.getInstance().getCurrent();
        if (f == null || f.getToolbar() == null) {
            return null;
        }
        for (Command c : f.getToolbar().getSideMenuCommands()) {
            if (entry.equals(c.getCommandName())) {
                return c;
            }
        }
        return null;
    }

    private void signOut() {
        menu("Sign out");
        until(() -> button("Sign in") != null, 30000, "the sign-in form");
    }

    // ---- finding things ---------------------------------------------

    private boolean title(String text) {
        Form f = Display.getInstance().getCurrent();
        return f != null && text.equals(f.getTitle());
    }

    private Button button(String text) {
        Form f = Display.getInstance().getCurrent();
        return f == null ? null : (Button) find(f, c -> c instanceof Button && text.equals(((Button) c).getText())
                && c.isVisible() && c.isEnabled());
    }

    /// Whether some label or text on the screen contains `text`.
    private boolean onScreen(String text) {
        Form f = Display.getInstance().getCurrent();
        return f != null && find(f, c -> text(c) != null && text(c).contains(text)) != null;
    }

    private static String text(Component c) {
        if (c instanceof Label) {
            return ((Label) c).getText();
        }
        if (c instanceof TextArea) {
            return ((TextArea) c).getText();
        }
        if (c instanceof SpanLabel) {
            return ((SpanLabel) c).getText();
        }
        return null;
    }

    private interface Match {
        boolean is(Component c);
    }

    private static Component find(Component c, Match m) {
        if (m.is(c)) {
            return c;
        }
        if (c instanceof Container) {
            Container box = (Container) c;
            for (int i = 0; i < box.getComponentCount(); i++) {
                Component found = find(box.getComponentAt(i), m);
                if (found != null) {
                    return found;
                }
            }
        }
        return null;
    }

    private static void all(Component c, Match m, List<Component> out) {
        if (m.is(c)) {
            out.add(c);
        }
        if (c instanceof Container) {
            Container box = (Container) c;
            for (int i = 0; i < box.getComponentCount(); i++) {
                all(box.getComponentAt(i), m, out);
            }
        }
    }

    // ---- acting -----------------------------------------------------

    private void press(String text) {
        until(() -> button(text) != null, 30000, "a button " + text);
        // Not AndWait: a tap that opens a modal dialog returns only when it closes.
        CN.callSerially(() -> {
            Button b = button(text);
            b.pressed();
            b.released();
        });
        waitFor(400);
    }

    /// Taps a list row by its title: the row's lead button.
    private void row(String text) {
        until(() -> rowFor(text) != null, 30000, "a row " + text);
        // Not AndWait: a tap that opens a modal dialog returns only when it closes.
        CN.callSerially(() -> {
            Button b = rowFor(text);
            b.pressed();
            b.released();
        });
        waitFor(400);
    }

    private Button rowFor(String text) {
        return rowMatching(c -> c instanceof Label && text.equals(((Label) c).getText()));
    }

    /// The lead button of the first row holding a label that matches.
    private Button rowMatching(Match m) {
        Form f = Display.getInstance().getCurrent();
        if (f == null) {
            return null;
        }
        List<Component> labels = new ArrayList<Component>();
        all(f, m, labels);
        for (Component label : labels) {
            Button b = leadOf(label);
            if (b != null) {
                return b;
            }
        }
        return null;
    }

    private static Button leadOf(Component c) {
        if (c instanceof Button) {
            return (Button) c;
        }
        for (Component p = c; p != null; p = p.getParent()) {
            if (p instanceof Container && ((Container) p).getLeadComponent() instanceof Button) {
                return (Button) ((Container) p).getLeadComponent();
            }
        }
        return null;
    }

    /// Types into the `index`th text field on the screen.
    private void type(int index, String value) {
        until(() -> field(index) != null, 30000, "text field " + index);
        CN.callSeriallyAndWait(() -> field(index).setText(value));
    }

    private TextArea field(int index) {
        Form f = Display.getInstance().getCurrent();
        if (f == null) {
            return null;
        }
        List<Component> fields = new ArrayList<Component>();
        all(f, c -> c instanceof TextArea && ((TextArea) c).isEditable() && c.isVisible(), fields);
        return index < fields.size() ? (TextArea) fields.get(index) : null;
    }

    private void back() {
        CN.callSeriallyAndWait(() -> {
            Command c = Display.getInstance().getCurrent().getBackCommand();
            if (c != null) {
                c.actionPerformed(null);
            }
        });
        waitFor(400);
    }

    private interface Check {
        boolean ok();
    }

    private void until(Check check, int millis, String what) {
        long deadline = System.currentTimeMillis() + millis;
        while (!check.ok()) {
            if (System.currentTimeMillis() > deadline) {
                Form f = Display.getInstance().getCurrent();
                shot("timed-out");
                throw new RuntimeException("Timed out waiting for " + what + " (on "
                        + (f == null ? "no form" : f.getTitle()) + ")");
            }
            waitFor(100);
        }
    }

    /// The screen as the customer sees it, captured from the display.
    private void shot(final String name) {
        final String dir = System.getProperty("bastion.shots.dir");
        if (dir == null) {
            return;
        }
        final Image[] captured = new Image[1];
        CN.callSeriallyAndWait(() -> captured[0] = Display.getInstance().captureScreen());
        if (captured[0] == null) {
            return;
        }
        String out = dir.startsWith("file:") ? dir : "file://" + dir;
        FileSystemStorage files = FileSystemStorage.getInstance();
        try {
            files.mkdir(out);
            try (OutputStream png = files.openOutputStream(out + "/python-" + name + ".png")) {
                ImageIO.getImageIO().save(captured[0], png, ImageIO.FORMAT_PNG, 1f);
            }
        } catch (java.io.IOException e) {
            throw new RuntimeException(e);
        }
    }

    // ---- the authenticator ------------------------------------------

    private static String totp(String base32, long step) throws Exception {
        byte[] counter = new byte[8];
        long left = step;
        for (int i = 7; i >= 0; i--) {
            counter[i] = (byte) left;
            left >>>= 8;
        }
        Mac mac = Mac.getInstance("HmacSHA1");
        mac.init(new SecretKeySpec(base32(base32), "HmacSHA1"));
        byte[] h = mac.doFinal(counter);
        int o = h[h.length - 1] & 15;
        int bin = ((h[o] & 0x7f) << 24) | ((h[o + 1] & 0xff) << 16) | ((h[o + 2] & 0xff) << 8)
                | (h[o + 3] & 0xff);
        String code = "00000" + (bin % 1000000);
        return code.substring(code.length() - 6);
    }

    private static byte[] base32(String text) {
        String alphabet = "ABCDEFGHIJKLMNOPQRSTUVWXYZ234567";
        java.io.ByteArrayOutputStream out = new java.io.ByteArrayOutputStream();
        int buffer = 0;
        int bits = 0;
        for (int i = 0; i < text.length(); i++) {
            int v = alphabet.indexOf(text.charAt(i));
            if (v < 0) {
                continue;
            }
            buffer = (buffer << 5) | v;
            bits += 5;
            if (bits >= 8) {
                out.write((buffer >> (bits - 8)) & 0xff);
                bits -= 8;
            }
        }
        return out.toByteArray();
    }
}
