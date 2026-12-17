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
package com.codenameone.office;

import com.codename1.components.InteractionDialog;
import com.codename1.ui.Button;
import com.codename1.ui.CN;
import com.codename1.ui.Component;
import com.codename1.ui.Container;
import com.codename1.ui.Dialog;
import com.codename1.ui.Form;
import com.codename1.settings.SettingsPanel;
import com.codename1.spreadsheet.Sheet;
import com.codename1.spreadsheet.Workbook;
import com.codenameone.office.commands.CommandSet;
import com.codenameone.office.commands.Trouble;
import com.codenameone.office.crash.CrashBannerTour;
import com.codenameone.office.model.OfficeFile;
import com.codenameone.office.model.PartKind;
import com.codenameone.office.storage.CloudAccounts;
import com.codenameone.office.ui.CloudOnboarding;
import com.codenameone.office.ui.ConnectDrive;
import com.codenameone.office.ui.OfficePreferences;
import com.codenameone.office.ui.Tours;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.Iterator;
import java.util.List;

/// Every screen and dialog of the app, one after another, for `UiShots --tour`
/// (`scripts/initializr/.../skill/tools/DumpForm.java` has the contract). Each step
/// goes through the entry point a person uses -- the editor's command, the menu's
/// method -- and a step named null only closes what the last one opened.
///
/// ```
/// java UiShots.java com.codenameone.office.OfficeApp --tour com.codenameone.office.OfficeScreenTour \
///     --cp "target/classes:target/test-classes:$CP" ...
/// ```
public final class OfficeScreenTour implements Iterator<String> {
    // the export dialogs' save target in the tour: nothing is written
    private static final com.codenameone.office.edit.SlideExportDialog.Handler STUB_EXPORT =
            new com.codenameone.office.edit.SlideExportDialog.Handler() {
                @Override
                public void save(String ext, byte[] data) {
                }

                @Override
                public void plain(String ext) {
                }
            };
    private final List<Object[]> steps = new ArrayList<Object[]>();
    private int at;
    // a step that failed after next() returned; the next call reports it
    private Throwable failed;
    private String failedStep;
    private Form home;

    /// Lists the steps; the app is already running.
    public OfficeScreenTour() {
        step("home", () -> home = CN.getCurrentForm());
        step("connect-server", () -> app().connectToServer());
        close();
        step("sign-in", () -> app().signInToServer());
        close();
        step("connect-drive", () -> ConnectDrive.show(CloudAccounts.microsoft(), null));
        close();
        step("settings", () -> OfficePreferences.show(home));
        for (String s : new String[] {OfficePreferences.GENERAL, OfficePreferences.APPEARANCE,
            OfficePreferences.EDITING, OfficePreferences.ACCOUNTS, OfficePreferences.AI,
            OfficePreferences.PRIVACY, OfficePreferences.ADVANCED}) {
            final String section = s;
            step("settings-" + s.toLowerCase(java.util.Locale.ROOT), () -> section(section));
        }
        close();
        step("about", OfficeApp::about);
        // dismissing About without OK is the Notices button's way there
        step(null, OfficeScreenTour::dispose);
        step("notices", () -> { });
        close();
        step("trouble", () -> Trouble.show("Cannot open \"Budget.xlsx\"",
                new IOException("The file ended before its last part")));
        close();
        step("crash-banner", CrashBannerTour::show);
        step(null, CrashBannerTour::hide);

        editor("docs", OfficeScreenTour::document, true);
        editor("sheets", () -> sheet(), false);
        editor("slides", OfficeScreenTour::deck, false);
        step(null, () -> {
            com.codenameone.office.edit.PresenterTour.begin();
            command("slide.present");
        });
        step("slides-show", com.codenameone.office.edit.PresenterTour::audience);
        step("slides-presenter", com.codenameone.office.edit.PresenterTour::show);
        step(null, com.codenameone.office.edit.PresenterTour::exit);
        closeDoc();
        step("draw", () -> app().open(null, new OfficeFile(PartKind.DRAWING, "Floor plan")));
        // Draw has no insert.rect / insert.ellipse (shapes are drawn with its tools, and
        // CommandSet.run answers null for an id it lacks), so the shapes go in the model
        step("draw-shapes", () -> {
            com.codename1.art.ArtModel m = artEditor(CN.getCurrentForm()).getModel();
            com.codename1.art.ShapeNode r = com.codename1.art.ShapeNode.rect(120, 120, 360, 220, 12);
            r.fill(new com.codename1.art.SolidPaint(0xff4472c4));
            m.add(r);
            com.codename1.art.ShapeNode e = com.codename1.art.ShapeNode.ellipse(620, 300, 150, 110);
            e.fill(new com.codename1.art.SolidPaint(0xffed7d31));
            m.add(e);
        });
        // a drawing's shapes and tools are its Draw menu; it has no Insert
        menu("draw-insert", "Draw");
        closeDoc();
        step("home-after", () -> { });
    }

    // one editor's screens; `full` adds the dialogs every editor shares
    private void editor(String name, Runnable open, boolean full) {
        step(name, open);
        menu(name + "-insert", "Insert");
        step(name + "-find", () -> command("edit.find"));
        step(null, () -> {
            com.codenameone.office.ui.FindBar bar = find(CN.getCurrentForm(), com.codenameone.office.ui.FindBar.class);
            if (bar != null) {
                bar.close();
            }
        });
        // the export dialogs, over a stub save target: Next and Save write nowhere
        if ("docs".equals(name)) {
            step("docs-export-markdown", () -> com.codenameone.office.edit.MarkupExportWizard.run(
                    com.codenameone.office.edit.EditorTools.documentView(app().journeyEditor()),
                    com.codename1.wordprocessing.Document.Format.MARKDOWN, () -> { }));
            close();
        }
        if (full) {
            step(name + "-info", () -> command("file.info"));
            close();
            step(name + "-rename", () -> app().journeyShell().startRename());
            close();
            step(name + "-comments", () -> command("view.comments"));
            step(null, () -> command("view.comments"));
            step(name + "-print", () -> command("file.print"));
            close();
            step(name + "-share", () -> command("file.share"));
            close();
            step(name + "-assistant", () -> app().journeyAssistant());
            close();
            step(name + "-macros", () -> command("tools.macros"));
            step(null, OfficeScreenTour::closePanel);
            close();
            step(name + "-tour", () -> Tours.play(CN.getCurrentForm(), PartKind.DOCUMENT, null));
            close();
        }
        if ("slides".equals(name)) {
            // a deck's comments dock as a document's do; on a phone the panel takes the screen
            step("slides-comments", () -> command("view.comments"));
            step(null, OfficeScreenTour::closePanel);
            for (String tab : new String[] {"pdf", "movie", "images", "pptx"}) {
                final String t = tab;
                step("slides-export-" + t, () -> com.codenameone.office.edit.SlideExportDialog.show(
                        com.codenameone.office.edit.EditorTools.slideView(app().journeyEditor())
                                .getModel().getPresentation(), t, STUB_EXPORT));
                close();
            }
        }
        if (!"slides".equals(name)) {
            closeDoc();
        }
    }

    private void menu(String shot, final String section) {
        step(shot, () -> {
            // the toolbar's Insert where it shows one, else the same menu from the bar's
            // overflow, as a phone's toolbar has it
            if (button(CN.getCurrentForm(), section) != null) {
                press(section);
                return;
            }
            com.codenameone.office.commands.CommandBar bar = Tours.barOf(CN.getCurrentForm());
            if (bar == null) {
                throw new IllegalStateException("no command bar");
            }
            bar.showMenu(bar, section);
        });
        close();
    }

    private void closeDoc() {
        step(null, () -> {
            dispose();
            if (app().journeyCommands() != null) {
                app().journeyCommands().run("file.close", null);
            }
        });
        // a close that asks about unsaved changes is answered "Don't Save"
        step(null, OfficeScreenTour::dispose);
    }

    private void close() {
        step(null, () -> {
            dispose();
            Form f = CN.getCurrentForm();
            if (home != null && f != null && f != home && app().journeyCommands() == null) {
                home.showBack();
            }
        });
    }

    private void step(String name, Runnable action) {
        steps.add(new Object[] {name, action});
    }

    private static OfficeApp app() {
        return OfficeApp.journeyRunning();
    }

    // closes an open dialog, popover or menu the way Escape would
    private static void dispose() {
        Form f = CN.getCurrentForm();
        if (f instanceof Dialog) {
            ((Dialog) f).dispose();
            return;
        }
        if (f == null) {
            return;
        }
        List<InteractionDialog> open = new ArrayList<InteractionDialog>();
        collect(f.getFormLayeredPane(InteractionDialog.class, true), open);
        collect(f.getLayeredPane(InteractionDialog.class, true), open);
        for (InteractionDialog d : open) {
            d.dispose();
        }
        // a menu (the toolbar's Insert) closes on a click outside it; taking it off its
        // layer is the same to the screen
        Container menus = f.getLayeredPane(com.codenameone.office.commands.Popover.class, true);
        if (menus.getComponentCount() > 0) {
            menus.removeAll();
            f.revalidate();
        }
    }

    // closes the panel docked beside the document, as its Close button does
    private static void closePanel() {
        com.codenameone.office.ui.DockedPanel p = com.codenameone.office.ui.DockedPanel.current(CN.getCurrentForm());
        if (p != null) {
            p.close();
        }
    }

    private static void collect(Container c, List<InteractionDialog> out) {
        for (int i = 0; i < c.getComponentCount(); i++) {
            Component k = c.getComponentAt(i);
            if (k instanceof InteractionDialog) {
                out.add((InteractionDialog) k);
            } else if (k instanceof Container) {
                collect((Container) k, out);
            }
        }
    }

    private static com.codename1.art.ArtEditor artEditor(Component c) {
        if (c instanceof com.codename1.art.ArtEditor) {
            return (com.codename1.art.ArtEditor) c;
        }
        if (c instanceof Container) {
            Container k = (Container) c;
            for (int i = 0; i < k.getComponentCount(); i++) {
                com.codename1.art.ArtEditor a = artEditor(k.getComponentAt(i));
                if (a != null) {
                    return a;
                }
            }
        }
        return null;
    }

    private static void command(String id) {
        CommandSet c = app().journeyCommands();
        if (c == null) {
            throw new IllegalStateException("no editor is open for " + id);
        }
        c.run(id, null);
    }

    // the Settings section the person picks from the list or the window's tabs
    private static void section(String name) {
        SettingsPanel p = find(CN.getCurrentForm(), SettingsPanel.class);
        if (p == null) {
            throw new IllegalStateException("Settings is not open");
        }
        p.setSection(name);
    }

    // a click on the button labelled `text`, wherever it is on the screen
    private static void press(String text) {
        Button b = button(CN.getCurrentForm(), text);
        if (b == null) {
            throw new IllegalStateException("no " + text + " button");
        }
        b.pressed();
        b.released();
    }

    private static Button button(Container c, String text) {
        if (c == null) {
            return null;
        }
        for (int i = 0; i < c.getComponentCount(); i++) {
            Component k = c.getComponentAt(i);
            if (k instanceof Button && k.isVisible() && text.equals(((Button) k).getText())) {
                return (Button) k;
            }
            if (k instanceof Container) {
                Button b = button((Container) k, text);
                if (b != null) {
                    return b;
                }
            }
        }
        return null;
    }

    private static <T> T find(Container c, Class<T> type) {
        if (c == null) {
            return null;
        }
        if (type.isInstance(c)) {
            return type.cast(c);
        }
        for (int i = 0; i < c.getComponentCount(); i++) {
            Component k = c.getComponentAt(i);
            if (type.isInstance(k)) {
                return type.cast(k);
            }
            if (k instanceof Container) {
                T t = find((Container) k, type);
                if (t != null) {
                    return t;
                }
            }
        }
        return null;
    }

    private static void document() {
        try {
            InputStream in = OfficeScreenTour.class.getResourceAsStream("/journey-theme.docx");
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            byte[] buf = new byte[8192];
            for (int n = in.read(buf); n > 0; n = in.read(buf)) {
                out.write(buf, 0, n);
            }
            in.close();
            java.io.File f = new java.io.File("target/tour/Quarterly report.docx").getAbsoluteFile();
            f.getParentFile().mkdirs();
            java.nio.file.Files.write(f.toPath(), out.toByteArray());
            open(f.getAbsolutePath());
        } catch (IOException ex) {
            throw new IllegalStateException(ex);
        }
    }

    private static void deck() {
        try {
            open(KeyFixture.write("Launch plan.key", KeyFixture.bulletDeck()));
        } catch (IOException ex) {
            throw new IllegalStateException(ex);
        }
    }

    private static void open(String path) {
        String problem = app().openPath(path);
        if (problem != null) {
            throw new IllegalStateException(problem);
        }
    }

    private static void sheet() {
        Workbook book = new Workbook();
        Sheet s = book.addSheet("Budget");
        s.addRow("Item", "Q1", "Q2", "Q3");
        s.addRow("Rent", Double.valueOf(3000), Double.valueOf(3000), Double.valueOf(3100));
        s.addRow("Travel", Double.valueOf(850), Double.valueOf(1200), Double.valueOf(640));
        s.addRow("Equipment", Double.valueOf(400), Double.valueOf(150), Double.valueOf(900));
        s.addRow("Software", Double.valueOf(220), Double.valueOf(220), Double.valueOf(260));
        s.setCellFormula("A6", "\"Total\"");
        s.setCellFormula("B6", "SUM(B2:B5)");
        s.setCellFormula("C6", "SUM(C2:C5)");
        s.setCellFormula("D6", "SUM(D2:D5)");
        book.addSheet("Forecast").addRow("Month", "Revenue");
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        try {
            book.write(out, Workbook.Format.XLSX);
        } catch (IOException ex) {
            throw new IllegalStateException(ex);
        }
        OfficeFile file = new OfficeFile(PartKind.SHEET, "Team budget");
        file.setPartData("root", out.toByteArray());
        app().open(null, file);
    }

    @Override
    public boolean hasNext() {
        return at < steps.size() || failed != null;
    }

    @Override
    public String next() {
        if (failed != null) {
            Throwable t = failed;
            failed = null;
            throw new IllegalStateException("step " + failedStep + " failed: " + t, t);
        }
        final Object[] s = steps.get(at++);
        final Runnable action = (Runnable) s[1];
        // deferred: a step may open a modal dialog, which must not block the tour's caller
        CN.callSerially(() -> {
            try {
                action.run();
            } catch (RuntimeException ex) {
                failed = ex;
                failedStep = String.valueOf(s[0]);
            }
        });
        return (String) s[0];
    }
}
