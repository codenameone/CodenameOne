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
package com.codenameone.examples.dash;

import com.codename1.io.FileSystemStorage;
import com.codename1.maps.LatLng;
import com.codename1.maps.routing.Route;
import com.codename1.maps.routing.RouteCallback;
import com.codename1.maps.routing.RouteLeg;
import com.codename1.maps.routing.RouteRequest;
import com.codename1.maps.routing.RouteService;
import com.codename1.maps.routing.RouteStep;
import com.codename1.maps.routing.Routing;
import com.codename1.python.runtime.Gil;
import com.codename1.python.runtime.JavaBridge;
import com.codename1.python.runtime.Py;
import com.codename1.python.runtime.PyBuiltin;
import com.codename1.python.runtime.PyModule;
import com.codename1.python.runtime.PyPeer;
import com.codename1.testing.AbstractTest;
import com.codename1.ui.Button;
import com.codename1.ui.CN;
import com.codename1.ui.Component;
import com.codename1.ui.Container;
import com.codename1.ui.Display;
import com.codename1.ui.Form;
import com.codename1.ui.Image;
import com.codename1.ui.Tabs;
import com.codename1.ui.TextArea;
import com.codename1.ui.util.ImageIO;
import com.codenameone.examples.dash.api.GameProtocol;
import com.codenameone.examples.dash.rules.Bot;
import com.codenameone.examples.dash.rules.CityRoute;
import com.codenameone.examples.dash.rules.Content;
import com.codenameone.examples.dash.rules.Run;
import com.codenameone.examples.dash.rules.forge.Samples;
import java.io.OutputStream;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/// The Python edition's journey: every screen a player and an admin reach,
/// against the real server, each shot written as `python-<name>.png` to
/// `dash.shots.dir`. The application is the transpiled Python, started the
/// way its entry class starts it; this test presses what a person would, and
/// steers runs with the same bot the Java edition's tests use.
///
/// Where the Java tests reach into the app -- the bot's thumbs on the run,
/// canned routing and landmarks for the city -- this one goes through the
/// same hooks the Python modules expose (`RunView.setBeforeTick`,
/// `landmarks.setSource`), called through the Python runtime under its lock.
///
/// `run-python-e2e.sh` runs it twice on Linux, the second time with the
/// simulator as a desktop window (`dash.e2e.desktop`), where the admin
/// console is a side bar and a page.
public class PythonJourneyTest extends AbstractTest {
    private static final String PASSWORD = "dash-demo";

    @Override
    public boolean shouldExecuteOnEDT() {
        return false;
    }

    @Override
    public int getTimeoutMillis() {
        return 900000;
    }

    @Override
    public boolean runTest() throws Exception {
        CN.callSeriallyAndWait(() -> com.codename1.generated.python.PythonModules.runMain());
        until(() -> isForm("signin") || isForm("home"), 30000, "the first screen");
        if (isForm("home")) {
            signOut();
        }
        if ("true".equals(System.getProperty("dash.e2e.desktop"))) {
            desktop();
            return true;
        }
        waitFor(800);
        shot("signin");
        click("registerButton");
        waitForForm("register");
        shot("register");
        back();
        waitForForm("signin");

        player();
        city();
        forge();
        admin();
        racer();
        return true;
    }

    private void player() {
        signIn("player@dash.example");
        // The chests come with the player's progress and the banner with the
        // spotlight, both fetched after home shows.
        until(() -> findByName("chests") != null, 30000, "the chests");
        until(() -> findByName("spotlight") != null, 30000, "the spotlight");
        waitFor(1500);
        shot("home");
        click("runButton");
        waitForForm("levels");
        shot("levels");
        click("play-" + Content.CAUSEWAY);
        waitForForm("run");
                until(() -> findByName("track") instanceof PyPeer, 20000, "the track");
        driveUntil(() -> tick() > 240, 30000, "the side view");
        shot("run-side");
        driveUntil(() -> tick() > 1100, 60000, "the chase view");
        shot("run-chase");
        finish(60 * 600);
        awaitResult("the run's result");
        shot("run-result");
        // Home on the result card closes the run, back where it started.
        click("done");
        waitForForm("levels");
        click("scores-" + Content.CAUSEWAY);
        waitForForm("scores");
        waitFor(1500);
        shot("scores");
        back();
        waitForForm("levels");
        back();
        waitForForm("home");

        page("shopButton", "shop");
        page("friendsButton", "friends");
        page("runnerButton", "runner");
        page("leadersButton", "leaders");
        page("achievementsButton", "achievements");
        page("replaysButton", "history");
        page("crewsButton", "crews");

        click("partyButton");
        waitForForm("party");
        waitFor(1500);
        shot("party");
        back();
        waitForForm("home");

        click("settingsButton");
        waitForForm("settings");
        shot("settings");
        back();
        waitForForm("home");
    }

    /// The city run, with the Java edition's canned route and landmarks: the
    /// router is the framework's (`Routing`), the landmarks the Python
    /// module's own source.
    private void city() {
        final RouteService real = Routing.getService();
        Routing.setService(new Canned());
        python(() -> Py.call(module("dash.run.landmarks", "setSource"),
                PyBuiltin.fixed2("cannedPlaces", PythonJourneyTest::cannedPlaces)));
        try {
            click("runButton");
            waitForForm("levels");
            click("cityButton");
            waitForForm("city");
            until(() -> {
                Component m = findByName("cityMap");
                return m != null && m.getWidth() > 0;
            }, 20000, "the map");
            waitFor(4000);
            Component map = findByName("cityMap");
            int x = map.getAbsoluteX();
            int y = map.getAbsoluteY();
            touch(x + map.getWidth() / 4, y + map.getHeight() * 2 / 3);
            waitFor(500);
            touch(x + map.getWidth() * 3 / 4, y + map.getHeight() / 4);
            until(() -> {
                Component run = findByName("runCity");
                return run instanceof Button && run.isEnabled();
            }, 20000,
                    "the route");
            waitFor(2500);
            shot("city-route");
            click("runCity");
            waitForForm("run");
                        until(() -> findByName("track") instanceof PyPeer, 20000, "the track");
            driveUntil(() -> tick() > 300, 30000, "the city run");
            shot("city-run");
            finish(60 * 900);
            awaitResult("the city run's result");
            shot("city-result");
            click("done");
            waitForForm("city");
            home();
        } finally {
            Routing.setService(real);
            python(() -> Py.call(module("dash.run.landmarks", "setSource"),
                    module("dash.run.landmarks", "_overpass")));
        }
    }

    private void forge() {
        click("forgeButton");
        waitForForm("forge");
        until(() -> findByName("pack-" + Samples.OFFICIAL_ID) != null, 20000, "the official pack");
        waitFor(1500);
        shot("forge-home");
        click("pack-" + Samples.OFFICIAL_ID);
        waitForForm("pack");
        until(() -> findByName("level-" + Content.CAUSEWAY) != null, 20000, "the official levels");
        waitFor(1000);
        shot("forge-pack");

        python(() -> Py.call(module("dash.forge.packeditor", "create"), "Frost Pass"));
        waitForForm("packEditor");
        shot("forge-editor");
        click("addLevel");
        waitForForm("levelEditor");
        click("tool-" + Content.HURDLE);
        final Component t = findByName("timeline");
        CN.callSeriallyAndWait(() -> t.getComponentForm().scrollComponentToVisible(t));
        waitFor(300);
        int rows = 2 + 3;
        touch(t.getAbsoluteX() + t.getWidth() / 8 - t.getScrollX(),
                t.getAbsoluteY() + t.getHeight() * 2 / rows + t.getHeight() / (2 * rows));
        waitFor(300);
        shot("forge-level-editor");
        click("playtest");
        waitForForm("run");
                until(() -> findByName("track") instanceof PyPeer, 20000, "the playtest");
        driveUntil(() -> tick() > 240, 30000, "the playtest");
        shot("forge-playtest");
        finish(60 * 600);
        awaitResult("the playtest result");
        click("done");
        waitForForm("levelEditor");
        home();
        signOut();
    }

    private void admin() {
        signIn("admin@dash.example");
        click("adminButton");
        waitForForm("admin");
        until(() -> findByName("stat-Open flags") != null, 30000, "the overview");
        waitFor(1500);
        shot("admin-overview");
        tab(8);
        until(() -> findByName("promoteTitle") != null, 20000, "the Promote tab");
        waitFor(800);
        shot("admin-promote");
        tab(1);
        until(() -> firstNamed("flag-") != null, 20000, "a flag in the queue");
        waitFor(800);
        shot("admin-flags");
        click(firstNamed("flag-").getName());
        waitForForm("adminPlayer");
        until(() -> findByName("act-SUSPEND") != null, 20000, "the actions");
        waitFor(800);
        shot("admin-player");
        home();
        signOut();
    }

    private void racer() {
        signIn("rival@dash.example");
        click("quickRaceButton");
        waitForForm("run");
                until(() -> findByName("track") instanceof PyPeer, 30000, "the race");
        driveUntil(() -> tick() > 240, 60000, "the race");
        click("emote-gg");
        driveUntil(() -> tick() > 330, 30000, "the emote");
        shot("race");
        // A race runs on the server's clock and lasts minutes: leave it, as
        // the Java edition's OnlineTest does.
        python(() -> {
            Object view = ((PyPeer) findByName("track")).cn1Python();
            Object d = driver();
            Py.call(Py.getattr(d, "leave"));
            Py.call(Py.getattr(view, "stop"));
            Py.call(Py.getattr(d, "dispose"));
            Py.call(module("dash.ui.nav", "home"));
        });
        waitForForm("home");
        signOut();
    }

    /// The desktop pass: the admin console as a side bar and a page.
    private void desktop() throws Exception {
        javax.swing.SwingUtilities.invokeAndWait(() -> {
            for (java.awt.Frame f : java.awt.Frame.getFrames()) {
                if (f.isShowing()) {
                    f.setExtendedState(java.awt.Frame.NORMAL);
                    f.setSize(1440, 900);
                    f.validate();
                }
            }
        });
        waitFor(1200);
        signIn("admin@dash.example");
        click("adminButton");
        waitForForm("admin");
        until(() -> findByName("stat-Open flags") != null, 30000, "the overview");
        until(() -> findByName("chartPlayers") != null, 30000, "the charts");
        waitFor(1500);
        shot("desktop-admin-overview");
        tab(6);
        click("queryRun");
        until(() -> findByName("queryCount") != null, 30000, "the query's count");
        waitFor(800);
        shot("desktop-admin-query");
        tab(7);
        until(() -> findByName("pipeline-Win back") != null, 20000, "the pipelines");
        waitFor(800);
        shot("desktop-admin-pipelines");
        tab(8);
        until(() -> findByName("promoteTitle") != null, 20000, "the Promote tab");
        waitFor(800);
        shot("desktop-admin-promote");
        home();
        signOut();
    }

    // ---- steering --------------------------------------------------------

    /// Runs `work` on the EDT holding the Python runtime's lock, as the
    /// application's own callbacks run.
    private void python(final Runnable work) {
        CN.callSeriallyAndWait(() -> {
            Gil.enter();
            try {
                work.run();
            } finally {
                Gil.exit();
            }
        });
    }

    private static Object module(String name, String global) {
        return PyModule.load(name).getGlobal(global);
    }

    private static Run runOf(Object driver) {
        return (Run) JavaBridge.toJava(Py.getattr(driver, "run"));
    }

    private static int me(Object driver) {
        return ((Number) JavaBridge.toJava(Py.getattr(driver, "me"))).intValue();
    }

    /// The driver of the Python `RunView` behind the track on screen.
    private Object driver() {
        Component c = findByName("track");
        return c instanceof PyPeer ? Py.call(Py.getattr(((PyPeer) c).cn1Python(), "driver")) : null;
    }

    private int tick() {
        final int[] t = {-1};
        python(() -> {
            Object d = driver();
            if (d != null) {
                t[0] = runOf(d).tick();
            }
        });
        return t[0];
    }

    private boolean over() {
        final boolean[] o = new boolean[1];
        python(() -> {
            Object d = driver();
            o[0] = d != null && runOf(d).over();
        });
        return o[0];
    }

    /// Steers with the bot before every tick, through the same `input` a
    /// swipe reaches, until `done` holds or the run ends; fails when
    /// neither happens in `millis`. The hook is `RunView.setBeforeTick`, as
    /// in the Java edition's tests.
    private void driveUntil(Check done, int millis, String what) {
        final Object[] view = new Object[1];
        python(() -> {
            Component c = findByName("track");
            if (!(c instanceof PyPeer)) {
                throw new RuntimeException("no run on screen for " + what);
            }
            view[0] = ((PyPeer) c).cn1Python();
            final Object d = Py.call(Py.getattr(view[0], "driver"));
            boolean race = "RaceDriver".equals(Py.typeOf(d).name);
            final Bot bot = new Bot(7, 90, race ? GameProtocol.INPUT_DELAY + 4 : 0);
            final Object input = Py.getattr(d, "input");
            Py.call(Py.getattr(view[0], "setBeforeTick"), PyBuiltin.positional("bot", args -> {
                Run run = runOf(d);
                if (!run.over()) {
                    Py.call(input, JavaBridge.toPy(Long.valueOf(bot.decide(run, me(d)))));
                }
                return Py.NONE;
            }));
        });
        try {
            long end = System.currentTimeMillis() + millis;
            while (!done.ok() && !over()) {
                if (System.currentTimeMillis() > end) {
                    shot("timed-out");
                    throw new RuntimeException("Timed out steering to " + what + " (tick " + tick() + ")");
                }
                waitFor(16);
            }
        } finally {
            python(() -> Py.call(Py.getattr(view[0], "setBeforeTick"), Py.NONE));
        }
    }

    /// Plays the rest of a solo run at once, as the Java tests' `finish`.
    private void finish(final int maxTicks) {
        python(() -> {
            Object d = driver();
            if (d == null) {
                throw new RuntimeException("no run on screen to finish");
            }
            Bot bot = new Bot(7, 90);
            Run run = runOf(d);
            Object canStep = Py.getattr(d, "canStep");
            Object step = Py.getattr(d, "step");
            Object input = Py.getattr(d, "input");
            int limit = run.tick() + maxTicks;
            while (!run.over() && Py.isTrue(Py.call(canStep)) && run.tick() < limit) {
                Py.call(input, JavaBridge.toPy(Long.valueOf(bot.decide(run, me(d)))));
                Py.call(step);
            }
        });
    }

    /// Waits for the result card, collecting any reward cards on the way.
    private void awaitResult(String what) {
        until(() -> findByName("result") != null || findByName("collectReward") != null, 30000, what);
        while (findByName("result") == null) {
            if (findByName("collectReward") != null) {
                click("collectReward");
                waitFor(600);
            }
            until(() -> findByName("result") != null || findByName("collectReward") != null, 30000, what);
        }
        waitFor(800);
    }

    // ---- the canned city ---------------------------------------------------

    static final class Canned implements RouteService {
        @Override
        public String getId() {
            return "canned";
        }

        @Override
        public boolean isAvailable() {
            return true;
        }

        @Override
        public void findRoutes(RouteRequest request, final RouteCallback callback) {
            LatLng a = request.getOrigin();
            LatLng d = request.getDestination();
            double share = 520.0 / (520 + 460);
            double midLon = a.getLongitude() + (d.getLongitude() - a.getLongitude()) * share;
            LatLng b = new LatLng(a.getLatitude(), midLon);
            LatLng c = new LatLng(d.getLatitude(), midLon);
            List<RouteStep> steps = new ArrayList<RouteStep>();
            steps.add(new RouteStep("Head east", "Cannon Street", 520, 400, a, Arrays.asList(a, b)));
            steps.add(new RouteStep("Turn left", "Moorgate", 380, 300, b, Arrays.asList(b, c)));
            steps.add(new RouteStep("Turn right", "London Wall", 460, 350, c, Arrays.asList(c, d)));
            steps.add(new RouteStep("Arrive", "London Wall", 0, 0, d, Arrays.asList(d)));
            final Route r = new Route(Arrays.asList(a, b, c, d),
                    Arrays.asList(new RouteLeg("", 1360, 1050, steps)), 1360, 1050, "");
            CN.callSerially(() -> callback.routesFound(Arrays.asList(r)));
        }
    }

    private static final Object[][] PLACES = {
        {0.12, CityRoute.WORSHIP, "St Mary-le-Bow"},
        {0.3, CityRoute.MUSEUM, "Bank of England Museum"},
        {0.48, CityRoute.MONUMENT, "Guildhall"},
        {0.62, CityRoute.STATION, "Moorgate Station"},
        {0.8, CityRoute.PARK, "Finsbury Circus Gardens"},
    };

    /// `landmarks.setSource`'s shape: `(path, done)`, `done(places)` later.
    private static Object cannedPlaces(Object pyPath, final Object done) {
        List<?> path = (List<?>) JavaBridge.toJavaList(pyPath);
        final Object placeClass = module("dash.run.landmarks", "Place");
        final List<Object> out = new ArrayList<Object>();
        for (Object[] p : PLACES) {
            double t = (Double) p[0] * (path.size() - 1);
            int i = Math.min(path.size() - 2, (int) t);
            double f = t - i;
            LatLng a = (LatLng) path.get(i);
            LatLng b = (LatLng) path.get(i + 1);
            LatLng at = new LatLng(a.getLatitude() + (b.getLatitude() - a.getLatitude()) * f,
                    a.getLongitude() + (b.getLongitude() - a.getLongitude()) * f);
            out.add(Py.call(placeClass, JavaBridge.toPy(at), JavaBridge.toPy(Long.valueOf((Integer) p[1])), p[2]));
        }
        CN.callSerially(() -> {
            Gil.enter();
            try {
                Py.call(done, Py.list(out.toArray()));
            } finally {
                Gil.exit();
            }
        });
        return Py.NONE;
    }

    // ---- pressing ----------------------------------------------------------

    private void home() {
        python(() -> Py.call(module("dash.ui.nav", "home")));
        waitForForm("home");
    }

    private void tab(final int index) {
        until(() -> findByName("adminTabs") instanceof Tabs, 20000, "the console's tabs");
        CN.callSeriallyAndWait(() -> ((Tabs) findByName("adminTabs")).setSelectedIndex(index));
        waitFor(500);
    }

    private void page(String button, String form) {
        click(button);
        waitForForm(form);
        waitFor(1500);
        shot(form);
        back();
        waitForForm("home");
    }

    private void signIn(String email) {
        waitForForm("signin");
        type("email", email);
        type("password", PASSWORD);
        click("signInButton");
        waitForForm("home");
    }

    private void signOut() {
        click("settingsButton");
        waitForForm("settings");
        click("signOut");
        waitForForm("signin");
    }

    private void type(final String name, final String text) {
        until(() -> findByName(name) instanceof TextArea, 20000, "a field called " + name);
        CN.callSeriallyAndWait(() -> ((TextArea) findByName(name)).setText(text));
    }

    private void back() {
        CN.callSeriallyAndWait(() -> Display.getInstance().getCurrent().getBackCommand().actionPerformed(null));
        waitFor(300);
    }

    private void touch(final int x, final int y) {
        CN.callSeriallyAndWait(() -> {
            Form f = Display.getInstance().getCurrent();
            f.pointerPressed(x, y);
            f.pointerReleased(x, y);
        });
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
                // A list row is a MultiButton, a container holding its
                // button: tap the form where the row is, as a finger would.
                Form f = c.getComponentForm();
                int x = c.getAbsoluteX() + c.getWidth() / 2;
                int y = c.getAbsoluteY() + c.getHeight() / 2;
                f.pointerPressed(x, y);
                f.pointerReleased(x, y);
            }
        });
        waitFor(300);
    }

    private Component firstNamed(String prefix) {
        Form f = Display.getInstance().getCurrent();
        return f == null ? null : firstNamed(f, prefix);
    }

    private static Component firstNamed(Component c, String prefix) {
        if (c.getName() != null && c.getName().startsWith(prefix)) {
            return c;
        }
        if (c instanceof Container) {
            Container box = (Container) c;
            for (int i = 0; i < box.getComponentCount(); i++) {
                Component found = firstNamed(box.getComponentAt(i), prefix);
                if (found != null) {
                    return found;
                }
            }
        }
        return null;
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
        final String dir = System.getProperty("dash.shots.dir");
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
}
