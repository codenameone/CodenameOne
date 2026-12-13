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

import com.codename1.art.ArtEditor;
import com.codename1.art.ArtModel;
import com.codename1.art.ArtView;
import com.codename1.art.ShapeNode;
import com.codename1.testing.junit.CodenameOneTest;
import com.codenameone.office.model.PartKind;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/// A drawing opens with the brush picked, and Cmd+Z and Shift+Cmd+Z on its canvas undo and
/// redo through the host's history, as the toolbar's Undo does.
@CodenameOneTest
public class DrawingKeysTest {
    @Test
    public void aDrawingOpensWithTheBrush() throws Throwable {
        DocCommandsTest.onEdt(() -> {
            PartEditors.DrawingEditor ed = (PartEditors.DrawingEditor) PartEditors.open(PartKind.DRAWING, PartKind.DRAWING.empty());
            assertEquals(ArtEditor.TOOL_BRUSH, ed.getEditor().getTool());
        });
    }

    @Test
    public void commandZUndoesAndShiftCommandZRedoes() throws Throwable {
        DocCommandsTest.onEdt(() -> {
            PartEditors.DrawingEditor ed = (PartEditors.DrawingEditor) PartEditors.open(PartKind.DRAWING, PartKind.DRAWING.empty());
            ArtView view = ed.getEditor().getView();
            // the port hands a Cmd combination only to a component that asks for it
            assertNotNull(view.getClientProperty("cn1$shortcutKeys"));
            ArtModel m = ed.getModel();
            m.add(ShapeNode.rect(10, 10, 80, 50, 6));
            int children = m.getDocument().getRoot().getChildren().size();
            assertFalse(view.handleShortcut('z', false, false), "a plain z is not a shortcut");
            assertTrue(view.handleShortcut('z', true, false));
            assertEquals(children - 1, m.getDocument().getRoot().getChildren().size(), "Cmd+Z undid the shape");
            assertTrue(view.handleShortcut('z', true, true));
            assertEquals(children, m.getDocument().getRoot().getChildren().size(), "Shift+Cmd+Z redid it");

            final int[] calls = new int[2];
            ed.setHistoryActions(() -> calls[0]++, () -> calls[1]++);
            view.handleShortcut('z', true, false);
            view.handleShortcut('z', true, true);
            assertEquals(1, calls[0], "the host's undo ran");
            assertEquals(1, calls[1], "the host's redo ran");
            assertEquals(children, m.getDocument().getRoot().getChildren().size(), "and not the model's own");
        });
    }
}
