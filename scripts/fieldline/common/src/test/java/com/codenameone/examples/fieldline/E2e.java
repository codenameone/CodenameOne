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
package com.codenameone.examples.fieldline;

import com.codename1.components.SpanLabel;
import com.codename1.components.Switch;
import com.codename1.io.FileSystemStorage;
import com.codename1.io.oidc.OidcTokens;
import com.codename1.io.oidc.TokenStore;
import com.codename1.maps.LatLng;
import com.codename1.maps.MapView;
import com.codename1.maps.vector.BundledTileSource;
import com.codename1.maps.vector.TileCallback;
import com.codename1.maps.vector.TileSource;
import com.codename1.orm.sync.EntitySync;
import com.codename1.testing.AbstractTest;
import com.codename1.ui.Button;
import com.codename1.ui.CN;
import com.codename1.ui.Component;
import com.codename1.ui.Container;
import com.codename1.ui.Display;
import com.codename1.ui.Form;
import com.codename1.ui.Graphics;
import com.codename1.ui.Image;
import com.codename1.ui.Label;
import com.codename1.ui.TextArea;
import com.codename1.ui.spinner.Picker;
import com.codename1.ui.util.ImageIO;
import com.codename1.util.AsyncResource;
import com.codenameone.examples.fieldline.field.FieldWork;
import com.codenameone.examples.fieldline.live.LiveChannel;
import com.codenameone.examples.fieldline.map.Locator;
import com.codenameone.examples.fieldline.map.Maps;
import com.codenameone.examples.fieldline.net.Session;
import com.codenameone.examples.fieldline.ui.Lang;
import com.codenameone.examples.fieldline.ui.Look;
import com.codenameone.examples.fieldline.ui.Nav;
import com.codenameone.examples.fieldline.ui.Photos;

import java.io.InputStream;
import java.io.OutputStream;
import java.util.ArrayList;
import java.util.Calendar;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/// What the end-to-end tests share. Each of them drives the real app, through
/// its real screens, against a real server -- the one `run-e2e.sh` starts on the
/// `test` profile, which has the four demo accounts, a geocoder that knows ten
/// places and a text-message sender that hands the code back.
///
/// Three things are pinned so that a run is the same wherever it happens: the
/// map draws from tiles bundled with the tests, a route is the straight line,
/// and the device stands at a fixed point. None of it touches the server.
public abstract class E2e extends AbstractTest {
    public static final String PASSWORD = "fieldline-demo";
    public static final String TECH = "tech@fieldline.example";
    public static final String TECH2 = "tech2@fieldline.example";
    public static final String DISPATCH = "dispatch@fieldline.example";
    public static final String ADMIN = "admin@fieldline.example";
    /// Where the device stands: the middle of the bundled tiles.
    public static final LatLng HERE = new LatLng(45.5152, -122.6784);

    /// Whose work this test may have left on this machine.
    private final Set<String> users = new HashSet<String>();

    protected interface Check {
        boolean ok();
    }

    /// Something only the event thread may be asked for.
    protected interface Source<T> {
        T get() throws java.io.IOException;
    }

    @Override
    public boolean shouldExecuteOnEDT() {
        return false;
    }

    @Override
    public int getTimeoutMillis() {
        return 180000;
    }

    /// Whether this run of the tests is the one in a desktop window.
    ///
    /// `run-e2e.sh` runs the tests twice: on the simulator's phone, and then
    /// with the simulator as a desktop, where the app is a window an admin
    /// works in. A test belongs to one of the two -- see [#desktop()] -- and
    /// passes without doing anything in the other.
    static boolean desktopRun() {
        return "true".equals(System.getProperty("fieldline.e2e.desktop"));
    }

    /// Whether this test is one for the desktop window. The phone's are not.
    protected boolean desktop() {
        return false;
    }

    private boolean mine() {
        return desktop() == desktopRun();
    }

    /// The test itself.
    protected abstract boolean run() throws Exception;

    @Override
    public final boolean runTest() throws Exception {
        if (!mine()) {
            log("Not a test for " + (desktopRun() ? "the desktop" : "the phone") + "; skipped");
            return true;
        }
        boolean ended = false;
        try {
            boolean passed = run();
            ended = true;
            return passed;
        } finally {
            // The runner does not call cleanup() after one that threw.
            if (!ended) {
                try {
                    reset();
                } catch (RuntimeException error) {
                    log(String.valueOf(error));
                }
            }
        }
    }

    @Override
    public void prepare() {
        if (!mine()) {
            return;
        }
        Session.useStore(new MemoryStore());
        Maps.useTiles(new Tiles());
        Locator.pin(HERE);
        onEdt(() -> {
            LiveChannel.stop();
            // The tests read the screens in English, whatever the machine
            // they run on speaks.
            Prefs.setLanguage("en");
            Prefs.setTheme(Prefs.THEME_LIGHT);
            // Answered, with a no: no test is stopped by the question a first
            // sign-in is asked, and none reports how it used the app. The
            // test of the reports gives its own answers.
            Telemetry.allow(false);
            Look.apply();
            Lang.apply();
            Session.start(AppConfig.serverUrl());
            AppConfig.setMode(Nav.FIELD);
            Nav.launch();
        });
        waitForForm("Welcome");
        quiet();
    }

    /// Puts the client back where a test expects to find it. The server's
    /// demo data is reseeded by the run script. OfflineDayTest works through the
    /// first technician's day, so a test that needs open jobs takes the second's.
    private void quiet() {
        Photos.useSource(null);
    }

    @Override
    public void cleanup() {
        if (!mine()) {
            return;
        }
        reset();
    }

    /// Stops the app, and deletes the copy on this machine: after a test that failed
    /// it has edits for a server that the next run starts empty.
    private void reset() {
        onEdt(() -> {
            LiveChannel.stop();
            FieldWork.stop();
            uses(Session.user() == null ? null : Session.user().username());
            // First, since a copy is of one server's account.
            Session.start(AppConfig.serverUrl());
            for (String each : users) {
                FieldWork.forget(Session.owner(each));
            }
        });
        // One with a request under way goes after that.
        for (int iter = 0; iter < 100 && ask(FieldWork::isForgetting); iter++) {
            waitFor(200);
        }
    }

    // ------------------------------------------------------------- driving

    /// What goes wrong there is thrown here: left there, it would keep this thread
    /// waiting for an end that does not come.
    protected static void onEdt(final Runnable work) {
        final RuntimeException[] failed = new RuntimeException[1];
        CN.callSeriallyAndWait(() -> {
            try {
                work.run();
            } catch (RuntimeException error) {
                failed[0] = error;
            }
        });
        if (failed[0] != null) {
            throw failed[0];
        }
    }

    /// Asks on the event thread.
    protected static <T> T ask(final Source<T> source) {
        final List<T> out = new ArrayList<T>();
        onEdt(() -> {
            try {
                out.add(source.get());
            } catch (java.io.IOException error) {
                throw new RuntimeException(String.valueOf(error));
            }
        });
        return out.get(0);
    }

    /// The test signs `email` in, or opens the account.
    protected void uses(String email) {
        if (email != null) {
            users.add(email);
        }
    }

    /// Whether the phone has sent everything and heard from the server since it was
    /// started. Not when there is no copy of anybody's work.
    protected static boolean isSettled() {
        return ask(() -> FieldWork.sync() != null && FieldWork.pending() == 0 && !FieldWork.sync().isSyncing()
                && FieldWork.sync().getLastSync() != null);
    }

    protected void settled() {
        until(E2e::isSettled, 60000, "everything to be sent");
    }

    /// Does something to the component called `name` as soon as there is one it can be
    /// done to. Found and used in one turn of the event thread: the screen can change
    /// between two.
    private void on(final String name, String what, final Use use) {
        until(() -> ask(() -> {
            Component found = findByName(name);
            return found != null && use.on(found);
        }), 20000, what + " called " + name);
    }

    private interface Use {
        /// Whether it was one this can be done to.
        boolean on(Component found);
    }

    /// Clicks the button called `name` on the screen that is showing, once it
    /// is there.
    protected void click(final String name) {
        on(name, "a button", found -> {
            if (!(found instanceof Button) || !found.isEnabled()) {
                return false;
            }
            Button button = (Button) found;
            button.pressed();
            button.released();
            return true;
        });
    }

    /// Flips the switch called `name`, as a tap on it does: the change event
    /// its screen listens for is fired by the new value.
    protected void flip(final String name) {
        on(name, "a switch", found -> {
            if (!(found instanceof Switch)) {
                return false;
            }
            Switch toggle = (Switch) found;
            toggle.setValue(!toggle.isValue());
            return true;
        });
    }

    /// Clicks the button called `name` if it is on the screen at this moment.
    ///
    /// For a button the server may take away while the test looks: asking
    /// whether it is there and then clicking it are two turns of the event
    /// thread, and the screen can change between them.
    protected void clickIfThere(final String name) {
        onEdt(() -> {
            Component found = findByName(name);
            if (found instanceof Button) {
                Button button = (Button) found;
                button.pressed();
                button.released();
            }
        });
    }

    protected void type(final String name, final String text) {
        on(name, "a field", found -> {
            if (!(found instanceof TextArea)) {
                return false;
            }
            ((TextArea) found).setText(text);
            return true;
        });
    }

    /// The text of the label or field called `name`, or "" while there is none.
    protected String text(String name) {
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

    protected void until(Check check, int timeoutMillis, String what) {
        long deadline = System.currentTimeMillis() + timeoutMillis;
        while (!check.ok()) {
            if (System.currentTimeMillis() > deadline) {
                Form current = Display.getInstance().getCurrent();
                throw new RuntimeException("Timed out waiting for " + what + " (on "
                        + (current == null ? "no form" : current.getName()) + "; " + syncState() + ")");
            }
            waitFor(100);
        }
    }

    /// What the phone's copy is waiting for, for the message of a test that failed.
    private String syncState() {
        final String[] out = {"no sync"};
        onEdt(() -> {
            EntitySync sync = FieldWork.sync();
            if (sync != null) {
                try {
                    out[0] = sync.getPendingCount() + " edits and " + sync.files().getPendingCount()
                            + " files to send, " + (sync.isSyncing() ? "syncing" : "idle") + ", last error "
                            + sync.getErrorCode() + " " + sync.getError();
                } catch (java.io.IOException broken) {
                    out[0] = String.valueOf(broken);
                } catch (RuntimeException broken) {
                    // What is being reported matters more.
                    out[0] = String.valueOf(broken);
                }
            }
        });
        return out[0];
    }

    /// Waits for the screen called `name` to be the one showing.
    protected void waitForForm(final String name) {
        until(() -> {
            Form current = Display.getInstance().getCurrent();
            return current != null && name.equals(current.getName());
        }, 30000, "the " + name + " screen");
        waitFor(100);
    }

    protected void untilText(final String name, final String expected) {
        try {
            until(() -> expected.equals(text(name)), 30000, name + " to read \"" + expected + "\"");
        } catch (RuntimeException late) {
            throw new RuntimeException(late.getMessage() + "; it reads \"" + text(name) + "\"");
        }
    }

    /// Signs in through the app's own screens.
    protected void signIn(String email, String homeForm) {
        click("signIn");
        waitForForm("SignIn");
        type("email", email);
        type("password", PASSWORD);
        uses(email);
        click("submit");
        waitForForm(homeForm);
    }

    /// Whether there is something to press called `name` on the screen.
    protected boolean has(String name) {
        return findByName(name) instanceof Button;
    }

    /// Scrolls whatever is called `name` into view.
    protected void reveal(final String name) {
        on(name, "something", found -> {
            // The nearest thing above it that scrolls, which on a home screen
            // is not the form.
            Container holder = found.getParent();
            while (holder != null && !holder.isScrollableY()) {
                holder = holder.getParent();
            }
            if (holder != null) {
                holder.scrollComponentToVisible(found);
            }
            return true;
        });
    }

    /// Goes back, the way the arrow in the title bar does.
    protected void back() {
        onEdt(() -> Display.getInstance().getCurrent().getBackCommand().actionPerformed(null));
    }

    /// Signs out through the menu of a home screen.
    protected void signOut() {
        click("menu-open");
        click("menu-signOut");
        waitForForm("Welcome");
    }

    /// Sets the date field called `name`. A test cannot turn the wheels of
    /// the platform's date picker, which is not part of the app.
    protected void date(final String name, final int year, final int month, final int day) {
        on(name, "a date", found -> {
            if (!(found instanceof Picker)) {
                return false;
            }
            Calendar calendar = Calendar.getInstance();
            calendar.set(Calendar.YEAR, year);
            calendar.set(Calendar.MONTH, month - 1);
            calendar.set(Calendar.DAY_OF_MONTH, day);
            ((Picker) found).setDate(calendar.getTime());
            return true;
        });
    }

    /// A picture for the app to take as a photograph: the tests have neither
    /// a camera nor a gallery. It is drawn rather than read from a file so
    /// that it is the same picture wherever the tests run.
    protected static Image photograph() {
        Image picture = Image.createImage(640, 400, 0xffe9edf2);
        Graphics g = picture.getGraphics();
        g.setColor(0x2f6fed);
        g.fillRect(0, 0, 640, 70);
        g.setColor(0xb8c2cf);
        g.fillRect(40, 110, 150, 190);
        g.setColor(0x8795a7);
        for (int line = 0; line < 5; line++) {
            g.fillRect(230, 120 + line * 38, line % 2 == 0 ? 340 : 250, 16);
        }
        return picture;
    }

    /// Has `run-e2e.sh` take the server away, or bring it back, and waits
    /// until it has.
    protected void server(final boolean up) throws java.io.IOException {
        control("down", !up);
        // It signs with another key each time.
        Actor.forget();
    }

    /// Has it take every request and answer none, as some networks do, or go on.
    protected void stall(boolean stalled) throws java.io.IOException {
        control("stalled", stalled);
    }

    private void control(String what, final boolean wanted) throws java.io.IOException {
        String control = fileUrl(System.getProperty("fieldline.control.dir"));
        final FileSystemStorage files = FileSystemStorage.getInstance();
        final String is = control + "/is-" + what;
        if (wanted) {
            OutputStream out = files.openOutputStream(control + "/" + what);
            out.close();
        } else {
            files.delete(control + "/" + what);
        }
        until(() -> files.exists(is) == wanted || files.exists(control + "/failed"), 100000,
                "the server to be " + (wanted ? "" : "no longer ") + what);
        assertTrue(!files.exists(control + "/failed"), "The server is gone; see target/e2e-server.log");
    }

    /// Whether there is a script to do that; a run from an IDE has none.
    protected static boolean controlsServer() {
        return System.getProperty("fieldline.control.dir") != null;
    }

    // -------------------------------------------------------- screenshots

    /// Captures the screen as `name`.png and holds it against the golden of
    /// the same name, where there is one.
    ///
    /// `fieldline.shots.dir` is where the capture goes; without it nothing is
    /// captured, which is a run from an IDE. `fieldline.goldens.dir` is where
    /// the goldens are. A capture with no golden passes -- that is how a new
    /// one is made: run, look at it, copy it over.
    ///
    /// The comparison is loose on purpose: a pixel counts as different only
    /// when it is far off, and a capture fails only when a twentieth of it is.
    /// Text is drawn a little differently from one machine to the next, and
    /// this is here to notice a screen that changed, not a glyph.
    protected void shot(String name) {
        String out = fileUrl(System.getProperty("fieldline.shots.dir"));
        if (out == null) {
            return;
        }
        settle();
        final Image[] captured = new Image[1];
        onEdt(() -> captured[0] = Display.getInstance().captureScreen());
        FileSystemStorage files = FileSystemStorage.getInstance();
        try {
            files.mkdir(out);
            OutputStream png = files.openOutputStream(out + "/" + name + ".png");
            try {
                ImageIO.getImageIO().save(captured[0], png, ImageIO.FORMAT_PNG, 1f);
            } finally {
                png.close();
            }
            String goldens = fileUrl(System.getProperty("fieldline.goldens.dir"));
            String golden = goldens == null ? "" : goldens + "/" + name + ".png";
            if (golden.length() == 0 || !files.exists(golden)) {
                log("No golden for " + name + "; captured only");
                return;
            }
            InputStream in = files.openInputStream(golden);
            Image expected;
            try {
                expected = Image.createImage(in);
            } finally {
                in.close();
            }
            assertEqual(expected.getWidth(), captured[0].getWidth(), name + ": width changed");
            assertEqual(expected.getHeight(), captured[0].getHeight(), name + ": height changed");
            int[] want = expected.getRGB();
            int[] got = captured[0].getRGB();
            int off = 0;
            for (int iter = 0; iter < want.length; iter++) {
                if (far(want[iter], got[iter])) {
                    off++;
                }
            }
            assertTrue(off * 20L <= want.length, name + ": " + off + " of " + want.length
                    + " pixels differ from the golden");
        } catch (java.io.IOException err) {
            throw new RuntimeException("Could not capture " + name + ": " + err);
        }
    }

    /// A directory the build names as an ordinary path, in the form
    /// `FileSystemStorage` takes one; null when it names none.
    static String fileUrl(String path) {
        if (path == null || path.length() == 0) {
            return null;
        }
        return path.startsWith("file:") ? path : "file://" + path;
    }

    private static boolean far(int a, int b) {
        return Math.abs(((a >> 16) & 0xff) - ((b >> 16) & 0xff)) > 60
                || Math.abs(((a >> 8) & 0xff) - ((b >> 8) & 0xff)) > 60
                || Math.abs((a & 0xff) - (b & 0xff)) > 60;
    }

    /// Waits for the screen to stop moving: transitions over, the map drawn.
    private void settle() {
        waitFor(1500);
        until(() -> {
            Component map = findByName("map");
            return !(map instanceof MapView) || ((MapView) map).isMapReady();
        }, 20000, "the map");
        waitFor(500);
    }

    /// The map of the neighbourhood the tests happen in, read from the test
    /// resources, so that a run draws the same streets with no network.
    ///
    /// A tile outside the bundled area is answered with an empty one. A tile
    /// that fails is asked for again and is never drawn, and the map then
    /// never reports itself ready -- which a test waiting to take a capture
    /// would read as a map that is still loading.
    static final class Tiles implements TileSource {
        private static final byte[] EMPTY = new byte[0];
        // At the root of the resources: a Codename One resource has no
        // directory, and the simulator refuses a path that names one.
        private final TileSource bundled =
                new BundledTileSource("/mt_{z}_{x}_{y}.mvt", true, 13, 13);

        @Override
        public boolean isVector() {
            return true;
        }

        @Override
        public int getTileSize() {
            return 256;
        }

        @Override
        public int getMinZoom() {
            return 13;
        }

        @Override
        public int getMaxZoom() {
            return 13;
        }

        @Override
        public String getAttribution() {
            return "(c) OpenStreetMap contributors";
        }

        @Override
        public void fetchTile(int z, int x, int y, final TileCallback callback) {
            bundled.fetchTile(z, x, y, new TileCallback() {
                @Override
                public void tileLoaded(int tz, int tx, int ty, byte[] data) {
                    callback.tileLoaded(tz, tx, ty, data);
                }

                @Override
                public void tileFailed(int tz, int tx, int ty) {
                    callback.tileLoaded(tz, tx, ty, EMPTY);
                }
            });
        }
    }

    /// Tokens kept for the length of the run and nowhere else.
    static class MemoryStore implements TokenStore {
        private OidcTokens kept;

        @Override
        public AsyncResource<OidcTokens> load(String key) {
            AsyncResource<OidcTokens> out = new AsyncResource<OidcTokens>();
            out.complete(kept);
            return out;
        }

        @Override
        public AsyncResource<Boolean> save(String key, OidcTokens tokens) {
            kept = tokens;
            AsyncResource<Boolean> out = new AsyncResource<Boolean>();
            out.complete(Boolean.TRUE);
            return out;
        }

        @Override
        public AsyncResource<Boolean> clear(String key) {
            kept = null;
            AsyncResource<Boolean> out = new AsyncResource<Boolean>();
            out.complete(Boolean.TRUE);
            return out;
        }
    }
}
