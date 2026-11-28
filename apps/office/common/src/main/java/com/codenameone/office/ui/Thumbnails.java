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

import com.codename1.ui.Component;
import com.codename1.ui.Image;
import com.codename1.ui.util.ImageIO;
import java.io.ByteArrayOutputStream;
import java.io.IOException;

/// The pictures the home screen's file cards show, taken from an editor when its
/// file is saved.
public final class Thumbnails {
    /// The width of a thumbnail in pixels; its height follows the card, 40 by 25.
    public static final int WIDTH = 480;

    private Thumbnails() {
    }

    /// The top of a laid-out component as PNG, in the file card's shape: the
    /// start of a document, not its middle, which is what the card's centred
    /// fill would otherwise show.
    ///
    /// #### Parameters
    ///
    /// - `c`: the editor
    ///
    /// #### Returns
    ///
    /// the PNG bytes; empty when the component has not been laid out or the
    /// platform cannot encode PNG
    public static byte[] render(Component c) {
        ImageIO io = ImageIO.getImageIO();
        if (c.getWidth() <= 0 || c.getHeight() <= 0 || io == null || !io.isFormatSupported(ImageIO.FORMAT_PNG)) {
            return new byte[0];
        }
        Image whole = c.toImage();
        if (whole == null) {
            return new byte[0];
        }
        int w = whole.getWidth();
        int h = Math.min(whole.getHeight(), w * 25 / 40);
        Image top = whole.subImage(0, 0, w, h, true).scaled(WIDTH, WIDTH * h / w);
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        try {
            io.save(top, out, ImageIO.FORMAT_PNG, 1);
        } catch (IOException ex) {
            return new byte[0];
        }
        return out.toByteArray();
    }
}
