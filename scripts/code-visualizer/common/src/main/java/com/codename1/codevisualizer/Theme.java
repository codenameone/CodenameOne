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
package com.codename1.codevisualizer;

import com.codename1.io.Preferences;
import com.codename1.ui.CN;
import com.codename1.ui.Component;
import com.codename1.ui.Container;
import com.codename1.ui.Font;
import com.codename1.ui.TextArea;
import com.codename1.ui.plaf.Style;
import com.codename1.ui.plaf.UIManager;

import java.util.HashMap;
import java.util.Map;

/// The app's two reader settings, dark mode and text size, and the colors its own painters
/// read.
///
/// Nothing here styles a component. Stock components wear the native desktop theme; the
/// diff and the diagrams read their colors from UIIDs in `theme.css`, so they follow the
/// platform and its dark mode. Dark mode is the framework's (`CN.setDarkMode`); the text
/// size is a factor applied to each component's own theme font.
final class Theme {
    private static final String PREF_DARK = "codevisualizer.dark";
    private static final String PREF_SCALE = "codevisualizer.textScale";
    private static final float MIN_SCALE = 0.8f;
    private static final float MAX_SCALE = 1.8f;
    private static final String SCALED = "codevisualizer.scaledFrom";
    private static float scale = 1f;
    private static final Map<String, Font> FONTS = new HashMap<String, Font>();

    private Theme() {
    }

    /// Applies the stored settings; call before the first form is built.
    static void load() {
        Boolean os = CN.isDarkMode();
        CN.setDarkMode(Boolean.valueOf(Preferences.get(PREF_DARK, os != null && os.booleanValue())));
        scale = clamp(Preferences.get(PREF_SCALE, 1f));
    }

    static boolean isDark() {
        Boolean d = CN.isDarkMode();
        return d != null && d.booleanValue();
    }

    /// Switches dark mode and re-reads the theme.
    static void setDark(boolean dark) {
        Preferences.set(PREF_DARK, dark);
        CN.setDarkMode(Boolean.valueOf(dark));
        UIManager.getInstance().refreshTheme();
        FONTS.clear();
    }

    static float getScale() {
        return scale;
    }

    static void setScale(float s) {
        scale = clamp(s);
        FONTS.clear();
        Preferences.set(PREF_SCALE, scale);
    }

    private static float clamp(float s) {
        return Math.max(MIN_SCALE, Math.min(MAX_SCALE, Math.round(s * 10) / 10f));
    }

    /// Scales the fonts under `c` by the text size, from each component's theme font, so it
    /// is safe to call again after a change.
    static void applyScale(Component c) {
        if (c == null) {
            return;
        }
        Style s = c.getUnselectedStyle();
        Object from = c.getClientProperty(SCALED);
        Font base = from instanceof Font ? (Font) from : s.getFont();
        if (base != null && base.isTTFNativeFont()) {
            if (from == null) {
                c.putClientProperty(SCALED, base);
            }
            Font f = scale == 1f ? base : base.derive(base.getPixelSize() * scale, base.getStyle());
            c.getAllStyles().setFont(f);
        }
        if (c instanceof TextArea) {
            applyScale(((TextArea) c).getHintLabel());
        }
        if (c instanceof Container) {
            Container k = (Container) c;
            for (int i = 0; i < k.getComponentCount(); i++) {
                applyScale(k.getComponentAt(i));
            }
        }
    }

    // ------------------------------------------------------------------ colors from UIIDs

    private static Style uiid(String name) {
        return UIManager.getInstance().getComponentStyle(name);
    }

    static int fg(String uiid) {
        return uiid(uiid).getFgColor();
    }

    static int bg(String uiid) {
        return uiid(uiid).getBgColor();
    }

    static int panel() {
        return bg("DiffContext");
    }

    static int card() {
        return bg("NodeGraphNode");
    }

    static int cardHot() {
        return bg("DiffFocus");
    }

    static int line() {
        return fg("NodeGraphGrid");
    }

    static int text() {
        return fg("DiffContext");
    }

    static int muted() {
        return fg("DiffGutter");
    }

    static int accent() {
        return fg("NodeGraphNodeSelected");
    }

    static int added() {
        return fg("VizAdded");
    }

    static int addedBackground() {
        return bg("DiffAdded");
    }

    static int removed() {
        return fg("DiffRemoved");
    }

    static int removedBackground() {
        return bg("DiffRemoved");
    }

    static int modified() {
        return fg("VizModified");
    }

    static int impacted() {
        return fg("VizImpacted");
    }

    static int gutter() {
        return bg("DiffGutter");
    }

    static int fold() {
        return bg("DiffFold");
    }

    static int foldText() {
        return fg("DiffFold");
    }

    // ------------------------------------------------------------------ type

    /// The diff's font: the DiffContext font at the reader's text size.
    static Font code() {
        Font f = FONTS.get("code");
        if (f == null) {
            Font base = uiid("DiffContext").getFont();
            f = base.isTTFNativeFont() ? base.derive(base.getPixelSize() * scale, Font.STYLE_PLAIN) : base;
            FONTS.put("code", f);
        }
        return f;
    }

    /// A length in pixels, in units of the code font's height so spacing tracks the text.
    static int px(float mm) {
        return Math.max(1, Math.round(mm * code().getHeight() / 4.5f));
    }

    /// A side-by-side split in the app's look: a thin divider that is dragged to resize,
    /// with small arrows that fold a side away.
    static com.codename1.components.SplitPane.Settings split(String min, String preferred, String max) {
        return split(com.codename1.components.SplitPane.HORIZONTAL_SPLIT, min, preferred, max);
    }

    /// A split in either orientation, `SplitPane.HORIZONTAL_SPLIT` or `VERTICAL_SPLIT`.
    static com.codename1.components.SplitPane.Settings split(int orientation, String min, String preferred,
                                                             String max) {
        return new com.codename1.components.SplitPane.Settings()
                .orientation(orientation).insets(min, preferred, max)
                .dividerUIID("VizDivider").buttonUIIDs("VizDividerButton").dividerThicknessMM(2f);
    }
}
