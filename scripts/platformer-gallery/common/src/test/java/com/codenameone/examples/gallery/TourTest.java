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
package com.codenameone.examples.gallery;

import com.codename1.gaming.Gamepad;
import com.codename1.gaming.Gamepads;
import com.codename1.gaming.VirtualButton;
import com.codename1.gaming.platformer.Input;
import com.codename1.gaming.platformer.view.InputMapper;
import com.codename1.io.FileSystemStorage;
import com.codename1.testing.AbstractTest;
import com.codename1.ui.CN;
import com.codename1.ui.Display;
import com.codename1.ui.Form;
import com.codename1.ui.Image;
import com.codename1.ui.util.ImageIO;
import java.io.OutputStream;

/// Plays every game's recorded demo and photographs it: the gallery, then
/// each game -- on a phone or tablet upright and turned (the turn happens
/// mid-run, so the game re-lays itself out live), or in a desktop window
/// that is resized while the game plays.
///
/// It is the tour the gallery's captures and demo videos are made from.
/// `gallery.shots.dir` says where the PNGs go (none without it),
/// `gallery.device` names the device class in their names, and
/// `gallery.desktop=true` runs the desktop window pass. Every demo must also
/// finish: a level or a recording that drifted apart fails the tour.
public class TourTest extends AbstractTest {
    @Override
    public boolean shouldExecuteOnEDT() {
        return false;
    }

    @Override
    public int getTimeoutMillis() {
        return 2400000;
    }

    static boolean desktop() {
        return "true".equals(System.getProperty("gallery.desktop"));
    }

    private static String device() {
        return System.getProperty("gallery.device", desktop() ? "desktop" : "phone");
    }

    @Override
    public boolean runTest() throws Exception {
        if (System.getProperty("gallery.film") != null || "true".equals(System.getProperty("gallery.workshop"))) {
            return true;  // the Workshop pass is WorkshopTest's
        }
        CN.callSeriallyAndWait(() -> Sfx.setMuted(true));
        if (desktop()) {
            window(1440, 900);
        }
        waitForForm("gallery");
        waitFor(1500);
        shot("gallery");
        Game[] games = Games.all();
        for (int i = 0; i < games.length; i++) {
            final Game g = games[i];
            CN.callSeriallyAndWait(() -> new GameScreen(g, 1, true).show());
            waitForForm("game-" + g.id());
            waitFor(5000);
            shot(g.id() + (desktop() ? "" : "-portrait"));
            if (desktop()) {
                window(1024, 768);
                waitFor(2500);
                shot(g.id() + "-resized");
                window(1440, 900);
            } else {
                rotate(false);
                waitFor(4000);
                shot(g.id() + "-landscape");
                rotate(true);
            }
            waitFor(1500);
            finishes(g);
            shot(g.id() + "-finish");
            CN.callSeriallyAndWait(() -> GalleryForm.show());
            waitForForm("gallery");
        }
        live();
        return true;
    }

    /// Plays one game live, its recorded run pressed on the device class's own
    /// input -- the touch buttons on a phone, a controller on a tablet, the
    /// keyboard on a desktop -- through the path a player's input takes. It
    /// must still finish, which proves those paths deliver every input on the
    /// tick it was pressed.
    private void live() throws Exception {
        final String kind = System.getProperty("gallery.live", desktop() ? "keyboard"
                : "tablet".equals(device()) ? "gamepad" : "touch");
        final Game g = Games.byId("keyboard".equals(kind) ? "hollowdeep" : "gamepad".equals(kind) ? "cliffside" : "skyline");
        final int[] run = g.demo()[0].toArray();
        final GameView.Driver driver;
        if ("gamepad".equals(kind)) {
            CN.callSeriallyAndWait(() -> {
                Gamepads.reportConnected(0, "Xbox Wireless Controller");
                GameScreen.setInputDisplay(InputDisplay.GAMEPAD);
            });
            driver = new PadDriver(run);
        } else if ("keyboard".equals(kind)) {
            CN.callSeriallyAndWait(() -> GameScreen.setInputDisplay(InputDisplay.KEYBOARD));
            driver = new KeyDriver(run);
        } else {
            driver = new TouchDriver(run);
        }
        CN.callSeriallyAndWait(() -> {
            GameScreen s = new GameScreen(g, 1, false);
            s.getView().setDriver(driver);
            s.show();
        });
        waitForForm("game-" + g.id());
        waitFor(4000);
        shot(g.id() + "-" + kind);
        finishes(g);
        shot(g.id() + "-" + kind + "-finish");
        CN.callSeriallyAndWait(() -> {
            Gamepads.reportDisconnected(0);
            GameScreen.setInputDisplay(-1);
        });
    }

    /// The input bit a tick asks for, or nothing past the end of the run.
    private static int at(int[] run, int tick) {
        return tick < run.length ? run[tick] : 0;
    }

    private static final int[] BITS = {Input.LEFT, Input.RIGHT, Input.UP, Input.DOWN, Input.JUMP, Input.RUN,
        Input.DASH, Input.FIRE, Input.ACTIVATE};

    /// Presses controller buttons through `Gamepads`, as a port reports them.
    static final class PadDriver implements GameView.Driver {
        private static final int[] BUTTONS = {Gamepad.BUTTON_DPAD_LEFT, Gamepad.BUTTON_DPAD_RIGHT,
            Gamepad.BUTTON_DPAD_UP, Gamepad.BUTTON_DPAD_DOWN, Gamepad.BUTTON_A, Gamepad.BUTTON_RIGHT_SHOULDER,
            Gamepad.BUTTON_B, Gamepad.BUTTON_X, Gamepad.BUTTON_Y};
        private final int[] run;
        private int held;

        PadDriver(int[] run) {
            this.run = run;
        }

        @Override
        public void drive(GameView view, int tick) {
            int want = at(run, tick);
            for (int i = 0; i < BITS.length; i++) {
                boolean on = (want & BITS[i]) != 0;
                if (on != ((held & BITS[i]) != 0)) {
                    Gamepads.reportButton(0, BUTTONS[i], on, false);
                }
            }
            held = want;
        }
    }

    /// Presses keys on the view, as the form hands them on.
    static final class KeyDriver implements GameView.Driver {
        private final int[] run;
        private int held;

        KeyDriver(int[] run) {
            this.run = run;
        }

        @Override
        public void drive(GameView view, int tick) {
            InputMapper m = view.getInputMapper();
            int[] keys = {'a', 'd', 'w', 's', m.getJumpKey(), 'r', m.getDashKey(), m.getFireKey(), 'e'};
            int want = at(run, tick);
            for (int i = 0; i < BITS.length; i++) {
                boolean on = (want & BITS[i]) != 0;
                if (on != ((held & BITS[i]) != 0)) {
                    if (on) {
                        view.keyPressed(keys[i]);
                    } else {
                        view.keyReleased(keys[i]);
                    }
                }
            }
            held = want;
        }
    }

    /// Touches the on-screen buttons: the auto-runner's JUMP and SLIDE.
    static final class TouchDriver implements GameView.Driver {
        private final int[] run;
        private int held;

        TouchDriver(int[] run) {
            this.run = run;
        }

        @Override
        public void drive(GameView view, int tick) {
            int want = at(run, tick) & (Input.JUMP | Input.DOWN);
            if (want == held) {
                return;
            }
            // Every finger down is reported at once, as a touch screen does.
            int n = 0;
            int[] xs = new int[2];
            int[] ys = new int[2];
            int[] codes = {' ', 's'};
            int[] bits = {Input.JUMP, Input.DOWN};
            for (int i = 0; i < 2; i++) {
                if ((want & bits[i]) != 0) {
                    VirtualButton b = view.getControls().findButton(codes[i]);
                    xs[n] = view.getAbsoluteX() + (int) b.getCenterX();
                    ys[n] = view.getAbsoluteY() + (int) b.getCenterY();
                    n++;
                }
            }
            if (n == 0) {
                VirtualButton b = view.getControls().findButton(' ');
                view.pointerReleased(new int[] {view.getAbsoluteX() + (int) b.getCenterX()},
                        new int[] {view.getAbsoluteY() + (int) b.getCenterY()});
            } else {
                int[] x = new int[n];
                int[] y = new int[n];
                System.arraycopy(xs, 0, x, 0, n);
                System.arraycopy(ys, 0, y, 0, n);
                if (held == 0) {
                    view.pointerPressed(x, y);
                } else {
                    view.pointerDragged(x, y);
                }
            }
            held = want;
        }
    }

    /// Waits for the demo to reach the end of its level.
    private void finishes(Game g) {
        long deadline = System.currentTimeMillis() + 600000;
        while (findByName("result") == null) {
            if (System.currentTimeMillis() > deadline) {
                shot("timed-out-" + g.id());
                throw new RuntimeException(g.title() + "'s demo never finished its level");
            }
            waitFor(250);
        }
        waitFor(1200);
    }

    void rotate(boolean portrait) {
        com.codename1.impl.javase.JavaSEPort.instance.rotateSimulator(portrait);
    }

    void window(final int width, final int height) throws Exception {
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

    void waitForForm(String name) {
        long deadline = System.currentTimeMillis() + 30000;
        while (true) {
            Form f = Display.getInstance().getCurrent();
            if (f != null && name.equals(f.getName())) {
                return;
            }
            if (System.currentTimeMillis() > deadline) {
                throw new RuntimeException("Timed out waiting for " + name);
            }
            waitFor(100);
        }
    }

    void shot(String name) {
        String dir = System.getProperty("gallery.shots.dir");
        if (dir == null || dir.length() == 0) {
            return;
        }
        final Image[] img = new Image[1];
        CN.callSeriallyAndWait(() -> img[0] = Display.getInstance().captureScreen());
        String out = dir.startsWith("file:") ? dir : "file://" + dir;
        FileSystemStorage fs = FileSystemStorage.getInstance();
        try {
            fs.mkdir(out);
            OutputStream png = fs.openOutputStream(out + "/" + device() + "-" + name + ".png");
            try {
                ImageIO.getImageIO().save(img[0], png, ImageIO.FORMAT_PNG, 1f);
            } finally {
                png.close();
            }
        } catch (java.io.IOException e) {
            log("Could not save " + name + ": " + e);
        }
    }
}
