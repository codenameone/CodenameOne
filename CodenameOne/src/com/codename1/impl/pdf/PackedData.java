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
package com.codename1.impl.pdf;

/// Reads the data that the scripts in `scripts/pdf` write into a class as string
/// constants: deflated, 7 bits per char, most significant first.
@com.codename1.impl.SharedWithBackend
final class PackedData {
    private PackedData() {
    }

    /// The data in `chunks`, which was `length` bytes long when deflated.
    static byte[] unpack(String[] chunks, int length) {
        byte[] packed = new byte[length];
        int o = 0;
        int acc = 0;
        int bits = 0;
        for (String c : chunks) {
            int len = c.length();
            for (int k = 0; k < len && o < packed.length; k++) {
                acc = (acc << 7) | (c.charAt(k) & 0x7f);
                bits += 7;
                if (bits >= 8) {
                    bits -= 8;
                    packed[o++] = (byte) (acc >> bits);
                    acc &= (1 << bits) - 1;
                }
            }
        }
        return PdfFilters.inflate(packed);
    }
}
