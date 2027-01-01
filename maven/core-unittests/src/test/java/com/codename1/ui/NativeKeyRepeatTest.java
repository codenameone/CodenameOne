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

import com.codename1.junit.UITestBase;
import com.codename1.ui.layouts.BorderLayout;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

import java.lang.reflect.Field;

import static org.junit.jupiter.api.Assertions.*;

/// A port that repeats held keys itself (the native Mac port) must not also get Display's
/// synthetic 10ms repeat: a missing or mismatched release left it typing a letter forever,
/// and every pointer press that briefly dropped the text session let the stream in.
class NativeKeyRepeatTest extends UITestBase {

    @AfterEach
    void restore() {
        implementation.setNativeKeyRepeat(false);
    }

    private static boolean repeatArmed() throws Exception {
        Field f = Display.class.getDeclaredField("keyRepeatCharged");
        f.setAccessible(true);
        return f.getBoolean(Display.getInstance());
    }

    private void showForm() {
        Form form = new Form("keys", new BorderLayout());
        form.add(BorderLayout.CENTER, new Label("x"));
        form.show();
        flushSerialCalls();
    }

    @Test
    void nativeRepeatPortArmsNoSyntheticRepeat() throws Exception {
        showForm();
        implementation.setNativeKeyRepeat(true);
        Display.getInstance().keyPressed('a');
        assertFalse(repeatArmed(), "a held letter must repeat only at the OS rate");
        Display.getInstance().keyReleased('a');
    }

    @Test
    void otherPortsKeepTheirRepeat() throws Exception {
        showForm();
        Display.getInstance().keyPressed('a');
        assertTrue(repeatArmed());
        Display.getInstance().keyReleased('a');
        assertFalse(repeatArmed());
    }

    @Test
    void pointerPressAndReleaseTypeNothingAfterAKeyWhoseReleaseWasLost() throws Exception {
        TextArea ta = new TextArea("");
        Form form = new Form("keys", new BorderLayout());
        form.add(BorderLayout.CENTER, ta);
        form.show();
        flushSerialCalls();
        implementation.setNativeKeyRepeat(true);
        Display.getInstance().keyPressed('a');
        // the release never arrives; a click follows
        Display.getInstance().pointerPressed(new int[] {5}, new int[] {5});
        Display.getInstance().pointerReleased(new int[] {5}, new int[] {5});
        flushSerialCalls();
        assertFalse(repeatArmed(), "nothing may keep re-sending the lost key through a click");
    }
}
