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
            for (int i = 0; i < ZoomControl.percents().length; i++) {
                zoom.choose(i);
                assertEquals(ZoomControl.percents()[i] / 100f, grid.getZoom(), 0.001f, labels[i]);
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
                // one segmented control, in the order System Settings shows them
                assertEquals(ChoiceSetting.SEGMENTED, look.getPresentation());
                assertEquals("Light", look.getChoiceLabel(0));
                assertEquals("Dark", look.getChoiceLabel(1));
                assertEquals("Automatic", look.getChoiceLabel(2));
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
            // the placeholder is there until the first pane registers, and the suite
            // shares one JVM: an earlier test (one that opens the server, whose rows go
            // in Accounts) may already have replaced it. Either way, after a registration
            // it is gone and the new row is in the section.
            OfficePreferences.registerPane(OfficePreferences.ACCOUNTS,
                    new TextSetting("office.test.account", "Test account", ""));
            // left registered: the section stays for the other tests, in any order
            assertNull(Settings.get("office.accounts.none"), "placeholder gone");
            assertEquals(OfficePreferences.ACCOUNTS, Settings.get("office.test.account").getGroup());
        });
    }

    @Test
    public void zoomButtonFollowsAZoomMadeOnTheViewItself() throws Throwable {
        DocCommandsTest.onEdt(() -> {
            com.codename1.wordprocessing.DocumentView doc = new com.codename1.wordprocessing.DocumentView();
            com.codename1.presentation.SlideView slides = new com.codename1.presentation.SlideView(new com.codename1.presentation.PresentationModel());
            com.codename1.art.ArtView art = new com.codename1.art.ArtView();
            for (com.codename1.ui.Component v : new com.codename1.ui.Component[] {doc, slides, art}) {
                com.codename1.ui.Form f = new com.codename1.ui.Form(new com.codename1.ui.layouts.BorderLayout());
                Button b = new ZoomControl(v).button();
                f.add(com.codename1.ui.layouts.BorderLayout.CENTER, v).add(com.codename1.ui.layouts.BorderLayout.SOUTH, b);
                // as a pinch, a page-width fit or an editor's own command zooms: not through the control
                if (v == doc) {
                    doc.setFitWidth(false);
                    doc.setZoom(1.5f);
                } else if (v == slides) {
                    slides.setZoom(1.5f);
                } else {
                    art.setZoom(1.5);
                }
                assertEquals("150%", b.getText(), v.getClass().getName());
            }
            doc.setFitWidth(true);
            assertEquals(ZoomControl.FIT, ((Button) doc.getComponentForm().getContentPane()
                    .getComponentAt(1)).getText(), "page width fit");
        });
    }

    @Test
    public void smartQuotesDashesAndRulerUnits() throws Throwable {
        DocCommandsTest.onEdt(() -> {
            boolean was = OfficePreferences.smartQuotes();
            try {
                Preferences.set(OfficePreferences.SMART_QUOTES_KEY, true);
                AutoCorrect ac = new AutoCorrect();
                assertEquals(String.valueOf((char) 0x201c), ac.correct("say \"")[1]);
                assertEquals(String.valueOf((char) 0x201d), ac.correct("say \"hi\"")[1]);
                assertEquals(String.valueOf((char) 0x2019), ac.correct("don'")[1]);
                assertEquals(String.valueOf((char) 0x2014), ac.correct("a--")[1]);
                Preferences.set(OfficePreferences.SMART_QUOTES_KEY, false);
                assertEquals(0, ac.correct("say \"").length, "off leaves straight quotes");
            } finally {
                Preferences.set(OfficePreferences.SMART_QUOTES_KEY, was);
            }
            String units = OfficePreferences.units();
            try {
                OfficePreferences.install();
                ((ChoiceSetting) Settings.get(OfficePreferences.UNITS_KEY)).set("cm");
                assertEquals("cm", OfficePreferences.units());
                assertEquals(72f / 25.4f, DocViewModes.tickPoints(OfficePreferences.units()), 0.001f);
                assertEquals(10, DocViewModes.ticksPerLabel("cm"));
                assertEquals(9f, DocViewModes.tickPoints("in"), 0.001f);
            } finally {
                Preferences.set(OfficePreferences.UNITS_KEY, units);
            }
        });
    }

    @Test
    public void settingsWindowHasSectionTabsAndAppliesLive() throws Throwable {
        DocCommandsTest.onEdt(() -> {
            OfficePreferences.install();
            assertEquals("Theme", Settings.get("office.appearance").getTitle(), "no second Appearance row");
            com.codename1.settings.SettingsPanel panel = new com.codename1.settings.SettingsPanel();
            panel.setPresentation(com.codename1.settings.SettingsPanel.TABS);
            List<String> sections = panel.sections();
            for (String g : new String[] {OfficePreferences.GENERAL, OfficePreferences.APPEARANCE,
                OfficePreferences.EDITING, OfficePreferences.ACCOUNTS, OfficePreferences.AI,
                OfficePreferences.ADVANCED}) {
                assertTrue(sections.contains(g), g);
                assertTrue(Settings.getGroupIcon(g) != 0, "icon for " + g);
            }
            assertNotNull(Settings.get(OfficePreferences.SPELL_KEY));
            assertNotNull(Settings.get(OfficePreferences.SMART_QUOTES_KEY));
            // Toolbar icons only redraws the open window's bars at once
            com.codename1.ui.Form owner = new com.codename1.ui.Form();
            com.codenameone.office.commands.CommandSet set = new com.codenameone.office.commands.CommandSet();
            final int[] fired = new int[1];
            set.addChangeListener(() -> fired[0]++);
            owner.putClientProperty(com.codenameone.office.commands.CommandSet.FORM_KEY, set);
            owner.show();
            OfficePreferences.show(owner);
            com.codename1.settings.BooleanSetting icons = (com.codename1.settings.BooleanSetting)
                    Settings.get(com.codenameone.office.commands.CommandBar.PREF_ICON_ONLY);
            boolean was = icons.get();
            icons.set(!was);
            icons.set(was);
            assertEquals(2, fired[0], "the bars rebuilt on each change");
            // check spelling while typing switches the open document's underlining
            com.codename1.wordprocessing.DocumentView doc = new com.codename1.wordprocessing.DocumentView();
            owner.add(doc);
            com.codename1.settings.BooleanSetting spell = (com.codename1.settings.BooleanSetting)
                    Settings.get(OfficePreferences.SPELL_KEY);
            spell.set(false);
            assertNull(doc.getProofreader());
            spell.set(true);
            com.codename1.ui.Form cur = com.codename1.ui.Display.getInstance().getCurrent();
            if (cur instanceof com.codename1.ui.Dialog) {
                ((com.codename1.ui.Dialog) cur).dispose();
            }
        });
    }
}
