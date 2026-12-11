/*
 * Copyright (c) 2026, Codename One and/or its affiliates. All rights reserved.
 * DO NOT ALTER OR REMOVE COPYRIGHT NOTICES OR THIS FILE HEADER.
 * This code is free software; you can redistribute it and/or modify it
 * under the terms of the GNU General Public License version 2 only, as
 * published by the Free Software Foundation.  Codename One designates this
 * particular file as subject to the "Classpath" exception as provided by
 * Oracle in the LICENSE file that accompanied this code.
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

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class AndroidGradleBuilderVersionTest {

    @Test
    void comparesMinorVersionsInsteadOfOnlyTheMajorVersion() {
        assertTrue(AndroidGradleBuilder.compareVersions("8.1", "8.13") < 0);
        assertEquals(0, AndroidGradleBuilder.compareVersions("8.13", "8.13"));
        assertTrue(AndroidGradleBuilder.compareVersions("8.13.2", "8.13") > 0);
    }

    @Test
    void gradleVersionHintSelectsGradle9OnlyFromNineUp() throws Exception {
        // Absent, blank or below 9: the default Gradle 8 build, as before the hint was read.
        assertNull(AndroidGradleBuilder.requestedGradle9Version(null));
        assertNull(AndroidGradleBuilder.requestedGradle9Version(""));
        assertNull(AndroidGradleBuilder.requestedGradle9Version("  "));
        assertNull(AndroidGradleBuilder.requestedGradle9Version("8.1"));
        assertNull(AndroidGradleBuilder.requestedGradle9Version("6.5"));
        // The bare major is the measured pairing; an explicit release is honoured as given.
        assertEquals(AndroidGradleBuilder.GRADLE_9_VERSION,
                AndroidGradleBuilder.requestedGradle9Version("9"));
        assertEquals(AndroidGradleBuilder.GRADLE_9_VERSION,
                AndroidGradleBuilder.requestedGradle9Version(" 9 "));
        assertEquals("9.6.0", AndroidGradleBuilder.requestedGradle9Version("9.6.0"));
        // Padded: Gradle 9 publishes every release as major.minor.patch, and 9.6 is the floor
        // itself rather than something below 9.6.0.
        assertEquals("9.9.0", AndroidGradleBuilder.requestedGradle9Version("9.9"));
        assertEquals("9.6.0", AndroidGradleBuilder.requestedGradle9Version("9.6"));
        // Below 9 is ignored whatever its shape: qualified pre-9 values in shared settings
        // must not start failing an unchanged Gradle 8 build.
        assertNull(AndroidGradleBuilder.requestedGradle9Version("8.13-rc-1"));
        assertNull(AndroidGradleBuilder.requestedGradle9Version("8.14.4-milestone-2"));
    }

    @Test
    void aQualifiedGradle9ValueIsRefusedNotGuessed() {
        BuildException rc = assertThrows(BuildException.class,
                () -> AndroidGradleBuilder.requestedGradle9Version("9.7.0-rc-1"));
        assertTrue(rc.getMessage().contains("not a Gradle 9 release"), rc.getMessage());
        BuildException ten = assertThrows(BuildException.class,
                () -> AndroidGradleBuilder.requestedGradle9Version("10-rc-1"));
        assertTrue(ten.getMessage().contains("not supported"), ten.getMessage());
    }

    @Test
    void builtInKotlinKeepsItsCompilerUnlessANewerOneIsAskedFor() {
        // Floors the bundled 2.2.10 already meets -- Health Connect's 1.9.x, legacy cn1lib
        // values -- must not put an older kotlin-gradle-plugin beside AGP 9's.
        assertFalse(AndroidGradleBuilder.kotlinOverridesBuiltIn(""));
        assertFalse(AndroidGradleBuilder.kotlinOverridesBuiltIn(null));
        assertFalse(AndroidGradleBuilder.kotlinOverridesBuiltIn("1.9.22"));
        assertFalse(AndroidGradleBuilder.kotlinOverridesBuiltIn("1.7.22"));
        assertFalse(AndroidGradleBuilder.kotlinOverridesBuiltIn(
                AndroidGradleBuilder.AGP_9_BUILT_IN_KOTLIN_VERSION));
        assertFalse(AndroidGradleBuilder.kotlinOverridesBuiltIn("2.2"));
        // A newer Kotlin is exactly what the classpath entry is for.
        assertTrue(AndroidGradleBuilder.kotlinOverridesBuiltIn("2.3.0"));
        assertTrue(AndroidGradleBuilder.kotlinOverridesBuiltIn("2.2.20"));
        // A qualified release is judged by its numeric part: an old RC is still a legacy
        // floor, a newer beta is still a newer compiler.
        assertFalse(AndroidGradleBuilder.kotlinOverridesBuiltIn("1.9.22-RC2"));
        assertTrue(AndroidGradleBuilder.kotlinOverridesBuiltIn("2.3.0-Beta1"));
        // A Gradle variable lands in a single-quoted coordinate Groovy never interpolates, so
        // it is not an override: the built-in compiler is used.
        assertFalse(AndroidGradleBuilder.kotlinOverridesBuiltIn("$kotlinVersion"));
    }

    @Test
    void overrideLibrariesAreAddedOrMergedNeverDuplicated() {
        assertEquals(" tools:overrideLibrary=\"a.b,c.d\"",
                AndroidGradleBuilder.withOverrideLibraries("", "a.b,c.d"));
        // A project's own override is extended, not followed by a second
        // attribute of the same name, which would not parse.
        assertEquals("tools:overrideLibrary=\"androidx.car.app,a.b,c.d\" android:maxSdkVersion=\"34\"",
                AndroidGradleBuilder.withOverrideLibraries(
                        "tools:overrideLibrary=\"androidx.car.app\" android:maxSdkVersion=\"34\"",
                        "a.b,c.d"));
        assertEquals("tools:overrideLibrary='c.d,a.b'",
                AndroidGradleBuilder.withOverrideLibraries("tools:overrideLibrary='c.d'", "a.b,c.d"));
    }

    @Test
    void agp9UsesSdkKeepsOnlyWhatTheMergerStillAccepts() {
        // AGP 9 fails the merge on all three SDK versions in <uses-sdk>, max included.
        String hint = "tools:overrideLibrary=\"androidx.car.app\" android:minSdkVersion=\"21\""
                + " android:targetSdkVersion='35' android:maxSdkVersion = \"34\"";
        assertEquals("    <uses-sdk tools:overrideLibrary=\"androidx.car.app\" />\n",
                AndroidGradleBuilder.agp9UsesSdk(hint));
        // Nothing left means no element at all.
        assertEquals("", AndroidGradleBuilder.agp9UsesSdk("android:minSdkVersion=\"21\""));
        assertEquals("", AndroidGradleBuilder.agp9UsesSdk(""));
        assertEquals("", AndroidGradleBuilder.agp9UsesSdk(null));
        // maxSdkVersion moves to defaultConfig rather than vanishing.
        assertEquals("34", AndroidGradleBuilder.xmanifestMaxSdkVersion(hint));
        // Padded exactly as agp9MaxSdkRefusal accepts it, so it moves rather than vanishing.
        assertEquals("34", AndroidGradleBuilder.xmanifestMaxSdkVersion("android:maxSdkVersion=\" 34 \""));
        assertNull(AndroidGradleBuilder.agp9MaxSdkRefusal("android:maxSdkVersion=\" 34 \""));
        assertNull(AndroidGradleBuilder.xmanifestMaxSdkVersion("tools:overrideLibrary=\"x\""));
    }

    @Test
    void aMaxSdkVersionWithNoNumberToMoveIsRefusedNotDropped() {
        String placeholder = AndroidGradleBuilder.agp9MaxSdkRefusal(
                "tools:overrideLibrary=\"x\" android:maxSdkVersion=\"${maxSdk}\"");
        assertTrue(placeholder != null && placeholder.contains("${maxSdk}"), String.valueOf(placeholder));
        assertTrue(AndroidGradleBuilder.agp9MaxSdkRefusal("android:maxSdkVersion='@integer/max'") != null);
        // A literal moves to defaultConfig; no attribute means nothing to refuse.
        assertNull(AndroidGradleBuilder.agp9MaxSdkRefusal("android:maxSdkVersion = \"34\""));
        assertNull(AndroidGradleBuilder.agp9MaxSdkRefusal("tools:overrideLibrary=\"x\""));
        assertNull(AndroidGradleBuilder.agp9MaxSdkRefusal(null));
    }

    @Test
    void aGoogleServicesPinAgp9CannotApplyIsRefusedByName() {
        String old = AndroidGradleBuilder.agp9GoogleServicesRefusal(
                "\n    classpath 'com.google.gms:google-services:4.3.15'\n");
        assertTrue(old != null && old.contains("4.3.15"), String.valueOf(old));
        assertNull(AndroidGradleBuilder.agp9GoogleServicesRefusal(
                "classpath 'com.google.gms:google-services:4.4.0'"));
        assertNull(AndroidGradleBuilder.agp9GoogleServicesRefusal(
                "classpath 'com.google.gms:google-services:4.5.0'"));
        // Gradle resolves duplicates to the highest, so a cn1lib's old pin beside the
        // project's new one is fine; two old ones are not.
        assertNull(AndroidGradleBuilder.agp9GoogleServicesRefusal(
                "classpath 'com.google.gms:google-services:4.3.15'\n"
                + "classpath 'com.google.gms:google-services:4.5.0'"));
        String twoOld = AndroidGradleBuilder.agp9GoogleServicesRefusal(
                "classpath 'com.google.gms:google-services:4.3.15'\n"
                + "classpath 'com.google.gms:google-services:4.3.10'");
        assertTrue(twoOld != null && twoOld.contains("4.3.15"), String.valueOf(twoOld));
        // Nothing pinned, or nothing readable: nothing to refuse.
        assertNull(AndroidGradleBuilder.agp9GoogleServicesRefusal(""));
        assertNull(AndroidGradleBuilder.agp9GoogleServicesRefusal(null));
        assertNull(AndroidGradleBuilder.agp9GoogleServicesRefusal(
                "classpath \"com.google.gms:google-services:$gsVersion\""));
        // Dynamic selectors resolve to a release this cannot see: 4.+ is the newest 4.x, not
        // 4.0.0, and a range or latest.release is no more knowable. Never refused on a guess.
        assertNull(AndroidGradleBuilder.agp9GoogleServicesRefusal(
                "classpath 'com.google.gms:google-services:4.+'"));
        assertNull(AndroidGradleBuilder.agp9GoogleServicesRefusal(
                "classpath 'com.google.gms:google-services:[4.0,5.0)'"));
        assertNull(AndroidGradleBuilder.agp9GoogleServicesRefusal(
                "classpath 'com.google.gms:google-services:latest.release'"));
        // ...and an unknowable one beside an old fixed pin leaves the result unknowable too.
        assertNull(AndroidGradleBuilder.agp9GoogleServicesRefusal(
                "classpath 'com.google.gms:google-services:4.3.15'\n"
                + "classpath 'com.google.gms:google-services:4.+'"));
        // ...but a selector confined below the floor is as incompatible as a fixed pin, and
        // it still stops the builder adding 4.5.0 itself, so it is refused.
        String prefix = AndroidGradleBuilder.agp9GoogleServicesRefusal(
                "classpath 'com.google.gms:google-services:4.3.+'");
        assertTrue(prefix != null && prefix.contains("4.3.+"), String.valueOf(prefix));
        assertTrue(AndroidGradleBuilder.agp9GoogleServicesRefusal(
                "classpath 'com.google.gms:google-services:3.+'") != null);
        String range = AndroidGradleBuilder.agp9GoogleServicesRefusal(
                "classpath 'com.google.gms:google-services:[4.0,4.4)'");
        assertTrue(range != null && range.contains("[4.0,4.4)"), String.valueOf(range));
        assertTrue(AndroidGradleBuilder.agp9GoogleServicesRefusal(
                "classpath 'com.google.gms:google-services:[4.0, 4.3.15]'") != null);
        // A bound that admits the floor, or no upper bound, can resolve to a working release.
        assertNull(AndroidGradleBuilder.agp9GoogleServicesRefusal(
                "classpath 'com.google.gms:google-services:[4.0,4.4]'"));
        assertNull(AndroidGradleBuilder.agp9GoogleServicesRefusal(
                "classpath 'com.google.gms:google-services:[4.0,)'"));
        assertNull(AndroidGradleBuilder.agp9GoogleServicesRefusal(
                "classpath 'com.google.gms:google-services:+'"));
        // Two confined declarations are refused together; one open one lets Gradle past both.
        assertTrue(AndroidGradleBuilder.agp9GoogleServicesRefusal(
                "classpath 'com.google.gms:google-services:4.3.15'\n"
                + "classpath 'com.google.gms:google-services:4.3.+'") != null);
        assertEquals(AndroidGradleBuilder.GoogleServicesBound.CAN_REACH_FLOOR, AndroidGradleBuilder.googleServicesBelowAgp9Floor("4.+"));
        assertEquals(AndroidGradleBuilder.GoogleServicesBound.BELOW_FLOOR, AndroidGradleBuilder.googleServicesBelowAgp9Floor("4.3.+"));
        assertEquals(AndroidGradleBuilder.GoogleServicesBound.UNKNOWN,
                AndroidGradleBuilder.googleServicesBelowAgp9Floor("latest.release"));
        assertEquals("4.3.15", AndroidGradleBuilder.fixedVersionOrNull("4.3.15'\n"));
        assertEquals("4.4.0", AndroidGradleBuilder.fixedVersionOrNull("4.4.0-alpha01\")"));
    }

    @Test
    void gradleVersionHintRefusesWhatTheAndroidGradlePluginCannotRunOn() {
        // Below AGP 9.4.1's own floor: refused before the build instead of inside Gradle.
        BuildException old = assertThrows(BuildException.class,
                () -> AndroidGradleBuilder.requestedGradle9Version("9.1.0"));
        assertTrue(old.getMessage().contains(AndroidGradleBuilder.GRADLE_9_MIN_VERSION),
                old.getMessage());
        BuildException future = assertThrows(BuildException.class,
                () -> AndroidGradleBuilder.requestedGradle9Version("10.0"));
        assertTrue(future.getMessage().contains("not supported"), future.getMessage());
        BuildException garbage = assertThrows(BuildException.class,
                () -> AndroidGradleBuilder.requestedGradle9Version("latest"));
        assertTrue(garbage.getMessage().contains("not a Gradle version"), garbage.getMessage());
    }

    @Test
    void theGradle9FloorIsNotAboveTheDefaultPairing() {
        assertTrue(AndroidGradleBuilder.compareVersions(AndroidGradleBuilder.GRADLE_9_VERSION,
                AndroidGradleBuilder.GRADLE_9_MIN_VERSION) >= 0);
    }

    @Test
    void renameHardeningRejectsEveryValueThatLeavesR8Off() {
        // R8 renames only when android.enableProguard is exactly "true"; every other value leaves it
        // off. A rename profile must be rejected for all of them, not only the literal "false".
        for (String off : new String[] {"false", "off", "0", "no", "False", "OFF", "", "yes"}) {
            assertTrue(AndroidGradleBuilder.r8RenameRequiredButDisabled(true, off),
                    "rename requested + enableProguard=" + off + " must be rejected");
        }
        // Exactly "true" enables R8, so a rename profile is fine.
        assertFalse(AndroidGradleBuilder.r8RenameRequiredButDisabled(true, "true"));
        // When rename is not requested, R8 being off is irrelevant.
        assertFalse(AndroidGradleBuilder.r8RenameRequiredButDisabled(false, "off"));
        assertFalse(AndroidGradleBuilder.r8RenameRequiredButDisabled(false, "true"));
    }

    @Test
    void renameHardeningNeedsAReleaseVariantNotJustEnableProguard() {
        // R8 minifyEnabled lives in the release buildType, so a debug-only build never renames even
        // with the default android.enableProguard=true.
        BuildRequest debugOnly = new BuildRequest();
        debugOnly.setCertificate(new byte[] {1, 2, 3});
        debugOnly.putArgument("android.release", "false");
        debugOnly.putArgument("android.debug", "true");
        assertFalse(AndroidGradleBuilder.androidReleaseVariantBuilt(debugOnly),
                "android.release=false + debug builds only assembleDebug");

        // A default (release) build with a certificate does produce a release variant.
        BuildRequest release = new BuildRequest();
        release.setCertificate(new byte[] {1, 2, 3});
        assertTrue(AndroidGradleBuilder.androidReleaseVariantBuilt(release));

        // Neither explicitly selected falls back to building both (release included).
        BuildRequest both = new BuildRequest();
        both.setCertificate(new byte[] {1, 2, 3});
        both.putArgument("android.release", "false");
        both.putArgument("android.debug", "false");
        assertTrue(AndroidGradleBuilder.androidReleaseVariantBuilt(both));

        // No signing certificate means only assembleDebug runs, so no release variant.
        BuildRequest noCert = new BuildRequest();
        noCert.putArgument("android.release", "true");
        assertFalse(AndroidGradleBuilder.androidReleaseVariantBuilt(noCert));
    }

    @Test
    void forcedOffLocalBuildDoesNotRequireR8() {
        // harden.allowUnhardenedLocalBuild takes the escape hatch: hardenSourceJar returns the original
        // jar stamped cn1.hardened=false, so the R8-rename enforcement must NOT fire even though the level
        // still reads aggressive -- otherwise a local build with R8 off or no release cert is rejected
        // despite opting out of hardening.
        BuildRequest forcedOff = new BuildRequest();
        forcedOff.putArgument("harden.level", "aggressive");
        forcedOff.putArgument("cn1.hardened", "false");
        assertFalse(AndroidGradleBuilder.androidRenameHardeningActive(forcedOff, true, true),
                "cn1.hardened=false (forced-off escape hatch) must not require R8");

        // A build that actually hardened (verified output) with a rename profile DOES require R8.
        BuildRequest hardened = new BuildRequest();
        hardened.putArgument("harden.level", "aggressive");
        hardened.putArgument("cn1.hardened", "true");
        assertTrue(AndroidGradleBuilder.androidRenameHardeningActive(hardened, true, true),
                "a verified hardened rename profile requires R8");

        // Even with cn1.hardened=true, harden.level=off or rename opted out needs no R8.
        BuildRequest offLevel = new BuildRequest();
        offLevel.putArgument("harden.level", "off");
        offLevel.putArgument("cn1.hardened", "true");
        assertFalse(AndroidGradleBuilder.androidRenameHardeningActive(offLevel, true, true));
        assertFalse(AndroidGradleBuilder.androidRenameHardeningActive(hardened, true, false),
                "rename opted out needs no R8");
        assertFalse(AndroidGradleBuilder.androidRenameHardeningActive(hardened, false, true),
                "harden.and.enabled=false needs no R8");
    }

    @Test
    void typedPushAutoDetectsBothAndroidProviderConfigurations() {
        assertTrue(AndroidGradleBuilder.usesFcmPush(3, "auto", true));
        assertFalse(AndroidGradleBuilder.usesFcmPush(3, "auto", false));
        assertTrue(AndroidGradleBuilder.usesHuaweiPush(3, "auto", true));
        assertFalse(AndroidGradleBuilder.usesHuaweiPush(3, "auto", false));
        assertTrue(AndroidGradleBuilder.usesFcmPush(1, "fcm", false));
        assertFalse(AndroidGradleBuilder.usesHuaweiPush(1, "huawei", true));
    }

    @Test
    void unifiedPushNeedsPushClientAndAKeyOrAnExplicitChoice() {
        assertTrue(AndroidGradleBuilder.usesUnifiedPush(3, "unifiedpush", false));
        assertTrue(AndroidGradleBuilder.usesUnifiedPush(3, "auto", true));
        assertFalse(AndroidGradleBuilder.usesUnifiedPush(3, "auto", false));
        assertFalse(AndroidGradleBuilder.usesUnifiedPush(3, "fcm", true));
        assertFalse(AndroidGradleBuilder.usesUnifiedPush(1, "unifiedpush", true));
    }

    @Test
    void unifiedPushVapidKeyIsAnUnpaddedBase64UrlP256Point() {
        assertTrue(AndroidGradleBuilder.isUnifiedPushVapidKey("BAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAA"));
        assertTrue(AndroidGradleBuilder.isUnifiedPushVapidKey("BAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAA".substring(0, 85) + "-_"));
        assertFalse(AndroidGradleBuilder.isUnifiedPushVapidKey(null));
        assertFalse(AndroidGradleBuilder.isUnifiedPushVapidKey("BAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAA".substring(1)));
        assertFalse(AndroidGradleBuilder.isUnifiedPushVapidKey("BAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAA".substring(0, 86) + "="));
        assertFalse(AndroidGradleBuilder.isUnifiedPushVapidKey("BAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAA".substring(0, 86) + "+"));
    }

    @Test
    void pushTransportsAreListedInTheOrderTheActivityTriesThem() {
        assertEquals("fcm,huawei,unifiedpush", AndroidGradleBuilder.pushTransportList(true, true, true));
        assertEquals("unifiedpush", AndroidGradleBuilder.pushTransportList(false, false, true));
        assertEquals("fcm", AndroidGradleBuilder.pushTransportList(true, false, false));
        assertEquals("", AndroidGradleBuilder.pushTransportList(false, false, false));
    }

    @Test
    void firebaseAloneKeepsTheActivityPushMethods() {
        assertEquals("", AndroidGradleBuilder.pushTransportMembers(true, false, false, null));
    }

    @Test
    void pushTransportMembersFallBackFromFirebaseToHuaweiToUnifiedPush() {
        String all = AndroidGradleBuilder.pushTransportMembers(true, true, true, "BAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAA");
        int fcm = all.indexOf("GoogleServices.isPlayServicesAvailable(activity)) { super.registerForPush(key)");
        int hms = all.indexOf("\"com.huawei.hwid\")) { cn1RegisterHuaweiPush(activity)");
        int up = all.indexOf("UnifiedPushSupport.register(activity, \"BAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAA\")");
        assertTrue(fcm > 0 && hms > fcm && up > hms, all);
        assertTrue(all.contains("{ super.stopReceivingPush(); } else if ("), all);
        assertTrue(all.contains("UnifiedPushSupport.unregister(activity);"), all);
        assertFalse(all.contains("com.google."), all);
    }

    @Test
    void huaweiAsTheOnlyAlternativeRegistersUnconditionally() {
        String hms = AndroidGradleBuilder.pushTransportMembers(true, true, false, null);
        assertTrue(hms.contains("        cn1RegisterHuaweiPush(activity);\n"), hms);
        assertFalse(hms.contains("com.huawei.hwid"), hms);
        assertFalse(hms.contains("UnifiedPushSupport"), hms);
        assertTrue(hms.contains("} else { cn1StopHuaweiPush(activity); }"), hms);
    }

    @Test
    void unifiedPushWithoutAKeyPassesNull() {
        String up = AndroidGradleBuilder.pushTransportMembers(false, false, true, null);
        assertTrue(up.contains("UnifiedPushSupport.register(activity, null);"), up);
        assertFalse(up.contains("super.registerForPush"), up);
        assertFalse(up.contains("cn1RegisterHuaweiPush"), up);
    }

    @Test
    void startupFirebaseFetchIsGuardedByPlayServices() {
        assertEquals("", AndroidGradleBuilder.guardedFcmRegisterPushCode(null));
        assertEquals("", AndroidGradleBuilder.guardedFcmRegisterPushCode(""));
        String guarded = AndroidGradleBuilder.guardedFcmRegisterPushCode("FETCH();");
        assertTrue(guarded.startsWith("            if (com.codename1.impl.android.GoogleServices.isPlayServicesAvailable(this)) {\n"), guarded);
        assertTrue(guarded.contains("FETCH();"), guarded);
    }

    @Test
    void typedPushReplaysColdStartMessagesBeforeTheListenerIsInstalled() {
        String typedReplay = AndroidGradleBuilder.pendingPushReplayCode(3);
        assertTrue(typedReplay.contains("AndroidImplementation.firePendingPushes(new PushCallback()"));
        assertTrue(typedReplay.contains("CodenameOneImplementation.getPushCallback()"));
        assertTrue(typedReplay.contains("PushClient.dispatch(value)"));

        String legacyReplay = AndroidGradleBuilder.pendingPushReplayCode(1);
        assertTrue(legacyReplay.contains("AndroidImplementation.firePendingPushes("
                + "com.codename1.impl.CodenameOneImplementation.getPushCallback(), this)"));
        assertFalse(legacyReplay.contains("PushClient.dispatch"));
    }

    @Test
    void versionCodeOverrideWinsEvenWhenTheProjectVersionIsNotAFloat() {
        // The override and the version-derived default used to share one
        // try/catch(Throwable): Float.parseFloat("1.0.0") throws on the FIRST
        // statement, before android.versionCode was even read, so the override
        // was silently discarded and intVersion fell back to the hardcoded
        // default of 1 regardless of what the developer asked for.
        BuildRequest threeSegment = new BuildRequest();
        threeSegment.setVersion("1.0.0");
        threeSegment.putArgument("android.versionCode", "42");
        assertEquals(42, AndroidGradleBuilder.computeVersionCode(threeSegment),
                "an explicit android.versionCode must be honoured even when codename1.version "
                        + "is not Float.parseFloat-compatible");

        // Same failure mode from a Flutter import: pubspec's "marketing+build"
        // convention left codename1.version with a '+' after splitting at the
        // marketing part was skipped, but the marketing part itself can still be
        // a 3-segment semver.
        BuildRequest fromFlutterImport = new BuildRequest();
        fromFlutterImport.setVersion("2.10.2");
        fromFlutterImport.putArgument("android.versionCode", "021002");
        assertEquals(21002, AndroidGradleBuilder.computeVersionCode(fromFlutterImport));

        // No override: falls back to the version-derived default, unchanged.
        BuildRequest noOverride = new BuildRequest();
        noOverride.setVersion("1.5");
        assertEquals(150, AndroidGradleBuilder.computeVersionCode(noOverride));

        // Neither a usable override nor a float-parseable version: the
        // long-standing default of 1, not an exception.
        BuildRequest neither = new BuildRequest();
        neither.setVersion("1.0.0");
        assertEquals(1, AndroidGradleBuilder.computeVersionCode(neither));

        // An override that is not itself a whole number falls back to the
        // version-derived default rather than propagating.
        BuildRequest malformedOverride = new BuildRequest();
        malformedOverride.setVersion("1.5");
        malformedOverride.putArgument("android.versionCode", "not-a-number");
        assertEquals(150, AndroidGradleBuilder.computeVersionCode(malformedOverride));
    }

    @Test
    void gradleVersionNameKeepsTheOriginalStringInsteadOfNarrowingThroughAFloat() throws Exception {
        // build.gradle's versionName used to be re-derived from Float.parseFloat of
        // the SAME string computeVersionCode already falls back to 1 for: any
        // 3-segment semver such as "1.2.3" -- which the Flutter importer now writes
        // from pubspec.yaml's marketing half -- silently became "1.0" there, while
        // AndroidManifest.xml's android:versionName (request.getVersion() directly)
        // still said "1.2.3". gradleVersionName must answer the same "1.2.3" instead.
        BuildRequest threeSegment = new BuildRequest();
        threeSegment.setVersion("1.2.3");
        assertEquals("1.2.3", AndroidGradleBuilder.gradleVersionName(threeSegment));

        // A float-parseable version is also kept exactly as given, not reformatted.
        BuildRequest simple = new BuildRequest();
        simple.setVersion("1.5");
        assertEquals("1.5", AndroidGradleBuilder.gradleVersionName(simple));

        // A pre-release/build-metadata suffix is still just a string to Gradle.
        BuildRequest suffixed = new BuildRequest();
        suffixed.setVersion("2.10.2-beta.1");
        assertEquals("2.10.2-beta.1", AndroidGradleBuilder.gradleVersionName(suffixed));

        // Null or empty falls back to the same "1.0" default the old float parse
        // produced for those cases (Float.parseFloat(null/"") also landed on 1.0f).
        BuildRequest unset = new BuildRequest();
        assertEquals("1.0", AndroidGradleBuilder.gradleVersionName(unset));
        BuildRequest empty = new BuildRequest();
        empty.setVersion("");
        assertEquals("1.0", AndroidGradleBuilder.gradleVersionName(empty));
    }

    @Test
    void gradleVersionNameRefusesWhatWouldBreakOutOfTheGradleStringLiteral() {
        // The value is written as versionName "<value>" straight into build.gradle:
        // a quote would close the literal early, and a backslash or a real newline
        // would either change what the literal means or fail to parse as one at all.
        BuildRequest quoted = new BuildRequest();
        quoted.setVersion("1.0\" + rootProject.ext.evil + \"");
        BuildException quoteEx = assertThrows(BuildException.class,
                () -> AndroidGradleBuilder.gradleVersionName(quoted));
        assertTrue(quoteEx.getMessage().contains("codename1.version"), quoteEx.getMessage());

        BuildRequest backslashed = new BuildRequest();
        backslashed.setVersion("1.0\\n2.0");
        assertThrows(BuildException.class, () -> AndroidGradleBuilder.gradleVersionName(backslashed));

        BuildRequest newlined = new BuildRequest();
        newlined.setVersion("1.0\n2.0");
        assertThrows(BuildException.class, () -> AndroidGradleBuilder.gradleVersionName(newlined));
    }

    @Test
    void credentialsSixAndLaterRaiseTheMinimumSdk() {
        assertTrue(AndroidGradleBuilder.credentialsNeedsSdk23("1.6.0"));
        assertTrue(AndroidGradleBuilder.credentialsNeedsSdk23("1.7.0-alpha01"));
        assertTrue(AndroidGradleBuilder.credentialsNeedsSdk23("2.0.0"));
        assertTrue(AndroidGradleBuilder.credentialsNeedsSdk23("latest"));
        assertFalse(AndroidGradleBuilder.credentialsNeedsSdk23("1.5.0"));
        assertFalse(AndroidGradleBuilder.credentialsNeedsSdk23("1.3.0"));
    }

    @Test
    void handDeclaredCredentialsDecideTheSdkFloor() {
        String dep = "implementation 'androidx.credentials:credentials:1.5.0'\n"
                + "implementation 'androidx.credentials:credentials-play-services-auth:1.5.0'";
        assertEquals("1.5.0", AndroidGradleBuilder.selectedCredentialsVersion(dep, "1.6.0"));
        assertFalse(AndroidGradleBuilder.credentialsNeedsSdk23(
                AndroidGradleBuilder.selectedCredentialsVersion(dep, "1.6.0")));
        assertEquals("1.6.0", AndroidGradleBuilder.selectedCredentialsVersion(
                dep + " androidx.credentials:credentials:1.6.0", "1.5.0"));
        assertEquals("1.6.0", AndroidGradleBuilder.selectedCredentialsVersion("", "1.6.0"));
        String dynamic = dep + " androidx.credentials:credentials:1.+";
        assertEquals("1.+", AndroidGradleBuilder.selectedCredentialsVersion(dynamic, "1.5.0"));
        assertTrue(AndroidGradleBuilder.credentialsNeedsSdk23(
                AndroidGradleBuilder.selectedCredentialsVersion(dynamic, "1.5.0")));
    }

    @Test
    void credentialsOlderThanTheRestoreClassesAreRaised() {
        assertEquals("1.5.0", AndroidGradleBuilder.credentialsVersion("1.3.0"));
        assertEquals("1.5.0", AndroidGradleBuilder.credentialsVersion("1.4.0-rc01"));
        assertEquals("1.5.0", AndroidGradleBuilder.credentialsVersion("1.5.0"));
        assertEquals("1.6.0", AndroidGradleBuilder.credentialsVersion("1.6.0"));
        assertEquals("latest", AndroidGradleBuilder.credentialsVersion("latest"));
    }
}
