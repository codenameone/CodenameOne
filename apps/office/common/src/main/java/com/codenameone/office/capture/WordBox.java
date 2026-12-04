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
package com.codenameone.office.capture;

/// One recognized word and where it sits on the page, in any consistent unit (the
/// platform recognizer reports fractions of the image).
public final class WordBox {
    final String text;
    final float x;
    final float y;
    final float width;
    final float height;

    /// A word.
    ///
    /// #### Parameters
    ///
    /// - `text`: the word
    /// - `x`: its left edge
    /// - `y`: its top edge
    /// - `width`: its width
    /// - `height`: its height
    public WordBox(String text, float x, float y, float width, float height) {
        this.text = text;
        this.x = x;
        this.y = y;
        this.width = width;
        this.height = height;
    }

    /// The word.
    ///
    /// #### Returns
    ///
    /// its text
    public String getText() {
        return text;
    }

    float right() {
        return x + width;
    }

    float middle() {
        return y + height / 2;
    }

    @Override
    public String toString() {
        return text + "@" + x + "," + y;
    }
}
