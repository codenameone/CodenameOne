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
import com.codename1.ui.Container;
import com.codename1.ui.layouts.BorderLayout;
import com.codename1.wordprocessing.Inline;
import com.codename1.wordprocessing.Paragraph;
import com.codename1.wordprocessing.Picture;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/// The View tab's page arrangements and windows, WordArt and macro recording.
@CodenameOneTest
public class DocViewModesTest {
    @AfterEach
    public void reset() {
        MacroRecorder.setRecording(null);
    }

    @Test
    public void pagesArrangeAndMarksToggle() throws Throwable {
        DocCommandsTest.onEdt(() -> {
            DocCommandsTest.Doc d = new DocCommandsTest.Doc();
            assertNull(d.run("view.multiplePages", "3"));
            assertEquals(3, d.view.getPagesAcross());
            assertTrue(d.set.get("view.multiplePages").isOn());
            assertNotNull(d.run("view.multiplePages", "zero"));
            assertNull(d.run("view.sideToSide", null));
            assertEquals(0, d.view.getPagesAcross());
            assertTrue(d.set.get("view.sideToSide").isOn());
            assertNull(d.run("view.vertical", null));
            assertEquals(1, d.view.getPagesAcross());
            assertNull(d.run("view.marks", null));
            assertTrue(d.view.isShowMarks());
            assertNull(d.run("view.marks", null));
            assertFalse(d.view.isShowMarks());
        });
    }

    @Test
    public void rulerSplitFocusAndReader() throws Throwable {
        DocCommandsTest.onEdt(() -> {
            DocCommandsTest.Doc d = new DocCommandsTest.Doc();
            Container shell = new Container(new BorderLayout());
            shell.add(BorderLayout.CENTER, d.view);
            assertNull(d.run("view.ruler", null));
            assertTrue(d.set.get("view.ruler").isOn());
            assertNull(d.run("view.split", null));
            assertTrue(d.set.get("view.split").isOn());
            // both panes sit inside the shell, over the same model
            Container panes = d.view.getParent();
            assertEquals(2, panes.getComponentCount());
            com.codename1.wordprocessing.DocumentView other =
                    (com.codename1.wordprocessing.DocumentView) panes.getComponentAt(1);
            assertTrue(other.getModel() == d.view.getModel());
            assertNull(d.run("view.split", null));
            assertFalse(d.set.get("view.split").isOn());
            assertNull(d.run("view.ruler", null));
            assertTrue(d.view.getParent().getParent() == shell);
            assertNull(d.run("view.focus", null));
            assertTrue(d.set.get("view.focus").isOn());
            assertNull(d.run("view.focus", null));
            assertNull(d.run("view.immersive", null));
            assertTrue(d.view.isReflow());
            assertFalse(d.view.isEditable());
            assertTrue(d.set.get("view.focus").isOn());
            assertNull(d.run("view.immersive", null));
            assertFalse(d.view.isReflow());
            assertTrue(d.view.isEditable());
        });
    }

    @Test
    public void wordArtInsertsAStyledTextBox() throws Throwable {
        DocCommandsTest.onEdt(() -> {
            DocCommandsTest.Doc d = new DocCommandsTest.Doc();
            assertNotNull(d.run("insert.wordArt", " "));
            assertNull(d.run("insert.wordArt", "Big title"));
            Picture art = null;
            for (Paragraph p : DocWalk.paragraphs(d.view.getModel().getDocument())) {
                for (int i = 0; i < p.text.length(); i++) {
                    Inline o = p.text.objectAt(i);
                    if (o instanceof Picture && ((Picture) o).shape != null) {
                        art = (Picture) o;
                    }
                }
            }
            assertNotNull(art);
            assertTrue(art.shape.bold);
            assertTrue(art.shape.textSize >= 36);
        });
    }

    @Test
    public void recordedCommandsReplayAsAScript() throws Throwable {
        DocCommandsTest.onEdt(() -> {
            DocCommandsTest.Doc d = new DocCommandsTest.Doc();
            assertNull(d.run("tools.recordMacro", null));
            assertTrue(d.set.get("tools.recordMacro").isOn());
            assertNull(d.run("view.zoom", "150"));
            assertNull(d.run("view.marks", null));
            String script = MacroRecorder.recording().peek();
            assertEquals("office.run(\"view.zoom\", \"150\");\noffice.run(\"view.marks\");\n", script);
            // running it again hands the recording to the script editor to save
            assertNull(d.run("tools.recordMacro", null));
            assertTrue(d.inserted.contains("scripts"));
            MacroRecorder.recording().stop();
            MacroRecorder.setRecording(null);
            assertNull(d.run("view.marks", null));
            assertFalse(d.set.get("tools.recordMacro").isOn());
            // replaying the lines runs the same commands
            d.view.setZoom(1);
            assertNull(d.set.run("view.zoom", "150"));
            assertEquals(1.5f, d.view.getZoom(), 0.01f);
        });
    }

    @Test
    public void newWindowSharesTheModel() throws Throwable {
        DocCommandsTest.onEdt(() -> {
            DocCommandsTest.Doc d = new DocCommandsTest.Doc();
            com.codename1.ui.Form before = com.codename1.ui.CN.getCurrentForm();
            assertNull(d.run("view.newWindow", null));
            com.codename1.ui.Form f = com.codename1.ui.CN.getCurrentForm();
            org.junit.jupiter.api.Assertions.assertNotSame(before, f);
            com.codename1.ui.Component c = ((BorderLayout) f.getContentPane().getLayout()).getCenter();
            org.junit.jupiter.api.Assertions.assertTrue(c instanceof com.codename1.wordprocessing.DocumentView);
            org.junit.jupiter.api.Assertions.assertSame(d.view.getModel(), ((com.codename1.wordprocessing.DocumentView) c).getModel());
        });
    }
}
