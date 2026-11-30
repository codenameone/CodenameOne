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
        File out = new File(dir);
        // The gallery directory may not exist yet (the job builds the app after these
        // tests); a throw here runs on the EDT and leaves callSeriallyAndWait waiting.
        if (!out.isDirectory() && !out.mkdirs()) {
            return;
        }
        try {
            OutputStream o = new FileOutputStream(new File(out, name));
            try {
                com.codename1.ui.util.ImageIO.getImageIO().save(img, o, com.codename1.ui.util.ImageIO.FORMAT_PNG, 1);
            } finally {
                o.close();
            }
        } catch (java.io.IOException ex) {
            throw new IllegalStateException(ex);
        }
    }

    @Test
    void anAppFolderGivesTheModuleAndThePackage(@org.junit.jupiter.api.io.TempDir Path tmp) throws Exception {
        if (!Display.isInitialized()) {
            Display.init(new javax.swing.JPanel());
        }
        File root = tmp.toFile();
        File common = new File(root, "common");
        assertTrue(new File(common, "src/main/java").mkdirs());
        Files.write(new File(common, "codenameone_settings.properties").toPath(),
                "codename1.packageName=com.example.myapp\n".getBytes(StandardCharsets.UTF_8));
        ImportWizard w = new ImportWizard(new DesignImportService(), new ImportWizard.Config(), null);
        onEdt(() -> {
            w.useProject(root.getPath());
            assertTrue(w.intoText().replace('\\', '/').endsWith("common/src/main/java/com/example/myapp"), w.intoText());
        });
    }

    static void assertFitsWidth(com.codename1.ui.Container c, int width) {
        for (int i = 0; i < c.getComponentCount(); i++) {
            com.codename1.ui.Component k = c.getComponentAt(i);
            int right = k.getAbsoluteX() - c.getAbsoluteX() + k.getWidth() + c.getAbsoluteX();
            int edge = c.getAbsoluteX() + (c.isScrollableX() ? Integer.MAX_VALUE / 2 : c.getWidth());
            assertTrue(right <= edge + 1, k.getUIID() + " ends at " + right + ", past its parent " + c.getUIID() + " at " + edge);
            if (k instanceof com.codename1.ui.Container && !c.isScrollableX()) {
                assertFitsWidth((com.codename1.ui.Container) k, width);
            }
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

    /// Runs on the EDT and rethrows here what it threw there; callSeriallyAndWait alone never
    /// returns when the runnable throws, and the test hangs instead of failing.
    static void onEdt(Runnable r) throws Exception {
        java.util.concurrent.atomic.AtomicReference<Throwable> err = new java.util.concurrent.atomic.AtomicReference<>();
        Display.getInstance().callSeriallyAndWait(() -> {
            try {
                r.run();
            } catch (Throwable t) {
                err.set(t);
            }
        });
        if (err.get() instanceof Exception) {
            throw (Exception) err.get();
        }
        if (err.get() != null) {
            throw new AssertionError(err.get());
        }
    }

    /// Runs the EDT until the wizard finished writing.
    static void waitFor(ImportWizard w) throws Exception {
        for (int i = 0; i < 400 && !w.finished(); i++) {
            onEdt(() -> { });
        }
        assertTrue(w.finished(), "the wizard finished writing");
    }

    /// A design with three unrelated screens: all are chosen, a press on one card leaves it
    /// out, and the two left are written as two forms into one project.
    @Test
    void severalScreensBecomeSeveralForms(@TempDir Path tmp) throws Exception {
        double dp = Fidelity.dpPixels();
        com.codename1.art.ArtDocument three = new com.codename1.art.ArtDocument(
                Math.round((ExamplesTest.PHONE_W + 100) * 3 * dp), Math.round(ExamplesTest.PHONE_H * dp));
        String[] names = {"Login", "Profile", "Settings"};
        for (int i = 0; i < 3; i++) {
            com.codename1.art.ArtDocument one = ExamplesTest.export(ExamplesTest.form("LoginForm"),
                    ExamplesTest.PHONE_W, ExamplesTest.PHONE_H);
            com.codename1.art.ArtNode f = one.getRoot().getChildren().get(0);
            one.getRoot().getChildren().remove(f);
            f.setName(names[i]);
            f.setTransform(com.codename1.art.Matrix.translate((ExamplesTest.PHONE_W + 100) * i * dp, 0));
            three.getRoot().getChildren().add(f);
        }
        File design = tmp.resolve("three.svg").toFile();
        OutputStream o = new FileOutputStream(design);
        try {
            SvgWriter.write(three, o);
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
        c.packageName = "com.acme.multi";
        final AtomicReference<ImportWizard> ref = new AtomicReference<ImportWizard>();
        final DesignImportService service = new DesignImportService();
        onEdt(() -> {
            ImportWizard w = new ImportWizard(service, c, null);
            ref.set(w);
            w.start();
        });
        final ImportWizard w = ref.get();
        assertEquals(1, w.step(), "several screens: the wizard asks which");
        assertEquals(3, w.screens().size());
        assertEquals(3, w.chosen().size(), "every screen is chosen to begin with");
        Display.getInstance().callSeriallyAndWait(() -> shot(w, "wizard-screen.png"));
        // Typing a filter while scrolled down starts the results at the top, where they are.
        onEdt(() -> {
            com.codename1.ui.Form f = w.getForm();
            f.setWidth(400);
            f.setHeight(480);
            f.revalidate();
            com.codename1.ui.Container sc = w.screenGrid().getParent();
            sc.setSmoothScrolling(false);
            sc.scrollRectToVisible(0, sc.getScrollDimension().getHeight() - 1, 1, 1, sc);
            sc.setSmoothScrolling(true);
            assertTrue(sc.getScrollY() > 0, "the grid scrolls at this size");
            w.filterField().setText("o");
            assertEquals(0, w.screenGrid().getParent().getScrollY(), "a new filter shows its results from the top");
            w.filterField().setText("");
        });
        // A real press on the second card, the way a person leaves a screen out.
        onEdt(() -> {
            com.codename1.ui.Component card = cardOf(w.getForm(), "Profile");
            assertTrue(card != null, "the Profile card is shown");
            int x = card.getAbsoluteX() + card.getWidth() / 2;
            int y = card.getAbsoluteY() + card.getHeight() / 2;
            w.getForm().pointerPressed(x, y);
            w.getForm().pointerReleased(x, y);
        });
        assertEquals(2, w.chosen().size(), "the pressed card is left out, and stays out");
        // Back to the first step and forward again rebuilds the page around the same filter
        // field; that once threw "already contained". Typing narrows the cards.
        onEdt(() -> {
            w.go(0);
            w.go(1);
            w.go(1);
        });
        onEdt(() -> {
            com.codename1.ui.TextField f = filterOf(w.getForm());
            f.setText("sett");
            assertTrue(cardOf(w.getForm(), "Settings") != null);
            assertTrue(cardOf(w.getForm(), "Login") == null, "filtered out");
            f.setText("");
        });
        assertTrue(!w.screens().get(1).chosen);
        // Every step rebuilt from every other: each rebuild re-adds components that live as
        // long as the wizard, the class of bug that threw twice.
        onEdt(() -> {
            for (int from = 0; from < 3; from++) {
                for (int to = 0; to < 3; to++) {
                    w.go(from);
                    w.go(to);
                }
            }
        });
        // A step already passed is a button back to it, pressed as a person would.
        onEdt(() -> {
            w.go(2);
            w.getForm().revalidate();
        });
        onEdt(() -> {
            com.codename1.ui.Component chip = buttonText(w.getForm(), "2  Screens");
            assertTrue(chip != null && chip.isEnabled(), "the passed step is a button");
            int x = chip.getAbsoluteX() + chip.getWidth() / 2;
            int y = chip.getAbsoluteY() + chip.getHeight() / 2;
            w.getForm().pointerPressed(x, y);
            w.getForm().pointerReleased(x, y);
        });
        assertEquals(1, w.step(), "pressing a passed step goes back to it");
        assertTrue(com.codename1.ui.plaf.UIManager.getInstance().getLookAndFeel().isInteractiveScroll(),
                "desktop scrollbars: a click on the track pages, the thumb drags");
        assertEquals(2, w.chosen().size(), "going back keeps the choice");
        Display.getInstance().callSeriallyAndWait(w::forward);
        assertEquals(2, w.step());
        Display.getInstance().callSeriallyAndWait(w::forward);
        Display.getInstance().callSeriallyAndWait(w::forward);
        waitFor(w);
        File pkg = new File(app, "src/main/java/com/acme/multi");
        String theme = new String(Files.readAllBytes(css.toPath()), StandardCharsets.UTF_8);
        for (String n : new String[]{"LoginForm", "SettingsForm"}) {
            assertTrue(new File(pkg, n + "Base.java").isFile(), n + " is written");
            assertTrue(theme.contains(n + ".css"), n + "'s stylesheet is imported once");
            assertEquals(theme.indexOf(n + ".css"), theme.lastIndexOf(n + ".css"));
        }
        assertTrue(!new File(pkg, "ProfileFormBase.java").exists(), "the screen left out is not written");
    }

    static com.codename1.ui.Component buttonText(com.codename1.ui.Container c, String text) {
        for (int i = 0; i < c.getComponentCount(); i++) {
            com.codename1.ui.Component k = c.getComponentAt(i);
            if (k instanceof com.codename1.ui.Button && text.equals(((com.codename1.ui.Button) k).getText())) {
                return k;
            }
            if (k instanceof com.codename1.ui.Container) {
                com.codename1.ui.Component f = buttonText((com.codename1.ui.Container) k, text);
                if (f != null) {
                    return f;
                }
            }
        }
        return null;
    }

    static com.codename1.ui.TextField filterOf(com.codename1.ui.Container c) {
        for (int i = 0; i < c.getComponentCount(); i++) {
            com.codename1.ui.Component k = c.getComponentAt(i);
            if (k instanceof com.codename1.ui.TextField && "Filter screens by name".equals(((com.codename1.ui.TextField) k).getHint())) {
                return (com.codename1.ui.TextField) k;
            }
            if (k instanceof com.codename1.ui.Container) {
                com.codename1.ui.TextField f = filterOf((com.codename1.ui.Container) k);
                if (f != null) {
                    return f;
                }
            }
        }
        return null;
    }

    static com.codename1.ui.Component cardOf(com.codename1.ui.Container c, String name) {
        for (int i = 0; i < c.getComponentCount(); i++) {
            com.codename1.ui.Component k = c.getComponentAt(i);
            if (k instanceof com.codename1.ui.Label && name.equals(((com.codename1.ui.Label) k).getText())
                    && "WizardCardName".equals(k.getUIID())) {
                com.codename1.ui.Component p = k;
                while (p != null && !"WizardCard".equals(p.getUIID()) && !"WizardCardOn".equals(p.getUIID())) {
                    p = p.getParent();
                }
                return p;
            }
            if (k instanceof com.codename1.ui.Container) {
                com.codename1.ui.Component f = cardOf((com.codename1.ui.Container) k, name);
                if (f != null) {
                    return f;
                }
            }
        }
        return null;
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
        onEdt(() -> {
            ImportWizard w = new ImportWizard(service, c, null);
            ref.set(w);
            w.start();
        });
        final ImportWizard w = ref.get();
        // Two frames of one screen: paired, so the wizard goes straight to the review.
        assertEquals(1, w.screens().size(), String.valueOf(service.call("frames", null)));
        assertEquals(2, w.screens().get(0).frames.size(), "the phone and tablet frames are one screen");
        assertEquals(2, w.step());
        assertEquals(2, service.getSession().variants.size());
        Display.getInstance().callSeriallyAndWait(() -> shot(w, "wizard-review.png"));
        // The form is laid out at its own screen width inside the scrolling stage: nothing runs
        // past the right edge (a scrolling parent once made every container take its preferred
        // width, so a long line pushed the whole form wider than the screen).
        onEdt(() -> {
            com.codename1.ui.Container root = w.workbench().liveView().getShown().root;
            assertTrue(root.getWidth() > 0, "the form is laid out");
            assertFitsWidth(root, root.getWidth());
        });
        // Every issue about an element says where it is, and the guide outlines it on both sides.
        for (Issue is : service.getSession().getIssues()) {
            if (is.nodeId != null) {
                assertTrue(is.bounds != null, "issue without bounds: " + is.message);
            }
        }
        onEdt(() -> {
            Workbench wb = w.workbench();
            Issue first = null;
            for (Issue is : wb.walk()) {
                if (is.nodeId != null && Workbench.find(service.getSession().primary().root, is.nodeId) != null) {
                    first = is;
                    break;
                }
            }
            assertTrue(first != null, "an element issue to walk to");
            wb.guideTo(first.id);
            assertEquals(first.nodeId, wb.selected());
            assertTrue(wb.designView().getMark() != null, "outlined on the design");
            assertTrue(wb.liveView().getMarked() != null, "outlined on the form");
            for (Issue is : wb.walk()) {
                if (is.nodeId != null && !"classify".equals(is.stage) && wb.alternatives(is).isEmpty()) {
                    org.junit.jupiter.api.Assertions.fail("no alternative offered for " + is.kind + ": " + is.message);
                }
            }
            int before = wb.walk().size();
            wb.acceptNotes();
            assertTrue(wb.walk().size() <= before);
        });
        Display.getInstance().callSeriallyAndWait(w::forward);
        assertEquals(3, w.step());
        Display.getInstance().callSeriallyAndWait(() -> shot(w, "wizard-write.png"));
        // Where the forms go follows the package; there is no directory to type.
        onEdt(() -> {
            assertTrue(w.intoText().replace('\\', '/').endsWith("src/main/java/com/acme/shop"), w.intoText());
            w.setPackage("com.acme.store.ui");
            assertTrue(w.intoText().replace('\\', '/').endsWith("src/main/java/com/acme/store/ui"), w.intoText());
            w.setPackage("com.acme.shop");
        });
        // Back to the review and forward again builds the write page a second time: its fields
        // are kept between the two and once threw "already contained in Container".
        Display.getInstance().callSeriallyAndWait(() -> w.go(2));
        assertEquals(2, w.step());
        Display.getInstance().callSeriallyAndWait(w::forward);
        assertEquals(3, w.step());
        Display.getInstance().callSeriallyAndWait(w::forward);
        waitFor(w);
        String cls = service.getSession().getCode().className;
        File pkg = new File(app, "src/main/java/com/acme/shop");
        assertTrue(new File(pkg, cls + "Base.java").isFile(), "the base class is written");
        assertTrue(new File(pkg, cls + ".java").isFile(), "the subclass is written");
        assertTrue(new String(Files.readAllBytes(css.toPath()), StandardCharsets.UTF_8).contains(cls + ".css"),
                "the form's stylesheet is imported from theme.css");
        // What was written compiles, passes its own test and paints the screen the review showed.
        GeneratedCompiles.check("wizard", service.getSession());
        Display.getInstance().callSeriallyAndWait(w::forward);
        assertTrue(finished.get(), "Close ends the wizard");
    }
}
