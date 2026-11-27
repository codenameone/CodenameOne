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
package com.codename1.designimport;

import com.codename1.art.SvgWriter;
import com.codename1.ui.Display;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.File;
import java.io.FileOutputStream;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;
import javax.swing.JPanel;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/// Walks the import wizard the way a person does, from a design with a phone and a tablet
/// frame to the form written into a project.
class WizardTest {
    @BeforeAll
    static void init() {
        if (!Display.isInitialized()) {
            Display.init(new JPanel());
        }
        DesignImportApp.installTheme();
    }

    /// Paints the wizard as it stands; with `-Ddesignimport.examples=DIR` also saves it there
    /// for the developer guide.
    static void shot(ImportWizard w, String name) {
        com.codename1.ui.Form f = w.getForm();
        f.setVisible(true);
        f.setWidth(1600);
        f.setHeight(1000);
        f.setShouldCalcPreferredSize(true);
        layoutAll(f);
        com.codename1.ui.Image img = com.codename1.ui.Image.createImage(1600, 1000, 0xff000000);
        f.paintComponent(img.getGraphics(), true);
        String dir = System.getProperty("designimport.examples");
        if (dir == null) {
            return;
        }
        try {
            OutputStream o = new FileOutputStream(new File(dir, name));
            try {
                com.codename1.ui.util.ImageIO.getImageIO().save(img, o, com.codename1.ui.util.ImageIO.FORMAT_PNG, 1);
            } finally {
                o.close();
            }
        } catch (java.io.IOException ex) {
            throw new IllegalStateException(ex);
        }
    }

    static void layoutAll(com.codename1.ui.Container c) {
        c.layoutContainer();
        for (int i = 0; i < c.getComponentCount(); i++) {
            if (c.getComponentAt(i) instanceof com.codename1.ui.Container) {
                layoutAll((com.codename1.ui.Container) c.getComponentAt(i));
            }
        }
    }

    @Test
    void fromDesignToWrittenForm(@TempDir Path tmp) throws Exception {
        File design = tmp.resolve("login.svg").toFile();
        OutputStream o = new FileOutputStream(design);
        try {
            SvgWriter.write(ExamplesTest.adaptiveDocument(), o);
        } finally {
            o.close();
        }
        File app = tmp.resolve("app").toFile();
        File css = new File(app, "src/main/css/theme.css");
        assertTrue(css.getParentFile().mkdirs());
        Files.write(css.toPath(), "/* app */\n".getBytes(StandardCharsets.UTF_8));

        final ImportWizard.Config c = new ImportWizard.Config();
        c.project = app.getAbsolutePath();
        c.design = design.getAbsolutePath();
        c.packageName = "com.acme.shop";
        final AtomicBoolean finished = new AtomicBoolean();
        c.onFinish = () -> finished.set(true);
        final AtomicReference<ImportWizard> ref = new AtomicReference<ImportWizard>();
        final DesignImportService service = new DesignImportService();
        Display.getInstance().callSeriallyAndWait(() -> {
            ImportWizard w = new ImportWizard(service, c, null);
            ref.set(w);
            w.start();
        });
        final ImportWizard w = ref.get();
        // Two frames: the wizard stops to ask which, having already paired them.
        assertEquals(1, w.step(), String.valueOf(service.call("frames", null)) + service.getSession().getStageLog());
        assertEquals(2, service.getSession().variants.size());
        Display.getInstance().callSeriallyAndWait(() -> shot(w, "wizard-screen.png"));

        Display.getInstance().callSeriallyAndWait(() -> {
            String first = String.valueOf(((java.util.Map<?, ?>) ((java.util.List<?>) service.call("frames", null)
                    .get("frames")).get(0)).get("path"));
            assertTrue(w.scope(first));
        });
        assertEquals(1, service.getSession().variants.size(), "a chosen frame is imported alone");
        Display.getInstance().callSeriallyAndWait(() -> assertTrue(w.scope(null)));
        assertEquals(2, service.getSession().variants.size(), "the automatic choice pairs them again");

        Display.getInstance().callSeriallyAndWait(() -> {
            w.forward();
            w.forward();
        });
        assertEquals(3, w.step());
        Display.getInstance().callSeriallyAndWait(() -> shot(w, "wizard-write.png"));
        Display.getInstance().callSeriallyAndWait(w::forward);
        String cls = service.getSession().getCode().className;
        File pkg = new File(app, "src/main/java/com/acme/shop");
        assertTrue(new File(pkg, cls + "Base.java").isFile(), "the base class is written");
        assertTrue(new File(pkg, cls + ".java").isFile(), "the subclass is written");
        assertTrue(new String(Files.readAllBytes(css.toPath()), StandardCharsets.UTF_8).contains(cls + ".css"),
                "the form's stylesheet is imported from theme.css");
        Display.getInstance().callSeriallyAndWait(w::forward);
        assertTrue(finished.get(), "Close ends the wizard");
    }
}
