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

import com.codename1.ui.Image;
import java.util.ArrayList;
import java.util.List;

/// A receipt described independently of any printer: text lines with
/// emphasis, alignment and size, QR codes, images, feeds and a cut. Every
/// [ReceiptPrinter] renders it in its own command language, so the same
/// receipt prints on an ESC/POS printer, a Star or Epson cloud printer or
/// the printer built into a smart terminal.
///
/// ```java
/// ReceiptDocument r = new ReceiptDocument()
///         .align(ReceiptDocument.CENTER).bold(true).size(2).line("CAFE")
///         .size(1).bold(false).align(ReceiptDocument.LEFT)
///         .columns("Latte", "3.50")
///         .rule()
///         .columns("Total", "3.50")
///         .qr("https://example.com/r/1042")
///         .cut();
/// ```
public final class ReceiptDocument {
    /// Left alignment.
    public static final int LEFT = 0;
    /// Centered.
    public static final int CENTER = 1;
    /// Right alignment.
    public static final int RIGHT = 2;

    /// One step of a receipt. Printers read these in order.
    public static final class Op {
        /// Print a line of text.
        public static final int LINE = 0;
        /// Switch bold on (`value` 1) or off.
        public static final int BOLD = 1;
        /// Switch underline on (`value` 1) or off.
        public static final int UNDERLINE = 2;
        /// Set alignment to `value`.
        public static final int ALIGN = 3;
        /// Set text size to `value` (1 normal, up to 8).
        public static final int SIZE = 4;
        /// Feed `value` blank lines.
        public static final int FEED = 5;
        /// Print `text` as a QR code.
        public static final int QR = 6;
        /// Print `image`.
        public static final int IMAGE = 7;
        /// Cut the paper.
        public static final int CUT = 8;
        /// Print `text` as a CODE128 barcode.
        public static final int BARCODE = 9;

        private final int type;
        private final int value;
        private final String text;
        private final Image image;

        Op(int type, int value, String text, Image image) {
            this.type = type;
            this.value = value;
            this.text = text;
            this.image = image;
        }

        /// The kind of step, one of the constants of this class.
        ///
        /// #### Returns
        ///
        /// the type
        public int getType() {
            return type;
        }

        /// The step's number: a size, an alignment, a count or a flag.
        ///
        /// #### Returns
        ///
        /// the value
        public int getValue() {
            return value;
        }

        /// The step's text, for a line, QR code or barcode.
        ///
        /// #### Returns
        ///
        /// the text, or null
        public String getText() {
            return text;
        }

        /// The step's image.
        ///
        /// #### Returns
        ///
        /// the image, or null
        public Image getImage() {
            return image;
        }
    }

    private final List<Op> ops = new ArrayList<Op>();
    private int width = 42;

    /// Creates an empty receipt for paper 42 characters wide (80 mm).
    public ReceiptDocument() { // NOPMD UnnecessaryConstructor - documents the default width
    }

    /// Sets the line width in characters, used by [#columns(String, String)]
    /// and [#rule()]: 42 for 80 mm paper, 32 for 58 mm.
    ///
    /// #### Parameters
    ///
    /// - `width`: characters per line at normal size
    ///
    /// #### Returns
    ///
    /// this, for chaining
    public ReceiptDocument setWidth(int width) {
        this.width = Math.max(8, width);
        return this;
    }

    /// The line width in characters.
    ///
    /// #### Returns
    ///
    /// the width
    public int getWidth() {
        return width;
    }

    private ReceiptDocument add(int type, int value, String text, Image image) {
        ops.add(new Op(type, value, text, image));
        return this;
    }

    /// Adds a line of text.
    ///
    /// #### Parameters
    ///
    /// - `text`: the line
    ///
    /// #### Returns
    ///
    /// this, for chaining
    public ReceiptDocument line(String text) {
        return add(Op.LINE, 0, text == null ? "" : text, null);
    }

    /// Adds a line with text on the left and on the right, such as an item
    /// and its price.
    ///
    /// #### Parameters
    ///
    /// - `left`: the left text
    /// - `right`: the right text
    ///
    /// #### Returns
    ///
    /// this, for chaining
    public ReceiptDocument columns(String left, String right) {
        String l = left == null ? "" : left;
        String r = right == null ? "" : right;
        int gap = width - l.length() - r.length();
        if (gap < 1) {
            int keep = Math.max(0, width - r.length() - 1);
            l = l.substring(0, Math.min(l.length(), keep));
            gap = Math.max(1, width - l.length() - r.length());
        }
        StringBuilder sb = new StringBuilder(width);
        sb.append(l);
        for (int i = 0; i < gap; i++) {
            sb.append(' ');
        }
        sb.append(r);
        return line(sb.toString());
    }

    /// Adds a dashed line across the paper.
    ///
    /// #### Returns
    ///
    /// this, for chaining
    public ReceiptDocument rule() {
        StringBuilder sb = new StringBuilder(width);
        for (int i = 0; i < width; i++) {
            sb.append('-');
        }
        return line(sb.toString());
    }

    /// Switches bold text on or off.
    ///
    /// #### Parameters
    ///
    /// - `on`: true for bold
    ///
    /// #### Returns
    ///
    /// this, for chaining
    public ReceiptDocument bold(boolean on) {
        return add(Op.BOLD, on ? 1 : 0, null, null);
    }

    /// Switches underlined text on or off.
    ///
    /// #### Parameters
    ///
    /// - `on`: true for underlined
    ///
    /// #### Returns
    ///
    /// this, for chaining
    public ReceiptDocument underline(boolean on) {
        return add(Op.UNDERLINE, on ? 1 : 0, null, null);
    }

    /// Sets the alignment of the lines that follow.
    ///
    /// #### Parameters
    ///
    /// - `alignment`: [#LEFT], [#CENTER] or [#RIGHT]
    ///
    /// #### Returns
    ///
    /// this, for chaining
    public ReceiptDocument align(int alignment) {
        return add(Op.ALIGN, alignment, null, null);
    }

    /// Sets the text size of the lines that follow.
    ///
    /// #### Parameters
    ///
    /// - `size`: 1 for normal, 2 for double width and height, up to 8
    ///
    /// #### Returns
    ///
    /// this, for chaining
    public ReceiptDocument size(int size) {
        return add(Op.SIZE, Math.max(1, Math.min(8, size)), null, null);
    }

    /// Feeds blank lines.
    ///
    /// #### Parameters
    ///
    /// - `lines`: how many
    ///
    /// #### Returns
    ///
    /// this, for chaining
    public ReceiptDocument feed(int lines) {
        return add(Op.FEED, Math.max(0, lines), null, null);
    }

    /// Adds a QR code.
    ///
    /// #### Parameters
    ///
    /// - `data`: the encoded text
    ///
    /// #### Returns
    ///
    /// this, for chaining
    public ReceiptDocument qr(String data) {
        return add(Op.QR, 0, data, null);
    }

    /// Adds a CODE128 barcode.
    ///
    /// #### Parameters
    ///
    /// - `data`: the encoded text, ASCII
    ///
    /// #### Returns
    ///
    /// this, for chaining
    public ReceiptDocument barcode(String data) {
        return add(Op.BARCODE, 0, data, null);
    }

    /// Adds an image, such as a logo, printed in black and white.
    ///
    /// #### Parameters
    ///
    /// - `image`: the image
    ///
    /// #### Returns
    ///
    /// this, for chaining
    public ReceiptDocument image(Image image) {
        return add(Op.IMAGE, 0, null, image);
    }

    /// Feeds the paper past the cutter and cuts it.
    ///
    /// #### Returns
    ///
    /// this, for chaining
    public ReceiptDocument cut() {
        return add(Op.CUT, 0, null, null);
    }

    /// Appends lines, such as the card receipt a terminal returned.
    ///
    /// #### Parameters
    ///
    /// - `lines`: the lines, or null
    ///
    /// #### Returns
    ///
    /// this, for chaining
    public ReceiptDocument lines(String[] lines) {
        if (lines != null) {
            for (String l : lines) {
                line(l);
            }
        }
        return this;
    }

    /// The steps of this receipt, in order.
    ///
    /// #### Returns
    ///
    /// a copy of the steps
    public List<Op> getOps() {
        return new ArrayList<Op>(ops);
    }
}
