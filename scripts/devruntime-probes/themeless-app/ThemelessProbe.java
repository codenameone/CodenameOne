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
import com.codename1.system.Lifecycle;
import com.codename1.ui.*;
import com.codename1.ui.plaf.UIManager;
import com.codename1.ui.util.Resources;

/**
 * A program with no theme, entered through a Lifecycle as a real app is.
 *
 * Lifecycle.init opens "/theme" itself; with nothing pushed under that name
 * it used to fall through to Codename One Instant's own theme. A built app
 * without a theme gets the native theme alone, and the one its build hints
 * name: codenameone_settings.properties here asks for the modern iOS theme,
 * generation 26, which is neither Instant's mode nor the default generation.
 */
public class ThemelessProbe extends Lifecycle {
    @Override
    public void runApp() {
        UIManager m = UIManager.getInstance();
        // Constants only Instant's theme defines; no native theme has them.
        String accent = m.getThemeConstant("accent-container-color", null);
        check("noInstantConstant", accent == null, String.valueOf(accent));
        String uiid = m.getThemeConstant("checkBoxUncheckedColorUIID", null);
        check("noInstantConstant2", uiid == null, String.valueOf(uiid));
        Resources g = Resources.getGlobalResources();
        int themes = g == null ? 0 : g.getThemeResourceNames().length;
        check("noInstantResources", themes == 0, "themes=" + themes);
        String mode = Display.getInstance().getProperty("ios.themeMode", "?");
        String gen = Display.getInstance().getProperty("ios.themeGeneration", "?");
        check("hintsArrived", "modern".equals(mode) && "26".equals(gen), mode + "/" + gen);
        // Set only by iOSModernTheme.res ("pill"); iOSModern27Theme has
        // "pill27" and iOS 7 none.
        String recipe = m.getThemeConstant("TabsContainerGlassRecipe", null);
        check("modern26Installed", "pill".equals(recipe), String.valueOf(recipe));

        Form f = new Form("Themeless");
        f.add(new Label("native theme only"));
        f.show();
    }

    private static void check(String name, boolean ok, String detail) {
        System.out.println("CN1SS:PROBE Themeless " + name + "=" + (ok ? "PASS" : "FAIL") + " (" + detail + ")");
    }
}
