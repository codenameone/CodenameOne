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

import java.io.File;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/// Which permissions and hardware features an Android build declares.
///
/// Split from [AndroidGradleBuilder] so that something other than a build can ask:
/// [AndroidPermissions] runs these same methods, in the builder's order, for the App Advisor.
/// A permission added to the builder anywhere else is one the advisor cannot see, so a new one
/// belongs here. The state is what the class scan found; the builder reads most of it again to
/// decide what sources and services to generate.
abstract class AndroidPermissionDecisions extends Executor {
    /// Why each entry is declared; only recorded, never read by a build.
    final PermissionTrace trace = new PermissionTrace();

    String xPermissions;
    // SunmiPrinter binds the printer service of a Sunmi device by package; from
    // API 30 that package is invisible unless <queries> names it.
    boolean sunmiPrinter = false;
    String playFlag;
    boolean capturePermission;
    boolean usesBiometrics;
    boolean usesNfc;
    boolean usesNfcHce;
    boolean usesForegroundService;
    boolean usesSharedContent;
    // Set when the app references com.codename1.car.* (Google Android Auto support). Gates the
    // androidx.car.app gradle dependency, the CarAppService manifest entry and the injected glue.
    boolean usesCar;
    // Set when the app references com.codename1.surfaces.* (home-screen widgets / live
    // activities). Gates the surfaces.json parse, the per-kind widget provider codegen, the
    // pre-baked layout resources and the manifest receivers/trampoline activity.
    boolean usesSurfaces;
    // Set when the app references com.codename1.documents. Gates the DocumentsProvider
    // manifest entry, which is the whole of the Android lowering -- unlike Apple there is no
    // extension and no app group, the provider runs in this app's own process.
    boolean usesDocuments;
    /// True when the app references com.codename1.intents. Gates the shortcut resources, the
    /// trampoline activity and the headless service, so an app that exposes nothing to the
    /// launcher carries none of them.
    boolean usesIntents;
    // Set when the app references com.codename1.wearable.* (the phone-to-watch link). Gates the
    // play-services-wearable dependency, the WearableListenerService manifest entry and the
    // injected Data Layer glue.
    boolean usesWearable;
    boolean usesOidc;
    boolean usesAppleSignIn;
    boolean usesWebauthn;
    boolean usesAppReview;
    boolean usesAppUpdates;
    boolean usesGoogleCast;
    boolean usesPlatformPay;
    boolean usesPictureInPicture;
    boolean vibratePermission;
    boolean smsPermission;
    boolean gpsPermission;
    /// Set when the application references `com.codename1.location.LocationButton`.
    ///
    /// The system-rendered location button will not render at all without
    /// `USE_LOCATION_BUTTON` in the merged manifest, and there is no runtime way
    /// to acquire it. Detected from actual usage, so an application that never
    /// shows one does not carry the permission.
    boolean locationButtonPermission;
    /// Set when the application uses a location API that needs precise location
    /// the ordinary way, rather than through the location button.
    ///
    /// The two together decide whether `ACCESS_FINE_LOCATION` can be declared
    /// `onlyForLocationButton`: the button alone means it can, anything else
    /// means it cannot.
    boolean otherLocationUse;
    /// Whether a feature of this builder's own -- Bluetooth scanning, Wi-Fi,
    /// Nearby -- declared ACCESS_FINE_LOCATION for itself.
    boolean featureNeedsOrdinaryFineLocation;
    boolean pushPermission;
    int pushVersion;
    boolean foregroundServicePermission;
    boolean contactsReadPermission;
    boolean calendarReadPermission;
    boolean calendarWritePermission;
    boolean contactsWritePermission;
    /**
     * Which of the two contacts permissions the application actually needs.
     *
     * <p>Its own class because "referenced a class under
     * com.codename1.contacts" stopped being the answer once the contact
     * picker, which needs no permission at all, started returning
     * {@code Contact} objects from that same package.</p>
     */
    final ContactsPermissionScan contactsScan = new ContactsPermissionScan();
    boolean addRemoteControlService;
    boolean wakeLock;
    boolean recordAudio;
    boolean mediaPlaybackPermission;
    boolean phonePermission;
    boolean purchasePermissions;
    boolean accessNetworkStatePermission;
    boolean recieveBootCompletedPermission;
    boolean postNotificationsPermission;
    boolean getAccountsPermission;
    boolean credentialsPermission;
    boolean backgroundLocationPermission;
    boolean accessWifiStatePermissions;
    boolean browserBookmarksPermissions;
    boolean launcherPermissions;
    // Deeper-network connectivity flags. Set by the classpath scanner when
    // the app references com.codename1.io.wifi.* / com.codename1.io.bonjour.*
    // / com.codename1.io.usb.* / NetworkManager.addNetworkTypeListener. The
    // corresponding <uses-permission> / <uses-feature> elements are emitted
    // further down based on these flags; apps that never touch the APIs see
    // no change in their manifest.
    boolean usesWifiInfo;
    boolean usesWifiManagement;
    boolean usesWifiDirect;
    boolean usesBonjour;
    boolean usesUsbHost;
    boolean usesNetworkTypeListener;
    // First-class Bluetooth (com.codename1.bluetooth.*). The scanner sets
    // per-capability flags keyed on the permission-aligned package layout
    // (le/ = central, le/server/ = advertise, classic/ = BR/EDR) so a
    // central-only app never carries BLUETOOTH_ADVERTISE and a non-Bluetooth
    // app sees no manifest change. Injection happens through
    // BluetoothManifestFragments to keep the Android 12 nuances testable.
    boolean usesBluetooth;
    boolean usesBluetoothScan;
    boolean usesBluetoothConnect;
    boolean usesBluetoothPeripheral;
    boolean usesBluetoothClassic;
    // Health. usesHealthStore is deliberately distinct from usesHealth:
    // com.codename1.health.sensors is pure com.codename1.bluetooth.le and
    // needs no Health Connect at all, so a heart-rate-strap app must not be
    // treated as a health-data app.
    boolean usesHealth;
    boolean usesHealthStore;
    boolean usesHealthData;
    /// Whether a read-direction store call was seen. Tracked apart from
    /// [#usesHealthWrite] because Health Connect permissions are
    /// directional: an app that only reads but declares only
    /// android.health.write passed validation and shipped a manifest with
    /// no read permission, so every read failed at runtime with nothing in
    /// the build log to explain it.
    boolean usesHealthRead;
    boolean usesHealthWrite;
    boolean usesHealthWorkout;
    /// What the scan saw about health background listeners, and which of
    /// them the generated factory can actually construct.
    final HealthListenerScan healthScan = new HealthListenerScan();
    // Smart home (com.codename1.home.*). usesSmartHome gates the whole
    // feature; usesHomeCommissioning is tracked separately because on iOS it
    // costs an entire extra Xcode target, and both builders read the same
    // package split so the two agree about what an app asked for.
    boolean usesSmartHome;
    boolean usesHomeCommissioning;
    // Nearby devices (com.codename1.nearby.*). Three flags rather than one,
    // because the three packages cost three different dependency and
    // permission sets and the package prefix is the only opt-in a developer
    // performs. usesNearbyPresence is separate again: presence observation is
    // what earns the background companion permissions, and asking for those
    // without it is asking a user for background privileges with nothing to
    // show for them.
    boolean usesNearbyRanging;
    boolean usesNearbyTransport;
    boolean usesNearbyCompanion;
    boolean usesNearbyPresence;
    boolean usesCallSession;
    boolean usesCallVoip;
    boolean usesCallDirectory;
    boolean usesManagedVpn;
    /// Whether the app referenced com.codename1.vpn.tunnel.
    boolean usesCustomTunnel;
    /// Whether the app referenced the invite attribution API, and therefore
    /// needs the App Links filter that lets an invite link open it.
    boolean usesInvites;
    /// Whether the app referenced `CodenameOneAnalyticsProvider`, and therefore
    /// reads the install referrer for the install-source dimensions.
    boolean usesCn1Analytics;
    boolean playServicesLocation;
    /// `android.xpermissions` exactly as the application supplied it, before
    /// any of this builder's own fragments were added to it.
    String xPermissionsAsSupplied = "";
    boolean arSupport;
    /// Whether the app referenced com.codename1.webrtc, which keeps the
    /// org.webrtc-backed impl package (deleted otherwise). The dependency,
    /// permissions and minSdk come from the catalog entry.
    boolean webRtcSupport;
    /// Whether the app referenced com.codename1.payment.terminal.tap, which
    /// keeps the Stripe Terminal-backed impl package (deleted otherwise). The
    /// SDK dependency, permissions and minSdk come from the catalog entry.
    boolean tapToPaySupport;
    boolean visionSupport;
    boolean inferenceSupport;
    /// The app calls `LlmClient.local`; keeps `AndroidLocalLlmImpl`, whose
    /// native library the catalog's llama AAR supplies.
    boolean localLlmSupport;
    /// The app uses `SystemLlmClient`; keeps `AndroidSystemLlmImpl`, which
    /// compiles against the ML Kit GenAI artifacts the catalog adds.
    boolean systemLlmSupport;
    boolean languageSupport;
    final Set<String> includedAiAdapterSources =
            new HashSet<String>();

    private static final Pattern DECLARED = Pattern.compile(
            "<uses-(permission|feature)(?:-sdk-23)?\\s[^>]*?android:name=\"([^\"]+)\"");

    private final Set<String> tracedEntries = new LinkedHashSet<String>();
    private final Set<String> askedEntries = new LinkedHashSet<String>();

    /// The permissions and features a manifest fragment declares, as `permission NAME` and
    /// `feature NAME`.
    static List<String> declaredIn(String fragment) {
        List<String> out = new ArrayList<String>();
        if (fragment != null) {
            Matcher m = DECLARED.matcher(fragment);
            while (m.find()) {
                out.add(m.group(1) + " " + m.group(2));
            }
        }
        return out;
    }

    /// Records that whatever `fragment` declares and earlier steps did not is there for
    /// `features`, along with what they asked for and found declared already.
    ///
    /// @param features the scan flags or hints that lead here, separated by `|`; the ones that
    ///        did not turn on are left out
    void traced(String features, String fragment) {
        List<String> now = declaredIn(fragment);
        List<String> on = new ArrayList<String>();
        for (String f : features.split("\\|")) {
            if (trace.features().contains(f)) {
                on.add(f);
            }
        }
        if (on.isEmpty()) {
            on.add(features);
        }
        for (String f : on) {
            trace.step(f, tracedEntries, now);
            trace.step(f, new ArrayList<String>(), askedEntries);
        }
        askedEntries.clear();
        tracedEntries.addAll(now);
    }

    /// Records entries a build hint declared.
    private void tracedHint(String hint, String fragment) {
        trace.hinted("hint " + hint, hint);
        traced("hint " + hint, fragment);
    }

    private void hintedWhen(BuildRequest request, String hint, String value, String feature) {
        if (value.equals(request.getArg(hint, null))) {
            trace.hinted(feature, hint);
        }
    }

    private void sawContacts(String api) {
        if (!contactsReadPermission && contactsScan.readPermissionRequired()) {
            contactsReadPermission = true;
            seen("contactsReadPermission", api);
        }
        if (!contactsWritePermission && contactsScan.writePermissionRequired()) {
            contactsWritePermission = true;
            seen("contactsWritePermission", api);
        }
    }

    private void seen(String feature, String api) {
        trace.saw(feature, api);
    }

    /// The scan every permission starts from: which Codename One APIs the application refers to.
    ///
    /// @param aiAcc collects the platform feature catalog entries the application needs
    Executor.ClassScanner permissionScanner(final BuildRequest request,
            final PlatformFeatureCatalog.Accumulator aiAcc, final int targetSDKVersionInt) {
        final String playServicesValue = request.getArg("android.includeGPlayServices", null);
        return new Executor.ClassScanner() {

            @Override
            public void scanningType(String cls) {
                trace.scanning(cls);
            }

            @Override
            public void implementsInterface(String cls, String iface) {
                healthScan.implementsInterface(cls, iface);
            }

            @Override
            public void declaresEnclosedBy(String cls, String outer) {
                healthScan.declaresEnclosedBy(cls, outer);
            }

            @Override
            public void declaresPublicType(String cls) {
                healthScan.declaresPublicType(cls);
            }

            @Override
            public void declaresType(String cls, String superName,
                    boolean isConcrete) {
                healthScan.declaresType(cls, superName, isConcrete);
            }



            @Override
            public void usesClass(String cls) {
                // The catalog matches on a class reference and this callback cannot say which
                // class made one, so the SQLCipher entry is withheld here and fed from the
                // attributed scan below instead. Display references DatabaseConfig, so letting
                // it through adds both SQLCipher dependencies and takes minSdk to 23 for every
                // application -- which the later deletion of the cipher source package does
                // not undo, since the dependency and the floor are already in the gradle file.
                if (!DATABASE_CIPHER_CATALOG_CLASS.equals(cls)) {
                    aiAcc.consume(cls);
                    for (PlatformFeatureCatalog.Entry e : PlatformFeatureCatalog.matchesFor(cls)) {
                        trace.saw("catalog " + e.classPrefix(), cls);
                    }
                }
                String aiAdapter = AndroidGradleBuilder.androidAiAdapterSource(cls);
                if (aiAdapter != null) {
                    includedAiAdapterSources.add(aiAdapter);
                }
                if (aiAdapter != null
                        && cls.indexOf("com/codename1/ai/vision/") == 0) {
                    visionSupport = true;
                    seen("visionSupport", cls);
                }
                if ("com/codename1/ai/inference/InferenceSession".equals(cls)) {
                    inferenceSupport = true;
                    seen("inferenceSupport", cls);
                }
                if ("com/codename1/pos/SunmiPrinter".equals(cls)) {
                    sunmiPrinter = true;
                    seen("sunmiPrinter", cls);
                }
                if (aiAdapter != null
                        && cls.indexOf("com/codename1/ai/language/") == 0) {
                    languageSupport = true;
                    seen("languageSupport", cls);
                }
                // Deliberately not scanned here. This callback cannot say which class made
                // the reference, and the tree it walks is the application merged with the
                // framework, where Display alone carries openOrCreate(String, DatabaseConfig)
                // -- so the cipher gate would answer yes for every application ever built and
                // raise its minimum SDK to 23 for nothing. Attributed below instead.
                if (cls.indexOf("com/codename1/ar/") == 0) {
                    // Keeps the ARCore-backed impl sources (deleted for
                    // non-AR apps below) and bumps minSdk to the ARCore
                    // floor.
                    arSupport = true;
                    seen("arSupport", cls);
                }
                if (cls.indexOf("com/codename1/webrtc/") == 0) {
                    webRtcSupport = true;
                    seen("webRtcSupport", cls);
                }
                if (cls.indexOf(TAP_TO_PAY_PACKAGE) == 0) {
                    tapToPaySupport = true;
                    seen("tapToPaySupport", cls);
                }
                if (cls.indexOf("com/codename1/notifications") == 0) {
                    recieveBootCompletedPermission = true;
                    seen("recieveBootCompletedPermission", cls);
                    if (targetSDKVersionInt >= 33) {
                        postNotificationsPermission = true;
                        seen("postNotificationsPermission", cls);
                    }
                }
                if (cls.indexOf("com/codename1/capture") == 0) {
                    capturePermission = true;
                    seen("capturePermission", cls);
                }
                if (cls.indexOf("com/codename1/ads") == 0) {
                    debug("Adding phone permission because of class " + cls);
                    phonePermission = true;
                    seen("phonePermission", cls);
                }
                if (cls.indexOf("com/codename1/components/Ads") == 0) {
                    debug("Adding phone permission because of class " + cls);
                    phonePermission = true;
                    seen("phonePermission", cls);
                }
                if (cls.indexOf("com/codename1/maps") == 0 || cls.indexOf("com/codename1/location") == 0) {
                    gpsPermission = true;
                    seen("gpsPermission", cls);
                }
                // This sees cn1lib code too, so there is nothing to fold in
                // from libsDir and a scan of it would be dead weight.
                // CN1BuildMojo merges the dependency jars -- which is what a
                // cn1lib is on the Maven classpath -- into
                // jar-with-dependencies.jar via mergeJars(), and that becomes
                // dist.jar, which the builder unzips into dummyClassesDir:
                // the very tree this scan walks. A library that tracks or
                // geofences therefore reaches usesClass() here like any other
                // caller and takes the exclusive declaration away by itself.
                //
                // Review has now raised "libsDir is scanned separately, so
                // library usage is invisible" twice on this code. It is not
                // true of cn1lib Java, and the libsDir scans that do exist
                // (database, call/VPN, Nearby) are there for the native and
                // aar half, which never references com/codename1/location at
                // all and so could not affect this decision either way.
                //
                // The mirror-image claim has been raised too: that the
                // FRAMEWORK is scanned, so LocationButton.acquire()'s own
                // call to LocationManager.getLocationManager() would set
                // otherLocationUse for every application that shows a button
                // and defeat the inference entirely. It would -- if the
                // framework were there. It is not:
                // CN1BuildMojo.BUNDLE_ARTIFACT_ID_BLACKLIST holds
                // codenameone-core and java-runtime out of the merged jar,
                // and the staged userClasses.jar of an application whose
                // form holds nothing but a LocationButton contains no
                // com/codename1/location/LocationButton, no LocationManager
                // and not even com/codename1/ui/Display -- checked with
                // unzip -l, and confirmed by the outcome: that application's
                // manifest gets onlyForLocationButton, which requires
                // otherLocationUse to be false.
                if (needsOrdinaryPreciseLocation(cls)) {
                    debug("Precise location is not button-only because of class " + cls);
                    otherLocationUse = true;
                    seen("otherLocationUse", cls);
                }
                // Counting the nested classes here does NOT make this fire
                // for every application, which is the obvious reading of a
                // scan over a jar that also holds the framework:
                // LocationButton's own constructor references
                // LocationButton$1, so if every framework class were walked
                // this would be set unconditionally. It is not -- usesClass
                // reports what the application reaches, so an application
                // that never names LocationButton never scans it and never
                // reaches its nested classes either.
                //
                // Measured both ways rather than argued: a generated app
                // whose only code is a Form and a Label produces a manifest
                // with no USE_LOCATION_BUTTON and no ACCESS_FINE_LOCATION,
                // while the same app with a LocationButton on the form gets
                // both. The same reasoning is why the gpsPermission rule
                // just above can match the whole com/codename1/location
                // package without giving every Codename One application
                // location permissions.
                if (isLocationButtonClass(cls)) {
                    debug("Adding location button permission because of class " + cls);
                    locationButtonPermission = true;
                    seen("locationButtonPermission", cls);
                }
                if (cls.indexOf("com/codename1/push") > -1) {
                    pushPermission = true;
                    seen("pushPermission", cls);
                    if ("com/codename1/push/PushClient".equals(cls)) {
                        pushVersion = 3;
                    } else if (pushVersion == 0) {
                        pushVersion = 1;
                    }
                    if (targetSDKVersionInt >= 28) {
                        foregroundServicePermission = true;
                        seen("foregroundServicePermission", cls);
                    }
                }
                contactsScan.usesClass(cls);
                sawContacts(cls);
                // PlatformPay (Google Pay through play-services-wallet) shares
                // the payment package but is not in-app billing: it needs no
                // billing library, BILLING permission or android.licenseKey.
                // Without this exclusion an app that only calls PlatformPay
                // failed the build demanding a license key.
                if (cls.indexOf("com/codename1/payment") > -1
                        && !cls.startsWith("com/codename1/payment/PlatformPay")) {
                    purchasePermissions = true;
                    seen("purchasePermissions", cls);
                }
                // App review API -> pull in the Play In-App Review library
                // (see dependency injection further below). Detected from
                // actual usage so apps that never review stay lean.
                if (!usesAppReview && cls.indexOf("com/codename1/appreview") == 0) {
                    usesAppReview = true;
                    seen("usesAppReview", cls);
                }
                // AppUpdates keeps the Play in-app update provider (its
                // dependency comes from PlatformFeatureCatalog); PictureInPicture
                // adds supportsPictureInPicture to the main activity.
                if ("com/codename1/system/AppUpdates".equals(cls)) {
                    usesAppUpdates = true;
                    seen("usesAppUpdates", cls);
                }
                // GoogleCast keeps the Cast framework provider; Cast alone
                // (AirPlay on iOS) does not.
                if ("com/codename1/media/GoogleCast".equals(cls)) {
                    usesGoogleCast = true;
                    seen("usesGoogleCast", cls);
                }
                if ("com/codename1/payment/PlatformPay".equals(cls)) {
                    usesPlatformPay = true;
                    seen("usesPlatformPay", cls);
                }
                if ("com/codename1/media/PictureInPicture".equals(cls)) {
                    usesPictureInPicture = true;
                    seen("usesPictureInPicture", cls);
                }
                if (cls.indexOf("com/codename1/location/Geofence") > -1) {
                    if (!"true".equals(playServicesValue)) {
                        // If play services are not currently "blanket" enabled
                        // we will enable them here
                        debug("Adding location playservice");
                        request.putArgument("android.location.minPlayServicesVersion", "12.0.1");
                        playServicesLocation = true;
                        seen("playServicesLocation", cls);
                        playFlag = "false";
                        if (targetSDKVersionInt >= 29) {
                            backgroundLocationPermission = true;
                            seen("backgroundLocationPermission", cls);
                        }
                    }
                }

                if (cls.indexOf("com/codename1/social") > -1) {
                    credentialsPermission = true;
                    seen("credentialsPermission", cls);
                    getAccountsPermission = true;
                    seen("getAccountsPermission", cls);
                }

                if (cls.indexOf("com/codename1/security/") == 0) {
                    usesBiometrics = true;
                    seen("usesBiometrics", cls);
                }

                if (cls.indexOf("com/codename1/nfc/") == 0) {
                    usesNfc = true;
                    seen("usesNfc", cls);
                    if (cls.equals("com/codename1/nfc/HostCardEmulationService")) {
                        usesNfcHce = true;
                        seen("usesNfcHce", cls);
                    }
                }

                // Google Android Auto (com.codename1.car.*). Gated on actual usage so the
                // androidx.car.app dependency, the CarAppService and the injected glue are only
                // added for apps that build an in-car experience.
                if (cls.indexOf("com/codename1/car/") == 0) {
                    usesCar = true;
                    seen("usesCar", cls);
                }

                // External surfaces (home-screen widgets / live activities). Gated on
                // actual usage so the widget receivers, the trampoline activity and the
                // pre-baked layout resources are only added for apps that publish surfaces.
                if (!usesSurfaces && cls.indexOf("com/codename1/surfaces/") == 0) {
                    usesSurfaces = true;
                    seen("usesSurfaces", cls);
                }
                // Document provider: the app's content shown as a source in the storage
                // picker. Gated on actual usage so the provider is only declared for apps
                // that publish documents -- a declared provider that answers nothing is a
                // source the user can open and find empty.
                // Scoped to the APPLICATION's classes, not the framework's. The scanner
                // walks the tree unzipped from the submitted project (later zipped back as
                // userClasses.jar); the Codename One jar is never unpacked into it, so the
                // framework's own references between DocumentProvider, DocumentNode and the
                // bridge are not visible here and cannot switch this on by themselves. The
                // hit that does switch it on is an application class referencing the API,
                // which is the intended signal -- and the same reasoning every other feature
                // gate in this scan relies on.
                // Library-encapsulated usage is deliberately out of scope here. This reads
                // the application's own classes; a cn1lib that publishes on the app's behalf
                // is packaged separately and is not walked, which is true of every feature
                // gate in this scan rather than of this one. Rescanning library bytecode is a
                // change to that shared machinery, not to this line -- the documented route
                // for a library is android.documentProvider.enabled.
                if (!usesDocuments && cls.indexOf("com/codename1/documents/") == 0) {
                    usesDocuments = true;
                    seen("usesDocuments", cls);
                }
                if (!usesIntents && cls.indexOf("com/codename1/intents/") == 0) {
                    usesIntents = true;
                    seen("usesIntents", cls);
                }

                // Phone-to-watch link (com.codename1.wearable.*). Gated on actual usage so the
                // play-services-wearable dependency, the listener service and the injected Data
                // Layer glue are only added for apps that talk to their watch app.
                if (!usesWearable && cls.indexOf("com/codename1/wearable/") == 0) {
                    usesWearable = true;
                    seen("usesWearable", cls);
                }

                if (cls.equals("com/codename1/background/ForegroundService")) {
                    usesForegroundService = true;
                    seen("usesForegroundService", cls);
                }
                if (cls.equals("com/codename1/share/SharedContent")) {
                    usesSharedContent = true;
                    seen("usesSharedContent", cls);
                }

                // OidcClient / SystemBrowser drive sign-in through
                // androidx.browser Custom Tabs on Android. Mark usage so
                // the gradle dep gets pulled in (see further below).
                if (!usesOidc && cls.indexOf("com/codename1/io/oidc/") == 0) {
                    usesOidc = true;
                    seen("usesOidc", cls);
                }
                if (!usesAppleSignIn
                        && cls.indexOf("com/codename1/social/AppleSignIn") == 0) {
                    usesAppleSignIn = true;
                    seen("usesAppleSignIn", cls);
                }
                // WebAuthn / passkeys -- drives the OS through
                // androidx.credentials.CredentialManager. Mark so the
                // gradle dep gets injected further below.
                if (!usesWebauthn
                        && cls.indexOf("com/codename1/io/webauthn/") == 0) {
                    usesWebauthn = true;
                    seen("usesWebauthn", cls);
                }
                // Deeper-network connectivity: each subpackage maps to a
                // distinct permission set. The scanner sets booleans; the
                // injection block below builds the manifest fragments only
                // for the flags that fired.
                if (cls.indexOf("com/codename1/io/wifi/WiFiDirect") == 0) {
                    usesWifiDirect = true;
                    seen("usesWifiDirect", cls);
                    usesWifiInfo = true;
                    seen("usesWifiInfo", cls);
                } else if (cls.indexOf("com/codename1/io/wifi/") == 0) {
                    usesWifiInfo = true;
                    seen("usesWifiInfo", cls);
                    if (cls.endsWith("WiFi")) {
                        // The umbrella WiFi class references both info
                        // and management methods; tag management so the
                        // CHANGE_WIFI_STATE permission is injected too.
                        usesWifiManagement = true;
                        seen("usesWifiManagement", cls);
                    }
                }
                if (cls.indexOf("com/codename1/io/bonjour/") == 0) {
                    usesBonjour = true;
                    seen("usesBonjour", cls);
                }
                if (cls.indexOf("com/codename1/io/usb/") == 0) {
                    usesUsbHost = true;
                    seen("usesUsbHost", cls);
                }
                if (cls.equals("com/codename1/io/NetworkTypeListener")) {
                    usesNetworkTypeListener = true;
                    seen("usesNetworkTypeListener", cls);
                }

                // First-class Bluetooth: the package layout is
                // permission-aligned so class references map straight
                // onto the Android 12 permission split. Scan/connect
                // are refined by which model classes the app touches
                // (Scan* handles vs the GATT/stream types); the
                // usesClassMethod hook below catches facade-only
                // callers.
                // Smart home (com.codename1.home.*). Gated on actual
                // usage so the Play services home dependency and the
                // injected bridge are only added for apps that reference
                // the API.
                if (cls.indexOf("com/codename1/home/") == 0
                        && !isSmartHomeSetupPayload(cls)) {
                    usesSmartHome = true;
                    seen("usesSmartHome", cls);
                    if (cls.indexOf("com/codename1/home/commissioning/")
                            == 0
                            && !SmartHomeManifestFragments
                                .isCommissioningCapabilityType(cls)) {
                        // Commissioner and CommissioningStyle are left
                        // out: an app asking whether it COULD add an
                        // accessory names both and may never add one.
                        // The Commissioner call decides it instead.
                        usesHomeCommissioning = true;
                        seen("usesHomeCommissioning", cls);
                    }
                }
                if (cls.indexOf("com/codename1/health/") == 0) {
                    usesHealth = true;
                    seen("usesHealth", cls);
                    // The facade itself is not evidence of the store:
                    // the documented sensor-only flow is
                    // Health.getInstance().getSensors(), which the
                    // scanner reports with com/codename1/health/Health
                    // as the owner. Treating that as store usage failed
                    // the build for BLE-only apps over Health Connect
                    // hints they have no use for. The usesClassMethod
                    // hook below decides for the facade.
                    // Naming a class is not using the store. A
                    // sensor-only app implements SensorSampleListener,
                    // which puts HealthSample in its signature, and the
                    // documented heart-rate example reads a value off a
                    // QuantitySample -- both live outside the sensors
                    // subpackage, so demanding Health Connect types and
                    // a privacy-policy URL of a BLE-only app was the
                    // exact failure the sensors exemption exists to
                    // prevent. Store *calls* count, and the
                    // usesClassMethod hook below sees those.
                    if (cls.indexOf("com/codename1/health/sensors/") != 0
                            && !"com/codename1/health/Health".equals(cls)
                            && !isSharedHealthModel(cls)) {
                        usesHealthStore = true;
                        seen("usesHealthStore", cls);
                    }
                    if (cls.indexOf("com/codename1/health/workout/") == 0) {
                        usesHealthWorkout = true;
                        seen("usesHealthWorkout", cls);
                        // Write only, as the getWorkouts() hook is.
                        // Naming WorkoutConfiguration or WorkoutSession
                        // says no more about reading than calling
                        // getWorkouts() does, and nothing in the package
                        // reads -- so this branch went on demanding
                        // android.health.read of an app that had
                        // correctly declared only a write.
                        usesHealthWrite = true;
                        seen("usesHealthWrite", cls);
                    }
                }
                if (cls.indexOf("com/codename1/call/session/") == 0) {
                    usesCallSession = true;
                    seen("usesCallSession", cls);
                }
                if (cls.indexOf("com/codename1/call/voip/") == 0) {
                    usesCallVoip = true;
                    seen("usesCallVoip", cls);
                }
                if (cls.indexOf("com/codename1/call/directory/") == 0) {
                    usesCallDirectory = true;
                    seen("usesCallDirectory", cls);
                }
                // Only .profile. There is no com.codename1.vpn.tunnel
                // to scan for: a tunnel needs a bound VpnService and a
                // packet API this framework does not have, and on iOS its
                // body would run in an extension with no Java virtual
                // machine in it. So no <service> guarded by
                // BIND_VPN_SERVICE is emitted anywhere, deliberately --
                // declaring one for a package nobody can import would
                // put a VPN permission on the manifest of an app that
                // cannot tunnel anything.
                if (cls.indexOf("com/codename1/vpn/profile/") == 0) {
                    usesManagedVpn = true;
                    seen("usesManagedVpn", cls);
                }
                if (cls.indexOf("com/codename1/vpn/tunnel/") == 0) {
                    usesCustomTunnel = true;
                    seen("usesCustomTunnel", cls);
                }
                // Both entry points, because an app can reference either
                // one alone: the button without the facade, or the facade
                // without the button.
                if (cls.indexOf("com/codename1/analytics/invite/") == 0
                        || "com/codename1/components/InviteButton".equals(cls)) {
                    usesInvites = true;
                    seen("usesInvites", cls);
                }
                // The Codename One analytics provider records the install
                // source (the Play campaign) for every app that uses it,
                // so it needs the referrer source as much as Invites does.
                if (CN1_ANALYTICS_PROVIDER.equals(cls)) {
                    usesCn1Analytics = true;
                    seen("usesCn1Analytics", cls);
                }
                if (cls.indexOf("com/codename1/nearby/ranging/") == 0) {
                    usesNearbyRanging = true;
                    seen("usesNearbyRanging", cls);
                }
                if (cls.indexOf("com/codename1/nearby/transport/") == 0) {
                    usesNearbyTransport = true;
                    seen("usesNearbyTransport", cls);
                }
                if (cls.indexOf("com/codename1/nearby/companion/") == 0) {
                    usesNearbyCompanion = true;
                    seen("usesNearbyCompanion", cls);
                }
                if (cls.indexOf("com/codename1/bluetooth/") == 0) {
                    usesBluetooth = true;
                    seen("usesBluetooth", cls);
                    if (cls.indexOf("com/codename1/bluetooth/le/server/") == 0) {
                        usesBluetoothPeripheral = true;
                        seen("usesBluetoothPeripheral", cls);
                    } else if (cls.indexOf("com/codename1/bluetooth/classic/") == 0) {
                        usesBluetoothClassic = true;
                        seen("usesBluetoothClassic", cls);
                        if (cls.indexOf("com/codename1/bluetooth/classic/ClassicDiscovery") == 0) {
                            usesBluetoothScan = true;
                            seen("usesBluetoothScan", cls);
                        }
                        if (cls.indexOf("com/codename1/bluetooth/classic/Rfcomm") == 0
                                || cls.indexOf("com/codename1/bluetooth/classic/BluetoothClassic") == 0) {
                            usesBluetoothConnect = true;
                            seen("usesBluetoothConnect", cls);
                        }
                    } else if (cls.indexOf("com/codename1/bluetooth/gatt/") == 0) {
                        usesBluetoothConnect = true;
                        seen("usesBluetoothConnect", cls);
                    } else if (cls.indexOf("com/codename1/bluetooth/le/Scan") == 0
                            || cls.indexOf("com/codename1/bluetooth/le/BleScan") == 0) {
                        usesBluetoothScan = true;
                        seen("usesBluetoothScan", cls);
                    } else if (cls.indexOf("com/codename1/bluetooth/le/BlePeripheral") == 0
                            || cls.indexOf("com/codename1/bluetooth/le/Connection") == 0
                            || cls.indexOf("com/codename1/bluetooth/le/L2cap") == 0) {
                        usesBluetoothConnect = true;
                        seen("usesBluetoothConnect", cls);
                    }
                }
            }


            @Override
            public void usesClassMethodWithBooleanArgument(String cls,
                    String method, Boolean value) {
                // Sensor write-through is store use. An app can enable
                // it with SensorSessionOptions.setWriteToStore(true)
                // and never name HealthStore, so the sensors-package
                // exemption -- which exists so a BLE-only app is not
                // dragged into Health Connect -- hid the one call that
                // genuinely needs it, and the build shipped no bridge
                // and no permissions for a documented flow.
                //
                // The argument decides it, which is why this is not in
                // usesClassMethod: an explicit setWriteToStore(false)
                // is a BLE-only app switching the store off, and
                // reading it as store use handed that app a Health
                // Connect dependency, a permission set and a Play
                // health review it had just declined.
                if (HealthManifestFragments.enablesSensorWriteThrough(
                        cls, method, value)) {
                    usesHealth = true;
                    seen("usesHealth", cls + "#" + method);
                    usesHealthStore = true;
                    seen("usesHealthStore", cls + "#" + method);
                    usesHealthData = true;
                    seen("usesHealthData", cls + "#" + method);
                    usesHealthWrite = true;
                    seen("usesHealthWrite", cls + "#" + method);
                }
            }

            @Override
            public void usesClassMethodWithDescriptor(String cls,
                    String method, String descriptor) {
                if (AndroidGradleBuilder.readsSharedMediaForPlayback(cls, method,
                        descriptor)) {
                    mediaPlaybackPermission = true;
                    seen("mediaPlaybackPermission", cls + "#" + method);
                }
            }

            @Override
            public void usesClassMethod(String cls, String method) {
                // The catalog first: it decides frameworks, gradle
                // dependencies and plist entries for every feature,
                // health included, and is indifferent to what follows.
                aiAcc.consumeMethod(cls, method);
                if (PlatformFeatureCatalog.isLocalLlmCall(cls, method)) {
                    localLlmSupport = true;
                    seen("localLlmSupport", cls + "#" + method);
                }
                if (PlatformFeatureCatalog.isSystemLlmUse(cls, method)) {
                    systemLlmSupport = true;
                    seen("systemLlmSupport", cls + "#" + method);
                }
                String scriptAdapter =
                        AndroidGradleBuilder.androidTextScriptAdapterSource(cls, method);
                if (scriptAdapter != null) {
                    includedAiAdapterSources.add(scriptAdapter);
                }
                // A store method reached through a passed-in HealthStore
                // never names Health at all, so the facade hook below
                // cannot see it -- and without this the build skipped the
                // type validation and shipped a manifest with no per-type
                // permissions, leaving those calls unauthorized.
                // Presence observation is a method call, not a class
                // reference: an app that associates a device and one that
                // also asks the platform to watch for it name exactly the
                // same classes. Only the call tells them apart, and only
                // the second should carry the background permissions.
                if ("com/codename1/nearby/companion/CompanionDevices"
                        .equals(cls)) {
                    usesNearbyCompanion = true;
                    seen("usesNearbyCompanion", cls + "#" + method);
                    // START, specifically. stopObservingPresence is a
                    // cleanup call -- an app version that dropped
                    // observation still makes it, to undo an observation
                    // a previous version persisted -- and counting it as
                    // observing kept the exported companion service and
                    // the background companion permissions in the
                    // manifest of an app that no longer observes
                    // anything, which is the opposite of what the
                    // per-operation gating above is for.
                    usesNearbyPresence |=
                            "startObservingPresence".equals(method);
                }
                if (cls.indexOf("com/codename1/health/HealthStore") == 0) {
                    usesHealth = true;
                    seen("usesHealth", cls + "#" + method);
                    usesHealthStore = true;
                    seen("usesHealthStore", cls + "#" + method);
                    usesHealthWrite |=
                            HealthManifestFragments.isWriteCall(method);
                    usesHealthRead |=
                            HealthManifestFragments.isReadCall(method);
                    // Data access, not merely touching the store. The
                    // capability probes -- isSupported, isTypeSupported,
                    // isWritable, getSupportedTypes -- read no records and
                    // need no permission, so demanding declared types for
                    // them made a build that only asks "is this available"
                    // request permissions it never uses.
                    usesHealthData |= usesHealthRead || usesHealthWrite;
                }
                // Health.getStore()/getWorkouts() mean a real platform
                // store; Health.getSensors() means BLE only. The class
                // reference alone cannot tell them apart, so the facade
                // is decided here.
                if ("com/codename1/health/Health".equals(cls)) {
                    usesHealth = true;
                    seen("usesHealth", cls + "#" + method);
                    if (method.startsWith("getStore")
                            || method.startsWith("getWorkouts")
                            || method.startsWith("openHealthSettings")
                            || method.startsWith("openProviderSetup")
                            || method.startsWith("getAvailability")
                            // The probes need the backend as much as a read
                            // does: isSupported() asks the Health Connect
                            // delegate whether it is there and hkIsAvailable()
                            // asks the native, and neither exists unless the
                            // build bundles them -- so an app whose only health
                            // call was "is this supported?" was told no on every
                            // device, for ever, because it had asked.
                            || method.startsWith("isSupported")
                            || method.startsWith("getConfigurationProblems")) {
                        usesHealthStore = true;
                        seen("usesHealthStore", cls + "#" + method);
                    }
                    // getStore() installs the bridge but is not itself
                    // data access: an app that takes the handle to probe
                    // isTypeSupported reads nothing, and availability and
                    // the settings shortcuts read nothing either. The
                    // HealthStore method hook above sets usesHealthData
                    // when a real read or write is called.
                    if (method.startsWith("getWorkouts")) {
                        usesHealthWorkout = true;
                        seen("usesHealthWorkout", cls + "#" + method);
                        // A recorded workout writes: end() stores the
                        // child samples it was fed. Without this the
                        // manifest carried only ACTIVITY_RECOGNITION
                        // and every one of those writes was
                        // unauthorized at runtime.
                        //
                        // It does not read. Nothing in the workout
                        // package calls readSamples or aggregate --
                        // the rollup is computed from the samples the
                        // app fed in -- so demanding a read token
                        // forced a workout-only app to request a
                        // sensitive permission it never uses, which
                        // Play policy asks you not to do and which the
                        // build then refused to proceed without.
                        usesHealthData = true;
                        seen("usesHealthData", cls + "#" + method);
                        usesHealthWrite = true;
                        seen("usesHealthWrite", cls + "#" + method);
                    }
                    if (method.startsWith("getSensors")) {
                        // The BLE sensor layer runs entirely on the
                        // public bluetooth API, and an app that only
                        // calls getSensors() never names that package
                        // itself -- so without this the manifest got no
                        // BLUETOOTH_SCAN/CONNECT and discovery failed on
                        // Android 12+.
                        usesBluetooth = true;
                        seen("usesBluetooth", cls + "#" + method);
                        usesBluetoothScan = true;
                        seen("usesBluetoothScan", cls + "#" + method);
                        usesBluetoothConnect = true;
                        seen("usesBluetoothConnect", cls + "#" + method);
                    }
                }
                if (cls.indexOf("com/codename1/calendar/LocalCalendarSource") == 0
                        || (cls.indexOf("com/codename1/calendar/CalendarManager") == 0
                        && (method.indexOf("getLocalSource") >= 0
                        || method.indexOf("getSources") >= 0))
                        || (cls.indexOf("com/codename1/ui/Display") == 0
                        && method.indexOf("getLocalCalendarSource") >= 0)) {
                    // Local calendar access is runtime capability-gated, but
                    // Android still requires both dangerous permissions in
                    // the manifest. Recognize every public local-source entry
                    // point, including CalendarManager's typed facade.
                    calendarReadPermission = true;
                    seen("calendarReadPermission", cls + "#" + method);
                    calendarWritePermission = true;
                    seen("calendarWritePermission", cls + "#" + method);
                }
                if (cls.indexOf("com/codename1/ui/Display") == 0 && (method.indexOf("vibrate") > -1 || method.indexOf("notifyStatusBar") > -1)) {
                    vibratePermission = true;
                    seen("vibratePermission", cls + "#" + method);
                }

                // Bluetooth facade-only callers: refine scan/connect/
                // peripheral flags from the invoked entry-point methods
                // when the app never references the model classes
                // directly.
                if (cls.indexOf("com/codename1/bluetooth/le/BluetoothLE") == 0) {
                    if (method.indexOf("startScan") > -1) {
                        usesBluetoothScan = true;
                        seen("usesBluetoothScan", cls + "#" + method);
                    }
                    if (method.indexOf("openGattServer") > -1
                            || method.indexOf("startAdvertising") > -1
                            || method.indexOf("openL2capServer") > -1) {
                        usesBluetoothPeripheral = true;
                        seen("usesBluetoothPeripheral", cls + "#" + method);
                    }
                    if (method.indexOf("getPeripheral") > -1
                            || method.indexOf("getConnectedPeripherals") > -1
                            || method.indexOf("getBondedPeripherals") > -1) {
                        usesBluetoothConnect = true;
                        seen("usesBluetoothConnect", cls + "#" + method);
                    }
                }
                if (cls.indexOf("com/codename1/bluetooth/classic/BluetoothClassic") == 0) {
                    if (method.indexOf("startDiscovery") > -1
                            || method.indexOf("requestDiscoverable") > -1) {
                        usesBluetoothScan = true;
                        seen("usesBluetoothScan", cls + "#" + method);
                    }
                    if (method.indexOf("connect") > -1
                            || method.indexOf("listen") > -1
                            || method.indexOf("createBond") > -1) {
                        usesBluetoothConnect = true;
                        seen("usesBluetoothConnect", cls + "#" + method);
                    }
                }

                // Apps that call the low-level CN/Display review entry point
                // directly (without the com.codename1.appreview facade).
                if (!usesAppReview
                        && (cls.indexOf("com/codename1/ui/CN") == 0 || cls.indexOf("com/codename1/ui/Display") == 0)
                        && method.indexOf("equestNativeInAppReview") > -1) {
                    usesAppReview = true;
                    seen("usesAppReview", cls + "#" + method);
                }

                if ((cls.indexOf("com/codename1/media/MediaManager") == 0 && method.indexOf("createBackgroundMedia") > -1)) {
                    if (targetSDKVersionInt >= 28) {
                        foregroundServicePermission = true;
                        seen("foregroundServicePermission", cls + "#" + method);
                    }
                }

                if ((cls.indexOf("com/codename1/ui/Display") == 0 && method.indexOf("createBackgroundMedia") > -1)) {
                    if (targetSDKVersionInt >= 28) {
                        foregroundServicePermission = true;
                        seen("foregroundServicePermission", cls + "#" + method);
                    }
                }

                if (cls.indexOf("com/codename1/location/LocationManager") == 0 && (method.indexOf("addGeoFencing") > -1 || method.indexOf("setBackgroundLocationListener") > -1)) {

                    if (!"true".equals(playServicesValue)) {
                        if (targetSDKVersionInt >= 29) {
                            backgroundLocationPermission = true;
                            seen("backgroundLocationPermission", cls + "#" + method);
                        }
                    }
                }
                if (cls.indexOf("com/codename1/location/LocationManager") == 0 && (method.indexOf("addGeoFencing") > -1 || method.indexOf("getLocationManager") > -1)) {

                    if (!"true".equals(playServicesValue)) {
                        // If play services are not currently "blanket" enabled
                        // we will enable them here
                        debug("Adding location playservice");
                        request.putArgument("android.location.minPlayServicesVersion", "12.0.1");
                        playServicesLocation = true;
                        seen("playServicesLocation", cls + "#" + method);
                        playFlag = "false";
                    }
                }
                if (cls.indexOf("com/codename1/media/MediaManager") == 0 && method.indexOf("setRemoteControlListener") > -1) {
                    debug("Adding wake lock permission due to use of MediaManager.setRemoteControlListener");
                    //smsPermission = true;
                    wakeLock = true;
                    seen("wakeLock", cls + "#" + method);
                    addRemoteControlService = true;
                    seen("addRemoteControlService", cls + "#" + method);
                }

                if (cls.indexOf("com/codename1/ui/Display") == 0 && method.indexOf("getUdid") > -1) {
                    debug("Adding phone permission because of Display.getUdid method");
                    phonePermission = true;
                    seen("phonePermission", cls + "#" + method);
                }
                if (cls.indexOf("com/codename1/ui/Display") == 0 && method.indexOf("getMsisdn") > -1) {
                    phonePermission = true;
                    seen("phonePermission", cls + "#" + method);
                }
                contactsScan.usesClassMethod(cls, method);
                sawContacts(cls + "#" + method);
                if (cls.indexOf("com/codename1/ui/Display") == 0 && method.indexOf("lockScreen") > -1) {
                    wakeLock = true;
                    seen("wakeLock", cls + "#" + method);
                }
                if (cls.indexOf("com/codename1/ui/Display") == 0 && method.indexOf("setScreenSaverEnabled") > -1) {
                    wakeLock = true;
                    seen("wakeLock", cls + "#" + method);
                }
                if (cls.indexOf("com/codename1/media/MediaManager") == 0 && method.indexOf("createMediaRecorder") > -1) {
                    recordAudio = true;
                    seen("recordAudio", cls + "#" + method);
                }
                if (cls.indexOf("com/codename1/ui/Display") == 0 && method.indexOf("createMediaRecorder") > -1) {
                    recordAudio = true;
                    seen("recordAudio", cls + "#" + method);
                }
                // createMedia is handled in
                // usesClassMethodWithDescriptor: which overload was
                // called decides whether any shared media is read,
                // and the name alone cannot say.

                // WiFi scan implies management. We detect the method
                // rather than just the class so that apps that only read
                // SSID/BSSID (no scan) do not pick up CHANGE_WIFI_STATE.
                if (cls.equals("com/codename1/io/wifi/WiFi")
                        && (method.indexOf("scan") > -1
                            || method.indexOf("connect") > -1
                            || method.indexOf("disconnect") > -1)) {
                    usesWifiManagement = true;
                    seen("usesWifiManagement", cls + "#" + method);
                }
                // NetworkManager.addNetworkTypeListener is the active
                // signal; reading getCurrentNetworkType alone needs only
                // ACCESS_NETWORK_STATE which we'd already inject via
                // accessNetworkStatePermission below.
                if (cls.equals("com/codename1/io/NetworkManager")
                        && method.indexOf("NetworkTypeListener") > -1) {
                    usesNetworkTypeListener = true;
                    seen("usesNetworkTypeListener", cls + "#" + method);
                }
            }
        };
    }

    /// Whether a class the application references is the location button.
    ///
    /// Nested classes count -- an anonymous listener written inside the
    /// component is still the component -- while every other class in the
    /// location package does not: they are the ordinary location APIs, which
    /// need `ACCESS_FINE_LOCATION` and not this.
    ///
    /// #### Parameters
    ///
    /// - `cls`: an internal class name, e.g. `com/codename1/location/LocationButton`
    ///
    /// #### Returns
    ///
    /// whether the application shows a location button
    /// The ACCESS_FINE_LOCATION declaration this application gets.
    ///
    /// An application whose only precise-location use is the location button
    /// declares the permission `onlyForLocationButton`, which means the system
    /// will never grant it any other way: no "allow precise location" question,
    /// nothing held between taps, and nothing to justify to Play. An
    /// application that also tracks, navigates or geofences needs the ordinary
    /// grant and gets the ordinary declaration.
    ///
    /// Inferred rather than asked for, because the compiled scan already knows:
    /// it reports the classes the APPLICATION reaches, and the framework's own
    /// code is not in it -- LocationButton calls LocationManager internally and
    /// that call is not attributed to the application. So "uses the button and
    /// nothing else from the location or maps packages" is exactly the
    /// question, and it is already answered.
    ///
    /// `android.locationButton.exclusive` overrides the inference either way,
    /// for an application whose location use the scan cannot see -- native
    /// Android code calling the platform's own location APIs is the case that
    /// matters, since Gradle compiles it after this decision is made.
    ///
    /// #### Parameters
    ///
    /// - `request`: the build request
    ///
    /// #### Returns
    ///
    /// the manifest line for ACCESS_FINE_LOCATION
    String fineLocationPermission(BuildRequest request, int compileSdk)
            throws BuildException {
        // A hand-written fragment reaches the manifest through xPermissions and
        // is never routed through this method: permissionAdd() suppresses ours
        // when xPermissions already names ACCESS_FINE_LOCATION, so the guard
        // below would pass while the unsupported value sat in the manifest
        // regardless. Checked as text because that is all a free-form hint is,
        // and refused here so the developer gets this sentence instead of an
        // AAPT resource-linking error further down.
        if (!compileSdkSupportsExclusiveLocation(compileSdk)
                && xPermissions != null
                && xPermissions.indexOf("onlyForLocationButton") >= 0) {
            throw new BuildException(requireExclusiveCompileSdkMessage(compileSdk)
                    + " It was found in android.xpermissions; note that the build"
                    + " infers this declaration on its own and the hint is not"
                    + " the way to ask for it.");
        }
        // A capped ACCESS_FINE_LOCATION in xpermissions is NOT checked here,
        // and a check that failed the build over one was reverted after it broke
        // the health leg. The capped entries are ours: Bluetooth emits one at
        // maxSdkVersion 30 for BLE scanning and the Wi-Fi block used to emit one
        // at 32, so the message told developers to remove a fragment they had
        // never written and could not reach.
        //
        // The real limitation is permissionAdd(), which suppresses this build's
        // declaration for any permission already named in xpermissions by bare
        // name, never looking at maxSdkVersion. That is one bug, in one place,
        // shared by every feature that caps a permission -- not something for
        // this method to police one caller at a time. The Wi-Fi instance is
        // fixed once, after the injectors, by uncapFineLocation().
        String hint = request.getArg("android.locationButton.exclusive", "auto");
        boolean asked = "true".equals(hint);
        if (asked && featureNeedsOrdinaryFineLocation) {
            // Refused rather than warned. Emitting the restriction would be
            // dropped by permissionAdd() in favour of the feature's own
            // declaration, and the application would ship ordinary precise
            // access having asked for restricted -- silently, which is the
            // failure this flag exists to prevent. Honouring it is not an option
            // either: onlyForLocationButton would stop the feature being granted
            // location at all.
            throw new BuildException("android.locationButton.exclusive=true"
                    + " cannot be honoured: this application also uses a feature"
                    + " that needs ordinary precise location -- Bluetooth"
                    + " scanning, Wi-Fi or Nearby -- and declaring"
                    + " ACCESS_FINE_LOCATION onlyForLocationButton would stop that"
                    + " feature being granted location at all. Drop the hint, or"
                    + " stop using the feature that needs location.");
        }
        if (!wantsExclusiveLocation(hint, locationButtonPermission, otherLocationUse)) {
            // The mirror of the conflict below, and just as silent. Answering
            // "ordinary" here decides nothing on its own: permissionAdd() drops
            // this declaration whenever android.xpermissions already names
            // ACCESS_FINE_LOCATION, so a hand-written fragment carrying
            // onlyForLocationButton stays in the manifest and the application
            // ships restricted precise location -- the opposite of the force-off
            // that was asked for, and it is native code, invisible to this scan,
            // that such a build usually turns off the restriction FOR. It would
            // then be handed approximate location at runtime with nothing in the
            // build saying why.
            if (declaresRestrictedFineLocation(xPermissionsAsSupplied)) {
                if ("false".equals(hint)) {
                    throw new BuildException("android.locationButton.exclusive=false"
                            + " conflicts with an ACCESS_FINE_LOCATION this"
                            + " application declares itself carrying"
                            + " onlyForLocationButton, which the build can neither"
                            + " rewrite nor override. Precise location would stay"
                            + " limited to the location button despite the hint."
                            + " Remove onlyForLocationButton from that declaration,"
                            + " or drop the hint if the manual restriction is what"
                            + " you want.");
                }
                // `auto` did not ask for anything, and an explicit fragment beats
                // an inference -- the same precedence as the forced case below.
                warn("android.xpermissions declares ACCESS_FINE_LOCATION"
                        + " onlyForLocationButton, so precise location is limited to"
                        + " the location button even though the build did not infer"
                        + " that restriction.");
            }
            return FINE_LOCATION_PERMISSION;
        }
        // onlyForLocationButton is an API 37 enum value, and AAPT resolves
        // manifest enum values against the COMPILE SDK, not the target: below
        // 37 it fails resource linking outright --
        //   AAPT: error: 'onlyForLocationButton' is incompatible with attribute
        //   usesPermissionFlags (attr) flags [neverForLocation=65536]
        // -- which is a broken build rather than the graceful fallback the
        // component is supposed to give on older platforms. Measured against
        // compileSdk 36; the same hazard the comment on compileSdkVersion
        // further down describes, reached from a different direction.
        //
        // The level is passed in rather than read off compileSdkVersion,
        // which is assigned thousands of lines after this runs; the caller asks
        // the same shared helper the rest of the manifest fragments use.
        //
        // This is the compile SDK the BUILD GENERATES. A tool that rewrites
        // app/build.gradle afterwards can still lower it out from under the
        // manifest -- scripts/build-android-app.sh does exactly that, pinning
        // the project for reproducible screenshots -- and AAPT would then
        // reject the value this decided was safe to emit. Nothing here can see
        // that; a tool that lowers the compile SDK below 37 has to drop this
        // flag too. No sample currently qualifies for it, because
        // hellocodenameone uses com/codename1/maps and so takes the ordinary
        // declaration anyway.
        // A hand-written ACCESS_FINE_LOCATION wins over ours: permissionAdd()
        // suppresses this method's answer the moment xPermissions names the
        // permission. For `auto` that is the right precedence -- an explicit
        // fragment beats an inference -- but a forced `true` would then succeed
        // while shipping ordinary precise access, which is the opposite of what
        // was asked for, and silently.
        if (declaresOrdinaryFineLocation(xPermissionsAsSupplied)) {
            if (asked) {
                throw new BuildException("android.locationButton.exclusive=true"
                        + " conflicts with an ACCESS_FINE_LOCATION this application"
                        + " declares itself -- either a fragment in"
                        + " android.xpermissions or"
                        + " android.permission.ACCESS_FINE_LOCATION=true. The build"
                        + " cannot rewrite either, and both take precedence over the"
                        + " declaration it generates, so the restriction would not"
                        + " reach the manifest. Drop whichever of the two you did not"
                        + " mean.");
            }
            warn("This application declares ACCESS_FINE_LOCATION itself, through"
                    + " android.xpermissions or"
                    + " android.permission.ACCESS_FINE_LOCATION=true, so the build's"
                    + " own declaration is suppressed and precise location is not"
                    + " limited to the location button.");
            return FINE_LOCATION_PERMISSION;
        }
        if (!compileSdkSupportsExclusiveLocation(compileSdk)) {
            if (asked) {
                // THROWN, not logged. Executor.error() only writes to the
                // logger and returns, so reporting it that way would leave the
                // build green while quietly shipping an application without the
                // privacy restriction its developer asked for by hand -- the
                // exact silent failure this flag exists to prevent, moved from
                // the manifest into the build log.
                throw new BuildException(requireExclusiveCompileSdkMessage(compileSdk));
            } else {
                warn("Not declaring ACCESS_FINE_LOCATION onlyForLocationButton:"
                        + " the compile SDK is " + compileSdk + " and the value"
                        + " needs 37. The location button still works; the"
                        + " application keeps the ordinary precise-location"
                        + " declaration.");
            }
            return FINE_LOCATION_PERMISSION;
        }
        debug("Declaring ACCESS_FINE_LOCATION onlyForLocationButton");
        return FINE_LOCATION_PERMISSION_EXCLUSIVE;
    }

    static String uncapFineLocation(String xPermissions) {
        if (xPermissions == null
                || xPermissions.indexOf("ACCESS_FINE_LOCATION") < 0) {
            return xPermissions;
        }
        StringBuilder out = new StringBuilder();
        int from = 0;
        while (true) {
            int at = xPermissions.indexOf("ACCESS_FINE_LOCATION", from);
            if (at < 0) {
                out.append(xPermissions.substring(from));
                return out.toString();
            }
            int open = xPermissions.lastIndexOf('<', at);
            int close = xPermissions.indexOf('>', at);
            if (open < from || close < 0) {
                out.append(xPermissions, from, at + 1);
                from = at + 1;
                continue;
            }
            out.append(xPermissions, from, open);
            out.append(AndroidGradleBuilder.stripMaxSdkVersion(
                    xPermissions.substring(open, close + 1)));
            from = close + 1;
        }
    }

    /// Whether `android.xpermissions` hand-declares ACCESS_FINE_LOCATION
    /// WITHOUT the location-button restriction.
    ///
    /// Both of these matter because permissionAdd() drops this build's own
    /// declaration as soon as the fragment names the permission, so whatever
    /// the fragment says is what ships and neither hint value can change it.
    ///
    /// #### Parameters
    ///
    /// - `xPermissions`: the raw android.xpermissions value, possibly null
    static boolean declaresOrdinaryFineLocation(String xPermissions) {
        return xPermissions != null
                && xPermissions.indexOf("ACCESS_FINE_LOCATION") >= 0
                && xPermissions.indexOf("onlyForLocationButton") < 0;
    }

    /// Whether `android.xpermissions` hand-declares ACCESS_FINE_LOCATION WITH
    /// the location-button restriction on it.
    ///
    /// #### Parameters
    ///
    /// - `xPermissions`: the raw android.xpermissions value, possibly null
    static boolean declaresRestrictedFineLocation(String xPermissions) {
        return xPermissions != null
                && xPermissions.indexOf("ACCESS_FINE_LOCATION") >= 0
                && xPermissions.indexOf("onlyForLocationButton") >= 0;
    }

    /// Whether one of this builder's own features declared ACCESS_FINE_LOCATION,
    /// as opposed to the application declaring it.
    ///
    /// Bluetooth scanning, Wi-Fi and Nearby each declare it for themselves. That
    /// makes precise location something other than the location button's alone,
    /// and not only because permissionAdd() would drop the button's declaration:
    /// onlyForLocationButton would BREAK those features, since a permission
    /// restricted to the button is never granted for a scan.
    ///
    /// #### Parameters
    ///
    /// - `supplied`: xpermissions as the application supplied it
    /// - `accumulated`: xpermissions after this builder added its own fragments
    static boolean featureDeclaredFineLocation(String supplied,
            String accumulated) {
        if (accumulated == null
                || accumulated.indexOf("ACCESS_FINE_LOCATION") < 0) {
            return false;
        }
        return supplied == null
                || supplied.indexOf("ACCESS_FINE_LOCATION") < 0;
    }

    static boolean wantsExclusiveLocation(String hint, boolean buttonUsed,
            boolean otherLocationUse) {
        if ("true".equals(hint)) {
            return true;
        }
        if ("false".equals(hint)) {
            return false;
        }
        return buttonUsed && !otherLocationUse;
    }

    static boolean compileSdkSupportsExclusiveLocation(int compileSdk) {
        return compileSdk >= EXCLUSIVE_LOCATION_MIN_COMPILE_SDK;
    }

    /// Whether a class the application references means it needs precise
    /// location outside the location button.
    ///
    /// Three classes in the location package belong to the button's own path
    /// and do not count: the button, its listener, and the [Location] value the
    /// listener is handed. Everything else in the package is the ordinary
    /// location API -- managers, listeners, requests, geofences -- and so is the
    /// maps package, whose components locate the user.
    ///
    /// Anything unrecognised counts as ordinary use on purpose. A class added to
    /// the package later is then read as "needs the ordinary grant", which costs
    /// an application the flag it might have qualified for; the other default
    /// would silently take precise location away from an application that needs
    /// it, and the whole point of this is that the failure is silent.
    ///
    /// #### Parameters
    ///
    /// - `cls`: an internal class name
    ///
    /// #### Returns
    ///
    /// whether it rules out a button-only declaration
    static boolean needsOrdinaryPreciseLocation(String cls) {
        if (cls == null) {
            return false;
        }
        if (cls.indexOf("com/codename1/maps") == 0) {
            return true;
        }
        if (cls.indexOf("com/codename1/location/") != 0) {
            return false;
        }
        return !isLocationButtonClass(cls)
                && !isNamed(cls, "com/codename1/location/LocationSharedListener")
                && !isNamed(cls, "com/codename1/location/Location");
    }

    /// Whether `cls` is `name` or one of its nested classes.
    static boolean isNamed(String cls, String name) {
        return cls.equals(name) || cls.startsWith(name + "$");
    }

    static boolean isLocationButtonClass(String cls) {
        if (cls == null) {
            return false;
        }
        return cls.equals("com/codename1/location/LocationButton")
                || cls.startsWith("com/codename1/location/LocationButton$");
    }

    String permissionAdd(BuildRequest request, String permission, String text) {
        askedEntries.addAll(declaredIn(text));
        if(xPermissions.contains(permission)) {
            return "";
        }
        return text;
    }

    /**
     * The READ_MEDIA_* permissions the manifest should declare, in
     * manifest order.
     *
     * <p>Images are declared only when the app asked for them outright
     * with {@code android.requestReadMediaPermissions}, never because
     * media playback was detected. Playback cannot read an image: the one
     * runtime request site in the Android port passes
     * {@code PERMISSION_READ_VIDEO} or {@code PERMISSION_READ_AUDIO}, and
     * nothing anywhere in the port passes
     * {@code PERMISSION_READ_IMAGES}, so an inferred READ_MEDIA_IMAGES
     * was a permission the app had no way to use.</p>
     *
     * <p>It was not free either. READ_MEDIA_IMAGES together with
     * READ_MEDIA_VIDEO is what puts an app under Play's Photo and Video
     * Permissions policy, so an app that only plays audio was handed a
     * declaration form and a compliance deadline for a capability it does
     * not have (issue #5507).</p>
     *
     * <p>Video and audio stay paired because the runtime picks between
     * them on the {@code isVideo} flag of the call, which is a value this
     * scan does not read.</p>
     */
    static List<String> readMediaPermissionNames(boolean blocked,
            int targetSdkVersion, boolean mediaPlayback,
            boolean requestedOutright) {
        List<String> out = new ArrayList<String>();
        if (blocked || targetSdkVersion < 33
                || (!mediaPlayback && !requestedOutright)) {
            return out;
        }
        if (requestedOutright) {
            out.add("android.permission.READ_MEDIA_IMAGES");
        }
        out.add("android.permission.READ_MEDIA_VIDEO");
        out.add("android.permission.READ_MEDIA_AUDIO");
        return out;
    }

    /// Folds invite usage found inside submitted libraries into the scanner's
    /// flags.
    ///
    /// A library that encapsulates invites was invisible to the scan over the
    /// application's own classes, so usesInvites stayed false and every part of
    /// the Android integration went missing at once: no App Links filter, no
    /// onNewIntent splice, the install-referrer package deleted from the
    /// generated sources, and the Play Install Referrer dependency never
    /// selected. The library compiled against an API nothing had switched on.
    ///
    /// @param libsDir the submitted-libraries folder
    /// @return the prefixes found, for the feature catalog
    java.util.Set<String> foldInInviteLibraryUsage(java.io.File libsDir) {
        java.util.Set<String> found =
                LibraryClassPrefixScan.prefixesFound(libsDir, INVITE_LIB_PREFIXES);
        if (found.isEmpty()) {
            return found;
        }
        debug("Invite usage found inside a submitted library: " + found);
        usesInvites = true;
        return found;
    }

    /// Folds a submitted library's use of the Codename One analytics provider
    /// into the scanner's flags, for the reason [#foldInInviteLibraryUsage]
    /// gives: the referrer sources and the dependency go together.
    ///
    /// An exact class reference, not the prefix match the package folds use:
    /// CN1_ANALYTICS_PROVIDER names one class, and a substring match would
    /// count a library's own CodenameOneAnalyticsProviderX as usage.
    java.util.Set<String> foldInAnalyticsLibraryUsage(java.io.File libsDir) {
        java.util.Set<String> found = LibraryClassPrefixScan.classesReferenced(libsDir,
                new String[] {CN1_ANALYTICS_PROVIDER});
        if (!found.isEmpty()) {
            debug("Codename One analytics usage found inside a submitted library");
            usesCn1Analytics = true;
        }
        return found;
    }

    /// Folds call and VPN usage found inside submitted libraries into the
    /// scanner's flags.
    ///
    /// @param libsDir the submitted-libraries folder
    java.util.Set<String> foldInCallAndVpnLibraryUsage(
            java.io.File libsDir) {
        java.util.Set<String> found =
                LibraryClassPrefixScan.prefixesFound(libsDir,
                        CALL_VPN_LIB_PREFIXES);
        if (found.isEmpty()) {
            return found;
        }
        debug("Call/VPN usage found inside a submitted library: " + found);
        usesCallSession |= found.contains("com/codename1/call/session/");
        usesCallVoip |= found.contains("com/codename1/call/voip/");
        usesCallDirectory |= found.contains("com/codename1/call/directory/");
        usesManagedVpn |= found.contains("com/codename1/vpn/profile/");
        usesCustomTunnel |= found.contains("com/codename1/vpn/tunnel/");
        return found;
    }

    /// What to tell a developer whose explicit restriction the compile SDK
    /// cannot express.
    ///
    /// #### Parameters
    ///
    /// - `compileSdk`: the level this build compiles against
    ///
    /// #### Returns
    ///
    /// the message for the BuildException that stops the build
    static String requireExclusiveCompileSdkMessage(int compileSdk) {
        return "android.locationButton.exclusive=true needs a compile SDK of "
                + EXCLUSIVE_LOCATION_MIN_COMPILE_SDK + " or newer; this build"
                + " compiles against " + compileSdk + ", where AAPT rejects the"
                + " onlyForLocationButton value. Raise the compile SDK, or"
                + " remove the hint to let the build infer the declaration.";
    }

    /// What the platform requires before it will render the system location
    /// button. Google Play requires that button for transactional precise
    /// location from Android 17.
    ///
    /// Its optional companion -- `usesPermissionFlags="onlyForLocationButton"`
    /// on `ACCESS_FINE_LOCATION`, which takes ordinary precise location away
    /// from the application entirely -- is deliberately NOT inferred. Whether
    /// that is safe depends on what else the application does with location,
    /// which is the developer's answer to give through `android.xpermissions`.
    static final String LOCATION_BUTTON_PERMISSION =
            "    <uses-permission android:name=\"android.permission.USE_LOCATION_BUTTON\" />\n";

    /// The ordinary ACCESS_FINE_LOCATION declaration.
    static final String FINE_LOCATION_PERMISSION =
            "    <uses-permission android:name=\"android.permission.ACCESS_FINE_LOCATION\" android:required=\"false\" />\n";

    /// The declaration that limits precise location to the location button.
    static final String FINE_LOCATION_PERMISSION_EXCLUSIVE =
            "    <uses-permission android:name=\"android.permission.ACCESS_FINE_LOCATION\""
            + " android:usesPermissionFlags=\"onlyForLocationButton\""
            + " android:required=\"false\" />\n";

    /// The API level that first understands `onlyForLocationButton`. AAPT
    /// resolves manifest enum values against the compile SDK, so below this the
    /// value is a resource-linking failure rather than a newer-platform hint.
    static final int EXCLUSIVE_LOCATION_MIN_COMPILE_SDK = 37;

    /// Class-name prefixes whose presence in a submitted library counts the
    /// same as presence in the application's own classes.
    ///
    /// The builder's scanner reads only the app's compiled classes, so a
    /// feature used exclusively by a cn1lib was invisible to it: no
    /// permissions, no services, no native defines, and a library calling an
    /// API that was never switched on.
    static final String[] CALL_VPN_LIB_PREFIXES = {
        "com/codename1/call/session/",
        "com/codename1/call/voip/",
        "com/codename1/call/directory/",
        "com/codename1/vpn/profile/",
        "com/codename1/vpn/tunnel/",
    };

    /// The invite entry points, for the same library scan.
    ///
    /// Both of them, because an application can reference either alone: the
    /// button without the facade, or the facade without the button. The second
    /// is an exact class rather than a package, and matching it as a prefix is
    /// the same answer -- a class name starts with itself.
    static final String[] INVITE_LIB_PREFIXES = {
        "com/codename1/analytics/invite/",
        "com/codename1/components/InviteButton",
    };

    /// The package whose reference earns Tap to Pay: the catalog entry's key,
    /// and the prefix the class and library scans look for.
    static final String TAP_TO_PAY_PACKAGE = "com/codename1/payment/terminal/tap/";

    /** The catalog entry that carries the SQLCipher dependencies and their minimum SDK. */
    static final String DATABASE_CIPHER_CATALOG_CLASS = "com/codename1/db/DatabaseConfig";

    /// The first-party analytics provider, whose apps record the install source
    /// from the Play Install Referrer. An exact class: the `Analytics` facade
    /// beside it is referenced by nearly every app.
    static final String CN1_ANALYTICS_PROVIDER = "com/codename1/analytics/CodenameOneAnalyticsProvider";

    /// The permissions the developer declared through build hints.
    void declaredPermissions(BuildRequest request) {
        // Augment the xpermissions request arg with explicit android.permissions.XXX build hints
        xPermissions = request.getArg("android.xpermissions", "");
        tracedHint("android.xpermissions", xPermissions);

        debug("Adding android permissions...");
        for (String xPerm : AndroidGradleBuilder.ANDROID_PERMISSIONS) {
            String permName = xPerm.substring(xPerm.lastIndexOf(".")+1);
            if (request.getArg("android.permission."+permName, "false").equals("true")) {
                debug("Found permission "+permName);
                String maxSdk = request.getArg("android.permission."+permName+".maxSdkVersion", "");
                String required = request.getArg("android.permission."+permName+".required", "");
                String addString =  "    <uses-permission android:name=\""+xPerm+"\" ";
                if (!"".equals(required)) {
                    addString += "android:required=\""+required+"\" ";
                }

                if (!"".equals(maxSdk)) {
                    addString += "android:maxSdkVersion=\""+maxSdk+"\" ";
                }
                addString += "/>\n";

                xPermissions += permissionAdd(request, xPerm, addString);
                tracedHint("android.permission." + permName, xPermissions);
            }
        }

        final String usesFeaturePrefix = "android.uses_feature.";
        final int usesFeaturePrefixLen = usesFeaturePrefix.length();
        for (final String arg : request.getArgs()) {
            if (!arg.startsWith(usesFeaturePrefix)) {
                continue;
            }
            final String featureName = arg.substring(usesFeaturePrefixLen);
            final String rawArgValue = request.getArg(arg, "false");
            if (rawArgValue.equals("false")) {
                continue;
            }
            final boolean requiredFlag = rawArgValue.equals("required");
            String addString =  "    <uses-feature android:name=\""+featureName+"\" ";
            if (requiredFlag) {
                addString += "android:required=\"true\" ";
            }
            addString += "/>\n";
            xPermissions += permissionAdd(request, featureName, addString);
            tracedHint(arg, xPermissions);
        }

        final String usesPermissionPrefix = "android.uses_permission.";
        final int usesPermissionPrefixLen = usesPermissionPrefix.length();
        final String maxSdkVersionPrefix = "maxSdkVersion:";
        final int maxSdkVersionPrefixLen = maxSdkVersionPrefix.length();
        for (final String arg : request.getArgs()) {
            if (!arg.startsWith(usesPermissionPrefix)) {
                continue;
            }
            final String permissionName = arg.substring(usesPermissionPrefixLen);
            final String rawArgValue = request.getArg(arg, "false");
            if (rawArgValue.equals("false")) {
                continue;
            }
            final boolean requiredFlag = rawArgValue.contains("required");
            final int maxSdkVersionPos = rawArgValue.indexOf(maxSdkVersionPrefix);
            String maxSdkVersion = maxSdkVersionPos >= 0 ? rawArgValue.substring(maxSdkVersionPos + maxSdkVersionPrefixLen) : "";
            if (!maxSdkVersion.isEmpty() && maxSdkVersion.contains(" ")) {
                maxSdkVersion = maxSdkVersion.substring(0, maxSdkVersion.indexOf(" "));
            }

            String addString =  "    <uses-permission android:name=\""+permissionName+"\" ";
            if (requiredFlag) {
                addString += "android:required=\"true\" ";
            }
            if (!"".equals(maxSdkVersion)) {
                addString += "android:maxSdkVersion=\""+maxSdkVersion+"\" ";
            }
            addString += "/>\n";
            xPermissions += permissionAdd(request, permissionName, addString);
            tracedHint(arg, xPermissions);
        }

        // What the DEVELOPER asked for, kept because everything below adds this
        // builder's own fragments to the same string and nothing afterwards can
        // tell the two apart. Whether a fine-location declaration is theirs or
        // ours decides whether the build may rewrite it, whether it counts as a
        // manual declaration that beats this build's inference, and whether a
        // feature is what needs precise location.
        //
        // Below ALL of the loops above, which are three ways of saying the same
        // thing and all of them the application's:
        //
        //   android.xpermissions             -- the fragment, written out by hand
        //   android.permission.XXX=true      -- with its own .maxSdkVersion
        //   android.uses_permission.XXX=maxSdkVersion:NN
        //
        // Each was found sitting below this line in turn, and each time the
        // effect was the same: the application's own declaration read as the
        // build's, its cap rewritten, and a forced exclusive restriction either
        // refused for the wrong reason or dropped without a word.
        xPermissionsAsSupplied = xPermissions;
    }

    /// What the submitted native libraries use, which the scan of the loose classes cannot see.
    void foldInLibraryUsage(File libsDir, PlatformFeatureCatalog.Accumulator aiAcc) {
        contactsReadPermission = contactsScan.readPermissionRequired();
        contactsWritePermission = contactsScan.writePermissionRequired();

        // The libraries as well as the loose class tree.
        //
        // scanClassesForPermissions reads .class files and never opens a jar,
        // so a library that is the only code touching these APIs -- the
        // application calls the library and never names a nearby class --
        // left every flag false. This build then DELETED
        // com/codename1/impl/android/nearby out of the sources and omitted
        // the dependencies and manifest entries, so the library called into
        // classes the build had removed. The database scan above reads both
        // trees for exactly that reason; this is the same fix for the same
        // hazard, kept to the feature whose implementation gets deleted
        // rather than turned on for every flag the scanner carries.
        java.util.Set<String> callVpnFromLibraries =
                foldInCallAndVpnLibraryUsage(libsDir);
        // Consumed into the catalog as well as folded into the flags. The
        // flags decide the defines and the extension targets; the CATALOG is
        // what adds CallKit, PushKit, AVFoundation, NetworkExtension and the
        // microphone privacy string. Setting only the flags left a
        // library-only app with the defines enabled and the frameworks
        // unlinked -- a build that fails late for a reason nothing in it
        // names, exactly as the nearby comment below describes.
        //
        // The entry prefix IS the key: the catalog matches a consumed class
        // by startsWith, and a prefix starts with itself.
        for (String callVpnPrefix : callVpnFromLibraries) {
            aiAcc.consume(callVpnPrefix);
        }
        // Invites, for the same two reasons. The flag decides the App Links
        // filter, the onNewIntent splice and whether the install-referrer
        // package survives; the CATALOG is what adds the Play Install Referrer
        // dependency and lifts minSdk to 21. Setting only the flag left the
        // referrer sources in the project with nothing to compile them against.
        for (String invitePrefix : foldInInviteLibraryUsage(libsDir)) {
            aiAcc.consume(invitePrefix);
        }
        for (String analyticsPrefix : foldInAnalyticsLibraryUsage(libsDir)) {
            aiAcc.consume(analyticsPrefix);
        }
        // WebRTC, for the same reason: a library-only caller would otherwise
        // lose the impl package and the org.webrtc dependency together.
        java.util.Set<String> webRtcFromLibraries = LibraryClassPrefixScan.prefixesFound(
                libsDir, new String[] {"com/codename1/webrtc/"});
        if (!webRtcFromLibraries.isEmpty()) {
            debug("WebRTC usage found inside a submitted library");
            webRtcSupport = true;
            aiAcc.consume("com/codename1/webrtc/");
        }
        // Tap to Pay, for the same reason: a library-only caller would
        // otherwise lose the impl package and the Stripe Terminal SDK together.
        if (!LibraryClassPrefixScan.prefixesFound(libsDir,
                new String[] {TAP_TO_PAY_PACKAGE}).isEmpty()) {
            debug("Tap to Pay usage found inside a submitted library");
            tapToPaySupport = true;
            aiAcc.consume(TAP_TO_PAY_PACKAGE);
        }
        NearbyManifestFragments.NearbyUsage libraryNearby =
                NearbyManifestFragments.scanForNearbyUsage(libsDir);
        if (!libraryNearby.isEmpty()) {
            debug("Nearby usage found inside a submitted library"
                    + (libraryNearby.usesRanging() ? " ranging" : "")
                    + (libraryNearby.usesTransport() ? " transport" : "")
                    + (libraryNearby.usesCompanion() ? " companion" : "")
                    + (libraryNearby.usesPresence() ? " presence" : ""));
        }
        usesNearbyRanging |= libraryNearby.usesRanging();
        usesNearbyTransport |= libraryNearby.usesTransport();
        usesNearbyCompanion |= libraryNearby.usesCompanion();
        usesNearbyPresence |= libraryNearby.usesPresence();

        // Fed to the CATALOG as well as to the flags. The flags decide which
        // sources survive and which manifest fragments are written; the
        // accumulator is what supplies the dependencies, the frameworks, the
        // privacy strings and the minimum SDK. Setting only the flags kept
        // AndroidUwbRanging.java in the generated sources without
        // androidx.core.uwb to compile it against, and enabled the iOS
        // defines without NearbyInteraction to link -- a build that fails
        // late for a reason nothing in it names.
        //
        // The entry prefix IS the key: the catalog matches a consumed class
        // by startsWith, and a prefix starts with itself.
        if (libraryNearby.usesRanging()) {
            aiAcc.consume("com/codename1/nearby/ranging/");
        }
        if (libraryNearby.usesTransport()) {
            aiAcc.consume("com/codename1/nearby/transport/");
        }
        if (libraryNearby.usesCompanion()) {
            aiAcc.consume("com/codename1/nearby/companion/");
        }
    }

    /// The permissions and hardware features one platform feature catalog entry needs.
    void catalogPermissions(BuildRequest request, PlatformFeatureCatalog.Entry entry) {
        for (String perm : entry.androidPermissions()) {
            String addString = "    <uses-permission android:name=\"" + perm + "\" />\n";
            xPermissions += permissionAdd(request, perm, addString);
        }
        for (String feat : entry.androidFeatures()) {
            String required = "false";
            if ("android.hardware.camera.ar".equals(feat)
                    && "true".equals(request.getArg("android.ar.required", "false"))) {
                // The app opts into being AR-only: the store then hides it
                // from devices without ARCore support.
                required = "true";
            }
            String addString = "    <uses-feature android:name=\"" + feat + "\" android:required=\"" + required + "\" />\n";
            if (!xPermissions.contains("<uses-feature android:name=\"" + feat + "\"")) {
                xPermissions += addString;
            }
        }
        traced("catalog " + entry.classPrefix(), xPermissions);
    }

    /// Permissions of the device features that are gated on a flag of the scan: biometrics, NFC,
    /// Wi-Fi, USB, Bluetooth and nearby devices.
    void deviceFeaturePermissions(BuildRequest request, int targetSDKVersionInt) {
        hintedWhen(request, "android.hce", "true", "usesNfc");
        if (request.getArg("android.hceAids", null) != null) {
            trace.hinted("usesNfcHce", "android.hceAids");
        }
        // Inject USE_BIOMETRIC / USE_FINGERPRINT only when the app actually
        // touches com.codename1.security (Biometrics / SecureStorage). Both
        // are "normal" permissions (no runtime prompt) so injecting them
        // when used is invisible to the user; apps that never reference the
        // API see no manifest change. If the developer already declared
        // either permission via android.xpermissions we leave it alone.
        if (usesBiometrics) {
            if (!xPermissions.contains("android.permission.USE_BIOMETRIC")) {
                xPermissions = "    <uses-permission android:name=\"android.permission.USE_BIOMETRIC\" />\n" + xPermissions;
            }
            if (!xPermissions.contains("android.permission.USE_FINGERPRINT")) {
                xPermissions = "    <uses-permission android:name=\"android.permission.USE_FINGERPRINT\" android:maxSdkVersion=\"28\" />\n" + xPermissions;
            }
        }
        traced("usesBiometrics", xPermissions);

        // NFC: classpath scanner sets usesNfc / usesNfcHce. Both permissions
        // are "normal" so the injection is invisible to the user; apps that
        // never reference com.codename1.nfc see no manifest change. HCE
        // additionally needs BIND_NFC_SERVICE and android.hardware.nfc.hce
        // feature + a registered HostApduService.
        if (usesNfc || "true".equalsIgnoreCase(request.getArg("android.hce", "false"))) {
            usesNfc = true;
            if (!xPermissions.contains("android.permission.NFC")) {
                xPermissions = "    <uses-permission android:name=\"android.permission.NFC\" />\n" + xPermissions;
            }
            if (!xPermissions.contains("android.hardware.nfc")) {
                xPermissions = "    <uses-feature android:name=\"android.hardware.nfc\" android:required=\"false\" />\n" + xPermissions;
            }
        }
        traced("usesNfc", xPermissions);
        if (usesNfcHce || request.getArg("android.hceAids", null) != null) {
            usesNfcHce = true;
            if (!xPermissions.contains("android.permission.BIND_NFC_SERVICE")) {
                xPermissions = "    <uses-permission android:name=\"android.permission.BIND_NFC_SERVICE\" />\n" + xPermissions;
            }
            if (!xPermissions.contains("android.hardware.nfc.hce")) {
                xPermissions = "    <uses-feature android:name=\"android.hardware.nfc.hce\" android:required=\"false\" />\n" + xPermissions;
            }
        }
        traced("usesNfcHce", xPermissions);

        // Deeper-network connectivity permission injection. Each block is
        // gated on a flag set by the scanner above so apps that never touch
        // the API see no manifest change. Permissions are "normal" or
        // "runtime"; runtime permissions still need the app to call
        // Display.requestPermission at runtime -- the manifest entry only
        // makes them eligible to ask.
        if (usesWifiInfo || usesWifiManagement || usesWifiDirect || usesBonjour
                || usesNetworkTypeListener) {
            if (!xPermissions.contains("android.permission.ACCESS_WIFI_STATE")) {
                xPermissions = "    <uses-permission android:name=\"android.permission.ACCESS_WIFI_STATE\" />\n" + xPermissions;
            }
            if (!xPermissions.contains("android.permission.ACCESS_NETWORK_STATE")) {
                xPermissions = "    <uses-permission android:name=\"android.permission.ACCESS_NETWORK_STATE\" />\n" + xPermissions;
            }
        }
        traced("usesWifiInfo|usesWifiManagement|usesWifiDirect|usesBonjour|usesNetworkTypeListener", xPermissions);
        if (usesWifiManagement || usesWifiDirect) {
            if (!xPermissions.contains("android.permission.CHANGE_WIFI_STATE")) {
                xPermissions = "    <uses-permission android:name=\"android.permission.CHANGE_WIFI_STATE\" />\n" + xPermissions;
            }
            if (!xPermissions.contains("android.permission.CHANGE_NETWORK_STATE")) {
                xPermissions = "    <uses-permission android:name=\"android.permission.CHANGE_NETWORK_STATE\" />\n" + xPermissions;
            }
            // Reading the SSID/BSSID on Android 8.0+ requires a location
            // permission; on 13+ the dedicated NEARBY_WIFI_DEVICES permission
            // can replace it for scan-only flows. We declare both with
            // appropriate maxSdkVersion so the right one is requested per OS.
            if (!xPermissions.contains("android.permission.ACCESS_FINE_LOCATION")) {
                xPermissions = "    <uses-permission android:name=\"android.permission.ACCESS_FINE_LOCATION\" android:maxSdkVersion=\"32\" />\n" + xPermissions;
            }
            if (targetSDKVersionInt >= 33
                    && !xPermissions.contains("android.permission.NEARBY_WIFI_DEVICES")) {
                xPermissions = "    <uses-permission android:name=\"android.permission.NEARBY_WIFI_DEVICES\" android:usesPermissionFlags=\"neverForLocation\" />\n" + xPermissions;
            }
        }
        traced("usesWifiManagement|usesWifiDirect", xPermissions);
        if (usesBonjour) {
            if (!xPermissions.contains("android.permission.CHANGE_WIFI_MULTICAST_STATE")) {
                xPermissions = "    <uses-permission android:name=\"android.permission.CHANGE_WIFI_MULTICAST_STATE\" />\n" + xPermissions;
            }
            // INTERNET is already in basePermissions and Bonjour over IPv6
            // multicast inherits it transparently, so nothing extra needed.
        }
        traced("usesBonjour", xPermissions);
        if (usesUsbHost) {
            if (!xPermissions.contains("android.hardware.usb.host")) {
                xPermissions = "    <uses-feature android:name=\"android.hardware.usb.host\" android:required=\"false\" />\n" + xPermissions;
            }
        }
        traced("usesUsbHost", xPermissions);

        // First-class Bluetooth permission injection. The scanner above set
        // per-capability flags; BluetoothManifestFragments handles the
        // Android 12 permission split (BLUETOOTH_SCAN/CONNECT/ADVERTISE with
        // legacy permissions capped at API 30) and quote-delimited dedup so
        // projects migrating from the old BLE cn1lib (which merged legacy
        // permissions via android.xpermissions) don't get duplicates.
        // android.bluetooth.neverForLocation (default true) declares scan
        // results are never used for location -- beacon/location apps must
        // set it to false; android.bluetooth.required=true hides the app
        // from devices without BLE hardware.
        if (usesBluetooth) {
            boolean neverForLocation = !"false".equalsIgnoreCase(
                    request.getArg("android.bluetooth.neverForLocation", "true"));
            boolean bleRequired = "true".equalsIgnoreCase(
                    request.getArg("android.bluetooth.required", "false"));
            xPermissions = BluetoothManifestFragments.inject(xPermissions,
                    usesBluetoothScan, usesBluetoothConnect,
                    usesBluetoothPeripheral, usesBluetoothClassic,
                    neverForLocation, bleRequired, targetSDKVersionInt);
        }
        traced("usesBluetooth|usesBluetoothScan|usesBluetoothConnect|usesBluetoothPeripheral|usesBluetoothClassic", xPermissions);

        // Nearby devices (com.codename1.nearby.*). The permissions live in
        // NearbyManifestFragments rather than in PlatformFeatureCatalog
        // because they are version-conditional in three different ways --
        // UWB_RANGING is API 31 and later, the transport needs the Android 12
        // Bluetooth split with maxSdkVersion caps, and NEARBY_WIFI_DEVICES
        // needs usesPermissionFlags from 33 -- and a flat list cannot say any
        // of that.
        //
        // The profile hints are hints rather than something the scanner
        // works out: the profile arrives as an enum constant, which is a
        // field reference, and Executor.visitFieldInsn is an empty override.
        // Each defaults false because a REQUEST_COMPANION_PROFILE_* is a
        // strong permission to ask for on a guess.
        //
        // All three the portable API exposes have a hint, not only watch:
        // AndroidNearbyBackend forwards COMPUTER on API 33 and GLASSES on 34,
        // and without the matching permission the platform rejects the
        // association before the chooser opens.
        if (usesNearbyRanging || usesNearbyTransport || usesNearbyCompanion) {
            StringBuilder profiles = new StringBuilder();
            if ("true".equalsIgnoreCase(
                    request.getArg("android.nearby.watchProfile", "false"))) {
                profiles.append("watch,");
            }
            if ("true".equalsIgnoreCase(request.getArg(
                    "android.nearby.computerProfile", "false"))) {
                profiles.append("computer,");
            }
            if ("true".equalsIgnoreCase(request.getArg(
                    "android.nearby.glassesProfile", "false"))) {
                profiles.append("glasses,");
            }
            log("Nearby fragments version "
                    + NearbyManifestFragments.FRAGMENT_VERSION
                    + (usesNearbyRanging ? " ranging" : "")
                    + (usesNearbyTransport ? " transport" : "")
                    + (usesNearbyCompanion ? " companion" : "")
                    + (usesNearbyPresence ? " presence" : ""));
            xPermissions = NearbyManifestFragments.inject(xPermissions,
                    usesNearbyRanging, usesNearbyTransport,
                    usesNearbyCompanion, usesNearbyPresence,
                    profiles.toString(), targetSDKVersionInt);
            String presenceService =
                    NearbyManifestFragments.presenceService(usesNearbyPresence);
            if (presenceService.length() > 0
                    && !request.getArg("android.xapplication", "")
                            .contains("CN1CompanionDeviceService")) {
                request.putArgument("android.xapplication",
                        request.getArg("android.xapplication", "")
                                + presenceService);
            }
        }
        traced("usesNearbyRanging|usesNearbyTransport|usesNearbyCompanion|usesNearbyPresence", xPermissions);
    }

    /// System call integration.
    void callPermissions(BuildRequest request, int targetSDKVersionInt) {
        xPermissions = CallManifestFragments.injectPermissions(
                xPermissions, usesCallSession, usesCallVoip,
                usesCallDirectory,
                CallManifestFragments.videoRequested(
                        request.getArg("android.call.video", null),
                        request.getArg("call.video", null)),
                targetSDKVersionInt);
        traced("usesCallSession|usesCallVoip|usesCallDirectory", xPermissions);
    }

    /// The packet tunnel service.
    void tunnelPermissions() {
        xPermissions = VpnManifestFragments.injectPermissions(true,
                xPermissions);
        traced("usesCustomTunnel", xPermissions);
    }

    /// Settles whether precise location is still needed in the ordinary way once every feature
    /// has added its own declarations.
    void settleFineLocation() {
        // After every injector, because they are the ones that cap it. Wi-Fi,
        // Bluetooth BLE and Nearby each declare ACCESS_FINE_LOCATION with a
        // maxSdkVersion so an application that uses only THEM stops asking for
        // location on the versions that no longer require it. That is right for
        // those applications and wrong for one that needs precise location in
        // its own right: permissionAdd() suppresses this build's declaration for
        // any permission already named in xpermissions -- a bare name match that
        // never reads maxSdkVersion -- so the capped entry would be the only
        // ACCESS_FINE_LOCATION in the manifest and there would be none in effect
        // past the cap.
        //
        // For an ordinary location application that is a silent loss of precise
        // location on recent Android. For the location button it is fatal on the
        // one platform it exists for: the system grants through a permission the
        // manifest no longer really declares.
        //
        // Done in one place rather than in each injector. A check that refused
        // the build over a capped entry was tried instead and was wrong twice
        // over -- it fired on fragments this builder had written itself, and it
        // told developers to remove something they had never written.
        if (featureDeclaredFineLocation(xPermissionsAsSupplied, xPermissions)) {
            // Precise location is not the button's alone: a feature needs it the
            // ordinary way. The class scan cannot see this -- Bluetooth, Wi-Fi
            // and Nearby ask through their own manifest fragments, never through
            // com/codename1/location -- so it is recorded here, where both
            // strings are in hand.
            featureNeedsOrdinaryFineLocation = true;
            otherLocationUse = true;
        }
        if (gpsPermission
                && xPermissionsAsSupplied.indexOf("ACCESS_FINE_LOCATION") < 0) {
            // Only when every fine-location entry is one of ours. A developer
            // who wrote their own -- capped or not -- gets it back untouched:
            // rewriting a fragment somebody hand-wrote is not this build's to
            // do, and permissionAdd() will suppress this build's declaration in
            // favour of theirs anyway.
            xPermissions = uncapFineLocation(xPermissions);
        }
    }

    /// The permissions the scan flags and their build hints ask for, as manifest entries.
    /// 
    /// @param legacyPush whether push still goes through C2DM
    /// @param compileSdk the platform the manifest is compiled against
    String featurePermissions(BuildRequest request, boolean tapjackingGuard, boolean legacyPush,
            int compileSdk) throws BuildException {
        String permissions = "";
        hintedWhen(request, "android.gpsPermission", "true", "gpsPermission");
        hintedWhen(request, "android.delayPushCompletion", "true", "wakeLock");
        hintedWhen(request, "delayPushCompletion", "true", "wakeLock");
        if (foregroundServicePermission) {
            permissions += permissionAdd(request, "\"android.permission.FOREGROUND_SERVICE\"",
                    "    <uses-permission android:name=\"android.permission.FOREGROUND_SERVICE\" />\n");
        }
        traced("foregroundServicePermission", permissions);

        // When the Codename One ForegroundService helper is used, Android 14 (API 34)
        // additionally requires the per-type FOREGROUND_SERVICE_<TYPE> permission matching
        // the service's foregroundServiceType (default dataSync). Inject it automatically;
        // it is not a restricted permission.
        if (usesForegroundService) {
            String fgType = request.getArg("android.foregroundServiceType", "dataSync");
            for (String fgPerm : foregroundServicePermissions(fgType)) {
                permissions += permissionAdd(request, "\"" + fgPerm + "\"",
                        "    <uses-permission android:name=\"" + fgPerm + "\" />\n");
            }
        }
        traced("usesForegroundService", permissions);

        // USE_FULL_SCREEN_INTENT (required on Android 14+ for LocalNotification.setFullScreenIntent)
        // is a restricted permission Google only allows for calling/alarm apps, so it is
        // opt-in via the android.fullScreenIntent build hint rather than auto-injected.
        if ("true".equals(request.getArg("android.fullScreenIntent", "false"))) {
            permissions += permissionAdd(request, "\"android.permission.USE_FULL_SCREEN_INTENT\"",
                    "    <uses-permission android:name=\"android.permission.USE_FULL_SCREEN_INTENT\" />\n");
        }
        tracedHint("android.fullScreenIntent", permissions);

        if (postNotificationsPermission) {
            permissions += permissionAdd(request, "\"android.permission.POST_NOTIFICATIONS\"",
                    "    <uses-permission android:name=\"android.permission.POST_NOTIFICATIONS\" />\n");
        }
        traced("postNotificationsPermission", permissions);

        // Window.setHideOverlayWindows (Android 12+) throws SecurityException without this
        // permission, so declaring it is what makes DeviceIntegrity.setHideOverlayWindows do
        // anything at all. It is a normal (install-time) permission -- no runtime prompt, no
        // special access screen -- so it is declared only for projects that asked for the
        // overlay mitigation rather than added to every build.
        //
        // android.hideOverlayWindows exists for apps that drive the runtime API directly
        // without the launch-time guard; android.tapjackingGuard implies it unless the project
        // opted out with .hideOverlays=false.
        if ("true".equalsIgnoreCase(request.getArg("android.hideOverlayWindows", "false"))
                || (tapjackingGuard && request.getArg(
                        "android.tapjackingGuard.hideOverlays", "true").equalsIgnoreCase("true"))) {
            permissions += permissionAdd(request, "\"android.permission.HIDE_OVERLAY_WINDOWS\"",
                    "    <uses-permission android:name=\"android.permission.HIDE_OVERLAY_WINDOWS\" />\n");
        }
        tracedHint(tapjackingGuard ? "android.tapjackingGuard" : "android.hideOverlayWindows",
                permissions);

        if (capturePermission) {
            String andc = request.getArg("android.captureRecord", "enabled");
            if (request.getArg("and.captureRecord", andc).equals("enabled")) {
                permissions += permissionAdd(request, "\"android.hardware.camera\"", "<uses-feature android:name=\"android.hardware.camera\" android:required=\"false\" />\n")
                        + permissionAdd(request, "RECORD_AUDIO",  "    <uses-permission android:name=\"android.permission.RECORD_AUDIO\" android:required=\"false\" />\n");
            } else {
                permissions += permissionAdd(request, "\"android.hardware.camera\"", "<uses-feature android:name=\"android.hardware.camera\" android:required=\"false\" />\n");
            }
        }
        traced("capturePermission", permissions);
        if (vibratePermission) {
            permissions += permissionAdd(request, "VIBRATE",
                    "    <uses-permission android:name=\"android.permission.VIBRATE\" android:required=\"false\" />\n");
        }
        traced("vibratePermission", permissions);
        if (smsPermission) {
            permissions += permissionAdd(request, "SEND_SMS",
                    "<uses-permission android:name=\"android.permission.SEND_SMS\" android:required=\"false\" />\n");
        }
        traced("smsPermission", permissions);
        if (gpsPermission) {
            permissions += "    <uses-feature android:name=\"android.hardware.location\" android:required=\"false\" />\n"
                    + "    <uses-feature android:name=\"android.hardware.location.gps\" android:required=\"false\" />\n"
                    + permissionAdd(request, "ACCESS_FINE_LOCATION",
                    fineLocationPermission(request,
                            compileSdk))
                    + permissionAdd(request, "ACCESS_COARSE_LOCATION",
                    "    <uses-permission android:name=\"android.permission.ACCESS_COARSE_LOCATION\"  android:required=\"false\" />\n");
            if(request.getArg("android.mockLocation", "true").equals("true")) {
                permissions += permissionAdd(request, "ACCESS_MOCK_LOCATION",
                        "    <uses-permission android:name=\"android.permission.ACCESS_MOCK_LOCATION\"  android:required=\"false\" />\n");
            }
        }
        traced("gpsPermission", permissions);
        // Review asked why a forced android.locationButton.exclusive=true does
        // not reach fineLocationPermission() when gpsPermission is false, and
        // called the outer gate a way to bypass the compile-SDK validation.
        // It is not one. The restriction is a modifier on the declaration this
        // method generates, so with no declaration there is nothing to modify:
        // gpsPermission is false only when the scan saw no com/codename1/maps
        // or com/codename1/location class at all, and LocationButton is
        // com/codename1/location/LocationButton -- it sets gpsPermission by
        // that very prefix, so the button's own use always enters the block
        // above and always runs the validator. AndroidLocationButtonPermissionTest
        // locks that coupling, which is the part a later refactor could break.
        // The remaining case is the hint set on an application with no location
        // usage, where emitting nothing is correct and refusing the build would
        // fail it over a hint that cannot apply. It was silent, though, so it
        // says so here.
        if (!gpsPermission
                && "true".equals(request.getArg("android.locationButton.exclusive", "auto"))) {
            warn("android.locationButton.exclusive=true was set, but no location"
                    + " usage was detected, so no ACCESS_FINE_LOCATION declaration"
                    + " is generated and there is nothing to restrict. An application"
                    + " that reaches location only from native Android code, which the"
                    + " class scan cannot see, declares the permission itself through"
                    + " android.xpermissions and puts the flag on that entry.");
        }
        if (locationButtonPermission) {
            permissions += permissionAdd(request, "USE_LOCATION_BUTTON",
                    LOCATION_BUTTON_PERMISSION);
        }
        traced("locationButtonPermission", permissions);
        if (legacyPush) {
            permissions += "<permission android:name=\"" + request.getPackageName() + ".permission.C2D_MESSAGE\" android:protectionLevel=\"signature\" />\n"
                    + "    <uses-permission android:name=\"" + request.getPackageName() + ".permission.C2D_MESSAGE\" />\n"
                    + "    <uses-permission android:name=\"com.google.android.c2dm.permission.RECEIVE\" />\n";
            //+ permissionAdd(request, "RECEIVE_BOOT_COMPLETED",
            //        "    <uses-permission android:name=\"android.permission.RECEIVE_BOOT_COMPLETED\" android:required=\"false\" />\n");
        }
        traced("pushPermission", permissions);
        if (contactsReadPermission) {
            permissions += permissionAdd(request, "READ_CONTACTS",
                    "    <uses-permission android:name=\"android.permission.READ_CONTACTS\" android:required=\"false\" />\n");
        }
        traced("contactsReadPermission", permissions);
        if (contactsWritePermission) {
            permissions += permissionAdd(request, "WRITE_CONTACTS",
                    "    <uses-permission android:name=\"android.permission.WRITE_CONTACTS\" android:required=\"false\" />\n");
        }
        traced("contactsWritePermission", permissions);
        if (calendarReadPermission) {
            permissions += permissionAdd(request, "READ_CALENDAR",
                    "    <uses-permission android:name=\"android.permission.READ_CALENDAR\" android:required=\"false\" />\n");
        }
        traced("calendarReadPermission", permissions);
        if (calendarWritePermission) {
            permissions += permissionAdd(request, "WRITE_CALENDAR",
                    "    <uses-permission android:name=\"android.permission.WRITE_CALENDAR\" android:required=\"false\" />\n");
        }
        traced("calendarWritePermission", permissions);

        if (accessWifiStatePermissions) {
            permissions += permissionAdd(request, "ACCESS_WIFI_STATE",
                    "<uses-permission android:name=\"android.permission.ACCESS_WIFI_STATE\" android:required=\"false\" />\n");
        }
        traced("accessWifiStatePermissions", permissions);
        if (browserBookmarksPermissions) {
            permissions += "<uses-permission android:name=\"com.android.browser.permission.WRITE_HISTORY_BOOKMARKS\" android:required=\"false\"/>\n"
                    + "<uses-permission android:name=\"com.android.browser.permission.READ_HISTORY_BOOKMARKS\" android:required=\"false\"/>\n";
        }
        traced("browserBookmarksPermissions", permissions);
        if (launcherPermissions) {
            permissions += "<uses-permission android:name=\"com.android.launcher.permission.INSTALL_SHORTCUT\"/>\n"
                    + "<uses-permission android:name=\"com.android.launcher.permission.UNINSTALL_SHORTCUT\"/>\n"
                    + "<uses-permission android:name=\"com.android.launcher.permission.READ_SETTINGS\"/>\n"
                    + "<!--device specific permissions -->\n"
                    + "<uses-permission android:name=\"com.htc.launcher.permission.READ_SETTINGS\"/>\n"
                    + "<uses-permission android:name=\"com.motorola.launcher.permission.READ_SETTINGS\"/>\n"
                    + "<uses-permission android:name=\"com.motorola.dlauncher.permission.READ_SETTINGS\"/>\n"
                    + "<uses-permission android:name=\"com.fede.launcher.permission.READ_SETTINGS\"/>\n"
                    + "<uses-permission android:name=\"com.lge.launcher.permission.READ_SETTINGS\"/>\n"
                    + "<uses-permission android:name=\"org.adw.launcher.permission.READ_SETTINGS\"/>\n"
                    + "<uses-permission android:name=\"com.motorola.launcher.permission.INSTALL_SHORTCUT\"/>\n"
                    + "<uses-permission android:name=\"com.motorola.dlauncher.permission.INSTALL_SHORTCUT\"/>\n"
                    + "<uses-permission android:name=\"com.lge.launcher.permission.INSTALL_SHORTCUT\"/>\n";
        }
        traced("launcherPermissions", permissions);

        if (recordAudio) {
            permissions += permissionAdd(request, "RECORD_AUDIO",
                    "<uses-permission android:name=\"android.permission.RECORD_AUDIO\" android:required=\"false\" />\n");
        }
        traced("recordAudio", permissions);

        if (wakeLock) {
            permissions += permissionAdd(request, "WAKE_LOCK",
                    "<uses-permission android:name=\"android.permission.WAKE_LOCK\" android:required=\"false\" />\n");
        }
        traced("wakeLock", permissions);

        if (phonePermission) {
            permissions += permissionAdd(request, "READ_PHONE_STATE",
                    "<uses-permission android:name=\"android.permission.READ_PHONE_STATE\" android:required=\"false\" />\n");
        }
        traced("phonePermission", permissions);

        if (accessNetworkStatePermission) {
            permissions += permissionAdd(request, "ACCESS_NETWORK_STATE",
                    "<uses-permission android:name=\"android.permission.ACCESS_NETWORK_STATE\" android:required=\"false\" />\n");
        }
        traced("accessNetworkStatePermission", permissions);

        if (recieveBootCompletedPermission) {
            permissions += permissionAdd(request, "RECEIVE_BOOT_COMPLETED",
                    "<uses-permission android:name=\"android.permission.RECEIVE_BOOT_COMPLETED\" android:required=\"false\" />\n");
        }
        traced("recieveBootCompletedPermission", permissions);

        if (getAccountsPermission) {
            permissions += permissionAdd(request, "GET_ACCOUNTS",
                    "<uses-permission android:name=\"android.permission.GET_ACCOUNTS\" android:required=\"false\" />\n");
        }
        traced("getAccountsPermission", permissions);
        if (credentialsPermission) {
            permissions += permissionAdd(request, "USE_CREDENTIALS",
                    "<uses-permission android:name=\"android.permission.USE_CREDENTIALS\" />\n");
        }
        traced("credentialsPermission", permissions);
        if (backgroundLocationPermission && !xPermissions.contains("android.permission.ACCESS_BACKGROUND_LOCATION")) {
            permissions += "<uses-permission android:name=\"android.permission.ACCESS_BACKGROUND_LOCATION\"  android:required=\"false\" />\n";
        }
        traced("backgroundLocationPermission", permissions);
        return permissions;
    }

    /// What every application declares unless android.removeBasePermissions is set.
    String basePermissions(BuildRequest request, String telephonyRequired) {
        String basePermissions = "    <uses-feature android:name=\"android.hardware.telephony\" android:required=\"" + telephonyRequired + "\" />\n"
                + "    <uses-permission android:name=\"android.permission.INTERNET\" android:required=\"false\" />\n";
        if (request.getArg("android.removeBasePermissions", "false").equals("true")) {
            basePermissions = "";
        }
        return basePermissions;
    }

    /// External storage, which stops at API 32.
    String externalStoragePermission(BuildRequest request) {
        boolean blockExternalStoragePermission = request.getArg("android.blockExternalStoragePermission", "false").equals("true");
        String externalStoragePermission = "";
        if (!blockExternalStoragePermission) {
            externalStoragePermission = "    <uses-permission android:name=\"android.permission.WRITE_EXTERNAL_STORAGE\" android:required=\"false\" android:maxSdkVersion=\"32\" />\n";
        }
        return externalStoragePermission;
    }

    /// The READ_MEDIA_* permissions.
    String readMediaPermissions(BuildRequest request, int targetSDKVersionInt) {
        boolean blockExternalStoragePermission = request.getArg("android.blockExternalStoragePermission", "false").equals("true");
        boolean blockReadMediaPermissions = request.getArg("android.blockReadMediaPermissions", blockExternalStoragePermission ? "true" : "false").equals("true");
        boolean requestReadMediaPermissions = request.getArg("android.requestReadMediaPermissions", "false").equals("true");
        String readMediaPermissions = "";
        for (String p : readMediaPermissionNames(blockReadMediaPermissions,
                targetSDKVersionInt, mediaPlaybackPermission,
                requestReadMediaPermissions)) {
            readMediaPermissions += permissionAdd(request, "\"" + p + "\"",
                    "    <uses-permission android:name=\"" + p
                            + "\" android:required=\"false\" />\n");
        }
        hintedWhen(request, "android.requestReadMediaPermissions", "true", "mediaPlaybackPermission");
        traced("mediaPlaybackPermission", readMediaPermissions);
        return readMediaPermissions;
    }

    /// Health Connect: the declared data types, which must match what the application does.
    void healthPermissions(BuildRequest request, int targetSDKVersionInt) throws BuildException {
        String readHint = request.getArg("android.health.read", "");
        String writeHint = request.getArg("android.health.write", "");
        List<String> readTypes =
                HealthManifestFragments.parseTypeList(readHint);
        List<String> writeTypes =
                HealthManifestFragments.parseTypeList(writeHint);
        // Checked after parsing, so "  , " counts as empty rather than
        // passing a raw length test and installing the bridge with no
        // permissions at all. Availability-only apps are exempt: they
        // touch no data type, and demanding one would put a permission
        // in the manifest the app never uses.
        if (usesHealthData && readTypes.isEmpty()
                && writeTypes.isEmpty()) {
            // The scanner cannot infer these: a data type is referenced
            // as a constant, and field reads are not recorded. Play
            // also requires declaring exactly the types you use.
            throw new BuildException("This app uses com.codename1.health"
                    + " but declares no health data types. Health"
                    + " Connect permissions are "
                    + "per-data-type and cannot be inferred from "
                    + "bytecode, so list them explicitly:\n"
                    + "  android.health.read=steps,heart_rate,sleep\n"
                    + "  android.health.write=steps\n"
                    + "Known tokens: "
                    + HealthManifestFragments.knownTokens());
        }
        if (usesHealthRead && readTypes.isEmpty()) {
            throw new BuildException("This app reads health data but"
                    + " android.health.read is empty. Health Connect"
                    + " permissions are directional, "
                    + "so a write declaration does not authorize a read:\n"
                    + "  android.health.read=steps,heart_rate\n"
                    + "Known tokens: "
                    + HealthManifestFragments.knownTokens());
        }
        if (usesHealthWrite && writeTypes.isEmpty()) {
            throw new BuildException("This app writes or deletes"
                    + " health data"
                    + " but android.health.write is empty. Health Connect "
                    + "permissions are directional, so a read declaration "
                    + "does not authorize a write:\n"
                    + "  android.health.write=steps\n"
                    + "Known tokens: "
                    + HealthManifestFragments.knownTokens());
        }
        // No workout-token requirement. Android never reads or writes
        // the WORKOUT type in this release -- HealthWire excludes it
        // from both capability tables, and a recorded workout persists
        // only its writable child samples and marks the session record
        // as not persisted. Demanding READ_EXERCISE and WRITE_EXERCISE
        // would make apps request permissions no runtime path uses, and
        // invite a Play health-data declaration for the same nothing.
        java.util.List<String> readTokens =
                HealthManifestFragments.parseTypeList(readHint);
        java.util.List<String> writeTokens =
                HealthManifestFragments.parseTypeList(writeHint);
        // Declared, permitted, and unusable. Thirteen tokens have a
        // Health Connect permission but no record class the bridge can
        // read or delete, so an app declaring one shipped a health
        // permission it could never exercise -- and Play asks what
        // every health permission is for.
        // One list for both directions. A permission covers more than
        // one operation -- write authorises inserts and deletes, read
        // covers reads and change subscriptions -- and deletes and
        // subscriptions go through the wider recordClassFor gate. So
        // the union for each direction is recordClassFor, and the
        // build cannot know which operation an app will use. Rejecting
        // per direction refused an app that only deletes power records
        // and one that only subscribes to sleep changes; both work.
        java.util.List<String> unreadable =
                HealthManifestFragments.unsupportedTokens(readTokens);
        unreadable.addAll(
                HealthManifestFragments.unsupportedTokens(writeTokens));
        if (!unreadable.isEmpty()) {
            throw new BuildException("Health Connect support for "
                    + unreadable
                    + " is not implemented in this build, so declaring"
                    + " it would request a permission the app cannot"
                    + " use. Remove it from android.health.read /"
                    + " android.health.write.");
        }
        java.util.List<String> unknown =
                HealthManifestFragments.unknownTokens(readTokens);
        unknown.addAll(HealthManifestFragments.unknownTokens(writeTokens));
        if (!unknown.isEmpty()) {
            throw new BuildException("Unknown health data type(s) "
                    + unknown
                    + " in android.health.read / android.health.write. "
                    + "Known tokens: "
                    + HealthManifestFragments.knownTokens());
        }
        // Only when the app actually requests a Health Connect
        // permission. An availability-only app never presents the
        // rationale screen, so demanding a policy URL rejected a
        // harmless flow for a hint it would never use.
        // The two special reads count as permissions in their own
        // right: they are injected into the manifest whether or not
        // any type list is populated, so a build declaring only
        // android.health.background shipped READ_HEALTH_DATA_IN_
        // BACKGROUND with a rationale screen that had no policy link
        // to show -- exactly the Play rejection this gate exists to
        // prevent.
        boolean specialReads = "true".equalsIgnoreCase(request.getArg(
                "android.health.background", "false"))
                || "true".equalsIgnoreCase(request.getArg(
                        "android.health.history", "false"));
        boolean requestsPermissions =
                !readTypes.isEmpty() || !writeTypes.isEmpty()
                || specialReads;
        // Trimmed before it is judged, and the trimmed value is what
        // gets emitted. A raw length test accepted "   " and wrote a
        // whitespace-only resource, so the rationale screen had no
        // usable link while the build reported the policy requirement
        // as satisfied.
        String policyUrl = request.getArg(
                "android.health.privacyPolicyUrl", "").trim();
        if (requestsPermissions && !AndroidGradleBuilder.isHealthPolicyUrl(policyUrl)) {
            // Play requires a privacy policy for health permissions and
            // the rationale screen has to link to it, so a missing URL
            // means a rejected app rather than a broken build later.
            // The value is parsed rather than merely counted: the
            // rationale screen turns it into a link, so "example.com" or
            // an ftp URL passed the requirement and shipped a disclosure
            // nothing on the device can open.
            throw new BuildException("Google Play requires a privacy"
                    + " policy for apps that request Health"
                    + " Connect permissions, and the "
                    + "permissions-rationale screen must link to it. Set "
                    + "android.health.privacyPolicyUrl to an absolute "
                    + "https:// URL"
                    + (policyUrl.length() == 0 ? "; it is unset."
                            : "; it is \"" + policyUrl + "\"."));
        }
        if (targetSDKVersionInt < 30) {
            // <queries> is only emitted from API 30, and without it the
            // provider is invisible to package visibility.
            throw new BuildException("Health Connect requires"
                    + " android.targetSDKVersion 30 "
                    + "or higher so the provider <queries> entry is "
                    + "emitted; this app targets "
                    + targetSDKVersionInt + ".");
        }
        log("Health Connect fragments version "
                + HealthManifestFragments.FRAGMENT_VERSION);
        xPermissions = HealthManifestFragments.injectPermissions(
                xPermissions, readTokens, writeTokens,
                "true".equalsIgnoreCase(request.getArg(
                        "android.health.background", "false")),
                "true".equalsIgnoreCase(request.getArg(
                        "android.health.history", "false")),
                targetSDKVersionInt);
        traced("usesHealthStore|usesHealthRead|usesHealthWrite|usesHealthData", xPermissions);
    }

    /// The permissions of an `android:foregroundServiceType`, which may join several with `|`.
    /// Android spells the type `dataSync` and its permission `DATA_SYNC`: upper-casing alone gave
    /// `DATASYNC`, a permission that does not exist, and starting the service then threw on Android 14.
    static List<String> foregroundServicePermissions(String type) {
        List<String> out = new ArrayList<String>();
        for (String t : type.split("\\|")) {
            // A short service is the one type with no permission.
            if (!t.trim().isEmpty() && !"shortService".equals(t.trim())) {
                out.add("android.permission.FOREGROUND_SERVICE_"
                        + t.trim().replaceAll("([a-z])([A-Z])", "$1_$2").toUpperCase(java.util.Locale.ROOT));
            }
        }
        return out;
    }

    /// The feature that keeps an application built only for the watch off phones.
    void watchOnlyFeature(String hint) {
        if (!xPermissions.contains("android.hardware.type.watch")) {
            xPermissions += "    <uses-feature android:name=\"android.hardware.type.watch\" android:required=\"true\" />\n";
        }
        tracedHint(hint, xPermissions);
    }

    /// The optional features that let an application be listed for televisions.
    void televisionFeatures() {
        if (!xPermissions.contains("android.software.leanback")) {
            xPermissions += "    <uses-feature android:name=\"android.software.leanback\" android:required=\"false\" />\n";
        }
        if (!xPermissions.contains("android.hardware.touchscreen")) {
            xPermissions += "    <uses-feature android:name=\"android.hardware.touchscreen\" android:required=\"false\" />\n";
        }
        tracedHint("android.tv", xPermissions);
    }

    /// Exact alarms for the timeline of a widget, which are opt-in.
    String surfacePermissions(BuildRequest request) {
        if (!"true".equals(request.getArg("android.surfaces.exactAlarms", "false"))) {
            return "";
        }
        String permissions = permissionAdd(request, "\"android.permission.SCHEDULE_EXACT_ALARM\"",
                "    <uses-permission android:name=\"android.permission.SCHEDULE_EXACT_ALARM\" />\n");
        tracedHint("android.surfaces.exactAlarms", permissions);
        return permissions;
    }

    /// Drawing a map on the car's screen, which only navigation applications do.
    String carPermissions(BuildRequest request) {
        if (!"true".equals(request.getArg("android.androidAuto.navigation", "false"))) {
            return "";
        }
        String permissions = permissionAdd(request, "\"androidx.car.app.MAP_TEMPLATES\"",
                "    <uses-permission android:name=\"androidx.car.app.MAP_TEMPLATES\" />\n");
        tracedHint("android.androidAuto.navigation", permissions);
        return permissions;
    }

    /// Whether `cls` is a health value type rather than the store.
    ///
    /// These travel through the BLE sensor layer, which needs no Health
    /// Connect permission at all: a sensor callback is handed a
    /// HealthSample, and reading a number off it names QuantitySample and
    /// HealthQuantity. Counting those as store access made every
    /// documented sensor-only app fail the health-hint gate.
    /**
     * Whether {@code cls} is the Matter setup-payload parser, which needs
     * nothing from the platform.
     *
     * <p>Pure Java: it parses an {@code MT:} QR string or a manual pairing
     * code and checksums it, and it never reaches a bridge, a native or an
     * ecosystem SDK. It lives in {@code com.codename1.home.commissioning}
     * because that is where a reader looks for it, so the package prefix
     * alone would give an app that merely validates a scanned code the
     * play-services-home AAR, the Bluetooth and local-network permissions and
     * the commissioning intent filter. Kept in step with the iOS scanner --
     * see SmartHomeScannerParityTest.</p>
     */
    static boolean isSmartHomeSetupPayload(String cls) {
        return "com/codename1/home/commissioning/SetupPayload".equals(cls)
                || cls.indexOf(
                        "com/codename1/home/commissioning/SetupPayload$") == 0;
    }

    static boolean isSharedHealthModel(String cls) {
        return "com/codename1/health/HealthSample".equals(cls)
                || "com/codename1/health/QuantitySample".equals(cls)
                || "com/codename1/health/SeriesSample".equals(cls)
                || "com/codename1/health/CategorySample".equals(cls)
                || "com/codename1/health/HealthQuantity".equals(cls)
                || "com/codename1/health/HealthUnit".equals(cls)
                || "com/codename1/health/HealthDataType".equals(cls)
                || "com/codename1/health/HealthSource".equals(cls)
                || "com/codename1/health/RecordingMethod".equals(cls)
                || "com/codename1/health/BloodPressureSample".equals(cls)
                // The error types travel the same way. A sensor callback
                // is handed a HealthException, and asking it what went
                // wrong names HealthError -- so a sensor-only app that
                // handled its errors was read as touching the store, and
                // got the Health Connect bridge bundled and its
                // minSdkVersion raised to 26, cutting off the API 21-25
                // devices the BLE-only flow is documented to support.
                || "com/codename1/health/HealthException".equals(cls)
                || "com/codename1/health/HealthError".equals(cls)
                // And the enums a sensor callback reads off the sample it
                // was just handed. Branching on getType().getKind(), or
                // asking a unit for its dimension before converting, is
                // ordinary BLE-only code -- and a direct enum reference is
                // exactly what the scanner records, so those apps were read
                // as touching the store too. Same cost as above: Health
                // Connect bundled for an app that never opens it, and
                // minSdkVersion raised to 26 away from the API 21-25 range
                // the BLE-only flow is documented to support.
                || "com/codename1/health/HealthDataKind".equals(cls)
                || "com/codename1/health/HealthUnitDimension".equals(cls);
    }
}
