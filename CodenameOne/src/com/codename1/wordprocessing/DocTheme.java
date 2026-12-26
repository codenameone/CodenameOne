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

import com.codename1.impl.office.Rgb;

/// A document theme: a named palette, a heading and a body font, and the style set, paragraph
/// spacing and shape effects the Design tab picks. Text refers to it rather than copying its
/// values, so switching the theme restyles the document: headings take the heading font and
/// an accent, body text left at the default font takes the body font and paragraphs left at
/// the default spacing take the spacing preset. `Document#withTheme` also moves every shape
/// coloured with a colour of the old palette onto the same entry of the new one.
///
/// The palette holds twelve colours in the order DOCX's `a:clrScheme` lists them: `dk1`,
/// `lt1`, `dk2`, `lt2`, `accent1` to `accent6`, `hlink` and `folHlink`. `OFFICE` is the theme
/// a document has when it names none; it leaves text exactly as an unthemed document draws it.
///
/// Instances are immutable; every `with` method returns a changed copy.
public final class DocTheme {
    /// The number of colours in a palette.
    public static final int COLORS = 12;

    /// The index of the first accent colour.
    public static final int ACCENT1 = 4;

    private static final String[] SCHEME = {"dk1", "lt1", "dk2", "lt2", "accent1", "accent2",
        "accent3", "accent4", "accent5", "accent6", "hlink", "folHlink"};

    private static final String[] STYLE_SETS = {"Default", "Basic", "Elegant", "Distinctive",
        "Minimalist", "Casual"};

    private static final String[] SPACINGS = {"Default", "No Paragraph Space", "Compact",
        "Tight", "Open", "Relaxed", "Double"};

    private static final float[] SPACING_AFTER = {8, 0, 4, 6, 10, 6, 8};

    private static final float[] SPACING_LINE = {1.15f, 1, 1, 1.07f, 1.15f, 1.5f, 2};

    private static final String[] EFFECTS = {"Office", "Subtle", "Shadowed", "Intense"};

    private static final String[][] FONT_PAIRS = {{"Calibri Light", "Calibri"},
        {"Arial", "Arial"}, {"Times New Roman", "Times New Roman"}, {"Cambria", "Calibri"},
        {"Century Gothic", "Century Gothic"}, {"Garamond", "Garamond"},
        {"Georgia", "Georgia"}, {"Trebuchet MS", "Trebuchet MS"}};

    private static final int[] OFFICE_COLORS = {0x000000, 0xffffff, 0x44546a, 0xe7e6e6,
        0x4472c4, 0xed7d31, 0xa5a5a5, 0xffc000, 0x5b9bd5, 0x70ad47, 0x0563c1, 0x954f72};

    /// The theme a document has when it names none.
    public static final DocTheme OFFICE = new DocTheme("Office", OFFICE_COLORS, "Calibri Light",
            "Calibri", null, null, null);

    /// The built-in themes, apart from the class so `OFFICE` is built last.
    private static final class Presets {
        static final DocTheme[] ALL = {OFFICE,
            new DocTheme("Retrospect", new int[] {0x000000, 0xffffff, 0x637052, 0xccddea, 0xe48312,
                0xbd582c, 0x865640, 0x9b8357, 0xc2bc80, 0x94a088, 0x2998e3, 0x8c8c8c},
                "Calibri Light", "Calibri", null, null, null),
            new DocTheme("Slice", new int[] {0x000000, 0xffffff, 0x146194, 0xe8edf3, 0x052f61,
                0xa50e82, 0x14967c, 0x6a9e1f, 0xe87d37, 0xc62324, 0x0d2e46, 0x356a95},
                "Century Gothic", "Century Gothic", null, null, null),
            new DocTheme("Facet", new int[] {0x000000, 0xffffff, 0x2c3c43, 0xebebeb, 0x90c226,
                0x54a021, 0xe6b91e, 0xe76618, 0xc42f1a, 0x918655, 0x99ca3c, 0xb9d181},
                "Trebuchet MS", "Trebuchet MS", null, null, null),
            new DocTheme("Ion", new int[] {0x000000, 0xffffff, 0x1e5155, 0xebebeb, 0xb01513,
                0xea6312, 0xe6b729, 0x6aac90, 0x5f9c9d, 0x9e5e9b, 0x58c1ba, 0x9dffcb},
                "Century Gothic", "Century Gothic", null, null, null),
            new DocTheme("Organic", new int[] {0x000000, 0xffffff, 0x212121, 0xdedede, 0x83992a,
                0x3c9770, 0x44709d, 0xa23c33, 0xd97828, 0xdeb340, 0xa8bf4d, 0xb4ca80},
                "Garamond", "Garamond", null, null, null),
            new DocTheme("Gray", new int[] {0x000000, 0xffffff, 0x000000, 0xf8f8f8, 0xdddddd,
                0xb2b2b2, 0x969696, 0x808080, 0x5f5f5f, 0x4d4d4d, 0x5f5f5f, 0x919191},
                "Arial", "Arial", null, null, null)};
    }

    /// The theme's name.
    public final String name;

    /// The heading font.
    public final String majorFont;

    /// The body font.
    public final String minorFont;

    /// The style set: one of `styleSets()`.
    public final String styleSet;

    /// The paragraph spacing preset: one of `spacings()`.
    public final String spacing;

    /// The shape effects: one of `effectNames()`.
    public final String effects;

    private final int[] colors;

    private String source;

    private String sourceKey;

    /// The relationships of [#source] (targets renamed beside the written theme), or null.
    private String sourceRels;

    /// The part names [#sourceRels] targets, and their bytes as the file had them.
    private String[] sourcePartNames;

    private byte[][] sourcePartData;

    @SuppressWarnings("PMD.ExcessiveParameterList")
    private DocTheme(String name, int[] colors, String majorFont, String minorFont,
            String styleSet, String spacing, String effects) {
        this.name = name == null || name.length() == 0 ? "Custom" : name;
        this.colors = new int[COLORS];
        for (int i = 0; i < COLORS; i++) {
            int c = colors != null && i < colors.length ? colors[i] : -1;
            this.colors[i] = c < 0 ? OFFICE_COLORS[i] : c & 0xffffff;
        }
        this.majorFont = majorFont == null || majorFont.length() == 0 ? "Calibri Light"
                : majorFont;
        this.minorFont = minorFont == null || minorFont.length() == 0 ? "Calibri" : minorFont;
        this.styleSet = pick(STYLE_SETS, styleSet);
        this.spacing = pick(SPACINGS, spacing);
        this.effects = pick(EFFECTS, effects);
    }

    private static String pick(String[] names, String value) {
        return names[Math.max(0, indexOf(names, value))];
    }

    private static int indexOf(String[] names, String value) {
        for (int i = 0; i < names.length; i++) {
            if (names[i].equals(value)) {
                return i;
            }
        }
        return -1;
    }

    /// Creates a theme.
    ///
    /// #### Parameters
    ///
    /// - `name`: its name
    ///
    /// - `colors`: the twelve palette colours, in `a:clrScheme` order; a missing or negative
    /// entry takes the Office colour
    ///
    /// - `majorFont`: the heading font
    ///
    /// - `minorFont`: the body font
    ///
    /// #### Returns
    ///
    /// the theme, with the default style set, spacing and effects
    public static DocTheme of(String name, int[] colors, String majorFont, String minorFont) {
        return new DocTheme(name, colors, majorFont, minorFont, null, null, null);
    }

    /// The built-in theme names, Office first.
    ///
    /// #### Returns
    ///
    /// the names
    public static String[] presetNames() {
        String[] out = new String[Presets.ALL.length];
        for (int i = 0; i < out.length; i++) {
            out[i] = Presets.ALL[i].name;
        }
        return out;
    }

    /// A built-in theme.
    ///
    /// #### Parameters
    ///
    /// - `name`: one of `presetNames()`
    ///
    /// #### Returns
    ///
    /// the theme, or null for an unknown name
    public static DocTheme preset(String name) {
        for (DocTheme t : Presets.ALL) {
            if (t.name.equals(name)) {
                return t;
            }
        }
        return null;
    }

    /// The style set names.
    ///
    /// #### Returns
    ///
    /// a copy of the names, the default first
    public static String[] styleSets() {
        return copy(STYLE_SETS);
    }

    /// The paragraph spacing preset names.
    ///
    /// #### Returns
    ///
    /// a copy of the names, the one that changes nothing first
    public static String[] spacings() {
        return copy(SPACINGS);
    }

    /// The shape effect names: `Office` leaves shapes alone, `Subtle` removes shadows,
    /// `Shadowed` adds one and `Intense` adds one and a heavier outline.
    ///
    /// #### Returns
    ///
    /// a copy of the names, the one that changes nothing first
    public static String[] effectNames() {
        return copy(EFFECTS);
    }

    /// The theme font pairs offered by the Design tab, each heading font then body font.
    ///
    /// #### Returns
    ///
    /// a copy of the pairs
    public static String[][] fontPairs() {
        String[][] out = new String[FONT_PAIRS.length][];
        for (int i = 0; i < out.length; i++) {
            out[i] = copy(FONT_PAIRS[i]);
        }
        return out;
    }

    private static String[] copy(String[] a) {
        String[] out = new String[a.length];
        System.arraycopy(a, 0, out, 0, a.length);
        return out;
    }

    /// A palette colour.
    ///
    /// #### Parameters
    ///
    /// - `index`: 0 to `COLORS - 1`, in `a:clrScheme` order
    ///
    /// #### Returns
    ///
    /// the RGB colour
    public int color(int index) {
        return colors[Math.max(0, Math.min(COLORS - 1, index))];
    }

    /// The palette index of a colour.
    ///
    /// #### Parameters
    ///
    /// - `rgb`: the colour
    ///
    /// #### Returns
    ///
    /// the first index holding it, or -1
    public int indexOfColor(int rgb) {
        for (int i = 0; i < COLORS; i++) {
            if (colors[i] == rgb) {
                return i;
            }
        }
        return -1;
    }

    /// Resolves a DrawingML scheme colour name, the way `a:schemeClr` and `w:themeColor` name
    /// one: a palette entry, or the aliases `tx1`, `bg1`, `tx2`, `bg2` (and Word's `text1`,
    /// `background1`, `dark1`, `light1`, `hyperlink` spellings).
    ///
    /// #### Parameters
    ///
    /// - `scheme`: the name
    ///
    /// #### Returns
    ///
    /// the RGB colour, or -1 for a name that is not a scheme colour
    public int schemeColor(String scheme) {
        if (scheme == null) {
            return -1;
        }
        int i = indexOf(SCHEME, scheme);
        if (i >= 0) {
            return colors[i];
        }
        if ("tx1".equals(scheme) || "text1".equals(scheme) || "dark1".equals(scheme)) {
            return colors[0];
        }
        if ("bg1".equals(scheme) || "background1".equals(scheme) || "light1".equals(scheme)) {
            return colors[1];
        }
        if ("tx2".equals(scheme) || "text2".equals(scheme) || "dark2".equals(scheme)) {
            return colors[2];
        }
        if ("bg2".equals(scheme) || "background2".equals(scheme) || "light2".equals(scheme)) {
            return colors[3];
        }
        if ("hyperlink".equals(scheme)) {
            return colors[10];
        }
        if ("followedHyperlink".equals(scheme)) {
            return colors[11];
        }
        return -1;
    }

    /// Builds the theme reference `TextStyle.themeColor` keeps: the scheme name, then the
    /// `w:themeTint` and `w:themeShade` hex bytes when present, separated by `/`.
    ///
    /// #### Parameters
    ///
    /// - `scheme`: the `w:themeColor` value
    ///
    /// - `tint`: the `w:themeTint` value, or null
    ///
    /// - `shade`: the `w:themeShade` value, or null
    ///
    /// #### Returns
    ///
    /// the reference, or null when `scheme` is null or empty
    public static String themeRef(String scheme, String tint, String shade) {
        if (scheme == null || scheme.length() == 0) {
            return null;
        }
        if ((tint == null || tint.length() == 0) && (shade == null || shade.length() == 0)) {
            return scheme;
        }
        return scheme + "/" + (tint == null ? "" : tint) + "/" + (shade == null ? "" : shade);
    }

    /// The part of a theme reference: 0 the scheme name, 1 the tint, 2 the shade.
    ///
    /// #### Parameters
    ///
    /// - `ref`: the reference `themeRef` built
    ///
    /// - `part`: 0, 1 or 2
    ///
    /// #### Returns
    ///
    /// the part, or an empty string when absent
    public static String refPart(String ref, int part) {
        if (ref == null) {
            return "";
        }
        int start = 0;
        for (int i = 0; i < part; i++) {
            int slash = ref.indexOf('/', start);
            if (slash < 0) {
                return "";
            }
            start = slash + 1;
        }
        int end = ref.indexOf('/', start);
        return end < 0 ? ref.substring(start) : ref.substring(start, end);
    }

    /// Resolves a theme reference to RGB against this palette, applying the tint and shade in
    /// HSL as ECMA-376 defines `w:themeTint` and `w:themeShade`: a tint moves the luminance
    /// toward white, `L * t + (1 - t)`, and a shade scales it, `L * s`, both with the byte
    /// divided by 255.
    ///
    /// #### Parameters
    ///
    /// - `ref`: the reference `themeRef` built
    ///
    /// #### Returns
    ///
    /// the RGB colour, or -1 when the scheme name is not a theme colour
    public int resolve(String ref) {
        int rgb = schemeColor(refPart(ref, 0));
        if (rgb < 0) {
            return -1;
        }
        int tint = hexByte(refPart(ref, 1));
        int shade = hexByte(refPart(ref, 2));
        if (tint < 0 && shade < 0) {
            return rgb;
        }
        float[] hsl = toHsl(rgb);
        if (shade >= 0) {
            hsl[2] = hsl[2] * (shade / 255f);
        }
        if (tint >= 0) {
            float t = tint / 255f;
            hsl[2] = hsl[2] * t + (1 - t);
        }
        return fromHsl(hsl[0], hsl[1], Math.max(0, Math.min(1, hsl[2])));
    }

    private static int hexByte(String s) {
        if (s == null || s.length() == 0 || s.length() > 2) {
            return -1;
        }
        int v = 0;
        for (int i = 0; i < s.length(); i++) {
            int d = Character.digit(s.charAt(i), 16);
            if (d < 0) {
                return -1;
            }
            v = v * 16 + d;
        }
        return v;
    }

    static float[] toHsl(int rgb) {
        float r = ((rgb >> 16) & 255) / 255f;
        float g = ((rgb >> 8) & 255) / 255f;
        float b = (rgb & 255) / 255f;
        float max = Math.max(r, Math.max(g, b));
        float min = Math.min(r, Math.min(g, b));
        float l = (max + min) / 2;
        float h = 0;
        float sat = 0;
        float d = max - min;
        if (d > 0) {
            sat = l > 0.5f ? d / (2 - max - min) : d / (max + min);
            if (max == r) {
                h = (g - b) / d + (g < b ? 6 : 0);
            } else if (max == g) {
                h = (b - r) / d + 2;
            } else {
                h = (r - g) / d + 4;
            }
            h /= 6;
        }
        return new float[] {h, sat, l};
    }

    static int fromHsl(float h, float sat, float l) {
        float r;
        float g;
        float b;
        if (sat <= 0) {
            r = l;
            g = l;
            b = l;
        } else {
            float q = l < 0.5f ? l * (1 + sat) : l + sat - l * sat;
            float p = 2 * l - q;
            r = hue(p, q, h + 1f / 3);
            g = hue(p, q, h);
            b = hue(p, q, h - 1f / 3);
        }
        return (Math.round(r * 255) << 16) | (Math.round(g * 255) << 8) | Math.round(b * 255);
    }

    private static float hue(float p, float q, float t) {
        float u = t;
        if (u < 0) {
            u += 1;
        }
        if (u > 1) {
            u -= 1;
        }
        if (u < 1f / 6) {
            return p + (q - p) * 6 * u;
        }
        if (u < 0.5f) {
            return q;
        }
        if (u < 2f / 3) {
            return p + (q - p) * (2f / 3 - u) * 6;
        }
        return p;
    }

    /// The scheme name of a palette index, as `a:clrScheme` spells its child.
    ///
    /// #### Parameters
    ///
    /// - `index`: the palette index
    ///
    /// #### Returns
    ///
    /// the name
    public static String schemeName(int index) {
        return SCHEME[Math.max(0, Math.min(COLORS - 1, index))];
    }

    /// A copy with another palette, keeping the fonts and the rest.
    ///
    /// #### Parameters
    ///
    /// - `palette`: the theme whose colours to take
    ///
    /// #### Returns
    ///
    /// the changed theme
    public DocTheme withColors(DocTheme palette) {
        return carry(new DocTheme(name, palette.colors, majorFont, minorFont, styleSet, spacing,
                effects));
    }

    /// A copy with other theme fonts.
    ///
    /// #### Parameters
    ///
    /// - `major`: the heading font
    ///
    /// - `minor`: the body font
    ///
    /// #### Returns
    ///
    /// the changed theme
    public DocTheme withFonts(String major, String minor) {
        return carry(new DocTheme(name, colors, major, minor, styleSet, spacing, effects));
    }

    /// A copy with another style set.
    ///
    /// #### Parameters
    ///
    /// - `value`: one of `styleSets()`; anything else is the default
    ///
    /// #### Returns
    ///
    /// the changed theme
    public DocTheme withStyleSet(String value) {
        return carry(new DocTheme(name, colors, majorFont, minorFont, value, spacing, effects));
    }

    /// A copy with another paragraph spacing preset.
    ///
    /// #### Parameters
    ///
    /// - `value`: one of `spacings()`; anything else is the default
    ///
    /// #### Returns
    ///
    /// the changed theme
    public DocTheme withSpacing(String value) {
        return carry(new DocTheme(name, colors, majorFont, minorFont, styleSet, value, effects));
    }

    /// A copy with other shape effects.
    ///
    /// #### Parameters
    ///
    /// - `value`: one of `effectNames()`; anything else is `Office`
    ///
    /// #### Returns
    ///
    /// the changed theme
    public DocTheme withEffects(String value) {
        return carry(new DocTheme(name, colors, majorFont, minorFont, styleSet, spacing, value));
    }

    /// A copy with the palette, fonts and name of another theme, keeping this one's style set,
    /// spacing and effects, as Word keeps them when a theme is picked.
    ///
    /// #### Parameters
    ///
    /// - `t`: the theme to take
    ///
    /// #### Returns
    ///
    /// the changed theme
    public DocTheme withTheme(DocTheme t) {
        return new DocTheme(t.name, t.colors, t.majorFont, t.minorFont, styleSet, spacing,
                effects);
    }

    /// Whether the palette and fonts are Office's, so text draws as it does unthemed.
    ///
    /// #### Returns
    ///
    /// true for the Office look
    public boolean isOfficeLook() {
        return sameLook(OFFICE);
    }

    /// Whether another theme has the same palette and fonts.
    ///
    /// #### Parameters
    ///
    /// - `t`: the other theme
    ///
    /// #### Returns
    ///
    /// true when they match
    public boolean sameLook(DocTheme t) {
        for (int i = 0; i < COLORS; i++) {
            if (colors[i] != t.colors[i]) {
                return false;
            }
        }
        return majorFont.equals(t.majorFont) && minorFont.equals(t.minorFont);
    }

    /// Whether the theme changes nothing an unthemed document draws.
    ///
    /// #### Returns
    ///
    /// true for the Office look with every default
    public boolean isDefault() {
        return isOfficeLook() && STYLE_SETS[0].equals(styleSet) && SPACINGS[0].equals(spacing)
                && EFFECTS[0].equals(effects);
    }

    /// The look of a run under this theme, before its paragraph style applies.
    ///
    /// #### Parameters
    ///
    /// - `heading`: the paragraph's heading level, 0 for body text
    ///
    /// - `s`: the run's style after the built-in heading look
    ///
    /// #### Returns
    ///
    /// the themed style
    public TextStyle style(int heading, TextStyle s) {
        TextStyle out = s;
        boolean office = isOfficeLook();
        boolean plainFont = s.font.equals(TextStyle.DEFAULT.font);
        if (heading <= 0) {
            if (!office && plainFont) {
                out = out.withFont(minorFont);
            }
            return out;
        }
        if (!office && plainFont) {
            out = out.withFont(majorFont);
        }
        int set = indexOf(STYLE_SETS, styleSet);
        if (s.color == TextStyle.DEFAULT.color && (!office || set > 0)) {
            int c = colors[ACCENT1];
            if (set == 1 || set == 4) {
                c = colors[2];
            } else if (set == 3) {
                c = colors[ACCENT1 + 1];
            }
            out = out.withColor(c);
        }
        if (set == 2) {
            out = out.withItalic(true);
        } else if (set == 4) {
            out = out.withBold(false);
        } else if (set == 5) {
            out = out.withSize(out.size * 1.15f);
        } else if (set == 1) {
            out = out.withSize(out.size * 0.9f);
        }
        return out;
    }

    /// Whether paragraphs at the default spacing take this theme's preset.
    ///
    /// #### Returns
    ///
    /// true unless the preset is `Default`
    public boolean hasSpacing() {
        return indexOf(SPACINGS, spacing) > 0;
    }

    /// The space after a paragraph under the spacing preset, in points.
    ///
    /// #### Returns
    ///
    /// the space
    public float spaceAfter() {
        return SPACING_AFTER[Math.max(0, indexOf(SPACINGS, spacing))];
    }

    /// The line spacing multiple under the spacing preset.
    ///
    /// #### Returns
    ///
    /// the multiple
    public float lineSpacing() {
        return SPACING_LINE[Math.max(0, indexOf(SPACINGS, spacing))];
    }

    /// The shape the effects make of a drawing.
    ///
    /// #### Parameters
    ///
    /// - `s`: the shape
    ///
    /// #### Returns
    ///
    /// the shape with the effects applied
    public DrawingShape effect(DrawingShape s) {
        int e = indexOf(EFFECTS, effects);
        if (e == 1) {
            return s.withShadow(false);
        }
        if (e == 2) {
            return s.withShadow(true);
        }
        if (e == 3) {
            return s.withShadow(true).withLine(s.line, Math.max(2.25f, s.lineWidth));
        }
        return s;
    }

    /// The theme as one line: every field, `;` separated, colours as hex. `decode` reads it
    /// back; native files and ODT styles store it.
    ///
    /// #### Returns
    ///
    /// the encoded theme
    /// A copy of this theme that remembers the theme part it was read from, so a save that
    /// leaves it alone writes that part back as it was (with every effect, gradient and font
    /// script the model does not represent) and one that edits it changes only what it edited.
    ///
    /// #### Parameters
    ///
    /// - `xml`: the theme part as the file had it
    ///
    /// #### Returns
    ///
    /// the copy
    DocTheme withSource(String xml) {
        DocTheme t = new DocTheme(name, colors, majorFont, minorFont, styleSet, spacing, effects);
        t.source = xml;
        t.sourceKey = encode();
        return t;
    }

    /// The theme part this theme was read from, or null.
    String source() {
        return source;
    }

    /// The theme as it was read from [#source()], or null.
    DocTheme original() {
        return source == null ? null : decode(sourceKey);
    }

    private DocTheme carry(DocTheme t) {
        t.source = source;
        t.sourceKey = sourceKey;
        t.sourceRels = sourceRels;
        t.sourcePartNames = sourcePartNames;
        t.sourcePartData = sourcePartData;
        return t;
    }

    /// This theme with the relationships of its source part and the parts they name, which
    /// the writer puts beside the theme it writes from [#source()].
    ///
    /// #### Parameters
    ///
    /// - `rels`: the relationships part, targets already renamed
    ///
    /// - `names`: the package names of the targets
    ///
    /// - `data`: their bytes, index for index with `names`
    ///
    /// #### Returns
    ///
    /// this theme, which must have been made by [#withSource(String)]
    DocTheme withSourceParts(String rels, String[] names, byte[][] data) {
        sourceRels = rels;
        sourcePartNames = names;
        sourcePartData = data;
        return this;
    }

    /// The relationships of the source part, or null when it had none.
    String sourceRels() {
        return source == null ? null : sourceRels;
    }

    /// The package names of the parts [#sourceRels()] names; empty when there are none.
    String[] sourcePartNames() {
        return sourceRels() == null || sourcePartNames == null ? new String[0] : sourcePartNames;
    }

    /// The bytes of part `i` of [#sourcePartNames()].
    byte[] sourcePartData(int i) {
        return sourcePartData[i];
    }

    /// The extension a theme picture part is written with, or null for one the writer
    /// cannot declare.
    ///
    /// #### Parameters
    ///
    /// - `path`: the part name
    ///
    /// #### Returns
    ///
    /// `png`, `jpeg`, `gif`, `emf`, `wmf`, `tiff` or `bmp`, or null
    static String pictureExtension(String path) {
        int dot = path.lastIndexOf('.');
        String ext = dot < 0 ? "" : path.substring(dot + 1);
        String[][] known = {{"png", "png"}, {"jpeg", "jpeg"}, {"jpg", "jpeg"}, {"gif", "gif"},
            {"emf", "emf"}, {"wmf", "wmf"}, {"tif", "tiff"}, {"tiff", "tiff"}, {"bmp", "bmp"}};
        for (String[] k : known) {
            if (k[0].equalsIgnoreCase(ext)) {
                return k[1];
            }
        }
        return null;
    }

    /// The content type of a part named with an extension [#pictureExtension(String)] gives.
    static String pictureType(String ext) {
        if ("emf".equals(ext) || "wmf".equals(ext)) {
            return "image/x-" + ext;
        }
        return "image/" + ext;
    }

    public String encode() {
        StringBuilder b = new StringBuilder();
        b.append(name).append(';').append(majorFont).append(';').append(minorFont).append(';')
                .append(styleSet).append(';').append(spacing).append(';').append(effects);
        for (int c : colors) {
            b.append(';').append(Rgb.hex(c));
        }
        return b.toString();
    }

    /// Reads what `encode` wrote.
    ///
    /// #### Parameters
    ///
    /// - `s`: the encoded theme
    ///
    /// #### Returns
    ///
    /// the theme, or null when `s` is not one
    public static DocTheme decode(String s) {
        if (s == null || s.length() == 0) {
            return null;
        }
        String[] f = new String[6 + COLORS];
        int n = 0;
        int start = 0;
        for (int i = 0; i <= s.length() && n < f.length; i++) {
            if (i == s.length() || s.charAt(i) == ';') {
                f[n++] = s.substring(start, i);
                start = i + 1;
            }
        }
        if (n < 6) {
            return null;
        }
        int[] c = new int[COLORS];
        for (int i = 0; i < COLORS; i++) {
            c[i] = 6 + i < n ? DrawingShape.parseHex(f[6 + i], -1) : -1;
        }
        return new DocTheme(f[0], c, f[1], f[2], f[3], f[4], f[5]);
    }

    @Override
    public boolean equals(Object o) {
        if (!(o instanceof DocTheme)) {
            return false;
        }
        DocTheme t = (DocTheme) o;
        return name.equals(t.name) && sameLook(t) && styleSet.equals(t.styleSet)
                && spacing.equals(t.spacing) && effects.equals(t.effects);
    }

    @Override
    public int hashCode() {
        int h = name.hashCode() * 31 + majorFont.hashCode();
        for (int c : colors) {
            h = h * 31 + c;
        }
        return h * 31 + styleSet.hashCode() + spacing.hashCode() * 7 + effects.hashCode();
    }
}
