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
package com.codename1.system;

import com.codename1.junit.FormTest;
import com.codename1.junit.UITestBase;
import com.codename1.ui.Haptics;
import com.codename1.ui.SystemBars;
import com.codename1.ui.plaf.DynamicColors;

import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

/// The device service APIs on a port that overrides none of the hooks:
/// every call must answer "unsupported" and never throw.
class DeviceServicesTest extends UITestBase {

    @FormTest
    void hapticsFallBackWithoutTypedSupport() {
        assertFalse(Haptics.isSupported());
        Haptics.impact(Haptics.LIGHT);
        Haptics.impact(Haptics.RIGID);
        Haptics.selection();
        Haptics.notification(Haptics.ERROR);
        assertThrows(IllegalArgumentException.class, () -> Haptics.impact(Haptics.SUCCESS));
        assertThrows(IllegalArgumentException.class, () -> Haptics.notification(Haptics.HEAVY));
        assertTrue(Haptics.fallbackDuration(Haptics.HEAVY) > Haptics.fallbackDuration(Haptics.LIGHT));
        assertTrue(Haptics.fallbackDuration(Haptics.ERROR) > Haptics.fallbackDuration(Haptics.SUCCESS));
    }

    @FormTest
    void systemBarsAreIgnoredByDefault() {
        assertFalse(SystemBars.isSupported());
        SystemBars.setStatusBarStyle(SystemBars.STYLE_LIGHT_CONTENT);
        SystemBars.setStatusBarColor(0xff000000);
        SystemBars.setNavigationBarColor(0xff000000, true);
        SystemBars.setStatusBarHidden(false);
        SystemBars.setEdgeToEdge(true);
        assertThrows(IllegalArgumentException.class, () -> SystemBars.setStatusBarStyle(7));
    }

    @FormTest
    void brightnessDefaults() {
        assertFalse(ScreenBrightness.isSupported());
        assertTrue(ScreenBrightness.get() < 0f);
        assertFalse(ScreenBrightness.set(0.5f));
        ScreenBrightness.reset();
    }

    @FormTest
    void batteryDefaultsAndListener() {
        assertFalse(Battery.isSupported());
        assertEquals(-1, Battery.getLevel());
        assertEquals(Battery.STATE_UNKNOWN, Battery.getState());
        assertFalse(Battery.isLowPowerMode());
        final List<Integer> calls = new ArrayList<Integer>();
        Battery.Listener l = new Battery.Listener() {
            public void batteryChanged(int level, int state, boolean lowPower) {
                calls.add(level);
            }
        };
        Battery.addListener(l);
        Battery.checkForChanges();
        assertTrue(calls.isEmpty(), "nothing changed, nothing reported");
        Battery.removeListener(l);
    }

    @FormTest
    void dynamicColorsFallBack() {
        assertFalse(DynamicColors.isSupported());
        assertNull(DynamicColors.getPalette());
        assertEquals(0x123456, DynamicColors.getColor(DynamicColors.ACCENT, 0x123456));
        assertThrows(IllegalArgumentException.class, () -> DynamicColors.getColor(DynamicColors.COUNT, 0));
    }

    @FormTest
    void permissionsAreUnknownByDefault() {
        assertEquals(Permissions.UNKNOWN, Permissions.check(Permissions.CAMERA));
        assertEquals(Permissions.UNKNOWN, Permissions.request(Permissions.CAMERA, "test"));
        assertEquals(Permissions.UNKNOWN, Permissions.check(null));
        assertFalse(Permissions.isGranted(Permissions.LOCATION));
    }
}
