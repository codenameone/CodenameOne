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
package com.codename1.impl.javase;

import java.awt.Font;
import java.awt.Rectangle;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

/// The native text editor sits over its field in AWT points. Its bounds are also where
/// AWT delivers mouse events, so bounds left in Codename One pixels made a multi-line
/// editor in a Retina dialog twice its size and it swallowed the clicks meant for the
/// dialog's buttons.
class JavaSEPortEditorBoundsTest {

    @Test
    void boundsAreInPointsOfTheCanvas() {
        Rectangle r = JavaSEPort.editorBounds(63, 155, 2382, 312, 10, 20, 10, 20, 2.0);
        assertEquals(new Rectangle(41, 82, 1171, 146), r);
    }

    @Test
    void unscaledCanvasKeepsPixels() {
        Rectangle r = JavaSEPort.editorBounds(10, 20, 300, 40, 2, 4, 2, 4, 1.0);
        assertEquals(new Rectangle(14, 22, 292, 36), r);
    }

    @Test
    void fontIsInPointsOfTheCanvas() {
        Font f = JavaSEPort.editorFont(new Font("Dialog", Font.PLAIN, 28), 2.0);
        assertEquals(14f, f.getSize2D(), 0.001f);
    }
}
