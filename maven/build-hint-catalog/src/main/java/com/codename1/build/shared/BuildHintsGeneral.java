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
 * Hints with no platform prefix, plus hardening and on-device debugging.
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
final class BuildHintsGeneral {

    private BuildHintsGeneral() {
    }

    static void register(List<Hint> h) {
        h.add(new Hint("call.video")
                .group(HintGroup.GENERAL)
                .type(HintType.BOOLEAN)
                .def("false")
                .platform("general")
                .doc("Whether video calls are offered, on both platforms. `ios.call.video` and "
                        + "`android.call.video` override it per platform."));

        h.add(new Hint("settings.debug")
                .group(HintGroup.GENERAL)
                .type(HintType.STRING)
                .def("")
                .platform("general")
                .doc("How the debug settings declared with `@Preference(visibility = "
                        + "SettingVisibility.DEBUG)` reach the build. `strip` leaves them out of the "
                        + "generated code, for a release that must not contain them; `unlocked` shows "
                        + "them from the first launch, for a tester build. Unset, they're revealed "
                        + "the way `com.codename1.settings.DebugUnlock` says."));

        h.add(new Hint("spellcheck.languages")
                .group(HintGroup.GENERAL)
                .type(HintType.STRING_LIST)
                .separator(",")
                .def("en_US")
                .platform("general")
                .doc("The languages whose Hunspell dictionaries the build adds to an application "
                        + "that uses `com.codename1.spellcheck.SpellChecker`, comma separated. "
                        + "Bundled: `en_US`, `en_CA`, `en_AU`. Read them with "
                        + "`SpellChecker.forLanguage`."));

        h.add(new Hint("spellcheck.dictionaries")
                .group(HintGroup.GENERAL)
                .type(HintType.BOOLEAN)
                .def("true")
                .platform("general")
                .doc("Set to `false` to add no dictionary to an application that uses "
                        + "`SpellChecker`, for one that supplies its own to `SpellChecker.create`."));

        h.add(new Hint("commerce.cloud.enabled")
                .group(HintGroup.GENERAL)
                .type(HintType.BOOLEAN)
                .def("true")
                .platform("general")
                .doc("Whether `CommerceManager` asks the Codename One Commerce service for "
                        + "entitlements. Set it to `false` to keep every decision on the device, "
                        + "from the store's own receipts."));

        h.add(new Hint("commerce.cloud.endpoint")
                .group(HintGroup.GENERAL)
                .type(HintType.STRING)
                .platform("general")
                .doc("The base url of the Commerce service `CommerceManager` talks to, for a "
                        + "self-hosted or staging service, for example "
                        + "`+https://commerce.example.com/api/v2/commerce+`. Must be an `http` "
                        + "or `https` url; a build with any other value fails."));

        h.add(new Hint("commerce.cloud.publicKey")
                .group(HintGroup.GENERAL)
                .type(HintType.STRING)
                .platform("general")
                .doc("The base64 encoded Ed25519 public key that Commerce responses are "
                        + "verified against. Set it together with `commerce.cloud.endpoint` when "
                        + "the service signs with its own key; a response that fails the check "
                        + "is ignored and the app falls back to the store's receipts."));

        h.add(new Hint("appProperties")
                .group(HintGroup.GENERAL)
                .type(HintType.STRING)
                .platform("general")
                .doc("A comma separated list of build hint names the builders copy into the "
                        + "application's properties, read at run time with "
                        + "`CN.getProperty(name, default)`, for example "
                        + "`google.clientId,microsoft.clientId`. Only listed hints "
                        + "are copied. Never list a password or a secret key: whoever has the "
                        + "application can read it. A listed hint the build leaves unset is skipped, and a name "
                        + "with anything but letters, digits, `.`, `_` or `-` fails the build."));

        h.add(new Hint("invite.domain")
                .group(HintGroup.GENERAL)
                .type(HintType.STRING)
                .def("cloud.codenameone.com")
                .platform("general")
                .doc("The host that serves Codename One invite links "
                        + "(`+https://<host>/i/<slug>/<code>+`). Changing it points the generated "
                        + "Android App Link intent filter and the iOS associated domain at a "
                        + "different link service; the matching `apple-app-site-association` and "
                        + "`assetlinks.json` must be served from that host. `cn1.co` shares short "
                        + "links, `+https://cn1.co/<slug>/<code>+`, and needs `invite.slug`; on iOS "
                        + "register the App Clip experience for `+https://cn1.co/<slug>/+` first."));

        h.add(new Hint("invite.slug")
                .group(HintGroup.GENERAL)
                .type(HintType.STRING)
                .platform("general")
                .doc("This app's path segment in its invite links "
                        + "(`+https://<host>/i/<slug>/<code>+`), shown in the invite settings of "
                        + "the build console. Set it so the generated Android App Link filter "
                        + "matches only this app's own links. The link domain is shared by every "
                        + "invite-enabled app, so when this is unset the filter matches every "
                        + "invite link on the domain and a device with two such apps installed "
                        + "may show a chooser or open the other one."));

        h.add(new Hint("install.slug")
                .group(HintGroup.GENERAL)
                .type(HintType.STRING)
                .platform("general")
                .doc("The name in the app's install link, `+https://cn1.co/<slug>+`: lower-case "
                        + "letters, digits and dashes. Left out, an app with invites uses its "
                        + "invite slug and any other is named after the app. A link can be renamed for a "
                        + "day after it's created."));

        h.add(new Hint("install.appstore")
                .group(HintGroup.GENERAL)
                .type(HintType.STRING)
                .platform("general")
                .doc("The `https` address of the app's App Store page, offered by the app's install link. "
                        + "A release build sends it."));

        h.add(new Hint("install.testflight")
                .group(HintGroup.GENERAL)
                .type(HintType.STRING)
                .platform("general")
                .doc("The `https` address of the app's public TestFlight link, offered by the app's install link. "
                        + "A release build sends it."));

        h.add(new Hint("install.ios.beta")
                .group(HintGroup.GENERAL)
                .type(HintType.STRING)
                .platform("general")
                .doc("The `https` address of your own signup page for the iOS beta, offered by the app's install link. "
                        + "A release build sends it."));

        h.add(new Hint("install.play")
                .group(HintGroup.GENERAL)
                .type(HintType.STRING)
                .platform("general")
                .doc("The `https` address of the app's Google Play page, offered by the app's install link. "
                        + "A release build sends it."));

        h.add(new Hint("install.huawei")
                .group(HintGroup.GENERAL)
                .type(HintType.STRING)
                .platform("general")
                .doc("The `https` address of the app's Huawei AppGallery page, offered by the app's install link. "
                        + "A release build sends it."));

        h.add(new Hint("install.samsung")
                .group(HintGroup.GENERAL)
                .type(HintType.STRING)
                .platform("general")
                .doc("The `https` address of the app's Samsung Galaxy Store page, offered by the app's install link. "
                        + "A release build sends it."));

        h.add(new Hint("install.amazon")
                .group(HintGroup.GENERAL)
                .type(HintType.STRING)
                .platform("general")
                .doc("The `https` address of the app's Amazon Appstore page, offered by the app's install link. "
                        + "A release build sends it."));

        h.add(new Hint("install.xiaomi")
                .group(HintGroup.GENERAL)
                .type(HintType.STRING)
                .platform("general")
                .doc("The `https` address of the app's Xiaomi GetApps page, offered by the app's install link. "
                        + "A release build sends it."));

        h.add(new Hint("install.rustore")
                .group(HintGroup.GENERAL)
                .type(HintType.STRING)
                .platform("general")
                .doc("The `https` address of the app's RuStore page, offered by the app's install link. "
                        + "A release build sends it."));

        h.add(new Hint("install.onestore")
                .group(HintGroup.GENERAL)
                .type(HintType.STRING)
                .platform("general")
                .doc("The `https` address of the app's ONE Store page, offered by the app's install link. "
                        + "A release build sends it."));

        h.add(new Hint("install.fdroid")
                .group(HintGroup.GENERAL)
                .type(HintType.STRING)
                .platform("general")
                .doc("The `https` address of the app's F-Droid page, offered by the app's install link. "
                        + "A release build sends it."));

        h.add(new Hint("install.android.beta")
                .group(HintGroup.GENERAL)
                .type(HintType.STRING)
                .platform("general")
                .doc("The `https` address of your own signup page for the Android beta, offered by the app's install link. "
                        + "A release build sends it."));

        h.add(new Hint("install.apk")
                .group(HintGroup.GENERAL)
                .type(HintType.STRING)
                .platform("general")
                .doc("The `https` address of an APK you host, offered by the app's install link. "
                        + "A release build sends it."));

        h.add(new Hint("install.msstore")
                .group(HintGroup.GENERAL)
                .type(HintType.STRING)
                .platform("general")
                .doc("The `https` address of the app's Microsoft Store page, offered by the app's install link. "
                        + "A release build sends it."));

        h.add(new Hint("install.windows")
                .group(HintGroup.GENERAL)
                .type(HintType.STRING)
                .platform("general")
                .doc("The `https` address of a Windows download you host, offered by the app's install link. "
                        + "A release build sends it."));

        h.add(new Hint("install.macappstore")
                .group(HintGroup.GENERAL)
                .type(HintType.STRING)
                .platform("general")
                .doc("The `https` address of the app's Mac App Store page, offered by the app's install link. "
                        + "A release build sends it."));

        h.add(new Hint("install.mac")
                .group(HintGroup.GENERAL)
                .type(HintType.STRING)
                .platform("general")
                .doc("The `https` address of a Mac download you host, offered by the app's install link. "
                        + "A release build sends it."));

        h.add(new Hint("install.flathub")
                .group(HintGroup.GENERAL)
                .type(HintType.STRING)
                .platform("general")
                .doc("The `https` address of the app's Flathub page, offered by the app's install link. "
                        + "A release build sends it."));

        h.add(new Hint("install.snap")
                .group(HintGroup.GENERAL)
                .type(HintType.STRING)
                .platform("general")
                .doc("The `https` address of the app's Snap Store page, offered by the app's install link. "
                        + "A release build sends it."));

        h.add(new Hint("install.linux")
                .group(HintGroup.GENERAL)
                .type(HintType.STRING)
                .platform("general")
                .doc("The `https` address of a Linux download you host, offered by the app's install link. "
                        + "A release build sends it."));

        h.add(new Hint("install.web")
                .group(HintGroup.GENERAL)
                .type(HintType.STRING)
                .platform("general")
                .doc("The `https` address of the version of the app that runs in the browser, offered by the app's install link. "
                        + "A release build sends it."));

        h.add(new Hint("KeepScreenOn")
                .group(HintGroup.GENERAL)
                .type(HintType.BOOLEAN)
                .def("false")
                .platform("general"));

        h.add(new Hint("androidx.appcompat.version")
                .group(HintGroup.GENERAL)
                .type(HintType.STRING)
                .platform("general"));

        h.add(new Hint("build.incSources")
                .group(HintGroup.GENERAL)
                .type(HintType.STRING)
                .platform("general"));

        h.add(new Hint("build.testReporter")
                .group(HintGroup.GENERAL)
                .type(HintType.STRING)
                .platform("general"));

        h.add(new Hint("build.unitTest")
                .group(HintGroup.GENERAL)
                .type(HintType.STRING)
                .platform("general"));

        h.add(new Hint("cn1.androidTheme")
                .aliasOf("and.themeMode")
                .deprecated("Use and.themeMode, or @Android(themeMode = ...).")
                .group(HintGroup.GENERAL)
                .type(HintType.STRING)
                .platform("general")
                .doc("Deprecated alias for and.themeMode (AndroidGradleBuilder.java:4097). "
                        + "Both names configure one setting, so declaring this alongside "
                        + "@Android(themeMode) is a conflict."));

        h.add(new Hint("cn1.buildKey")
                .group(HintGroup.GENERAL)
                .type(HintType.STRING)
                .platform("general"));

        h.add(new Hint("cn1.entitled")
                .group(HintGroup.GENERAL)
                .type(HintType.BOOLEAN)
                .def("true")
                .platform("general"));

        h.add(new Hint("cn1.harden.forceOff")
                .group(HintGroup.GENERAL)
                .type(HintType.STRING)
                .platform("general"));

        h.add(new Hint("cn1.hardenLevel")
                .group(HintGroup.GENERAL)
                .type(HintType.STRING)
                .def("off")
                .platform("general"));

        h.add(new Hint("cn1.hardened")
                .group(HintGroup.GENERAL)
                .type(HintType.BOOLEAN)
                .def("false")
                .platform("general"));

        h.add(new Hint("cn1.hardening.libraryJars")
                .group(HintGroup.GENERAL)
                .type(HintType.STRING)
                .platform("general"));

        h.add(new Hint("cn1.mappingId")
                .group(HintGroup.GENERAL)
                .type(HintType.STRING)
                .platform("general"));

        h.add(new Hint("cn1.nativeTheme")
                .aliasOf("nativeTheme")
                .deprecated("Use nativeTheme, or @Build(nativeTheme = ...).")
                .group(HintGroup.GENERAL)
                .type(HintType.STRING)
                .platform("general")
                .doc("Deprecated alias for nativeTheme (AndroidGradleBuilder.java:4099, "
                        + "IPhoneBuilder.java:947). Both names configure one setting, so "
                        + "declaring this alongside @Build(nativeTheme) is a conflict."));

        h.add(new Hint("modernDefaults")
                .group(HintGroup.GENERAL)
                .type(HintType.BOOLEAN)
                .def("false")
                .platform("general")
                .doc("Defaults that would change how an existing application behaves. A change "
                        + "to a component is laid out before the next paint without a call to "
                        + "revalidate(), showBack() on the form that's showing goes back to "
                        + "the form it was opened from, an error status reaches the callback "
                        + "of Rest.fetchAsString() and fetchAsBytes() instead of a dialog, and "
                        + "the message of a Validator stays under its field. New "
                        + "projects set it to true."));

        h.add(new Hint("db.legacy")
                .group(HintGroup.GENERAL)
                .type(HintType.STRING)
                .platform("general"));

        h.add(new Hint("delayPushCompletion")
                .group(HintGroup.GENERAL)
                .type(HintType.BOOLEAN)
                .def("false")
                .platform("general"));

        // NO default, whatever the literal at the call site says. Both builders
        // decide whether Facebook support is in the app at all by asking whether
        // this hint is null, so the 706695982682332 further down is a fallback
        // reached only once the feature is already on -- never a value the build
        // uses by default. Recording it made Add enable Facebook integration
        // against an unrelated shared app ID the moment the row was clicked.

        h.add(new Hint("facebook.clientToken")
                .group(HintGroup.GENERAL)
                .type(HintType.SECRET)
                .platform("general")
                .doc("The client token for an app that requires native Facebook login integration, this is "
                        + "required if the facebook.appId is set."));

        h.add(new Hint("google.adUnitId")
                .group(HintGroup.GENERAL)
                .type(HintType.STRING)
                .platform("general")
                .doc("Allows integrating Admob/Google Play ads into the application see "
                        + "link:https://www.codenameone.com/blog/adding-google-play-ads.html[this]"));

        h.add(new Hint("gradleDependencies")
                .group(HintGroup.GENERAL)
                .type(HintType.STRING_LIST)
                .separator("\n")
                .platform("general"));

        h.add(new Hint("harden.ios.enabled")
                .group(HintGroup.HARDENING)
                .type(HintType.BOOLEAN)
                .def("true")
                .platform("general"));

        h.add(new Hint("harden.mac.enabled")
                .group(HintGroup.HARDENING)
                .type(HintType.BOOLEAN)
                .def("true")
                .platform("general"));

        h.add(new Hint("harden.tv.enabled")
                .group(HintGroup.HARDENING)
                .type(HintType.BOOLEAN)
                .def("true")
                .platform("general"));

        h.add(new Hint("harden.watch.enabled")
                .group(HintGroup.HARDENING)
                .type(HintType.BOOLEAN)
                .def("true")
                .platform("general"));

        h.add(new Hint("java.version")
                .group(HintGroup.GENERAL)
                .type(HintType.INT)
                .def("8")
                .platform("general")
                .doc("Valid values include 5 or 8. Indicates the JVM version that should be used for server "
                        + "compilation, this is defined by default for newly created apps based on the Java 8 mode "
                        + "selection"));

        h.add(new Hint("maps.provider")
                .group(HintGroup.GENERAL)
                .type(HintType.STRING)
                .platform("general")
                .doc("Selects the native map provider. `android.maps.provider` and "
                        + "`ios.maps.provider` override it for one platform."));

        h.add(new Hint("nativeVerify")
                .group(HintGroup.GENERAL)
                .type(HintType.STRING)
                .platform("general")
                .doc("`strict` or `warn` turns on ParparVM's native signature check for this build; "
                        + "anything else leaves it off, which is the default. ParparVM encodes the whole "
                        + "Java signature in the C function name, so a native spelled even slightly "
                        + "differently never reaches the linker as an error: the correctly named symbol "
                        + "is simply absent, "
                        + "the dead-code pass reads that as unused, and the feature ships inert. "
                        + "`ios.nativeVerify`, `linux.nativeVerify` and `windows.nativeVerify` override "
                        + "it for one platform."));

        h.add(new Hint("requireKotlinStdlib")
                .group(HintGroup.GENERAL)
                .type(HintType.STRING)
                .platform("general"));

        h.add(new Hint("tvMain")
                .group(HintGroup.GENERAL)
                .type(HintType.STRING)
                .platform("general"));

        h.add(new Hint("vserv.allowSkipping")
                .group(HintGroup.GENERAL)
                .type(HintType.BOOLEAN)
                .def("true")
                .platform("general"));

        h.add(new Hint("vserv.category")
                .group(HintGroup.GENERAL)
                .type(HintType.INT)
                .def("29")
                .platform("general"));

        h.add(new Hint("vserv.countryCode")
                .group(HintGroup.GENERAL)
                .type(HintType.STRING)
                .def("null")
                .platform("general"));

        h.add(new Hint("vserv.locale")
                .group(HintGroup.GENERAL)
                .type(HintType.STRING)
                .def("en_US")
                .platform("general"));

        h.add(new Hint("vserv.networkCode")
                .group(HintGroup.GENERAL)
                .type(HintType.STRING)
                .def("null")
                .platform("general"));

        h.add(new Hint("vserv.scaleMode")
                .group(HintGroup.GENERAL)
                .type(HintType.BOOLEAN)
                .def("false")
                .platform("general"));

        h.add(new Hint("vserv.transition")
                .group(HintGroup.GENERAL)
                .type(HintType.INT)
                .def("300000")
                .platform("general"));

        h.add(new Hint("vserv.zone")
                .group(HintGroup.GENERAL)
                .type(HintType.STRING)
                .platform("general"));

        h.add(new Hint("python.virtualThreadStack")
                .group(HintGroup.GENERAL)
                .type(HintType.STRING)
                .def("1MB")
                .platform("general")
                .doc("The C stack each request's virtual thread gets in a Python backend: bytes, "
                        + "or a number followed by `KB` or `MB`, such as `2MB`. Raise it for a "
                        + "handler with deep recursion. `CN1_HTTP_VT_STACK` can still raise it at "
                        + "start-up; the larger of the two applies."));

        h.add(new Hint("watchMain")
                .group(HintGroup.GENERAL)
                .type(HintType.STRING)
                .platform("general"));

        h.add(new Hint("watchStandalone")
                .group(HintGroup.GENERAL)
                .type(HintType.BOOLEAN)
                .def("false")
                .platform("general"));
    }
}
