/*
 * Copyright (c) 2026, Codename One and/or its affiliates.
 *
 * Permission is hereby granted, free of charge, to any person obtaining a copy
 * of this software and associated documentation files (the "Software"), to
 * deal in the Software without restriction, including without limitation the
 * rights to use, copy, modify, merge, publish, distribute, sublicense, and/or
 * sell copies of the Software, and to permit persons to whom the Software is
 * furnished to do so.
 *
 * THE SOFTWARE IS PROVIDED "AS IS", WITHOUT WARRANTY OF ANY KIND, EXPRESS OR
 * IMPLIED, INCLUDING BUT NOT LIMITED TO THE WARRANTIES OF MERCHANTABILITY,
 * FITNESS FOR A PARTICULAR PURPOSE AND NONINFRINGEMENT. IN NO EVENT SHALL THE
 * AUTHORS OR COPYRIGHT HOLDERS BE LIABLE FOR ANY CLAIM, DAMAGES OR OTHER
 * LIABILITY, WHETHER IN AN ACTION OF CONTRACT, TORT OR OTHERWISE, ARISING
 * FROM, OUT OF OR IN CONNECTION WITH THE SOFTWARE OR THE USE OR OTHER DEALINGS
 * IN THE SOFTWARE.
 */
package com.codenameone.examples.tells.play;

import com.codename1.ui.CN;
import com.codename1.ui.Font;

/// The type and the palette of everything painted in code -- the HUD, the
/// card faces, the portraits -- matching `theme.css`. The type is the
/// platform's own (San Francisco, Roboto) through the native font names, so
/// it renders as crisply as the system's own screens and ships no file.
public final class Art {
    public static final int BG = 0x0b0e13;
    public static final int SURFACE = 0x141922;
    public static final int SURFACE_2 = 0x1c2330;
    public static final int LINE = 0x2a3342;
    public static final int TEXT = 0xf3f1ec;
    public static final int MUTED = 0x8b95a5;
    public static final int GOLD = 0xd6b46a;
    public static final int GOLD_LIGHT = 0xe8cd8f;
    public static final int GOOD = 0x2fbf86;
    public static final int DANGER = 0xe5484d;

    private Art() {
    }

    /// Bold, for names, numbers and titles, at `mm` millimetres.
    public static Font title(float mm) {
        return titlePx(CN.convertToPixels(mm));
    }

    /// Regular, for everything else.
    public static Font body(float mm) {
        return bodyPx(CN.convertToPixels(mm));
    }

    /// Light, for big numbers.
    public static Font light(float mm) {
        return font("native:MainLight", CN.convertToPixels(mm));
    }

    public static Font titlePx(float px) {
        return font("native:MainBold", px);
    }

    public static Font bodyPx(float px) {
        return font("native:MainRegular", px);
    }

    private static Font font(String nativeName, float px) {
        if (Font.isNativeFontSchemeSupported()) {
            Font f = Font.createTrueTypeFont(nativeName, nativeName);
            if (f != null) {
                return f.derive(Math.max(6f, px), Font.STYLE_PLAIN);
            }
        }
        return Font.createSystemFont(Font.FACE_SYSTEM, Font.STYLE_PLAIN, Font.SIZE_MEDIUM);
    }
}
