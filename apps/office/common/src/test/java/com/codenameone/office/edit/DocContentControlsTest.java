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

import com.codename1.testing.junit.CodenameOneTest;
import com.codename1.wordprocessing.ContentControl;
import com.codename1.wordprocessing.TextPosition;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/// Content controls insert from their commands; a picked value, design mode and the properties
/// change the control at the caret.
@CodenameOneTest
public class DocContentControlsTest {
    @Test
    public void insertsPicksAndEdits() throws Throwable {
        DocCommandsTest.onEdt(() -> {
            DocCommandsTest.Doc d = new DocCommandsTest.Doc();
            DocContentControls cc = new DocContentControls(d.view);
            assertNull(d.set.run("developer.dropDown", "Small, Medium, Large"));
            TextPosition c = d.view.getCaret();
            ContentControl got = cc.atCaret();
            assertNotNull(got);
            assertEquals(ContentControl.DROP_DOWN, got.type);
            assertEquals(3, got.itemCount());
            assertNotNull(d.set.run("developer.comboBox", " , "));
            // the pick asks which value; answered here, or the modal menu waits on the EDT for
            // ever (it passed only while an earlier test happened to leave its answers set)
            com.codenameone.office.commands.Ask.setAnswers(new com.codenameone.office.commands.Ask.Answers() {
                public String value(String title) {
                    return null;
                }

                public int choice(String title, String[] labels) {
                    return -1;
                }

                public void told(String title, String text) {
                }
            });
            try {
                cc.pick(new TextPosition(c.paragraphId, c.offset - 1), got.withText(""));
            } finally {
                com.codenameone.office.commands.Ask.setAnswers(null);
            }
            assertNull(d.set.run("developer.properties", "size, Size, Pick one"));
            assertEquals("size", cc.atCaret().tag);
            assertEquals("Pick one", cc.atCaret().placeholder);
            assertNull(d.set.run("developer.repeatingSection", "One, Two"));
            assertEquals(2, cc.atCaret().itemCount());
            cc.setDesign(true);
            assertTrue(cc.atCaret().design);
            assertEquals(3, DocContentControls.date("2026-3-4").length);
            assertEquals(0, DocContentControls.date("2026-13-4").length);
            assertEquals(0, DocContentControls.date("soon").length);
        });
    }
}
