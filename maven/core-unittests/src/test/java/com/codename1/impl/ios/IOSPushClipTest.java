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
package com.codename1.impl.ios;

import com.codename1.junit.UITestBase;
import com.codename1.ui.geom.Rectangle;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/// `Graphics.pushClip()` on a graphics no clip was ever set on -- a new mutable image's,
/// which is how a slide thumbnail is drawn -- threw a NullPointerException on iOS and macOS:
/// the port pushed its missing clip shape. Opening a Keynote deck in the native app logged it.
class IOSPushClipTest extends UITestBase {
    @Test
    void pushingTheClipOfAFreshGraphicsPushesItsWholeSurface() {
        IOSImplementation port = new IOSImplementation();
        IOSImplementation.NativeGraphics g = port.new NativeGraphics();
        g.pushClip();
        assertTrue(g.clipStack[0] != null);
        IOSImplementation.ClipShape pushed = g.clipStack[0];
        assertTrue(pushed.isRect());
        Rectangle r = new Rectangle();
        pushed.getBounds(r);
        assertEquals(0, r.getX());
        assertTrue(r.getWidth() > 0 && r.getHeight() > 0);
    }
}
