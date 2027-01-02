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
package com.codename1.pdf;

import com.codename1.impl.pdf.FontState;
import com.codename1.impl.pdf.StandardFont;
import com.codename1.impl.pdf.TrueTypeFont;
import java.io.IOException;
import java.text.Normalizer;

/// A font text is drawn and measured with.
///
/// The 14 standard PDF fonts ([#HELVETICA], [#TIMES_ROMAN], [#COURIER] and
/// their styles, plus [#SYMBOL] and [#ZAPF_DINGBATS]) are built into every
/// reader and add nothing to the file, but they cover only the Western
/// European characters of WinAnsiEncoding; any other character is drawn as
/// `?`, and [#canDisplay(char)] tells. [#SYMBOL] and [#ZAPF_DINGBATS] take
/// codes of their own instead of Unicode. For any other text, load a TrueType
/// font with [#loadTrueType(byte[])]: only the glyphs a document uses are
/// embedded. A letter and an accent that is a character of its own, as in text
/// from a Mac, are drawn as the one letter where the font has it.
///
/// ```java
/// PdfDocument doc = new PdfDocument();
/// PdfCanvas canvas = doc.addPage(PdfPageSize.A4).getCanvas();
/// PdfFont body = PdfFont.loadTrueType(Util.readInputStream(
///         CN.getResourceAsStream("/NotoSans-Regular.ttf")));
/// canvas.setFont(body, 12);
/// canvas.drawText("Grusse, Jalapeno", 72, 72);
/// ```
///
/// A font object holds no per-document state and may be shared by any
/// number of documents, including from different threads on a server.
@com.codename1.impl.SharedWithBackend
public abstract class PdfFont {
    /// Helvetica, the standard sans serif.
    public static final PdfFont HELVETICA = new StandardFont(0);
    /// Helvetica Bold.
    public static final PdfFont HELVETICA_BOLD = new StandardFont(1);
    /// Helvetica Oblique.
    public static final PdfFont HELVETICA_OBLIQUE = new StandardFont(2);
    /// Helvetica Bold Oblique.
    public static final PdfFont HELVETICA_BOLD_OBLIQUE = new StandardFont(3);
    /// Times Roman, the standard serif.
    public static final PdfFont TIMES_ROMAN = new StandardFont(4);
    /// Times Bold.
    public static final PdfFont TIMES_BOLD = new StandardFont(5);
    /// Times Italic.
    public static final PdfFont TIMES_ITALIC = new StandardFont(6);
    /// Times Bold Italic.
    public static final PdfFont TIMES_BOLD_ITALIC = new StandardFont(7);
    /// Courier, the standard monospaced font.
    public static final PdfFont COURIER = new StandardFont(8);
    /// Courier Bold.
    public static final PdfFont COURIER_BOLD = new StandardFont(9);
    /// Courier Oblique.
    public static final PdfFont COURIER_OBLIQUE = new StandardFont(10);
    /// Courier Bold Oblique.
    public static final PdfFont COURIER_BOLD_OBLIQUE = new StandardFont(11);
    /// Symbol: Greek letters and mathematical signs, by their code in the
    /// font's own encoding (a char `'a'` draws alpha).
    public static final PdfFont SYMBOL = new StandardFont(12);
    /// ZapfDingbats: ornaments and arrows, by their code in the font's own
    /// encoding.
    public static final PdfFont ZAPF_DINGBATS = new StandardFont(13);

    /// Subclassed only inside Codename One.
    protected PdfFont() {
    }

    /// Loads a TrueType (`.ttf`) font, or the TrueType outlines of an
    /// OpenType font. Fonts whose outlines are CFF (`.otf` with a `CFF `
    /// table) and collections (`.ttc`) are rejected with an
    /// [IOException], as is a font whose license bits forbid embedding.
    public static PdfFont loadTrueType(byte[] data) throws IOException {
        return new TrueTypeFont(data);
    }

    /// The PostScript name of the font.
    public abstract String getName();

    /// The advance width of `text` at `size` points, in points.
    public abstract float getStringWidth(String text, float size);

    /// The height above the baseline of the font's tallest letters at
    /// `size` points, in points.
    public abstract float getAscent(float size);

    /// The depth below the baseline at `size` points, as a positive number
    /// of points.
    public abstract float getDescent(float size);

    /// The recommended distance between two baselines at `size` points.
    public float getLineHeight(float size) {
        return (getAscent(size) + getDescent(size)) * 1.15f;
    }

    /// True when the font can draw `c` with a glyph of its own.
    public abstract boolean canDisplay(char c);

    /// `text` with each letter and the accents after it as one character, where
    /// this font has it. Text is drawn and measured this way. Each letter is
    /// decided by itself, so a part of a text comes out as it does in the whole.
    /// Internal.
    protected final String composed(String text) {
        if (hasOwnCodes()) {
            return text;
        }
        int length = text.length();
        StringBuilder out = null;
        int from = 0;
        while (from < length) {
            int end = from + 1;
            while (end < length && isAccent(text.charAt(end))) {
                end++;
            }
            char base = text.charAt(from);
            boolean letter = end > from + 1 && !isAccent(base) && (base < 0xd800 || base > 0xdfff);
            if (letter && out == null) {
                out = new StringBuilder(length).append(text, 0, from);
            }
            if (letter) {
                out.append(composedLetter(text.substring(from, end)));
            } else if (out != null) {
                out.append(text, from, end);
            }
            from = end;
        }
        return out == null ? text : out.toString();
    }

    /// True when the characters of a text are codes of this font and not Unicode.
    final boolean hasOwnCodes() {
        return this instanceof StandardFont && ((StandardFont) this).isSymbolic();
    }

    /// The most accents on a letter that Unicode's stream-safe text format allows.
    private static final int MAX_ACCENTS = 30;

    private static boolean isAccent(char c) {
        return c >= 0x300 && c < 0x370;
    }

    private String composedLetter(String letter) {
        if (letter.length() > MAX_ACCENTS + 1) {
            // no writing has this many: the time to put them in order grows with their square
            return letter;
        }
        String one = Normalizer.normalize(letter, Normalizer.Form.NFC);
        for (int i = 0; i < one.length(); i++) {
            char c = one.charAt(i);
            // the accents that are left were in the text before
            if (!isAccent(c) && letter.indexOf(c) < 0 && !canDisplay(c)) {
                return letter;
            }
        }
        return one;
    }

    /// Creates the per-document state that tracks which glyphs a document
    /// uses and writes the font objects. Internal.
    protected abstract FontState createState();
}
