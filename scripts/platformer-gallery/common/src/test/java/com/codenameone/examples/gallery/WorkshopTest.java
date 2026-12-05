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

import com.codename1.ui.CN;
import com.codename1.ui.Tabs;
import com.codenameone.examples.gallery.workshop.WorkshopForm;

/// Walks the Workshop page by page and photographs each one as it runs:
/// the sprite sheet, the Tiled map the solver then plays, the glTF model,
/// the art drawn in code, 2D beside 2.5D, and the ghost race. Runs only with
/// `gallery.workshop=true`, the pass the Workshop's capture is made from.
public class WorkshopTest extends TourTest {
    private static final int[] SECONDS = {14, 26, 14, 24, 32, 28};

    @Override
    public boolean runTest() throws Exception {
        if (System.getProperty("gallery.film") != null || !"true".equals(System.getProperty("gallery.workshop"))) {
            return true;
        }
        CN.callSeriallyAndWait(() -> Sfx.setMuted(true));
        if (desktop()) {
            window(1440, 900);
        }
        waitForForm("gallery");
        CN.callSeriallyAndWait(WorkshopForm::show);
        waitForForm("workshop");
        for (int i = 0; i < WorkshopForm.PAGES.length; i++) {
            final int page = i;
            CN.callSeriallyAndWait(() -> ((Tabs) findByName("workshopTabs")).setSelectedIndex(page));
            waitFor(SECONDS[i] * 500);
            shot("workshop-" + WorkshopForm.PAGES[i]);
            waitFor(SECONDS[i] * 500);
            shot("workshop-" + WorkshopForm.PAGES[i] + "-later");
        }
        return true;
    }
}
