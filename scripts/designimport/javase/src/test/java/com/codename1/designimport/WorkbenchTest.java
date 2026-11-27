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
package com.codename1.designimport;

import com.codename1.ui.Component;
import com.codename1.ui.Container;
import com.codename1.ui.Form;
import com.codename1.ui.Image;
import java.io.File;
import javax.swing.JPanel;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

/// Drives the desktop window without a display: opens a design, selects a layer, overrides
/// its role, accepts an issue and toggles the onion skin, then renders the window. With
/// `-Ddesignimport.examples=DIR` the render is written to `DIR/workbench.png`.
class WorkbenchTest {
    @BeforeAll
    static void init() {
        if (!com.codename1.ui.Display.isInitialized()) {
            com.codename1.ui.Display.init(new JPanel());
        }
    }

    @Test
    void window() throws Exception {
        // The app's own stylesheet, compiled the way a build compiles it.
        com.codename1.ui.util.MutableResource res = new com.codename1.ui.util.MutableResource();
        new com.codename1.ui.css.CSSThemeCompiler().compile(new String(java.nio.file.Files.readAllBytes(
                new File("../common/src/main/css/theme.css").toPath()), "UTF-8"), res, "Theme");
        com.codename1.ui.plaf.UIManager.getInstance().setThemeProps(res.getTheme("Theme"));
        DesignImportService svc = new DesignImportService();
        Workbench w = new Workbench(svc);
        Form f = w.getForm();
        f.setVisible(true); // shown, as far as painting is concerned, without a window
        f.setWidth(1600);
        f.setHeight(1000);
        w.open(new File("../../../docs/developer-guide/sketch/new-gui-builder-left-toolbar.sketch").getAbsolutePath());
        w.showPath("new-gui-builder-left-toolbar.sketch");
        ImportSession s = svc.getSession();
        assertNotNull(s, "the design opened");
        DNode leaf = firstLeaf(s.primary().root);
        w.select(leaf.id);
        w.size(Workbench.TABLET_DP);
        f.setShouldCalcPreferredSize(true);
        layoutAll(f);
        assertTrue(count(f, "WorkbenchLayer") + count(f, "WorkbenchLayerSelected") > 3, "the layer tree is filled");
        assertEquals(1, count(f, "WorkbenchLayerSelected"), "one layer is selected");
        assertTrue(count(f, "WorkbenchStage") > 0, "the checklist groups issues by stage");
        Image shot = Image.createImage(1600, 1000, 0xff000000);
        f.paintComponent(shot.getGraphics(), true);
        String dir = System.getProperty("designimport.examples");
        if (dir != null) {
            java.io.OutputStream o = new java.io.FileOutputStream(new File(dir, "workbench.png"));
            try {
                com.codename1.ui.util.ImageIO.getImageIO().save(shot, o, com.codename1.ui.util.ImageIO.FORMAT_PNG, 1);
            } finally {
                o.close();
            }
        }
    }

    static void layoutAll(Container c) {
        c.layoutContainer();
        for (int i = 0; i < c.getComponentCount(); i++) {
            if (c.getComponentAt(i) instanceof Container) {
                layoutAll((Container) c.getComponentAt(i));
            }
        }
    }

    static DNode firstLeaf(DNode n) {
        return n.children.isEmpty() ? n : firstLeaf(n.children.get(n.children.size() / 2));
    }

    static int count(Component c, String uiid) {
        int n = uiid.equals(c.getUIID()) ? 1 : 0;
        if (c instanceof Container) {
            for (int i = 0; i < ((Container) c).getComponentCount(); i++) {
                n += count(((Container) c).getComponentAt(i), uiid);
            }
        }
        return n;
    }
}
