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
import com.codename1.ui.layouts.BorderLayout;
import com.codename1.ui.layouts.BoxLayout;

import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.*;

class SheetTest extends UITestBase {

    @FormTest
    void showRegistersCurrentSheet() {
        implementation.setBuiltinSoundsEnabled(false);
        Form form = Display.getInstance().getCurrent();
        form.setLayout(new BorderLayout());

        Sheet sheet = new Sheet(null, "Primary");
        sheet.getContentPane().add(new Label("Content"));
        sheet.show(0);
        form.getAnimationManager().flush();
        flushSerialCalls();

        assertSame(sheet, Sheet.getCurrentSheet(), "Sheet should be current after showing");
    }

    @FormTest
    void parentChildNavigationUpdatesCurrentSheet() {
        implementation.setBuiltinSoundsEnabled(false);
        Form form = Display.getInstance().getCurrent();
        form.setLayout(new BorderLayout());

        Sheet parent = new Sheet(null, "Parent");
        Label parentLabel = new Label("Parent content");
        parent.getContentPane().add(parentLabel);
        parent.show(0);
        form.getAnimationManager().flush();
        flushSerialCalls();

        Sheet child = new Sheet(parent, "Child");
        Label childLabel = new Label("Child content");
        child.getContentPane().add(childLabel);
        child.show(0);
        form.getAnimationManager().flush();
        flushSerialCalls();

        child.back(0);
        awaitAnimations(form);

        assertSame(parent, Sheet.getCurrentSheet(), "Parent sheet should be restored after child back()");
        assertSame(parent, Sheet.findContainingSheet(parentLabel), "findContainingSheet should locate parent sheet");
    }

    private void awaitAnimations(Form form) {
        CountDownLatch latch = new CountDownLatch(1);
        form.getAnimationManager().flushAnimation(latch::countDown);
        form.getAnimationManager().flush();
        flushSerialCalls();
        try {
            latch.await(1, TimeUnit.SECONDS);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            fail("Interrupted while waiting for animations to finish");
        }
        flushSerialCalls();
    }

    @FormTest
    void allowCloseFlagCanBeToggled() {
        implementation.setBuiltinSoundsEnabled(false);
        Form form = Display.getInstance().getCurrent();
        form.setLayout(new BorderLayout());

        Sheet sheet = new Sheet(null, "Configurable");
        sheet.getContentPane().add(new Label("Content"));
        sheet.setAllowClose(false);
        assertFalse(sheet.isAllowClose(), "Sheet should report allowClose=false when disabled");

        sheet.setAllowClose(true);
        assertTrue(sheet.isAllowClose(), "Sheet should report allowClose=true when re-enabled");

        form.getAnimationManager().flush();
        assertNull(Sheet.getCurrentSheet(), "No sheet should remain after backing out");
    }

    @FormTest
    void titleComponentCanBeCustomized() {
        implementation.setBuiltinSoundsEnabled(false);
        Form form = Display.getInstance().getCurrent();
        form.setLayout(new BorderLayout());

        Sheet sheet = new Sheet(null, "Default Title");
        Container customTitle = BoxLayout.encloseY(
                new Label("Icon"),
                new Label("Custom Title")
        );
        sheet.setTitleComponent(customTitle);

        assertSame(customTitle, sheet.getTitleComponent(), "Custom title component should be installed");
        assertEquals("Default Title", sheet.getTitle(), "getTitle() should still return default title label text");

        sheet.show(0);
        form.getAnimationManager().flush();
        flushSerialCalls();

        assertSame(sheet, Sheet.findContainingSheet(customTitle), "Custom title component should be in the sheet hierarchy");

        sheet.setTitle("Updated");
        assertEquals("Updated", sheet.getTitle(), "setTitle() should update default title label text");

        sheet.setTitleComponent(null);
        assertNotNull(sheet.getTitleComponent(), "Resetting title component should restore default title label");
    }

    @FormTest
    void centeredSheetHonoursSetWidthAndGrowsOnRevalidate() {
        implementation.setBuiltinSoundsEnabled(false);
        Form form = Display.getInstance().getCurrent();
        form.setLayout(new BorderLayout());
        form.revalidate();

        Sheet sheet = new Sheet(null, "Centered");
        sheet.setPosition(BorderLayout.CENTER);
        sheet.setWidth(form.getWidth() / 2);
        sheet.show(0);
        form.getAnimationManager().flush();
        flushSerialCalls();
        assertEquals(form.getWidth() / 2, sheet.getWidth(), "setWidth before show() sets a centred sheet's width");

        int before = sheet.getHeight();
        for (int i = 0; i < 6; i++) {
            sheet.getContentPane().add(new Label("Loaded row " + i));
        }
        sheet.getContentPane().revalidate();
        sheet.revalidate();
        form.getAnimationManager().flush();
        flushSerialCalls();
        assertTrue(sheet.getHeight() > before, "a centred sheet re-measures on revalidate: " + before + " -> " + sheet.getHeight());
        assertEquals(form.getWidth() / 2, sheet.getWidth());
    }
}
