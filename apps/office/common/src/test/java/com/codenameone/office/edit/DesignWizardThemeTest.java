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
package com.codenameone.office.edit;

import org.junit.jupiter.api.Test;

import java.io.File;
import java.nio.file.Files;

import static org.junit.jupiter.api.Assertions.assertTrue;

/// The design wizard's tiles use the `DesignWizardItem` UIID; the office theme must
/// style it in light and dark, or the tiles fall back to a bare button.
public class DesignWizardThemeTest {

    @Test
    public void themeStylesWizardTilesInLightAndDark() throws Exception {
        File css = new File("src/main/css/theme.css");
        String s = new String(Files.readAllBytes(css.toPath()), "UTF-8");
        int dark = s.indexOf("@media (prefers-color-scheme: dark)");
        assertTrue(dark > 0, "the theme has a dark block");
        int light = s.indexOf("DesignWizardItem {");
        assertTrue(light > 0 && light < dark, "a light DesignWizardItem rule");
        assertTrue(s.indexOf("DesignWizardItem {", dark) > dark, "a dark DesignWizardItem rule");
        assertTrue(s.indexOf("DesignWizardItem.pressed") > 0, "a pressed state");
    }
}
