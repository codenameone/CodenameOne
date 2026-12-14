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

import com.codename1.io.FileSystemStorage;
import com.codename1.testing.junit.CodenameOneTest;
import com.codename1.ui.Component;
import com.codename1.ui.Dialog;
import com.codename1.ui.Display;
import com.codename1.ui.Form;
import com.codename1.ui.Label;
import com.codename1.ui.TextField;
import com.codenameone.office.edit.PartEditors;
import com.codenameone.office.edit.SaveTarget;
import com.codenameone.office.model.OfficeFile;
import com.codenameone.office.model.PartKind;
import com.codenameone.office.ui.AppMenus;
import com.codenameone.office.ui.Appearance;
import com.codenameone.office.ui.OfficeScreensTest;
import java.awt.image.BufferedImage;
import java.io.File;
import java.io.OutputStream;
import java.util.List;
import javax.imageio.ImageIO;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/// The window's shell, driven as a person drives it: the document's name in the title
/// area, the rename popover it opens, Get Info, and the menu bar. Each check goes in
/// through `Display` (see `UserInput`) on the real app, and the screens are written to
/// `target/shell` (or `office.shell.shots`) to be looked at.
@CodenameOneTest
public class WindowShellTest {
    private static OfficeApp app;

    @BeforeAll
    public static void start() throws Exception {
        OfficeScreensTest.installTheme();
        UserInput.onEdt(() -> {
            app = new OfficeApp();
            app.init(null);
            app.start();
        });
        UserInput.settle();
    }

    @AfterAll
    public static void restore() throws Exception {
        UserInput.onEdt(() -> com.codename1.ui.Toolbar.setGlobalToolbar(false));
        OfficeScreensTest.restoreMode();
    }

    private static Form open(PartKind kind, String title) {
        UserInput.onEdt(() -> app.open(null, new OfficeFile(kind, title)));
        UserInput.settle();
        return Display.getInstance().getCurrent();
    }

    private static Component name() {
        Component c = UserInput.byUiid("DocTitle");
        Form now = Display.getInstance().getCurrent();
        assertNotNull(c, "the document's name is in the title area of " + now + " " + UserInput.shown());
        return c;
    }

    private static String text(Component c) {
        if (c instanceof Label) {
            return ((Label) c).getText();
        }
        if (c instanceof TextField) {
            return ((TextField) c).getText();
        }
        return null;
    }

    private static void doubleClick(Component c) {
        int[] p = UserInput.centre(c);
        Display d = Display.getInstance();
        for (int i = 0; i < 2; i++) {
            d.pointerPressed(new int[] {p[0]}, new int[] {p[1]});
            UserInput.sleep(30);
            d.pointerReleased(new int[] {p[0]}, new int[] {p[1]});
            UserInput.sleep(60);
        }
        UserInput.settle();
    }

    private static void dismissDialogs() {
        // the rename popover is on the editor's form, not a dialog of its own
        UserInput.onEdt(() -> com.codenameone.office.ui.RenamePopover.close(Display.getInstance().getCurrent()));
        UserInput.settle();
        for (int i = 0; i < 4 && Display.getInstance().getCurrent() instanceof Dialog; i++) {
            UserInput.onEdt(() -> ((Dialog) Display.getInstance().getCurrent()).dispose());
            UserInput.settle();
        }
    }

    static void shot(String name) {
        int[] px = UserInput.snapshot();
        final int[] wh = new int[2];
        UserInput.onEdt(() -> {
            Form f = Display.getInstance().getCurrent();
            wh[0] = Math.max(1, f.getWidth());
            wh[1] = Math.max(1, f.getHeight());
        });
        try {
            File dir = new File(System.getProperty("office.shell.shots", "target/shell"));
            dir.mkdirs();
            BufferedImage out = new BufferedImage(wh[0], wh[1], BufferedImage.TYPE_INT_ARGB);
            out.setRGB(0, 0, wh[0], wh[1], px, 0, wh[0]);
            ImageIO.write(out, "png", new File(dir, name + ".png"));
        } catch (java.io.IOException ex) {
            throw new IllegalStateException(ex);
        }
    }

    // ------------------------------------------------------------------ the name

    @Test
    public void aDoubleClickOnTheNameKeepsTheName() {
        open(PartKind.DOCUMENT, "Quarterly Report");
        // the name was an editable field, which a double click in the native app emptied;
        // it is the window's title now, and only the rename popover edits it
        assertFalse(name() instanceof TextField, "the name is a title, not a text field");
        doubleClick(name());
        dismissDialogs();
        assertEquals("Quarterly Report", text(name()), "a double click leaves the name as it was");
        UserInput.onEdt(() -> assertEquals("Quarterly Report", app.openDocTitle()));
    }

    @Test
    public void aClickOnTheNameOpensTheRenamePopoverAndEscapeCancels() {
        open(PartKind.DOCUMENT, "Plans");
        shot("title-light");
        UserInput.click(UserInput.centre(name())[0], UserInput.centre(name())[1]);
        Component field = UserInput.byUiid("RenameField");
        assertNotNull(field, "a click opens the rename popover");
        assertEquals("Plans", text(field), "with the name in its field");
        shot("rename-popover");
        // the name paints in the field while it is being edited, not only in the model
        int[] px = UserInput.snapshot();
        final int[] geo = new int[3];
        UserInput.onEdt(() -> {
            geo[0] = Display.getInstance().getCurrent().getWidth();
            geo[1] = field.getAbsoluteX();
            geo[2] = field.getAbsoluteY();
        });
        int dark = 0;
        int inset = 4;
        for (int y = geo[2] + inset; y < geo[2] + field.getHeight() - inset; y++) {
            for (int x = geo[1] + inset; x < geo[1] + field.getWidth() - inset; x++) {
                int p = px[y * geo[0] + x];
                int lum = (((p >> 16) & 0xff) + ((p >> 8) & 0xff) + (p & 0xff)) / 3;
                if (lum < 100) {
                    dark++;
                }
            }
        }
        assertTrue(dark > 30, "the name's text paints inside the field: " + dark + " dark pixels");
        // and it opens selected, so typing replaces it
        UserInput.onEdt(() -> assertTrue(((TextField) field).isEditing(), "the field is being edited"));
        UserInput.sleep(300);
        UserInput.onEdt(() -> assertEquals("Plans", ((TextField) field).getSelectedText(),
                "the whole name is selected"));
        UserInput.onEdt(() -> ((TextField) field).setText("Something else"));
        // Escape closes the popover, which sits on the editor and is no form of its own
        UserInput.key(27);
        assertNull(UserInput.byUiid("RenameField"), "Escape closes it");
        assertFalse(Display.getInstance().getCurrent() instanceof Dialog, "and no dialog took the window");
        assertEquals("Plans", text(name()), "and renames nothing");
    }

    @Test
    public void enterInThePopoverRenamesTheFileOnDisk() throws Exception {
        final String dir = FileSystemStorage.getInstance().getAppHomePath() + "shell-rename/";
        FileSystemStorage fs = FileSystemStorage.getInstance();
        fs.mkdir(dir);
        final String before = dir + "Budget draft.docx";
        final String after = dir + "Budget final.docx";
        if (fs.exists(after)) {
            fs.delete(after);
        }
        UserInput.onEdt(() -> {
            try {
                OfficeFile f = new OfficeFile(PartKind.DOCUMENT, "Budget draft");
                byte[] data = SaveTarget.write(PartEditors.open(f), "docx");
                try (OutputStream out = FileSystemStorage.getInstance().openOutputStream(before)) {
                    out.write(data);
                }
            } catch (java.io.IOException ex) {
                throw new IllegalStateException(ex);
            }
        });
        UserInput.onEdt(() -> assertEquals(null, app.openPath(before)));
        UserInput.settle();
        assertEquals("Budget draft", text(name()));
        UserInput.click(UserInput.centre(name())[0], UserInput.centre(name())[1]);
        final Component field = UserInput.byUiid("RenameField");
        assertNotNull(field, "the rename popover is open");
        UserInput.onEdt(() -> ((TextField) field).setText("Budget final"));
        // Return in the field: the editor reports it as the field's done event
        com.codename1.ui.CN.callSerially(() -> ((TextField) field).fireDoneEvent());
        UserInput.settle();
        // a .docx asks once what it cannot keep, as any first save of it does: keep the format
        for (Component c : UserInput.shown()) {
            if (c instanceof com.codename1.ui.Button && "Save".equals(((com.codename1.ui.Button) c).getText())
                    && Display.getInstance().getCurrent() instanceof Dialog) {
                UserInput.click(UserInput.centre(c)[0], UserInput.centre(c)[1]);
                break;
            }
        }
        Form now = Display.getInstance().getCurrent();
        assertNull(UserInput.byUiid("RenameField"), "Enter closes the popover");
        assertFalse(now instanceof Dialog, "and leaves no dialog: " + (now == null ? null : now.getTitle()
                + " " + UserInput.shown()));
        assertEquals("Budget final", text(name()), "the title area shows the new name");
        assertTrue(fs.exists(after), "the file is renamed on disk: " + after);
        assertFalse(fs.exists(before), "and the old name is gone: " + before);
    }

    // ------------------------------------------------------------------ Get Info

    @Test
    public void getInfoValuesCanBeCopied() {
        Form f = open(PartKind.DOCUMENT, "Info sheet");
        AppMenus menus = AppMenus.of(f);
        assertNotNull(menus, "the window has its menus");
        assertTrue(menus.invoke("File/Get Info"), "File > Get Info runs");
        UserInput.settle();
        Component kind = null;
        for (Component c : UserInput.shown()) {
            if ("info:Kind".equals(c.getName())) {
                kind = c;
            }
        }
        assertNotNull(kind, "Get Info shows the Kind row");
        shot(Appearance.getMode() == Appearance.DARK ? "info-dark" : "info-light");
        UserInput.onEdt(() -> Display.getInstance().copyToClipboard("nothing yet"));
        // select the row, then copy it as Cmd-C does
        int[] p = UserInput.centre(kind);
        UserInput.click(p[0], p[1]);
        final Component row = kind;
        UserInput.onEdt(() -> assertTrue(row.hasFocus(), "a click selects the row"));
        UserInput.onEdt(() -> com.codenameone.office.ui.InfoPanel.copyFocused());
        UserInput.onEdt(() -> assertEquals("Document",
                Display.getInstance().getPasteDataFromClipboard()));
        // and the context menu's Copy on another row
        Component words = null;
        for (Component c : UserInput.shown()) {
            if ("info:Words".equals(c.getName())) {
                words = c;
            }
        }
        assertNotNull(words, "Get Info shows the word count");
        final Component w = words;
        com.codename1.ui.CN.callSerially(() -> w.longPointerPress(UserInput.centre(w)[0], UserInput.centre(w)[1]));
        UserInput.settle();
        Component copy = null;
        for (Component c : UserInput.shown()) {
            if ("info:menuCopy".equals(c.getName())) {
                copy = c;
            }
        }
        assertNotNull(copy, "a right click offers Copy");
        UserInput.click(UserInput.centre(copy)[0], UserInput.centre(copy)[1]);
        UserInput.onEdt(() -> assertEquals("0", Display.getInstance().getPasteDataFromClipboard()));
        dismissDialogs();
        UserInput.onEdt(() -> Appearance.setMode(Appearance.DARK));
        assertTrue(AppMenus.of(Display.getInstance().getCurrent()).invoke("File/Get Info"));
        UserInput.settle();
        shot("info-dark");
        dismissDialogs();
        UserInput.onEdt(() -> Appearance.setMode(Appearance.LIGHT));
    }

    static Component named(String name) {
        for (Component c : UserInput.shown()) {
            if (name.equals(c.getName())) {
                return c;
            }
        }
        return null;
    }

    @Test
    public void getInfoSaysWhereOnceAndHidesUnknownRows() {
        Form f = open(PartKind.DOCUMENT, "Unsaved info");
        assertTrue(AppMenus.of(f).invoke("File/Get Info"));
        UserInput.settle();
        assertNotNull(named("info:Where"), "the file's place is one Where row");
        assertNull(named("info:Path"), "no Path row beside it");
        assertNull(named("info:Location"), "no Location row beside it");
        assertNull(named("info:Modified"), "a file never saved has no Modified row");
        assertNull(named("info:Created"), "nor a Created one");
        for (Component c : UserInput.shown()) {
            if (c instanceof Label) {
                assertFalse("Unknown".equals(((Label) c).getText()), "nothing prints Unknown");
            }
        }
        final Component w = named("info:Where");
        com.codename1.ui.CN.callSerially(() -> w.longPointerPress(UserInput.centre(w)[0], UserInput.centre(w)[1]));
        UserInput.settle();
        Component all = named("info:menuCopyAll");
        assertNotNull(all, "the context menu offers Copy All");
        UserInput.click(UserInput.centre(all)[0], UserInput.centre(all)[1]);
        UserInput.onEdt(() -> {
            Object clip = Display.getInstance().getPasteDataFromClipboard();
            assertTrue(clip instanceof String && ((String) clip).startsWith("Kind: Document"), "every row: " + clip);
        });
        dismissDialogs();
    }

    // ------------------------------------------------------------------ menus

    private static void has(AppMenus m, String... paths) {
        List<String> all = m.paths();
        for (String p : paths) {
            assertTrue(all.contains(p), p + " is in the menus: " + all);
        }
    }

    @Test
    public void settingsReachesTheMacMenuBar() {
        // AppKit has no stock Settings item: a Settings command limited to win/linux/web
        // left the native Mac app with no Settings anywhere in its menu bar
        assertFalse(AppMenus.macKeepsItsOwn(com.codename1.ui.Command.DESKTOP_ROLE_SETTINGS));
        assertTrue(AppMenus.macKeepsItsOwn(com.codename1.ui.Command.DESKTOP_ROLE_QUIT));
        Form f = open(PartKind.DOCUMENT, "Mac settings");
        for (int i = 0; i < f.getCommandCount(); i++) {
            com.codename1.ui.Command c = f.getCommand(i);
            if (com.codename1.ui.Command.DESKTOP_ROLE_SETTINGS.equals(c.getDesktopRole())) {
                assertTrue(c.isDesktopPlatform("mac"), "Settings is published to the Mac");
            }
        }
    }

    @Test
    public void theDocumentMenusHaveTheStandardItemsAndRunThem() {
        Form f = open(PartKind.DOCUMENT, "Menus");
        AppMenus m = AppMenus.of(f);
        has(m, "App/About Quantum Office", "App/Settings...",
                "App/Quit Quantum Office",
                "File/New/Document", "File/Open...", "File/Close", "File/Save", "File/Duplicate",
                "File/Rename...", "File/Export To/PDF...", "File/Export To/Word...", "File/Share...",
                "File/Print...", "File/Get Info",
                "Edit/Undo", "Edit/Redo", "Edit/Select All", "Edit/Find/Find...",
                "Format/Font/Bold", "Format/Text/Align Left", "Format/Paragraph/Bulleted List",
                "View/Zoom In", "View/Zoom Out", "View/Actual Size", "File/Duplicate",
                "Window/Minimize", "Help/Quantum Office Help", "Help/Search Commands...");
        assertFalse(m.isEnabled("File/Save"), "nothing to save yet");
        assertTrue(m.invoke("File/Rename..."));
        UserInput.settle();
        assertNotNull(UserInput.byUiid("RenameField"), "File > Rename opens the name's popover");
        dismissDialogs();
    }

    @Test
    public void theDeckAndSheetMenusFollowTheEditor() {
        dismissDialogs();
        Form deck = open(PartKind.DECK, "Deck menus");
        AppMenus d = AppMenus.of(deck);
        has(d, "Slide/Play Slideshow", "Slide/New Slide", "Slide/Duplicate Slide", "Slide/Delete Slide",
                "Arrange/Bring to Front", "Arrange/Send to Back", "File/Export To/PowerPoint...");
        assertFalse(d.paths().contains("Table/Insert Row Above"), "a deck has no Table menu");
        Form sheet = open(PartKind.SHEET, "Sheet menus");
        final AppMenus s = AppMenus.of(sheet);
        has(s, "Table/Insert Row Above", "Table/Insert Column Left", "Table/Delete Row",
                "Sheet/New Sheet", "Sheet/Rename Sheet...", "File/Export To/Excel...");
        assertFalse(s.paths().contains("Slide/Play Slideshow"), "a sheet has no Slide menu");
        final int[] sheets = new int[1];
        UserInput.onEdt(() -> sheets[0] = app.openSheetCount());
        assertTrue(s.invoke("Sheet/New Sheet"));
        UserInput.settle();
        dismissDialogs();
        UserInput.onEdt(() -> assertEquals(sheets[0] + 1, app.openSheetCount(), "Sheet > New Sheet adds a sheet"));
    }

    @Test
    public void entriesWithNothingToActOnAreGreyedAndFollowTheDocument() {
        dismissDialogs();
        final Form f = open(PartKind.DOCUMENT, "Greyed");
        final AppMenus m = AppMenus.of(f);
        has(m, "File/Move To...", "File/Revert To/Browse All Versions...", "Edit/Spelling and Grammar/Check Document Now");
        assertFalse(m.isShownEnabled("File/Save"), "Save is greyed while nothing changed");
        assertFalse(m.isShownEnabled("Edit/Undo"), "nothing to undo");
        assertFalse(m.isShownEnabled("Edit/Redo"), "nothing to redo");
        assertFalse(m.isShownEnabled("Edit/Cut"), "Cut is greyed without a selection");
        assertFalse(m.isShownEnabled("Edit/Copy"), "Copy is greyed without a selection");
        assertFalse(m.isShownEnabled("File/Move To..."), "a file on the device has no folder to pick");
        final com.codename1.wordprocessing.DocumentView view =
                UserInput.byType(com.codename1.wordprocessing.DocumentView.class);
        assertNotNull(view, "the document's page");
        UserInput.onEdt(() -> {
            view.requestFocus();
            for (char c : "Hello".toCharArray()) {
                view.keyPressed(c);
                view.keyReleased(c);
            }
        });
        UserInput.settle();
        assertTrue(m.isShownEnabled("File/Save"), "an edit enables Save");
        assertTrue(m.isShownEnabled("Edit/Undo"), "an edit can be undone");
        assertTrue(m.invoke("Edit/Select All"));
        UserInput.settle();
        assertTrue(m.isShownEnabled("Edit/Copy"), "a selection enables Copy");
        assertTrue(m.isShownEnabled("Edit/Cut"), "a selection enables Cut");
        UserInput.onEdt(() -> Display.getInstance().copyToClipboard("pasted"));
        UserInput.click(UserInput.centre(view)[0], UserInput.centre(view)[1]);
        UserInput.settle();
        assertTrue(m.isShownEnabled("Edit/Paste"), "something copied enables Paste");
    }

    @Test
    public void theSlideMenuPlaysRehearsesAndSkips() {
        dismissDialogs();
        Form deck = open(PartKind.DECK, "Slide menu");
        AppMenus d = AppMenus.of(deck);
        has(d, "Slide/Play Recording", "Slide/Rehearse Slideshow", "Slide/Skip Slide");
        assertFalse(d.isShownEnabled("Slide/Play Recording"), "a deck without a narration has none to play");
        assertTrue(d.invoke("Slide/Rehearse Slideshow"));
        UserInput.settle();
        // Rehearse goes through the same Presenting entry point as Play Slideshow, so the show
        // is in the presentation's own window rather than on a form
        com.codenameone.office.edit.Presenting p = com.codenameone.office.edit.Presenting.active();
        assertNotNull(p, "Rehearse plays the deck");
        try {
            assertTrue(p.isPresenterViewShown(), "in the presenter's view");
            assertFalse(p.getShow().isPlayingRecording(), "a rehearsal plays no narration");
        } finally {
            p.exit();
        }
        UserInput.settle();
        assertTrue(p.isEnded(), "the rehearsal ends");
        assertTrue(Display.getInstance().getCurrent() == deck, "Escape returns to the deck");
    }
}
