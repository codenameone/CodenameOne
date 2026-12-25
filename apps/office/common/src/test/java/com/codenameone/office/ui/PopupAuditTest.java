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
package com.codenameone.office.ui;

import com.codename1.components.ToastBar;
import com.codename1.testing.junit.CodenameOneTest;
import com.codename1.ui.Button;
import com.codename1.ui.CN;
import com.codename1.ui.Component;
import com.codename1.ui.Container;
import com.codename1.ui.Dialog;
import com.codename1.ui.Display;
import com.codename1.ui.FontImage;
import com.codename1.ui.Form;
import com.codename1.ui.Image;
import com.codename1.ui.Label;
import com.codename1.ui.geom.Rectangle;
import com.codename1.ui.layouts.BorderLayout;
import com.codename1.ui.layouts.FlowLayout;
import com.codename1.ui.plaf.Border;
import com.codename1.ui.plaf.Style;
import com.codename1.ui.plaf.UIManager;
import com.codename1.ui.spinner.Picker;
import com.codename1.ui.util.Resources;
import com.codenameone.office.commands.Ask;
import com.codenameone.office.commands.CommandBar;
import com.codenameone.office.commands.CommandSet;
import com.codenameone.office.commands.OfficeCommand;
import com.codenameone.office.commands.ShortcutsDialog;
import com.codenameone.office.commands.UsageHelp;
import com.codenameone.office.model.PartKind;
import java.awt.image.BufferedImage;
import java.io.File;
import java.util.ArrayList;
import java.util.List;
import javax.imageio.ImageIO;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.assertTrue;

/// Every kind of popup the app shows -- message, confirmation, text prompt, choice list,
/// command dialog, anchored menu, toast, rename and title-path popovers, Get Info, the
/// shortcuts editor, command help, a string picker -- painted light and dark into `journey.out`
/// (`popup-audit`), and held to the same rules: no frame drawn inside the popup's own
/// frame, room between the edge and the content, and no text cut short.
@CodenameOneTest
public class PopupAuditTest {
    // how long a popup may take to come up before the audit says none did
    private static final long POPUP_WAIT_MS = 15000;
    private static int savedMode;

    @BeforeAll
    public static void installTheme() throws Exception {
        savedMode = Appearance.getMode();
        CN.callSeriallyAndWait(() -> {
            try {
                Resources nat = Resources.open("/AndroidMaterialTheme.res");
                UIManager.getInstance().setThemeProps(nat.getTheme(nat.getThemeResourceNames()[0]));
                Resources app = Resources.open("/theme.res");
                UIManager.getInstance().addThemeProps(app.getTheme(app.getThemeResourceNames()[0]));
            } catch (java.io.IOException ex) {
                throw new IllegalStateException(ex);
            }
        });
    }

    @AfterAll
    public static void restoreMode() throws Exception {
        CN.callSeriallyAndWait(() -> Appearance.setMode(savedMode));
    }

    @Test
    public void everyPopupKind() throws Exception {
        List<String> problems = new ArrayList<String>();
        for (boolean dark : new boolean[] {false, true}) {
            String mode = dark ? "dark" : "light";
            final Button[] anchor = new Button[1];
            CN.callSeriallyAndWait(() -> {
                Appearance.setMode(dark ? Appearance.DARK : Appearance.LIGHT);
                Form f = new Form("Document", new BorderLayout());
                anchor[0] = new Button("Calibri", "Tool");
                Container top = new Container(new FlowLayout(Component.CENTER));
                top.add(anchor[0]);
                f.add(BorderLayout.NORTH, top);
                f.add(BorderLayout.CENTER, new Label("Body text"));
                f.show();
            });
            Thread.sleep(300);
            shoot(problems, "tell-" + mode, () -> Ask.tell("Export", "The file was exported to Documents."));
            shoot(problems, "confirm-" + mode, () -> Ask.confirm("Delete", "Delete Budget.xlsx? This cannot be undone.", "Delete"));
            // a message of several lines: the text area measured itself before it had a width
            // and was cut off after the first
            shoot(problems, "confirm-long-" + mode, () -> Ask.confirm("Signed out of Quantum Office",
                    "The server no longer accepts this device's sign-in. Sign in again to keep your files"
                    + " in sync and edit with others. Documents you opened stay open, and nothing you"
                    + " typed is lost.", "Sign in"));
            shoot(problems, "value-" + mode, () -> Ask.value("Rename", "Name", "Quarterly report"));
            shoot(problems, "choose-" + mode, () -> Ask.choose(null, "Paper size",
                    new String[] {"Letter", "A4", "Legal"}, 1, new Runnable[] {() -> { }, () -> { }, () -> { }}));
            shoot(problems, "pick-" + mode, () -> Ask.pick("Unsaved changes", "Save the changes to Report.docx?",
                    new String[] {"Save", "Don't save"}));
            shoot(problems, "menu-" + mode, () -> Shell.popup(anchor[0], new String[] {"Arial", "Calibri", "Georgia"},
                    1, new Runnable[] {() -> { }, () -> { }, () -> { }}));
            shoot(problems, "toast-" + mode, () -> ToastBar.showMessage("Saved to Documents", '\uE2C7', 4000));
            final OfficeCommand undo = new OfficeCommand("edit.undo", "Home", "Undo", "Undo",
                    FontImage.MATERIAL_UNDO, a -> { });
            final CommandSet set = new CommandSet();
            set.add(undo);
            final Button rename = fresh(dark);
            shoot(problems, "rename-" + mode, () -> RenamePopover.show(rename, "Quarterly report", "Documents",
                    n -> { }));
            final Button title = fresh(dark);
            shoot(problems, "titlepath-" + mode, () -> {
                title.getComponentForm().setDocumentFile("/home/user/Documents/Reports/Quarterly report.docx");
                TitlePathMenu.show(title);
            });
            fresh(dark);
            List<String[]> rows = new ArrayList<String[]>();
            rows.add(new String[] {"Kind", "Document"});
            rows.add(new String[] {"Size", "48 KB"});
            rows.add(new String[] {"Where", "/home/user/Documents"});
            shoot(problems, "info-" + mode, () -> InfoPanel.show(PartKind.DOCUMENT, "Quarterly report.docx", rows,
                    "/home/user/Documents/Quarterly report.docx"));
            fresh(dark);
            shoot(problems, "shortcuts-" + mode, () -> ShortcutsDialog.show(set));
            fresh(dark);
            shoot(problems, "usagehelp-" + mode, () -> UsageHelp.show(undo, set));
            // the page's capture comes from the bundled guide; a page that cannot load it
            // painted an empty placeholder box
            final boolean[] shot = new boolean[1];
            CN.callSeriallyAndWait(() -> shot[0] = UsageHelp.loadShot(
                    com.codenameone.office.commands.UsageDocs.shotPath("doc-editor", dark, false), 400) != null);
            if (!shot[0]) {
                problems.add("usagehelp-" + mode + ": the bundled capture shots/doc-editor does not load");
            }
            final Button tipHost = fresh(dark);
            shoot(problems, "tooltip-" + mode, () -> {
                TipProbe probe = new TipProbe();
                com.codename1.ui.TooltipManager.enableTooltips(probe);
                probe.tip("Undo the last change (Ctrl+Z)", tipHost);
            });
            com.codename1.ui.TooltipManager.hideTooltip();
            for (PartKind kind : new PartKind[] {PartKind.DOCUMENT, PartKind.SHEET, PartKind.DECK, PartKind.DRAWING}) {
                final CommandBar[] bar = new CommandBar[1];
                CN.callSeriallyAndWait(() -> bar[0] = editorForm(kind, dark));
                Thread.sleep(400);
                shoot(problems, "menu-" + kind.name().toLowerCase() + "-" + mode, () -> bar[0].showMenu(
                        new Rectangle(CN.getDisplayWidth() / 3, CN.getDisplayHeight() / 4, 1, 20), "Insert"));
            }
            final Button pickerHost = fresh(dark);
            final Picker[] picker = new Picker[1];
            CN.callSeriallyAndWait(() -> {
                picker[0] = new Picker();
                picker[0].setType(Display.PICKER_TYPE_STRINGS);
                picker[0].setStrings("Open", "In progress", "Done");
                picker[0].setSelectedString("Open");
                Container parent = pickerHost.getParent();
                parent.add(picker[0]);
                parent.getComponentForm().revalidate();
            });
            shoot(problems, "picker-" + mode, () -> {
                picker[0].pressed();
                picker[0].released();
            });
            fresh(dark);
        }
        assertTrue(problems.isEmpty(), String.join("\n", problems));
    }

    // a new document form, so a popover left in the previous form's layered pane does not
    // show in the next shot; answers its toolbar button to anchor on
    private static Button fresh(boolean dark) throws Exception {
        final Button[] anchor = new Button[1];
        CN.callSeriallyAndWait(() -> {
            Appearance.setMode(dark ? Appearance.DARK : Appearance.LIGHT);
            Form f = new Form("Document", new BorderLayout());
            anchor[0] = new Button("Quarterly report", "Tool");
            Container top = new Container(new FlowLayout(Component.CENTER));
            top.add(anchor[0]);
            f.add(BorderLayout.NORTH, top);
            f.add(BorderLayout.CENTER, new Label("Body text"));
            f.show();
        });
        Thread.sleep(300);
        return anchor[0];
    }

    // what a tooltip manager shows, called directly rather than after a hover delay
    private static final class TipProbe extends com.codename1.ui.TooltipManager {
        void tip(String text, Component c) {
            showTooltip(text, c);
        }
    }

    // an editor of a kind with its tool strips, as the app lays one out; answers its bar
    private static CommandBar editorForm(PartKind kind, boolean dark) {
        try {
            Appearance.setMode(dark ? Appearance.DARK : Appearance.LIGHT);
            com.codenameone.office.edit.PartEditor ed = com.codenameone.office.edit.PartEditors.open(kind,
                    kind.empty());
            List<Component> built = new com.codenameone.office.edit.ToolStrips(ed).build(ed::undo, ed::redo,
                    i -> { });
            Form f = new Form("Office", new BorderLayout());
            Container top = new Container(com.codename1.ui.layouts.BoxLayout.y());
            CommandBar bar = null;
            for (Component c : built) {
                top.add(c);
                if (c instanceof CommandBar) {
                    bar = (CommandBar) c;
                }
            }
            f.add(BorderLayout.NORTH, top);
            f.add(BorderLayout.CENTER, ed.getComponent());
            Appearance.decorate(ed.getComponent());
            f.show();
            if (bar == null) {
                throw new IllegalStateException("no command bar for " + kind);
            }
            return bar;
        } catch (java.io.IOException ex) {
            throw new IllegalStateException(ex);
        }
    }

    // every component under a container, layered panes included
    private static void all(Container c, java.util.Set<Component> out) {
        for (Component k : c) {
            out.add(k);
            if (k instanceof Container) {
                all((Container) k, out);
            }
        }
    }

    // the popups a show added: new components whose parent was already there
    private static List<Component> added(Form f, java.util.Set<Component> before) {
        java.util.Set<Component> now = java.util.Collections.newSetFromMap(
                new java.util.IdentityHashMap<Component, Boolean>());
        all(f, now);
        List<Component> roots = new ArrayList<Component>();
        for (Component k : now) {
            if (!before.contains(k) && before.contains(k.getParent()) && !under(k, f.getContentPane())
                    && !under(k, f.getTitleArea())
                    // the page, which an editor lays out once it has a size; white by design
                    && !"DocumentView".equals(k.getUIID())) {
                roots.add(k);
            }
        }
        // a layer made for the popup covers the form; the popup is what is in it
        List<Component> out = new ArrayList<Component>();
        while (!roots.isEmpty()) {
            Component k = roots.remove(0);
            if (!k.isVisible() || k.getWidth() <= 0 || k.getHeight() <= 0 || "DocumentView".equals(k.getUIID())) {
                continue;
            }
            if (k instanceof Container && ((Container) k).getComponentCount() > 0
                    && k.getWidth() >= f.getWidth() * 9 / 10 && k.getHeight() >= f.getHeight() * 9 / 10) {
                for (Component c : (Container) k) {
                    roots.add(c);
                }
            } else {
                out.add(k);
            }
        }
        return out;
    }

    // whether a component is inside a container: what the form itself lays out, not a popup
    private static boolean under(Component k, Container c) {
        for (Component p = k; p != null; p = p.getParent()) {
            if (p == c) {
                return true;
            }
        }
        return false;
    }

    // mean luma, 0..255, of a rectangle of the screen
    private static int luma(int[] rgb, int sw, int x, int y, int w, int h) {
        long sum = 0;
        int n = 0;
        int sh = rgb.length / sw;
        for (int yy = Math.max(0, y); yy < Math.min(sh, y + h); yy += 2) {
            for (int xx = Math.max(0, x); xx < Math.min(sw, x + w); xx += 2) {
                int p = rgb[yy * sw + xx];
                sum += (((p >> 16) & 0xff) * 299 + ((p >> 8) & 0xff) * 587 + (p & 0xff) * 114) / 1000;
                n++;
            }
        }
        return n == 0 ? 0 : (int) (sum / n);
    }

    // a heading marker or an image reference painted as text: the page's Markdown was shown raw
    private static void rawMarkdown(List<String> problems, String name, Container c) {
        for (Component k : c) {
            String t = k instanceof Label ? ((Label) k).getText()
                    : k instanceof com.codename1.ui.TextArea ? ((com.codename1.ui.TextArea) k).getText()
                    : k instanceof com.codename1.components.SpanLabel ? ((com.codename1.components.SpanLabel) k).getText()
                    : null;
            if (t != null && (t.startsWith("# ") || t.indexOf("\n# ") >= 0 || t.indexOf("![") >= 0
                    || t.indexOf("\n- ") >= 0)) {
                problems.add(name + ": raw Markdown shown as text: " + t.substring(0, Math.min(40, t.length())));
            }
            if (k instanceof Container) {
                rawMarkdown(problems, name, (Container) k);
            }
        }
    }

    private static void shoot(List<String> problems, String name, Runnable show) throws Exception {
        final Form before = Display.getInstance().getCurrent();
        final java.util.Set<Component> had = java.util.Collections.newSetFromMap(
                new java.util.IdentityHashMap<Component, Boolean>());
        CN.callSeriallyAndWait(() -> {
            had.add(before);
            all(before, had);
        });
        CN.callSerially(show);
        // Waits for the popup to be up rather than for a fixed time: usage help reads a
        // bundled capture and renders its page before it opens, and on a loaded machine that
        // ran past a fixed 900ms, so the check found no popup that was still on its way. A
        // toast is not looked for -- whether one is found is not what its check is about.
        long deadline = System.currentTimeMillis() + POPUP_WAIT_MS;
        while (!name.startsWith("toast-") && System.currentTimeMillis() < deadline) {
            final boolean[] up = new boolean[1];
            CN.callSeriallyAndWait(() -> {
                Form cur = Display.getInstance().getCurrent();
                up[0] = cur instanceof Dialog && cur != before
                        || cur == before && !added(cur, had).isEmpty();
            });
            if (up[0]) {
                break;
            }
            Thread.sleep(100);
        }
        // the opening transition runs on after the popup is in place
        Thread.sleep(900);
        CN.callSeriallyAndWait(() -> {
            Form cur = Display.getInstance().getCurrent();
            if (cur instanceof Dialog && cur != before) {
                Dialog d = (Dialog) cur;
                Container cp = d.getContentPane();
                Border b = cp.getStyle().getBorder();
                if (b != null && !b.isEmptyBorder() && (b.isBackgroundPainter() || b.getThickness() > 0)) {
                    problems.add(name + ": " + cp.getUIID() + " draws a frame inside the popup");
                }
                Style ds = d.getDialogStyle();
                // Get Info is a sheet whose header band is meant to bleed to the frame; its
                // sections carry their own insets
                if (!name.startsWith("info-") && (ds.getPaddingTop() + cp.getStyle().getPaddingTop() == 0
                        || ds.getPaddingLeft(false) + cp.getStyle().getPaddingLeft(false) == 0)) {
                    problems.add(name + ": the content touches the popup's edge");
                }
                truncated(problems, name, d);
            }
            Image screen = Image.createImage(Display.getInstance().getDisplayWidth(),
                    Display.getInstance().getDisplayHeight(), 0xff000000);
            cur.paintComponent(screen.getGraphics(), true);
            save(name, screen);
            List<Component> popups = new ArrayList<Component>();
            if (cur instanceof Dialog && cur != before) {
                popups.add(((Dialog) cur).getDialogComponent());
            } else if (cur == before) {
                popups.addAll(added(cur, had));
                for (Component p : popups) {
                    if (p instanceof Container) {
                        truncated(problems, name, (Container) p);
                    }
                }
            }
            if (popups.isEmpty() && !name.startsWith("toast-")) {
                problems.add(name + ": no popup came up");
            }
            int[] px = screen.getRGB();
            for (Component p : popups) {
                if (p instanceof Container) {
                    rawMarkdown(problems, name, (Container) p);
                }
                // a dark mode popup is dark: a light sheet over the dark window is a style the
                // theme never gave a dark variant
                // its top band, where the title or the first rows sit, not a picture lower down
                int l = luma(px, screen.getWidth(), p.getAbsoluteX(), p.getAbsoluteY(), p.getWidth(),
                        Math.min(p.getHeight(), CN.convertToPixels(8)));
                if (name.endsWith("-dark") && l > 110) {
                    problems.add(name + ": " + p.getUIID() + " is light in dark mode (mean luma " + l + ")");
                }
            }
            if (cur instanceof Dialog && cur != before) {
                ((Dialog) cur).dispose();
            }
        });
        Thread.sleep(400);
    }

    private static void truncated(List<String> problems, String name, Container c) {
        for (Component k : c) {
            if (k instanceof Label && k.isVisible() && cut((Label) k)) {
                problems.add(name + ": \"" + ((Label) k).getText() + "\" is cut short");
            }
            if (k instanceof com.codename1.ui.TextArea && k.isVisible()) {
                com.codename1.ui.TextArea t = (com.codename1.ui.TextArea) k;
                Style ts = t.getStyle();
                int need = t.getLines() * (ts.getFont().getHeight() + t.getRowsGap()) + ts.getVerticalPadding();
                if (t.getHeight() > 0 && need > t.getHeight() + 1) {
                    problems.add(name + ": \"" + t.getText() + "\" shows " + t.getHeight() + "px of the "
                            + need + "px its " + t.getLines() + " lines need");
                }
            }
            if (k instanceof Container) {
                truncated(problems, name, (Container) k);
            }
        }
    }

    private static boolean cut(Label l) {
        String t = l.getText();
        if (t == null || t.length() == 0 || l.getWidth() <= 0) {
            return false;
        }
        Style s = l.getStyle();
        int need = s.getFont().stringWidth(t) + s.getHorizontalPadding()
                + (l.getIcon() != null && l.getTextPosition() != Label.TOP && l.getTextPosition() != Label.BOTTOM
                        ? l.getIcon().getWidth() + l.getGap() : 0);
        return need > l.getWidth() + 1;
    }

    private static void save(String name, Image img) {
        try {
            File out = new File(System.getProperty("journey.out", "target/screens"), "popup-audit");
            out.mkdirs();
            int w = img.getWidth();
            int h = img.getHeight();
            BufferedImage bi = new BufferedImage(w, h, BufferedImage.TYPE_INT_ARGB);
            bi.setRGB(0, 0, w, h, img.getRGB(), 0, w);
            ImageIO.write(bi, "png", new File(out, name + ".png"));
        } catch (java.io.IOException e) {
            throw new IllegalStateException(e);
        }
    }
}
