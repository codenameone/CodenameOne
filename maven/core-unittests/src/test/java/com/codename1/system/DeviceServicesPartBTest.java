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

import com.codename1.io.BackgroundTransfer;
import com.codename1.junit.FormTest;
import com.codename1.junit.UITestBase;
import com.codename1.media.MediaLibrary;
import com.codename1.media.PictureInPicture;
import com.codename1.util.SuccessCallback;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

/// Gallery saving, picture in picture, store updates and transfers on a port
/// that overrides none of the hooks.
class DeviceServicesPartBTest extends UITestBase {

    @FormTest
    void mediaLibraryAnswersFalseWhenUnsupported() {
        assertFalse(MediaLibrary.isSupported());
        final List<Boolean> got = new ArrayList<Boolean>();
        MediaLibrary.saveImage("/tmp/x.jpg", null, new SuccessCallback<Boolean>() {
            public void onSucess(Boolean v) {
                got.add(v);
            }
        });
        MediaLibrary.saveVideo("/tmp/x.mp4", "Album", null);
        flushSerialCalls();
        assertEquals(1, got.size());
        assertFalse(got.get(0).booleanValue());
        assertThrows(IllegalArgumentException.class, () -> MediaLibrary.saveImage(null, null, null));
    }

    @FormTest
    void pictureInPictureUnsupported() {
        assertFalse(PictureInPicture.isSupported());
        assertFalse(PictureInPicture.isActive());
        assertFalse(PictureInPicture.enter(16, 9));
        PictureInPicture.addListener(null);
        PictureInPicture.removeListener(null);
        assertThrows(IllegalArgumentException.class, () -> PictureInPicture.enter(0, 9));
    }

    @FormTest
    void versionComparison() {
        assertTrue(AppUpdates.compareVersions("1.10", "1.9") > 0);
        assertTrue(AppUpdates.compareVersions("1.2", "1.2.1") < 0);
        assertEquals(0, AppUpdates.compareVersions("2.0", "2"));
        assertEquals(0, AppUpdates.compareVersions("3.1b", "3.1"));
    }

    @FormTest
    void lookupParsing() {
        Map<String, Object> app = new HashMap<String, Object>();
        app.put("version", "2.1.0");
        app.put("trackViewUrl", "https://apps.apple.com/app/id1");
        List<Object> results = new ArrayList<Object>();
        results.add(app);
        Map<String, Object> json = new HashMap<String, Object>();
        json.put("results", results);
        AppUpdates.UpdateInfo info = AppUpdates.parseLookup(json, "2.0");
        assertTrue(info.isUpdateAvailable());
        assertEquals("2.1.0", info.getStoreVersion());
        assertEquals("https://apps.apple.com/app/id1", info.getStoreUrl());
        assertFalse(AppUpdates.parseLookup(json, "2.1.0").isUpdateAvailable());
        assertFalse(AppUpdates.parseLookup(new HashMap<String, Object>(), "1").isUpdateAvailable());
    }

    @FormTest
    void updateLevels() {
        // Date-style components saturate instead of overflowing, as on the server.
        assertTrue(AppUpdates.compareVersions("1.20241219123", "1.2") > 0);
        assertEquals(0, AppUpdates.compareVersions("1.20241219123", "1.30241219123"));
        assertTrue(AppUpdates.compareVersions("1.999999990", "1.999999991") < 0);

        assertEquals(AppUpdates.LEVEL_REQUIRED, AppUpdates.resolveLevel("1.0", "1.2", "1.5", "2.0", false));
        assertEquals(AppUpdates.LEVEL_RECOMMENDED, AppUpdates.resolveLevel("1.3", "1.2", "1.5", "2.0", false));
        assertEquals(AppUpdates.LEVEL_AVAILABLE, AppUpdates.resolveLevel("1.5", "1.2", "1.5", "2.0", false));
        assertEquals(AppUpdates.LEVEL_AVAILABLE, AppUpdates.resolveLevel("2.0", null, null, null, true));
        assertEquals(AppUpdates.LEVEL_NONE, AppUpdates.resolveLevel("2.0", "1.2", "1.5", "2.0", false));
        assertEquals(AppUpdates.LEVEL_NONE, AppUpdates.resolveLevel(null, "9.0", "9.0", "9.0", false));
        assertEquals(AppUpdates.LEVEL_NONE, AppUpdates.resolveLevel("1.10", "1.9", null, "", false));

        // The store still sells 1.9: a 2.0 minimum cannot be met yet, so it only prompts.
        assertEquals(AppUpdates.LEVEL_RECOMMENDED, AppUpdates.capToStore(AppUpdates.LEVEL_REQUIRED, "2.0", "1.9"));
        assertEquals(AppUpdates.LEVEL_REQUIRED, AppUpdates.capToStore(AppUpdates.LEVEL_REQUIRED, "2.0", "2.0"));
        assertEquals(AppUpdates.LEVEL_REQUIRED, AppUpdates.capToStore(AppUpdates.LEVEL_REQUIRED, "2.0", null));
        assertEquals("market://details?id=a.b", AppUpdates.androidStoreUrl(null, "a.b"));
        assertEquals("https://www.amazon.com/gp/mas/dl/android?p=a.b", AppUpdates.androidStoreUrl("amazon", "a.b"));
        assertEquals("https://www.rustore.ru/catalog/app/a.b", AppUpdates.androidStoreUrl("rustore", "a.b"));
        assertNull(AppUpdates.androidStoreUrl("huawei", "a.b"));
        AppUpdates.UpdateInfo playNone = new AppUpdates.UpdateInfo(false, "0", null);
        AppUpdates.UpdateInfo playHas = new AppUpdates.UpdateInfo(true, "42", null);
        AppUpdates.UpdateInfo playFailed = new AppUpdates.UpdateInfo(false, null, null);
        assertEquals(AppUpdates.LEVEL_RECOMMENDED, AppUpdates.capToPlay(AppUpdates.LEVEL_REQUIRED, playNone));
        assertEquals(AppUpdates.LEVEL_NONE, AppUpdates.capToPlay(AppUpdates.LEVEL_AVAILABLE, playNone));
        assertEquals(AppUpdates.LEVEL_REQUIRED, AppUpdates.capToPlay(AppUpdates.LEVEL_REQUIRED, playHas));
        assertEquals(AppUpdates.LEVEL_REQUIRED, AppUpdates.capToPlay(AppUpdates.LEVEL_REQUIRED, playFailed));
    }

    @FormTest
    void policyParsingAndMerge() {
        Map<String, Object> json = new HashMap<String, Object>();
        json.put("minimumVersion", "1.2");
        json.put("recommendedVersion", "1.5");
        json.put("latestVersion", "2.0");
        json.put("storeUrl", "https://apps.apple.com/app/id9");
        json.put("message", "");
        json.put("recommendIntervalHours", Double.valueOf(48));
        AppUpdates.Policy p = AppUpdates.parsePolicy(json);
        assertNull(p.message);
        assertEquals(48, p.recommendIntervalHours);
        final List<AppUpdates.UpdateInfo> got = new ArrayList<AppUpdates.UpdateInfo>();
        new AppUpdates.Merge(p, "1.3", new SuccessCallback<AppUpdates.UpdateInfo>() {
            public void onSucess(AppUpdates.UpdateInfo v) {
                got.add(v);
            }
        }).onSucess(new AppUpdates.UpdateInfo(true, "1.9", "https://store/other"));
        AppUpdates.UpdateInfo info = got.get(0);
        assertEquals(AppUpdates.LEVEL_RECOMMENDED, info.getLevel());
        assertTrue(info.isUpdateAvailable());
        assertFalse(info.isUpdateRequired());
        assertEquals("2.0", info.getStoreVersion());
        assertEquals("https://apps.apple.com/app/id9", info.getStoreUrl());
        assertEquals("1.2", info.getMinimumVersion());
        assertEquals(48, info.getRecommendIntervalHours());
        assertNull(AppUpdates.parsePolicy(new HashMap<String, Object>()).minimumVersion);
        AppUpdates.forgetStoreUrl();
    }

    @FormTest
    void cachedPolicyRoundTrips() {
        AppUpdates.savePolicy(new AppUpdates.Policy("3.0", null, "3.1", "https://x", "Please; update: 2\n-now", 6));
        try {
            AppUpdates.Policy p = AppUpdates.loadCachedPolicy();
            assertEquals("3.0", p.minimumVersion);
            assertNull(p.recommendedVersion);
            assertEquals("3.1", p.latestVersion);
            assertEquals("Please; update: 2\n-now", p.message);
            assertEquals(6, p.recommendIntervalHours);
            assertEquals("https://x", AppUpdates.getStoreUrl());

            // The cloud answers an empty policy once the plan no longer serves one; saving it must
            // drop the cached minimum, or a downgraded app would stay locked behind it forever.
            Map<String, Object> empty = new HashMap<String, Object>();
            empty.put("v", 1.0);
            assertTrue(AppUpdates.isPolicyAnswer(empty));
            // A page that is not the service's answer (captive portal, proxy) is never saved.
            assertFalse(AppUpdates.isPolicyAnswer(new HashMap<String, Object>()));
            assertFalse(AppUpdates.isPolicyAnswer(null));
            AppUpdates.savePolicy(AppUpdates.parsePolicy(empty));
            p = AppUpdates.loadCachedPolicy();
            assertNull(p.minimumVersion);
            assertNull(p.latestVersion);
            assertNull(p.message);
        } finally {
            AppUpdates.savePolicy(new AppUpdates.Policy(null, null, null, null, null, 24));
        }
    }

    @FormTest
    void localPolicyDrivesLevel() {
        AppUpdates.forgetStoreUrl();
        AppUpdates.setPolicy("99.0", null);
        AppUpdates.setProvider(new AppUpdates.Provider() {
            public void check(SuccessCallback<AppUpdates.UpdateInfo> cb) {
                cb.onSucess(new AppUpdates.UpdateInfo(false, null, null));
            }

            public boolean startUpdate(boolean immediate) {
                return false;
            }
        });
        try {
            final List<AppUpdates.UpdateInfo> got = new ArrayList<AppUpdates.UpdateInfo>();
            AppUpdates.check(new SuccessCallback<AppUpdates.UpdateInfo>() {
                public void onSucess(AppUpdates.UpdateInfo v) {
                    got.add(v);
                }
            });
            flushSerialCalls();
            assertEquals(1, got.size());
            String current = com.codename1.ui.Display.getInstance().getProperty("AppVersion", null);
            // No page anywhere (no policy page, no lookup page, not Android): a required gate with
            // nothing to open would lock the app, so it only prompts.
            assertEquals(current == null ? AppUpdates.LEVEL_NONE : AppUpdates.LEVEL_RECOMMENDED, got.get(0).getLevel());

            // A page a lookup found earlier (kept across launches) gives the gate its destination.
            com.codename1.io.Preferences.set("cn1AppUpdates.storeUrl", "https://apps.apple.com/app/id9");
            got.clear();
            AppUpdates.check(new SuccessCallback<AppUpdates.UpdateInfo>() {
                public void onSucess(AppUpdates.UpdateInfo v) {
                    got.add(v);
                }
            });
            flushSerialCalls();
            assertEquals(current == null ? AppUpdates.LEVEL_NONE : AppUpdates.LEVEL_REQUIRED, got.get(0).getLevel());
            assertEquals("https://apps.apple.com/app/id9", AppUpdates.getStoreUrl());
        } finally {
            AppUpdates.forgetStoreUrl();
            AppUpdates.setPolicy(null, null);
            AppUpdates.setProvider(null);
        }
    }

    @FormTest
    void providerIsUsed() {
        final boolean[] started = new boolean[1];
        AppUpdates.setProvider(new AppUpdates.Provider() {
            public void check(SuccessCallback<AppUpdates.UpdateInfo> cb) {
                cb.onSucess(new AppUpdates.UpdateInfo(true, null, null));
            }

            public boolean startUpdate(boolean immediate) {
                started[0] = immediate;
                return true;
            }
        });
        try {
            final List<AppUpdates.UpdateInfo> got = new ArrayList<AppUpdates.UpdateInfo>();
            AppUpdates.check(new SuccessCallback<AppUpdates.UpdateInfo>() {
                public void onSucess(AppUpdates.UpdateInfo v) {
                    got.add(v);
                }
            });
            flushSerialCalls();
            assertEquals(1, got.size());
            assertTrue(got.get(0).isUpdateAvailable());
            assertTrue(AppUpdates.startUpdate(true));
            assertTrue(started[0]);
        } finally {
            AppUpdates.setProvider(null);
        }
    }

    @FormTest
    void transferArguments() {
        assertFalse(BackgroundTransfer.isProcessIndependent());
        assertEquals(0, BackgroundTransfer.getActiveTransfers().length);
        assertThrows(IllegalArgumentException.class, () -> BackgroundTransfer.download(null, "/x", null));
        assertThrows(IllegalArgumentException.class, () -> BackgroundTransfer.upload("http://x", null, "f", null, null));
    }
}
