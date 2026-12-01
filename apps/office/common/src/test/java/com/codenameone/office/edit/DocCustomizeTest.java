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

/// Draft view, digit shapes, the Researcher without a model, and the ribbon and keyboard
/// customizations kept in Preferences.
@CodenameOneTest
public class DocCustomizeTest {
    @AfterEach
    public void reset() {
        Preferences.set("office.ribbon.hidden", "");
        Preferences.set("office.ribbon.order.View", "");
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
    public void ribbonHidesAndReorders() throws Throwable {
        DocCommandsTest.onEdt(() -> {
            DocCommandsTest.Doc d = new DocCommandsTest.Doc();
            assertNull(d.run("tools.customizeRibbon", "hide view.webLayout"));
            assertFalse(contains(d.set.groups("View"), "view.webLayout"));
            assertNull(d.run("tools.customizeRibbon", "order View: view.draft"));
            assertEquals("view.draft", d.set.groups("View").get(0).get(0).getId());
            assertNotNull(d.run("tools.customizeRibbon", "hide no.such"));
            DocCommandsTest.Doc again = new DocCommandsTest.Doc();
            assertFalse(contains(again.set.groups("View"), "view.webLayout"));
            assertEquals("view.draft", again.set.groups("View").get(0).get(0).getId());
            assertNull(d.run("tools.customizeRibbon", "reset"));
            assertTrue(contains(d.set.groups("View"), "view.webLayout"));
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
}
