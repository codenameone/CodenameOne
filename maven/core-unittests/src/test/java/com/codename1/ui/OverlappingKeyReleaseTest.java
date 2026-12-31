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
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;

/// Fast typing overlaps keys: the next goes down before the last comes up, often two or three
/// deep. Display used to remember only the last two keys pressed and dropped any other release,
/// so a-down b-down c-down a-up lost the release of `a` -- and a text field, which opens its editor on a
/// release, opened on `b` and lost the `a`.
class OverlappingKeyReleaseTest extends UITestBase {

    /// Records the key events that reach it.
    private static final class Keys extends Component {
        final List<Integer> pressed = new ArrayList<Integer>();
        final List<Integer> released = new ArrayList<Integer>();

        Keys() {
            setFocusable(true);
        }

        @Override
        public void keyPressed(int keyCode) {
            pressed.add(keyCode);
        }

        @Override
        public void keyReleased(int keyCode) {
            released.add(keyCode);
        }
    }

    private Keys shown() {
        Keys keys = new Keys();
        Form form = new Form("keys", new BorderLayout());
        form.add(BorderLayout.CENTER, keys);
        form.show();
        keys.requestFocus();
        DisplayTest.flushEdt();
        return keys;
    }

    private static List<Integer> codes(int... c) {
        List<Integer> out = new ArrayList<Integer>();
        for (int i : c) {
            out.add(i);
        }
        return out;
    }

    @Test
    void everyReleaseOfThreeOverlappingKeysArrives() {
        Keys keys = shown();
        Display d = Display.getInstance();
        d.keyPressed('a');
        d.keyPressed('b');
        d.keyPressed('c');
        d.keyReleased('a');
        d.keyReleased('b');
        d.keyReleased('c');
        DisplayTest.flushEdt();
        assertEquals(codes('a', 'b', 'c'), keys.pressed);
        assertEquals(codes('a', 'b', 'c'), keys.released, "a key released third-last is still released");
    }

    @Test
    void releasesInAnyOrderArriveOnce() {
        Keys keys = shown();
        Display d = Display.getInstance();
        d.keyPressed('w');
        d.keyPressed('x');
        d.keyPressed('y');
        d.keyPressed('z');
        d.keyReleased('y');
        d.keyReleased('w');
        d.keyReleased('z');
        d.keyReleased('x');
        d.keyReleased('x');
        DisplayTest.flushEdt();
        assertEquals(codes('y', 'w', 'z', 'x'), keys.released, "a second release of x had no press left");
    }

    @Test
    void aKeyHeldWhileTheFormChangesGoesToTheNewFormNextTime() {
        Display d = Display.getInstance();
        Keys first = shown();
        d.keyPressed('q');
        DisplayTest.flushEdt();
        Keys second = shown();
        d.keyReleased('q');
        DisplayTest.flushEdt();
        assertEquals(codes('q'), first.pressed);
        assertEquals(codes(), second.released, "the new form never saw q go down");
        assertEquals(codes(), first.released);

        // q's release went nowhere, and the press it left behind must not take the next q
        // to the form that is gone
        d.keyPressed('q');
        d.keyReleased('q');
        DisplayTest.flushEdt();
        assertEquals(codes('q'), second.pressed, "the next q goes to the form on screen");
        assertEquals(codes('q'), second.released);
        assertEquals(codes('q'), first.pressed);
    }
}
