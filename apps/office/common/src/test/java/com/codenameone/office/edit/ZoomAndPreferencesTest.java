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
import com.codename1.settings.ChoiceSetting;
import com.codename1.settings.Setting;
import com.codename1.settings.Settings;
import com.codename1.settings.TextSetting;
import com.codename1.spreadsheet.Workbook;
import com.codename1.testing.junit.CodenameOneTest;
import com.codename1.ui.Button;
import com.codename1.ui.Container;
import com.codename1.ui.table.DataGrid;
import com.codenameone.office.ui.Appearance;
import com.codenameone.office.ui.OfficePreferences;
import com.codenameone.office.ui.ZoomControl;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/// The shared zoom (sheet tabs follow it, presets, Actual Size, Fit) and the Settings window
/// (every section, the appearance kept as the number it always was, the Accounts hook).
@CodenameOneTest
public class ZoomAndPreferencesTest {

    @Test
    public void sheetTabsGrowWithTheSheetsZoom() throws Throwable {
        DocCommandsTest.onEdt(() -> {
            Workbook wb = new Workbook();
            wb.addSheet("One");
            wb.addSheet("Two");
            PartEditors.SheetEditor ed = new PartEditors.SheetEditor(wb);
            Container tabs = ed.getTabs();
            float before = ((Button) tabs.getComponentAt(0)).getUnselectedStyle().getFont().getPixelSize();
            ZoomControl zoom = ZoomControl.find(ed.getComponent());
            assertNotNull(zoom, "a sheet zooms");
            zoom.setZoom(2f);
            float after = ((Button) tabs.getComponentAt(0)).getUnselectedStyle().getFont().getPixelSize();
            assertTrue(after > before * 1.5f, "tab text at 200%: " + before + " -> " + after);
            zoom.actualSize();
            float back = ((Button) tabs.getComponentAt(0)).getUnselectedStyle().getFont().getPixelSize();
            assertEquals(before, back, 0.5f, "Actual Size puts the tabs back");
        });
    }

    /// The control every editor's status bar and View menu use zooms that editor's main view:
    /// not a slide's notes, a thumbnail strip or an outline found first.
    @Test
    public void everyEditorZoomsItsOwnMainView() throws Throwable {
        DocCommandsTest.onEdt(() -> {
            for (com.codenameone.office.model.PartKind kind : com.codenameone.office.model.PartKind.values()) {
                com.codenameone.office.model.OfficeFile file = new com.codenameone.office.model.OfficeFile(kind, "Zoom");
                PartEditor ed;
                try {
                    ed = PartEditors.open(kind, file.getRoot().getData(), file.getMarkup());
                } catch (java.io.IOException ex) {
                    throw new IllegalStateException(ex);
                }
                ZoomControl zoom = ZoomControl.find(ed.getComponent());
                assertNotNull(zoom, kind + " zooms");
                Class<?> want = kind == com.codenameone.office.model.PartKind.DOCUMENT
                        ? com.codename1.wordprocessing.DocumentView.class
                        : kind == com.codenameone.office.model.PartKind.SHEET ? DataGrid.class
                        : kind == com.codenameone.office.model.PartKind.DECK
                        ? com.codename1.presentation.SlideView.class : com.codename1.art.ArtView.class;
                assertTrue(want.isInstance(zoom.getView()), kind + " zooms " + zoom.getView());
                zoom.choose(4);
                assertEquals("150%", zoom.label(), kind.toString());
                zoom.actualSize();
                assertEquals("100%", zoom.label(), kind.toString());
            }
        });
    }

    @Test
    public void everyPresetAndActualSizeOnASheet() throws Throwable {
        DocCommandsTest.onEdt(() -> {
            Workbook wb = new Workbook();
            wb.addSheet("One");
            PartEditors.SheetEditor ed = new PartEditors.SheetEditor(wb);
            DataGrid grid = ed.getGrid();
            ZoomControl zoom = new ZoomControl(grid);
            String[] labels = ZoomControl.labels();
            assertEquals("Fit", labels[labels.length - 1]);
            for (int i = 0; i < ZoomControl.PERCENTS.length; i++) {
                zoom.choose(i);
                assertEquals(ZoomControl.PERCENTS[i] / 100f, grid.getZoom(), 0.001f, labels[i]);
                assertEquals(labels[i], zoom.label());
            }
            zoom.zoomIn();
            assertEquals(2.5f, grid.getZoom(), 0.01f, "one shared step");
            zoom.actualSize();
            assertEquals(1f, grid.getZoom(), 0.001f);
        });
    }

    @Test
    public void settingsHaveEverySectionAndKeepTheStoredAppearance() throws Throwable {
        DocCommandsTest.onEdt(() -> {
            OfficePreferences.install();
            List<String> groups = new ArrayList<String>();
            for (Setting s : Settings.getAll()) {
                if (!groups.contains(s.getGroup())) {
                    groups.add(s.getGroup());
                }
            }
            for (String g : new String[] {OfficePreferences.GENERAL, OfficePreferences.APPEARANCE,
                OfficePreferences.EDITING, OfficePreferences.ACCOUNTS, OfficePreferences.AI,
                OfficePreferences.ADVANCED}) {
                assertTrue(groups.contains(g), "section " + g + " in " + groups);
            }
            // every user-facing preference the app reads is a row
            for (String key : new String[] {"office.appearance", "office.invertEditing", "office.autosave",
                "office.toolbar.iconOnly", "office.autocorrect.capitalize", "office.ai.searchCloud",
                "office.defaultApp.dontAsk", "office.presenter.nextProminent", "office.presenter.countdown",
                "office.presenter.countdownMinutes", "office.presenter.notesSize",
                OfficePreferences.DEFAULT_KIND_KEY, OfficePreferences.RECENT_COUNT_KEY}) {
                assertNotNull(Settings.get(key), key);
            }
            // a choice made before Settings existed, stored as Appearance's number, still reads
            int prior = Appearance.getMode();
            try {
                Preferences.set("office.appearance", Appearance.DARK);
                ChoiceSetting look = (ChoiceSetting) Settings.get("office.appearance");
                assertEquals("Dark", look.getValueAsString());
                look.set("auto");
                assertEquals(Appearance.SYSTEM, Preferences.get("office.appearance", -1));
                assertEquals("Automatic", look.getValueAsString());
            } finally {
                Appearance.setMode(prior);
            }
        });
    }

    @Test
    public void accountsPaneReplacesItsPlaceholder() throws Throwable {
        DocCommandsTest.onEdt(() -> {
            OfficePreferences.install();
            assertNotNull(Settings.get("office.accounts.none"));
            OfficePreferences.registerPane(OfficePreferences.ACCOUNTS,
                    new TextSetting("office.test.account", "Test account", ""));
            // left registered: the section stays for the other tests, in any order
            assertNull(Settings.get("office.accounts.none"), "placeholder gone");
            assertEquals(OfficePreferences.ACCOUNTS, Settings.get("office.test.account").getGroup());
        });
    }
}
