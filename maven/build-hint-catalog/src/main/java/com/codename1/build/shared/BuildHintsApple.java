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
package com.codename1.build.shared;

import com.codename1.build.shared.BuildHints.Hint;

import java.util.List;

/**
 * macOS Catalyst, tvOS and watchOS native-slice build hints.
 *
 * <p>Seeded by mining every {@code getArg} call site in the builders, so the
 * name and the default match what the build actually reads. Curated entries
 * carry an annotation attribute and, where the domain is provably closed, an
 * enum; the rest are described but set through
 * {@code codenameone_settings.properties}.</p>
 *
 * <p>Split out of {@link BuildHints} because a single class initializer
 * holding every entry would exceed the JVM's 64KB per-method limit.</p>
 */
final class BuildHintsApple {

    private BuildHintsApple() {
    }

    static void register(List<Hint> h) {
        // The native macOS port's macos.* hints are NOT here: they are attributes
        // on the @Mac annotation, which is the source for hints that have one.
        // macNative.* below is the spelling the legacy Catalyst target reads and
        // stays hand written, because no annotation offers it.
        h.add(new Hint("macNative.bundleId")
                .group(HintGroup.MAC_NATIVE)
                .type(HintType.STRING)
                .platform("mac")
                .doc("Mac Native builds only. Used only when `macNative.deriveBundleId=false`. Default: "
                        + "`<packageName>.mac`."));

        h.add(new Hint("macNative.appCategory")
                .group(HintGroup.MAC_NATIVE)
                .type(HintType.STRING)
                .platform("mac")
                .doc("Mac Native builds only. `LSApplicationCategoryType` in the generated "
                        + "Info.plist. Default `public.app-category.utilities`."));

        h.add(new Hint("macNative.copyright")
                .group(HintGroup.MAC_NATIVE)
                .type(HintType.STRING)
                .platform("mac")
                .doc("Mac Native builds only. `NSHumanReadableCopyright` in the Info.plist. Defaults to "
                        + "`Copyright (c) <year> <vendor>`."));

        h.add(new Hint("macNative.deriveBundleId")
                .group(HintGroup.MAC_NATIVE)
                .type(HintType.BOOLEAN)
                .def("true")
                .platform("mac")
                .doc("Mac Native builds only. `true` (default) maps to Xcode's "
                        + "`DERIVE_MACCATALYST_PRODUCT_BUNDLE_IDENTIFIER=YES` (Xcode appends `.maccatalyst` to the "
                        + "iOS bundle ID). Set to `false` to take the bundle ID verbatim from `macNative.bundleId`."));

        h.add(new Hint("macNative.distribution")
                .group(HintGroup.MAC_NATIVE)
                .type(HintType.STRING)
                .def("appStore")
                .platform("mac")
                .doc("Mac Native builds only. `appStore` (default), `developerID`, or `both`. Selects which "
                        + "entitlements + ExportOptions plist + signing certificate to emit. `both` emits parallel "
                        + "`*-AppStore.entitlements` / `*-DeveloperID.entitlements` and matching "
                        + "`ExportOptions-*-Mac.plist` files so a single project can be archived to either channel."));

        h.add(new Hint("macNative.enabled")
                .group(HintGroup.MAC_NATIVE)
                .type(HintType.BOOLEAN)
                .def("false")
                .platform("mac"));

        h.add(new Hint("macNative.entitlements.device.camera")
                .group(HintGroup.MAC_NATIVE)
                .type(HintType.BOOLEAN)
                .platform("mac")
                .doc("Sandboxed Mac Native builds only. Toggles "
                        + "`com.apple.security.device.camera`. Defaults to whether the app sets "
                        + "`ios.NSCameraUsageDescription`, so an app that asks for the camera gets "
                        + "the entitlement without naming it twice."));

        h.add(new Hint("macNative.entitlements.device.microphone")
                .group(HintGroup.MAC_NATIVE)
                .type(HintType.BOOLEAN)
                .platform("mac")
                .doc("Sandboxed Mac Native builds only. Toggles "
                        + "`com.apple.security.device.microphone`. Defaults to whether the app sets "
                        + "`ios.NSMicrophoneUsageDescription`."));

        h.add(new Hint("macNative.entitlements.personalInformation.calendars")
                .group(HintGroup.MAC_NATIVE)
                .type(HintType.BOOLEAN)
                .platform("mac")
                .doc("Sandboxed Mac Native builds only. Toggles "
                        + "`com.apple.security.personal-information.calendars`, which gates all "
                        + "EventKit access. Defaults to whether the app sets any calendar or "
                        + "reminder usage description, including the write-only and reminders-only "
                        + "ones."));

        h.add(new Hint("macNative.entitlements.extra")
                .group(HintGroup.MAC_NATIVE)
                .type(HintType.STRING)
                .platform("mac")
                .doc("Mac Native builds only. Free-form XML inserted verbatim inside the `<dict>...</dict>` of "
                        + "the generated entitlements plist. Use for entitlements Codename One doesn't expose "
                        + "individually."));

        h.add(new Hint("macNative.entitlements.files.userSelected")
                .group(HintGroup.MAC_NATIVE)
                .type(HintType.STRING)
                .def("readwrite")
                .platform("mac")
                .doc("Mac Native builds only. `readwrite` (default), `readonly`, or `none`. Sets the matching "
                        + "`com.apple.security.files.user-selected.*` entitlement."));

        h.add(new Hint("macNative.fixedWindowSize")
                .group(HintGroup.MAC_NATIVE)
                .type(HintType.STRING)
                .platform("mac")
                .doc("Mac Native builds only. Opt-in. Format `<width>x<height>` -- for example `1024x685`. When "
                        + "set, the Catalyst window's `UISceneSession.sizeRestrictions` minimum and maximum are "
                        + "pinned to the requested size so every launch produces a byte-identical window. Default "
                        + "unset, in which case the window is resizable. The CI screenshot pipeline turns this on "
                        + "to keep the strict-pixel golden comparison stable; production apps should leave it off."));

        h.add(new Hint("macNative.iosMinDeploymentTarget")
                .group(HintGroup.MAC_NATIVE)
                .type(HintType.VERSION)
                .def("13.1")
                .platform("mac")
                .doc("Mac Native builds only. iOS deployment-target floor for the Catalyst slice "
                        + "(`IPHONEOS_DEPLOYMENT_TARGET`). Default `13.1`. The plugin coerces the iOS slice's "
                        + "minimum upward when set."));

        h.add(new Hint("macNative.minDeploymentTarget")
                .group(HintGroup.MAC_NATIVE)
                .type(HintType.VERSION)
                .def("10.15")
                .platform("mac")
                .doc("Mac Native builds only. Minimum macOS version (`MACOSX_DEPLOYMENT_TARGET`). Default "
                        + "`10.15` -- earlier versions don't support Mac Catalyst."));

        h.add(new Hint("macNative.multiWindow")
                .group(HintGroup.MAC_NATIVE)
                .type(HintType.BOOLEAN)
                .def("false")
                .platform("mac")
                .doc("Mac Native builds only. Declares that the app uses `com.codename1.ui.Window`, which "
                        + "needs multiple UIScenes and exists only on the Mac Catalyst slice. Writes "
                        + "`UIApplicationSupportsMultipleScenes` and a scene configuration into the Mac "
                        + "slice's own `Info.plist`; `getWindowManager()` reads that key back out of the "
                        + "bundle, so without it windows are reported unsupported and constructing one "
                        + "throws. Off by default: multi-window support relayouts the app into a "
                        + "resizable window, a change an app that never asked for windows has no "
                        + "reason to take on."));

        h.add(new Hint("macNative.notarize")
                .group(HintGroup.MAC_NATIVE)
                .type(HintType.BOOLEAN)
                .def("false")
                .platform("mac"));

        h.add(new Hint("macNative.notarize.appleId")
                .group(HintGroup.MAC_NATIVE)
                .type(HintType.STRING)
                .platform("mac"));

        h.add(new Hint("macNative.notarize.keychainProfile")
                .group(HintGroup.MAC_NATIVE)
                .type(HintType.STRING)
                .platform("mac"));

        h.add(new Hint("macNative.notarize.password")
                .group(HintGroup.MAC_NATIVE)
                .type(HintType.SECRET)
                .platform("mac"));

        h.add(new Hint("macNative.notarize.teamId")
                .group(HintGroup.MAC_NATIVE)
                .type(HintType.STRING)
                .platform("mac"));

        h.add(new Hint("macNative.signing.style")
                .group(HintGroup.MAC_NATIVE)
                .type(HintType.STRING)
                .def("automatic")
                .platform("mac")
                .doc("Mac Native builds only. `automatic` (default) lets Xcode pick the signing certificate; "
                        + "`manual` forces the certificate identity hints below to be respected verbatim."));

        h.add(new Hint("macNative.signingIdentity.appStore")
                .group(HintGroup.MAC_NATIVE)
                .type(HintType.STRING)
                .def("Apple Distribution")
                .platform("mac")
                .doc("Mac Native builds only. Signing certificate identity for the App Store channel. Default "
                        + "`Apple Distribution`."));

        h.add(new Hint("macNative.signingIdentity.developerID")
                .group(HintGroup.MAC_NATIVE)
                .type(HintType.STRING)
                .def("Developer ID Application")
                .platform("mac")
                .doc("Mac Native builds only. Signing certificate identity for the Developer ID channel. "
                        + "Default `Developer ID Application`."));

        h.add(new Hint("macNative.teamId")
                .group(HintGroup.MAC_NATIVE)
                .type(HintType.STRING)
                .platform("mac")
                .doc("Mac Native builds only. Apple Developer Team ID (alphanumeric). Falls back to "
                        + "`ios.release.teamId` -> `ios.teamId` -> `ios.debug.teamId` since most apps share a single "
                        + "Apple Developer Team for iOS and Mac."));

        h.add(new Hint("tvNative.bundleId")
                .group(HintGroup.TV_NATIVE)
                .type(HintType.STRING)
                .platform("tv")
                .doc("Bundle identifier of the tvOS app. Defaults to `<packageName>.tvos`."));

        h.add(new Hint("tvNative.displayName")
                .group(HintGroup.TV_NATIVE)
                .type(HintType.STRING)
                .platform("tv")
                .doc("The tvOS app name shown on Apple TV. Defaults to the app's display name."));

        h.add(new Hint("tvNative.enabled")
                .group(HintGroup.TV_NATIVE)
                .type(HintType.BOOLEAN)
                .def("false")
                .platform("tv")
                .doc("true/false (defaults to false). Adds an Apple TV (tvOS) application target to the iOS "
                        + "build. The tvOS app is a separate `appletvos` target built from the same Java/Kotlin "
                        + "sources through ParparVM (UIKit + Metal). Enabling it doesn't change the iOS app. "
                        + "Also turned on implicitly by `codename1.tvMain`."));

        h.add(new Hint("tvNative.mainClass")
                .group(HintGroup.TV_NATIVE)
                .type(HintType.STRING)
                .platform("tv"));

        h.add(new Hint("tvNative.minDeploymentTarget")
                .group(HintGroup.TV_NATIVE)
                .type(HintType.VERSION)
                .def("13.0")
                .platform("tv")
                .doc("`TVOS_DEPLOYMENT_TARGET` for the tvOS target. Defaults to `13.0`."));

        h.add(new Hint("tvNative.teamId")
                .group(HintGroup.TV_NATIVE)
                .type(HintType.STRING)
                .platform("tv")
                .doc("Apple Developer Team ID used to sign the tvOS target. Falls back to the iOS team id "
                        + "(`ios.release.teamId` / `ios.teamId` / `ios.debug.teamId`)."));

        h.add(new Hint("watchNative.enabled")
                .group(HintGroup.WATCH_NATIVE)
                .type(HintType.BOOLEAN)
                .def("false")
                .platform("watch"));

        h.add(new Hint("watchNative.health")
                .group(HintGroup.WATCH_NATIVE)
                .type(HintType.STRING)
                .platform("watch"));

        h.add(new Hint("watchNative.health.workoutProcessing")
                .group(HintGroup.WATCH_NATIVE)
                .type(HintType.BOOLEAN)
                .def("false")
                .platform("watch"));

        h.add(new Hint("watchNative.surfaces.deploymentTarget")
                .group(HintGroup.WATCH_NATIVE)
                .type(HintType.STRING)
                .def("10.0")
                .platform("watch")
                .doc("Deployment target of the WidgetKit extension that carries the watch complication. This "
                        + "is the WATCH APP's floor rather than the extension's own: WidgetKit reaches back to "
                        + "watchOS 9, but the extension is embedded in the watch app, so advertising a version "
                        + "the app itself refuses to install on claims support the user never gets."));

        h.add(new Hint("watchNative.mainClass")
                .group(HintGroup.WATCH_NATIVE)
                .type(HintType.STRING)
                .platform("watch"));

        // The macos.* hints the native macOS builder reads through its
        // "macos." + suffix lookup (MacOSBuildHints.hint and its entitlement
        // readers) that have no annotation member. The lookup builds the name at
        // run time, so check-build-hint-catalog.sh cannot see them; undeclared,
        // each one was reported to the developer as a hint that has no effect
        // while the builder was honouring it. MacOSHintDeclarationTest in
        // codenameone-maven-plugin holds this list to what the builder reads.

        h.add(new Hint("macos.sandbox")
                .group(HintGroup.MAC_OS)
                .type(HintType.BOOLEAN)
                .platform("mac")
                .doc("macOS builds. Shorthand for `macos.entitlements.appSandbox`: `true` builds the "
                        + "application sandboxed, `false` builds it without. Unset, the channel decides "
                        + "-- on for `appStore`, off for `developerID`. `false` is ignored for the App "
                        + "Store channel, which requires the sandbox, and the build log says so."));

        h.add(new Hint("macos.signingIdentity")
                .group(HintGroup.MAC_OS)
                .type(HintType.STRING)
                .platform("mac")
                .doc("macOS builds. The code signing identity for either channel, used when the "
                        + "per-channel `macos.signingIdentity.appStore` or "
                        + "`macos.signingIdentity.developerID` isn't set."));

        h.add(new Hint("macos.entitlements.device.camera")
                .group(HintGroup.MAC_OS)
                .type(HintType.BOOLEAN)
                .platform("mac")
                .doc("Sandboxed macOS builds. Toggles `com.apple.security.device.camera`. Unset, the "
                        + "build decides from what the application uses; set it for access the build "
                        + "can't see, such as through a cn1lib."));

        h.add(new Hint("macos.entitlements.device.microphone")
                .group(HintGroup.MAC_OS)
                .type(HintType.BOOLEAN)
                .platform("mac")
                .doc("Sandboxed macOS builds. Toggles `com.apple.security.device.microphone`. Unset, "
                        + "the build decides from what the application uses; set it for access the build "
                        + "can't see, such as through a cn1lib."));

        h.add(new Hint("macos.entitlements.device.bluetooth")
                .group(HintGroup.MAC_OS)
                .type(HintType.BOOLEAN)
                .platform("mac")
                .doc("Sandboxed macOS builds. Toggles `com.apple.security.device.bluetooth`. Unset, "
                        + "the build decides from what the application uses; set it for access the build "
                        + "can't see, such as through a cn1lib."));

        h.add(new Hint("macos.entitlements.personalInformation.calendars")
                .group(HintGroup.MAC_OS)
                .type(HintType.BOOLEAN)
                .platform("mac")
                .doc("Sandboxed macOS builds. Toggles "
                        + "`com.apple.security.personal-information.calendars`, which gates all EventKit "
                        + "access. Unset, the build decides from what the application uses; set it for "
                        + "access the build can't see, such as through a cn1lib."));

        h.add(new Hint("macos.entitlements.personalInformation.location")
                .group(HintGroup.MAC_OS)
                .type(HintType.BOOLEAN)
                .platform("mac")
                .doc("Sandboxed macOS builds. Toggles "
                        + "`com.apple.security.personal-information.location`. Unset, the build decides "
                        + "from what the application uses; set it for access the build can't see, such "
                        + "as through a cn1lib."));

        h.add(new Hint("macos.entitlements.apsEnvironment")
                .group(HintGroup.MAC_OS)
                .type(HintType.STRING)
                .platform("mac")
                .doc("macOS builds. The push notification environment the application is signed for: "
                        + "`development` or `production`. An application that uses push gets `production` "
                        + "without setting this; `false` or `none` leaves the entitlement out."));

        h.add(new Hint("macos.notarize")
                .group(HintGroup.MAC_OS)
                .type(HintType.BOOLEAN)
                .def("false")
                .platform("mac")
                .doc("Developer ID macOS builds. `true` submits the signed application to Apple for "
                        + "notarization and staples the ticket. Needs `macos.notarize.keychainProfile`, "
                        + "or an Apple ID with `macos.notarize.password`."));

        h.add(new Hint("macos.notarize.keychainProfile")
                .group(HintGroup.MAC_OS)
                .type(HintType.STRING)
                .platform("mac")
                .doc("Developer ID macOS builds. The `notarytool` keychain profile holding the "
                        + "notarization credentials on the build machine."));

        h.add(new Hint("macos.notarize.appleId")
                .group(HintGroup.MAC_OS)
                .type(HintType.STRING)
                .platform("mac")
                .doc("Developer ID macOS builds. The Apple ID notarization is submitted as, when no "
                        + "keychain profile is used."));

        h.add(new Hint("macos.notarize.teamId")
                .group(HintGroup.MAC_OS)
                .type(HintType.STRING)
                .platform("mac")
                .doc("Developer ID macOS builds. The team notarization is submitted for. Defaults to "
                        + "`macos.teamId`."));

        h.add(new Hint("macos.notarize.password")
                .group(HintGroup.MAC_OS)
                .type(HintType.SECRET)
                .platform("mac")
                .doc("Developer ID macOS builds. The app-specific password of "
                        + "`macos.notarize.appleId`."));
    }
}
