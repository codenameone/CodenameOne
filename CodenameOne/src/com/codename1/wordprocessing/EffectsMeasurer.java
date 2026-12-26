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

/// Applies a run's character effects to another measurer: capitals and small capitals,
/// character spacing, horizontal scale and hidden text. `DocumentLayout` and `LayoutPainter`
/// wrap whatever measurer they are given in one, so every width they agree on includes the
/// effects.
///
/// Hidden text measures zero wide and is not drawn. To lay it out and show it, as a
/// "show formatting marks" view does, hand the layout a measurer made with `showHidden`:
///
/// ```java
/// Document doc = new DocumentModel().getDocument();
/// DocumentLayout l = new DocumentLayout(doc, new EffectsMeasurer(new ScreenMeasurer(), true));
/// ```
public final class EffectsMeasurer implements Measurer {
    /// The size of a small capital relative to a capital.
    public static final float SMALL_CAPS_RATIO = 0.8f;

    private final Measurer base;
    private final boolean showHidden;

    /// Wraps a measurer.
    ///
    /// #### Parameters
    ///
    /// - `base`: the measurer of plain text
    ///
    /// - `showHidden`: true to lay out hidden text like any other
    public EffectsMeasurer(Measurer base, boolean showHidden) {
        if (base == null) {
            throw new IllegalArgumentException("A measurer is required");
        }
        this.base = base instanceof EffectsMeasurer ? ((EffectsMeasurer) base).base : base;
        this.showHidden = showHidden;
    }

    /// A measurer applying effects and hiding hidden text: `m` itself when it already is one.
    ///
    /// #### Parameters
    ///
    /// - `m`: the measurer
    ///
    /// #### Returns
    ///
    /// the effects measurer
    public static EffectsMeasurer wrap(Measurer m) {
        return m instanceof EffectsMeasurer ? (EffectsMeasurer) m : new EffectsMeasurer(m, false);
    }

    /// The measurer of plain text this one wraps.
    ///
    /// #### Returns
    ///
    /// the wrapped measurer
    public Measurer getBase() {
        return base;
    }

    /// Whether hidden text is laid out.
    ///
    /// #### Returns
    ///
    /// true when it is
    public boolean isShowHidden() {
        return showHidden;
    }

    /// Whether a run is left out of the layout: hidden text while hidden text is not shown.
    ///
    /// #### Parameters
    ///
    /// - `style`: the run style
    ///
    /// #### Returns
    ///
    /// true when it takes no room and is not drawn
    public boolean isInvisible(TextStyle style) {
        return !showHidden && style.has(TextStyle.HIDDEN);
    }

    /// The style a small capital is drawn in.
    ///
    /// #### Parameters
    ///
    /// - `style`: the run style
    ///
    /// #### Returns
    ///
    /// the same style at the reduced size
    public static TextStyle smallCapStyle(TextStyle style) {
        return style.withSize(Math.max(0.5f, style.size * SMALL_CAPS_RATIO));
    }

    /// Whether small capitals apply to a run: `ALL_CAPS` wins when both are set.
    ///
    /// #### Parameters
    ///
    /// - `style`: the run style
    ///
    /// #### Returns
    ///
    /// true when its lowercase letters are drawn reduced
    public static boolean isSmallCaps(TextStyle style) {
        return style.has(TextStyle.SMALL_CAPS) && !style.has(TextStyle.ALL_CAPS);
    }

    /// The end of the stretch of `text` from `start` whose characters are all, or all not,
    /// lowercase ASCII letters: the pieces small capitals draw at one size.
    ///
    /// #### Parameters
    ///
    /// - `text`: the stored text
    ///
    /// - `start`: where the stretch begins
    ///
    /// #### Returns
    ///
    /// the index after it
    public static int smallCapStretch(String text, int start) {
        boolean lower = isLower(text.charAt(start));
        int i = start + 1;
        while (i < text.length() && isLower(text.charAt(i)) == lower) {
            i++;
        }
        return i;
    }

    /// Whether a character is a lowercase ASCII letter, which small capitals reduce.
    ///
    /// #### Parameters
    ///
    /// - `c`: the character
    ///
    /// #### Returns
    ///
    /// true for `a` to `z`
    public static boolean isLower(char c) {
        return c >= 'a' && c <= 'z';
    }

    @Override
    public float width(String text, TextStyle style) {
        if (text.length() == 0 || isInvisible(style)) {
            return 0;
        }
        float w;
        if (isSmallCaps(style)) {
            w = 0;
            TextStyle small = smallCapStyle(style);
            int i = 0;
            while (i < text.length()) {
                int end = smallCapStretch(text, i);
                String piece = style.displayText(text.substring(i, end));
                w += base.width(piece, isLower(text.charAt(i)) ? small : style);
                i = end;
            }
        } else {
            w = base.width(style.displayText(text), style);
        }
        if (style.scale != 100) {
            w = w * style.scale / 100f;
        }
        return Math.max(0, w + style.spacing * text.length());
    }

    @Override
    public float ascent(TextStyle style) {
        return base.ascent(style);
    }

    @Override
    public float descent(TextStyle style) {
        return base.descent(style);
    }
}
