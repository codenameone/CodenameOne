/*
 * Copyright (c) 2012, Codename One and/or its affiliates. All rights reserved.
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

package com.codenameone.developerguide.snippets.generated;

import com.codename1.gpu.*;
import com.codename1.ui.*;
import com.codename1.ui.animations.*;
import com.codename1.ui.events.*;
import com.codename1.ui.geom.*;
import com.codename1.ui.layouts.*;
import com.codename1.ui.list.*;
import com.codename1.ui.plaf.*;
import com.codename1.ui.util.*;
import com.codename1.components.*;
import com.codename1.charts.models.*;
import com.codename1.charts.renderers.*;
import com.codename1.charts.views.*;
import com.codename1.capture.*;
import com.codename1.io.*;
import com.codename1.l10n.*;
import com.codename1.location.*;
import com.codename1.maps.*;
import com.codename1.media.*;
import com.codename1.messaging.*;
import com.codename1.payment.*;
import com.codename1.processing.*;
import com.codename1.properties.*;
import com.codename1.push.*;
import com.codename1.security.*;
import com.codename1.social.*;
import com.codename1.ui.spinner.*;
import java.io.*;
import java.util.*;


class NativeThemesJava001Snippet {


    Object context;
    Object url;
    Object value;
    Object body;
    Object event;
    String apiKey = "test-key";
    String myHttpsURL = "https://example.com";
    java.util.List<String> validKeysList = new java.util.ArrayList<>();
    Image myImage;
    Graphics graphics;
    Graphics g;
    GraphicsDevice device;
    Form form;
    Form hi;
    Container cnt;
    Container myForm;
    Component component;
    Button button;
    MultiButton myMultiButton;
    Label label;
    BrowserComponent browserComponent;
    Resources theme;
    
    void tabBarAccent() {
        // tag::native-themes-tab-bar-accent[]
        Hashtable<String, Object> accent = new Hashtable<>();
        accent.put("@accent-color", "ff2d95");
        accent.put("@accent-color-dark", "ff5fb0");
        // The iOS light mode drop over the selected tab: decimal 0xff2d95
        accent.put("@tabSelLensTintColorInt", "16723349");
        UIManager.getInstance().addThemeProps(accent);
        // Components already on screen keep the styles they resolved, so refresh them
        Form current = Display.getInstance().getCurrent();
        if (current != null) {
            current.refreshTheme();
            current.revalidate();
        }
        // end::native-themes-tab-bar-accent[]
    }

    void snippet() throws Exception {
        // tag::native-themes-java-001[]
        Hashtable override = new Hashtable();
        override.put("@accent-color", "ff2d95");
        override.put("@accent-color-dark", "ff2d95");
        override.put("@accent-pressed-color", "c71a75");
        override.put("@accent-pressed-color-dark", "c71a75");
        override.put("@accent-on-color", "ffffff");
        // every colour that has a -dark twin needs both, or dark mode keeps the
        // theme's original value for the half you left out
        override.put("@accent-on-color-dark", "ffffff");
        override.put("@accent-disabled-color", "f9a8d0");
        override.put("@accent-disabled-color-dark", "7a1547");
        override.put("@accent-container-color", "ff2d95");
        override.put("@accent-container-color-dark", "ff2d95");
        override.put("@accent-on-container-color", "ffffff");
        override.put("@accent-on-container-color-dark", "ffffff");
        UIManager.getInstance().addThemeProps(override);
        // null before the first form is shown, which is exactly when a branded
        // flavour applies its overrides; forms built afterwards pick the new
        // props up on their own
        Form current = CN.getCurrentForm();
        if (current != null) {
            current.refreshTheme();
        }
        // end::native-themes-java-001[]
    }
    void inheritNativeThemeSettings() {
        // tag::native-theme-os-settings[]
        UIManager ui = UIManager.getInstance();
        ui.setUseNativeColors(true);
        ui.setUseNativeFonts(true);
        ui.setUseLargerTextScale(true);
        // end::native-theme-os-settings[]
    }
}
