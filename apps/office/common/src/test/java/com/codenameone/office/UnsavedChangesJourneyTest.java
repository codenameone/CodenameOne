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

import com.codename1.testing.junit.CodenameOneTest;
import com.codename1.ui.Display;
import com.codename1.ui.table.DataGrid;
import com.codenameone.office.commands.Ask;
import com.codenameone.office.edit.PartEditors;
import com.codenameone.office.edit.SaveTarget;
import com.codenameone.office.model.OfficeFile;
import com.codenameone.office.model.PartKind;
import java.io.File;
import java.io.FileOutputStream;
import java.nio.file.Files;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/// A file opened from the disk, edited, and then left: by quitting (Cmd-Q, the Dock, the
/// app menu's Quit, the main window's close button all ask `Display.requestExit()`) or by
/// closing it (Cmd-W). The edit is never thrown away without asking: Save writes it,
/// Don't Save leaves the file as it was, Cancel keeps the app and the file open.
@CodenameOneTest
public class UnsavedChangesJourneyTest {
    private static OfficeApp app;

    // the choice each question gets, and what was asked
    private static int choice;
    private static final StringBuilder ASKED = new StringBuilder();

    @BeforeAll
    public static void start() throws Exception {
        com.codenameone.office.ui.OfficeScreensTest.installTheme();
        UserInput.onEdt(() -> {
            app = new OfficeApp();
            app.init(null);
            app.start();
        });
        UserInput.settle();
        Ask.setAnswers(new Ask.Answers() {
            @Override
            public String value(String title) {
                return null;
            }

            @Override
            public int choice(String title, String[] labels) {
                ASKED.append(title).append(':');
                for (String l : labels) {
                    ASKED.append(l).append('|');
                }
                ASKED.append('\n');
                return choice;
            }

            @Override
            public void told(String title, String text) {
                ASKED.append("told ").append(title).append('\n');
            }
        });
    }

    @org.junit.jupiter.api.AfterAll
    public static void stopAnswering() {
        // left installed, it answered DocumentJourneyTest's Save As name with null when that
        // class ran later in the same JVM: "Cannot save / Not saved" on every .key
        Ask.setAnswers(null);
    }

    @AfterEach
    public void leave() {
        // whatever a test left open is closed without saving
        choice = 1;
        UserInput.onEdt(() -> app.mayExit());
        UserInput.onEdt(() -> app.showFiles());
        UserInput.settle();
    }

    private static File sheetFile(String name) throws Exception {
        final byte[][] data = new byte[1][];
        UserInput.onEdt(() -> {
            try {
                data[0] = SaveTarget.write(PartEditors.open(new OfficeFile(PartKind.SHEET, name)), "xlsx");
            } catch (java.io.IOException ex) {
                throw new IllegalStateException(ex);
            }
        });
        File f = new File("target/unsaved-docs/" + name + ".xlsx").getAbsoluteFile();
        f.getParentFile().mkdirs();
        FileOutputStream o = new FileOutputStream(f);
        o.write(data[0]);
        o.close();
        return f;
    }

    // opens the file and types into its first cell, leaving the cell editor open when
    // `commit` is false (the person closes the window mid-typing)
    private static void openAndType(File f, boolean commit) {
        final String[] problem = new String[1];
        UserInput.onEdt(() -> problem[0] = app.openPath("file://" + f.getAbsolutePath()));
        UserInput.settle();
        assertEquals(null, problem[0], "it opens");
        DataGrid grid = UserInput.byType(DataGrid.class);
        assertNotNull(grid, "the sheet is shown");
        int[] p = UserInput.centre(grid);
        UserInput.click(p[0], p[1]);
        UserInput.key(Display.getInstance().getKeyCode(Display.GAME_FIRE));
        UserInput.key('Z');
        UserInput.key('q');
        if (commit) {
            UserInput.click(p[0], p[1] + 120);
        }
        UserInput.settle();
    }

    private static boolean quit() {
        final boolean[] r = new boolean[1];
        UserInput.onEdt(() -> r[0] = Display.getInstance().requestExit());
        UserInput.settle();
        return r[0];
    }

    @Test
    public void quitAsksAndCancelKeepsEverything() throws Exception {
        File f = sheetFile("Quit Cancel");
        byte[] before = Files.readAllBytes(f.toPath());
        openAndType(f, true);
        ASKED.setLength(0);
        choice = -1;
        assertFalse(quit(), "Cancel keeps the app running");
        assertTrue(ASKED.toString().startsWith("Save changes?:Save|Don't Save|"), "it asked: " + ASKED);
        assertArrayEquals(before, Files.readAllBytes(f.toPath()), "nothing was written");
        assertNotNull(UserInput.byType(DataGrid.class), "the file is still open");
        // asked again, it still asks: Cancel threw nothing away
        ASKED.setLength(0);
        assertFalse(quit());
        assertTrue(ASKED.length() > 0, "the edit is still unsaved");
    }

    @Test
    public void quitDontSaveLeavesTheFile() throws Exception {
        File f = sheetFile("Quit Discard");
        byte[] before = Files.readAllBytes(f.toPath());
        openAndType(f, true);
        choice = 1;
        assertTrue(quit(), "Don't Save quits");
        assertArrayEquals(before, Files.readAllBytes(f.toPath()), "the file is as it was");
        // nothing writes it behind the person's back afterwards (stop() on the way out)
        UserInput.onEdt(() -> app.stop());
        assertArrayEquals(before, Files.readAllBytes(f.toPath()));
    }

    @Test
    public void quitSaveWritesTheTypingStillInTheCell() throws Exception {
        File f = sheetFile("Quit Save");
        byte[] before = Files.readAllBytes(f.toPath());
        // the window is closed while the cell editor is still open
        openAndType(f, false);
        final int[][] at = new int[1][];
        final DataGrid typed = UserInput.byType(DataGrid.class);
        UserInput.onEdt(() -> at[0] = com.codenameone.office.edit.SheetData.selection(typed));
        ASKED.setLength(0);
        choice = 0;
        assertTrue(quit(), "Save quits");
        assertTrue(ASKED.length() > 0, "the typing in the open cell counted as a change");
        assertFalse(java.util.Arrays.equals(before, Files.readAllBytes(f.toPath())), "the file was saved");
        // and it holds the typed text
        UserInput.onEdt(() -> app.showFiles());
        UserInput.settle();
        UserInput.onEdt(() -> app.openPath("file://" + f.getAbsolutePath()));
        UserInput.settle();
        DataGrid grid = UserInput.byType(DataGrid.class);
        final String[] a1 = new String[1];
        UserInput.onEdt(() -> a1[0] = com.codenameone.office.edit.SheetData.sheetOf(grid).getCellText(at[0][0], at[0][1]));
        assertEquals("Zq", a1[0]);
    }

    @Test
    public void closeAsksToo() throws Exception {
        File f = sheetFile("Close Cancel");
        byte[] before = Files.readAllBytes(f.toPath());
        openAndType(f, true);
        ASKED.setLength(0);
        choice = -1;
        UserInput.onEdt(() -> app.closeOpenFile());
        UserInput.settle();
        assertTrue(ASKED.length() > 0, "Close asked");
        assertNotNull(UserInput.byType(DataGrid.class), "Cancel keeps the file open");
        assertArrayEquals(before, Files.readAllBytes(f.toPath()));
    }

    @Test
    public void autosaveOffAsksForANativeFile() throws Exception {
        boolean was = com.codename1.io.Preferences.get("office.autosave", true);
        com.codename1.io.Preferences.set("office.autosave", false);
        try {
            UserInput.onEdt(() -> app.newFile(PartKind.SHEET));
            UserInput.settle();
            DataGrid grid = UserInput.byType(DataGrid.class);
            assertNotNull(grid);
            int[] p = UserInput.centre(grid);
            UserInput.click(p[0], p[1]);
            UserInput.key('Z');
            UserInput.click(p[0], p[1] + 120);
            UserInput.settle();
            ASKED.setLength(0);
            choice = -1;
            assertFalse(quit(), "with AutoSave off a native file asks too");
        } finally {
            com.codename1.io.Preferences.set("office.autosave", was);
        }
    }

    // Cmd-C on a selected cell, not being edited. The Mac keeps its stock Copy, which hands a
    // keystroke with no text field being edited to the form's own Copy command
    // (Display.runDesktopRoleCommand); before that it copied only a text selection, and the
    // cells nothing at all
    @Test
    public void copyOnASelectedCellPutsTsvAndATableOnTheClipboard() throws Exception {
        File f = sheetFile("Copy Cells");
        openAndType(f, true);
        DataGrid grid = UserInput.byType(DataGrid.class);
        int[] p = UserInput.centre(grid);
        // back on the typed cell, selected and not edited
        UserInput.click(p[0], p[1]);
        UserInput.settle();
        final boolean[] ran = new boolean[1];
        UserInput.onEdt(() -> ran[0] = Display.getInstance().runDesktopRoleCommand(
                Display.getInstance().getCurrent(), com.codename1.ui.Command.DESKTOP_ROLE_COPY));
        UserInput.settle();
        assertTrue(ran[0], "the form's Copy command took the keystroke");
        final Object[] got = new Object[2];
        UserInput.onEdt(() -> {
            com.codename1.ui.ClipboardContent c = Display.getInstance().getClipboardContent();
            got[0] = c == null ? null : c.getText(com.codename1.ui.ClipboardContent.MIME_TEXT);
            got[1] = c == null ? null : c.getText(com.codename1.ui.ClipboardContent.MIME_HTML);
        });
        assertEquals("Zq\n", String.valueOf(got[0]), "tab-separated text");
        assertTrue(String.valueOf(got[1]).contains("<td>Zq</td>"), "and an HTML table: " + got[1]);
        // the copied cells are outlined until Escape
        com.codenameone.office.edit.ChartGrid cg = (com.codenameone.office.edit.ChartGrid) grid;
        final int[][] range = new int[1][];
        UserInput.onEdt(() -> range[0] = cg.getCopyRange());
        assertNotNull(range[0], "the copy is outlined");
        UserInput.key(27);
        UserInput.onEdt(() -> range[0] = cg.getCopyRange());
        assertEquals(null, range[0], "Escape takes the outline away");
        choice = 1;
    }
}
