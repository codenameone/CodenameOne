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
package com.codenameone.examples.plaza;

import com.codename1.analytics.AbstractAnalyticsProvider;
import com.codename1.analytics.AnalyticsCrashReport;
import com.codename1.analytics.AnalyticsEvent;
import com.codename1.components.SpanLabel;
import com.codename1.components.Switch;
import com.codename1.io.CharArrayReader;
import com.codename1.io.ConnectionRequest;
import com.codename1.io.FileSystemStorage;
import com.codename1.io.JSONParser;
import com.codename1.io.NetworkManager;
import com.codename1.io.RequestAuthorizer;
import com.codename1.python.runtime.Gil;
import com.codename1.python.runtime.Py;
import com.codename1.python.runtime.PyBuiltin;
import com.codename1.python.runtime.PyJavaObject;
import com.codename1.python.runtime.PyModule;
import com.codename1.testing.AbstractTest;
import com.codename1.ui.Button;
import com.codename1.ui.CN;
import com.codename1.ui.Component;
import com.codename1.ui.Container;
import com.codename1.ui.Display;
import com.codename1.ui.Form;
import com.codename1.ui.Image;
import com.codename1.ui.Label;
import com.codename1.ui.TextArea;
import com.codename1.ui.util.ImageIO;
import java.io.IOException;
import java.io.OutputStream;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/// The Python edition's journey: the screens the Java edition's end-to-end
/// tests capture, against the real server, each shot written as
/// `python-<name>.png` to `plaza.shots.dir`. The application is the
/// transpiled Python, started the way its entry class starts it; this test
/// presses what a person would, finding each control by the name the screen
/// gave it. The names are the same in both editions.
public class PythonJourneyTest extends AbstractTest {
    private static final String PASSWORD = "plaza-demo";
    private static final String MEMBER = "member@plaza.example";
    private static final String SECOND_MEMBER = "member2@plaza.example";
    private static final String MODERATOR = "moderator@plaza.example";
    private static final String ADMIN = "admin@plaza.example";

    @Override
    public boolean shouldExecuteOnEDT() {
        return false;
    }

    @Override
    public int getTimeoutMillis() {
        return 900000;
    }

    /// What the app reports, from the moment the journey starts.
    private final Recorder recorder = new Recorder();

    /// Whether this run is the desktop pass (run-python-e2e.sh's second
    /// run, Linux only): the admin console in a wide desktop window.
    private static boolean desktopRun() {
        return "true".equals(System.getProperty("plaza.e2e.desktop"));
    }

    @Override
    public boolean runTest() throws Exception {
        // A device that has never been asked: the consent screen is part of the journey.
        com.codename1.analytics.Analytics.setConsent(null);
        startApp();
        if (desktopRun()) {
            desktopAdmin();
            return true;
        }
        // Every report goes to the recorder, and nowhere else.
        python("plaza.telemetry", "use", new PyJavaObject(recorder));
        waitForForm("Welcome");
        waitFor(800);
        shot("welcome");
        // The server, not the app, keeps a member out of the admin API, and
        // anyone without a token out of everything.
        Actor member = Actor.signIn(MEMBER);
        member.get("/api/admin/stats");
        check(member.status == 403, "a member's token on the admin API: " + member.status);
        member.get("/api/me");
        check(member.status == 200, "a member's token on /api/me: " + member.status);
        Actor nobody = Actor.anonymous();
        nobody.get("/api/me");
        check(nobody.status == 401, "no token on /api/me: " + nobody.status);
        register();
        wrongPassword();
        member();
        settings();
        moderator();
        admin();
        return true;
    }

    private void startApp() {
        CN.callSeriallyAndWait(() -> {
            try {
                com.codename1.generated.python.PythonModules.runMain();
            } catch (RuntimeException err) {
                // Say what the application's own start-up raised, rather than
                // leaving the test to time out waiting for a screen.
                err.printStackTrace();
                throw err;
            }
        });
    }

    private void register() {
        click("register");
        waitForForm("Register");
        type("name", "Nico Newcomer");
        type("email", "new.python@plaza.example");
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
        home("Feed");
        signOut();
    }

    private void wrongPassword() {
        click("signIn");
        waitForForm("SignIn");
        type("email", MEMBER);
        type("password", "not-the-password");
        click("submit");
        until(() -> text("error").length() > 0, 20000, "the sign-in error");
        type("password", PASSWORD);
        click("submit");
        home("Feed");
        waitFor(1500);
        shot("feed-home");
    }

    private void member() {
        if (findByName("feeds-latest") instanceof Button) {
            click("feeds-latest");
        }
        until(() -> firstNamed("post-").length() > 0, 30000, "the feed's posts");
        waitFor(500);
        shot("feed-latest");
        final String id = firstNamed("post-").substring("post-".length());
        click("comments-" + id);
        // A phone opens a Post screen; a tablet shows the post beside the feed.
        until(() -> isForm("Post") || findByName("answer") != null, 30000, "the post");
        until(() -> findByName("react-" + id) != null || findByName("up-" + id) != null, 20000,
                "the reaction button");
        click(findByName("react-" + id) != null ? "react-" + id : "up-" + id);
        waitFor(800);
        if (findByName("answer") != null) {
            type("answer", "Hello from the Python journey " + System.currentTimeMillis());
            click("send");
            waitFor(1500);
        }
        shot("post");
        if (isForm("Post")) {
            back();
        }
        waitForForm("Feed");

        click("compose");
        waitForForm("Compose");
        String words = "A post from the Python journey " + System.currentTimeMillis();
        if (findByName("text") != null) {
            type("text", words);
        } else {
            type("title", words);
        }
        shot("compose");
        click("publish");
        waitForForm("Feed");
        waitFor(1500);

        // The people, the groups, the bell, the profile and the circle.
        click("menu-open");
        click("menu-people");
        waitForForm("People");
        waitFor(1500);
        shot("people");
        backTo("Feed");
        // The network starts without groups. An admin turns them on through
        // the admin API, the open app hears of it and offers them, and the
        // network goes back to what it was afterwards.
        Actor admin = Actor.signIn(ADMIN);
        admin.get("/api/network");
        String original = admin.body;
        check(original.indexOf("\"groups\":false") > 0, "the network to start without groups: " + original);
        admin.post("/api/admin/network", original.replace("\"groups\":false", "\"groups\":true"));
        check(admin.status == 200, "publishing a network with groups: " + admin.status);
        until(() -> isForm("Feed") && findByName("menu-groups") != null, 30000, "the groups in the menu");
        waitFor(1000);
        click("menu-open");
        click("menu-groups");
        waitForForm("Groups");
        waitFor(1500);
        shot("groups");
        backTo("Feed");
        admin.get("/api/network");
        admin.post("/api/admin/network", admin.body.replace("\"groups\":true", "\"groups\":false"));
        check(admin.status == 200, "publishing the network without groups: " + admin.status);
        until(() -> isForm("Feed") && findByName("menu-groups") == null, 30000, "the groups to leave the menu");
        waitFor(1000);
        click("menu-open");
        click("menu-notices");
        waitForForm("Notifications");
        waitFor(1500);
        shot("notifications");
        backTo("Feed");
        click("menu-open");
        click("menu-profile");
        waitForForm("Person");
        until(() -> findByName("personPosts") != null, 20000, "the profile's numbers");
        waitFor(1500);
        shot("profile");
        if (has("circle")) {
            click("circle");
            waitForForm("Circle");
            waitFor(2500);
            shot("circle");
        }
        backTo("Feed");
    }

    private void settings() {
        click("menu-open");
        click("menu-settings");
        waitForForm("Settings");
        until(() -> "Sign out".equals(text("signOut")), 20000, "the settings in English");
        shot("settings");
        // Another language, at once.
        click("language-he");
        until(() -> text("signOut").length() > 0 && !"Sign out".equals(text("signOut")), 20000,
                "the screen to be in Hebrew");
        waitFor(500);
        shot("settings-hebrew");
        click("language-en");
        until(() -> "Sign out".equals(text("signOut")), 20000, "the screen to be in English");
        // Dark, and the screen behind is dark as well.
        click("theme-dark");
        waitFor(1500);
        shot("settings-dark");
        back();
        waitForForm("Feed");
        waitFor(500);
        shot("member-home-dark");
        click("menu-open");
        click("menu-settings");
        waitForForm("Settings");
        click("theme-system");
        waitFor(500);
        flip("privateAccount", true);
        waitFor(800);
        flip("privateAccount", false);
        waitFor(500);
        until(() -> findByName("usageStatistics") != null, 20000, "the usage statistics switch");
        // A no is a no: screens were shown, and nothing was reported.
        check(recorder.size() == 0, "reported without consent: " + recorder.copy());
        reveal("usageStatistics");
        check(!((Switch) findByName("usageStatistics")).isValue(), "the switch shows yes");
        // Further than it needs to be seen, so that it is whole in the
        // capture, as the Java edition's test takes it.
        if (findByName("privacy") != null) {
            reveal("privacy");
        }
        waitFor(500);
        shot("settings-analytics");
        // Ends signed out, on the welcome screen.
        analytics();
    }

    /// AnalyticsTest's assertions: the switch is the consent, and from the
    /// yes on the screens, the two words kept about the user and the
    /// sign-in and out are reported -- never who it is.
    private void analytics() {
        CN.callSeriallyAndWait(() -> ((Switch) findByName("usageStatistics")).setValue(true));
        check(allowed(), "the switch did not grant consent");
        until(() -> recorder.has("screen:Settings"), 5000, "the Settings screen view: " + recorder.copy());
        check(recorder.has("property:role=feed"), "the role: " + recorder.copy());
        check(recorder.has("property:language=en"), "the language: " + recorder.copy());
        back();
        waitForForm("Feed");
        until(() -> recorder.has("screen:Feed<Settings"), 5000, "the Feed screen view: " + recorder.copy());
        signOut();
        until(() -> recorder.has("event:logout[account] {reason=user}"), 5000, "the sign-out: " + recorder.copy());
        check(recorder.has("screen:Welcome<Feed"), "the welcome: " + recorder.copy());
        // Answered on this device: not asked again.
        signIn(MEMBER, "Feed");
        until(() -> recorder.has("event:login[account] {method=password}"), 5000, "the sign-in: " + recorder.copy());
        for (String line : recorder.copy()) {
            check(line.indexOf('@') < 0 && line.indexOf("userId") < 0, "personal data in a report: " + line);
        }
        // Taking the yes back stops it at once.
        click("menu-open");
        click("menu-settings");
        waitForForm("Settings");
        until(() -> recorder.has("screen:Settings<Feed"), 5000, "the Settings screen view again");
        reveal("usageStatistics");
        check(((Switch) findByName("usageStatistics")).isValue(), "the switch shows no");
        CN.callSeriallyAndWait(() -> ((Switch) findByName("usageStatistics")).setValue(false));
        check(!allowed(), "the switch did not withdraw consent");
        final int before = recorder.size();
        click("signOut");
        waitForForm("Welcome");
        waitFor(500);
        check(recorder.size() == before, "reported after consent was withdrawn: " + recorder.copy());
    }

    private static boolean allowed() {
        com.codename1.analytics.AnalyticsConsent c = com.codename1.analytics.Analytics.getConsent();
        return c != null && c.isAnalytics();
    }

    /// ModerationQueueTest's flow: a member reports another's post through
    /// the API, the moderator finds it under Reports, hides it, and puts it
    /// back.
    private void moderator() {
        Actor author = Actor.signIn(MEMBER);
        Actor reporter = Actor.signIn(SECOND_MEMBER);
        Map<String, Object> network = author.get("/api/network");
        String type = postable(network);
        check(type.length() > 0, "a post type a member may write");
        Map<String, Object> made = author.post("/api/posts", "{\"type\":\"" + type
                + "\",\"title\":\"\",\"text\":\"Please look at this one\",\"link\":\"\","
                + "\"tags\":[],\"media\":[],\"group\":\"\",\"visibility\":\"PUBLIC\",\"repostOf\":\"\"}");
        final String id = Actor.text(made, "id");
        check(id.length() > 0, "the post was made: " + author.status + " " + author.body);
        reporter.post("/api/reports", "{\"targetKind\":\"post\",\"targetId\":\"" + id
                + "\",\"reason\":\"" + firstReason(network) + "\"}");
        check(reporter.status == 200, "the report was taken: " + reporter.status);

        signIn(MODERATOR, "Feed");
        click("menu-open");
        click("menu-reports");
        waitForForm("Reports");
        until(() -> findByName("report-" + id) != null, 20000,
                "the reported post in the queue");
        waitFor(1500);
        shot("moderator-reports");
        click("report-" + id);
        waitForForm("Report");
        waitFor(500);
        shot("report");
        click("hide");
        waitForForm("Reason");
        type("reason", "Against the rules of this network");
        click("confirm");
        waitForForm("Reports");
        // It stays in the queue, hidden, with the way to put it back.
        until(() -> findByName("report-" + id) != null, 20000, "the hidden post still in the queue");
        click("report-" + id);
        waitForForm("Report");
        until(() -> findByName("restore") != null, 20000, "the way to restore it");
        click("restore");
        waitForForm("Reason");
        type("reason", "It was fine after all");
        click("confirm");
        waitForForm("Reports");
        backTo("Feed");
        signOut();
    }

    /// The id of the first post type a member may write, or empty.
    private static String postable(Map<String, Object> network) {
        Object types = network.get("postTypes");
        if (!(types instanceof List)) {
            return "";
        }
        for (Object each : (List<?>) types) {
            if (each instanceof Map) {
                Map<?, ?> t = (Map<?, ?>) each;
                if (yes(t.get("text")) && !yes(t.get("requireMedia")) && !yes(t.get("staffOnly"))
                        && t.get("id") instanceof String) {
                    return (String) t.get("id");
                }
            }
        }
        return "";
    }

    /// The JSON parser hands a boolean back as the string `true` unless asked otherwise.
    private static boolean yes(Object value) {
        return Boolean.TRUE.equals(value) || "true".equals(value);
    }

    private static String firstReason(Map<String, Object> network) {
        Object reasons = network.get("reportReasons");
        if (reasons instanceof List && !((List<?>) reasons).isEmpty() && ((List<?>) reasons).get(0) instanceof String) {
            return (String) ((List<?>) reasons).get(0);
        }
        return "other";
    }

    private void admin() {
        python("plaza.appconfig", "setMode", "admin");
        signIn(ADMIN, "Admin");
        until(() -> text("statUsers").length() > 0 && !"0".equals(text("statUsers")), 20000,
                "the number of users");
        waitFor(1500);
        shot("admin-dashboard");
        reveal("chartPosts");
        waitFor(800);
        shot("admin-trends");

        click("users");
        waitForForm("Users");
        waitFor(1500);
        shot("admin-users");
        type("search", "MEMBER2");
        until(() -> findByName("user-" + SECOND_MEMBER) != null && findByName("user-" + MEMBER) == null,
                20000, "the search to narrow the list");
        click("user-" + SECOND_MEMBER);
        waitForForm("User");
        untilText("standing", "In good standing");
        final Actor other = Actor.signIn(SECOND_MEMBER);
        other.get("/api/me");
        check(other.status == 200, "the account works before anything is done to it: " + other.status);
        flip("moderator", true);
        waitFor(1000);
        flip("moderator", false);
        click("flag");
        waitForForm("Reason");
        click("confirm");
        until(() -> text("error").length() > 0, 20000, "a flag with no reason to be refused");
        shot("admin-reason");
        type("reason", "Three people reported the same thing");
        click("confirm");
        untilText("standing", "Flagged");
        other.get("/api/me");
        check(other.status == 200, "a flagged account still works: " + other.status);
        click("block");
        waitForForm("Reason");
        type("reason", "Blocked while the reports are looked into");
        click("confirm");
        untilText("standing", "Blocked");
        // A block is for the account: its token is refused, and so is a new sign-in.
        other.get("/api/me");
        check(other.status == 401, "a blocked account's token: " + other.status);
        check(!Actor.canSignIn(SECOND_MEMBER), "a blocked account can sign in");
        waitFor(800);
        shot("admin-user");
        back();
        waitForForm("Users");
        click("filter-blocked");
        until(() -> findByName("user-" + SECOND_MEMBER) != null, 20000, "the account among the blocked");
        click("user-" + SECOND_MEMBER);
        waitForForm("User");
        click("unblock");
        untilText("standing", "Flagged");
        click("unflag");
        untilText("standing", "In good standing");
        until(() -> {
            other.get("/api/me");
            return other.status == 200;
        }, 20000, "the account to work again");
        check(Actor.canSignIn(SECOND_MEMBER), "an unblocked account cannot sign in");
        back();
        waitForForm("Users");
        backTo("Admin");

        click("network");
        waitForForm("Network");
        until(() -> findByName("preset-forum") != null, 20000, "the presets");
        click("preset-forum");
        waitForForm("Confirm");
        click("confirm");
        waitForForm("Network");
        reveal("publish");
        waitFor(800);
        shot("admin-network");
        click("publish");
        until(() -> text("published").startsWith("Published version"), 20000,
                "the published version to be shown");
        backTo("Admin");
        signOut();
    }

    // ---- the desktop pass ------------------------------------------------

    private static final int WIDE = 1280;
    private static final int HEIGHT = 754;
    private int frameWidth;
    private int frameHeight = 46;

    /// AdminDesktopTest's pass: the admin console in a desktop window, wide
    /// enough for the places down the side, then narrow, then wide again.
    private void desktopAdmin() {
        window(WIDE, HEIGHT);
        until(() -> pyTrue("plaza.ui.layouts", "wide"), 20000,
                "the window to be laid out wide (it is " + CN.getDisplayWidth() + ")");
        check(CN.isDesktop(), "this pass runs the simulator as a desktop");
        check(pyTrue("plaza.ui.layouts", "desktopLook"), "the platform's desktop theme is installed");
        python("plaza.appconfig", "setMode", "admin");
        signIn(ADMIN, "Admin");
        until(() -> has("nav-users"), 20000, "the places down the side");
        check(!has("menu-open"), "a wide console has a drawer");
        until(() -> findByName("chartPosts") != null, 20000, "the dashboard to be filled in");
        until(() -> sameRow("statUsers", "flagged"), 10000, "the six numbers to be in one row");
        until(() -> sameRow("chartPosts", "chartReactions"), 10000, "the charts to be side by side");
        waitFor(1000);
        shot("admin-desktop-dashboard");

        click("nav-users");
        until(() -> findByName("Users") != null && has("user-" + MEMBER), 20000, "the accounts");
        check(findByName("nothing") != null, "nothing is picked yet");
        click("user-" + MEMBER);
        until(() -> findByName("User") != null, 20000, "the account");
        untilText("standing", "In good standing");
        check(has("user-" + SECOND_MEMBER), "the list is still there beside the account");
        waitFor(800);
        shot("admin-desktop-user");

        click("block");
        until(() -> findByName("Reason") != null, 20000, "the question why");
        click("pane-back");
        until(() -> findByName("User") != null, 20000, "back to lead to the account");
        untilText("standing", "In good standing");

        click("nav-home");
        until(() -> findByName("chartPosts") != null, 20000, "the dashboard again");
        window(520, HEIGHT);
        until(() -> has("menu-open") && !has("nav-users"), 20000, "a narrow window to be laid out as a phone");
        window(WIDE, HEIGHT);
        until(() -> has("nav-users") && !has("menu-open"), 20000, "a wide window to be laid out side by side again");
        until(() -> findByName("chartPosts") != null, 20000, "the dashboard, wide again");

        click("menu-settings");
        waitForForm("Settings");
        waitFor(800);
        shot("settings-desktop");
        back();
        waitForForm("Admin");
        click("switch-feed");
        waitForForm("Feed");
        waitFor(1500);
        shot("feed-desktop");
        signOut();
    }

    private void window(final int width, final int height) {
        for (int attempt = 0; attempt < 8; attempt++) {
            final int askWidth = width + frameWidth;
            final int askHeight = height + frameHeight;
            CN.callSeriallyAndWait(() -> CN.setWindowSize(askWidth, askHeight));
            int[] size = resized();
            if (size[0] == width && size[1] == height) {
                return;
            }
            frameWidth = askWidth - size[0];
            frameHeight = askHeight - size[1];
        }
        throw new RuntimeException("The window could not be made " + width + " by " + height + "; the app has "
                + CN.getDisplayWidth() + " by " + CN.getDisplayHeight());
    }

    private int[] resized() {
        int[] size = {CN.getDisplayWidth(), CN.getDisplayHeight()};
        int still = 0;
        for (int waited = 0; waited < 60 && still < 4; waited++) {
            waitFor(100);
            int[] now = {CN.getDisplayWidth(), CN.getDisplayHeight()};
            still = now[0] == size[0] && now[1] == size[1] ? still + 1 : 0;
            size = now;
        }
        return size;
    }

    private boolean sameRow(String first, String second) {
        Component a = findByName(first);
        Component b = findByName(second);
        return a != null && b != null && Math.abs(a.getAbsoluteY() - b.getAbsoluteY()) < CN.convertToPixels(3f)
                && a.getAbsoluteX() < b.getAbsoluteX();
    }

    // ---- steering --------------------------------------------------------

    private static void check(boolean ok, String what) {
        if (!ok) {
            throw new RuntimeException("Failed: " + what);
        }
    }

    /// Whether a function of a Python module answers true.
    private boolean pyTrue(final String module, final String function) {
        final boolean[] r = new boolean[1];
        CN.callSeriallyAndWait(() -> {
            Gil.enter();
            try {
                r[0] = Py.isTrue(Py.call(PyModule.load(module).getGlobal(function)));
            } finally {
                Gil.exit();
            }
        });
        return r[0];
    }

    /// Calls a function of a Python module with its arguments, on the EDT
    /// holding the Python runtime's lock, as the application's own callbacks
    /// run.
    private void python(final String module, final String function, final Object... args) {
        CN.callSeriallyAndWait(() -> {
            Gil.enter();
            try {
                Py.obj(PyModule.load(module).getGlobal(function)).call(args, Py.NO_KW);
            } finally {
                Gil.exit();
            }
        });
    }

    private void signIn(String email, String name) {
        waitForForm("Welcome");
        click("signIn");
        waitForForm("SignIn");
        type("email", email);
        type("password", PASSWORD);
        click("submit");
        home(name);
    }

    // The first sign-in on a device asks whether usage may be reported; the
    // answer is no, as the Java edition's tests give it.
    private void home(String name) {
        until(() -> isForm(name) || findByName("consentNo") != null, 30000, "the " + name + " screen");
        if (findByName("consentNo") != null) {
            waitFor(500);
            shot("analytics-consent");
            check(com.codename1.analytics.Analytics.getConsent() == null,
                    "the question is answered before anyone answered it");
            click("consentNo");
            waitForForm(name);
            com.codename1.analytics.AnalyticsConsent c = com.codename1.analytics.Analytics.getConsent();
            check(c != null && !c.isAnalytics(), "the answer was no");
        }
        waitForForm(name);
    }

    private void signOut() {
        // Behind its button on a phone; docked beside the screen on a wide window.
        if (findByName("menu-open") != null) {
            click("menu-open");
        }
        click("menu-signOut");
        waitForForm("Welcome");
    }

    private void backTo(String name) {
        for (int i = 0; i < 8 && !isForm(name); i++) {
            back();
            waitFor(300);
        }
        waitForForm(name);
    }

    private void back() {
        CN.callSeriallyAndWait(() -> Display.getInstance().getCurrent().getBackCommand().actionPerformed(null));
        waitFor(300);
    }

    private boolean has(String name) {
        return findByName(name) instanceof Button;
    }

    private void flip(final String name, final boolean value) {
        until(() -> findByName(name) instanceof Switch, 20000, "a switch called " + name);
        CN.callSeriallyAndWait(() -> ((Switch) findByName(name)).setValue(value));
    }

    private void reveal(final String name) {
        until(() -> findByName(name) != null, 20000, name + " to be there");
        CN.callSeriallyAndWait(() -> {
            Component found = findByName(name);
            Container holder = found.getParent();
            while (holder != null && !holder.isScrollableY()) {
                holder = holder.getParent();
            }
            if (holder != null) {
                holder.scrollComponentToVisible(found);
            }
        });
    }

    private void untilText(final String name, final String expected) {
        until(() -> expected.equals(text(name)), 30000,
                name + " to read \"" + expected + "\" (it reads \"" + text(name) + "\")");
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
        final String dir = System.getProperty("plaza.shots.dir");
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

    /// The other person in a test, as the Java edition's Actor: they act
    /// through the API with their own token, signed in by the app's own
    /// `plaza.net.session.authenticate`. Their requests opt out of the
    /// app's authorizer, which would put the on-screen user's token on them.
    static final class Actor {
        private static final Map<String, String> SIGNED_IN = new HashMap<String, String>();
        private final String token;
        int status;
        String body = "";

        private Actor(String token) {
            this.token = token;
        }

        /// One sign-in per account for the whole run: the server limits how
        /// often an address may sign in.
        static Actor signIn(String email) {
            String known = SIGNED_IN.get(email);
            if (known == null) {
                known = authenticate(email);
                SIGNED_IN.put(email, known);
            }
            return new Actor(known);
        }

        /// Someone with no token at all.
        static Actor anonymous() {
            return new Actor(null);
        }

        /// Whether `email` can sign in at this moment, kept by nobody.
        static boolean canSignIn(String email) {
            try {
                authenticate(email);
                return true;
            } catch (RuntimeException refused) {
                return false;
            }
        }

        private static String authenticate(final String email) {
            final String[] token = new String[1];
            final String[] problem = new String[1];
            final PyBuiltin got = PyBuiltin.positional("got", a -> {
                token[0] = String.valueOf(Py.call(Py.getattr(a[0], "getAccessToken")));
                return Py.NONE;
            });
            final PyBuiltin failed = PyBuiltin.positional("failed", a -> {
                problem[0] = a[0] + " " + a[1];
                return Py.NONE;
            });
            CN.callSerially(() -> {
                Gil.enter();
                try {
                    Py.obj(PyModule.load("plaza.net.session").getGlobal("authenticate")).call(
                            new Object[] {email, PASSWORD, got, failed}, Py.NO_KW);
                } finally {
                    Gil.exit();
                }
            });
            long deadline = System.currentTimeMillis() + 30000;
            while (token[0] == null && problem[0] == null && System.currentTimeMillis() < deadline) {
                try {
                    Thread.sleep(50);
                } catch (InterruptedException stop) {
                    break;
                }
            }
            if (token[0] == null) {
                throw new RuntimeException("Could not sign " + email + " in: " + problem[0]);
            }
            return token[0];
        }

        Map<String, Object> get(String path) {
            return send("GET", path, null);
        }

        Map<String, Object> post(String path, String json) {
            return send("POST", path, json == null ? "{}" : json);
        }

        private Map<String, Object> send(String method, String path, String json) {
            ConnectionRequest request = new ConnectionRequest();
            request.setUrl(System.getProperty("plaza.server.url") + path);
            request.setHttpMethod(method);
            request.setPost(json != null);
            if (json != null) {
                request.setContentType("application/json");
                request.setRequestBody(json);
            }
            if (token != null) {
                request.addRequestHeader("Authorization", "Bearer " + token);
            }
            request.setAuthorizer(RequestAuthorizer.NONE);
            request.setReadResponseForErrors(true);
            request.setFailSilently(true);
            request.setDuplicateSupported(true);
            NetworkManager.getInstance().addToQueueAndWait(request);
            status = request.getResponseCode();
            byte[] data = request.getResponseData();
            body = "";
            if (data == null || data.length == 0) {
                return new HashMap<String, Object>();
            }
            try {
                body = new String(data, "UTF-8");
                if (data[0] != '{') {
                    return new HashMap<String, Object>();
                }
                return new JSONParser().parseJSON(new CharArrayReader(body.toCharArray()));
            } catch (IOException malformed) {
                return new HashMap<String, Object>();
            }
        }

        static String text(Map<String, Object> json, String key) {
            Object value = json.get(key);
            return value instanceof String ? (String) value : "";
        }
    }

    /// Writes down what the app reports, a line each, as AnalyticsTest's.
    static final class Recorder extends AbstractAnalyticsProvider {
        private final List<String> seen = new ArrayList<String>();

        @Override
        public String getName() {
            return "recorder";
        }

        @Override
        public void trackScreen(String name, String referrer) {
            add("screen:" + name + (referrer == null ? "" : "<" + referrer));
        }

        @Override
        public void trackEvent(AnalyticsEvent event) {
            add("event:" + event.getName() + "[" + event.getCategory() + "] " + event.getParameters());
        }

        @Override
        public void setUserId(String id) {
            add("userId:" + id);
        }

        @Override
        public void setUserProperty(String key, String value) {
            add("property:" + key + "=" + value);
        }

        @Override
        public void reportCrash(AnalyticsCrashReport report) {
            add("crash:" + report.getMessage());
        }

        private synchronized void add(String line) {
            seen.add(line);
        }

        synchronized boolean has(String line) {
            return seen.contains(line);
        }

        synchronized int size() {
            return seen.size();
        }

        synchronized List<String> copy() {
            return new ArrayList<String>(seen);
        }
    }
}
