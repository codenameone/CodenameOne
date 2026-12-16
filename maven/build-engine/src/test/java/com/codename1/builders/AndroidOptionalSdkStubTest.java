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

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.TreeSet;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.List;
import java.util.Set;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/// An SDK only some apps bundle must never be named from `Ports/Android/src`.
///
/// Those sources are unzipped into every generated project, by whatever
/// builder runs -- including a deployed cloud builder older than the port. A
/// builder that has to delete a package for the project to compile fails
/// every app the moment the two are out of step, which is how the Stripe
/// Terminal imports broke apps that never took a card. Instead the source tree
/// carries a stub, and the real implementation lives in
/// `Ports/Android/optional`, copied over the stub only when the SDK is added.
///
/// The port's own Maven build compiles the stub without the SDK on its class
/// path, which is the proof that the stub stands alone. This test holds the
/// parts that compile cannot see: nothing in `src` names the SDK, the optional
/// file replaces the stub's exact class, and the port jar packages it.
public class AndroidOptionalSdkStubTest {

    private static final File PORT = new File("../../Ports/Android");

    /// Package prefixes of the SDKs that live behind a stub.
    private static final String[] OPTIONAL_SDK_PACKAGES = {"com.stripe."};

    @Test
    public void portSourcesNeverNameAnOptionalSdk() throws IOException {
        List<String> offenders = new ArrayList<String>();
        try (Stream<Path> files = Files.walk(new File(PORT, "src").toPath())) {
            for (Path p : (Iterable<Path>) files.filter(f -> f.toString().endsWith(".java"))::iterator) {
                String src = new String(Files.readAllBytes(p), StandardCharsets.UTF_8);
                for (String pkg : OPTIONAL_SDK_PACKAGES) {
                    if (src.contains(pkg)) {
                        offenders.add(p + " names " + pkg);
                    }
                }
            }
        }
        assertTrue(offenders.isEmpty(), "Move these into Ports/Android/optional behind a stub: " + offenders);
    }

    @Test
    public void tapToPayOptionalSourceReplacesTheStub() throws IOException {
        String stub = read(new File(PORT, "src/com/codename1/impl/android/taptopay/AndroidTapToPay.java"));
        String real = read(new File(PORT, "optional/taptopay/AndroidTapToPay.java"));
        assertEquals(packageOf(stub), packageOf(real));
        for (String s : new String[] {stub, real}) {
            assertTrue(s.contains("public class AndroidTapToPay implements TapToPayBridge"));
            // AndroidImplementation.getTapToPayBridge() reaches both by this constructor.
            assertTrue(s.contains("public AndroidTapToPay(Context context)"));
        }
        assertTrue(real.contains("com.stripe.stripeterminal"));
    }

    @Test
    public void portBuildCompilesTheStubAndPackagesTheRealOne() throws IOException {
        String pom = read(new File("../android/pom.xml"));
        assertFalse(pom.contains("<exclude>com/codename1/impl/android/taptopay/"),
                "The stub must be compiled by the port build; that compile is the proof it needs no SDK");
        assertTrue(pom.contains("<fileset dir=\"${project.basedir}/../../Ports/Android/optional\" includes=\"**/*.java\"/>"));
        String builder = read(new File("src/main/java/com/codename1/builders/AndroidGradleBuilder.java"));
        assertTrue(builder.contains("installOptionalPortSource(srcDir, \"taptopay/AndroidTapToPay.java\""));
    }

    /// The packages the port build still leaves out because they name an SDK only
    /// some apps bundle. Each depends on a builder deleting it, which is the
    /// pattern that broke every app when a cloud builder was out of step with
    /// the port. A RATCHET: delete an entry when its package moves behind a
    /// stub; never add one. New optional-SDK code goes in Ports/Android/optional
    /// with a stub in src, the way Tap to Pay does.
    private static final Set<String> LEGACY_OPTIONAL_EXCLUDES = new TreeSet<String>(Arrays.asList(
            "ar/**", "ai/**", "biometrics/**", "cipher/**", "nearby/**", "webrtc/**",
            "unifiedpush/**", "referrer/**", "appupdate/**", "cast/**", "wallet/**",
            "BillingSupport.java", "AmazonBillingSupport.java"));

    @Test
    public void noNewPortPackageDependsOnTheBuilderDeletingIt() throws IOException {
        Matcher m = Pattern.compile("<exclude>com/codename1/impl/android/([^<]+)</exclude>")
                .matcher(read(new File("../android/pom.xml")));
        Set<String> found = new TreeSet<String>();
        while (m.find()) {
            found.add(m.group(1));
        }
        Set<String> added = new TreeSet<String>(found);
        added.removeAll(LEGACY_OPTIONAL_EXCLUDES);
        assertTrue(added.isEmpty(), "Port sources excluded from the port build: " + added
                + ". Excluding code that names an optional SDK makes every app's compile depend on the"
                + " builder deleting it. Put the SDK code in Ports/Android/optional and leave a stub in src"
                + " (see AndroidTapToPay).");
        Set<String> gone = new TreeSet<String>(LEGACY_OPTIONAL_EXCLUDES);
        gone.removeAll(found);
        assertTrue(gone.isEmpty(), "No longer excluded, remove from LEGACY_OPTIONAL_EXCLUDES: " + gone);
    }

    @Test
    public void portJarCarriesTheRealImplementation() throws IOException {
        // The Android port is on this module's test class path, as its jar is
        // on a customer build's port path; Executor reads both the same way.
        try (java.io.InputStream in = AndroidOptionalSdkStubTest.class.getResourceAsStream(
                "/com/codename1/android/optional/taptopay/AndroidTapToPay.java.txt")) {
            assertTrue(in != null, "codenameone-android does not package the Tap to Pay implementation");
            byte[] b = new byte[8192];
            int n = in.read(b);
            assertTrue(new String(b, 0, Math.max(n, 0), StandardCharsets.UTF_8).contains("com.stripe.stripeterminal"));
        }
    }

    private static String packageOf(String src) {
        int i = src.indexOf("\npackage ");
        return src.substring(i, src.indexOf(';', i));
    }

    private static String read(File f) throws IOException {
        return new String(Files.readAllBytes(f.toPath()), StandardCharsets.UTF_8);
    }
}
