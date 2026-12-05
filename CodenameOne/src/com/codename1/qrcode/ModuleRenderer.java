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
package com.codename1.qrcode;

import com.codename1.ui.Image;

/// The one module-matrix-to-image renderer of the package: `QrCodeImage` and
/// `BarcodeImage` both paint through it, so scaling, centering and the dark and
/// light colours are decided in a single place.
final class ModuleRenderer {
    private ModuleRenderer() {
    }

    /// Paints a module matrix into a new image of `width` x `height`, every
    /// module a `scale` x `scale` square, the symbol centred on a `light`
    /// background.
    ///
    /// #### Parameters
    ///
    /// - `m`: the modules, `m[row][column]`, true for dark
    /// - `width`: the image width in pixels
    /// - `height`: the image height in pixels
    /// - `scale`: the side of one module in pixels, at least 1
    /// - `linear`: true for a 1D barcode: row 0 is stretched over the whole height
    /// - `dark`: the ARGB colour of a dark module
    /// - `light`: the ARGB colour of the background
    ///
    /// #### Returns
    ///
    /// the image
    static Image render(boolean[][] m, int width, int height, int scale, boolean linear, int dark, int light) {
        int rows = m.length;
        int cols = m[0].length;
        int[] argb = new int[width * height];
        for (int i = 0; i < argb.length; i++) {
            argb[i] = light;
        }
        int symW = cols * scale;
        int symH = linear ? height : rows * scale;
        int ox = (width - symW) / 2;
        int oy = (height - symH) / 2;
        for (int py = 0; py < symH; py++) {
            boolean[] r = m[linear ? 0 : py / scale];
            int base = (oy + py) * width + ox;
            for (int px = 0; px < symW; px++) {
                if (r[px / scale]) {
                    argb[base + px] = dark;
                }
            }
        }
        return Image.createImage(argb, width, height);
    }
}
