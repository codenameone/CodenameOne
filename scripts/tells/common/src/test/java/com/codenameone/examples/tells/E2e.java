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
package com.codenameone.examples.tells;

import com.codename1.io.FileSystemStorage;
import com.codename1.io.oidc.OidcTokens;
import com.codename1.io.oidc.TokenStore;
import com.codename1.testing.AbstractTest;
import com.codename1.ui.Button;
import com.codename1.ui.CN;
import com.codename1.ui.Component;
import com.codename1.ui.Display;
import com.codename1.ui.Form;
import com.codename1.ui.Image;
import com.codename1.ui.TextArea;
import com.codename1.ui.util.ImageIO;
import com.codename1.util.AsyncResource;
import com.codenameone.examples.tells.play.Sfx;
import com.codenameone.examples.tells.poker.Bot;
import com.codenameone.examples.tells.poker.Personality;
import com.codenameone.examples.tells.poker.SeededRandom;
import com.codenameone.examples.tells.ui.PlayForm;
import com.codenameone.examples.tells.net.Session;
import com.codenameone.examples.tells.ui.Nav;
import java.io.OutputStream;

/// What every end-to-end test shares: a fresh session against the test
/// server, ways to press and type by component name, and screenshots.
///
/// The screenshots are the ones the developer guide's "Make it your own"
/// chapter shows; `run-e2e.sh` writes them to `target/e2e-shots`.
public abstract class E2e extends AbstractTest {
    public static final String PASSWORD = "tells-demo";
    public static final String PLAYER = "player@tells.example";
    public static final String RIVAL = "rival@tells.example";
    public static final String ADMIN = "admin@tells.example";

    protected interface Check {
        boolean ok();
    }

    @Override
    public boolean shouldExecuteOnEDT() {
        return false;
    }

    @Override
    public int getTimeoutMillis() {
        return 180000;
    }

    protected abstract boolean run() throws Exception;

    /// How the bot in the player's chair plays (see [#driveFor]).
    protected Personality pilot = Personality.SHARK;

    /// Whether this run of the tests is the one in a desktop window.
    ///
    /// `run-e2e.sh` runs the tests twice: on the simulator's phone, and then,
    /// on Linux, with the simulator as a desktop, where the admin console is
    /// a side bar and a page. A test belongs to one of the two -- see
    /// [#desktop()] -- and passes without doing anything in the other.
    static boolean desktopRun() {
        return "true".equals(System.getProperty("tells.e2e.desktop"));
    }

    /// Whether this test is one for the desktop window. The phone's are not.
    protected boolean desktop() {
        return false;
    }

    private boolean mine() {
        // tells.e2e.only names the test classes a run is for, by comma (the demo
        // recordings); the runner itself has no way to pick a test.
        String only = System.getProperty("tells.e2e.only");
        if (only != null && only.length() > 0
                && ("," + only + ",").indexOf("," + getClass().getSimpleName() + ",") < 0) {
            return false;
        }
        return desktop() == desktopRun();
    }

    @Override
    public final boolean runTest() throws Exception {
        if (!mine()) {
            log("Not a test for this run; skipped");
            return true;
        }
        if (desktopRun()) {
            // tells.e2e.window=WxH overrides the size: the desktop recording
            // uses a smaller window, so the 3D view keeps up with the recorder.
            String size = System.getProperty("tells.e2e.window", "1440x900");
            int x = size.indexOf('x');
            desktopWindow(Integer.parseInt(size.substring(0, x)), Integer.parseInt(size.substring(x + 1)));
        }
        return run();
    }

    /// The desktop pass shoots a laptop-sized window. The simulator opens a
    /// desktop at whatever size the content asks for, which for a phone app
    /// is small; the window is sized here, and the form lays itself out again
    /// at the new size as it would after a user resized it.
    private void desktopWindow(int width, int height) throws Exception {
        javax.swing.SwingUtilities.invokeAndWait(() -> {
            for (java.awt.Frame f : java.awt.Frame.getFrames()) {
                if (f.isShowing()) {
                    f.setExtendedState(java.awt.Frame.NORMAL);
                    f.setSize(width, height);
                    f.validate();
                }
            }
        });
        waitFor(1200);
    }

    @Override
    public void prepare() {
        if (!mine()) {
            return;
        }
        Session.useStore(new MemoryStore());
        onEdt(() -> {
            // The demo recording keeps the sound; the tests run silent.
            Sfx.setMuted(System.getProperty("tells.demo.dir") == null);
            AppConfig.setMode("player");
            Session.start(AppConfig.serverUrl());
            Nav.launch();
        });
        waitForForm("home");
    }

    @Override
    public void cleanup() {
        if (!mine()) {
            return;
        }
        onEdt(() -> Session.start(AppConfig.serverUrl()));
    }

    protected void onEdt(Runnable work) {
        CN.callSeriallyAndWait(work);
    }

    /// Presses a button, or taps anything else by that name -- a list row is
    /// a `MultiButton`, which is a container holding its button.
    protected void click(final String name) {
        // Waits for the button to be enabled too: a press on a disabled one
        // does nothing, as it would for a person.
        until(() -> findByName(name) != null && findByName(name).isEnabled(), 20000, "a button called " + name);
        if (!(findByName(name) instanceof Button)) {
            touch(name);
            return;
        }
        onEdt(() -> {
            Button button = (Button) findByName(name);
            button.pressed();
            button.released();
        });
    }

    protected void type(final String name, final String text) {
        until(() -> findByName(name) instanceof TextArea, 20000, "a field called " + name);
        onEdt(() -> ((TextArea) findByName(name)).setText(text));
    }

    protected boolean has(String name) {
        return findByName(name) != null;
    }

    protected void until(Check check, int timeoutMillis, String what) {
        long deadline = System.currentTimeMillis() + timeoutMillis;
        while (!check.ok()) {
            if (System.currentTimeMillis() > deadline) {
                Form current = Display.getInstance().getCurrent();
                shot("timed-out-" + (current == null ? "no-form" : current.getName()));
                throw new RuntimeException("Timed out waiting for " + what + " (on "
                        + (current == null ? "no form" : current.getName()) + ")");
            }
            waitFor(100);
        }
    }

    protected void waitForForm(final String name) {
        until(() -> {
            Form current = Display.getInstance().getCurrent();
            return current != null && name.equals(current.getName());
        }, 30000, "the " + name + " screen");
        waitFor(150);
    }

    protected void signIn(String email) {
        type("email", email);
        type("password", PASSWORD);
        click("signInButton");
        until(() -> Session.user() != null, 30000, "the sign-in");
    }

    protected PlayForm table() {
        until(() -> Display.getInstance().getCurrent() instanceof PlayForm, 20000, "the table");
        return (PlayForm) Display.getInstance().getCurrent();
    }

    /// Puts a bot in the player's chair for `millis` of real time, or until
    /// the session ends. Answers whether it ended. A test asserts that a
    /// session ended, never what it won.
    protected boolean driveFor(final PlayForm form, int millis) {
        form.getTable().setAutopilot(new Bot(pilot, new SeededRandom(7)));
        try {
            long end = System.currentTimeMillis() + millis;
            while (System.currentTimeMillis() < end) {
                if (form.getTable().over) {
                    return true;
                }
                waitFor(16);
            }
        } finally {
            form.getTable().setAutopilot(null);
        }
        return false;
    }

    /// Cashes out at once, on the game's own thread, as the pause menu does.
    protected void finish(final PlayForm form) {
        form.getTableView().post(() -> form.getTable().cashOut());
    }

    /// Waits for the end-of-run card.
    protected void awaitResult(String what) {
        until(() -> has("again"), 30000, what);
    }

    /// The first component on the current form of `type`, or null.
    protected Component findByType(Class type) {
        return walk(Display.getInstance().getCurrent(), type, null);
    }

    /// The first component on the current form whose name starts `prefix`.
    protected Component findByNamePrefix(String prefix) {
        return walk(Display.getInstance().getCurrent(), null, prefix);
    }

    private static Component walk(Component c, Class type, String prefix) {
        if (c == null) {
            return null;
        }
        if (type != null && type.isInstance(c)) {
            return c;
        }
        if (prefix != null && c.getName() != null && c.getName().startsWith(prefix)) {
            return c;
        }
        if (c instanceof com.codename1.ui.Container) {
            com.codename1.ui.Container k = (com.codename1.ui.Container) c;
            for (int i = 0; i < k.getComponentCount(); i++) {
                Component found = walk(k.getComponentAt(i), type, prefix);
                if (found != null) {
                    return found;
                }
            }
        }
        return null;
    }

    /// A real touch: press and release at a point on the screen, the way a
    /// finger would, so it reaches the form's pointer listeners.
    protected void touch(final int x, final int y) {
        onEdt(() -> {
            Form f = Display.getInstance().getCurrent();
            f.pointerPressed(x, y);
            f.pointerReleased(x, y);
        });
    }

    protected void touch(String name) {
        until(() -> findByName(name) != null, 20000, name);
        // A tap lands only on what is on screen: scroll a row below the trainer
        // into view first.
        onEdt(() -> {
            Component k = findByName(name);
            if (k.getComponentForm() != null) {
                k.getComponentForm().scrollComponentToVisible(k);
            }
        });
        waitFor(600);
        Component c = findByName(name);
        touch(c.getAbsoluteX() + c.getWidth() / 2, c.getAbsoluteY() + c.getHeight() / 2);
    }

    // -------------------------------------------------------- screenshots

    protected void shot(String name) {
        String dir = System.getProperty("tells.shots.dir");
        if (dir == null || dir.length() == 0) {
            return;
        }
        waitFor(1200);
        capture(dir, name);
    }

    /// A shot of a run in progress: the bot keeps steering while the frame
    /// settles, or the runner would be on the floor by the time it is taken.
    protected void shot(String name, PlayForm view) {
        String dir = System.getProperty("tells.shots.dir");
        if (dir == null || dir.length() == 0) {
            return;
        }
        driveFor(view, 1200);
        capture(dir, name);
    }

    /// A shot of this very moment, for a frame that would not survive the
    /// bot driving on: a stamp, a replay, a clear view down the field.
    protected void shotNow(String name) {
        String dir = System.getProperty("tells.shots.dir");
        if (dir == null || dir.length() == 0) {
            return;
        }
        waitFor(150);
        capture(dir, name);
    }

    private void capture(String dir, String name) {
        String out = dir.startsWith("file:") ? dir : "file://" + dir;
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
        } catch (java.io.IOException err) {
            log("Could not save " + name + ": " + err);
        }
    }

    static final class MemoryStore implements TokenStore {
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
