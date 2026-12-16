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

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.File;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.Collections;
import java.util.HashSet;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.*;

/// The optional port packages that call a library directly
/// (`AndroidGradleBuilder.LIBRARY_PROVIDERS`): each is installed exactly when the
/// build keeps it, is registered in the stub exactly then, and names a provider
/// class that lives in `Ports/Android/optional` -- never in the port's sources,
/// which every generated project compiles whatever builder unpacks them.
class AndroidLibraryProvidersTest {

    private static final String OPTIONAL = "../../Ports/Android/optional/";
    private static final String PORT_SRC = "../../Ports/Android/src/com/codename1/impl/android/";

    @TempDir
    File src;

    @Test
    void eachPackageIsInstalledAndRegisteredOnlyWhenKept() throws IOException {
        for (String[] row : AndroidGradleBuilder.LIBRARY_PROVIDERS) {
            String cls = AndroidGradleBuilder.libraryProviderClass(row);
            for (boolean keep : new boolean[] {false, true}) {
                File out = new File(src, (keep ? "kept/" : "dropped/")
                        + "com/codename1/impl/android/" + row[0] + "/" + cls + ".java");
                Set<String> kept = keep ? Collections.singleton(row[0]) : Collections.<String>emptySet();
                AndroidGradleBuilder.installLibraryProviders(new File(src, keep ? "kept" : "dropped"), kept,
                        path -> path.equals("/com/codename1/android/optional/" + row[0] + "/" + cls + ".java.txt")
                                ? new ByteArrayInputStream("class X {}".getBytes(StandardCharsets.UTF_8)) : null);
                assertEquals(keep, out.isFile(), row[0] + " kept=" + keep);
                assertEquals(keep, AndroidGradleBuilder.libraryProviderRegistrations(kept).contains(row[1]),
                        row[0] + " registration, kept=" + keep);
            }
        }
    }

    @Test
    void aKeptProviderMissingFromThePortJarFailsTheBuild() {
        assertThrows(IOException.class, () -> AndroidGradleBuilder.installLibraryProviders(src,
                Collections.singleton(AndroidGradleBuilder.LIBRARY_PROVIDERS[0][0]), path -> null));
    }

    @Test
    void providerClassesLiveOutsideThePortSourcesAndShipInThePortJar() throws IOException {
        Set<String> seen = new HashSet<String>();
        for (String[] row : AndroidGradleBuilder.LIBRARY_PROVIDERS) {
            assertTrue(seen.add(row[0]), "duplicate package " + row[0]);
            assertTrue(row[1].contains("new com.codename1.impl.android." + row[0] + "."),
                    row[0] + " registers a class outside its own package: " + row[1]);
            String cls = AndroidGradleBuilder.libraryProviderClass(row);
            assertTrue(new File(OPTIONAL + row[0] + "/" + cls + ".java").isFile(), "missing optional/" + row[0] + "/" + cls);
            assertFalse(new File(PORT_SRC + row[0]).exists(),
                    row[0] + " must not be in Ports/Android/src: every generated project compiles that tree");
            try (InputStream in = AndroidLibraryProvidersTest.class.getResourceAsStream(
                    "/com/codename1/android/optional/" + row[0] + "/" + cls + ".java.txt")) {
                assertNotNull(in, "the codenameone-android jar does not package " + row[0] + "/" + cls);
            }
        }
    }

    /// The condition that keeps each package must be the one that adds its
    /// dependency: kept without it the Gradle compile fails, deleted with it the
    /// feature is silently absent.
    @Test
    void eachPackageIsKeptByTheConditionThatAddsItsDependency() throws IOException {
        String source = new String(Files.readAllBytes(
                new File("src/main/java/com/codename1/builders/AndroidGradleBuilder.java").toPath()),
                StandardCharsets.UTF_8);
        assertTrue(source.contains("        if (playIntegrity || handDeps.contains(\"com.google.android.play:integrity\")) {\n"));
        assertTrue(source.contains("        if (playIntegrity) {\n"
                + "            if (!request.getArg(\"gradleDependencies\", \"\").contains(\"com.google.android.play:integrity\")) {"));
        assertTrue(source.contains("        if (usesAppReview || handDeps.contains(\"com.google.android.play:review\")) {\n"
                + "            libraryProviders.add(\"review\");"));
        assertTrue(source.contains("        if (usesAppReview) {\n"
                + "            String reviewVersion = request.getArg(\"android.appReview.version\", \"2.0.1\");"));
        assertTrue(source.contains("        if (handDeps.contains(\"androidx.window:window-java\")) {\n"
                + "            libraryProviders.add(\"window\");"));
        assertTrue(source.contains("        if (usesWebauthn && useAndroidX) {\n"),
                "androidx.credentials is added for usesWebauthn && useAndroidX");
        assertTrue(source.contains("        if (usesWebauthn && (useAndroidX\n"),
                "the credentials package is kept for the same condition");
        assertTrue(source.contains("\"\\n\"+compile+\" \\\"androidx.window:window-java:\" +"),
                "android.foldableSupport must add window-java, which carries the callback adapter");
    }

    @Test
    void cameraxIsKeptExactlyWhenTheCatalogOrTheDeveloperBundlesCameraX() throws IOException {
        String source = new String(Files.readAllBytes(
                new File("src/main/java/com/codename1/builders/AndroidGradleBuilder.java").toPath()),
                StandardCharsets.UTF_8);
        assertTrue(source.contains("        if (bundlesCameraX(aiExtraGradleDependencies.toString() + \"\\n\"\n"
                + "                + request.getArg(\"gradleDependencies\", \"\"))) {\n"
                + "            libraryProviders.add(\"camerax\");"));
        assertTrue(source.indexOf("aiExtraGradleDependencies.append(\"    implementation '\").append(gav)")
                < source.indexOf("libraryProviders.add(\"camerax\")"),
                "the catalog must have written its dependencies before the prune decision");
        String catalog = "    implementation 'androidx.camera:camera-core:1.4.2'\n"
                + "    implementation 'androidx.camera:camera-camera2:1.4.2'\n"
                + "    implementation 'androidx.camera:camera-lifecycle:1.4.2'\n"
                + "    implementation 'androidx.camera:camera-view:1.4.2'\n"
                + "    implementation 'androidx.camera:camera-video:1.4.2'\n";
        assertTrue(AndroidGradleBuilder.bundlesCameraX(catalog));
        assertFalse(AndroidGradleBuilder.bundlesCameraX(""));
        assertFalse(AndroidGradleBuilder.bundlesCameraX(
                "    implementation 'androidx.camera:camera-core:1.4.2'\n"));
    }

    @Test
    void handAddedVersionsAreReadFromEitherQuoting() {
        String p = "com.google.android.play:integrity:";
        assertEquals("1.2.0", AndroidGradleBuilder.handAddedVersion("implementation 'com.google.android.play:integrity:1.2.0'", p));
        assertEquals("1.4.0", AndroidGradleBuilder.handAddedVersion("x \"com.google.android.play:integrity:1.4.0\"\n", p));
        assertNull(AndroidGradleBuilder.handAddedVersion("implementation 'com.google.android.play:integrity:1.+'", p));
        assertNull(AndroidGradleBuilder.handAddedVersion("nothing", p));
    }

    @Test
    void playIntegrityVersionsWithoutTheStandardApiFailTheBuild() throws BuildException {
        AndroidGradleBuilder.checkPlayIntegrityVersion(null);
        AndroidGradleBuilder.checkPlayIntegrityVersion("1.3.0");
        AndroidGradleBuilder.checkPlayIntegrityVersion("1.4.0");
        AndroidGradleBuilder.checkPlayIntegrityVersion("2.0.0-beta01");
        for (String old : new String[] {"1.2.0", "1.0.1", "0.9", "x"}) {
            try {
                AndroidGradleBuilder.checkPlayIntegrityVersion(old);
                fail("accepted " + old);
            } catch (BuildException expected) {
                assertTrue(expected.getMessage().contains("1.3.0"), expected.getMessage());
            }
        }
    }
}
