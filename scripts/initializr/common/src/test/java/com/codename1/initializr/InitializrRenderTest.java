/*
 * Copyright (c) 2026, Codename One and/or its affiliates. All rights reserved.
 * DO NOT ALTER OR REMOVE COPYRIGHT NOTICES OR THIS FILE HEADER.
 * This code is free software; you can redistribute it and/or modify it
 * under the terms of the GNU General Public License version 2 only, as
 * published by the Free Software Foundation.  Codename One designates this
 * particular file as subject to the "Classpath" exception as provided
 * by Oracle in the LICENSE file that accompanied this code.
 *
 * This code is distributed in the hope that it will be useful, but WITHOUT
 * ANY WARRANTY; without even the implied warranty of MERCHANTABILITY or
 * FITNESS FOR A PARTICULAR PURPOSE.  See the GNU General Public License
 * version 2 for more details (a copy is included in the LICENSE file that
 * accompanied this code).
 *
 * You should have received a copy of the GNU General Public License version
 * 2 along with this work; if not, write to the Free Software Foundation,
 * Inc., 51 Franklin St, Fifth Floor, Boston, MA 02110-1301 USA.
 *
 * Please contact Codename One through http://www.codenameone.com/ if you
 * need additional information or have any questions.
 */
package com.codename1.initializr;

import com.codename1.testing.AbstractTest;
import com.codename1.ui.Display;
import com.codename1.ui.Form;
import com.codename1.ui.Image;
import com.codename1.ui.util.ImageIO;

import java.io.File;
import java.io.FileOutputStream;
import java.io.OutputStream;

/**
 * Smoke-tests that the redesigned Initializr builds and renders, and captures a
 * PNG to {@code target/mockup-compare/} so the render can be scored against the
 * Claude design mockups via tools/CompareToMockup.java.
 *
 * <p>The theme is selected by the {@code initializr.theme} system property
 * ({@code light} or {@code dark}); the harness runs this test once per theme in
 * a fresh JVM so a single {@code Form.show()} settles before capture (we run on
 * the EDT, so a second show() in the same process would not transition).
 */
public class InitializrRenderTest extends AbstractTest {

    @Override
    public boolean shouldExecuteOnEDT() {
        return true;
    }

    @Override
    public boolean runTest() throws Exception {
        boolean dark = "dark".equalsIgnoreCase(System.getProperty("initializr.theme", "light"));
        Display.getInstance().setDarkMode(dark ? Boolean.TRUE : Boolean.FALSE);

        // Optional taller canvas so a single capture shows the whole stacked column
        // (panels + the live preview at the end) instead of only the first screen.
        String heightProp = System.getProperty("initializr.height");

        Initializr app = new Initializr();
        app.runApp();
        Form form = Initializr.lastBuiltForm;
        assertNotNull(form, "Initializr should build a form");

        int w = Display.getInstance().getDisplayWidth();
        int h = heightProp != null ? Integer.parseInt(heightProp) : Display.getInstance().getDisplayHeight();
        String suffix = (dark ? "dark" : "light");
        form.setX(0);
        form.setY(0);
        form.setWidth(w);
        form.setHeight(h);
        form.revalidate();
        form.layoutContainer();

        capture(form, "initializr-" + suffix, w, h);

        // Python's page has no Build step; its Start step says how the project is run.
        // Tall enough for every step, which a phone-sized capture would scroll past.
        int tall = Math.max(h, w * 9);
        app.chooseLanguage(Initializr.PYTHON);
        layout(form, w, tall);
        capture(form, "initializr-python-" + suffix, w, tall);
        app.selectTemplate(Initializr.pythonEdition(com.codename1.initializr.model.Template.BASTION));
        layout(form, w, tall);
        capture(form, "initializr-python-demo-" + suffix, w, tall);
        return true;
    }

    private static void layout(Form form, int w, int h) {
        form.setWidth(w);
        form.setHeight(h);
        form.revalidate();
        form.layoutContainer();
    }

    private static void capture(Form form, String name, int w, int h) throws Exception {
        ImageIO io = ImageIO.getImageIO();
        if (io == null || !io.isFormatSupported(ImageIO.FORMAT_PNG)) {
            throw new IllegalStateException("PNG ImageIO not available in this environment");
        }
        Image shot = Image.createImage(w, h, 0xffffffff);
        form.paintComponent(shot.getGraphics(), true);
        File outDir = new File("target/mockup-compare");
        outDir.mkdirs();
        File outFile = new File(outDir, name + ".png");
        try (OutputStream out = new FileOutputStream(outFile)) {
            io.save(shot, out, ImageIO.FORMAT_PNG, 1);
        }
        System.out.println("[InitializrRenderTest] wrote " + outFile.getAbsolutePath()
                + " (" + w + "x" + h + ") formUIID=" + form.getUIID()
                + " bg=" + Integer.toHexString(form.getStyle().getBgColor()));
    }
}
