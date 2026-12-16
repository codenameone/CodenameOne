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
package com.codename1.ai.edit;

import com.codename1.art.ArtDocument;
import com.codename1.art.Raster;
import com.codename1.art.RasterNode;
import com.codename1.junit.UITestBase;
import org.junit.jupiter.api.Test;

import java.util.Arrays;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/// The ready-made editor drives the session's operations.
class MediaEditorTest extends UITestBase {
    @Test
    void panelsCropAndPreviewsWork() {
        ArtDocument doc = new ArtDocument(40, 20);
        int[] px = new int[800];
        Arrays.fill(px, 0xffff0000);
        doc.getRoot().add(new RasterNode(new Raster(0, 0, 40, 20, px)));
        EditSession s = new EditSession(doc);
        MediaEditor ed = new MediaEditor(s);
        for (int i = 0; i < MediaEditor.getPanelNames().size(); i++) {
            ed.showPanel(i);
        }
        assertNotNull(ed.filterPreview("sepia", 16));
        ed.cropToRatio(1);
        assertEquals(20, s.getDocument().getWidth(), 0);
        assertTrue(s.getModel().canUndo());
        assertNotNull(ed.imageLayer());
    }
}
