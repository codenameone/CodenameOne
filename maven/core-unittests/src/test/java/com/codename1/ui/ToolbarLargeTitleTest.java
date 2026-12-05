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
package com.codename1.ui;

import com.codename1.junit.FormTest;
import com.codename1.junit.UITestBase;
import com.codename1.ui.layouts.BoxLayout;

import static org.junit.jupiter.api.Assertions.*;

class ToolbarLargeTitleTest extends UITestBase {

    private static Form scrollingForm() {
        Form f = new Form("Inbox", BoxLayout.y());
        for (int i = 0; i < 80; i++) {
            f.add(new Label("Row " + i));
        }
        f.setToolbar(new Toolbar());
        f.setTitle("Inbox");
        return f;
    }

    @FormTest
    void largeTitleSitsAtTopAndFadesIntoBar() {
        Form f = scrollingForm();
        f.getToolbar().setLargeTitle(true);
        f.show();
        flushSerialCalls();
        f.revalidate();
        Component first = f.getContentPane().getComponentAt(0);
        assertTrue(first instanceof Label);
        assertEquals("Inbox", ((Label) first).getText());
        Component barTitle = f.getToolbar().getTitleComponent();
        assertEquals(0, barTitle.getStyle().getOpacity(), "bar title hidden while the large one shows");

        f.getContentPane().setScrollY(first.getY() + first.getHeight() + 5);
        assertEquals(255, barTitle.getStyle().getOpacity(), "bar title shown once the large one scrolled away");
        assertEquals(0, first.getStyle().getOpacity());

        f.setTitle("Archive");
        assertEquals("Archive", ((Label) first).getText());

        f.getToolbar().setLargeTitle(false);
        assertFalse(f.getContentPane().getComponentAt(0) == first);
        assertEquals(255, barTitle.getStyle().getOpacity());
    }

    @FormTest
    void collapsingHeaderParallaxAndRemoval() {
        Form f = scrollingForm();
        Container header = new Container();
        header.setPreferredH(400);
        f.getToolbar().setCollapsingHeader(header);
        f.show();
        flushSerialCalls();
        f.revalidate();
        Component holder = f.getContentPane().getComponentAt(0);
        assertTrue(holder instanceof Toolbar.ParallaxHolder);
        assertSame(holder, header.getParent());
        int y0 = header.getY();
        f.getContentPane().setScrollY(100);
        assertEquals(50, ((Toolbar.ParallaxHolder) holder).offset, "the header paints at half the scroll speed");
        f.getContentPane().revalidate();
        assertEquals(y0, header.getY(), "a relayout keeps the parallax, which is applied when painting");
        assertEquals(50, ((Toolbar.ParallaxHolder) holder).offset);
        f.getToolbar().setCollapsingHeader(null);
        assertNull(header.getParent());
        assertNull(holder.getParent());
    }

    @FormTest
    void borderLayoutContentPaneIsRefusedClearly() {
        final Form f = new Form("Map", new com.codename1.ui.layouts.BorderLayout());
        f.add(com.codename1.ui.layouts.BorderLayout.CENTER, new Label("map"));
        f.setToolbar(new Toolbar());
        f.show();
        flushSerialCalls();
        IllegalStateException e = assertThrows(IllegalStateException.class,
                new org.junit.jupiter.api.function.Executable() {
                    public void execute() {
                        f.getToolbar().setLargeTitle(true);
                    }
                });
        assertTrue(e.getMessage().contains("BoxLayout"));
        assertEquals(1, f.getContentPane().getComponentCount(), "nothing was injected");
    }

    @FormTest
    void largeTitleThenBorderLayoutIsLoggedAndSkipped() {
        // The large title is set before the toolbar reaches a form whose content pane
        // is a BorderLayout. The problem is found in the deferred install, which must
        // log and skip rather than throw on a later EDT cycle.
        Toolbar tb = new Toolbar();
        tb.setLargeTitle(true);
        Form f = new Form("Map", new com.codename1.ui.layouts.BorderLayout());
        f.setToolbar(tb);
        f.add(com.codename1.ui.layouts.BorderLayout.CENTER, new Label("map"));
        f.show();
        flushSerialCalls();
        assertEquals(1, f.getContentPane().getComponentCount(), "nothing was injected");
    }

    @FormTest
    void borderLayoutBeforeLargeTitleThrowsEagerly() {
        final Form f = new Form("Map", new com.codename1.ui.layouts.BorderLayout());
        f.setToolbar(new Toolbar());
        assertThrows(IllegalStateException.class,
                new org.junit.jupiter.api.function.Executable() {
                    public void execute() {
                        f.getToolbar().setLargeTitle(true);
                    }
                });
        assertFalse(f.getToolbar().isLargeTitle());
    }
}
