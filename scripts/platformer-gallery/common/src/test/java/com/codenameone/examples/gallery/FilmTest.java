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
import com.codename1.ui.CN;
import com.codename1.ui.Component;
import com.codename1.ui.Container;
import com.codename1.ui.Display;
import com.codename1.ui.Image;
import com.codename1.ui.Tabs;
import com.codename1.ui.util.ImageIO;
import com.codenameone.examples.gallery.workshop.WorkshopForm;
import java.io.OutputStream;
import java.util.ArrayList;
import java.util.List;

/// Films one Workshop page frame by frame for the gallery's videos. Runs only
/// with `gallery.film=<page>`: every view on the page is stepped exactly one
/// sixtieth of a second, then the screen is captured, `gallery.film.frames`
/// times, into `gallery.film.dir` as numbered PNGs. A slow machine makes the
/// pass slower, never the film choppier.
public class FilmTest extends TourTest {
    @Override
    public boolean runTest() throws Exception {
        String page = System.getProperty("gallery.film");
        if (page == null) {
            return true;
        }
        int frames = Integer.parseInt(System.getProperty("gallery.film.frames", "900"));
        String dir = System.getProperty("gallery.film.dir");
        CN.callSeriallyAndWait(() -> Sfx.setMuted(true));
        if (desktop()) {
            window(1440, 900);
        }
        waitForForm("gallery");
        CN.callSeriallyAndWait(WorkshopForm::show);
        waitForForm("workshop");
        int index = -1;
        for (int i = 0; i < WorkshopForm.PAGES.length; i++) {
            if (WorkshopForm.PAGES[i].equals(page)) {
                index = i;
            }
        }
        if (index < 0) {
            throw new RuntimeException("No Workshop page " + page);
        }
        final int sel = index;
        // Frozen from the start: the page builds and loads at full speed,
        // and its run begins on the first filmed frame.
        GameView.setFilm(true);
        CN.callSeriallyAndWait(() -> ((Tabs) findByName("workshopTabs")).setSelectedIndex(sel));
        waitFor(4000);
        FileSystemStorage fs = FileSystemStorage.getInstance();
        String out = dir.startsWith("file:") ? dir : "file://" + dir;
        fs.mkdir(out);
        final Image[] img = new Image[1];
        final int[] ticks = new int[2];
        for (int f = 0; f < frames; f++) {
            CN.callSeriallyAndWait(() -> {
                List<GameView> views = new ArrayList<>();
                collect(Display.getInstance().getCurrent(), views);
                for (GameView v : views) {
                    v.filmStep();
                }
                if (!views.isEmpty()) {
                    ticks[0] = views.get(0).getWorld().getTick();
                }
                img[0] = Display.getInstance().captureScreen();
                if (!views.isEmpty()) {
                    ticks[1] = views.get(0).getWorld().getTick();
                }
            });
            if (f % 60 == 0) {
                log("film frame " + f + " tick " + ticks[0] + " after capture " + ticks[1]);
            }
            String name = String.valueOf(100000 + f).substring(1);
            OutputStream png = fs.openOutputStream(out + "/f" + name + ".png");
            try {
                ImageIO.getImageIO().save(img[0], png, ImageIO.FORMAT_PNG, 1f);
            } finally {
                png.close();
            }
        }
        GameView.setFilm(false);
        return true;
    }

    private static void collect(Component c, List<GameView> out) {
        if (c instanceof GameView) {
            out.add((GameView) c);
        } else if (c instanceof Container) {
            Container k = (Container) c;
            for (int i = 0; i < k.getComponentCount(); i++) {
                collect(k.getComponentAt(i), out);
            }
        }
    }
}
