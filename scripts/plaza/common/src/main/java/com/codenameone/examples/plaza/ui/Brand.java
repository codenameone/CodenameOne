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
package com.codenameone.examples.plaza.ui;

import com.codename1.ui.plaf.RoundBorder;
import com.codename1.ui.plaf.UIManager;
import java.util.Hashtable;

/// The network's primary colour, laid over the theme.
///
/// `theme.css` is compiled with one brand colour. An admin can publish another,
/// so every style the stylesheet paints with `--brand` (and its pressed and
/// tinted shades) is repainted here, in the light look and the dark one, from
/// the published colour. Like [Look], it reaches the screens built after it;
/// the caller rebuilds what is on screen.
public final class Brand {
    /// Styles whose background is the brand colour.
    private static final String[] FILLED = {
        "WlHero", "WlPrimary", "WlAvatar", "WlGo", "WlSidePicked", "WlCardFace", "Switch.sel#"
    };

    /// Styles whose text or icon is the brand colour.
    private static final String[] INKED = {
        "WlLink", "WlRoute", "WlRing", "WlPulse", "WlBannerIcon", "WlChart", "WlMeter",
        "WlStepLabel", "WlModeBadge", "WlPostActionOn", "WlTag", "WlPostLink", "WlPlay",
        "WlAction.press#", "WlPostAction.press#"
    };

    /// Styles whose background is a pale tint of the brand colour.
    private static final String[] TINTED = {
        "WlBannerIcon", "WlModeBadge", "WlTag", "WlOptionPicked", "WlField.sel#", "WlLink.press#"
    };

    /// Styles that darken when pressed.
    private static final String[] PRESSED = {"WlPrimary.press#", "WlGo.press#"};

    private static int applied = -1;

    private Brand() {
    }

    /// Paints the theme in `primary` (0xRRGGBB). Answers whether anything changed.
    public static boolean apply(int primary) {
        if (primary == applied) {
            return false;
        }
        applied = primary;
        int light = mix(primary, 0xffffff, 0.35f);
        Hashtable<String, Object> props = new Hashtable<String, Object>();
        put(props, FILLED, "bgColor", primary, light);
        put(props, INKED, "fgColor", primary, light);
        put(props, TINTED, "bgColor", mix(primary, 0xffffff, 0.9f), mix(primary, 0x000000, 0.75f));
        put(props, PRESSED, "bgColor", mix(primary, 0x000000, 0.2f), mix(primary, 0xffffff, 0.2f));
        // A round or pill background is a border that carries its own colour,
        // which a new background colour does not reach.
        int tint = mix(primary, 0xffffff, 0.9f);
        int darkTint = mix(primary, 0x000000, 0.75f);
        round(props, "WlAvatar.", primary, light, false);
        round(props, "WlGo.", primary, light, false);
        round(props, "WlBannerIcon.", tint, darkTint, false);
        round(props, "WlModeBadge.", tint, darkTint, true);
        UIManager.getInstance().addThemeProps(props);
        return true;
    }

    private static void put(Hashtable<String, Object> props, String[] styles, String key,
            int lightColor, int darkColor) {
        for (String style : styles) {
            // A state is spelled "Name.sel#"; the plain style is "Name.".
            String name = style.endsWith("#") ? style : style + ".";
            props.put(name + key, hex(lightColor));
            props.put("$Dark" + name + key, hex(darkColor));
        }
    }

    private static void round(Hashtable<String, Object> props, String name, int lightColor,
            int darkColor, boolean pill) {
        props.put(name + "border", circle(lightColor, pill));
        props.put("$Dark" + name + "border", circle(darkColor, pill));
    }

    /// A circle (or a pill) filled with `color`.
    public static RoundBorder circle(int color, boolean pill) {
        return RoundBorder.create().color(color).rectangle(pill);
    }

    /// `from` moved `amount` (0..1) of the way to `to`.
    static int mix(int from, int to, float amount) {
        int r = channel(from >> 16, to >> 16, amount);
        int g = channel(from >> 8, to >> 8, amount);
        int b = channel(from, to, amount);
        return (r << 16) | (g << 8) | b;
    }

    private static int channel(int from, int to, float amount) {
        int a = from & 0xff;
        int b = to & 0xff;
        return Math.round(a + (b - a) * amount) & 0xff;
    }

    private static String hex(int color) {
        String text = Integer.toHexString(color & 0xffffff);
        StringBuilder out = new StringBuilder();
        for (int iter = text.length(); iter < 6; iter++) {
            out.append('0');
        }
        return out.append(text).toString();
    }
}
