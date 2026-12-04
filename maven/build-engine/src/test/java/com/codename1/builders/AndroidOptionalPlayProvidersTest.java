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
package com.codename1.builders;

import com.codename1.build.shared.PlatformFeatureCatalog;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/// The three optional Google Play providers (Google Pay, in-app updates,
/// Google Cast): a provider package survives exactly when its API class is
/// used, is registered in the stub, and the catalog supplies the dependency,
/// floor and manifest meta-data it compiles and runs against.
class AndroidOptionalPlayProvidersTest {

    private static final String[] PACKAGES = {"wallet", "appupdate", "cast"};

    @TempDir
    File src;

    private void seed() throws IOException {
        for (String p : PACKAGES) {
            File dir = new File(src, "com/codename1/impl/android/" + p);
            assertTrue(dir.mkdirs());
            Files.write(new File(dir, "X.java").toPath(), "class X {}".getBytes(StandardCharsets.UTF_8));
        }
    }

    private boolean kept(String p) {
        return new File(src, "com/codename1/impl/android/" + p).exists();
    }

    @Test
    void eachPackageIsKeptOnlyForItsFlag() throws IOException {
        for (int mask = 0; mask < 8; mask++) {
            for (String p : PACKAGES) {
                File dir = new File(src, "com/codename1/impl/android/" + p);
                File[] files = dir.listFiles();
                if (files != null) {
                    for (File f : files) {
                        assertTrue(f.delete());
                    }
                }
                dir.delete();
            }
            seed();
            boolean pay = (mask & 1) != 0;
            boolean upd = (mask & 2) != 0;
            boolean cast = (mask & 4) != 0;
            AndroidGradleBuilder.pruneOptionalPlayProviders(src, pay, upd, cast);
            assertEquals(pay, kept("wallet"), "wallet, mask " + mask);
            assertEquals(upd, kept("appupdate"), "appupdate, mask " + mask);
            assertEquals(cast, kept("cast"), "cast, mask " + mask);

            String reg = AndroidGradleBuilder.optionalPlayProviderRegistrations(pay, upd, cast);
            assertEquals(pay, reg.contains("PlatformPay.setProvider(new "
                    + "com.codename1.impl.android.wallet.GooglePayProvider())"));
            assertEquals(upd, reg.contains("AppUpdates.setProvider(new "
                    + "com.codename1.impl.android.appupdate.PlayAppUpdateProvider())"));
            assertEquals(cast, reg.contains("GoogleCast.setProvider(new "
                    + "com.codename1.impl.android.cast.GoogleCastProvider())"));
        }
    }

    @Test
    void registeredProviderClassesExistInThePort() {
        String root = "../../Ports/Android/src/com/codename1/impl/android/";
        assertTrue(new File(root + "wallet/GooglePayProvider.java").isFile());
        assertTrue(new File(root + "appupdate/PlayAppUpdateProvider.java").isFile());
        assertTrue(new File(root + "cast/GoogleCastProvider.java").isFile());
        assertTrue(new File(root + "cast/CastOptionsProvider.java").isFile());
    }

    @Test
    void theClassScanSetsEachFlagForItsExactClass() throws IOException {
        String source = new String(Files.readAllBytes(
                new File("src/main/java/com/codename1/builders/AndroidGradleBuilder.java").toPath()),
                StandardCharsets.UTF_8);
        assertTrue(source.contains("if (\"com/codename1/system/AppUpdates\".equals(cls)) {\n"
                + "                        usesAppUpdates = true;"));
        assertTrue(source.contains("if (\"com/codename1/media/GoogleCast\".equals(cls)) {\n"
                + "                        usesGoogleCast = true;"));
        assertTrue(source.contains("if (\"com/codename1/payment/PlatformPay\".equals(cls)) {\n"
                + "                        usesPlatformPay = true;"));
    }

    private static PlatformFeatureCatalog.Entry entry(String cls) {
        List<PlatformFeatureCatalog.Entry> hits = PlatformFeatureCatalog.matchesFor(cls);
        for (PlatformFeatureCatalog.Entry e : hits) {
            if (!e.androidGradleDeps().isEmpty()) {
                return e;
            }
        }
        throw new AssertionError("no Android catalog entry for " + cls);
    }

    private static boolean hasMeta(PlatformFeatureCatalog.Entry e, String name, String value) {
        for (String[] m : e.androidMetaDataEntries()) {
            if (name.equals(m[0]) && value.equals(m[1])) {
                return true;
            }
        }
        return false;
    }

    @Test
    void catalogSuppliesDependencyFloorAndMetaData() {
        PlatformFeatureCatalog.Entry pay = entry("com/codename1/payment/PlatformPay");
        assertTrue(pay.androidGradleDeps().contains("com.google.android.gms:play-services-wallet:20.0.0"));
        assertEquals(23, pay.androidMinimumSdk());
        assertTrue(pay.androidMetaDataEntries().isEmpty(), "no wallet.api.enabled meta-data");

        PlatformFeatureCatalog.Entry upd = entry("com/codename1/system/AppUpdates");
        assertTrue(upd.androidGradleDeps().contains("com.google.android.play:app-update:2.1.0"));
        assertEquals(14, upd.androidMinimumSdk());

        PlatformFeatureCatalog.Entry cast = entry("com/codename1/media/GoogleCast");
        assertTrue(cast.androidGradleDeps().contains(
                "com.google.android.gms:play-services-cast-framework:22.3.1"));
        assertEquals(23, cast.androidMinimumSdk());
        assertTrue(hasMeta(cast, "com.google.android.gms.cast.framework.OPTIONS_PROVIDER_CLASS_NAME",
                "com.codename1.impl.android.cast.CastOptionsProvider"));
        assertFalse(PlatformFeatureCatalog.matchesFor("com/codename1/media/Cast").contains(cast));
    }

    @Test
    void pictureInPictureNeverDuplicatesAnActivityAttribute() {
        String added = AndroidGradleBuilder.addPictureInPictureAttributes("");
        assertTrue(added.contains("android:supportsPictureInPicture=\"true\""));
        assertTrue(added.contains("android:resizeableActivity=\"true\""));
        String user = " android:resizeableActivity=\"false\"";
        String merged = AndroidGradleBuilder.addPictureInPictureAttributes(user);
        assertEquals(merged.indexOf("android:resizeableActivity"), merged.lastIndexOf("android:resizeableActivity"));
        assertTrue(merged.contains("android:supportsPictureInPicture=\"true\""));
        String both = " android:supportsPictureInPicture=\"true\" android:resizeableActivity=\"true\"";
        assertEquals(both, AndroidGradleBuilder.addPictureInPictureAttributes(both));
    }
}
