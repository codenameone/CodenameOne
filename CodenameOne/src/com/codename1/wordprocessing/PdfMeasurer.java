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
package com.codename1.wordprocessing;

import com.codename1.pdf.PdfCanvas;
import com.codename1.pdf.PdfFont;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/// Measures with the fonts a PDF is drawn in, so a document paginates identically on screen and
/// on paper.
///
/// Out of the box every style maps to one of the standard PDF fonts: serif families to Times,
/// monospaced ones to Courier and everything else to Helvetica. Those cover only Western
/// European characters, so a document in any other script should register a TrueType font for
/// each family it uses:
///
/// ```java
/// PdfMeasurer m = new PdfMeasurer();
/// try {
///     // fonts bundled with the application, in its resources
///     InputStream regular = CN.getResourceAsStream("/NotoSerif-Regular.ttf");
///     InputStream bold = CN.getResourceAsStream("/NotoSerif-Bold.ttf");
///     if (regular != null && bold != null) {
///         m.register("Serif", false, false, PdfFont.loadTrueType(Util.readInputStream(regular)));
///         m.register("Serif", true, false, PdfFont.loadTrueType(Util.readInputStream(bold)));
///     }
/// } catch (IOException e) {
///     Log.e(e);
/// }
/// DocumentLayout layout = new DocumentLayout(new Document(), m);
/// Log.p("pages: " + layout.getPageCount());
/// ```
public final class PdfMeasurer implements Measurer {
    private final Map<String, PdfFont> fonts = new HashMap<String, PdfFont>();
    private final List<PdfFont> registered = new ArrayList<PdfFont>();
    private static List<PdfFont> fallbacks = new ArrayList<PdfFont>();
    private static FontSource source;

    /// Supplies the font file of a named family, such as the system's `Arial` or `Times New
    /// Roman`, so a PDF is set in the face the document names rather than a standard font.
    public interface FontSource {
        /// The font for a family and face.
        ///
        /// #### Parameters
        ///
        /// - `family`: the family name as the document gives it
        ///
        /// - `bold`: the bold face
        ///
        /// - `italic`: the italic face
        ///
        /// #### Returns
        ///
        /// the font, or null to use a standard font
        PdfFont font(String family, boolean bold, boolean italic);
    }

    /// Sets where every PDF export finds a family's font when none was registered with
    /// [#register(String, boolean, boolean, PdfFont)]; the source should cache what it loads.
    ///
    /// #### Parameters
    ///
    /// - `s`: the source, or null for standard fonts only
    public static void setFontSource(FontSource s) {
        source = s;
    }

    /// Sets the fonts every PDF export falls back to for text its own font cannot encode:
    /// TrueType fonts covering the scripts a standard font lacks, such as Hebrew, Arabic,
    /// Cyrillic, Greek or CJK. A string is set in its style's font when that covers every
    /// character, else in the first of these that does, so order them from the narrowest to
    /// the widest. Only the glyphs a document uses are embedded.
    ///
    /// #### Parameters
    ///
    /// - `fonts`: the fallback fonts, in the order they are tried; null clears them
    public static void setFallbackFonts(List<PdfFont> fonts) {
        fallbacks = fonts == null ? new ArrayList<PdfFont>() : new ArrayList<PdfFont>(fonts);
    }

    /// The fonts set with [#setFallbackFonts(List)].
    ///
    /// #### Returns
    ///
    /// the fonts, a copy
    public static List<PdfFont> getFallbackFonts() {
        return new ArrayList<PdfFont>(fallbacks);
    }

    /// The font a string is set in when its own font is `face`: `face` when it encodes every
    /// character, else the first fallback font that does, else whichever encodes the most,
    /// `face` on a tie. One font for the whole string, so a right-to-left run is reordered as
    /// one.
    ///
    /// #### Parameters
    ///
    /// - `face`: the font the string's style asks for
    ///
    /// - `text`: the string
    ///
    /// #### Returns
    ///
    /// the font, never null
    public static PdfFont fontFor(PdfFont face, String text) {
        if (text == null || fallbacks.isEmpty()) {
            return face;
        }
        int best = covered(face, text);
        if (best == text.length()) {
            return face;
        }
        PdfFont pick = face;
        for (PdfFont f : fallbacks) {
            int c = covered(f, text);
            if (c > best) {
                best = c;
                pick = f;
                if (c == text.length()) {
                    break;
                }
            }
        }
        return pick;
    }

    /// The width of a string drawn by [#drawText(PdfCanvas, PdfFont, float, String, float, float)].
    ///
    /// #### Parameters
    ///
    /// - `face`: the font the string's style asks for
    ///
    /// - `size`: the size in points
    ///
    /// - `text`: the string
    ///
    /// #### Returns
    ///
    /// the width in points
    public static float stringWidth(PdfFont face, float size, String text) {
        float w = 0;
        List<Object> runs = runs(face, text);
        for (int i = 0; i < runs.size(); i += 2) {
            w += ((PdfFont) runs.get(i)).getStringWidth((String) runs.get(i + 1), size);
        }
        return w;
    }

    /// Draws a string that may mix scripts: each word in `face` when it encodes it, else in
    /// the fallback font that does (see [#fontFor(PdfFont, String)]), words sharing a font
    /// drawn as one run. Runs go left to right in the string's order, each reordered by the
    /// canvas when it is right-to-left. Leaves the canvas set to the last run's font.
    ///
    /// #### Parameters
    ///
    /// - `c`: the canvas
    ///
    /// - `face`: the font the string's style asks for
    ///
    /// - `size`: the size in points
    ///
    /// - `text`: the string
    ///
    /// - `x`: the left of the string
    ///
    /// - `y`: its baseline
    public static void drawText(PdfCanvas c, PdfFont face, float size, String text, float x, float y) {
        List<Object> runs = runs(face, text);
        for (int i = 0; i < runs.size(); i += 2) {
            PdfFont f = (PdfFont) runs.get(i);
            String t = (String) runs.get(i + 1);
            c.setFont(f, size).drawText(t, x, y);
            x += f.getStringWidth(t, size);
        }
    }

    // font, text, font, text...: the string cut at spaces, each word set in its own font,
    // neighbours in one font joined; a word keeps the spaces after it
    private static List<Object> runs(PdfFont face, String text) {
        List<Object> out = new ArrayList<Object>();
        if (text == null || text.length() == 0) {
            return out;
        }
        if (fallbacks.isEmpty() || covered(face, text) == text.length()) {
            out.add(face);
            out.add(text);
            return out;
        }
        int i = 0;
        int n = text.length();
        while (i < n) {
            int end = i;
            while (end < n && text.charAt(end) != ' ') {
                end++;
            }
            while (end < n && text.charAt(end) == ' ') {
                end++;
            }
            String word = text.substring(i, end);
            PdfFont f = fontFor(face, word);
            int last = out.size() - 2;
            if (last >= 0 && f.equals(out.get(last))) {
                out.set(last + 1, (String) out.get(last + 1) + word);
            } else {
                out.add(f);
                out.add(word);
            }
            i = end;
        }
        return out;
    }

    private static int covered(PdfFont f, String text) {
        int n = 0;
        for (int i = 0; i < text.length(); i++) {
            char ch = text.charAt(i);
            if (ch <= ' ' || f.canDisplay(ch)) {
                n++;
            }
        }
        return n;
    }

    /// Registers a font for a family and face. A face without its own registration falls back
    /// to the family's regular font, and a family without any to a standard font.
    ///
    /// #### Parameters
    ///
    /// - `family`: the family name a `TextStyle` uses, such as `Serif` or `Calibri`
    ///
    /// - `bold`: whether this is the bold face
    ///
    /// - `italic`: whether this is the italic face
    ///
    /// - `font`: the font
    public void register(String family, boolean bold, boolean italic, PdfFont font) {
        if (family == null || font == null) {
            throw new IllegalArgumentException("Family and font are required");
        }
        fonts.put(key(family, bold, italic), font);
        if (!registered.contains(font)) {
            registered.add(font);
        }
    }

    /// Every font registered, in the order it was first registered, then the fallback fonts
    /// of [#setFallbackFonts(List)]: what text drawn outside
    /// the document's styles, such as a chart's labels, falls back to when a standard font
    /// cannot encode it.
    ///
    /// #### Returns
    ///
    /// the fonts, a copy
    public List<PdfFont> getRegisteredFonts() {
        List<PdfFont> out = new ArrayList<PdfFont>(registered);
        for (PdfFont f : fallbacks) {
            if (!out.contains(f)) {
                out.add(f);
            }
        }
        return out;
    }

    private static String key(String family, boolean bold, boolean italic) {
        return Ids.asciiLower(family) + (bold ? "|b" : "|") + (italic ? "i" : "");
    }

    /// The font a style is drawn in.
    ///
    /// #### Parameters
    ///
    /// - `style`: the style
    ///
    /// #### Returns
    ///
    /// the font, never null
    public PdfFont font(TextStyle style) {
        String family = style.font == null ? "Serif" : style.font;
        PdfFont f = fonts.get(key(family, style.bold, style.italic));
        if (f == null && source != null) {
            // the face the document names, embedded, so the page measures and draws as the
            // screen does; registered so charts and other free text fall back to it too
            f = source.font(family, style.bold, style.italic);
            if (f != null) {
                register(family, style.bold, style.italic, f);
            }
        }
        if (f == null) {
            f = fonts.get(key(family, false, false));
        }
        return f != null ? f : standard(family, style.bold, style.italic);
    }

    /// The font a string of a style is drawn in: the style's font, or a fallback font when
    /// that cannot encode the string (see [#fontFor(PdfFont, String)]).
    ///
    /// #### Parameters
    ///
    /// - `style`: the style
    ///
    /// - `text`: the string
    ///
    /// #### Returns
    ///
    /// the font, never null
    public PdfFont font(TextStyle style, String text) {
        return fontFor(font(style), text);
    }

    /// The standard PDF font closest to a family.
    static PdfFont standard(String family, boolean bold, boolean italic) {
        String f = Ids.asciiLower(family);
        if (f.indexOf("mono") >= 0 || f.indexOf("courier") >= 0 || f.indexOf("consol") >= 0
                || f.indexOf("menlo") >= 0 || f.indexOf("code") >= 0) {
            return bold ? italic ? PdfFont.COURIER_BOLD_OBLIQUE : PdfFont.COURIER_BOLD
                    : italic ? PdfFont.COURIER_OBLIQUE : PdfFont.COURIER;
        }
        boolean serif = f.indexOf("sans") < 0 && (f.indexOf("serif") >= 0
                || f.indexOf("times") >= 0 || f.indexOf("georgia") >= 0
                || f.indexOf("cambria") >= 0 || f.indexOf("garamond") >= 0
                || f.indexOf("roman") >= 0 || f.indexOf("book") >= 0);
        if (serif) {
            return bold ? italic ? PdfFont.TIMES_BOLD_ITALIC : PdfFont.TIMES_BOLD
                    : italic ? PdfFont.TIMES_ITALIC : PdfFont.TIMES_ROMAN;
        }
        return bold ? italic ? PdfFont.HELVETICA_BOLD_OBLIQUE : PdfFont.HELVETICA_BOLD
                : italic ? PdfFont.HELVETICA_OBLIQUE : PdfFont.HELVETICA;
    }

    /// The size text of a style is drawn at: smaller for superscript and subscript.
    ///
    /// #### Parameters
    ///
    /// - `style`: the style
    ///
    /// #### Returns
    ///
    /// the size in points
    public static float drawnSize(TextStyle style) {
        return TextStyle.BASELINE.equals(style.script) ? style.size : style.size * 0.65f;
    }

    @Override
    public float width(String text, TextStyle style) {
        return stringWidth(font(style), drawnSize(style), text);
    }

    @Override
    public float ascent(TextStyle style) {
        // Lines are set as the screen sets them (`ScreenMeasurer.lineAscent`): a font whose
        // ascent and descent add up to no more than its size gets a line of 1.2 times its size,
        // the gap above the text. The standard fonts carry no line gap at all -- Courier's
        // ascent and descent are 0.79 of its size -- so a code listing came out of the PDF a
        // third tighter than on screen, and a box drawn round one of its lines sat over
        // another.
        PdfFont f = font(style);
        float a = f.getAscent(style.size);
        float d = Math.abs(f.getDescent(style.size));
        return ScreenMeasurer.lineAscent(a, a + d, style.size);
    }

    @Override
    public float descent(TextStyle style) {
        return Math.abs(font(style).getDescent(style.size));
    }
}
