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
package com.codenameone.office.edit;

import com.codename1.io.Preferences;
import com.codename1.testing.junit.CodenameOneTest;
import com.codename1.ui.Button;
import com.codename1.ui.Component;
import com.codename1.ui.Container;
import com.codename1.ui.Display;
import com.codename1.ui.Form;
import com.codename1.ui.Image;
import com.codename1.ui.layouts.BorderLayout;
import com.codenameone.office.commands.CommandBar;
import com.codenameone.office.commands.CommandSet;
import com.codenameone.office.commands.OfficeCommand;
import com.codenameone.office.commands.Popover;
import com.codenameone.office.model.PartKind;
import com.codenameone.office.ui.EditorShell;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/// The editors' toolbars as Keynote, Pages and Numbers lay theirs out: Format, Animate and
/// Document pinned at the right edge, never clipped, and what does not fit collapsed into a
/// ">>" menu instead of running off the window.
@CodenameOneTest
public class ToolbarLayoutTest {
    private Form form;
    private CommandBar bar;
    private CommandSet set;

    private void open(PartKind kind, int width) throws Exception {
        com.codenameone.office.ui.OfficeScreensTest.installTheme();
        Preferences.delete(CommandBar.PREF_ICON_ONLY);
        Preferences.set("office.deck.inspector", "");
        PartEditor ed = PartEditors.open(kind, kind.empty());
        ToolStrips s = new ToolStrips(ed);
        List<Component> tools = s.build(ed::undo, ed::redo, k -> { });
        set = s.getCommands();
        bar = (CommandBar) tools.get(0);
        form = new Form("tb", new BorderLayout());
        new EditorShell(form, kind, "Toolbar", ed.getComponent(), tools, EditorShell.embedded(() -> { }));
        form.show();
        settle();
        form.setWidth(width);
        form.setHeight(800);
        form.revalidate();
        settle();
    }

    private static void settle() {
        Display.getInstance().callSeriallyAndWait(() -> { });
    }

    // the component with that name, shown or not
    private static Component named(Container c, String name) {
        for (Component k : c) {
            if (name.equals(k.getName())) {
                return k;
            }
            if (k instanceof Container) {
                Component f = named((Container) k, name);
                if (f != null) {
                    return f;
                }
            }
        }
        return null;
    }

    private static Component find(Container c, String name) {
        for (Component k : c) {
            if (name.equals(k.getName()) && k.isVisible() && k.getWidth() > 0) {
                return k;
            }
            if (k instanceof Container) {
                Component f = find((Container) k, name);
                if (f != null) {
                    return f;
                }
            }
        }
        return null;
    }

    // whether a component shows whole: inside the bar and inside every container between,
    // so a tool a scrolling row cuts off at its edge counts as clipped
    private boolean whole(Component c) {
        int x = c.getAbsoluteX();
        for (Component k = c.getParent(); k != null; k = k.getParent()) {
            int kx = k.getAbsoluteX();
            if (x < kx || x + c.getWidth() > kx + k.getWidth()) {
                return false;
            }
            if (k == bar) {
                return true;
            }
        }
        return true;
    }

    private void assertWhole(String name) {
        Component c = find(bar, name);
        assertNotNull(c, name + " is on the bar at " + bar.getWidth() + "px");
        assertTrue(whole(c), name + " is not clipped: x=" + (c.getAbsoluteX() - bar.getAbsoluteX()) + " w="
                + c.getWidth() + " bar=" + bar.getWidth());
    }

    // every tool shown on the bar lies inside it: nothing is cut off at the edge
    private void assertNothingClipped(Container c) {
        for (Component k : c) {
            if (!k.isVisible() || k.getWidth() <= 0) {
                continue;
            }
            if (k instanceof Button) {
                assertTrue(whole(k), k.getName() + " is clipped at x=" + (k.getAbsoluteX() - bar.getAbsoluteX())
                        + " w=" + k.getWidth() + " bar=" + bar.getWidth());
            } else if (k instanceof Container) {
                assertNothingClipped((Container) k);
            }
        }
    }

    @Test
    public void formatAnimateAndDocumentAreWholeAt1000() throws Exception {
        open(PartKind.DECK, 1000);
        shot("deck-1000");
        assertWhole("view.format");
        assertWhole("view.animate");
        assertWhole("view.document");
        assertWhole("slide.present");
        assertWhole("slide.new");
        assertWhole("commands.search");
        assertNothingClipped(bar);
        assertTrue(set.search("undo").size() > 0, "undo is still found by command search");
        OfficeCommand front = set.get("arrange.front");
        assertNotNull(front, "Bring to front is still a command");
    }

    @Test
    public void wideDeckShowsEverythingWithNoOverflow() throws Exception {
        open(PartKind.DECK, 1440);
        shot("deck-1440");
        assertWhole("view.format");
        assertWhole("insert.textBox");
        assertWhole("insert.table");
        assertWhole("insert.chart");
        assertNothingClipped(bar);
    }

    @Test
    public void whatDoesNotFitGoesIntoTheOverflowMenu() throws Exception {
        open(PartKind.DECK, 640);
        shot("deck-640");
        assertWhole("view.format");
        assertWhole("view.document");
        Component more = find(bar, "commands.overflow");
        assertNotNull(more, "a narrow bar shows the >> overflow menu");
        assertNothingClipped(bar);
        assertTrue(find(bar, "insert.chart") == null, "Chart collapsed off the bar at 640px");
        ((Button) more).pressed();
        ((Button) more).released();
        settle();
        Container lp = form.getLayeredPane(Popover.class, true);
        assertNotNull(find(lp, "insert.chart"), "the overflow menu holds the collapsed Chart");
        shot("deck-640-overflow");
    }

    // On a phone the Sheets bar showed Undo and no Redo: Format, Organize and Sheet are pinned
    // at the right, and the room left held Undo and the >> menu alone. Undo and Redo are a
    // pair; when the bar cannot hold them beside the pinned entries, those go into >>.
    // On a phone the Sheets bar showed Undo and no Redo: Format, Organize and Sheet are pinned
    // at the right, and the room left held Undo and the >> menu alone. Undo and Redo are a
    // pair; when the bar cannot hold them beside the pinned entries, those go into >>.
    @Test
    public void aPhoneWideBarKeepsUndoAndRedo() throws Exception {
        com.codenameone.office.ui.OfficeScreensTest.installTheme();
        Preferences.delete(CommandBar.PREF_ICON_ONLY);
        set = new CommandSet();
        java.util.List<OfficeCommand> lead = new java.util.ArrayList<OfficeCommand>();
        lead.add(set.add(new OfficeCommand("edit.undo", "Home", "Undo", "Undo",
                com.codename1.ui.FontImage.MATERIAL_UNDO, a -> { })));
        lead.add(set.add(new OfficeCommand("edit.redo", "Home", "Undo", "Redo",
                com.codename1.ui.FontImage.MATERIAL_REDO, a -> { })));
        set.add(new OfficeCommand("cell.bold", "Home", "Font", "Bold", com.codename1.ui.FontImage.MATERIAL_FORMAT_BOLD,
                a -> { }));
        // the three panels Numbers pins at the right, as the Sheets bar has them
        String[] pinned = {"view.format", "view.organize", "view.sheet"};
        for (String id : pinned) {
            set.add(new OfficeCommand(id, "View", "Panels", id.substring(5),
                    com.codename1.ui.FontImage.MATERIAL_TUNE, a -> { }));
        }
        bar = new CommandBar(set, lead, new String[]{"cell.bold"}, new String[0], pinned,
                new java.util.ArrayList<String>(), java.util.Arrays.asList("Home"));
        form = new Form("tb", new BorderLayout());
        form.add(BorderLayout.NORTH, bar);
        form.show();
        settle();
        form.setWidth(390);
        form.setHeight(800);
        form.revalidate();
        settle();
        shot("bar-390");
        assertWhole("edit.undo");
        assertWhole("edit.redo");
        assertNothingClipped(bar);
        Component more = find(bar, "commands.overflow");
        assertNotNull(more, "the >> menu shows");
        assertTrue(find(bar, "view.format") == null, "Format left the bar");
        ((Button) more).pressed();
        ((Button) more).released();
        settle();
        Container lp = form.getLayeredPane(Popover.class, true);
        assertNotNull(find(lp, "view.format"), "and the >> menu holds it");
        form.setWidth(1000);
        form.revalidate();
        settle();
        assertWhole("view.format");
        assertWhole("edit.redo");
    }

    // A long name on a phone was cut off mid-letter, with nothing to say there was more.
    @Test
    public void aLongTitleThatDoesNotFitEndsInAnEllipsis() throws Exception {
        com.codenameone.office.ui.OfficeScreensTest.installTheme();
        PartEditor ed = PartEditors.open(PartKind.SHEET, PartKind.SHEET.empty());
        ToolStrips s = new ToolStrips(ed);
        List<Component> tools = s.build(ed::undo, ed::redo, k -> { });
        form = new Form("tb", new BorderLayout());
        new EditorShell(form, PartKind.SHEET, "Quarterly budget forecast for the northern region 2027",
                ed.getComponent(), tools, new com.codenameone.office.ui.AppearanceToggleTest.EditorHost());
        form.show();
        settle();
        // a phone puts the name beside the tile, a window centres it; both cut it the same way
        Component t = named(form.getContentPane(), "docTitle");
        if (t == null) {
            t = named(form.getTitleArea(), "docTitle");
        }
        assertNotNull(t, "the title is on the bar");
        assertTrue(((com.codename1.ui.Label) t).isEndsWith3Points(), "a name with no room ends in ... where it is cut");
    }

    @Test
    public void otherEditorsPinTheirPanelsRightAndNeverClip() throws Exception {
        PartKind[] kinds = {PartKind.DOCUMENT, PartKind.SHEET, PartKind.DRAWING};
        for (PartKind k : kinds) {
            open(k, 1000);
            shot(k.getLabel() + "-1000");
            assertWhole("commands.search");
            assertNothingClipped(bar);
            assertFalse(bar.getWidth() > 1000, "the bar fits the window");
        }
        open(PartKind.DOCUMENT, 1440);
        shot("Document-1440");
    }

    private void shot(String name) throws Exception {
        String dir = System.getProperty("journey.out");
        if (dir == null) {
            return;
        }
        int w = form.getWidth();
        int h = form.getHeight();
        Image img = Image.createImage(w, h, 0xffffffff);
        form.paintComponent(img.getGraphics(), true);
        int[] px = img.getRGB();
        java.awt.image.BufferedImage b = new java.awt.image.BufferedImage(w, h,
                java.awt.image.BufferedImage.TYPE_INT_ARGB);
        b.setRGB(0, 0, w, h, px, 0, w);
        javax.imageio.ImageIO.write(b, "png", new java.io.File(dir, name + ".png"));
    }
}
