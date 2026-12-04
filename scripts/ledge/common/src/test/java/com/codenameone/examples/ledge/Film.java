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
package com.codenameone.examples.ledge;

import com.codename1.io.FileSystemStorage;
import com.codename1.ui.CN;
import com.codename1.ui.Component;
import com.codename1.ui.Container;
import com.codenameone.examples.ledge.play.LedgeView;
import com.codename1.ui.Display;
import com.codename1.ui.Image;
import com.codename1.ui.util.ImageIO;
import java.io.OutputStream;
import java.util.concurrent.atomic.AtomicBoolean;

/// Films the app's own screen for the template's videos, fifteen pictures a
/// second, into PNGs numbered by the moment they show. Screens of forms and
/// dialogs are filmed against the clock: a capture that runs late leaves a
/// gap the encoder fills with the previous picture. While a game is on
/// screen the game is stepped instead, exactly one fifteenth of a second
/// per capture, so play is smooth however slowly the machine captures. Only
/// the app is filmed -- no simulator window, menu or cursor.
final class Film implements Runnable {
    private static final int FPS = 15;
    private final String dir;
    private final AtomicBoolean running = new AtomicBoolean(true);
    private final Thread thread;

    private Film(String dir) {
        this.dir = dir.startsWith("file:") ? dir : "file://" + dir;
        thread = new Thread(this, "film");
    }

    /// Starts filming into `dir`, or does nothing when it is null.
    static Film start(String dir) {
        if (dir == null || dir.length() == 0) {
            return null;
        }
        Film f = new Film(dir);
        FileSystemStorage.getInstance().mkdir(f.dir);
        f.thread.start();
        return f;
    }

    void stop() throws InterruptedException {
        running.set(false);
        thread.join();
    }

    @Override
    public void run() {
        // The film's own clock: real time while forms are shown, one
        // fifteenth of a second per capture while a game is.
        long filmMillis = 0;
        long lastReal = System.currentTimeMillis();
        int last = -1;
        final Image[] img = new Image[1];
        final boolean[] stepped = new boolean[1];
        LedgeView.setFilm(true);
        try {
            while (running.get()) {
                CN.callSeriallyAndWait(() -> {
                    LedgeView v = find(Display.getInstance().getCurrent());
                    stepped[0] = v != null;
                    if (v != null) {
                        v.filmStep(1.0 / FPS);
                    }
                    img[0] = Display.getInstance().captureScreen();
                });
                long now = System.currentTimeMillis();
                filmMillis += stepped[0] ? 1000 / FPS : Math.max(1000 / FPS, now - lastReal);
                lastReal = now;
                int index = Math.max(last + 1, (int) (filmMillis * FPS / 1000));
                last = index;
                if (!save(img[0], index)) {
                    return;
                }
                if (!stepped[0]) {
                    long wait = 1000 / FPS - (System.currentTimeMillis() - now);
                    if (wait > 0) {
                        try {
                            Thread.sleep(wait);
                        } catch (InterruptedException e) {
                            return;
                        }
                    }
                }
            }
        } finally {
            LedgeView.setFilm(false);
        }
    }

    private boolean save(Image img, int index) {
        try {
            OutputStream out = FileSystemStorage.getInstance().openOutputStream(
                    dir + "/f" + String.valueOf(1000000 + index).substring(1) + ".png");
            try {
                ImageIO.getImageIO().save(img, out, ImageIO.FORMAT_PNG, 1f);
            } finally {
                out.close();
            }
            return true;
        } catch (java.io.IOException e) {
            return false;
        }
    }

    private static LedgeView find(Component c) {
        if (c instanceof LedgeView) {
            return (LedgeView) c;
        }
        if (c instanceof Container) {
            Container k = (Container) c;
            for (int i = 0; i < k.getComponentCount(); i++) {
                LedgeView v = find(k.getComponentAt(i));
                if (v != null) {
                    return v;
                }
            }
        }
        return null;
    }
}
