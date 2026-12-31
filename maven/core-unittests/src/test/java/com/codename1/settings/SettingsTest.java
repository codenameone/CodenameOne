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
package com.codename1.settings;

import com.codename1.ui.events.ActionEvent;
import com.codename1.io.Preferences;
import com.codename1.io.Storage;
import com.codename1.junit.EdtTest;
import com.codename1.junit.UITestBase;
import com.codename1.ui.Command;
import com.codename1.ui.Form;

import java.util.ArrayList;
import java.util.List;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;

import static org.junit.jupiter.api.Assertions.*;

class SettingsTest extends UITestBase {
    private String originalLocation;

    @BeforeEach
    void setUpSettings() {
        Storage.setStorageInstance(null);
        Storage.getInstance().clearStorage();
        originalLocation = Preferences.getPreferencesLocation();
        Preferences.setPreferencesLocation("SettingsTest-" + System.nanoTime());
        Preferences.clearAll();
        for (Setting s : Settings.getAll()) {
            Settings.remove(s.getKey());
        }
        Settings.setDebugUnlock(DebugUnlock.tapSequence(7).unlockedInSimulator(false));
        Settings.setDebugUnlocked(false);
    }

    @AfterEach
    void tearDownSettings() {
        Preferences.clearAll();
        if (originalLocation != null) {
            Preferences.setPreferencesLocation(originalLocation);
        }
        for (Setting s : Settings.getAll()) {
            Settings.remove(s.getKey());
        }
        Settings.setDebugUnlock(DebugUnlock.tapSequence(7));
    }

    /// On a desktop a number is a field with arrows beside it, not a picker: the arrows
    /// step within the range and a typed value is clamped.
    @EdtTest
    void desktopIntegerIsAStepper() {
        implementation.setDesktop(true);
        try {
            IntSetting size = new IntSetting("size", "Size", 14, 10, 16);
            Settings.add(size);
            SettingsPanel panel = new SettingsPanel();
            com.codename1.ui.Form f = new com.codename1.ui.Form("S", new com.codename1.ui.layouts.BorderLayout());
            f.add(com.codename1.ui.layouts.BorderLayout.CENTER, panel);
            f.show();
            com.codename1.ui.Button up = (com.codename1.ui.Button) named(panel, "settingsStepper.size.up");
            com.codename1.ui.Button down = (com.codename1.ui.Button) named(panel, "settingsStepper.size.down");
            com.codename1.ui.TextField field = (com.codename1.ui.TextField) named(panel, "settingsStepper.size.field");
            assertNotNull(up, "an up arrow");
            assertNotNull(down, "a down arrow");
            assertNotNull(field, "a field");
            assertEquals("14", field.getText());
            // the arrows are one capsule, as NSStepper: the frame is the capsule's and the two
            // halves draw none of their own
            com.codename1.ui.Component capsule = named(panel, "settingsStepper.size.capsule");
            assertNotNull(capsule, "the arrows share one capsule");
            assertSame(capsule, up.getParent());
            assertSame(capsule, down.getParent());
            assertFalse(capsule.getStyle().getBorder().isEmptyBorder(), "the capsule is framed");
            assertTrue(up.getStyle().getBorder().isEmptyBorder(), "the up half has no frame of its own");
            assertTrue(down.getStyle().getBorder().isEmptyBorder(), "the down half has no frame of its own");
            ((SettingsPanel.Stepper) up.getParent().getParent()).step(1);
            assertEquals(15, size.get());
            assertEquals("15", field.getText());
            field.setText("99");
            ((SettingsPanel.Stepper) field.getParent()).commit();
            assertEquals(16, size.get(), "clamped to the maximum");
            assertFalse(up.isEnabled(), "no step past the maximum");
            field.setText("x");
            ((SettingsPanel.Stepper) field.getParent()).commit();
            assertEquals("16", field.getText(), "not a number puts the value back");
        } finally {
            implementation.setDesktop(false);
        }
    }

    /// Under a theme with no segment styles of its own the chosen segment is the selected
    /// toggle, and the rest do not look like filled buttons.
    @EdtTest
    void segmentsAreTogglesOfOneGroup() {
        ChoiceSetting theme = new ChoiceSetting("look", "Look", "a", new String[] {"a", "b", "c"}, null);
        theme.setPresentation(ChoiceSetting.SEGMENTED);
        Settings.add(theme);
        SettingsPanel panel = new SettingsPanel();
        com.codename1.ui.Form f = new com.codename1.ui.Form("S", new com.codename1.ui.layouts.BorderLayout());
        f.add(com.codename1.ui.layouts.BorderLayout.CENTER, panel);
        f.show();
        com.codename1.ui.RadioButton a = (com.codename1.ui.RadioButton) named(panel, "settingsSegment.look.a");
        com.codename1.ui.RadioButton b = (com.codename1.ui.RadioButton) named(panel, "settingsSegment.look.b");
        assertTrue(a.isSelected());
        assertFalse(b.isSelected());
        assertEquals("ToggleButton", a.getUIID());
        assertEquals("ToggleButton", b.getUIID(), "not a filled button");
        b.released();
        assertEquals("b", theme.get());
        assertTrue(b.isSelected());
        assertFalse(a.isSelected(), "one at a time");
        b.released();
        assertTrue(b.isSelected(), "the chosen one stays chosen when it is tapped again");
        assertEquals("b", theme.get());
    }

    /// The arrows have no fill of their own, so a filled button's light text colour would
    /// leave them invisible.
    @EdtTest
    void stepperArrowsAreDrawnInTheTextColour() {
        implementation.setDesktop(true);
        try {
            java.util.Hashtable theme = new java.util.Hashtable();
            theme.put("Button.fgColor", "ffffff");
            theme.put("Label.fgColor", "1d1b20");
            com.codename1.ui.plaf.UIManager.getInstance().addThemeProps(theme);
            Settings.add(new IntSetting("size", "Size", 14, 10, 16));
            SettingsPanel panel = new SettingsPanel();
            com.codename1.ui.Button up = (com.codename1.ui.Button) named(panel, "settingsStepper.size.up");
            assertEquals(0x1d1b20, up.getUnselectedStyle().getFgColor());
            assertNotNull(up.getIcon());
        } finally {
            implementation.setDesktop(false);
        }
    }

    private static com.codename1.ui.Component named(com.codename1.ui.Container c, String name) {
        for (com.codename1.ui.Component k : c) {
            if (name.equals(k.getName())) {
                return k;
            }
            if (k instanceof com.codename1.ui.Container) {
                com.codename1.ui.Component f = named((com.codename1.ui.Container) k, name);
                if (f != null) {
                    return f;
                }
            }
        }
        return null;
    }

    @EdtTest
    void valuesPersistThroughPreferences() {
        BooleanSetting dark = new BooleanSetting("dark", "Dark", false);
        assertFalse(dark.get());
        assertFalse(dark.isSet());
        dark.set(true);
        assertTrue(dark.get());
        assertTrue(Preferences.get("dark", false), "stored as a real boolean");
        dark.reset();
        assertFalse(dark.get());

        IntSetting size = new IntSetting("size", "Size", 14, 10, 24);
        size.set(99);
        assertEquals(24, size.get(), "clamped to the range");
        Preferences.set("size", 3);
        assertEquals(10, size.get(), "a stored value outside the range is clamped too");

        DoubleSetting scale = new DoubleSetting("scale", "Scale", 1.5, 1, 3);
        scale.set(2.25);
        assertEquals(2.25, scale.get(), 0);

        TextSetting nick = new TextSetting("nick", "Nick", null);
        assertNull(nick.get());
        nick.set("ada");
        assertEquals("ada", nick.get());
        nick.set(null);
        assertNull(nick.get());
    }

    @EdtTest
    void aValueOfAnotherTypeDoesNotBreakTheGetter() {
        // An older version stored "size" as text. Preferences' typed getter
        // would cast it, which on iOS is a crash rather than an exception.
        Preferences.set("size", "huge");
        IntSetting size = new IntSetting("size", "Size", 14, 10, 24);
        assertEquals(14, size.get());
        Preferences.set("flag", 7);
        assertFalse(new BooleanSetting("flag", "Flag", false).get());
    }

    @EdtTest
    void aChoiceAnswersOnlyItsChoices() {
        ChoiceSetting server = new ChoiceSetting("server", "Server", "prod",
                new String[] {"prod", "staging"}, new String[] {"Production", "Staging"});
        assertEquals("prod", server.get());
        assertEquals("Production", server.getValueAsString());
        server.set("staging");
        assertEquals(1, server.getSelectedIndex());
        Preferences.set("server", "retired");
        assertEquals("prod", server.get(), "a value no longer offered answers the default");
        assertThrows(IllegalArgumentException.class, () -> server.set("nope"));
    }

    @EdtTest
    void listenersHearEveryWritePath() {
        BooleanSetting dark = new BooleanSetting("dark", "Dark", false);
        final List<Boolean> seen = new ArrayList<Boolean>();
        SettingListener l = s -> seen.add(((BooleanSetting) s).get());
        dark.addChangeListener(l);
        dark.set(true);
        Preferences.set("dark", false);
        dark.set(false);
        assertEquals(2, seen.size(), "an unchanged write is not a change: " + seen);
        assertEquals(Boolean.TRUE, seen.get(0));
        dark.removeChangeListener(l);
        dark.set(true);
        assertEquals(2, seen.size());
    }

    @EdtTest
    void theBuilderRegistersAndReplacesByKey() {
        Settings.group("Display").bool("dark", "Dark", false).describe("Dark colors")
                .integer("size", "Size", 14, 10, 24)
                .debug().choice("server", "Server", "prod", "prod", "staging");
        assertEquals(3, Settings.getAll().size());
        assertEquals("Display", Settings.get("dark").getGroup());
        assertEquals("Dark colors", Settings.get("dark").getDescription());
        assertEquals(Setting.VISIBILITY_DEBUG, Settings.get("server").getVisibility());
        assertEquals(Setting.VISIBILITY_NORMAL, Settings.get("size").getVisibility());
        Settings.add(new BooleanSetting("dark", "Dark again", true));
        assertEquals(3, Settings.getAll().size(), "registering a key twice replaces it");
        assertEquals("Dark again", Settings.get("dark").getTitle());
    }

    @EdtTest
    void debugSettingsFollowThePolicy() {
        BooleanSetting verbose = new BooleanSetting("verbose", "Verbose", false);
        verbose.setVisibility(Setting.VISIBILITY_DEBUG);
        BooleanSetting tuning = new BooleanSetting("tuning", "Tuning", false);
        tuning.setVisibility(Setting.VISIBILITY_ADVANCED);

        assertFalse(Settings.isVisible(verbose, true));
        assertFalse(Settings.isVisible(tuning, false));
        assertTrue(Settings.isVisible(tuning, true));

        Settings.setDebugUnlocked(true);
        assertTrue(Settings.isVisible(verbose, false), "unlocking is remembered");

        Settings.setDebugUnlock(DebugUnlock.never());
        assertFalse(Settings.isDebugUnlocked(), "never wins over a remembered unlock");
        Settings.setDebugUnlock(DebugUnlock.always());
        Settings.setDebugUnlocked(false);
        assertTrue(Settings.isDebugUnlocked());
        assertThrows(IllegalStateException.class, () -> DebugUnlock.always().withPasscode("1"));
    }

    @EdtTest
    void tappingTheVersionUnlocksDebugSettings() {
        Settings.setDebugUnlock(DebugUnlock.tapSequence(3).unlockedInSimulator(false));
        Settings.group("Dev").debug().bool("verbose", "Verbose logging", false);
        Settings.setVersionText("MyApp 1.0");
        SettingsForm form = new SettingsForm(null);
        assertNull(find(form, "Verbose logging"));
        com.codename1.ui.Button version = (com.codename1.ui.Button) find(form, "MyApp 1.0");
        assertNotNull(version);
        version.released();
        version.released();
        assertFalse(Settings.isDebugUnlocked());
        version.released();
        assertTrue(Settings.isDebugUnlocked());
        assertNotNull(find(form, "Verbose logging"), "the screen rebuilds with the debug settings");
    }

    @EdtTest
    void theFormFiltersBySearchText() {
        Settings.group("Display").bool("dark", "Dark mode", false);
        Settings.group("Network").bool("cellular", "Use cellular data", true);
        SettingsForm form = new SettingsForm(null);
        assertNotNull(find(form, "Dark mode"));
        form.setFilter("cellular");
        assertNull(find(form, "Dark mode"));
        assertNotNull(find(form, "Use cellular data"));
    }

    @EdtTest
    void tabsShowOneSectionAndSwitchOnATap() {
        Settings.setGroupIcon("Display", com.codename1.ui.FontImage.MATERIAL_PALETTE);
        Settings.group("Display").bool("dark", "Dark mode", false);
        Settings.group("Network").bool("cellular", "Use cellular data", true);
        Settings.group("Expert").advanced().bool("trace", "Trace requests", false);
        SettingsPanel panel = new SettingsPanel();
        panel.setPresentation(SettingsPanel.TABS);
        assertEquals("Display", panel.getSection(), "the first section is chosen");
        assertNotNull(find(panel, "Dark mode"));
        assertNull(find(panel, "Use cellular data"));
        assertNull(find(panel, "Show advanced settings"), "a section is its own advanced gate");
        com.codename1.ui.Button tab = (com.codename1.ui.Button) find(panel, "Expert");
        assertNotNull(tab, "an advanced-only section still has a tab");
        tab.released();
        assertEquals("Expert", panel.getSection());
        assertNotNull(find(panel, "Trace requests"));
        assertNull(find(panel, "Dark mode"));
        assertNotNull(((com.codename1.ui.Button) find(panel, "Display")).getIcon(), "the icon set for it");
        panel.setFilter("cellular");
        assertNotNull(find(panel, "Use cellular data"), "searching looks through every section");
        Settings.setGroupIcon("Display", (char) 0);
        assertEquals(0, Settings.getGroupIcon("Display"));
    }

    @EdtTest
    void segmentedChoiceIsOneRowOfSegmentsPickedWithOneTap() {
        ChoiceSetting theme = new ChoiceSetting("theme", "Theme", "auto",
                new String[] {"light", "dark", "auto"}, new String[] {"Light", "Dark", "Automatic"});
        assertEquals(ChoiceSetting.PICKER, theme.getPresentation(), "a picker unless asked otherwise");
        assertSame(theme, theme.setPresentation(ChoiceSetting.SEGMENTED));
        Settings.add(theme);
        SettingsPanel panel = new SettingsPanel();
        com.codename1.ui.Button dark = (com.codename1.ui.Button) find(panel, "Dark");
        com.codename1.ui.Button auto = (com.codename1.ui.Button) find(panel, "Automatic");
        assertNotNull(dark, "every choice is a segment on the screen");
        assertNotNull(find(panel, "Light"));
        assertFalse(dark instanceof com.codename1.ui.spinner.Picker, "a segment, not a picker");
        assertSame(dark.getParent(), auto.getParent(), "the segments share one track");
        assertTrue(((com.codename1.ui.RadioButton) auto).isSelected(), "the chosen segment is marked");
        assertFalse(((com.codename1.ui.RadioButton) dark).isSelected());
        dark.released();
        assertEquals("dark", theme.get(), "one tap stores the choice");
        assertEquals(auto.getUIID(), ((com.codename1.ui.Button) find(panel, "Light")).getUIID());
        assertTrue(((com.codename1.ui.RadioButton) dark).isSelected(), "the mark moved to the tapped segment");
        assertFalse(((com.codename1.ui.RadioButton) auto).isSelected());
        try {
            theme.setPresentation(7);
            fail("an unknown presentation is refused");
        } catch (IllegalArgumentException expected) {
            // refused
        }
    }

    @EdtTest
    void navigationOpensASectionAndBackReturnsToTheList() {
        Settings.group("Display").bool("dark", "Dark mode", false);
        Settings.group("Network").bool("cellular", "Use cellular data", true);
        SettingsForm form = new SettingsForm(new Form());
        form.getPanel().setPresentation(SettingsPanel.NAVIGATION);
        assertNull(find(form, "Dark mode"), "the list of sections shows first");
        ((com.codename1.ui.Button) find(form, "Network")).released();
        assertEquals("Network", form.getPanel().getSection());
        assertEquals("Network", form.getTitle());
        assertNotNull(find(form, "Use cellular data"));
        assertNull(find(form, "Dark mode"));
        form.getBackCommand().actionPerformed(null);
        assertNull(form.getPanel().getSection());
        assertNotNull(find(form, "Display"));
    }

    @EdtTest
    void replacingASettingDetachesTheOldOne() {
        final int[] oldCalls = new int[1];
        BooleanSetting first = new BooleanSetting("replaced", "Replaced", false);
        first.addChangeListener(s -> oldCalls[0]++);
        Settings.add(first);
        Settings.add(new BooleanSetting("replaced", "Replaced", false));
        first.set(true);
        assertEquals(0, oldCalls[0]);
        Settings.remove("replaced");
        com.codename1.io.Preferences.delete("replaced");
    }

    @EdtTest
    void listenersStillReceiveThePriorValueAsText() {
        final Object[] prior = new Object[1];
        com.codename1.io.Preferences.set("priorText", true);
        com.codename1.io.PreferenceListener l = (k, p, n) -> prior[0] = p;
        com.codename1.io.Preferences.addPreferenceListener("priorText", l);
        com.codename1.io.Preferences.set("priorText", false);
        assertEquals("true", prior[0]);
        com.codename1.io.Preferences.removePreferenceListener("priorText", l);
        com.codename1.io.Preferences.delete("priorText");
    }

    @EdtTest
    void deferredWorkRunsAtOnceWhenTheDisplayIsUp() {
        // The generated registrations load their fields through this hook; the
        // display is initialized here, so it must not queue the work for an init
        // that already happened.
        final boolean[] ran = new boolean[1];
        com.codename1.ui.Display.callWhenInitialized(() -> ran[0] = true);
        assertTrue(ran[0]);
    }

    @EdtTest
    void theCommandCarriesTheSettingsRole() {
        Command c = Settings.createCommand();
        assertEquals(Command.DESKTOP_ROLE_SETTINGS, c.getDesktopRole());
        Form f = new Form("Main");
        Command installed = Settings.install(f);
        assertTrue(f.getToolbar().getAllNativeMenuCommands().contains(installed));
    }

    private static com.codename1.ui.Component find(com.codename1.ui.Container root, String text) {
        for (int i = 0; i < root.getComponentCount(); i++) {
            com.codename1.ui.Component c = root.getComponentAt(i);
            if (c instanceof com.codename1.ui.Label && text.equals(((com.codename1.ui.Label) c).getText())) {
                return c;
            }
            if (c instanceof com.codename1.ui.Container) {
                com.codename1.ui.Component inner = find((com.codename1.ui.Container) c, text);
                if (inner != null) {
                    return inner;
                }
            }
        }
        return null;
    }

    /// Clicking into a number's field and out again types nothing, so it changes nothing: a
    /// value between two steps is a valid one.
    @EdtTest
    void leavingAStepperUntouchedKeepsItsValue() {
        implementation.setDesktop(true);
        try {
            IntSetting size = new IntSetting("size", "Size", 5, 0, 100);
            size.setStep(10);
            Settings.add(size);
            SettingsPanel panel = new SettingsPanel();
            com.codename1.ui.TextField field = (com.codename1.ui.TextField) named(panel, "settingsStepper.size.field");
            ((SettingsPanel.Stepper) field.getParent()).commit();
            assertEquals(5, size.get());
            field.setText("27");
            ((SettingsPanel.Stepper) field.getParent()).commit();
            assertEquals(20, size.get(), "a typed one goes to its step");
        } finally {
            implementation.setDesktop(false);
        }
    }

    /// A setting that names no group is still reachable when the settings are shown by section.
    @EdtTest
    void settingsWithNoGroupHaveASection() {
        BooleanSetting grouped = new BooleanSetting("a", "A", true);
        grouped.setGroup("Look");
        Settings.add(grouped);
        Settings.add(new BooleanSetting("b", "B", true));
        SettingsPanel panel = new SettingsPanel();
        assertEquals("[Look, General]", panel.sections().toString());
        panel.setPresentation(SettingsPanel.TABS);
        panel.setSection("General");
        assertNotNull(named(panel, "settingsTab.General"));
        assertEquals(1, switches(panel), "B and not A");
    }

    private static int switches(com.codename1.ui.Container c) {
        int n = 0;
        for (com.codename1.ui.Component k : c) {
            if (k instanceof com.codename1.components.Switch) {
                n++;
            } else if (k instanceof com.codename1.ui.Container) {
                n += switches((com.codename1.ui.Container) k);
            }
        }
        return n;
    }

    @com.codename1.junit.FormTest
    void aSectionOpenedWithNoFormBehindGoesBackToTheList() {
        Settings.add(new BooleanSetting("back.one", "One", true).setGroup("Network"));
        SettingsForm f = new SettingsForm(null);
        f.show();
        f.getPanel().setPresentation(SettingsPanel.NAVIGATION);
        assertNull(f.getBackCommand(), "the list has nowhere to go");
        f.getPanel().setSection("Network");
        assertNotNull(f.getBackCommand());
        assertEquals("Network", f.getTitle());
        f.getBackCommand().actionPerformed(new ActionEvent(f));
        assertNull(f.getPanel().getSection());
        assertNull(f.getBackCommand());
        f.getPanel().setSection("Network");
        f.getPanel().setPresentation(SettingsPanel.NAVIGATION);
        assertEquals(Settings.getTitle(), f.getTitle(), "the list again, under its own title");
    }

    @com.codename1.junit.FormTest
    void aPanelMadeBeforeItsSettingsSelectsTheFirstTab() {
        SettingsPanel p = new SettingsPanel();
        p.setPresentation(SettingsPanel.TABS);
        Settings.add(new BooleanSetting("tab.one", "One", true).setGroup("Network"));
        p.rebuild();
        assertNotNull(p.getSection());
    }

    @com.codename1.junit.FormTest
    void anUntouchedFieldKeepsAValueSetElsewhere() {
        implementation.setDesktop(true);
        try {
            IntSetting size = new IntSetting("other", "Other", 10, 0, 100);
            size.setStep(10);
            Settings.add(size);
            SettingsPanel panel = new SettingsPanel();
            com.codename1.ui.TextField field = (com.codename1.ui.TextField) named(panel, "settingsStepper.other.field");
            size.set(20);
            ((SettingsPanel.Stepper) field.getParent()).commit();
            assertEquals(20, size.get());
            assertEquals("20", field.getText());
        } finally {
            implementation.setDesktop(false);
        }
    }

    @com.codename1.junit.FormTest
    void debugSettingsCanBeHiddenAgainFromTheSectionList() {
        Settings.add(new BooleanSetting("dbg.one", "One", true).setGroup("Network"));
        SettingsPanel p = new SettingsPanel();
        p.setPresentation(SettingsPanel.NAVIGATION);
        assertFalse(texts(p).contains("Hide debug settings"));
        Settings.setDebugUnlocked(true);
        p.rebuild();
        assertTrue(texts(p).contains("Hide debug settings"));
    }

    private static String texts(com.codename1.ui.Container c) {
        StringBuilder b = new StringBuilder();
        for (com.codename1.ui.Component x : c) {
            if (x instanceof com.codename1.ui.Label) {
                b.append(((com.codename1.ui.Label) x).getText()).append('\n');
            } else if (x instanceof com.codename1.ui.Container) {
                b.append(texts((com.codename1.ui.Container) x));
            }
        }
        return b.toString();
    }

    @EdtTest
    void aSectionThatGoesOrArrivesIsAnnounced() {
        final SettingsPanel panel = new SettingsPanel();
        panel.setPresentation(SettingsPanel.TABS);
        final int[] fired = new int[1];
        panel.addSectionListener(new com.codename1.ui.events.ActionListener<com.codename1.ui.events.ActionEvent>() {
            @Override
            public void actionPerformed(com.codename1.ui.events.ActionEvent e) {
                fired[0]++;
            }
        });
        IntSetting size = new IntSetting("size", "Size", 5, 0, 100);
        size.setGroup("Looks");
        Settings.add(size);
        panel.rebuild();
        assertEquals("Looks", panel.getSection());
        assertEquals(1, fired[0], "the first section arrived");
        panel.rebuild();
        assertEquals(1, fired[0], "nothing changed");
        panel.setPresentation(SettingsPanel.LIST);
        fired[0] = 0;
        panel.setPresentation(SettingsPanel.TABS);
        assertEquals(1, fired[0], "announced once");
        panel.setPresentation(SettingsPanel.NAVIGATION);
        panel.setSection("Looks");
        fired[0] = 0;
        Settings.remove("size");
        panel.rebuild();
        assertNull(panel.getSection(), "back to the list");
        assertEquals(1, fired[0]);
    }

    @EdtTest
    void aStepperTakesAMinusOnlyBelowZero() {
        implementation.setDesktop(true);
        try {
            Settings.add(new IntSetting("offset", "Offset", 0, -10, 10));
            Settings.add(new IntSetting("size", "Size", 5, 0, 10));
            SettingsPanel panel = new SettingsPanel();
            com.codename1.ui.TextField offset = (com.codename1.ui.TextField) named(panel, "settingsStepper.offset.field");
            com.codename1.ui.TextField size = (com.codename1.ui.TextField) named(panel, "settingsStepper.size.field");
            assertTrue(offset.validChar("-"));
            assertTrue(offset.validChar("7"));
            assertFalse(offset.validChar("x"));
            assertFalse(size.validChar("-"));
        } finally {
            implementation.setDesktop(false);
        }
    }

    @EdtTest
    void aPanelInATinyAreaHasNoNegativeHeight() {
        SettingsPanel panel = new SettingsPanel();
        panel.setPresentation(SettingsPanel.TABS);
        panel.setFitArea(200, 5);
        assertTrue(panel.getPreferredH() >= 0, "" + panel.getPreferredH());
    }

    @EdtTest
    void aWideControlGoesUnderItsTitleByTheWidthOfThePanel() {
        ChoiceSetting theme = new ChoiceSetting("theme", "Theme", "auto",
                new String[] {"light", "dark", "auto"}, new String[] {"Light", "Dark", "Automatic"});
        theme.setPresentation(ChoiceSetting.SEGMENTED);
        Settings.add(theme);
        SettingsPanel panel = new SettingsPanel();
        com.codename1.ui.Component track = find(panel, "Dark").getParent();
        com.codename1.ui.Container box = track.getParent();
        com.codename1.ui.layouts.BorderLayout row = (com.codename1.ui.layouts.BorderLayout) box.getParent().getLayout();
        int w = track.getPreferredW();
        panel.setHeight(400);
        panel.setWidth(w * 4);
        panel.layoutContainer();
        assertSame(box, row.getEast(), "room for it beside the title");
        panel.setWidth(w * 2);
        panel.layoutContainer();
        assertSame(box, row.getSouth());
        assertNull(row.getEast());
        assertSame(track, find(panel, "Dark").getParent(), "the control itself did not move");
        panel.setPresentation(SettingsPanel.TABS);
        panel.setFitArea(w * 4, 400);
        row = (com.codename1.ui.layouts.BorderLayout) find(panel, "Dark").getParent().getParent().getParent().getLayout();
        assertNotNull(row.getEast());
        panel.setFitArea(w * 2, 400);
        assertNotNull(row.getSouth(), "the area it fits in is narrower now");
    }

    @com.codename1.junit.FormTest
    void aNumberTypedIsKeptWhenItsWindowCloses() {
        implementation.setDesktop(true);
        try {
            IntSetting size = new IntSetting("typed", "Typed", 10, 0, 100);
            Settings.add(size);
            com.codename1.ui.Form form = new com.codename1.ui.Form(new com.codename1.ui.layouts.BorderLayout());
            SettingsPanel panel = new SettingsPanel();
            form.add(com.codename1.ui.layouts.BorderLayout.CENTER, panel);
            form.show();
            flushSerialCalls();
            com.codename1.ui.TextField field = (com.codename1.ui.TextField) named(panel, "settingsStepper.typed.field");
            field.setText("27");
            new com.codename1.ui.Form().show();
            flushSerialCalls();
            flushSerialCalls();
            assertEquals(27, size.get());
        } finally {
            implementation.setDesktop(false);
        }
    }

    @com.codename1.junit.FormTest
    void aValueSetAfterTheWindowClosedIsTheOneThatStays() {
        implementation.setDesktop(true);
        try {
            IntSetting size = new IntSetting("later", "Later", 10, 0, 100);
            Settings.add(size);
            com.codename1.ui.Form form = new com.codename1.ui.Form(new com.codename1.ui.layouts.BorderLayout());
            SettingsPanel panel = new SettingsPanel();
            form.add(com.codename1.ui.layouts.BorderLayout.CENTER, panel);
            form.show();
            flushSerialCalls();
            ((com.codename1.ui.TextField) named(panel, "settingsStepper.later.field")).setText("27");
            new com.codename1.ui.Form().show();
            size.set(50);
            flushSerialCalls();
            flushSerialCalls();
            assertEquals(50, size.get());
        } finally {
            implementation.setDesktop(false);
        }
    }
}
