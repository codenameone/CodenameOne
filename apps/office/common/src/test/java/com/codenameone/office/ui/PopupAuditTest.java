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
import com.codename1.ui.layouts.BorderLayout;
import com.codename1.ui.layouts.FlowLayout;
import com.codename1.ui.plaf.Border;
import com.codename1.ui.plaf.Style;
import com.codename1.ui.plaf.UIManager;
import com.codename1.ui.spinner.Picker;
import com.codename1.ui.util.Resources;
import com.codenameone.office.commands.Ask;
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

    private static void shoot(List<String> problems, String name, Runnable show) throws Exception {
        final Form before = Display.getInstance().getCurrent();
        CN.callSerially(show);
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
                + (l.getIcon() != null ? l.getIcon().getWidth() + l.getGap() : 0);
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
