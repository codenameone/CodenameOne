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

import com.codename1.crash.CrashProtection;
import com.codename1.crash.CrashTestHook;
import com.codename1.settings.SettingsPanel;
import com.codename1.testing.junit.CodenameOneTest;
import com.codename1.ui.CN;
import com.codename1.ui.Container;
import com.codename1.ui.Dialog;
import com.codename1.ui.Image;
import com.codename1.ui.layouts.BorderLayout;
import com.codenameone.office.crash.CrashReports;
import com.codenameone.office.crash.CrashReportsSetting;
import java.awt.image.BufferedImage;
import java.io.File;
import javax.imageio.ImageIO;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/// Settings, Privacy holds "Send crash reports", off by default, and
/// "Restore default settings" turns it off again.
@CodenameOneTest
public class CrashReportsSettingTest {
    @BeforeAll
    public static void theme() throws Exception {
        // switching uploads on drains what is stored: never toward the real service
        CrashTestHook.endpoint("http://127.0.0.1:9/no-crash-service");
        OfficeScreensTest.installTheme();
    }

    @AfterAll
    public static void restore() throws Exception {
        CrashProtection.setEnabled(false);
        OfficeScreensTest.restoreMode();
    }

    @Test
    public void resetTurnsUploadsOff() throws Exception {
        com.codenameone.office.UserInput.onEdt(() -> {
            OfficePreferences.install();
            CrashProtection.setEnabled(true);
            assertTrue(new CrashReportsSetting().get());
            com.codename1.settings.Settings.resetAll();
            assertFalse(CrashProtection.isEnabled(), "Restore default settings turns uploads off");
            CrashReports.resetForTesting();
        });
    }

    @Test
    public void theSettingIsInPrivacyAndOffByDefault() throws Exception {
        assertFalse(new CrashReportsSetting().get());
        CN.callSeriallyAndWait(OfficePreferences::install);
        com.codename1.settings.Setting row = com.codename1.settings.Settings.get(CrashReports.ENABLED_KEY);
        assertTrue(row instanceof CrashReportsSetting, "the row is registered");
        assertTrue(OfficePreferences.PRIVACY.equals(row.getGroup()), row.getGroup());
        for (boolean dark : new boolean[] {false, true}) {
            CN.callSeriallyAndWait(() -> {
                Appearance.setMode(dark ? Appearance.DARK : Appearance.LIGHT);
                Dialog d = OfficePreferences.buildWindow();
                SettingsPanel p = (SettingsPanel) ((BorderLayout) d.getContentPane().getLayout()).getCenter();
                p.setSection(OfficePreferences.PRIVACY);
                Container win = d.getDialogComponent();
                int w = Math.max(win.getPreferredW(), CN.convertToPixels(120));
                int h = win.getPreferredH();
                d.getContentPane().setShouldCalcPreferredSize(true);
                win.setX(0);
                win.setY(0);
                win.setWidth(w);
                win.setHeight(h);
                win.layoutContainer();
                Image img = Image.createImage(w, h, dark ? 0xff0e1014 : 0xffd8dbe0);
                win.paintComponent(img.getGraphics(), true);
                save("settings-privacy-" + (dark ? "dark" : "light"), img);
            });
        }
        CN.callSeriallyAndWait(() -> Appearance.setMode(Appearance.LIGHT));
    }

    /// The banner's bug icon sits on the status bar in dark mode, not on a light square:
    /// no pixel in the icon's bounds is near white.
    @Test
    public void theBannerIconHasNoLightBackgroundInDarkMode() throws Exception {
        // measured on the EDT, asserted here: a failed assertion on the EDT opens the
        // app's error dialog and blocks the test instead of failing it
        final int[] found = {-1, -1};
        CN.callSeriallyAndWait(() -> {
            Appearance.setMode(Appearance.DARK);
            try {
                Container banner = CrashReports.buildBanner();
                int w = CN.convertToPixels(150);
                int h = banner.getPreferredH();
                banner.setX(0);
                banner.setY(0);
                banner.setWidth(w);
                banner.setHeight(h);
                banner.layoutContainer();
                Image img = Image.createImage(w, h, 0xff0e1014);
                banner.paintComponent(img.getGraphics(), true);
                save("crash-banner-icon-dark", img);
                com.codename1.components.SpanLabel text =
                        (com.codename1.components.SpanLabel) ((BorderLayout) banner.getLayout()).getCenter();
                com.codename1.ui.Component icon = text.getIconStyleComponent();
                int x0 = icon.getAbsoluteX();
                int y0 = icon.getAbsoluteY();
                found[0] = icon.getWidth() * icon.getHeight();
                int[] rgb = img.getRGB();
                int light = 0;
                for (int y = Math.max(0, y0); y < Math.min(h, y0 + icon.getHeight()); y++) {
                    for (int x = Math.max(0, x0); x < Math.min(w, x0 + icon.getWidth()); x++) {
                        int p = rgb[y * w + x];
                        if ((p >> 16 & 0xff) > 0xe0 && (p >> 8 & 0xff) > 0xe0 && (p & 0xff) > 0xe0) {
                            light++;
                        }
                    }
                }
                found[1] = light;
            } finally {
                Appearance.setMode(Appearance.LIGHT);
            }
        });
        assertTrue(found[0] > 0, "the icon is laid out");
        assertTrue(found[1] == 0, found[1] + " near-white pixels behind the banner's icon in dark mode");
    }

    private static void save(String name, Image img) {
        try {
            File out = new File(System.getProperty("journey.out", "target/screens"), "crash-reports");
            out.mkdirs();
            int w = img.getWidth();
            int h = img.getHeight();
            BufferedImage bi = new BufferedImage(w, h, BufferedImage.TYPE_INT_ARGB);
            bi.setRGB(0, 0, w, h, img.getRGB(), 0, w);
            ImageIO.write(bi, "png", new File(out, name + ".png"));
        } catch (java.io.IOException e) {
            throw new IllegalStateException(e);
        }
    }
}
