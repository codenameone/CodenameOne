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

    private static boolean desktop() {
        return "true".equals(System.getProperty("gallery.desktop"));
    }

    private static String device() {
        return System.getProperty("gallery.device", desktop() ? "desktop" : "phone");
    }

    @Override
    public boolean runTest() throws Exception {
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
        return true;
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

    private void rotate(boolean portrait) {
        com.codename1.impl.javase.JavaSEPort.instance.rotateSimulator(portrait);
    }

    private void window(final int width, final int height) throws Exception {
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

    private void waitForForm(String name) {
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

    private void shot(String name) {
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
