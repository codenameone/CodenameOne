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
package com.codename1.pos;

import com.codename1.io.link.ByteLink;
import java.io.IOException;

/// A customer-facing pole display with the Epson DM-D (ESC/POS) command set,
/// two lines of 20 characters by default, as most VFD and LCD pole displays
/// accept.
///
/// Its calls block; run them off the EDT.
public class CustomerDisplay {
    private final ByteLink link;
    private int width = 20;

    /// #### Parameters
    ///
    /// - `link`: the connection, usually serial or USB
    public CustomerDisplay(ByteLink link) {
        this.link = link;
    }

    /// Characters per line. Defaults to 20.
    ///
    /// #### Parameters
    ///
    /// - `width`: the display's line width
    public void setWidth(int width) {
        this.width = width;
    }

    /// Clears the display.
    ///
    /// #### Throws
    ///
    /// - `IOException`: when the display cannot be reached
    public void clear() throws IOException {
        link.open();
        link.write(new byte[] {0x1b, 0x40, 0x0c});
    }

    /// Shows two lines, each cut or padded to the width.
    ///
    /// #### Parameters
    ///
    /// - `top`: the first line
    ///
    /// - `bottom`: the second line
    ///
    /// #### Throws
    ///
    /// - `IOException`: when the display cannot be reached
    public void show(String top, String bottom) throws IOException {
        link.open();
        byte[] out = new byte[3 + width * 2];
        out[0] = 0x1b;
        out[1] = 0x40;
        out[2] = 0x0c;
        fill(out, 3, top);
        fill(out, 3 + width, bottom);
        link.write(out);
    }

    /// Shows a label on the left of the top line and an amount on the right
    /// of the bottom line, the usual "item / total" layout.
    ///
    /// #### Parameters
    ///
    /// - `label`: the item or "TOTAL"
    ///
    /// - `amount`: the formatted amount
    ///
    /// #### Throws
    ///
    /// - `IOException`: when the display cannot be reached
    public void showAmount(String label, String amount) throws IOException {
        StringBuilder sb = new StringBuilder();
        for (int i = amount.length(); i < width; i++) {
            sb.append(' ');
        }
        sb.append(amount);
        show(label, sb.toString());
    }

    private void fill(byte[] out, int at, String s) {
        String t = s == null ? "" : s;
        for (int i = 0; i < width; i++) {
            char c = i < t.length() ? t.charAt(i) : ' ';
            out[at + i] = (byte) (c < 256 ? c : '?');
        }
    }
}
