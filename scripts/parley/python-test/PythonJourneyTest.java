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
package com.codenameone.examples.parley;

import com.codename1.components.SpanLabel;
import com.codename1.components.Switch;
import com.codename1.io.ConnectionRequest;
import com.codename1.io.FileSystemStorage;
import com.codename1.io.JSONParser;
import com.codename1.io.NetworkManager;
import com.codename1.io.Util;
import com.codename1.io.RequestAuthorizer;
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
import com.codename1.ui.util.ImageIO;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/// The Python edition's journey: every screen the Java edition's end-to-end
/// tests capture, against the real server, each shot written as
/// `python-<name>.png` to `parley.shots.dir`. The application is the
/// transpiled Python, started the way its entry class starts it; this test
/// presses what a person would, finding each control by the name the screen
/// gave it. The names are the same in both editions.
///
/// The other person in a conversation acts through the API, signed in with
/// the same authorization-code flow the app uses, as in the Java edition's
/// `Actor`.
public class PythonJourneyTest extends AbstractTest {
    private static final String PASSWORD = "parley-demo";
    private static final String ALICE = "alice@parley.example";
    private static final String BOB = "bob@parley.example";
    private static final String CAROL = "carol@parley.example";
    private static final String ADMIN = "admin@parley.example";
    private static final String SECRET = "the trailhead is at the north gate";
    private static final String ANSWER_SDP =
            "v=0\\r\\no=- 1 2 IN IP4 127.0.0.1\\r\\ns=-\\r\\nt=0 0\\r\\n"
            + "m=audio 9 UDP/TLS/RTP/SAVPF 111\\r\\na=mid:0\\r\\na=sendrecv\\r\\n";

    @Override
    public boolean shouldExecuteOnEDT() {
        return false;
    }

    @Override
    public int getTimeoutMillis() {
        return 1800000;
    }

    @Override
    public boolean runTest() throws Exception {
        // A fresh install: the last run's keys and session stay in the
        // simulator's storage, and the server they belong to is gone.
        com.codename1.io.Storage.getInstance().clearStorage();
        com.codename1.io.Storage.getInstance().clearCache();
        com.codename1.io.Preferences.clearAll();
        CN.callSeriallyAndWait(() -> {
            try {
                com.codename1.generated.python.PythonModules.runMain();
            } catch (Throwable err) {
                err.printStackTrace();
                throw new RuntimeException(err);
            }
        });
        waitForForm("Welcome");
        waitFor(800);
        shot("welcome");
        signIn();
        register();
        encryptedChat();
        group();
        bot();
        call();
        settings();
        admin();
        return true;
    }

    // ------------------------------------------------------------ the flows

    /// A wrong password, then the right one; a member is refused the admin's API.
    private void signIn() {
        click("signIn");
        waitForForm("SignIn");
        type("email", ALICE);
        type("password", "not-the-password");
        click("submit");
        until(() -> text("error").length() > 0, 20000, "the sign-in error");
        assertEqual("SignIn", Display.getInstance().getCurrent().getName());
        type("password", PASSWORD);
        click("submit");
        home("Chats");
        until(() -> has("chat-Weekend hike"), 30000, "the seeded group in the list");
        shot("chats");
        // Asking for the admin's screens without the role gets nothing of
        // them, and the server refuses the admin's API to the same token.
        assertFalse(overflowHas("Admin console"), "alice has no admin console");
        Actor alice = Actor.signIn(ALICE);
        alice.get("/api/admin/stats");
        assertEqual(403, alice.status, "a member asking for the admin's numbers");
        alice.get("/api/me");
        assertEqual(200, alice.status);
        signOut();
    }

    /// A new account: register, be signed in, verify the phone, arrive.
    private void register() {
        click("register");
        waitForForm("Register");
        type("name", "Nico Newcomer");
        type("email", "new.python@parley.example");
        type("phone", "+1 555 010 " + (System.currentTimeMillis() % 9000 + 1000));
        type("password", PASSWORD);
        shot("register");
        click("submit");
        // Registered and signed in, and asked for the code. The test server
        // sends no text; it says what the code is.
        waitForForm("VerifyPhone");
        until(() -> text("demoCode").indexOf("code is ") > 0, 20000, "the demo code");
        shot("verify-phone");
        String notice = text("demoCode");
        int at = notice.indexOf("code is ") + 8;
        String code = notice.substring(at, at + 6);
        // A wrong code is refused by the server, and says so.
        type("code", "000000".equals(code) ? "111111" : "000000");
        click("submit");
        until(() -> text("error").length() > 0, 20000, "the wrong-code error");
        type("code", code);
        click("submit");
        home("Chats");
        signOut();
    }

    /// Bob's device exists, Alice writes to him, and Bob reads it; the server
    /// holds no plaintext.
    private void encryptedChat() {
        signInAs(BOB);
        // Bob's device registers and publishes its prekeys on sign in.
        final Actor bob = Actor.signIn(BOB);
        until(() -> !bob.list("/api/devices").isEmpty(), 30000, "bob's device");
        waitFor(1500);
        signOut();
        signInAs(ALICE);
        click("newChat");
        waitForForm("NewChat");
        type("contactSearch", "Bob");
        click("contact-" + BOB);
        waitForForm("Chat");
        say(SECRET);
        untilShown(SECRET, "alice's own message");
        // Sent: the server accepted a copy for every one of Bob's devices.
        until(() -> sentTicks() >= 1, 30000, "the message to be sent");
        shot("direct-chat-sent");
        List<Object> devices = bob.list("/api/devices");
        assertTrue(!devices.isEmpty(), "bob has a device");
        for (Object device : devices) {
            String id = Actor.text(asMap(device), "id");
            // Fetched and not acknowledged: still waiting for Bob afterwards.
            Map<String, Object> waiting = bob.get("/api/messages/" + id + "?limit=50");
            assertEqual(200, bob.status, "bob's queue");
            assertTrue(String.valueOf(waiting).indexOf("trailhead") < 0,
                    "the server holds the message in the clear");
        }
        back();
        waitForForm("Chats");
        signOut();
        // Bob's device decrypts it.
        signInAs(BOB);
        until(() -> has("chat-Alice Avery"), 30000, "the chat with alice");
        openChat("Alice Avery");
        untilShown(SECRET, "bob reading alice's message");
        say("see you there");
        untilShown("see you there", "bob's answer");
        shot("direct-chat-received");
        // Safety numbers exist for the session both now share.
        click("info");
        waitForForm("ConversationInfo");
        click("safety");
        waitForForm("Safety");
        until(() -> firstNamed("safety-").length() > 0, 20000, "a safety number");
        back();
        waitForForm("ConversationInfo");
        back();
        waitForForm("Chat");
        back();
        waitForForm("Chats");
        signOut();
    }

    /// A group made from the app, a message to all of it, the timer.
    private void group() {
        // Carol's device must exist for a copy to be made for it.
        signInAs(CAROL);
        final Actor carol = Actor.signIn(CAROL);
        until(() -> !carol.list("/api/devices").isEmpty(), 30000, "carol's device");
        waitFor(1500);
        signOut();
        signInAs(ALICE);
        overflow("New group");
        waitForForm("NewGroup");
        type("groupName", "Book club");
        type("contactSearch", "Carol");
        click("pick-" + CAROL);
        until(() -> findByName("chosen") != null, 20000, "the chosen members");
        shot("new-group");
        click("createGroup");
        waitForForm("Chat");
        say("first book: Dune");
        untilShown("first book: Dune", "the group message");
        click("info");
        waitForForm("ConversationInfo");
        until(() -> has("timer-3600"), 20000, "the timer choice");
        click("timer-3600");
        shot("group-info");
        back();
        waitForForm("Chat");
        back();
        waitForForm("Chats");
        signOut();
        signInAs(CAROL);
        openChat("Book club");
        untilShown("first book: Dune", "carol reading the group message");
        back();
        waitForForm("Chats");
        signOut();
    }

    /// The chat with the demo bot: plain text, said so, and answered.
    private void bot() {
        signInAs(ALICE);
        openChat("Parley Bot");
        until(() -> findByName("notEncrypted") != null, 20000, "the not-encrypted banner");
        say("hello");
        untilShown("hello", "the message sent");
        untilShown("Hi Alice! I am the Parley demo bot. Ask me for \"help\".", "the bot's answer");
        shot("bot-chat");
        say("an echo");
        untilShown("an echo", "the echo");
        back();
        waitForForm("Chats");
        signOut();
    }

    /// A voice call from the app, answered by the other side through the
    /// signalling relay.
    private void call() {
        signInAs(ALICE);
        click("newChat");
        waitForForm("NewChat");
        type("contactSearch", "Bob");
        click("contact-" + BOB);
        waitForForm("Chat");
        click("voiceCall");
        waitForForm("Call");
        untilText("callState", "Calling...");
        shot("call-outgoing");
        final Actor bob = Actor.signIn(BOB);
        final String[] id = new String[1];
        until(() -> (id[0] = ringing(bob)) != null, 20000, "the call ringing for bob");
        signal(bob, id[0], "ACCEPT", "");
        signal(bob, id[0], "ANSWER", ANSWER_SDP);
        untilText("callState", "End-to-end encrypted");
        shot("call-connected");
        click("mute");
        until(() -> has("mute"), 20000, "the mute button again");
        click("hangUp");
        waitForForm("Chat");
        until(() -> "ENDED".equals(state(bob, id[0])), 20000, "the call ended on the server");
        back();
        waitForForm("Chats");
        signOut();
    }

    /// The settings that live with the account.
    private void settings() {
        final Actor carol = Actor.signIn(CAROL);
        signInAs(CAROL);
        overflow("Settings");
        waitForForm("Settings");
        untilText("signOut", "Sign out");
        shot("settings");
        click("language-he");
        until(() -> text("signOut").length() > 0 && !"Sign out".equals(text("signOut")), 20000,
                "the screen to be in Hebrew");
        until(() -> "he".equals(Actor.text(carol.get("/api/account/preferences"), "language")),
                20000, "the language to be kept with the account");
        shot("settings-hebrew");
        click("language-en");
        untilText("signOut", "Sign out");
        click("theme-dark");
        until(() -> "dark".equals(Actor.text(carol.get("/api/account/preferences"), "theme")),
                20000, "the theme to be kept with the account");
        shot("settings-dark");
        click("theme-system");
        click("privacySettings");
        waitForForm("Privacy");
        shot("privacy");
        flip("readReceipts");
        until(() -> "false".equals(String.valueOf(carol.get("/api/account/preferences")
                .get("readReceipts"))), 20000, "read receipts off on the account");
        flip("readReceipts");
        until(() -> "true".equals(String.valueOf(carol.get("/api/account/preferences")
                .get("readReceipts"))), 20000, "read receipts back on");
        back();
        waitForForm("Settings");
        until(() -> {
            Map<String, Object> kept = carol.get("/api/account/preferences");
            return "system".equals(Actor.text(kept, "theme"))
                    && "en".equals(Actor.text(kept, "language"));
        }, 20000, "the account to hold what was chosen");
        click("signOut");
        waitForForm("Welcome");
    }

    /// The admin screens: the numbers, the seeded report resolved, and an
    /// account made an admin and blocked.
    private void admin() {
        final Actor dan = Actor.signIn("dan@parley.example");
        signInAs(ADMIN);
        overflow("Admin console");
        waitForForm("Admin");
        until(() -> text("statUsers").length() > 0 && !"0".equals(text("statUsers")), 20000,
                "the dashboard's numbers");
        shot("admin-dashboard");
        // The report the demo seeds, resolved with a reason.
        until(() -> has("alert-reports"), 20000, "the dashboard to say a report is waiting");
        click("alert-reports");
        waitForForm("Reports");
        until(() -> firstNamed("report-").length() > 0, 20000, "the seeded report");
        click(firstNamed("report-"));
        waitForForm("Report");
        until(() -> findByName("evidence") != null, 20000, "the evidence the reporter attached");
        shot("admin-report");
        click("resolve");
        waitForForm("Reason");
        type("reason", "Warned the account");
        click("confirm");
        waitForForm("Reports");
        back();
        waitForForm("Admin");
        // Make Dan an admin, and take it away.
        click("menu-open");
        click("menu-users");
        waitForForm("Users");
        click("user-dan@parley.example");
        waitForForm("User");
        flipTo("admin", true);
        until(() -> {
            dan.get("/api/admin/stats");
            return dan.status == 200;
        }, 20000, "the grant to reach dan's existing token");
        Map<String, Object> me = dan.get("/api/me");
        assertEqual("true", String.valueOf(me.get("admin")), "/api/me reports the new role");
        flipTo("admin", false);
        until(() -> {
            dan.get("/api/admin/stats");
            return dan.status == 403;
        }, 20000, "the role to be taken away again");
        // Blocking refuses the account's token, and lifting it lets it back.
        click("block");
        waitForForm("Reason");
        click("confirm");
        until(() -> text("error").length() > 0, 20000, "a block with no reason to be refused");
        type("reason", "Asked to be locked while travelling");
        click("confirm");
        untilText("standing", "Blocked");
        dan.get("/api/me");
        assertEqual(401, dan.status, "a blocked account's token");
        click("unblock");
        untilText("standing", "In good standing");
        until(() -> {
            dan.get("/api/me");
            return dan.status == 200;
        }, 20000, "the block to be lifted");
        back();
        waitForForm("Users");
        back();
        waitForForm("Admin");
        click("menu-open");
        click("menu-bridges");
        waitForForm("Bridges");
        back();
        waitForForm("Admin");
        click("menu-open");
        click("switch-chats");
        waitForForm("Chats");
        signOut();
    }

    // ------------------------------------------------------------ the helpers

    private void signInAs(String email) {
        waitForForm("Welcome");
        click("signIn");
        waitForForm("SignIn");
        type("email", email);
        type("password", PASSWORD);
        click("submit");
        home("Chats");
    }

    // The first sign-in on a device asks whether usage may be reported; the
    // answer is no, as the Java edition's tests give it.
    private void home(String name) {
        until(() -> isForm(name) || findByName("consentNo") != null, 30000, "the " + name + " screen");
        if (findByName("consentNo") != null) {
            click("consentNo");
        }
        waitForForm(name);
    }

    /// Signs out: from the chats through Settings, from the admin console
    /// through its menu.
    private void signOut() {
        if (isForm("Admin")) {
            click("menu-open");
            click("menu-signOut");
        } else {
            if (!isForm("Settings")) {
                overflow("Settings");
                waitForForm("Settings");
            }
            click("signOut");
        }
        waitForForm("Welcome");
    }

    private Command overflowCommand(final String name) {
        final Command[] found = new Command[1];
        CN.callSeriallyAndWait(() -> {
            Form form = Display.getInstance().getCurrent();
            if (form != null && form.getToolbar() != null) {
                for (Command each : form.getToolbar().getOverflowCommands()) {
                    if (name.equals(each.getCommandName())) {
                        found[0] = each;
                    }
                }
            }
        });
        return found[0];
    }

    private boolean overflowHas(String name) {
        return overflowCommand(name) != null;
    }

    /// Chooses an entry of the title bar's overflow menu.
    private void overflow(final String name) {
        until(() -> overflowHas(name), 20000, "the " + name + " command");
        final Command command = overflowCommand(name);
        CN.callSeriallyAndWait(() -> command.actionPerformed(new com.codename1.ui.events.ActionEvent(command)));
        waitFor(300);
    }

    private void openChat(String title) {
        waitForForm("Chats");
        until(() -> has("chat-" + title), 30000, "the chat " + title + " in the list");
        click("chat-" + title);
        waitForForm("Chat");
    }

    private void say(String text) {
        type("composer", text);
        click("send");
    }

    private boolean shows(final String text) {
        final boolean[] found = new boolean[1];
        CN.callSeriallyAndWait(() -> found[0] = find(Display.getInstance().getCurrent(), text));
        return found[0];
    }

    private void untilShown(final String text, String what) {
        until(() -> shows(text), 30000, what + " (\"" + text + "\")");
    }

    private static boolean find(Container in, String text) {
        for (int i = 0; in != null && i < in.getComponentCount(); i++) {
            Component each = in.getComponentAt(i);
            if (each instanceof SpanLabel && text.equals(((SpanLabel) each).getText())) {
                return true;
            }
            if (each instanceof Label && text.equals(((Label) each).getText())) {
                return true;
            }
            if (each instanceof Container && find((Container) each, text)) {
                return true;
            }
        }
        return false;
    }

    /// The highest delivery state of any tick on the open chat: the ticks are
    /// named `tick-<message>-<state>`, and 1 is sent.
    private int sentTicks() {
        String name = firstNamed("tick-");
        int dash = name.lastIndexOf('-');
        if (name.length() == 0 || dash < 0) {
            return -1;
        }
        try {
            return Integer.parseInt(name.substring(dash + 1));
        } catch (NumberFormatException none) {
            return -1;
        }
    }

    private static Map<String, Object> asMap(Object each) {
        @SuppressWarnings("unchecked")
        Map<String, Object> map = (Map<String, Object>) each;
        return map;
    }

    private void signal(Actor actor, String call, String type, String payload) {
        // Bob signs in with no device of his own here, so he names none: the
        // server refuses a device that is not the signaller's.
        actor.post("/api/calls/" + call + "/signal", "{\"callId\":\"" + call + "\",\"type\":\""
                + type + "\",\"payload\":\"" + payload + "\",\"fromDevice\":\"\"}");
        assertEqual(200, actor.status, "the " + type + " signal");
    }

    private static String ringing(Actor bob) {
        for (Object each : bob.list("/api/calls")) {
            if (each instanceof Map && "RINGING".equals(Actor.text(asMap(each), "state"))) {
                return Actor.text(asMap(each), "id");
            }
        }
        return null;
    }

    private static String state(Actor bob, String call) {
        for (Object each : bob.list("/api/calls")) {
            if (each instanceof Map && call.equals(Actor.text(asMap(each), "id"))) {
                return Actor.text(asMap(each), "state");
            }
        }
        return "";
    }

    /// A switch is not a button: flip it the way a tap would.
    private void flip(final String name) {
        until(() -> findByName(name) instanceof Switch, 20000, "a switch called " + name);
        CN.callSeriallyAndWait(() -> {
            Switch toggle = (Switch) findByName(name);
            toggle.setValue(!toggle.isValue());
        });
    }

    private void flipTo(final String name, final boolean value) {
        until(() -> findByName(name) instanceof Switch, 20000, "a switch called " + name);
        CN.callSeriallyAndWait(() -> ((Switch) findByName(name)).setValue(value));
    }

    private void back() {
        CN.callSeriallyAndWait(() -> Display.getInstance().getCurrent().getBackCommand().actionPerformed(null));
        waitFor(300);
    }

    private boolean has(String name) {
        return findByName(name) != null;
    }

    private String text(String name) {
        Component found = findByName(name);
        if (found instanceof SpanLabel) {
            return ((SpanLabel) found).getText();
        }
        if (found instanceof Label) {
            return ((Label) found).getText();
        }
        if (found instanceof TextArea) {
            return ((TextArea) found).getText();
        }
        return "";
    }

    private void untilText(final String name, final String expected) {
        until(() -> expected.equals(text(name)), 30000,
                name + " to read \"" + expected + "\" (it reads \"" + text(name) + "\")");
    }

    private void type(final String name, final String text) {
        until(() -> findByName(name) instanceof TextArea, 20000, "a field called " + name);
        CN.callSeriallyAndWait(() -> ((TextArea) findByName(name)).setText(text));
    }

    private void click(final String name) {
        until(() -> findByName(name) != null, 20000, "a component called " + name);
        CN.callSeriallyAndWait(() -> {
            Component c = findByName(name);
            if (c.getComponentForm() != null) {
                c.getComponentForm().scrollComponentToVisible(c);
            }
            if (c instanceof Button) {
                ((Button) c).pressed();
                ((Button) c).released();
            } else {
                // A row is a container holding its button: tap the form where
                // the row is, as a finger would.
                Form f = c.getComponentForm();
                int x = c.getAbsoluteX() + c.getWidth() / 2;
                int y = c.getAbsoluteY() + c.getHeight() / 2;
                f.pointerPressed(x, y);
                f.pointerReleased(x, y);
            }
        });
        waitFor(300);
    }

    private String firstNamed(final String prefix) {
        final String[] found = {""};
        CN.callSeriallyAndWait(() -> found[0] = firstNamed(Display.getInstance().getCurrent(), prefix));
        return found[0];
    }

    private static String firstNamed(Component c, String prefix) {
        if (c == null) {
            return "";
        }
        if (c.getName() != null && c.getName().startsWith(prefix) && c.isVisible()) {
            return c.getName();
        }
        if (c instanceof Container) {
            Container box = (Container) c;
            for (int i = 0; i < box.getComponentCount(); i++) {
                String inner = firstNamed(box.getComponentAt(i), prefix);
                if (inner.length() > 0) {
                    return inner;
                }
            }
        }
        return "";
    }

    private boolean isForm(String name) {
        Form f = Display.getInstance().getCurrent();
        return f != null && name.equals(f.getName());
    }

    private void waitForForm(final String name) {
        until(() -> isForm(name), 30000, "the " + name + " screen");
        waitFor(300);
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
                        + (f == null ? "no form" : f.getName()) + ")");
            }
            waitFor(100);
        }
    }

    private void shot(final String name) {
        final String dir = System.getProperty("parley.shots.dir");
        if (dir == null) {
            return;
        }
        waitFor(1500);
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

    // ------------------------------------------------------------ the other person

    /// The other person in a test. The app on screen is one user; a
    /// conversation needs two, so the second one acts through the API
    /// directly, with their own token.
    static final class Actor {
        private static final String CLIENT_ID = "parley-app";
        private static final String REDIRECT = "http://127.0.0.1/callback";
        // One sign-in for each account for the whole run: the server limits
        // how often an address may sign in.
        private static final Map<String, Actor> SIGNED_IN = new HashMap<String, Actor>();
        private final String token;
        int status;

        private Actor(String token) {
            this.token = token;
        }

        static Actor signIn(String email) {
            Actor known = SIGNED_IN.get(email);
            if (known != null) {
                return new Actor(known.token);
            }
            Actor fresh = new Actor(authenticate(email));
            SIGNED_IN.put(email, fresh);
            return fresh;
        }

        private static String server() {
            String url = System.getProperty("parley.server.url");
            return url.endsWith("/") ? url.substring(0, url.length() - 1) : url;
        }

        /// The authorization-code flow with PKCE, the way the app signs in.
        private static String authenticate(String email) {
            try {
                byte[] raw = new byte[32];
                new java.security.SecureRandom().nextBytes(raw);
                String verifier = Util.encodeUrl(com.codename1.util.Base64.encodeNoNewline(raw));
                verifier = verifier.replace("=", "").replace("+", "-").replace("/", "_");
                byte[] digest = MessageDigest.getInstance("SHA-256").digest(verifier.getBytes("US-ASCII"));
                String challenge = com.codename1.util.Base64.encodeNoNewline(digest)
                        .replace("=", "").replace("+", "-").replace("/", "_");
                String state = "journey" + System.nanoTime();
                Step login = new Step("POST", server() + "/login");
                login.addArgument("username", email.trim().toLowerCase());
                login.addArgument("password", PASSWORD);
                login.run();
                if (login.session == null) {
                    throw new RuntimeException("login " + login.status);
                }
                Step authorize = new Step("GET", server() + "/oauth2/authorize");
                authorize.addRequestHeader("Cookie", login.session);
                authorize.addArgument("response_type", "code");
                authorize.addArgument("client_id", CLIENT_ID);
                authorize.addArgument("redirect_uri", REDIRECT);
                authorize.addArgument("scope", "openid profile");
                authorize.addArgument("state", state);
                authorize.addArgument("code_challenge", challenge);
                authorize.addArgument("code_challenge_method", "S256");
                authorize.run();
                String code = parameter(authorize.location, "code");
                if (code == null) {
                    throw new RuntimeException("authorize " + authorize.status);
                }
                Step token = new Step("POST", server() + "/oauth2/token");
                token.addArgument("grant_type", "authorization_code");
                token.addArgument("code", code);
                token.addArgument("redirect_uri", REDIRECT);
                token.addArgument("code_verifier", verifier);
                token.addArgument("client_id", CLIENT_ID);
                token.run();
                Object access = token.json().get("access_token");
                if (!(access instanceof String)) {
                    throw new RuntimeException("token " + token.status);
                }
                return (String) access;
            } catch (java.security.NoSuchAlgorithmException | java.io.UnsupportedEncodingException err) {
                throw new RuntimeException(err);
            }
        }

        private static String parameter(String url, String name) {
            int query = url == null ? -1 : url.indexOf('?');
            if (query < 0) {
                return null;
            }
            for (String pair : url.substring(query + 1).split("&")) {
                if (pair.startsWith(name + "=")) {
                    return Util.decode(pair.substring(name.length() + 1), "UTF-8", false);
                }
            }
            return null;
        }

        Map<String, Object> get(String path) {
            return send("GET", path, null);
        }

        Map<String, Object> post(String path, String json) {
            return send("POST", path, json == null ? "{}" : json);
        }

        private Map<String, Object> send(String method, String path, String json) {
            Step request = new Step(method, server() + path);
            if (json != null) {
                request.setContentType("application/json");
                request.setRequestBody(json);
            }
            request.addRequestHeader("Authorization", "Bearer " + token);
            request.run();
            status = request.status;
            return request.json();
        }

        List<Object> list(String path) {
            Object root = get(path).get("root");
            @SuppressWarnings("unchecked")
            List<Object> out = root instanceof List ? (List<Object>) root : new ArrayList<Object>();
            return out;
        }

        static String text(Map<String, Object> json, String key) {
            Object value = json.get(key);
            return value instanceof String ? (String) value : "";
        }
    }

    /// One request, answered in place: no redirect followed, no cookie jar,
    /// no bearer token but the one it is given.
    static final class Step extends ConnectionRequest {
        int status;
        String location;
        String session;
        private byte[] body;

        Step(String method, String url) {
            setUrl(url);
            setHttpMethod(method);
            setPost(!"GET".equals(method));
            setFollowRedirects(false);
            setCookiesEnabled(false);
            setReadResponseForErrors(true);
            setDuplicateSupported(true);
            setFailSilently(true);
            setAuthorizer(RequestAuthorizer.NONE);
        }

        void run() {
            NetworkManager.getInstance().addToQueueAndWait(this);
            if (status == 0) {
                status = getResponseCode();
            }
        }

        Map<String, Object> json() {
            if (body == null || body.length == 0 || body[0] != '{' && body[0] != '[') {
                return new HashMap<String, Object>();
            }
            try {
                return new JSONParser().parseJSON(new InputStreamReader(new ByteArrayInputStream(body), "UTF-8"));
            } catch (IOException malformed) {
                return new HashMap<String, Object>();
            }
        }

        @Override
        protected void readHeaders(Object connection) throws IOException {
            location = getHeader(connection, "Location");
            String[] cookies = getHeaders(connection, "Set-Cookie");
            for (int i = 0; cookies != null && i < cookies.length; i++) {
                if (cookies[i] != null && cookies[i].startsWith("CN1SESSION=")) {
                    int end = cookies[i].indexOf(';');
                    session = end < 0 ? cookies[i] : cookies[i].substring(0, end);
                }
            }
        }

        @Override
        protected void handleErrorResponseCode(int code, String message) {
            status = code;
        }

        @Override
        protected void readResponse(java.io.InputStream input) throws IOException {
            if (status == 0) {
                status = getResponseCode();
            }
            body = Util.readInputStream(input);
        }
    }
}
