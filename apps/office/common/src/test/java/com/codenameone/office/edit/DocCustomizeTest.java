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
import com.codename1.wordprocessing.LayoutPainter;
import com.codenameone.office.ai.AiSettings;
import com.codenameone.office.commands.OfficeCommand;
import java.util.List;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/// Draft view, digit shapes, the Researcher without a model, and the keyboard
/// customizations kept in Preferences.
@CodenameOneTest
public class DocCustomizeTest {
    @AfterEach
    public void reset() {
        Preferences.set("office.keys", "");
        Preferences.set("office.numerals", "arabic");
    }

    @Test
    public void draftAndNumerals() throws Throwable {
        DocCommandsTest.onEdt(() -> {
            DocCommandsTest.Doc d = new DocCommandsTest.Doc();
            assertNull(d.run("view.draft", null));
            assertTrue(d.view.isDraft());
            assertTrue(d.set.get("view.draft").isOn());
            assertFalse(d.set.get("view.webLayout").isOn());
            d.view.typeText("still edits");
            assertTrue(d.view.getModel().getDocument().plainText().contains("still edits"));
            assertNull(d.run("view.printLayout", null));
            assertFalse(d.view.isDraft());
            assertNull(d.run("view.numeral", "hindi"));
            assertEquals(LayoutPainter.NUMERALS_HINDI, d.view.getNumerals());
            assertEquals("hindi", Preferences.get("office.numerals", ""));
            assertNotNull(d.run("view.numeral", "roman"));
            // the setting is kept: a new editor starts with it
            DocCommandsTest.Doc again = new DocCommandsTest.Doc();
            assertEquals(LayoutPainter.NUMERALS_HINDI, again.view.getNumerals());
        });
    }

    @Test
    public void researcherSaysWhenNoModel() throws Throwable {
        DocCommandsTest.onEdt(() -> {
            AiSettings.useDownloaded("dir-not-installed");
            DocCommandsTest.Doc d = new DocCommandsTest.Doc();
            String why = d.run("references.researcher", "tides");
            assertNotNull(why);
            assertTrue(why.contains("No model"), why);
        });
    }

    @Test
    public void keyBindingsDispatch() throws Throwable {
        DocCommandsTest.onEdt(() -> {
            DocCommandsTest.Doc d = new DocCommandsTest.Doc();
            assertNull(d.run("tools.customizeKeyboard", "D view.draft"));
            assertEquals("view.draft", d.set.boundTo('D'));
            assertTrue(d.set.dispatchKey('D'));
            assertTrue(d.view.isDraft());
            assertFalse(d.set.dispatchKey('Q'));
            DocCommandsTest.Doc again = new DocCommandsTest.Doc();
            assertEquals("view.draft", again.set.boundTo('D'));
            assertNull(d.run("tools.customizeKeyboard", "D"));
            assertNull(d.set.boundTo('D'));
            assertNotNull(d.run("tools.customizeKeyboard", "D no.such"));
        });
    }

    private static boolean contains(List<List<OfficeCommand>> groups, String id) {
        for (List<OfficeCommand> g : groups) {
            for (OfficeCommand c : g) {
                if (c.getId().equals(id)) {
                    return true;
                }
            }
        }
        return false;
    }

    @Test
    public void shortcutsWithModifiers() throws Throwable {
        DocCommandsTest.onEdt(() -> {
            DocCommandsTest.Doc d = new DocCommandsTest.Doc();
            assertNull(d.run("tools.customizeKeyboard", "Ctrl+Shift+d view.draft"));
            com.codenameone.office.commands.KeyChord chord = new com.codenameone.office.commands.KeyChord(
                    com.codenameone.office.commands.KeyChord.CTRL | com.codenameone.office.commands.KeyChord.SHIFT, 'D');
            assertEquals("view.draft", d.set.boundTo(chord));
            assertEquals("Ctrl+Shift+D", d.set.chordFor("view.draft").toString());
            assertFalse(d.set.dispatchKey('D'), "the plain key does not run it");
            assertFalse(d.set.dispatchKey(com.codenameone.office.commands.KeyChord.CTRL, 'D'),
                    "nor with only some of the modifiers");
            // Ctrl with a letter may arrive as its control character
            assertTrue(d.set.dispatchKey(com.codenameone.office.commands.KeyChord.CTRL
                    | com.codenameone.office.commands.KeyChord.SHIFT, 4));
            assertTrue(d.view.isDraft());
            // kept across editors
            DocCommandsTest.Doc again = new DocCommandsTest.Doc();
            assertEquals("view.draft", again.set.boundTo(chord));
            // built-in shortcuts and another command's are conflicts
            String why = d.run("tools.customizeKeyboard", "Cmd+C view.draft");
            assertNotNull(why);
            assertTrue(why.contains("Copy"), why);
            why = d.run("tools.customizeKeyboard", "Ctrl+Shift+D view.printLayout");
            assertNotNull(why);
            assertTrue(why.contains("already runs"), why);
            assertNotNull(d.run("tools.customizeKeyboard", "Hyper+D view.draft"));
            // a new shortcut replaces the command's old one
            assertNull(d.run("tools.customizeKeyboard", "Alt+F5 view.draft"));
            assertNull(d.set.boundTo(chord));
            assertEquals("Alt+F5", d.set.chordFor("view.draft").toString());
            assertNull(d.run("tools.customizeKeyboard", "reset"));
            assertNull(d.set.chordFor("view.draft"));
            assertEquals("", Preferences.get("office.keys", ""));
        });
    }

    @Test
    public void shortcutsEditorCapturesTheNextKey() throws Throwable {
        DocCommandsTest.onEdt(() -> {
            DocCommandsTest.Doc d = new DocCommandsTest.Doc();
            com.codename1.ui.Label status = new com.codename1.ui.Label();
            com.codename1.ui.Container list = com.codenameone.office.commands.ShortcutsDialog.content(d.set, status);
            com.codenameone.office.commands.ShortcutsDialog.KeyCapture field = null;
            for (int i = 0; i < list.getComponentCount(); i++) {
                com.codename1.ui.Container row = (com.codename1.ui.Container) list.getComponentAt(i);
                if ("view.draft".equals(row.getName())) {
                    field = (com.codenameone.office.commands.ShortcutsDialog.KeyCapture) row.getComponentAt(1);
                }
            }
            assertNotNull(field, "every command is listed");
            assertEquals("None", field.getText());
            field.arm();
            // a modifier pressed alone keeps the field waiting
            field.capture(new com.codenameone.office.commands.KeyChord(
                    com.codenameone.office.commands.KeyChord.META, 0));
            assertTrue(field.isArmed());
            field.capture(new com.codenameone.office.commands.KeyChord(
                    com.codenameone.office.commands.KeyChord.META, 'k'));
            assertFalse(field.isArmed());
            assertEquals("Cmd+K", field.getText());
            assertEquals("view.draft", d.set.boundTo(new com.codenameone.office.commands.KeyChord(
                    com.codenameone.office.commands.KeyChord.META, 'K')));
            field.arm();
            field.capture(new com.codenameone.office.commands.KeyChord(
                    com.codenameone.office.commands.KeyChord.CTRL, 'v'));
            assertTrue(status.getText().contains("Paste"), status.getText());
            assertEquals("Cmd+K", field.getText(), "a conflict keeps the old shortcut");
        });
    }
}
