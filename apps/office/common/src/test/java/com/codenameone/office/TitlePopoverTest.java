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

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.codename1.impl.javase.JavaSEPort;
import com.codename1.testing.junit.CodenameOneTest;
import com.codename1.ui.Button;
import com.codename1.ui.Component;
import com.codename1.ui.Dialog;
import com.codename1.ui.Display;
import com.codename1.ui.Form;
import com.codename1.ui.Label;
import com.codename1.ui.TextField;
import com.codename1.ui.events.PointerEvent;
import com.codenameone.office.model.OfficeFile;
import com.codenameone.office.model.PartKind;
import com.codenameone.office.ui.AppMenus;
import com.codenameone.office.ui.OfficeScreensTest;
import com.codenameone.office.ui.TitlePathMenu;
import java.io.File;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

/// The document's name in a Mac window's title bar (`desktop.titleBar=custom`), clicked as
/// Shai clicked it on a deck opened from Finder: the rename popover opens on the editor and
/// never takes the window to another form, Escape, Return and a click outside end it, and a
/// Command-click or a right click lists the folders the file is in. Every gesture goes in
/// through `Display`, as the port delivers it.
@CodenameOneTest
public class TitlePopoverTest {
    private static OfficeApp app;
    private static String savedMode;
    private static String keyFile;
    private static Form editor;
    private final List<String> revealed = new ArrayList<String>();
    private TitlePathMenu.Reveal savedReveal;

    @BeforeAll
    public static void start() throws Exception {
        savedMode = System.getProperty("codename1.arg.desktop.titleBar");
        System.setProperty("codename1.arg.desktop.titleBar", "custom");
        OfficeScreensTest.installTheme();
        // a cold launch with a deck, as a double click in Finder starts the app
        keyFile = KeyFixture.write("Title Talk.key", KeyFixture.deck("Title Talk"));
        UserInput.onEdt(() -> {
            com.codename1.ui.CN.setProperty("AppArg", keyFile);
            app = new OfficeApp();
            app.init(null);
            app.start();
        });
        UserInput.settle();
        editor = Display.getInstance().getCurrent();
    }

    @AfterAll
    public static void restore() throws Exception {
        if (savedMode == null) {
            System.clearProperty("codename1.arg.desktop.titleBar");
        } else {
            System.setProperty("codename1.arg.desktop.titleBar", savedMode);
        }
        UserInput.onEdt(() -> com.codename1.ui.Toolbar.setGlobalToolbar(false));
        OfficeScreensTest.restoreMode();
    }

    @BeforeEach
    public void recordReveals() {
        savedReveal = TitlePathMenu.setReveal(revealed::add);
    }

    @AfterEach
    public void closeEverything() {
        TitlePathMenu.setReveal(savedReveal);
        JavaSEPort.instance.resetPointerEventMetadata();
        for (int i = 0; i < 3 && (byName("renamePopover") != null || byName("titlePathMenu") != null); i++) {
            UserInput.key(27);
        }
    }

    private static Component title() {
        Component c = UserInput.byUiid("DocTitle");
        assertNotNull(c, "the name is in the title bar: " + UserInput.shown());
        return c;
    }

    private static Component byName(String name) {
        for (Component c : UserInput.shown()) {
            if (name.equals(c.getName())) {
                return c;
            }
        }
        return null;
    }

    private static void clickTitle() {
        int[] p = UserInput.centre(title());
        UserInput.click(p[0], p[1]);
    }

    private static void assertEditorStays(String when) {
        Form now = Display.getInstance().getCurrent();
        assertFalse(now instanceof Dialog, when + ": no dialog form takes the window");
        assertSame(editor, now, when + ": the editor stays the shown form, not the file list");
        assertNotNull(AppMenus.of(now), when + ": with its menus");
    }

    private static String nameShown() {
        return ((Label) title()).getText();
    }

    @Test
    public void theDeckOpenedInTheTitleBarMode() {
        UserInput.onEdt(() -> assertTrue(editor.getToolbar().isWindowTitleBar(), "the toolbar is the title bar"));
        assertEquals("Title Talk", nameShown());
    }

    @Test
    public void aClickOnTheTitleOpensThePopoverOnTheEditor() {
        clickTitle();
        Component field = byName("renameField");
        assertNotNull(field, "a click on the name opens the rename popover");
        assertEditorStays("with the popover open");
        assertNotNull(byName("renameWhere"), "the popover says where the file is");
        // the name can be selected and copied: the field is the focused, edited one, the whole
        // name selected, so Edit > Copy (Command-C) is enabled and copies it
        UserInput.sleep(300);
        UserInput.onEdt(() -> {
            TextField f = (TextField) field;
            assertSame(f, editor.getFocused(), "the name's field has the keyboard");
            assertTrue(f.isEditing(), "and is being edited");
            assertEquals("Title Talk", f.getSelectedText(), "with the whole name selected");
            assertTrue(AppMenus.editingText(), "so Edit > Copy acts on the field");
        });
    }

    // the editor's form as painted, beside the other journey pictures
    private static void shot(String name) {
        String dir = System.getProperty("journey.out");
        if (dir == null) {
            return;
        }
        File out = new File(new File(dir).getParentFile(), "ui3");
        out.mkdirs();
        final Form f = Display.getInstance().getCurrent();
        final int[][] px = new int[1][];
        final int w = f.getWidth();
        final int h = f.getHeight();
        UserInput.onEdt(() -> {
            com.codename1.ui.Image img = com.codename1.ui.Image.createImage(w, h, 0xffffffff);
            f.paintComponent(img.getGraphics(), true);
            px[0] = img.getRGB();
        });
        java.awt.image.BufferedImage b = new java.awt.image.BufferedImage(w, h,
                java.awt.image.BufferedImage.TYPE_INT_ARGB);
        b.setRGB(0, 0, w, h, px[0], 0, w);
        try {
            javax.imageio.ImageIO.write(b, "png", new File(out, name + ".png"));
        } catch (java.io.IOException e) {
            throw new RuntimeException(e);
        }
    }

    @Test
    public void theNameOpensFilledInEvenWhenTheTitleTextIsEmpty() {
        clickTitle();
        Component field = byName("renameField");
        assertNotNull(field, "the popover is open");
        UserInput.sleep(300);
        UserInput.onEdt(() -> assertEquals("Title Talk", ((TextField) field).getText(), "the name is filled in"));
        shot("rename-popover");
        UserInput.key(27);
        // a title whose text the window took (a native title) still opens with the name
        final Button t = (Button) title();
        UserInput.onEdt(() -> t.setText(""));
        try {
            clickTitle();
            Component f2 = byName("renameField");
            assertNotNull(f2, "the popover is open");
            UserInput.sleep(300);
            UserInput.onEdt(() -> assertEquals("Title Talk", ((TextField) f2).getText(),
                    "the name comes from the file, not the title's text"));
        } finally {
            UserInput.key(27);
            UserInput.onEdt(() -> {
                t.setText("Title Talk");
                editor.revalidate();
            });
            UserInput.settle();
        }
    }

    @Test
    public void choosingAFolderMovesTheFileKeepingItsName() throws Exception {
        // a deck without a movie: one whose movie streams from its file stays where it is
        String path = KeyFixture.write("Mover.key", KeyFixture.bulletDeck());
        File src = new File(path.substring(7));
        File dest = new File(src.getParentFile(), "moved-into-" + System.nanoTime());
        assertTrue(dest.mkdirs());
        // the folder is a recent one, as a folder a file was moved into before is
        UserInput.onEdt(() -> com.codenameone.office.ui.RenamePopover.rememberFolder("file://" + dest.getAbsolutePath()));
        final String[] problem = new String[1];
        UserInput.onEdt(() -> problem[0] = app.openPath(path));
        UserInput.settle();
        assertNull(problem[0], "the deck opens");
        Form mover = Display.getInstance().getCurrent();
        try {
            final String name = nameShown();
            clickTitle();
            Component where = byName("renameWhere");
            assertTrue(where instanceof Button, "Where is a folder pop-up");
            assertEquals(src.getParentFile().getName(), ((Button) where).getText(), "naming the file's folder");
            assertNotNull(((Button) where).getIcon(), "with a folder icon");
            int[] p = UserInput.centre(where);
            UserInput.click(p[0], p[1]);
            assertTrue(com.codenameone.office.ui.RenamePopover.isWhereMenuShowing(mover), "it lists folders");
            assertNotNull(byName("renameFolderOther"), "and Other...");
            shot("rename-where-menu");
            Button target = null;
            for (int i = 0; byName("renameFolder" + i) != null; i++) {
                Button b = (Button) byName("renameFolder" + i);
                if (dest.getName().equals(b.getText())) {
                    target = b;
                }
            }
            assertNotNull(target, "the recent folder is offered");
            assertEquals(src.getParentFile().getName(), ((Button) byName("renameFolder0")).getText(),
                    "after the folder the file is in");
            p = UserInput.centre(target);
            UserInput.click(p[0], p[1]);
            UserInput.settle();
            File moved = new File(dest, src.getName());
            assertTrue(moved.exists(), "the file is in the chosen folder: " + moved);
            assertFalse(src.exists(), "and no longer where it was");
            assertEquals(name, nameShown(), "under the same name");
            assertEquals(dest.getName(), ((Button) byName("renameWhere")).getText(), "Where names the new folder");
            UserInput.onEdt(() -> assertEquals("file://" + moved.getAbsolutePath(), mover.getDocumentFile(),
                    "the window's file follows it"));
        } finally {
            UserInput.key(27);
            UserInput.onEdt(() -> editor.showBack());
            UserInput.settle();
        }
    }

    @Test
    public void theFolderMenuUsesMacMenuMetrics() {
        JavaSEPort.instance.setPointerEventMetadata(PointerEvent.BUTTON_PRIMARY, PointerEvent.MASK_PRIMARY,
                PointerEvent.TYPE_MOUSE, 1f, 0, 0, 0, PointerEvent.MODIFIER_META, false);
        clickTitle();
        JavaSEPort.instance.resetPointerEventMetadata();
        Button folder = (Button) byName("pathMenu1");
        assertNotNull(folder, "the folder menu is open");
        int size = com.codenameone.office.ui.FolderIcons.menuIconSize();
        assertEquals(size, folder.getIcon().getWidth(), "a 16 point icon");
        assertEquals(size, folder.getIcon().getHeight());
        assertEquals(TitlePathMenu.gap(), folder.getGap(), "7 points between the icon and the name");
        int rowPts = Math.round(folder.getHeight() * 72f / 25.4f / Display.getInstance().convertToPixels(1f));
        assertTrue(rowPts >= 20 && rowPts <= 26, "a menu row is about 22 points: " + rowPts);
        // the drawn folder is blue, as Finder's is
        int[] rgb = com.codenameone.office.ui.FolderIcons.drawnFolder(32).getRGB();
        int c = rgb[32 * 24 + 16];
        assertTrue((c & 0xff) > 0xc0 && ((c >> 16) & 0xff) < 0xa0, "the drawn folder is macOS blue: "
                + Integer.toHexString(c));
        shot("title-path-menu");
        UserInput.key(27);
    }

    @Test
    public void escapeClosesThePopoverAndRenamesNothing() {
        clickTitle();
        final Component field = byName("renameField");
        assertNotNull(field, "the popover is open");
        UserInput.onEdt(() -> ((TextField) field).setText("Not this"));
        UserInput.key(27);
        assertNull(byName("renamePopover"), "Escape closes the popover");
        assertEditorStays("after Escape");
        assertEquals("Title Talk", nameShown(), "and renames nothing");
    }

    // A click outside closes the popover, so nothing under it can be reached: a screen reader
    // reads the popover alone. The title bar and the slide stayed in the tree, and a swipe past
    // the popover's last field walked into the editor it covered.
    @Test
    public void aScreenReaderReadsTheOpenPopoverAlone() {
        clickTitle();
        final Component popover = byName("renamePopover");
        assertNotNull(popover, "the popover is open");
        final Component field = byName("renameField");
        UserInput.onEdt(() -> {
            com.codename1.ui.accessibility.AccessibilityTreeSnapshot tree =
                    com.codename1.ui.accessibility.AccessibilityInspector.snapshot(editor);
            boolean named = false;
            for (com.codename1.ui.accessibility.AccessibilityNodeSnapshot n : tree.getNodes().values()) {
                Component c = n.getComponent();
                if (c == null || c == editor) {
                    continue;
                }
                assertTrue(inside(c, popover), "only the popover is read, not " + n.getLabel());
                named |= c == field;
            }
            assertTrue(named, "the name's field is read");
        });
    }

    private static boolean inside(Component c, Component ancestor) {
        for (Component p = c; p != null; p = p.getParent()) {
            if (p == ancestor) {
                return true;
            }
        }
        return false;
    }

    @Test
    public void aClickOutsideClosesThePopover() {
        clickTitle();
        assertNotNull(byName("renamePopover"), "the popover is open");
        UserInput.click(editor.getWidth() / 2, editor.getHeight() * 3 / 4);
        assertNull(byName("renamePopover"), "a click on the slide closes the popover");
        assertEditorStays("after a click outside");
        assertEquals("Title Talk", nameShown(), "and renames nothing");
    }

    @Test
    public void aSecondClickOnTheTitleClosesThePopover() {
        clickTitle();
        assertNotNull(byName("renamePopover"), "the popover is open");
        clickTitle();
        assertNull(byName("renamePopover"), "the second click closes it, as a Mac title does");
        assertEditorStays("after the second click");
    }

    @Test
    public void returnRenames() {
        UserInput.onEdt(() -> app.open(null, new OfficeFile(PartKind.DECK, "Scratch")));
        UserInput.settle();
        Form scratch = Display.getInstance().getCurrent();
        try {
            clickTitle();
            final Component field = byName("renameField");
            assertNotNull(field, "the popover is open");
            UserInput.onEdt(() -> ((TextField) field).setText("Renamed"));
            UserInput.key('\n');
            assertNull(byName("renamePopover"), "Return closes the popover");
            assertSame(scratch, Display.getInstance().getCurrent(), "on the same editor");
            assertEquals("Renamed", nameShown(), "and renames the file");
        } finally {
            // back to the deck the other checks read
            UserInput.onEdt(() -> editor.showBack());
            UserInput.settle();
        }
    }

    @Test
    public void commandClickListsTheFoldersTheFileIsIn() {
        JavaSEPort.instance.setPointerEventMetadata(PointerEvent.BUTTON_PRIMARY, PointerEvent.MASK_PRIMARY,
                PointerEvent.TYPE_MOUSE, 1f, 0, 0, 0, PointerEvent.MODIFIER_META, false);
        clickTitle();
        JavaSEPort.instance.resetPointerEventMetadata();
        assertNull(byName("renamePopover"), "a Command-click does not rename");
        assertNotNull(byName("titlePathMenu"), "it lists the folders");
        assertEditorStays("with the folder menu open");
        assertPathMenu();
    }

    @Test
    public void aRightClickListsTheFoldersToo() {
        int[] p = UserInput.centre(title());
        JavaSEPort.instance.setPointerEventMetadata(PointerEvent.BUTTON_SECONDARY, PointerEvent.MASK_SECONDARY,
                PointerEvent.TYPE_MOUSE, 1f, 0, 0, 0, 0, false);
        UserInput.click(p[0], p[1]);
        JavaSEPort.instance.resetPointerEventMetadata();
        assertNull(byName("renamePopover"), "a right click does not rename");
        assertNotNull(byName("titlePathMenu"), "it lists the folders");
        assertEditorStays("with the folder menu open");
        assertPathMenu();
    }

    private void assertPathMenu() {
        File file = new File(keyFile.substring(7));
        File parent = file.getParentFile();
        Component first = byName("pathMenu0");
        Component second = byName("pathMenu1");
        Component third = byName("pathMenu2");
        assertNotNull(first, "the file is the first entry");
        assertEquals(file.getName(), ((Button) first).getText());
        assertEquals(parent.getName(), ((Button) second).getText(), "then the folder it is in");
        assertEquals(parent.getParentFile().getName(), ((Button) third).getText(), "then that one's folder");
        int[] p = UserInput.centre(second);
        UserInput.click(p[0], p[1]);
        assertEquals(1, revealed.size(), "choosing a folder shows it: " + revealed);
        assertEquals("file://" + parent.getAbsolutePath(), revealed.get(0));
        assertNull(byName("titlePathMenu"), "and closes the menu");
        assertEditorStays("after choosing a folder");
    }

    @Test
    public void escapeClosesTheFolderMenu() {
        JavaSEPort.instance.setPointerEventMetadata(PointerEvent.BUTTON_PRIMARY, PointerEvent.MASK_PRIMARY,
                PointerEvent.TYPE_MOUSE, 1f, 0, 0, 0, PointerEvent.MODIFIER_META, false);
        clickTitle();
        JavaSEPort.instance.resetPointerEventMetadata();
        assertNotNull(byName("titlePathMenu"), "the folder menu is open");
        UserInput.key(27);
        assertNull(byName("titlePathMenu"), "Escape closes it");
        assertTrue(revealed.isEmpty(), "and shows nothing");
    }
}
