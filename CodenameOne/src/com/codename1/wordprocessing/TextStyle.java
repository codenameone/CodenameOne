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

/// Immutable character formatting for a run of text. Sizes are in points and colors are 24 bit
/// RGB values.
///
/// A style is changed by deriving a new one, never in place:
///
/// ```java
/// // com.codename1.ui.editor has a TextStyle too, hence the full name
/// com.codename1.wordprocessing.TextStyle heading =
///         com.codename1.wordprocessing.TextStyle.DEFAULT.withSize(18).withBold(true);
/// Log.p("heading at " + heading.size + "pt");
/// ```
public final class TextStyle {
    /// Marks the absence of a highlight color.
    public static final int NO_BACKGROUND = -1;

    /// Normal baseline position.
    public static final String BASELINE = "baseline";

    /// Raised and reduced, as in an exponent.
    public static final String SUPERSCRIPT = "superscript";

    /// Lowered and reduced, as in a chemical formula.
    public static final String SUBSCRIPT = "subscript";

    /// Effect bit: a double underline. Setting it also underlines.
    public static final int DOUBLE_UNDERLINE = 1;

    /// Effect bit: a double strike-through. Setting it also strikes through.
    public static final int DOUBLE_STRIKE = 2;

    /// Effect bit: lowercase letters drawn as reduced capitals.
    public static final int SMALL_CAPS = 4;

    /// Effect bit: every letter drawn as a capital; the stored text is unchanged.
    public static final int ALL_CAPS = 8;

    /// Effect bit: hidden text, not laid out unless hidden text is shown.
    public static final int HIDDEN = 16;

    /// Effect bit: letters drawn as outlines.
    public static final int OUTLINE = 32;

    /// Effect bit: letters with a drop shadow.
    public static final int SHADOW = 64;

    /// Effect bit: letters raised off the page.
    public static final int EMBOSS = 128;

    /// Effect bit: letters pressed into the page.
    public static final int ENGRAVE = 256;

    /// Effect bit: the characters came from a symbol element (DOCX `w:sym`): each is a glyph code
    /// in the private use range F000-F0FF of the run's symbol font, not typed text. Only these
    /// are written back as symbols; typing never continues the bit.
    public static final int SYMBOL = 512;

    /// No enclosure around the characters.
    public static final int ENCLOSE_NONE = 0;

    /// A circle around the characters.
    public static final int ENCLOSE_CIRCLE = 1;

    /// A square around the characters.
    public static final int ENCLOSE_SQUARE = 2;

    /// The style of text that names no formatting of its own.
    public static final TextStyle DEFAULT = new TextStyle("Serif", 12, 0x202833, false, false,
            false, false, NO_BACKGROUND, "", BASELINE);

    /// The font family name.
    public final String font;

    /// The hyperlink target, or the empty string.
    public final String link;

    /// The text color.
    public final int color;

    /// The highlight color, or `NO_BACKGROUND`.
    public final int background;

    /// The font size in points.
    public final float size;

    /// Whether the text is bold.
    public final boolean bold;

    /// Whether the text is italic.
    public final boolean italic;

    /// Whether the text is underlined.
    public final boolean underline;

    /// Whether the text is struck through.
    public final boolean strike;

    /// One of `BASELINE`, `SUPERSCRIPT` or `SUBSCRIPT`.
    public final String script;

    /// The tracked change this run belongs to, or null.
    public final Revision revision;

    /// The effect bits, a combination of `DOUBLE_UNDERLINE`, `DOUBLE_STRIKE`, `SMALL_CAPS`,
    /// `ALL_CAPS`, `HIDDEN`, `OUTLINE`, `SHADOW`, `EMBOSS`, `ENGRAVE` and `SYMBOL`.
    public final int effects;

    /// Extra space after every character in points, negative to condense.
    public final float spacing;

    /// How far the text is raised above the baseline in points, negative to lower it.
    public final float position;

    /// The horizontal scale of the characters in percent, 100 for normal width.
    public final int scale;

    /// The phonetic guide (ruby) drawn small above the run, empty for none.
    public final String ruby;

    /// The enclosure drawn around the run: `ENCLOSE_NONE`, `ENCLOSE_CIRCLE` or `ENCLOSE_SQUARE`.
    public final int enclose;

    /// The name of the character style applied to the run, or an empty string for none. The
    /// style's properties are already folded into this style's own fields; the name is kept
    /// so the run can be written back as a styled run.
    public final String charStyle;

    /// The theme colour the text color was chosen from, as `DocTheme.themeRef` writes it
    /// (`accent1`, or `accent1/99/` with a tint and shade), or an empty string when the color
    /// is a plain RGB value. `color` always holds the resolved RGB.
    public final String themeColor;

    /// The theme colour the background was chosen from, in the form of `themeColor`, or an
    /// empty string.
    public final String themeFill;

    /// The name of the highlighter pen the background was chosen from (`yellow`,
    /// `darkCyan`, the names of a WordprocessingML `w:highlight`), or an empty string when
    /// the background is plain shading. `background` always holds the resolved RGB; any change
    /// of the background clears the name, so it never outlives the colour it names.
    public final String highlight;

    /// Creates a style.
    ///
    /// #### Parameters
    ///
    /// - `font`: the font family
    ///
    /// - `size`: the size in points, greater than zero
    ///
    /// - `color`: the RGB text color
    ///
    /// - `bold`: bold text
    ///
    /// - `italic`: italic text
    ///
    /// - `underline`: underlined text
    ///
    /// - `strike`: struck-through text
    ///
    /// - `background`: the RGB highlight, or `NO_BACKGROUND`
    ///
    /// - `link`: the hyperlink target, or null or empty for none
    ///
    /// - `script`: `BASELINE`, `SUPERSCRIPT` or `SUBSCRIPT`; null means `BASELINE`
    public TextStyle(String font, float size, int color, boolean bold, boolean italic,
            boolean underline, boolean strike, int background, String link, String script) {
        this(font, size, color, bold, italic, underline, strike, background, link, script, null);
    }

    /// Creates a style with a tracked change.
    ///
    /// #### Parameters
    ///
    /// - `font`: the font family, or null for `Serif`
    ///
    /// - `size`: the size in points
    ///
    /// - `color`: the text color
    ///
    /// - `bold`: bold
    ///
    /// - `italic`: italic
    ///
    /// - `underline`: underline
    ///
    /// - `strike`: strikethrough
    ///
    /// - `background`: the highlight color, or `NO_BACKGROUND`
    ///
    /// - `link`: the hyperlink target, or null or empty for none
    ///
    /// - `script`: `BASELINE`, `SUPERSCRIPT` or `SUBSCRIPT`; null means `BASELINE`
    ///
    /// - `revision`: the tracked change the run belongs to, or null
    public TextStyle(String font, float size, int color, boolean bold, boolean italic,
            boolean underline, boolean strike, int background, String link, String script,
            Revision revision) {
        this(font, size, color, bold, italic, underline, strike, background, link, script, revision,
                0, 0, 0, 100, "", ENCLOSE_NONE, "", "", "", "", "", "");
    }

    /// Run properties of the source file this model does not hold (a language, the complex
    /// script sizes, proofing marks), kept as their markup and written back with the run.
    /// Empty when there are none. They take part in equality, so text typed into such a
    /// run carries them too.
    final String markup;

    /// The source file's smart tags around the run, outermost first, kept as the start tag of
    /// each `w:smartTag` (with its `w:smartTagPr`) and written back around the runs that carry
    /// them. Empty when there are none. Text typed into such a run keeps them; deleting every
    /// run that carries one drops it.
    final String wrap;

    /// A copy inside different smart tags, given as `wrap` is.
    TextStyle withWrap(String value) {
        String v = value == null ? "" : value;
        if (v.equals(wrap)) {
            return this;
        }
        return kept(new TextStyle(font, size, color, bold, italic, underline, strike, background, link,
                script, revision, effects, spacing, position, scale, ruby, enclose, charStyle,
                themeColor, themeFill, highlight, markup, v, formatChange, linkField));
    }

    /// A copy carrying run properties of the source file the model does not hold.
    ///
    /// #### Parameters
    ///
    /// - `value`: their markup, or empty for none
    ///
    /// #### Returns
    ///
    /// the derived style
    TextStyle withMarkup(String value) {
        String v = value == null ? "" : value;
        if (v.equals(markup)) {
            return this;
        }
        return kept(new TextStyle(font, size, color, bold, italic, underline, strike, background, link,
                script, revision, effects, spacing, position, scale, ruby, enclose, charStyle,
                themeColor, themeFill, highlight, v, wrap, formatChange, linkField));
    }

    private TextStyle(String font, float size, int color, boolean bold, boolean italic,
            boolean underline, boolean strike, int background, String link, String script,
            Revision revision, int effects, float spacing, float position, int scale, String ruby,
            int enclose, String charStyle, String themeColor, String themeFill, String highlight,
            String markup, String wrap) {
        this(font, size, color, bold, italic, underline, strike, background, link, script,
                revision, effects, spacing, position, scale, ruby, enclose, charStyle, themeColor,
                themeFill, highlight, markup, wrap, "");
    }

    /// The source file's tracked formatting change on this run (a `w:rPrChange`: who changed
    /// the run's properties, when, and what they were before), as its markup, or empty. Every
    /// derived copy starts without it, so changing the run's formatting again drops the record
    /// and the change is never written beside properties it does not describe. Part of
    /// equality, so a changed run is not merged with an unchanged neighbour.
    final String formatChange;

    /// A copy carrying a tracked formatting change, given as `formatChange` is.
    TextStyle withFormatChange(String value) {
        String v = value == null ? "" : value;
        if (v.equals(formatChange)) {
            return this;
        }
        return kept(new TextStyle(font, size, color, bold, italic, underline, strike, background, link,
                script, revision, effects, spacing, position, scale, ruby, enclose, charStyle,
                themeColor, themeFill, highlight, markup, wrap, v, linkField));
    }

    /// A copy carrying a tracked formatting change and the style the run had before it,
    /// which rejecting the change restores (null when unknown).
    TextStyle withFormatChange(String value, TextStyle before) {
        TextStyle s = kept(new TextStyle(font, size, color, bold, italic, underline, strike, background,
                link, script, revision, effects, spacing, position, scale, ruby, enclose, charStyle,
                themeColor, themeFill, highlight, markup, wrap, value == null ? "" : value,
                linkField));
        if (s.formatChange.length() > 0 && before != null) {
            // the run's link and revision are not formatting: rejecting keeps them
            s.formatBefore = before.withFormatChange("").withLink(link).withRevision(revision);
        }
        return s;
    }

    // The style before the tracked formatting change, or null. Set once, on a copy no one else
    // holds yet; every derived copy starts without it, as it starts without the record. Not
    // part of equality.
    private TextStyle formatBefore;

    // The language of the run's text, as a BCP 47 tag ("en-US"), or empty when the file gave
    // none. Set once, on a copy no one else holds yet, by kept() and withLanguage(); every
    // derived copy keeps it. Part of equality.
    private String language = "";

    private TextStyle kept(TextStyle t) {
        t.language = language;
        return t;
    }

    /// The language of this run's text as a BCP 47 tag such as `en-US`, or empty when none is
    /// stated. Spell checking and hyphenation follow it; it changes nothing on screen.
    ///
    /// #### Returns
    ///
    /// the tag, never null
    public String getLanguage() {
        return language;
    }

    /// A copy whose text is in another language.
    ///
    /// #### Parameters
    ///
    /// - `value`: a BCP 47 tag such as `en-US`, or null or empty for none
    ///
    /// #### Returns
    ///
    /// the derived style
    public TextStyle withLanguage(String value) {
        String v = value == null ? "" : value;
        if (v.equals(language)) {
            return this;
        }
        TextStyle t = kept(new TextStyle(font, size, color, bold, italic, underline, strike,
                background, link, script, revision, effects, spacing, position, scale, ruby,
                enclose, charStyle, themeColor, themeFill, highlight, markup, wrap, formatChange,
                linkField));
        t.language = v;
        return t;
    }

    /// The style this run had before its tracked formatting change, or null.
    TextStyle formatBefore() {
        return formatBefore;
    }

    private TextStyle(String font, float size, int color, boolean bold, boolean italic,
            boolean underline, boolean strike, int background, String link, String script,
            Revision revision, int effects, float spacing, float position, int scale, String ruby,
            int enclose, String charStyle, String themeColor, String themeFill, String highlight,
            String markup, String wrap, String formatChange) {
        this(font, size, color, bold, italic, underline, strike, background, link, script,
                revision, effects, spacing, position, scale, ruby, enclose, charStyle, themeColor,
                themeFill, highlight, markup, wrap, formatChange, "");
    }

    /// The instruction of the `HYPERLINK` field this run's link was read from (with its
    /// switches, such as `\o` and `\l`), or empty for a link of another kind. A writer puts
    /// the field back while the link is still the one the instruction names; every derived
    /// copy starts without it, so a relinked or reformatted run is written as a plain link.
    final String linkField;

    // the HYPERLINK field's code runs as read when they carry a tracked change (Word's
    // w:del around a delInstrText of the old target), or empty. Only `withLinkCode` sets it
    // and no derived copy keeps it, so an edited run writes the instruction from `linkField`
    String linkCode = "";

    /// A copy carrying the field code runs `value`, written in place of the instruction.
    TextStyle withLinkCode(String value) {
        TextStyle n = kept(new TextStyle(font, size, color, bold, italic, underline, strike, background, link,
                script, revision, effects, spacing, position, scale, ruby, enclose, charStyle,
                themeColor, themeFill, highlight, markup, wrap, formatChange, linkField));
        n.linkCode = value == null ? "" : value;
        return n;
    }

    // a Word ruby's w:rubyPr (alignment, guide size and raise) and the w:rPr of its guide run,
    // as read, or empty. Only `withRubyMarkup` sets them and no derived copy keeps them, so a
    // run whose guide or formatting is edited writes the ruby from the model
    String rubyPr = "";
    String rubyGuidePr = "";

    // an OpenDocument ruby's style:ruby-properties as read, or empty; kept like rubyPr, so an
    // edited run writes its ruby without a style rather than with one that no longer fits
    String rubyOdf = "";

    /// A copy carrying an OpenDocument ruby's `style:ruby-properties` as read.
    TextStyle withOdfRuby(String pr) {
        if (pr == null || pr.length() == 0) {
            return this;
        }
        TextStyle n = kept(new TextStyle(font, size, color, bold, italic, underline, strike, background, link,
                script, revision, effects, spacing, position, scale, ruby, enclose, charStyle,
                themeColor, themeFill, highlight, markup, wrap, formatChange, linkField));
        n.rubyPr = rubyPr;
        n.rubyGuidePr = rubyGuidePr;
        n.rubyOdf = pr;
        return n;
    }

    /// A copy carrying a Word ruby's properties and its guide run's properties as read.
    TextStyle withRubyMarkup(String pr, String guidePr) {
        TextStyle n = kept(new TextStyle(font, size, color, bold, italic, underline, strike, background, link,
                script, revision, effects, spacing, position, scale, ruby, enclose, charStyle,
                themeColor, themeFill, highlight, markup, wrap, formatChange, linkField));
        n.rubyPr = pr == null ? "" : pr;
        n.rubyGuidePr = guidePr == null ? "" : guidePr;
        return n;
    }

    /// A copy whose link came from a `HYPERLINK` field, given as `linkField` is.
    TextStyle withLinkField(String value) {
        String v = value == null ? "" : value;
        if (v.equals(linkField)) {
            return this;
        }
        return kept(new TextStyle(font, size, color, bold, italic, underline, strike, background, link,
                script, revision, effects, spacing, position, scale, ruby, enclose, charStyle,
                themeColor, themeFill, highlight, markup, wrap, formatChange, v));
    }

    private TextStyle(String font, float size, int color, boolean bold, boolean italic,
            boolean underline, boolean strike, int background, String link, String script,
            Revision revision, int effects, float spacing, float position, int scale, String ruby,
            int enclose, String charStyle, String themeColor, String themeFill, String highlight,
            String markup, String wrap, String formatChange, String linkField) {
        this.formatChange = formatChange == null ? "" : formatChange;
        this.linkField = linkField == null ? "" : linkField;
        if (Float.isNaN(size) || size <= 0 || size > 1638) {
            throw new IllegalArgumentException("Invalid font size " + size);
        }
        this.font = font == null || font.length() == 0 ? "Serif" : font;
        this.size = size;
        this.color = color & 0xffffff;
        this.bold = bold;
        this.italic = italic;
        this.underline = underline;
        this.strike = strike;
        this.background = background < 0 ? NO_BACKGROUND : background & 0xffffff;
        this.link = link == null ? "" : link;
        this.script = SUPERSCRIPT.equals(script) || SUBSCRIPT.equals(script) ? script : BASELINE;
        this.revision = revision;
        this.effects = effects & 1023;
        this.spacing = Float.isNaN(spacing) ? 0 : Math.max(-1584, Math.min(1584, spacing));
        this.position = Float.isNaN(position) ? 0 : Math.max(-1584, Math.min(1584, position));
        this.scale = scale <= 0 ? 100 : Math.min(600, scale);
        this.ruby = ruby == null ? "" : ruby;
        this.charStyle = charStyle == null ? "" : charStyle;
        this.themeColor = themeColor == null ? "" : themeColor;
        this.themeFill = themeFill == null ? "" : themeFill;
        this.highlight = highlight == null || this.background == NO_BACKGROUND ? "" : highlight;
        this.markup = markup == null ? "" : markup;
        this.wrap = wrap == null ? "" : wrap;
        this.enclose = enclose == ENCLOSE_CIRCLE || enclose == ENCLOSE_SQUARE ? enclose : ENCLOSE_NONE;
    }

    /// A copy with a different font family.
    ///
    /// #### Parameters
    ///
    /// - `value`: the family
    ///
    /// #### Returns
    ///
    /// the derived style
    public TextStyle withFont(String value) {
        return kept(new TextStyle(value, size, color, bold, italic, underline, strike, background, link,
                script, revision, effects, spacing, position, scale, ruby, enclose, charStyle, themeColor, themeFill, highlight, markup, wrap));
    }

    /// A copy with a different size.
    ///
    /// #### Parameters
    ///
    /// - `value`: the size in points
    ///
    /// #### Returns
    ///
    /// the derived style
    public TextStyle withSize(float value) {
        return kept(new TextStyle(font, value, color, bold, italic, underline, strike, background, link,
                script, revision, effects, spacing, position, scale, ruby, enclose, charStyle, themeColor, themeFill, highlight, markup, wrap));
    }

    /// A copy with a different text color.
    ///
    /// #### Parameters
    ///
    /// - `value`: the RGB color
    ///
    /// #### Returns
    ///
    /// the derived style
    public TextStyle withColor(int value) {
        return kept(new TextStyle(font, size, value, bold, italic, underline, strike, background, link,
                script, revision, effects, spacing, position, scale, ruby, enclose, charStyle, "", themeFill, highlight, markup, wrap));
    }

    /// A copy with a different highlight.
    ///
    /// #### Parameters
    ///
    /// - `value`: the RGB color, or `NO_BACKGROUND`
    ///
    /// #### Returns
    ///
    /// the derived style
    public TextStyle withBackground(int value) {
        return kept(new TextStyle(font, size, color, bold, italic, underline, strike, value, link,
                script, revision, effects, spacing, position, scale, ruby, enclose, charStyle, themeColor, "", "", markup, wrap));
    }

    /// A copy with bold switched.
    ///
    /// #### Parameters
    ///
    /// - `value`: bold or not
    ///
    /// #### Returns
    ///
    /// the derived style
    public TextStyle withBold(boolean value) {
        return kept(new TextStyle(font, size, color, value, italic, underline, strike, background, link,
                script, revision, effects, spacing, position, scale, ruby, enclose, charStyle, themeColor, themeFill, highlight, markup, wrap));
    }

    /// A copy with italic switched.
    ///
    /// #### Parameters
    ///
    /// - `value`: italic or not
    ///
    /// #### Returns
    ///
    /// the derived style
    public TextStyle withItalic(boolean value) {
        return kept(new TextStyle(font, size, color, bold, value, underline, strike, background, link,
                script, revision, effects, spacing, position, scale, ruby, enclose, charStyle, themeColor, themeFill, highlight, markup, wrap));
    }

    /// A copy with underline switched.
    ///
    /// #### Parameters
    ///
    /// - `value`: underlined or not
    ///
    /// #### Returns
    ///
    /// the derived style
    public TextStyle withUnderline(boolean value) {
        return kept(new TextStyle(font, size, color, bold, italic, value, strike, background, link,
                script, revision, value ? effects : effects & ~DOUBLE_UNDERLINE, spacing, position,
                scale, ruby, enclose, charStyle, themeColor, themeFill, highlight, markup, wrap));
    }

    /// A copy with strike-through switched.
    ///
    /// #### Parameters
    ///
    /// - `value`: struck through or not
    ///
    /// #### Returns
    ///
    /// the derived style
    public TextStyle withStrike(boolean value) {
        return kept(new TextStyle(font, size, color, bold, italic, underline, value, background, link,
                script, revision, value ? effects : effects & ~DOUBLE_STRIKE, spacing, position,
                scale, ruby, enclose, charStyle, themeColor, themeFill, highlight, markup, wrap));
    }

    /// A copy with a different hyperlink.
    ///
    /// #### Parameters
    ///
    /// - `value`: the target, or null or empty for none
    ///
    /// #### Returns
    ///
    /// the derived style
    public TextStyle withLink(String value) {
        return kept(new TextStyle(font, size, color, bold, italic, underline, strike, background, value,
                script, revision, effects, spacing, position, scale, ruby, enclose, charStyle, themeColor, themeFill, highlight, markup, wrap));
    }

    /// A copy with a different baseline position.
    ///
    /// #### Parameters
    ///
    /// - `value`: `BASELINE`, `SUPERSCRIPT` or `SUBSCRIPT`
    ///
    /// #### Returns
    ///
    /// the derived style
    public TextStyle withScript(String value) {
        return kept(new TextStyle(font, size, color, bold, italic, underline, strike, background, link,
                value, revision, effects, spacing, position, scale, ruby, enclose, charStyle, themeColor, themeFill, highlight, markup, wrap));
    }

    /// A copy marked as a tracked change, or with the mark removed.
    ///
    /// #### Parameters
    ///
    /// - `value`: the revision, or null
    ///
    /// #### Returns
    ///
    /// the derived style
    public TextStyle withRevision(Revision value) {
        return kept(new TextStyle(font, size, color, bold, italic, underline, strike, background, link,
                script, value, effects, spacing, position, scale, ruby, enclose, charStyle, themeColor, themeFill, highlight, markup, wrap));
    }

    /// Whether an effect bit is set.
    ///
    /// #### Parameters
    ///
    /// - `effect`: one of the effect bits, such as `SMALL_CAPS`
    ///
    /// #### Returns
    ///
    /// true when set
    public boolean has(int effect) {
        return (effects & effect) == effect;
    }

    /// A copy with an effect bit switched. Switching on `DOUBLE_UNDERLINE` also underlines and
    /// `DOUBLE_STRIKE` also strikes through.
    ///
    /// #### Parameters
    ///
    /// - `effect`: one of the effect bits
    ///
    /// - `value`: on or off
    ///
    /// #### Returns
    ///
    /// the derived style
    public TextStyle withEffect(int effect, boolean value) {
        int e = value ? effects | effect : effects & ~effect;
        boolean u = underline || value && (effect & DOUBLE_UNDERLINE) != 0;
        boolean k = strike || value && (effect & DOUBLE_STRIKE) != 0;
        return kept(new TextStyle(font, size, color, bold, italic, u, k, background, link, script,
                revision, e, spacing, position, scale, ruby, enclose, charStyle, themeColor, themeFill, highlight, markup, wrap));
    }

    /// A copy with every effect bit replaced, underline and strike-through left as they are.
    ///
    /// #### Parameters
    ///
    /// - `value`: the effect bits
    ///
    /// #### Returns
    ///
    /// the derived style
    public TextStyle withEffects(int value) {
        return kept(new TextStyle(font, size, color, bold, italic, underline, strike, background, link,
                script, revision, value, spacing, position, scale, ruby, enclose, charStyle, themeColor, themeFill, highlight, markup, wrap));
    }

    /// A copy with different character spacing.
    ///
    /// #### Parameters
    ///
    /// - `value`: extra points after each character, negative to condense
    ///
    /// #### Returns
    ///
    /// the derived style
    public TextStyle withSpacing(float value) {
        return kept(new TextStyle(font, size, color, bold, italic, underline, strike, background, link,
                script, revision, effects, value, position, scale, ruby, enclose, charStyle, themeColor, themeFill, highlight, markup, wrap));
    }

    /// A copy raised or lowered.
    ///
    /// #### Parameters
    ///
    /// - `value`: points above the baseline, negative for below
    ///
    /// #### Returns
    ///
    /// the derived style
    public TextStyle withPosition(float value) {
        return kept(new TextStyle(font, size, color, bold, italic, underline, strike, background, link,
                script, revision, effects, spacing, value, scale, ruby, enclose, charStyle, themeColor, themeFill, highlight, markup, wrap));
    }

    /// A copy with a different horizontal scale.
    ///
    /// #### Parameters
    ///
    /// - `value`: the width in percent, 100 for normal
    ///
    /// #### Returns
    ///
    /// the derived style
    public TextStyle withScale(int value) {
        return kept(new TextStyle(font, size, color, bold, italic, underline, strike, background, link,
                script, revision, effects, spacing, position, value, ruby, enclose, charStyle, themeColor, themeFill, highlight, markup, wrap));
    }

    /// A copy with a phonetic guide over the run.
    ///
    /// #### Parameters
    ///
    /// - `value`: the guide text, null or empty for none
    ///
    /// #### Returns
    ///
    /// the derived style
    public TextStyle withRuby(String value) {
        return kept(new TextStyle(font, size, color, bold, italic, underline, strike, background, link,
                script, revision, effects, spacing, position, scale, value, enclose, charStyle, themeColor, themeFill, highlight, markup, wrap));
    }

    /// A copy with an enclosure around the characters.
    ///
    /// #### Parameters
    ///
    /// - `value`: `ENCLOSE_NONE`, `ENCLOSE_CIRCLE` or `ENCLOSE_SQUARE`
    ///
    /// #### Returns
    ///
    /// the derived style
    public TextStyle withEnclose(int value) {
        return kept(new TextStyle(font, size, color, bold, italic, underline, strike, background, link,
                script, revision, effects, spacing, position, scale, ruby, value, charStyle, themeColor, themeFill, highlight, markup, wrap));
    }

    /// A copy naming a different character style.
    ///
    /// #### Parameters
    ///
    /// - `value`: the character style's name, or null for none
    ///
    /// #### Returns
    ///
    /// the derived style
    public TextStyle withCharStyle(String value) {
        return kept(new TextStyle(font, size, color, bold, italic, underline, strike, background, link,
                script, revision, effects, spacing, position, scale, ruby, enclose, value, themeColor, themeFill, highlight, markup, wrap));
    }

    /// A copy carrying `other`'s effects, spacing, position and scale.
    ///
    /// #### Parameters
    ///
    /// - `other`: the style to take them from
    ///
    /// #### Returns
    ///
    /// the derived style
    public TextStyle withEffectsOf(TextStyle other) {
        return kept(new TextStyle(font, size, color, bold, italic, underline, strike, background, link,
                script, revision, other.effects, other.spacing, other.position, other.scale, ruby, enclose, charStyle, themeColor, themeFill, highlight, markup, wrap));
    }

    /// A copy whose text color comes from the theme.
    ///
    /// #### Parameters
    ///
    /// - `ref`: the theme reference, as `DocTheme.themeRef` writes it
    ///
    /// - `rgb`: the color it resolves to
    ///
    /// #### Returns
    ///
    /// the derived style
    public TextStyle withThemeColor(String ref, int rgb) {
        return kept(new TextStyle(font, size, rgb, bold, italic, underline, strike, background, link,
                script, revision, effects, spacing, position, scale, ruby, enclose, charStyle, ref, themeFill, highlight, markup, wrap));
    }

    /// A copy whose background comes from the theme.
    ///
    /// #### Parameters
    ///
    /// - `ref`: the theme reference, as `DocTheme.themeRef` writes it
    ///
    /// - `rgb`: the color it resolves to
    ///
    /// #### Returns
    ///
    /// the derived style
    public TextStyle withThemeFill(String ref, int rgb) {
        return kept(new TextStyle(font, size, color, bold, italic, underline, strike, rgb, link,
                script, revision, effects, spacing, position, scale, ruby, enclose, charStyle, themeColor, ref, "", markup, wrap));
    }

    /// A copy carrying theme references for colours it already holds resolved; a null or empty
    /// reference keeps the current one.
    ///
    /// #### Parameters
    ///
    /// - `colorRef`: the text colour's reference, or null
    ///
    /// - `fillRef`: the background's reference, or null
    ///
    /// #### Returns
    ///
    /// the derived style
    public TextStyle withThemeRefs(String colorRef, String fillRef) {
        String c = colorRef == null || colorRef.length() == 0 ? themeColor : colorRef;
        String f = fillRef == null || fillRef.length() == 0 ? themeFill : fillRef;
        if (c.equals(themeColor) && f.equals(themeFill)) {
            return this;
        }
        return kept(new TextStyle(font, size, color, bold, italic, underline, strike, background, link,
                script, revision, effects, spacing, position, scale, ruby, enclose, charStyle, c, f, highlight, markup, wrap));
    }

    /// A copy whose background is a named highlighter colour.
    ///
    /// #### Parameters
    ///
    /// - `name`: the highlight name, as a WordprocessingML `w:highlight` writes it
    ///
    /// - `rgb`: the colour it resolves to, or `NO_BACKGROUND` for none
    ///
    /// #### Returns
    ///
    /// the derived style
    public TextStyle withHighlight(String name, int rgb) {
        return kept(new TextStyle(font, size, color, bold, italic, underline, strike, rgb, link,
                script, revision, effects, spacing, position, scale, ruby, enclose, charStyle, themeColor, "", name, markup, wrap));
    }

    /// Whether the run is drawn as capitals, by `ALL_CAPS` or `SMALL_CAPS`.
    ///
    /// #### Returns
    ///
    /// true when its letters are folded to capitals
    public boolean isCapitals() {
        return (effects & (ALL_CAPS | SMALL_CAPS)) != 0;
    }

    /// The text as it is drawn: folded to capitals for `ALL_CAPS` and `SMALL_CAPS`. Only ASCII
    /// letters are folded, so the result never depends on the device locale.
    ///
    /// #### Parameters
    ///
    /// - `text`: the stored text
    ///
    /// #### Returns
    ///
    /// the text to draw
    public String displayText(String text) {
        if (!isCapitals() || text == null) {
            return text;
        }
        StringBuilder b = null;
        for (int i = 0; i < text.length(); i++) {
            char c = text.charAt(i);
            if (c >= 'a' && c <= 'z') {
                if (b == null) {
                    b = new StringBuilder(text);
                }
                b.setCharAt(i, (char) (c - 'a' + 'A'));
            }
        }
        return b == null ? text : b.toString();
    }

    /// Two styles are equal when every attribute is.
    ///
    /// #### Parameters
    ///
    /// - `o`: the other object
    ///
    /// #### Returns
    ///
    /// true when equal
    @Override
    public boolean equals(Object o) {
        if (this == o) {
            return true;
        }
        if (!(o instanceof TextStyle)) {
            return false;
        }
        TextStyle t = (TextStyle) o;
        return font.equals(t.font) && Float.floatToIntBits(size) == Float.floatToIntBits(t.size)
                && color == t.color && background == t.background && bold == t.bold
                && italic == t.italic && underline == t.underline && strike == t.strike
                && link.equals(t.link) && script.equals(t.script)
                && effects == t.effects && scale == t.scale
                && Float.floatToIntBits(spacing) == Float.floatToIntBits(t.spacing)
                && Float.floatToIntBits(position) == Float.floatToIntBits(t.position)
                && ruby.equals(t.ruby) && enclose == t.enclose && charStyle.equals(t.charStyle)
                && themeColor.equals(t.themeColor) && themeFill.equals(t.themeFill)
                && highlight.equals(t.highlight)
                && markup.equals(t.markup) && wrap.equals(t.wrap)
                && formatChange.equals(t.formatChange) && linkField.equals(t.linkField)
                && linkCode.equals(t.linkCode)
                && rubyPr.equals(t.rubyPr) && rubyGuidePr.equals(t.rubyGuidePr)
                && language.equals(t.language)
                && (revision == null ? t.revision == null : revision.equals(t.revision));
    }

    /// A hash consistent with `equals`.
    ///
    /// #### Returns
    ///
    /// the hash
    @Override
    public int hashCode() {
        int h = font.hashCode() + markup.hashCode() * 17 + wrap.hashCode() * 13 + formatChange.hashCode()
                + linkField.hashCode() * 5 + language.hashCode() * 11;
        h = h * 31 + Float.floatToIntBits(size);
        h = h * 31 + color;
        h = h * 31 + background;
        h = h * 31 + (bold ? 1 : 0) + (italic ? 2 : 0) + (underline ? 4 : 0) + (strike ? 8 : 0);
        h = h * 31 + link.hashCode();
        h = h * 31 + script.hashCode();
        h = h * 31 + effects;
        h = h * 31 + scale;
        h = h * 31 + Float.floatToIntBits(spacing);
        h = h * 31 + Float.floatToIntBits(position);
        h = h * 31 + ruby.hashCode() + enclose + charStyle.hashCode() + themeColor.hashCode() * 7 + themeFill.hashCode()
                + highlight.hashCode() * 3;
        return h * 31 + (revision == null ? 0 : revision.hashCode());
    }
}
