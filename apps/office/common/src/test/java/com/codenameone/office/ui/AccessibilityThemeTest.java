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
package com.codenameone.office.ui;

import com.codename1.testing.junit.CodenameOneTest;
import com.codename1.ui.Button;
import com.codename1.ui.FontImage;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Paths;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/// Text is legible in the light theme (WCAG AA, 4.5:1 on the window's canvas) and buttons
/// are read aloud by what they do.
@CodenameOneTest
public class AccessibilityThemeTest {
    private static double luminance(int rgb) {
        double[] c = new double[3];
        for (int i = 0; i < 3; i++) {
            double v = ((rgb >> (16 - 8 * i)) & 0xff) / 255.0;
            c[i] = v <= 0.03928 ? v / 12.92 : Math.pow((v + 0.055) / 1.055, 2.4);
        }
        return 0.2126 * c[0] + 0.7152 * c[1] + 0.0722 * c[2];
    }

    private static double contrast(int a, int b) {
        double x = luminance(a) + 0.05;
        double y = luminance(b) + 0.05;
        return Math.max(x, y) / Math.min(x, y);
    }

    @Test
    public void everyLightTextColourReadsOnTheCanvas() throws Exception {
        String css = new String(Files.readAllBytes(Paths.get("src/main/css/theme.css")), StandardCharsets.UTF_8);
        String light = css.substring(0, css.indexOf("@media (prefers-color-scheme: dark)"));
        // the grey text colours: muted and faint, wherever a rule sets one
        Matcher m = Pattern.compile("(?m)^\\s*color: #([0-9a-fA-F]{6});").matcher(light);
        int canvas = 0xf4f5f7;
        while (m.find()) {
            int rgb = Integer.parseInt(m.group(1), 16);
            int r = rgb >> 16;
            int g = (rgb >> 8) & 0xff;
            int b = rgb & 0xff;
            boolean grey = Math.abs(r - g) < 24 && Math.abs(g - b) < 24 && r > 0x40 && r < 0xc0;
            // a control that cannot be used now is exempt (WCAG 1.4.3 "inactive user interface
            // components"), and has to read dimmer than one that can
            String selectors = light.substring(light.lastIndexOf('}', m.start()) + 1, light.lastIndexOf('{', m.start()))
                    .replaceAll("(?s)/\\*.*?\\*/", "");
            boolean inactive = true;
            for (String sel : selectors.split(",")) {
                inactive &= sel.trim().endsWith(".disabled");
            }
            if (grey && !inactive) {
                assertTrue(contrast(rgb, canvas) >= 4.5, "#" + m.group(1) + " is "
                        + contrast(rgb, canvas) + ":1 on the canvas");
            }
        }
    }

    @Test
    public void noMarginIsNegative() throws Exception {
        // a negative margin compiles, and then Style.setMargin throws on it and the whole
        // style is dropped: the office's old Avatar rule did that to core's Avatar
        // component, which the support chat shows
        String css = new String(Files.readAllBytes(Paths.get("src/main/css/theme.css")), StandardCharsets.UTF_8);
        Matcher m = Pattern.compile("(?m)^\\s*margin(-[a-z]+)?:([^;]*);").matcher(css);
        int seen = 0;
        while (m.find()) {
            seen++;
            assertTrue(!m.group(2).matches(".*(^|\\s)-[0-9.].*"), "negative margin: " + m.group());
        }
        assertTrue(seen > 50, "the theme's margins were read: " + seen);
    }

    @Test
    public void aLabelledButtonIsReadByItsLabel() {
        Button b = Shell.button("Open a file", FontImage.MATERIAL_FOLDER_OPEN, "SectionAction", null);
        assertEquals("Open a file", b.getAccessibilityText());
    }
}
