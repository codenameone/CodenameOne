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
package com.codename1.ui.plaf;

import com.codename1.components.CircularProgress;
import com.codename1.components.MultiButton;
import com.codename1.components.RangeSlider;
import com.codename1.junit.UITestBase;
import com.codename1.ui.Component;
import com.codename1.ui.Display;
import com.codename1.ui.list.GenericListCellRenderer;
import com.codename1.ui.list.MultiList;
import com.codename1.ui.util.Resources;
import org.junit.jupiter.api.Test;

import java.io.File;
import java.io.FileInputStream;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.Hashtable;
import java.util.List;
import java.util.TreeSet;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Guards the light and dark appearances of the shipped native themes against
 * drifting apart structurally. The recurring bug this pins down: a dark-mode
 * CSS override redeclares {@code border:} (usually just to recolor the
 * hairline) without repeating {@code border-radius} or the
 * {@code cn1-background-type}, so the compiler emits a plain rectangular
 * border for dark while light keeps its rounded/pill shape. That shipped
 * twice already - the dark ChatInput attach/voice buttons rendered as squares
 * instead of circles, and the dark MultiButton cell rendered as a square
 * instead of a rounded rect - and pixel gates only catch it when the golden
 * happens to be current.
 *
 * The theme hashtable stores dark styles under {@code $Dark<UIID>} keys
 * (see UIManager's dark-mode resolution), with the same {@code .border} /
 * {@code sel#border} / {@code press#border} / {@code dis#border} suffixes as
 * the light styles. Whenever BOTH appearances declare a border for the same
 * UIID+state, the two border objects must be the same shape class
 * (Border vs RoundBorder vs RoundRectBorder vs CSSBorder): recoloring is
 * appearance-specific, geometry is not. A dark key with no light counterpart
 * (or vice versa) is fine - the missing side inherits.
 *
 * Loads the `.res` straight from the repo's `Themes/` build output and
 * silently skips when absent (same convention as NativeThemeBindingsTest),
 * so the test only fires when a freshly-built native theme is on disk.
 */
public class NativeThemeLightDarkConsistencyTest extends UITestBase {

    @Test
    public void iosModernLightAndDarkBorderShapesMatch() throws Exception {
        assertLightDarkBorderShapeParity("iOSModernTheme.res");
    }

    /// The iOS 27 generation is a separate .res built from the same common.css,
    /// so it can diverge only where gen27.css says so -- and a dark-mode gap
    /// introduced there would be invisible in the 26 theme this suite already
    /// covers.
    @Test
    public void iosModern27LightAndDarkBorderShapesMatch() throws Exception {
        assertLightDarkBorderShapeParity("iOSModern27Theme.res");
    }

    @Test
    public void androidMaterialLightAndDarkBorderShapesMatch() throws Exception {
        assertLightDarkBorderShapeParity("AndroidMaterialTheme.res");
    }

    @Test
    public void windowsFluentLightAndDarkBorderShapesMatch() throws Exception {
        assertLightDarkBorderShapeParity("WindowsFluentTheme.res");
    }

    @Test
    public void macosAquaLightAndDarkBorderShapesMatch() throws Exception {
        assertLightDarkBorderShapeParity("MacOSAquaTheme.res");
    }

    @Test
    public void gnomeAdwaitaLightAndDarkBorderShapesMatch() throws Exception {
        assertLightDarkBorderShapeParity("GnomeAdwaitaTheme.res");
    }

    /// These paint themselves while a theme says nothing of them. A theme that styles only their
    /// focus takes that away, and leaves an idle one on the opaque white of a blank style.
    @Test
    public void iosComponentsWithAStyledFocusStayTransparentWithoutIt() throws Exception {
        Boolean dark = Display.getInstance().isDarkMode();
        try {
            for (String name : new String[] {"iOSModernTheme.res", "iOSModern27Theme.res"}) {
                InputStream stream = new FileInputStream(locateNativeTheme(name));
                try {
                    Resources res = Resources.open(stream);
                    UIManager.getInstance().setThemeProps(res.getTheme(res.getThemeResourceNames()[0]));
                } finally {
                    stream.close();
                }
                for (boolean mode : new boolean[] {false, true}) {
                    Display.getInstance().setDarkMode(mode);
                    UIManager.getInstance().refreshTheme();
                    for (Component c : new Component[] {new RangeSlider(), new CircularProgress(50)}) {
                        String what = name + " " + c.getUIID() + " dark " + mode;
                        assertEquals(0, c.getUnselectedStyle().getBgTransparency(), what);
                        assertEquals(mode ? 0xffffff : 0, c.getUnselectedStyle().getFgColor(), what);
                        assertNotEquals(0, c.getSelectedStyle().getBgTransparency(), what + " focused");
                        assertEquals(c.getUnselectedStyle().getPadding(Component.LEFT),
                                c.getSelectedStyle().getPadding(Component.LEFT), what + " moves with the focus");
                    }
                }
            }
        } finally {
            Display.getInstance().setDarkMode(dark);
        }
    }

    /// A list paints a focus component over the row that has the focus. It has to let the row show
    /// through, and the row's selected state, which is what shows a focus, has to look different
    /// from an idle row, in whatever way the theme chooses, and keep its text readable. On a TV,
    /// which always shows the focus, the row was white on white.
    @Test
    public void theFocusedRowOfAListCanBeRead() throws Exception {
        Boolean dark = Display.getInstance().isDarkMode();
        try {
            for (String name : new String[] {"iOSModernTheme.res", "iOSModern27Theme.res", "AndroidMaterialTheme.res"}) {
                InputStream stream = new FileInputStream(locateNativeTheme(name));
                try {
                    Resources res = Resources.open(stream);
                    UIManager.getInstance().setThemeProps(res.getTheme(res.getThemeResourceNames()[0]));
                } finally {
                    stream.close();
                }
                for (boolean mode : new boolean[] {false, true}) {
                    Display.getInstance().setDarkMode(mode);
                    UIManager.getInstance().refreshTheme();
                    String what = name + " dark " + mode;
                    com.codename1.ui.List list = new com.codename1.ui.List(new Object[] {"One", "Two"});
                    Component row = list.getRenderer().getListCellRendererComponent(list, "One", 0, true);
                    assertFocusShows(what, list.getRenderer().getListFocusComponent(list), row,
                            row.getSelectedStyle().getFgColor());
                    // the renderer a MultiList installs once it is on a form
                    MultiList multi = new MultiList();
                    MultiButton button = multi.getSelectedButton();
                    Component focus = new GenericListCellRenderer(button, multi.getUnselectedButton())
                            .getListFocusComponent(multi);
                    assertEquals("MultiButtonFocus", focus.getUIID(), what);
                    assertFocusShows(what, focus, button,
                            UIManager.getInstance().getComponentSelectedStyle("MultiLine1").getFgColor());
                }
            }
        } finally {
            Display.getInstance().setDarkMode(dark);
        }
    }

    private static void assertFocusShows(String what, Component focus, Component row, int text) {
        what += " " + row.getUIID();
        assertEquals(0, focus.getSelectedStyle().getBgTransparency(), what + " is covered");
        Style selected = row.getSelectedStyle();
        Style idle = row.getUnselectedStyle();
        boolean fill = selected.getBgTransparency() != 0
                && (idle.getBgTransparency() == 0 || idle.getBgColor() != selected.getBgColor());
        boolean border = selected.getBorder() == null ? idle.getBorder() != null
                : !selected.getBorder().equals(idle.getBorder());
        assertTrue(fill || border || idle.getFgColor() != selected.getFgColor(), what + " looks idle with the focus");
        if (selected.getBgTransparency() != 0) {
            assertNotEquals(text, selected.getBgColor(), what + " text on itself");
        }
    }

    private void assertLightDarkBorderShapeParity(String fileName) throws Exception {
        File themeFile = locateNativeTheme(fileName);
        if (themeFile == null) {
            return;
        }
        Resources res;
        InputStream stream = new FileInputStream(themeFile);
        try {
            res = Resources.open(stream);
        } finally {
            stream.close();
        }
        Hashtable theme = res.getTheme(res.getThemeResourceNames()[0]);

        List<String> mismatches = new ArrayList<String>();
        for (Object keyObj : new TreeSet<Object>(theme.keySet())) {
            String darkKey = keyObj.toString();
            if (!darkKey.startsWith("$Dark")) {
                continue;
            }
            if (!darkKey.endsWith(".border") && !darkKey.endsWith("#border")) {
                continue;
            }
            String lightKey = darkKey.substring("$Dark".length());
            Object dark = theme.get(darkKey);
            Object light = theme.get(lightKey);
            if (dark == null || light == null) {
                // Only one appearance declares a border for this state; the
                // other inherits it, so the shapes cannot diverge.
                continue;
            }
            if (!light.getClass().equals(dark.getClass())) {
                mismatches.add(lightKey + ": light=" + light.getClass().getSimpleName()
                        + " dark=" + dark.getClass().getSimpleName());
            }
        }
        assertTrue(mismatches.isEmpty(), fileName
                + " light/dark border shape mismatch (a dark override probably redeclared"
                + " 'border:' without repeating border-radius / cn1-background-type): "
                + mismatches);
    }

    /// Searches a few well-known relative locations for a freshly-built
    /// native theme `.res` (same lookup as NativeThemeBindingsTest): the
    /// surefire `user.dir` lands inside the unittests module while the
    /// build output lives at the repo root's `Themes/`.
    private static File locateNativeTheme(String fileName) {
        File cwd = new File(".").getAbsoluteFile();
        for (int i = 0; i < 6 && cwd != null; i++) {
            File candidate = new File(cwd, "Themes/" + fileName);
            if (candidate.isFile()) {
                return candidate;
            }
            cwd = cwd.getParentFile();
        }
        return null;
    }
}
