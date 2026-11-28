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
package com.codenameone.office.ui;

import com.codename1.ui.Image;
import com.codename1.ui.util.ImageIO;
import com.codenameone.office.edit.PartEditor;
import com.codenameone.office.edit.PartEditors;
import java.io.ByteArrayOutputStream;
import java.io.IOException;

/// The pictures the home screen's file cards show, taken from an editor when its
/// file is saved.
public final class Thumbnails {
    /// The width of a thumbnail in pixels.
    public static final int WIDTH = 480;

    /// The height of a thumbnail in pixels: the card is 40 by 25.
    public static final int HEIGHT = 300;

    private Thumbnails() {
    }

    /// A part's thumbnail as PNG, 480 by 300, the file card's shape.
    ///
    /// #### Parameters
    ///
    /// - `editor`: the part's editor
    ///
    /// #### Returns
    ///
    /// the PNG bytes; empty when there is nothing to draw yet or the platform
    /// cannot encode PNG
    public static byte[] render(PartEditor editor) {
        ImageIO io = ImageIO.getImageIO();
        if (io == null || !io.isFormatSupported(ImageIO.FORMAT_PNG)) {
            return new byte[0];
        }
        Image img = PartEditors.thumbnail(editor, WIDTH, HEIGHT);
        if (img == null) {
            return new byte[0];
        }
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        try {
            io.save(img, out, ImageIO.FORMAT_PNG, 1);
        } catch (IOException ex) {
            return new byte[0];
        }
        return out.toByteArray();
    }
}
