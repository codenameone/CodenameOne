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
import com.codename1.ui.Display;
import com.codename1.ui.Image;
import com.codename1.ui.util.ImageIO;
import java.io.OutputStream;
import java.util.concurrent.atomic.AtomicBoolean;

/// Films the app's own screen for the template's videos: the screen is
/// captured fifteen times a second into numbered PNGs, each named after the
/// moment it shows, so a capture that runs late leaves a gap the encoder
/// fills with the previous picture instead of speeding the film up. Only
/// the app is filmed -- no simulator window, menu or cursor.
final class Film implements Runnable {
    private static final int FPS = 15;
    private final String dir;
    private final long start = System.currentTimeMillis();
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
        int last = -1;
        final Image[] img = new Image[1];
        while (running.get()) {
            long due = start + (last + 1) * 1000L / FPS;
            long wait = due - System.currentTimeMillis();
            if (wait > 0) {
                try {
                    Thread.sleep(wait);
                } catch (InterruptedException e) {
                    return;
                }
            }
            int index = (int) ((System.currentTimeMillis() - start) * FPS / 1000);
            CN.callSeriallyAndWait(() -> img[0] = Display.getInstance().captureScreen());
            last = index;
            try {
                OutputStream out = FileSystemStorage.getInstance().openOutputStream(
                        dir + "/f" + String.valueOf(1000000 + index).substring(1) + ".png");
                try {
                    ImageIO.getImageIO().save(img[0], out, ImageIO.FORMAT_PNG, 1f);
                } finally {
                    out.close();
                }
            } catch (java.io.IOException e) {
                return;
            }
        }
    }
}
