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
 * Android build hints, including the {@code and.} override aliases.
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
final class BuildHintsAndroid {

    private BuildHintsAndroid() {
    }

    static void register(List<Hint> h) {
        h.add(new Hint("android.nativeThemes.keepAll")
                .group(HintGroup.ANDROID)
                .type(HintType.BOOLEAN)
                .def("false")
                .platform("android")
                .doc("true/false (defaults to `false`). The Android build ships only the native "
                        + "themes the build's theme mode can install (plus `android_holo_light`), unless "
                        + "the application's classes name `and.themeMode` or another theme-mode property. "
                        + "Set to `true` for an application that picks the mode through a property name "
                        + "it computes or reads from configuration, which no build-time scan can see; "
                        + "the iOS equivalent is `ios.nativeThemes.keepAll`."));

        h.add(new Hint("android.googleCastReceiverAppId")
                .group(HintGroup.ANDROID)
                .type(HintType.STRING)
                .def("CC1AD845")
                .platform("android")
                .doc("The Google Cast receiver application id `GoogleCast` connects to. Defaults to Google's "
                        + "Default Media Receiver, which plays a media URL with no registration. Set it to a "
                        + "custom or styled receiver registered in the Google Cast SDK Developer Console. Letters "
                        + "and digits only."));

        h.add(new Hint("android.call.video")
                .group(HintGroup.ANDROID)
                .type(HintType.BOOLEAN)
                .def("false")
                .platform("android")
                .doc("Whether the manifest declares `CAMERA`, which video calls need. Overrides `call.video` on "
                        + "Android. `CallConfiguration.videoSupported(true)` is a runtime decision no scanner can "
                        + "see, so the build has to be told here as well; without it `Calls.getCapabilities()` "
                        + "omits `CAPABILITY_VIDEO`."));

        // Not an abbreviation: the builder reads android.captureRecord and then
        // lets and.captureRecord override it, so the two name ONE setting.
        // Without the alias, @Android(captureRecord) and a properties line
        // spelling it the short way are not seen as a conflict -- and the
        // properties line wins, leaving the compile-checked annotation silently
        // ineffective, which is the whole failure this feature exists to remove.
        h.add(new Hint("and.captureRecord")
                .aliasOf("android.captureRecord")
                .group(HintGroup.ANDROID)
                .type(HintType.STRING)
                .platform("android")
                .doc("Override alias of `android.captureRecord`, read after it and winning when set."));

        // Same override relationship (AndroidGradleBuilder reads the long name and
        // then this one). Not annotated today, so nothing can conflict with it yet
        // -- recorded so Settings collapses the pair, and so annotating the long
        // name later cannot reintroduce the captureRecord bug.
        h.add(new Hint("and.facebook_permissions")
                .aliasOf("android.facebook_permissions")
                .group(HintGroup.ANDROID)
                .type(HintType.STRING)
                .platform("android")
                .doc("Override alias of `android.facebook_permissions`, read after it and winning "
                        + "when set. `IPhoneBuilder` also falls back to it when "
                        + "`ios.facebook_permissions` is unset."));

        h.add(new Hint("android.NotificationChannel.description")
                .group(HintGroup.ANDROID)
                .type(HintType.STRING)
                .def("Remote notifications")
                .platform("android"));

        h.add(new Hint("android.NotificationChannel.enableLights")
                .group(HintGroup.ANDROID)
                .type(HintType.BOOLEAN)
                .def("true")
                .platform("android"));

        h.add(new Hint("android.NotificationChannel.enableVibration")
                .group(HintGroup.ANDROID)
                .type(HintType.BOOLEAN)
                .def("false")
                .platform("android"));

        h.add(new Hint("android.NotificationChannel.id")
                .group(HintGroup.ANDROID)
                .type(HintType.STRING)
                .def("cn1-channel")
                .platform("android"));

        h.add(new Hint("android.NotificationChannel.importance")
                .group(HintGroup.ANDROID)
                .type(HintType.INT)
                .def("2")
                .platform("android"));

        h.add(new Hint("android.NotificationChannel.lightColor")
                .group(HintGroup.ANDROID)
                .type(HintType.STRING)
                .platform("android"));

        h.add(new Hint("android.NotificationChannel.name")
                .group(HintGroup.ANDROID)
                .type(HintType.STRING)
                .def("Notifications")
                .platform("android"));

        h.add(new Hint("android.NotificationChannel.vibrationPattern")
                .group(HintGroup.ANDROID)
                .type(HintType.STRING)
                .platform("android"));

        h.add(new Hint("android.accessibilityGuard")
                .group(HintGroup.ANDROID)
                .type(HintType.BOOLEAN)
                .def("false")
                .platform("android"));

        h.add(new Hint("android.accessibilityGuard.allow")
                .group(HintGroup.ANDROID)
                .type(HintType.STRING)
                .platform("android"));

        h.add(new Hint("android.accessibilityGuard.mode")
                .group(HintGroup.ANDROID)
                .type(HintType.STRING)
                .def("exit")
                .platform("android"));

        h.add(new Hint("android.debugGuard")
                .group(HintGroup.ANDROID)
                .type(HintType.BOOLEAN)
                .def("false")
                .platform("android"));

        h.add(new Hint("android.debugGuard.checks")
                .group(HintGroup.ANDROID)
                .type(HintType.STRING)
                .def("debugger")
                .platform("android"));

        h.add(new Hint("android.debugGuard.mode")
                .group(HintGroup.ANDROID)
                .type(HintType.STRING)
                .def("exit")
                .platform("android"));

        h.add(new Hint("android.activityClassBody")
                .group(HintGroup.ANDROID)
                .type(HintType.STRING)
                .platform("android"));

        h.add(new Hint("android.activityClassImports")
                .group(HintGroup.ANDROID)
                .type(HintType.STRING)
                .platform("android"));

        h.add(new Hint("android.adaptiveIconBackground")
                .group(HintGroup.ANDROID)
                .type(HintType.STRING)
                .def("#ffffff")
                .platform("android")
                .doc("Background color to use for adaptive icons when `android.enableAdaptiveIcons=true` and "
                        + "no background image is supplied. Defaults to `#ffffff` and is written as "
                        + "`@color/ic_launcher_background`."));

        h.add(new Hint("android.adaptiveIconBackgroundImage")
                .group(HintGroup.ANDROID)
                .type(HintType.STRING)
                .platform("android")
                .doc("Optional path (relative to the root of the native Android project) to an image file to "
                        + "use as the adaptive icon background when `android.enableAdaptiveIcons=true`. If this "
                        + "property is set, it overrides `android.adaptiveIconBackground`."));

        h.add(new Hint("android.allowBackup")
                .group(HintGroup.ANDROID)
                .type(HintType.BOOLEAN)
                .def("true")
                .platform("android"));

        h.add(new Hint("android.androidAuto.messaging")
                .group(HintGroup.ANDROID)
                .type(HintType.BOOLEAN)
                .def("false")
                .platform("android"));

        h.add(new Hint("android.androidAuto.minCarApiLevel")
                .group(HintGroup.ANDROID)
                .type(HintType.INT)
                .def("1")
                .platform("android"));

        h.add(new Hint("android.androidAuto.navigation")
                .group(HintGroup.ANDROID)
                .type(HintType.BOOLEAN)
                .def("false")
                .platform("android"));

        h.add(new Hint("android.androidAuto.poi")
                .group(HintGroup.ANDROID)
                .type(HintType.BOOLEAN)
                .def("false")
                .platform("android"));

        h.add(new Hint("android.anyDensity")
                .group(HintGroup.ANDROID)
                .type(HintType.BOOLEAN)
                .def("true")
                .platform("android"));

        h.add(new Hint("android.apacheLegacy")
                .group(HintGroup.ANDROID)
                .type(HintType.BOOLEAN)
                .def("false")
                .platform("android"));

        h.add(new Hint("android.appReview.version")
                .group(HintGroup.ANDROID)
                .type(HintType.VERSION)
                .def("2.0.1")
                .platform("android"));

        h.add(new Hint("android.ar.required")
                .group(HintGroup.ANDROID)
                .type(HintType.BOOLEAN)
                .def("false")
                .platform("android"));

        h.add(new Hint("android.arrcompile")
                .group(HintGroup.ANDROID)
                .type(HintType.STRING)
                .platform("android"));

        h.add(new Hint("android.arrimplementation")
                .group(HintGroup.ANDROID)
                .type(HintType.STRING)
                .platform("android"));

        h.add(new Hint("android.asyncPaint")
                .group(HintGroup.ANDROID)
                .type(HintType.BOOLEAN)
                .def("true")
                .platform("android")
                .doc("Boolean true/false defaults to true. Toggles the Android pipeline between the legacy "
                        + "pipeline (false) and new pipeline (true)"));

        h.add(new Hint("android.background_push_handling")
                .group(HintGroup.ANDROID)
                .type(HintType.BOOLEAN)
                .def("false")
                .platform("android"));

        h.add(new Hint("android.billing.store")
                .group(HintGroup.ANDROID)
                .type(HintType.STRING)
                .def("play")
                .platform("android")
                .doc("The store an in-app-purchase app is built for: `play` (the default) or "
                        + "`amazon`. On its own, `amazon` builds an Amazon-only app; to sell through "
                        + "Play and other stores from one APK, use `android.billing.stores`. `amazon` builds against the "
                        + "Amazon Appstore SDK instead of the Play Billing Library, declares the "
                        + "receiver Amazon's client answers through, and leaves out the "
                        + "`com.android.vending.BILLING` permission, which the Amazon Appstore "
                        + "doesn't accept. `android.licenseKey` and "
                        + "`android.billingclient.version` are Google Play settings and aren't "
                        + "used. Receipts carry the store code `amazon`, the Amazon receipt id "
                        + "as the transaction id, and the receipt id, user id and SKU as order "
                        + "data for server-side verification. The Appstore SDK also requires "
                        + "the app's public key from the Amazon developer console, "
                        + "`AppstoreAuthenticationKey.pem`, among the app's Android assets. Any "
                        + "other value fails the build."));

        h.add(new Hint("android.billing.stores")
                .group(HintGroup.ANDROID)
                .type(HintType.STRING)
                .platform("android")
                .doc("Comma-separated stores whose in-app purchase the app carries beside Google "
                        + "Play: `amazon`, `huawei`, `samsung`, `onestore` and `rustore`. One APK "
                        + "serves them all: at run time the app bills through the store a store "
                        + "variant was made for (`android.storeVariants`), else the store that "
                        + "installed it, else Play. Opt-in, because each store adds its SDK to the "
                        + "app. Receipts carry the store's code (`Receipt.STORE_CODE_*`). Each "
                        + "store needs its own setup: `huawei` needs `agconnect-services.json` from "
                        + "AppGallery Connect in `native/android`; `rustore` needs "
                        + "`android.rustore.consoleAppId`; `onestore` needs "
                        + "`android.onestore.publicKey`; `amazon` needs "
                        + "`AppstoreAuthenticationKey.pem` among the Android assets. `samsung` "
                        + "and `rustore` raise the minimum SDK to 23. A store whose own build hint is missing, or an "
                        + "unknown store fails the build with the reason."));

        h.add(new Hint("android.rustore.consoleAppId")
                .group(HintGroup.ANDROID)
                .type(HintType.STRING)
                .platform("android")
                .doc("The app's id in the RuStore Console, the number in its console address. "
                        + "Required when `android.billing.stores` includes `rustore`."));

        h.add(new Hint("android.onestore.publicKey")
                .group(HintGroup.ANDROID)
                .type(HintType.STRING)
                .platform("android")
                .doc("The base64 license key from ONE store's Developer Center (In-App, License "
                        + "management), which the ONE store client checks purchase signatures "
                        + "with. Required when `android.billing.stores` includes `onestore`."));

        h.add(new Hint("android.samsung.iapMode")
                .group(HintGroup.ANDROID)
                .type(HintType.STRING)
                .def("production")
                .platform("android")
                .doc("Samsung IAP's operation mode when `android.billing.stores` includes "
                        + "`samsung`: `production` (the default, real charges), `test` (always "
                        + "succeeds, nothing charged) or `testFailure` (always fails). Never "
                        + "release a `test` build."));

        h.add(new Hint("android.storeVariants")
                .group(HintGroup.ANDROID)
                .type(HintType.STRING)
                .platform("android")
                .doc("Comma-separated Android stores to return a build of their own for, beside "
                        + "the Google Play one: `samsung`, `amazon`, `huawei`, `honor`, `xiaomi`, "
                        + "`oppo`, `vivo`, `tencent`, `aptoide`, `rustore`, `onestore` or `none` "
                        + "(stores with no billing, such as Meta Horizon). Each comes back as "
                        + "`<app>.store-<store>.apk`, tagged with the store's channel id, and "
                        + "Build Cloud's release fan-out sends every store its own variant. Variants are "
                        + "made from the signed release APK only. An app with in-app purchases "
                        + "gets a variant only for the stores whose billing it carries "
                        + "(`android.billing.stores`); other stores are skipped, with the reason "
                        + "in the build log. Cloud builds only."));

        h.add(new Hint("android.distributionChannels")
                .group(HintGroup.ANDROID)
                .type(HintType.STRING)
                .platform("android")
                .doc("Comma-separated channel ids, or `default` (or `all`) for the large stores that take "
                        + "plain APKs. Each returns a copy of the signed release APK, "
                        + "`<app>-<channel>.apk`, with the channel id written into its signing "
                        + "block, where the app reads it back at run time. Cloud builds only."));

        h.add(new Hint("android.billingclient.version")
                .group(HintGroup.ANDROID)
                .type(HintType.VERSION)
                .def("8.0.0")
                .platform("android")
                .doc("The Play Billing Library version an in-app-purchase app is built against, "
                        + "defaulting to 8.0.0. Codename One's billing implementation uses the "
                        + "ProductDetails API, so 8.0.0 is also the minimum: Play Billing removed "
                        + "the older SkuDetails API, and a build set lower is refused with an "
                        + "explanation rather than a page of compiler errors. The default is the "
                        + "lowest version Google still accepts for new apps and updates, and the "
                        + "only one at that level whose library is content with `minSdkVersion` 21; "
                        + "every later release requires 23. Setting a newer version raises "
                        + "`android.min_sdk_version` to match, because the library's own manifest "
                        + "would otherwise fail the merge."));

        h.add(new Hint("android.blockExternalStoragePermission")
                .group(HintGroup.ANDROID)
                .type(HintType.BOOLEAN)
                .def("false")
                .platform("android")
                .doc("Boolean true/false defaults to false. Disables the external storage (SD card) permission")
                .risk(false, "true",
                        "Removes WRITE_EXTERNAL_STORAGE, which Android 12 and older need to open the gallery and to "
                        + "save shared files. The build already limits it to those versions."));

        h.add(new Hint("android.blockLabel")
                .group(HintGroup.ANDROID)
                .type(HintType.BOOLEAN)
                .def("false")
                .platform("android")
                .doc("Boolean true/false defaults to false. Leaves `android:label` off the generated "
                        + "`<application>` tag so a label set through `android.xapplication_attr` or a merged "
                        + "manifest is the one that survives. Honoured by the wear module's tag as well as the "
                        + "phone's."));

        h.add(new Hint("android.blockReadMediaPermissions")
                .group(HintGroup.ANDROID)
                .type(HintType.BOOLEAN)
                .platform("android")
                .doc("Boolean true/false, defaults to the value of `android.blockExternalStoragePermission`. "
                        + "Suppresses the `READ_MEDIA_VIDEO` and `READ_MEDIA_AUDIO` permissions that playing a URI "
                        + "adds on API 33 and above"));

        h.add(new Hint("android.bluetooth.neverForLocation")
                .group(HintGroup.ANDROID)
                .type(HintType.BOOLEAN)
                .def("true")
                .platform("android"));

        h.add(new Hint("android.bluetooth.required")
                .group(HintGroup.ANDROID)
                .type(HintType.BOOLEAN)
                .def("false")
                .platform("android"));

        h.add(new Hint("android.carAppVersion")
                .group(HintGroup.ANDROID)
                .type(HintType.VERSION)
                .def("1.4.0")
                .platform("android"));

        h.add(new Hint("android.credentialsPlayServicesVersion")
                .group(HintGroup.ANDROID)
                .type(HintType.STRING)
                .platform("android"));

        h.add(new Hint("android.credentialsVersion")
                .group(HintGroup.ANDROID)
                .type(HintType.VERSION)
                .def("1.6.0")
                .platform("android"));

        h.add(new Hint("android.cusom_layout")
                .group(HintGroup.ANDROID)
                .type(HintType.STRING)
                .platform("android"));

        h.add(new Hint("android.cusom_layout1")
                .group(HintGroup.ANDROID)
                .type(HintType.STRING)
                .platform("android")
                .doc("Applies to any number of layouts as long as they're in sequence (for example, "
                        + "android.cusom_layout2, android.cusom_layout3 etc.). Will write the content of the "
                        + "argument as a layout XML file and give it the name `cusom_layout1.xml` onwards. This can "
                        + "be used by native code to work with XML files"));

        h.add(new Hint("android.customActivity")
                .group(HintGroup.ANDROID)
                .type(HintType.STRING)
                .def("CodenameOneActivity")
                .platform("android"));

        h.add(new Hint("android.customTabsVersion")
                .group(HintGroup.ANDROID)
                .type(HintType.VERSION)
                .def("1.8.0")
                .platform("android"));

        h.add(new Hint("android.decouplePlayServiceVersions")
                .group(HintGroup.ANDROID)
                .type(HintType.STRING)
                .platform("android"));

        h.add(new Hint("android.delayPushCompletion")
                .group(HintGroup.ANDROID)
                .type(HintType.BOOLEAN)
                .def("false")
                .platform("android"));

        h.add(new Hint("android.documentProvider.enabled")
                .group(HintGroup.ANDROID)
                .type(HintType.BOOLEAN)
                .def("false")
                .platform("android")
                .doc("The Android counterpart of ios.documentProvider.enabled, and the supported "
                        + "way to declare the feature when the code that publishes lives in a "
                        + "cn1lib rather than in the app: the build's usage scan reads the "
                        + "application's own classes, so an app that only calls a library which "
                        + "publishes documents goes undetected. Falls back to "
                        + "ios.documentProvider.enabled when unset, so a project that sets one "
                        + "gets both."));

        h.add(new Hint("android.disableR8FullMode")
                .group(HintGroup.ANDROID)
                .type(HintType.BOOLEAN)
                .def("true")
                .platform("android"));

        h.add(new Hint("android.disableScreenshots")
                .group(HintGroup.ANDROID)
                .type(HintType.BOOLEAN)
                .def("false")
                .platform("android"));

        h.add(new Hint("android.enableAdaptiveIcons")
                .group(HintGroup.ANDROID)
                .type(HintType.BOOLEAN)
                .def("false")
                .platform("android")
                .doc("Boolean true/false defaults to false. Enables Android adaptive icon generation in "
                        + "Android Gradle builds. When enabled, Codename One generates `mipmap` launcher resources "
                        + "(`ic_launcher`, `ic_launcher_foreground`, and adaptive XML in `mipmap-anydpi-v26`) and "
                        + "uses them in the application manifest (`android:icon` and `android:roundIcon`)."));

        h.add(new Hint("android.excludeBolts")
                .group(HintGroup.ANDROID)
                .type(HintType.BOOLEAN)
                .def("false")
                .platform("android"));

        h.add(new Hint("android.extendAppCompatActivity")
                .group(HintGroup.ANDROID)
                .type(HintType.BOOLEAN)
                .def("false")
                .platform("android"));

        h.add(new Hint("android.facebookSdkVersion")
                .group(HintGroup.ANDROID)
                .type(HintType.VERSION)
                .def("16.2.0")
                .platform("android"));

        h.add(new Hint("android.facebook_permissions")
                .group(HintGroup.ANDROID)
                .type(HintType.STRING)
                .def("\"public_profile\",\"email\",\"user_friends\"")
                .platform("android")
                .doc("Permissions for Facebook used in the Android build target, applicable only if Facebook "
                        + "native integration is used."));

        h.add(new Hint("android.file_paths")
                .group(HintGroup.ANDROID)
                .type(HintType.STRING)
                .def("    <files-path name=\"app_files\" path=\".\" /><external-files-path name=\"app_external_files\" path=\".\" /><external-cache-path name=\"app_external_cache\" path=\".\" /><external-path name=\"external\" path=\".\" />")
                .platform("android")
                .doc("The FileProvider roots written into file_paths.xml, besides the"
                        + " cache/intent_files one the framework always needs. A file has to"
                        + " be under one of these for the application to hand it to another"
                        + " application -- when sharing, or when dragging it out. Setting this"
                        + " replaces the default rather than adding to it."));

        h.add(new Hint("android.firebaseAnalytics")
                .group(HintGroup.ANDROID)
                .type(HintType.BOOLEAN)
                .def("false")
                .platform("android"));

        h.add(new Hint("android.firebaseAnalyticsVersion")
                .group(HintGroup.ANDROID)
                .type(HintType.VERSION)
                .def("21.5.0")
                .platform("android"));

        h.add(new Hint("android.firebaseCoreVersion")
                .group(HintGroup.ANDROID)
                .type(HintType.STRING)
                .platform("android"));

        h.add(new Hint("android.firebaseMessagingVersion")
                .group(HintGroup.ANDROID)
                .type(HintType.STRING)
                .platform("android"));

        h.add(new Hint("android.foldableSupport")
                .group(HintGroup.ANDROID)
                .type(HintType.BOOLEAN)
                .def("false")
                .platform("android"));

        h.add(new Hint("android.forceJava8Builder")
                .group(HintGroup.ANDROID)
                .type(HintType.BOOLEAN)
                .def("false")
                .platform("android"));

        h.add(new Hint("android.foregroundServiceType")
                .group(HintGroup.ANDROID)
                .type(HintType.STRING)
                .def("dataSync")
                .platform("android"));

        h.add(new Hint("android.fridaDetection")
                .group(HintGroup.ANDROID)
                .type(HintType.BOOLEAN)
                .def("false")
                .platform("android")
                .doc("Boolean true/false defaults to false. Indicates whether the app should check for the "
                        + "presence of the https://www.frida.re/[Frida] dynamic instrumentation toolkit on the "
                        + "device. If Frida is detected, the app will exit. This uses the "
                        + "[frida-blocker](https://github.com/shannah/frida-blocker) library to perform the frida "
                        + "detection."));

        h.add(new Hint("android.fullScreenIntent")
                .group(HintGroup.ANDROID)
                .type(HintType.BOOLEAN)
                .def("false")
                .platform("android"));

        h.add(new Hint("android.googleAdUnitId")
                .group(HintGroup.ANDROID)
                .type(HintType.STRING)
                .platform("android")
                .doc("Allows integrating admob/google play ads, this is effectively identical to "
                        + "google.adUnitId but only applies to Android"));

        h.add(new Hint("android.googleAdUnitTestDevice")
                .group(HintGroup.ANDROID)
                .type(HintType.STRING)
                .def("C6783E2486F0931D9D09FABC65094FDF")
                .platform("android")
                .doc("Device key used to mark a specific Android device as a test device for Google Play ads "
                        + "defaults to C6783E2486F0931D9D09FABC65094FDF"));

        h.add(new Hint("android.gpsPermission")
                .group(HintGroup.ANDROID)
                .type(HintType.BOOLEAN)
                .def("false")
                .platform("android")
                .doc("Indicates whether the GPS permission should be requested, it's autodetected by default "
                        + "if you use the location API. But, some code might want to explicitly define it"));

        h.add(new Hint("android.gradle.androidx")
                .group(HintGroup.ANDROID)
                .type(HintType.STRING_LIST)
                .separator("\n")
                .platform("android"));

        h.add(new Hint("android.gradlePlugin")
                .group(HintGroup.ANDROID)
                .type(HintType.STRING_LIST)
                .separator("\n")
                .platform("android"));

        h.add(new Hint("android.hce")
                .group(HintGroup.ANDROID)
                .type(HintType.BOOLEAN)
                .def("false")
                .platform("android"));

        h.add(new Hint("android.hceAids")
                .group(HintGroup.ANDROID)
                .type(HintType.STRING)
                .def("F0010203040506")
                .platform("android"));

        h.add(new Hint("android.hceCategory")
                .group(HintGroup.ANDROID)
                .type(HintType.STRING)
                .def("other")
                .platform("android"));

        h.add(new Hint("android.hceDescription")
                .group(HintGroup.ANDROID)
                .type(HintType.STRING)
                .platform("android"));

        h.add(new Hint("android.hceRequireUnlock")
                .group(HintGroup.ANDROID)
                .type(HintType.BOOLEAN)
                .def("false")
                .platform("android"));

        h.add(new Hint("android.headphoneCallback")
                .group(HintGroup.ANDROID)
                .type(HintType.BOOLEAN)
                .def("false")
                .platform("android")
                .doc("Boolean true/false defaults to false. When set to true it assumes the main class has two "
                        + "methods: `headphonesConnected` & `headphonesDisconnected` which it invokes appropriately "
                        + "as needed"));

        h.add(new Hint("android.health.background")
                .group(HintGroup.ANDROID)
                .type(HintType.BOOLEAN)
                .def("false")
                .platform("android"));

        h.add(new Hint("android.health.connectVersion")
                .group(HintGroup.ANDROID)
                .type(HintType.STRING)
                .def("1.1.0-alpha07")
                .platform("android"));

        h.add(new Hint("android.health.history")
                .group(HintGroup.ANDROID)
                .type(HintType.BOOLEAN)
                .def("false")
                .platform("android"));

        h.add(new Hint("android.health.privacyPolicyUrl")
                .group(HintGroup.ANDROID)
                .type(HintType.STRING)
                .platform("android"));

        h.add(new Hint("android.health.read")
                .group(HintGroup.ANDROID)
                .type(HintType.STRING)
                .platform("android"));

        h.add(new Hint("android.health.write")
                .group(HintGroup.ANDROID)
                .type(HintType.STRING)
                .platform("android"));

        h.add(new Hint("android.hideOverlayWindows")
                .group(HintGroup.ANDROID)
                .type(HintType.BOOLEAN)
                .def("false")
                .platform("android")
                .doc("Boolean true/false defaults to false. Declares the "
                        + "`android.permission.HIDE_OVERLAY_WINDOWS` permission needed by "
                        + "`DeviceIntegrity.setHideOverlayWindows()` on Android 12+, for apps that call the runtime "
                        + "API without enabling `android.tapjackingGuard`. A normal install-time permission, so the "
                        + "user sees no prompt."));

        h.add(new Hint("android.hms.pushVersion")
                .group(HintGroup.ANDROID)
                .type(HintType.STRING)
                .def("6.3.0.302")
                .platform("android"));

        h.add(new Hint("android.home.playServicesVersion")
                .group(HintGroup.ANDROID)
                .type(HintType.STRING)
                .def("16.0.0-beta1")
                .platform("android"));

        h.add(new Hint("android.includeGPlayServices")
                .group(HintGroup.ANDROID)
                .type(HintType.BOOLEAN)
                .def("true")
                .platform("android")
                .doc("*Deprecated, please android.playService.+++*+++!* Indicates whether Google Play Services "
                        + "should be included into the build, defaults to false but that might change based on the "
                        + "functionality of the application and other build hints. Adding Google Play Services "
                        + "support allows you to use a more refined location implementation and invoke some Google "
                        + "specific functionality from native code."));

        h.add(new Hint("android.includeMavenCentral")
                .group(HintGroup.ANDROID)
                .type(HintType.BOOLEAN)
                .def("false")
                .platform("android"));

        h.add(new Hint("android.java8")
                .group(HintGroup.ANDROID)
                .type(HintType.STRING)
                .platform("android")
                .doc("Accepted and ignored. A Java 6 source level was produced by running "
                        + "retrolambda over the compiled classes; retrolambda has been removed, "
                        + "so Android builds always use a Java 8 source level. Setting this to "
                        + "false logs a notice and changes nothing."));

        h.add(new Hint("android.keyboardOpen")
                .group(HintGroup.ANDROID)
                .type(HintType.BOOLEAN)
                .def("true")
                .platform("android")
                .doc("Boolean true/false defaults to true. Toggles the new async keyboard mode that leaves the "
                        + "keyboard open while you move between text components"));

        h.add(new Hint("android.kotlinStdlibAlignment")
                .group(HintGroup.ANDROID)
                .type(HintType.BOOLEAN)
                .def("true")
                .platform("android")
                .doc("Boolean true/false defaults to true. Kotlin 1.8.0 moved the contents of "
                        + "`kotlin-stdlib-jdk7` and `kotlin-stdlib-jdk8` into `kotlin-stdlib` "
                        + "and left the two shims empty. A build that reaches `kotlin-stdlib` "
                        + "1.8 or newer through one dependency and an older "
                        + "`kotlin-stdlib-jdk8` through another then carries the same classes "
                        + "twice and fails in `checkReleaseDuplicateClasses`, naming Kotlin "
                        + "artifacts you never asked for. The 1.8.x line ships no Gradle "
                        + "module metadata to say the two overlap; from 1.9.22 JetBrains "
                        + "ships it. This adds that missing statement, as a Gradle "
                        + "capability: from 1.8.0 up, `kotlin-stdlib` provides what the shims "
                        + "provide, so Gradle drops the redundant shim. It moves no version, "
                        + "which is what keeps it out of your way -- a version pin, a force, "
                        + "an enforced BOM, a range or a Kotlin compiler older than 1.8 all "
                        + "resolve exactly as they did without it. Below 1.8.0 nothing "
                        + "happens at all, because there the shims still hold the only copy "
                        + "of their classes. Set to false to manage these coordinates "
                        + "yourself."));

        h.add(new Hint("android.largeScreens")
                .group(HintGroup.ANDROID)
                .type(HintType.BOOLEAN)
                .def("true")
                .platform("android"));

        h.add(new Hint("android.locales")
                .group(HintGroup.ANDROID)
                .type(HintType.STRING)
                .platform("android"));

        h.add(new Hint("android.manifest.queries")
                .group(HintGroup.ANDROID)
                .type(HintType.STRING)
                .platform("android")
                .doc("Embeds XML content into the <queries> section of the Android manifest file. This is "
                        + "https://developer.android.com/training/package-visibility[required in Android 11 for "
                        + "package visibility]. See "
                        + "https://developer.android.com/guide/topics/manifest/queries-element[queries element "
                        + "Android documentation]."));

        h.add(new Hint("android.messagingService")
                .group(HintGroup.ANDROID)
                .type(HintType.STRING)
                .platform("android")
                .doc("The Android push provider. Left unset, a build that uses PushClient picks FCM, "
                        + "Huawei Push Kit or both from the google-services.json and "
                        + "agconnect-services.json files present, and fails when none is configured. "
                        + "The android.unifiedPush.vapidKey hint adds UnifiedPush to that choice. "
                        + "fcm, huawei or unifiedpush forces one provider; none builds without push, "
                        + "for an app that hasn't got its push configuration yet."));

        h.add(new Hint("android.migrateToAndroidX")
                .group(HintGroup.ANDROID)
                .type(HintType.BOOLEAN)
                .def("true")
                .platform("android"));

        h.add(new Hint("android.maps.provider")
                .group(HintGroup.ANDROID)
                .type(HintType.STRING)
                .platform("android")
                .doc("Android's own native map provider, overriding `maps.provider`."));

        h.add(new Hint("android.locationButton.exclusive")
                .group(HintGroup.ANDROID)
                .type(HintType.STRING)
                .def("auto")
                .platform("android")
                .doc("Whether `ACCESS_FINE_LOCATION` is declared "
                        + "`onlyForLocationButton`, which means the system grants precise "
                        + "location through the location button and never any other way. "
                        + "Defaults to `auto`: the build infers it, declaring the flag when "
                        + "the application uses `LocationButton` and nothing else from the "
                        + "location or maps packages. Set `false` when the application "
                        + "reaches precise location through native Android code, which the "
                        + "class scan can't see because Gradle compiles it later, and "
                        + "`true` to declare the flag whenever the build declares the "
                        + "permission at all, whatever the inference would have chosen. "
                        + "Neither value makes the build declare a permission it otherwise "
                        + "would not: an application whose only location use is invisible to "
                        + "the class scan gets no declaration to flag, and reaches precise "
                        + "location through its own `android.xpermissions` entry."));

        h.add(new Hint("android.mockLocation")
                .group(HintGroup.ANDROID)
                .type(HintType.BOOLEAN)
                .def("true")
                .platform("android")
                .doc("Boolean true/false defaults to true. Toggles the mock location permission which is on by "
                        + "default, this allows easier debugging of Android device location based services"));

        h.add(new Hint("android.mopubId")
                .group(HintGroup.ANDROID)
                .type(HintType.STRING)
                .platform("android"));

        h.add(new Hint("android.nearby.computerProfile")
                .group(HintGroup.ANDROID)
                .type(HintType.BOOLEAN)
                .def("false")
                .platform("android")
                .doc("Offers the `computer` device profile in the companion-device chooser. "
                        + "Only read when the app uses nearby ranging, transport or companion "
                        + "association."));

        h.add(new Hint("android.nearby.glassesProfile")
                .group(HintGroup.ANDROID)
                .type(HintType.BOOLEAN)
                .def("false")
                .platform("android")
                .doc("Offers the `glasses` device profile in the companion-device chooser, on "
                        + "the same terms as `android.nearby.computerProfile`."));

        h.add(new Hint("android.nearby.watchProfile")
                .group(HintGroup.ANDROID)
                .type(HintType.BOOLEAN)
                .def("false")
                .platform("android")
                .doc("Offers the `watch` device profile in the companion-device chooser, on the "
                        + "same terms as `android.nearby.computerProfile`."));

        h.add(new Hint("android.nonconsumable")
                .group(HintGroup.ANDROID)
                .type(HintType.STRING)
                .platform("android")
                .doc("Comma delimited string of items that are non-consumable in the in-app purchase API"));

        h.add(new Hint("android.normalScreens")
                .group(HintGroup.ANDROID)
                .type(HintType.BOOLEAN)
                .def("true")
                .platform("android"));

        h.add(new Hint("android.onCreate")
                .group(HintGroup.ANDROID)
                .type(HintType.STRING)
                .platform("android"));

        h.add(new Hint("android.playIntegrity")
                .group(HintGroup.ANDROID)
                .type(HintType.BOOLEAN)
                .def("false")
                .platform("android"));

        h.add(new Hint("android.playIntegrity.verifyUrl")
                .group(HintGroup.ANDROID)
                .type(HintType.STRING)
                .platform("android"));

        h.add(new Hint("android.playIntegrity.cloudProjectNumber")
                .group(HintGroup.ANDROID)
                .type(HintType.STRING)
                .platform("android"));

        h.add(new Hint("android.playIntegrityVersion")
                .group(HintGroup.ANDROID)
                .type(HintType.VERSION)
                .def("1.4.0")
                .platform("android"));

        h.add(new Hint("android.playService.ads")
                .group(HintGroup.ANDROID)
                .type(HintType.BOOLEAN)
                .def("false")
                .platform("android"));

        h.add(new Hint("android.playService.analytics")
                .group(HintGroup.ANDROID)
                .type(HintType.STRING)
                .platform("android"));

        h.add(new Hint("android.playService.appInvite")
                .group(HintGroup.ANDROID)
                .type(HintType.BOOLEAN)
                .def("false")
                .platform("android"));

        h.add(new Hint("android.playService.auth")
                .group(HintGroup.ANDROID)
                .type(HintType.STRING)
                .platform("android"));

        h.add(new Hint("android.playService.base")
                .group(HintGroup.ANDROID)
                .type(HintType.STRING)
                .platform("android"));

        h.add(new Hint("android.playService.cast")
                .group(HintGroup.ANDROID)
                .type(HintType.BOOLEAN)
                .def("false")
                .platform("android"));

        h.add(new Hint("android.playService.drive")
                .group(HintGroup.ANDROID)
                .type(HintType.BOOLEAN)
                .def("false")
                .platform("android"));

        h.add(new Hint("android.playService.fitness")
                .group(HintGroup.ANDROID)
                .type(HintType.BOOLEAN)
                .def("false")
                .platform("android"));

        h.add(new Hint("android.playService.games")
                .group(HintGroup.ANDROID)
                .type(HintType.BOOLEAN)
                .def("false")
                .platform("android"));

        h.add(new Hint("android.playService.gcm")
                .group(HintGroup.ANDROID)
                .type(HintType.STRING)
                .platform("android"));

        h.add(new Hint("android.playService.identity")
                .group(HintGroup.ANDROID)
                .type(HintType.BOOLEAN)
                .def("false")
                .platform("android"));

        h.add(new Hint("android.playService.indexing")
                .group(HintGroup.ANDROID)
                .type(HintType.BOOLEAN)
                .def("false")
                .platform("android"));

        h.add(new Hint("android.playService.location")
                .group(HintGroup.ANDROID)
                .type(HintType.STRING)
                .platform("android"));

        h.add(new Hint("android.playService.maps")
                .group(HintGroup.ANDROID)
                .type(HintType.STRING)
                .platform("android"));

        h.add(new Hint("android.playService.nearby")
                .group(HintGroup.ANDROID)
                .type(HintType.BOOLEAN)
                .def("false")
                .platform("android"));

        h.add(new Hint("android.playService.panorama")
                .group(HintGroup.ANDROID)
                .type(HintType.BOOLEAN)
                .def("false")
                .platform("android"));

        h.add(new Hint("android.playService.plus")
                .group(HintGroup.ANDROID)
                .type(HintType.BOOLEAN)
                .def("false")
                .platform("android"));

        h.add(new Hint("android.playService.safetynet")
                .group(HintGroup.ANDROID)
                .type(HintType.BOOLEAN)
                .def("false")
                .platform("android"));

        h.add(new Hint("android.playService.vision")
                .group(HintGroup.ANDROID)
                .type(HintType.BOOLEAN)
                .def("false")
                .platform("android"));

        h.add(new Hint("android.playService.wallet")
                .group(HintGroup.ANDROID)
                .type(HintType.BOOLEAN)
                .def("false")
                .platform("android"));

        h.add(new Hint("android.playService.wearable")
                .group(HintGroup.ANDROID)
                .type(HintType.BOOLEAN)
                .def("false")
                .platform("android"));

        h.add(new Hint("android.playServicesVersion")
                .group(HintGroup.ANDROID)
                .type(HintType.STRING)
                .platform("android")
                .doc("The version number of play services to build against. Experimental. **Use with caution** "
                        + "as building against versions other than the server default may introduce "
                        + "incompatibilities with some Codename One APIs."));

        h.add(new Hint("android.proguardKeepOverride")
                .group(HintGroup.ANDROID)
                .type(HintType.STRING)
                .def("Exceptions, InnerClasses, Signature, Deprecated, SourceFile, LineNumberTable, *Annotation*, EnclosingMethod")
                .platform("android"));

        h.add(new Hint("android.dontOptimize")
                .group(HintGroup.ANDROID)
                .type(HintType.BOOLEAN)
                .def("false")
                .platform("android")
                .doc("true/false (defaults to `false`). Release builds let R8 optimize the code as well as "
                        + "shrink and obfuscate it, which Google Play requires of apps with more than 10 MB of "
                        + "DEX code. Set to `true` to pass `-dontoptimize` to R8 again, if an optimized build "
                        + "misbehaves and you need to rule the optimizer out."));

        h.add(new Hint("android.pushSound")
                .group(HintGroup.ANDROID)
                .type(HintType.STRING)
                .platform("android"));

        h.add(new Hint("android.pushVibratePattern")
                .group(HintGroup.ANDROID)
                .type(HintType.STRING)
                .platform("android")
                .doc("Comma delimited long values to describe the push pattern of vibrate used for the "
                        + "`setVibrate` native method"));

        h.add(new Hint("android.removeBasePermissions")
                .group(HintGroup.ANDROID)
                .type(HintType.BOOLEAN)
                .def("false")
                .platform("android")
                .doc("Boolean true/false defaults to false. Disables the built-in permissions specifically "
                        + "`INTERNET` permission (that is, no networking...)"));

        h.add(new Hint("android.requestReadMediaPermissions")
                .group(HintGroup.ANDROID)
                .type(HintType.BOOLEAN)
                .def("false")
                .platform("android")
                .doc("Boolean true/false defaults to false. Declares `READ_MEDIA_IMAGES`, `READ_MEDIA_VIDEO` "
                        + "and `READ_MEDIA_AUDIO` on API 33 and above even when the build detected no media "
                        + "playback. `READ_MEDIA_IMAGES` is only ever added by this hint")
                .risk(false, "true",
                        "Asks for the whole photo and video library. Play allows that only when it is the "
                        + "application's core purpose; Display.openGallery uses the system picker and needs none of it."));

        h.add(new Hint("android.rootCheck")
                .group(HintGroup.ANDROID)
                .type(HintType.BOOLEAN)
                .def("false")
                .platform("android")
                .doc("Boolean true/false defaults to false. Indicates whether the app should check for root "
                        + "access on the device. If root access is detected, the app will exit."));

        h.add(new Hint("android.rootbeerVersion")
                .group(HintGroup.ANDROID)
                .type(HintType.VERSION)
                .def("0.1.2")
                .platform("android"));

        h.add(new Hint("android.shareFilter")
                .group(HintGroup.ANDROID)
                .type(HintType.STRING)
                .platform("android"));

        h.add(new Hint("android.sharedUserId")
                .group(HintGroup.ANDROID)
                .type(HintType.STRING)
                .platform("android")
                .doc("Allows adding a manifest attribute for the sharedUserId option"));

        h.add(new Hint("android.sharedUserLabel")
                .group(HintGroup.ANDROID)
                .type(HintType.STRING)
                .platform("android")
                .doc("Allows adding a manifest attribute for the sharedUserLabel option"));

        h.add(new Hint("android.shrinkResources")
                .group(HintGroup.ANDROID)
                .type(HintType.BOOLEAN)
                .def("false")
                .platform("android")
                .doc("Boolean true/false defaults to false. Used only in conjunction with "
                        + "android.enableProguard. Strips out unused resources to reduce apk size. Since 7.0"));

        h.add(new Hint("android.smallScreens")
                .group(HintGroup.ANDROID)
                .type(HintType.BOOLEAN)
                .def("true")
                .platform("android")
                .doc("Boolean true/false defaults to true. Corresponds to the `android:smallScreens` XML "
                        + "attribute and allows disabling the support for small phones"));

        h.add(new Hint("android.stack_size")
                .group(HintGroup.ANDROID)
                .type(HintType.STRING)
                .platform("android")
                .doc("Size in bytes for the Android stack thread"));

        h.add(new Hint("android.statusbar_hidden")
                .group(HintGroup.ANDROID)
                .type(HintType.BOOLEAN)
                .def("false")
                .platform("android")
                .doc("true/false defaults to false. When set to true hides the status bar on Android devices."));

        h.add(new Hint("android.store_ids")
                .group(HintGroup.ANDROID)
                .type(HintType.STRING)
                .platform("android"));

        h.add(new Hint("android.streamMode")
                .group(HintGroup.ANDROID)
                .type(HintType.STRING)
                .platform("android")
                .doc("The mode in which the volume key should behave, defaults to OS default. Allows setting "
                        + "it to `music` for music playback apps"));

        h.add(new Hint("android.stringsXml")
                .group(HintGroup.ANDROID)
                .type(HintType.STRING)
                .platform("android")
                .doc("Allows injecting more entries into the strings.xml file using a value that includes "
                        + "something like this `<string name=\"key1\">value1</string><string "
                        + "name=\"key2\">value2</string>`"));

        h.add(new Hint("android.style")
                .group(HintGroup.ANDROID)
                .type(HintType.STRING)
                .platform("android")
                .doc("Allows injecting more data into the `styles.xml` file right before the closing resources "
                        + "tag"));

        h.add(new Hint("android.supportScreens")
                .group(HintGroup.ANDROID)
                .type(HintType.STRING)
                .platform("android"));

        h.add(new Hint("android.supportv4Dep")
                .group(HintGroup.ANDROID)
                .type(HintType.STRING_LIST)
                .separator("\n")
                .platform("android"));

        h.add(new Hint("android.surfaces.complicationUpdateSeconds")
                .group(HintGroup.ANDROID)
                .type(HintType.INT)
                .def("0")
                .platform("android")
                .doc("`UPDATE_PERIOD_SECONDS` on the generated complication service. Zero, the default, means "
                        + "the system never polls on a timer and the complication updates only when the app "
                        + "pushes new data."));

        h.add(new Hint("android.surfaces.exactAlarms")
                .group(HintGroup.ANDROID)
                .type(HintType.BOOLEAN)
                .def("false")
                .platform("android")
                .risk(false, "true",
                        "Declares SCHEDULE_EXACT_ALARM. Android 14 grants it to no new install: the user has to allow it "
                        + "in the system settings, and the widget uses inexact alarms until then."));

        h.add(new Hint("android.tapjackingGuard")
                .group(HintGroup.ANDROID)
                .type(HintType.BOOLEAN)
                .def("false")
                .platform("android")
                .doc("Boolean true/false defaults to false. Switches on tapjacking / screen-overlay protection "
                        + "at launch, so touches that arrive while another app's window covers this one are "
                        + "detected and dropped. See the security chapter."));

        h.add(new Hint("android.tapjackingGuard.hideOverlays")
                .group(HintGroup.ANDROID)
                .type(HintType.BOOLEAN)
                .def("true")
                .platform("android")
                .doc("Boolean true/false defaults to true. Also asks Android 12+ to hide overlay windows drawn "
                        + "over the app, which is the only mitigation that covers native peer components, and "
                        + "declares the `HIDE_OVERLAY_WINDOWS` permission it requires. Only relevant if "
                        + "`android.tapjackingGuard=true`."));

        h.add(new Hint("android.tapjackingGuard.mode")
                .group(HintGroup.ANDROID)
                .type(HintType.STRING)
                .def("block")
                .platform("android")
                .doc("`block` (default), `strict`, `report` or `off`. `block` drops gestures that start on a "
                        + "fully obscured window, `report` only observes, `strict` also drops touches where only "
                        + "part of the window is covered (which benign system UI can trigger). Only relevant if "
                        + "`android.tapjackingGuard=true`."));

        h.add(new Hint("android.textureView")
                .group(HintGroup.ANDROID)
                .type(HintType.BOOLEAN)
                .def("false")
                .platform("android"));

        h.add(new Hint("android.theme")
                .group(HintGroup.ANDROID)
                .type(HintType.STRING)
                .def("Light")
                .platform("android")
                .doc("Light or Dark defaults to Light. On Android 4+ the default Holo theme is used to render "
                        + "the native widgets sometimes and this indicates whether holo light or holo dark is used. "
                        + "This doesn't affect the Codename One theme but that might change in the future."));

        h.add(new Hint("android.tv")
                .group(HintGroup.ANDROID)
                .type(HintType.BOOLEAN)
                .def("false")
                .platform("android")
                .doc("true/false (defaults to false). Marks the build as an Android TV / Google TV app. Adds "
                        + "the `LEANBACK_LAUNCHER` intent category to the launcher activity (so the app appears on "
                        + "the TV home screen), declares the `android.software.leanback` feature, makes "
                        + "`android.hardware.touchscreen` optional (so it installs on touchless TVs), and generates "
                        + "a 320×180 launcher banner (`@drawable/tv_banner`) from the app icon. The same APK still "
                        + "installs and runs on phones and tablets, and `CN.isTV()` returns true at runtime on a "
                        + "TV."));

        h.add(new Hint("android.unifiedPush.connectorVersion")
                .group(HintGroup.ANDROID)
                .type(HintType.STRING)
                .def("3.3.5")
                .platform("android")
                .doc("Version of the UnifiedPush connector library (org.unifiedpush.android:connector) "
                        + "added when UnifiedPush is turned on."));

        h.add(new Hint("android.unifiedPush.vapidKey")
                .group(HintGroup.ANDROID)
                .type(HintType.STRING)
                .platform("android")
                .doc("Turns on UnifiedPush for an app that uses PushClient, so it receives push on "
                        + "devices without Google Play services (GrapheneOS, LineageOS, /e/OS) through "
                        + "a distributor such as ntfy. The value is the public key of the app's web push "
                        + "(VAPID) credential: 87 base64url characters. Firebase is still used where "
                        + "Play services is available."));

        h.add(new Hint("android.useGradle8")
                .group(HintGroup.ANDROID)
                .type(HintType.STRING)
                .platform("android"));

        // Two builders read this hint and they differ on purpose. The Maven plugin's local
        // AndroidGradleBuilder honours an explicit 9.x exactly (downloaded into its own managed
        // home). The build cloud's AndroidGradleBuilder lives in the separate BuildDaemon
        // repository, whose hosts carry exactly one provisioned Gradle 9; its gradle9Requested()
        // maps every accepted 9.x onto that one. Nothing in this repository shows the second
        // half, which is why the doc spells out both.
        h.add(new Hint("android.gradleVersion")
                .group(HintGroup.ANDROID)
                .type(HintType.STRING)
                .platform("android")
                .doc("Selects the Gradle the Android build runs. Unset, the build uses Gradle 9.8.0 with "
                        + "Android Gradle plugin 9.4.1 when it can, and otherwise stays on the Gradle 8 "
                        + "toolchain and says why in the build log: it stays there when `android.topDependency`, "
                        + "`android.xgradle` or `android.gradlePlugin` adds a Gradle plugin other than "
                        + "google-services (or one in a form the build can't read), applies `kotlin-android`, pins "
                        + "google-services below 4.4, sets a non-numeric `maxSdkVersion` on `<uses-sdk>`, "
                        + "uses Huawei push, turns off `android.useGradle8`, or sets `android.forceJava8Builder`. `8` keeps a build on Gradle "
                        + "8 regardless. `9` asks for Gradle 9 explicitly, and fails the build with the "
                        + "reason where an unset value would have fallen back. An explicit 9.x release of "
                        + "9.6.0 or newer (the oldest Gradle that plugin runs on) is also accepted, with a "
                        + "difference between where the build runs: a local build (`android-source`, or "
                        + "Gradle on your machine) downloads and uses exactly that release, while the "
                        + "Codename One build cloud has one Gradle 9 installed and builds every accepted "
                        + "9.x value with its Gradle 9.8.0. Older 9.x releases and Gradle 10 are refused. "
                        + "On Gradle 9, Kotlin sources are compiled by the plugin's built-in Kotlin."));

        h.add(new Hint("android.versionCode")
                .group(HintGroup.ANDROID)
                .type(HintType.STRING)
                .platform("android")
                .doc("Allows overriding the auto generated version number with a custom internal version "
                        + "number specifically used for the XML attribute `android:versionCode`"));

        h.add(new Hint("android.watchModule")
                .group(HintGroup.ANDROID)
                .type(HintType.BOOLEAN)
                .def("true")
                .platform("android")
                .doc("Boolean true/false defaults to true. Set to false to build the phone app alone in a "
                        + "companion build: the wearable link stays, no watch module is generated, and the "
                        + "phone output matches what it was before the watch app existed."));

        h.add(new Hint("android.watchVersionCode")
                .group(HintGroup.ANDROID)
                .type(HintType.INT)
                .platform("android")
                .doc("The wear module's version code, stated outright. Play requires it to be higher than the "
                        + "phone's, so a value other than a whole number above `android.versionCode` fails the "
                        + "build rather than being replaced without a word. Leave it unset to derive the value "
                        + "from `android.watchVersionCodeOffset`."));

        h.add(new Hint("android.watchVersionCodeOffset")
                .group(HintGroup.ANDROID)
                .type(HintType.INT)
                .def("100000000")
                .platform("android")
                .doc("How far above the phone's version code the wear module's sits when "
                        + "`android.watchVersionCode` is unset. The default leaves room for the phone app to "
                        + "keep incrementing without ever catching up."));

        h.add(new Hint("android.wear")
                .group(HintGroup.ANDROID)
                .type(HintType.BOOLEAN)
                .def("false")
                .platform("android"));

        h.add(new Hint("android.wear.complicationsVersion")
                .group(HintGroup.ANDROID)
                .type(HintType.STRING)
                .def("1.2.1")
                .platform("android")
                .doc("Version of `androidx.wear.watchface:watchface-complications-data-source` added to the "
                        + "wear module. Kept out of `android.gradleDependencies` because that hint feeds the "
                        + "phone module too, and these libraries declare minSdk 26."));

        h.add(new Hint("android.cn1NativesRepository")
                .group(HintGroup.ANDROID)
                .type(HintType.STRING)
                .def("https://repo.codenameone.com/maven2")
                .platform("android")
                .doc("Maven repository the builder fetches the on-device AI natives (`com.codenameone.natives`, whisper.cpp and llama.cpp) from, when the app uses them. Defaults to the Codename One repository; a `file:` URL tests a local `scripts/ai-natives/build.sh` output."));

        h.add(new Hint("android.wear.guavaVersion")
                .group(HintGroup.ANDROID)
                .type(HintType.STRING)
                .def("31.1-android")
                .platform("android")
                .doc("Version of `com.google.guava:guava` added to the wear module alongside the tiles and "
                        + "complications libraries, which need it at runtime."));

        h.add(new Hint("android.wear.protoLayoutVersion")
                .group(HintGroup.ANDROID)
                .type(HintType.STRING)
                .def("1.2.1")
                .platform("android")
                .doc("Version of the `androidx.wear.protolayout` libraries the generated tile service builds "
                        + "its layout with."));

        h.add(new Hint("android.wear.tilesVersion")
                .group(HintGroup.ANDROID)
                .type(HintType.STRING)
                .def("1.4.1")
                .platform("android")
                .doc("Version of `androidx.wear.tiles` added to the wear module when the app declares a tile."));

        h.add(new Hint("android.wear.standalone")
                .group(HintGroup.ANDROID)
                .type(HintType.STRING)
                .platform("android"));

        h.add(new Hint("android.web_loading_hidden")
                .group(HintGroup.ANDROID)
                .type(HintType.BOOLEAN)
                .def("false")
                .platform("android")
                .doc("true/false defaults to false - set to true to hide the progress indicator that appears "
                        + "when loading a web page on Android."));

        h.add(new Hint("android.windowVersion")
                .group(HintGroup.ANDROID)
                .type(HintType.VERSION)
                .def("1.3.0")
                .platform("android"));

        h.add(new Hint("android.xactivity")
                .group(HintGroup.ANDROID)
                .type(HintType.XML)
                .separator("")
                .platform("android")
                .doc("Allows injecting more attributes into the `activity` tag in the Android XML"));

        h.add(new Hint("android.xapplication_attr")
                .group(HintGroup.ANDROID)
                .type(HintType.XML)
                .separator(" ")
                .platform("android")
                .doc("Allows injecting more attributes into the `application`` tag in the Android XML")
                .risk(true, ".*android\\\\?:debuggable\\s*\\\\?=\\s*\\\\?[\"\']true.*",
                        "The application is debuggable, so anyone with a cable can read its memory and data, and "
                        + "Play refuses the upload. Remove android:debuggable."));

        h.add(new Hint("android.xgradle_default_config")
                .group(HintGroup.ANDROID)
                .type(HintType.STRING_LIST)
                .separator("\n")
                .platform("android"));

        h.add(new Hint("android.xintent_filter")
                .group(HintGroup.ANDROID)
                .type(HintType.XML)
                .separator("")
                .platform("android")
                .doc("Allows adding an intent filter to the main android activity"));

        h.add(new Hint("android.invite.appLinks")
                .group(HintGroup.ANDROID)
                .type(HintType.BOOLEAN)
                .def("true")
                .platform("android")
                .doc("Whether the build injects the `android:autoVerify` intent filter for the "
                        + "invite link domain into the main activity. Set it to `false` only when "
                        + "declaring the filter yourself through `android.xintent_filter`; with no "
                        + "filter at all an invite link opens the browser instead of the app."));

        h.add(new Hint("android.invite.signingFingerprint")
                .group(HintGroup.ANDROID)
                .type(HintType.STRING_LIST)
                .separator(",")
                .platform("android")
                .doc("Comma separated SHA-256 signing certificate fingerprints, in colon separated "
                        + "hex, enrolled in the shared `assetlinks.json` alongside the one derived "
                        + "from the build's keystore. Apps distributed through Play App Signing "
                        + "must add the app signing certificate fingerprint from the Play Console "
                        + "here: Google re-signs the app, so the upload key the build holds isn't "
                        + "the certificate Android verifies against. Without it, App Links "
                        + "verification fails on every Play install and nothing reports an "
                        + "error."));

        h.add(new Hint("android.xlargeScreens")
                .group(HintGroup.ANDROID)
                .type(HintType.BOOLEAN)
                .def("true")
                .platform("android"));

        h.add(new Hint("android.xlayout_attr")
                .group(HintGroup.ANDROID)
                .type(HintType.STRING)
                .platform("android"));

        h.add(new Hint("android.xmanifest")
                .group(HintGroup.ANDROID)
                .type(HintType.XML)
                .separator("")
                .platform("android"));

    }
}
