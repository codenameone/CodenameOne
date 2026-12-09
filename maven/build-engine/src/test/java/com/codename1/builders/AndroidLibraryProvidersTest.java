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
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.Collections;
import java.util.HashSet;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.*;

/// The optional port packages that call a library directly
/// (`AndroidGradleBuilder.LIBRARY_PROVIDERS`): each survives exactly when the
/// build keeps it, is registered in the stub exactly then, names a provider class
/// that exists in the port, and is excluded from the port's own compile.
class AndroidLibraryProvidersTest {

    private static final String PORT = "../../Ports/Android/src/com/codename1/impl/android/";

    @TempDir
    File src;

    @Test
    void eachPackageIsKeptAndRegisteredOnlyWhenKept() throws IOException {
        for (String[] row : AndroidGradleBuilder.LIBRARY_PROVIDERS) {
            for (boolean keep : new boolean[] {false, true}) {
                File dir = new File(src, "com/codename1/impl/android/" + row[0]);
                dir.mkdirs();
                Files.write(new File(dir, "X.java").toPath(), "class X {}".getBytes(StandardCharsets.UTF_8));
                Set<String> kept = keep ? Collections.singleton(row[0]) : Collections.<String>emptySet();
                AndroidGradleBuilder.pruneLibraryProviders(src, kept);
                assertEquals(keep, dir.exists(), row[0] + " kept=" + keep);
                assertEquals(keep, AndroidGradleBuilder.libraryProviderRegistrations(kept).contains(row[1]),
                        row[0] + " registration, kept=" + keep);
            }
        }
    }

    @Test
    void registeredProviderClassesExistAndAreExcludedFromThePortJar() throws IOException {
        String pom = new String(Files.readAllBytes(new File("../android/pom.xml").toPath()),
                StandardCharsets.UTF_8);
        Set<String> seen = new HashSet<String>();
        for (String[] row : AndroidGradleBuilder.LIBRARY_PROVIDERS) {
            assertTrue(seen.add(row[0]), "duplicate package " + row[0]);
            String prefix = "new com.codename1.impl.android." + row[0] + ".";
            int at = row[1].indexOf(prefix);
            assertTrue(at > -1, row[0] + " registers a class outside its own package: " + row[1]);
            String cls = row[1].substring(at + prefix.length(), row[1].indexOf('(', at));
            assertTrue(new File(PORT + row[0] + "/" + cls + ".java").isFile(), "missing " + row[0] + "/" + cls);
            assertTrue(pom.contains("<exclude>com/codename1/impl/android/" + row[0] + "/**</exclude>"),
                    row[0] + " must be excluded from the port jar, which lacks its library");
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
