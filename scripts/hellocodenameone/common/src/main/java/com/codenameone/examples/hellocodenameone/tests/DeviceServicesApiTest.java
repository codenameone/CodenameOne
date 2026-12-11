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
package com.codenameone.examples.hellocodenameone.tests;

import com.codename1.desktop.DesktopNotifications;
import com.codename1.desktop.GlobalHotkeys;
import com.codename1.desktop.SystemTray;
import com.codename1.io.BackgroundTransfer;
import com.codename1.io.webauthn.WebAuthnClient;
import com.codename1.media.Cast;
import com.codename1.media.MediaLibrary;
import com.codename1.media.PictureInPicture;
import com.codename1.payment.PlatformPay;
import com.codename1.security.DeviceIntegrity;
import com.codename1.system.AppUpdates;
import com.codename1.system.Battery;
import com.codename1.system.Permissions;
import com.codename1.system.ScreenBrightness;
import com.codename1.ui.Haptics;
import com.codename1.ui.SystemBars;
import com.codename1.ui.plaf.DynamicColors;

/// The device service APIs on every port: each `isSupported()` answers without
/// throwing, and every read answers its documented default range whether or
/// not the platform supports the feature. Nothing here needs the capability
/// itself, and nothing changes visible device state (status bar, brightness),
/// so the screenshot tests that follow are unaffected.
public class DeviceServicesApiTest extends BaseTest {

    @Override
    public boolean runTest() {
        try {
            feedbackAndBars();
            powerAndDisplay();
            permissionsAndMedia();
            desktop();
            updates();
        } catch (Throwable t) {
            fail("device services API failed: " + t);
            return false;
        }
        done();
        return true;
    }

    private void feedbackAndBars() {
        boolean haptics = Haptics.isSupported();
        // A no-op where unsupported; a short tick where supported.
        Haptics.selection();
        assertBool(Haptics.fallbackDuration(Haptics.SUCCESS) >= 0, "fallback duration");
        log("haptics=" + haptics + " systemBars=" + SystemBars.isSupported());
    }

    private void powerAndDisplay() {
        int level = Battery.getLevel();
        assertBool(level >= -1 && level <= 100, "battery level in range: " + level);
        if (!Battery.isSupported()) {
            assertEqual(-1, level, "unsupported battery level");
            assertEqual(Battery.STATE_UNKNOWN, Battery.getState(), "unsupported battery state");
            assertBool(!Battery.isLowPowerMode(), "unsupported low power mode");
        } else {
            // A supported battery reports a real charge and a known state.
            assertBool(level >= 0, "supported battery level is real: " + level);
            int state = Battery.getState();
            assertBool(state >= Battery.STATE_UNKNOWN && state <= Battery.STATE_FULL,
                    "battery state constant: " + state);
            log("battery level=" + level + " state=" + state);
        }
        float brightness = ScreenBrightness.get();
        assertBool(brightness <= 1f, "brightness at most 1: " + brightness);
        // A negative value is a valid answer even where brightness is supported: the contract
        // (ScreenBrightness.get) returns one while the window follows the system brightness, which
        // is the Android window's default (BRIGHTNESS_OVERRIDE_NONE) until an app sets a level. Any
        // non-negative answer is held to the fraction range by the line above.
        log("brightness=" + brightness + " supported=" + ScreenBrightness.isSupported());
        int[] palette = DynamicColors.getPalette();
        if (DynamicColors.isSupported()) {
            assertNotNull(palette, "supported palette");
            assertEqual(DynamicColors.COUNT, palette.length, "palette size");
            boolean anyColor = false;
            for (int i = 0; i < palette.length; i++) {
                anyColor |= (palette[i] & 0xffffff) != 0;
            }
            assertBool(anyColor, "palette has real colors");
            assertEqual(palette[DynamicColors.ACCENT],
                    DynamicColors.getColor(DynamicColors.ACCENT, 0x123456), "getColor reads the palette");
        } else {
            assertBool(palette == null, "unsupported palette is null");
            assertEqual(0x123456, DynamicColors.getColor(0, 0x123456), "fallback color");
        }
    }

    private void permissionsAndMedia() {
        int camera = Permissions.check(Permissions.CAMERA);
        assertBool(camera >= 0 && camera <= Permissions.DENIED_PERMANENTLY, "camera status " + camera);
        assertEqual(Boolean.valueOf(camera == Permissions.GRANTED),
                Boolean.valueOf(Permissions.isGranted(Permissions.CAMERA)),
                "isGranted agrees with check");
        log("mediaLibrary=" + MediaLibrary.isSupported() + " pip=" + PictureInPicture.isSupported()
                + " pay=" + PlatformPay.isSupported() + " bgIndependent="
                + BackgroundTransfer.isProcessIndependent()
                // With android.playIntegrity on, the Android build keeps and compiles the
                // port's Play Integrity package, and referencing WebAuthnClient keeps its
                // androidx.credentials package: these references are how CI compiles them.
                + " attestation=" + DeviceIntegrity.isAttestationSupported()
                + " passkeys=" + WebAuthnClient.isSupported());
        if (!PictureInPicture.isSupported()) {
            assertBool(!PictureInPicture.isActive(), "unsupported PiP is inactive");
            assertBool(!PictureInPicture.enter(16, 9), "unsupported PiP enter answers false");
        }
        Cast cast = Cast.getPlatform();
        assertNotNull(cast, "platform cast route");
        log("cast=" + cast.isSupported() + " state=" + cast.getState());
    }

    private void desktop() {
        assertBool(!SystemTray.isShowing(), "tray icon not shown before show()");
        if (!GlobalHotkeys.isSupported()) {
            assertBool(!GlobalHotkeys.isGlobal(), "unsupported hotkeys are not global");
        }
        log("tray=" + SystemTray.isSupported() + " hotkeys=" + GlobalHotkeys.isSupported()
                + " desktopNotifications=" + DesktopNotifications.isSupported());
    }

    private void updates() {
        assertBool(AppUpdates.compareVersions("1.2.10", "1.2.9") > 0, "numeric version compare");
        assertEqual(0, AppUpdates.compareVersions("2.0", "2.0.0"), "trailing zero is equal");
        assertBool(AppUpdates.compareVersions("1.9", "1.10") < 0, "1.9 older than 1.10");
    }
}
