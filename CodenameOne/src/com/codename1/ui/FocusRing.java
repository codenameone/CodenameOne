/*
 * Copyright (c) 2012, Codename One and/or its affiliates. All rights reserved.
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

/// Where the ring is that shows a keyboard's place in a form or a window. Themes for phones
/// style no focus, so without the ring nobody could tell. It appears with a Tab, goes along with
/// the focus and is gone at the next press of a pointer.
final class FocusRing {
    private Component at;

    /// Whether the keyboard is in use. The focus is nowhere for a moment when what had it is taken
    /// away, and the ring is there again with the next component that gets it.
    private boolean on;

    /// Shows the ring for the component that has the focus now, or stops showing it for null.
    void show(Component focused) {
        on = focused != null;
        move(focused);
    }

    private void move(Component focused) {
        Component to = focused;
        if (focused != null) {
            // What is made of several components and acts as one is seen as one.
            for (Component c = focused.getParent(); c != null && c.getLeadComponent() == focused; c = c.getParent()) { //NOPMD CompareObjectsWithEquals
                to = c;
            }
        }
        Component was = at;
        at = to;
        if (was != null && was != to) { //NOPMD CompareObjectsWithEquals
            was.setFocusRing(false);
        }
        if (to != null) {
            to.setFocusRing(true);
        }
    }

    /// The focus moved by other means than Tab, such as an arrow key, or is nowhere for null.
    void follow(Component focused) {
        if (on) {
            move(focused);
        }
    }

    /// Brings the component with its ring into view.
    void reveal() {
        if (at != null) {
            at.scrollRectToVisible(0, 0, at.getWidth(), at.getHeight(), at);
        }
    }
}
