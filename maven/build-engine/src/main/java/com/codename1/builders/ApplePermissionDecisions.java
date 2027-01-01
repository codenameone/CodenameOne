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
import com.codename1.util.IOSCallDirectoryExtensionBuilder;
import com.codename1.util.IOSDocumentProviderExtensionBuilder;
import com.codename1.util.InviteAppClipBuilder;
import com.codename1.util.MatterExtensionBuilder;
import java.io.File;
import java.io.IOException;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/// What an iOS build asks for and why: the scan of the application's classes, and one method per
/// feature deciding the purpose strings, entitlements and background modes it costs.
///
/// [IPhoneBuilder] inherits these and calls each at the point of the build where its answer is
/// needed. [ApplePermissions] calls the same methods, in the same order, without a build. A
/// decision therefore lives here, not in the builder: one written there is one the App Advisor
/// cannot show.
///
/// The methods read and write the arguments of the [BuildRequest] and
/// [#privacyUsageDescriptions], as the build does.
abstract class ApplePermissionDecisions extends Executor {

    /// Why each thing is asked for. It records; nothing a build writes depends on it.
    final PermissionTrace trace = new PermissionTrace();

    /// Stands for the referencing class of a use found inside a submitted library's archive.
    static final String IN_LIBRARY = "(submitted library)";

    boolean includePush;
    boolean appAttest;
    boolean photoLibraryUsage;
    boolean usesLocalNotifications;
    boolean usesPurchaseAPI;
    boolean usesAppReview;
    boolean usesSocketTls;
    boolean usesWalletApi;
    boolean usesPlatformPay;
    boolean usesCryptoAPI;
    boolean usesBiometrics;
    boolean usesNfc;
    boolean usesBluetooth;
    boolean usesBluetoothPeripheral;

    // See AndroidGradleBuilder for why the store flag is separate from the
    // umbrella one: com.codename1.health.sensors is pure BLE and must not
    // pull in HealthKit or its entitlement.
    boolean usesHealth;
    boolean usesHealthStore;

    /// What the scan saw about health background listeners, and which of
    /// them the generated factory can actually construct.
    final HealthListenerScan healthScan = new HealthListenerScan();
    boolean usesHealthRead;
    boolean usesHealthWrite;
    boolean usesHealthWorkout;

    /// Whether a sensor session was seen asking to write its samples through to the store.
    ///
    /// Kept apart from usesHealthWrite, which write-through also sets: the two are the same
    /// permission but not the same evidence, and only this one says the sensors package is a route
    /// into HealthKit for the root that reaches it.
    boolean sensorWriteThrough;
    boolean usesCn1Camera;
    boolean usesCn1Ar;

    // Nearby devices (com.codename1.nearby.*). Three flags because the three
    // packages link three different frameworks and oblige three different
    // privacy strings: an app that only ranges must not link
    // MultipeerConnectivity, because linking it obliges
    // NSLocalNetworkUsageDescription and puts a local-network prompt in front
    // of a user who never asked for one.
    boolean usesNearbyRanging;
    boolean usesNearbyTransport;
    boolean usesNearbyCompanion;

    /// The entitlement Tap to Pay on iPhone needs, as a build hint.
    static final String TAP_TO_PAY_ENTITLEMENT =
            "ios.entitlements.com.apple.developer.proximity-reader.payment.acceptance";

    /// Class-name prefixes whose presence in a submitted library counts the
    /// same as presence in the application's own classes.
    ///
    /// The builder's scanner reads only the app's compiled classes, so a
    /// feature used exclusively by a cn1lib was invisible to it: no
    /// permissions, no services, no native defines, and a library calling an
    /// API that was never switched on.
    private static final String[] CALL_VPN_LIB_PREFIXES = {
        "com/codename1/call/session/",
        "com/codename1/call/voip/",
        "com/codename1/call/directory/",
        "com/codename1/vpn/profile/",
        "com/codename1/vpn/tunnel/",
        "com/codename1/webrtc/",
        "com/codename1/payment/terminal/tap/",
    };
    boolean usesCallSession;
    boolean usesCallVoip;
    boolean usesCallDirectory;

    /// The app (or a submitted library) references `com.codename1.webrtc`,
    /// which earns `CN1_INCLUDE_WEBRTC` and the WebRTC framework.
    boolean usesWebRtc;

    /// The app (or a submitted library) references
    /// `com.codename1.payment.terminal.tap`, which earns
    /// `CN1_INCLUDE_TAP_TO_PAY`, the Tap to Pay entitlement and the
    /// StripeTerminal framework. The network terminals beside it earn nothing.
    boolean usesTapToPay;
    boolean usesManagedVpn;

    /// Whether the app referenced com.codename1.vpn.tunnel.
    ///
    /// Referencing it is NOT enough to generate the extension: see
    /// customTunnelEnabled, which also requires the project to say it holds
    /// the Network Extension grant.
    boolean usesCustomTunnel;
    boolean usesCn1Vision;
    boolean usesCn1Language;
    boolean usesCn1Inference;

    /// The app calls `LlmClient.local`; enables INCLUDE_CN1_LLAMA, the port
    /// glue over the llama.cpp xcframework the catalog links.
    boolean usesCn1LocalLlm;

    /// The app uses `SystemLlmClient`; injects the Swift Foundation Models
    /// bridge and enables INCLUDE_CN1_SYSTEM_LLM.
    boolean usesCn1SystemLlm;

    // Set when the app references com.codename1.car.* (Apple CarPlay support). Gates the
    // CN1_USE_CARPLAY native define, CarPlay.framework linkage, the carplay entitlement and the
    // CarPlay scene in the Info.plist scene manifest. Apps that never touch the API see no change.
    boolean usesCar;

    // Set when the app references com.codename1.surfaces.* (home-screen widgets + live
    // activities). Gates the CN1_USE_WIDGETS native define, the CN1Widgets WidgetKit extension
    // target, the app group / CN1SurfacesAppGroup + NSSupportsLiveActivities plist injection and
    // the cn1surface URL scheme. Apps that never touch the API see no change.
    boolean usesSurfaces;

    // True when the app references com.codename1.intents. Gates the CN1_USE_INTENTS native
    // define, CoreSpotlight.framework, the generated Swift App Intents declarations and, only
    // when an @AppIntent is actually declared, the App Intents deployment floor.
    boolean usesIntents;

    // Set when the app references com.codename1.continuity. Gates the CN1_USE_CONTINUITY native
    // define and this app's entry in NSUserActivityTypes -- which is all continuation costs,
    // there being no entitlement behind NSUserActivity handoff.
    //
    // Note what this does NOT gate: saving and restoring state on the device is pure Java over
    // com.codename1.io.Storage and works in every build. Only the cross-device half is here.
    boolean usesContinuity;

    // Set when the app references com.codename1.continuity.sync -- deliberately narrower than
    // usesContinuity, and for the reason usesHomeAccessoryData is narrower than usesSmartHome.
    // The synced store is NSUbiquitousKeyValueStore, whose entitlement has to be granted on the
    // App ID, so handing it to an app that only wanted to pass work to the tablet in the user's
    // other hand would fail its codesigning for a capability it never asked for.
    boolean usesContinuitySync;

    // Set when the app references com.codename1.analytics.invite (or the
    // InviteButton that fronts it). Gates the associated domain and the
    // entitlement that let an invite link open the app instead of Safari.
    boolean usesInvites;

    // Set when the app references com.codename1.documents. Gates the CN1_USE_DOCUMENTS native
    // define, the CN1Documents file provider extension and the app group that lets the two
    // processes meet.
    boolean usesDocuments;

    // usesDocuments && ios.documentProvider.extension != false. When the developer opts out the
    // whole iOS lowering is skipped and the API stays an inert no-op.
    boolean documentProviderEnabled;
    String documentsAppGroup;
    String documentsDisplayName;

    // Whether the generated extension is the replicated (iOS 16 / macOS 13) provider.
    // Read by injectToPlist so the app-side natives know which one they are talking to.
    boolean documentsUsesReplicatedApi = true;

    // Set when the app references com.codename1.wearable.* (the phone-to-watch link). Gates the
    // CN1_USE_WATCHCONNECTIVITY native define and WatchConnectivity.framework linkage on both the
    // phone target and the watch target -- WCSession is symmetric, so both halves of a pair need
    // it. Apps that never touch the API see no change.
    boolean usesWearable;

    // Smart home (com.codename1.home.*). Three flags rather than one, because
    // the three things they gate cost very different amounts.
    //
    // usesSmartHome links HomeKit and compiles the natives -- cheap, and
    // needed even by an app that only asks whether HomeKit exists.
    //
    // usesHomeAccessoryData is what earns the com.apple.developer.homekit
    // ENTITLEMENT, and it is deliberately narrower. That entitlement has to be
    // granted on the App ID, so handing it to an app that merely called
    // getAvailability() would fail its codesigning for a capability it never
    // asked for -- the same trap the HealthKit block below documents at
    // length.
    //
    // usesHomeCommissioning is the expensive one: MatterSupport, a second
    // entitlement, an app group, a background mode, Bonjour services and a
    // whole generated app-extension target.
    boolean usesSmartHome;
    boolean usesHomeAccessoryData;
    boolean usesHomeCommissioning;

    // Whether the app asked for the accessory to join a fabric of its own.
    // Set by CommissioningRequest.setCommissionToThisApp(true) -- a call the
    // scanner can see, which is why the API takes a boolean rather than being
    // a mode the developer configures somewhere the build cannot read -- or
    // by ios.home.commissioning.fabric for a call behind reflection.
    boolean usesHomeOwnFabric;

    // A setCommissionToThisApp call whose argument the scanner could not
    // read, or one that says false while another says true. Either way the
    // build cannot honour what the app asked for -- the extension is one
    // generated file with one behaviour -- so it refuses instead of picking.
    boolean homeFabricAmbiguous;
    boolean usesHomeOwnFabricDeclined;

    /// Whether the generated Xcode project gets the MatterAddDeviceExtension
    /// target. True only when the app referenced
    /// com.codename1.home.commissioning and did not opt out with
    /// ios.home.commissioning=false.
    boolean matterExtensionEnabled;

    /// The app group the Matter extension and its host share. Resolved
    /// alongside the extension and read again when the target is written.
    String matterAppGroup;

    /// The app group the invite App Clip hands the code to the application
    /// through. Empty when no clip was generated, which is also what the
    /// generated stub tests before registering a reader.
    String inviteAppClipGroup = "";

    /// Whether to GENERATE the clip, which is a narrower question than whether
    /// to read a handoff. A developer shipping their own clip turns this off
    /// and still needs the app group, the native reader and the registration.
    boolean inviteAppClipTargetWanted;

    /// The App Group the Call Directory extension and the app share.
    String callDirectoryAppGroup;
    boolean usesOidc;
    boolean usesAppleSignIn;
    boolean usesWebauthn;
    boolean usesNfcHce;

    // Deeper-network connectivity flags. Set by the classpath scanner when
    // the app references com.codename1.io.wifi.* / com.codename1.io.bonjour.*
    // The build pipeline injects the matching entitlements / Info.plist
    // strings further down. Apps that never touch the APIs see no change.
    boolean usesWifiInfo;
    boolean usesWifiHotspotConfig;
    boolean usesBonjour;
    boolean usesCalendarApi;

    /**
     * Whether the application shows the system contact picker.
     *
     * <p>Keyed on {@code ContactPicker} alone rather than on the contacts
     * package, because the point of the picker is that it is the one member
     * of that package which needs neither the address book nor a usage
     * description.</p>
     */
    boolean usesContactPicker;

    /**
     * Whether the application reads or writes the address book, decided by
     * the scan the Android builder asks the same question with. Such an
     * application gets AddressBook linked and, when it declares none, a
     * generic {@code NSContactsUsageDescription}.
     */
    final ContactsPermissionScan contactsScan = new ContactsPermissionScan();
    boolean usesCalendarEventApi;
    boolean usesCalendarTaskApi;

                                  // so we need to store the main class name for later here.
    // Map will be used for Xcode 8 privacy usage descriptions.  Don't need it yet
    // so leaving it commented out.
    Map<String,String> privacyUsageDescriptions = new HashMap<String,String>();

    // Accumulator for AI/ML class hits. After the scan we apply
    // every matched PlatformFeatureCatalog.Entry -- appending pods,
    // SPM specs, plist defaults and Android perms -- so the user
    // doesn't have to declare them by hand.
    final PlatformFeatureCatalog.Accumulator aiAcc = new PlatformFeatureCatalog.Accumulator();

    /// The feature is a reason for the entry, whoever supplied it. For the steps that accept what
    /// the project declared itself, where nothing new appears for [PermissionTrace#step] to see.
    void declares(String feature, String... entries) {
        trace.step(feature, java.util.Collections.<String>emptySet(), java.util.Arrays.asList(entries));
    }

    /// Records the reference for every catalog entry it can switch on, under the entry's
    /// description.
    private void sawCatalogClass(String cls) {
        if (cls.startsWith("com/codename1/")) {
            for (PlatformFeatureCatalog.Entry entry : PlatformFeatureCatalog.matchesFor(cls)) {
                trace.saw(entry.description(), cls);
            }
        }
    }

    /// The scan of the application's classes: turns the references it sees into the flags above
    /// and tells the trace which class made each one that leads to a purpose string, an
    /// entitlement or a background mode.
    Executor.ClassScanner permissionScanner() {
        return new Executor.ClassScanner() {
            // iOS has no OS-relaunch delivery, but it does have cold
            // launches, and that is enough to need these. A restored
            // subscription carries only the listener's class *name*;
            // without generated bindings the runtime cannot turn that
            // back into an instance, so even a manual drainChanges()
            // after a restart delivered nothing.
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
            public void declaresConcreteType(String cls) {
                healthScan.declaresConcreteType(cls);
            }

            @Override
            public void declaresType(String cls, String superName,
                    boolean isConcrete) {
                healthScan.declaresType(cls, superName, isConcrete);
            }

            @Override
            public void scanningType(String cls) {
                trace.scanning(cls);
            }

            @Override
            public void usesClass(String cls) {
                if (cls == null) return;
                aiAcc.consume(cls);
                sawCatalogClass(cls);
                if (cls.indexOf("com/codename1/calendar/LocalCalendarSource") == 0) {
                    usesCalendarApi = true;
                    trace.saw("calendar", cls);
                }
                // classesDir only, and deliberately so. Reviewers read the
                // database scan beside this one -- which passes buildinRes
                // as well -- and conclude a cn1lib's reference would be
                // invisible here. It would not: CN1BuildMojo.mergeJars
                // merges EVERY compile-classpath element except
                // codenameone-core and java-runtime into the
                // -jar-with-dependencies.jar that becomes dist.jar, so a
                // library's classes arrive already merged with the
                // application's own and are walked as loose classes. What
                // reaches buildinRes is native input -- framework zips,
                // static archives, the port's own sources -- none of which
                // references a Java class.
                if (!usesContactPicker
                        && "com/codename1/contacts/ContactPicker".equals(cls)) {
                    usesContactPicker = true;
                }
                sawContacts(cls, null);
                if (!usesLocalNotifications && cls.indexOf("com/codename1/notifications/LocalNotification") == 0) {
                    usesLocalNotifications = true;
                }
                if (!usesPurchaseAPI && cls.indexOf("com/codename1/payment") == 0) {
                    usesPurchaseAPI = true;
                }
                // App review API (SKStoreReviewController). Gated on actual
                // usage so StoreKit.framework + the CN1_USE_APPREVIEW native
                // bridge are only linked when the app references the API.
                if (!usesSocketTls && IPhoneBuilder.reachesSocketTls(cls)) {
                    usesSocketTls = true;
                }
                if (!usesAppReview && cls.indexOf("com/codename1/appreview") == 0) {
                    usesAppReview = true;
                }
                // Wallet issuer-provisioning natives are only compiled in when
                // the app actually references the API (or enables the extension
                // via the ios.wallet.extension hint) - see CN1_INCLUDE_WALLET.
                if (!usesWalletApi && cls.indexOf("com/codename1/payment/Wallet") == 0) {
                    usesWalletApi = true;
                }
                // Apple Pay natives, PassKit and the in-app-payments
                // entitlement only for apps that reference PlatformPay.
                if (cls.indexOf("com/codename1/payment/PlatformPay") == 0) {
                    usesPlatformPay = true;
                    trace.saw("applePay", cls);
                }
                if (cls.indexOf("com/codename1/security/") == 0) {
                    // com.codename1.security contains two distinct API
                    // families that toggle different bits of the iOS
                    // build. Biometrics + SecureStorage need the
                    // LocalAuthentication.framework linkage; the crypto
                    // primitives need the CN1Crypto.{h,m} #defines and
                    // an Info.plist export-compliance entry.
                    String shortName = cls.substring("com/codename1/security/".length());
                    boolean isBiometric =
                            shortName.startsWith("Biometric")
                         || shortName.equals("SecureStorage")
                         || shortName.equals("AuthenticationOptions");
                    if (isBiometric) {
                        usesBiometrics = true;
                    } else {
                        usesCryptoAPI = true;
                    }
                }
                if (cls.indexOf("com/codename1/io/oidc/") == 0) {
                    // OidcClient verifies ID-token signatures through the crypto
                    // natives. An application that names only the OIDC classes used
                    // to get the CN1Crypto stubs, and every signature check failed
                    // with code -5 (CN1_CRYPTO_E_UNSUPPORTED).
                    usesCryptoAPI = true;
                }
                // Deliberately not scanned here. This callback cannot say which class made
                // the reference, and the tree it walks is the application merged with the
                // framework, where Display alone carries openOrCreate(String, DatabaseConfig)
                // -- so both database gates would answer yes for every application ever built.
                // scanForDatabaseUsage below attributes the reference instead.
                if (cls.indexOf("com/codename1/nfc/") == 0) {
                    usesNfc = true;
                    trace.saw("nfc", cls);
                    if (cls.equals("com/codename1/nfc/HostCardEmulationService")) {
                        usesNfcHce = true;
                        trace.saw("nfcHce", cls);
                    }
                }
                // First-class Bluetooth (com.codename1.bluetooth.*).
                // Gated on actual usage so CoreBluetooth and the
                // CN1Bluetooth natives are only linked/compiled for apps
                // that reference the API. The peripheral flag keys on
                // the permission-aligned le/server/ package so the
                // bluetooth-peripheral background mode is only ever
                // offered to apps that actually advertise.
                if (cls.indexOf("com/codename1/bluetooth/") == 0) {
                    usesBluetooth = true;
                    trace.saw("bluetooth", cls);
                    if (cls.indexOf("com/codename1/bluetooth/le/server/") == 0) {
                        usesBluetoothPeripheral = true;
                    }
                }
                // First-class health (com.codename1.health.*). The
                // store flag is what gates HealthKit, its entitlement
                // and the privacy-string requirement; the sensors
                // subpackage is ordinary BLE and must not trigger any
                // of that.
                if (cls.indexOf("com/codename1/health/") == 0) {
                    usesHealth = true;
                    // The facade itself is not evidence of the store:
                    // the documented sensor-only flow is
                    // Health.getInstance().getSensors(), which the
                    // scanner reports with com/codename1/health/Health
                    // as the owner. Treating that as store usage failed
                    // the build for BLE-only apps over Health Connect
                    // hints they have no use for. The usesClassMethod
                    // hook below decides for the facade.
                    // The value types are exempt for the same reason the
                    // sensors package is: a sensor callback is handed a
                    // HealthSample and reading a number off it names
                    // QuantitySample, so counting those as store use linked
                    // HealthKit into a BLE-only binary and put it through
                    // health processing it never asked for.
                    if (cls.indexOf("com/codename1/health/sensors/") != 0
                            && !"com/codename1/health/Health".equals(cls)
                            && !isSharedHealthModel(cls)) {
                        usesHealthStore = true;
                    }
                    if (cls.indexOf("com/codename1/health/workout/") == 0) {
                        usesHealthWorkout = true;
                        trace.saw("healthData", cls);
                        // The update string, matching the getWorkouts()
                        // hook. usesHealthWorkout alone drove nothing,
                        // and a workout-only app shipped without any
                        // purpose string and was refused when it asked
                        // HealthKit for access.
                        //
                        // Not the share string: naming
                        // WorkoutConfiguration says no more about
                        // reading than calling getWorkouts() does, and
                        // nothing in the package reads.
                        usesHealthWrite = true;
                        trace.saw("healthWrite", cls);
                        trace.saw("healthData", cls);
                    }
                }
                // Low-level camera API (com.codename1.camera.*). Gated on
                // actual usage -- NOT on the camera privacy description --
                // so the old modal Capture API (which only sets
                // INCLUDE_CAMERA_USAGE) does not pull in the new
                // AVFoundation-based CN1Camera natives.
                if (!usesCn1Camera
                        && (cls.indexOf("com/codename1/camera/") == 0
                            || isCameraBackedVisionClass(cls))) {
                    usesCn1Camera = true;
                }
                // Augmented reality (com.codename1.ar.*). Gated on actual
                // usage so ARKit/SceneKit and the CN1AR natives are only
                // built for apps that reference the AR API.
                if (cls.indexOf("com/codename1/call/session/") == 0) {
                    usesCallSession = true;
                    trace.saw("call", cls);
                }
                if (cls.indexOf("com/codename1/call/voip/") == 0) {
                    usesCallVoip = true;
                    trace.saw("call", cls);
                    trace.saw("callVoip", cls);
                    trace.saw("push", cls);
                }
                if (cls.indexOf("com/codename1/call/directory/") == 0) {
                    usesCallDirectory = true;
                    trace.saw("callDirectory", cls);
                }
                if (cls.indexOf("com/codename1/webrtc/") == 0) {
                    usesWebRtc = true;
                }
                if (cls.indexOf("com/codename1/payment/terminal/tap/") == 0) {
                    usesTapToPay = true;
                    trace.saw("tapToPay", cls);
                }
                if (cls.indexOf("com/codename1/vpn/profile/") == 0) {
                    usesManagedVpn = true;
                    trace.saw("vpn", cls);
                }
                if (cls.indexOf("com/codename1/vpn/tunnel/") == 0) {
                    usesCustomTunnel = true;
                    trace.saw("vpnTunnel", cls);
                }
                if (cls.indexOf("com/codename1/nearby/ranging/") == 0) {
                    usesNearbyRanging = true;
                    trace.saw("nearbyRanging", cls);
                }
                if (cls.indexOf("com/codename1/nearby/transport/") == 0) {
                    usesNearbyTransport = true;
                    trace.saw("nearbyTransport", cls);
                }
                if (cls.indexOf("com/codename1/nearby/companion/") == 0) {
                    usesNearbyCompanion = true;
                }
                if (!usesCn1Ar && cls.indexOf("com/codename1/ar/") == 0) {
                    usesCn1Ar = true;
                }
                if (!usesCn1Vision && isVisionAnalyzerClass(cls)) {
                    usesCn1Vision = true;
                }
                if (!usesCn1Language && isLanguageFeatureClass(cls)) {
                    usesCn1Language = true;
                }
                if (!usesCn1Inference
                        && "com/codename1/ai/inference/InferenceSession".equals(cls)) {
                    usesCn1Inference = true;
                }
                // Apple CarPlay (com.codename1.car.*). Gated on actual usage so the
                // CarPlay scene/entitlement/framework are only added for apps that
                // build an in-car experience.
                if (cls.indexOf("com/codename1/car/") == 0) {
                    usesCar = true;
                    trace.saw("carPlay", cls);
                }
                // Smart home (com.codename1.home.*). Gated on actual usage so
                // HomeKit, its entitlement and the CN1SmartHome natives are only
                // added for apps that reference the API.
                if (cls.indexOf("com/codename1/home/") == 0
                        && !isSmartHomeSetupPayload(cls)) {
                    usesSmartHome = true;
                    if (cls.indexOf("com/codename1/home/commissioning/") == 0
                            && !SmartHomeManifestFragments
                                    .isCommissioningCapabilityType(cls)) {
                        // Commissioner and CommissioningStyle are left out: an
                        // app asking whether it COULD add an accessory names
                        // both and may never add one, and the answer used to
                        // cost it MatterSupport, a restricted entitlement, an
                        // app group, an extension target and a raised floor.
                        // The Commissioner call decides it instead, below.
                        usesHomeCommissioning = true;
                        trace.saw("homeKit", cls);
                        trace.saw("matter", cls);
                        // The entitlement commissioning earns is applied
                        // below rather than here, because it is only
                        // earned when commissioning is actually built:
                        // ios.home.commissioning=false is not known yet
                        // at scan time, and an app that set it would
                        // otherwise be made to declare a HomeKit purpose
                        // string and carry a restricted entitlement for
                        // machinery it explicitly turned off.
                    } else if (!"com/codename1/home/SmartHome".equals(cls)
                            && !isSmartHomeAvailabilityType(cls)
                            && !SmartHomeManifestFragments
                                    .isCommissioningCapabilityType(cls)) {
                        // Naming any type beyond the facade and the
                        // capability enums means the app is working with
                        // accessories. The facade alone is decided by the
                        // usesClassMethod hook below, because
                        // SmartHome.getAvailability() and SmartHome.read()
                        // are the same class reference and only one of
                        // them needs an entitlement.
                        usesHomeAccessoryData = true;
                        trace.saw("homeKit", cls);
                    }
                }
                // External surfaces (com.codename1.surfaces.*): home-screen widgets
                // and live activities. Gated on actual usage so the CN1Widgets
                // extension / app group / CN1_USE_WIDGETS natives are only added for
                // apps that publish external surfaces.
                if (cls.indexOf("com/codename1/surfaces/") == 0) {
                    usesSurfaces = true;
                    trace.saw("surfaces", cls);
                }
                // Document provider (com.codename1.documents.*): the app's content shown in
                // the system file browser. Gated on actual usage so the CN1Documents
                // extension / app group / CN1_USE_DOCUMENTS natives are only added for apps
                // that publish documents.
                if (cls.indexOf("com/codename1/documents/") == 0) {
                    usesDocuments = true;
                    trace.saw("documents", cls);
                }
                // Invite attribution (com.codename1.analytics.invite). Both entry points,
                // because an app can reference either alone: the button without the facade,
                // or the facade without the button.
                if ((cls.indexOf("com/codename1/analytics/invite/") == 0
                            || "com/codename1/components/InviteButton".equals(cls))) {
                    usesInvites = true;
                    trace.saw("invites", cls);
                }
                // State restoration and continuity (com.codename1.continuity.*). Gated on
                // actual usage so the CN1_USE_CONTINUITY natives and the NSUserActivityTypes
                // entry are only added for apps that hand work between devices.
                //
                // A cn1lib needs no separate pass, and must not get one. CN1BuildMojo merges
                // every compile-classpath element into one jar-with-dependencies and submits
                // that as dist.jar (blacklisting only codenameone-core and java-runtime), so
                // library code reaches the server already indistinguishable from the app's
                // own and is walked by this scan. Folding buildinRes in the way the call/VPN
                // pair does would also be actively wrong here: Navigation calls
                // Continuity.routeStackChanged, so the framework's own classes name this
                // package, and LibraryClassPrefixScan only filters classes INSIDE the scanned
                // prefix -- it would report usage for every app ever built and demand an
                // iCloud entitlement that fails codesigning wherever the App ID lacks it.
                if (!usesContinuity && cls.indexOf("com/codename1/continuity/") == 0) {
                    usesContinuity = true;
                }
                // The synced store, which is the only half that costs an entitlement. Its own
                // package, so this prefix is a strict extension of the one above and both
                // flags are set for an app that uses it -- which is correct: the store needs
                // the native define too.
                if (cls.indexOf("com/codename1/continuity/sync/") == 0) {
                    usesContinuitySync = true;
                    trace.saw("continuitySync", cls);
                }
                // Phone-to-watch link (com.codename1.wearable.*). Gated on actual usage
                // so WatchConnectivity.framework and the CN1_USE_WATCHCONNECTIVITY
                // natives are only added for apps that talk to their watch app.
                if (!usesWearable && cls.indexOf("com/codename1/wearable/") == 0) {
                    usesWearable = true;
                }
                // App intents (com.codename1.intents.*). Gated on actual usage so
                // CoreSpotlight.framework, the CN1_USE_INTENTS natives and the generated
                // Swift declarations are only added for apps that expose something to
                // Siri or device search.
                if (!usesIntents && cls.indexOf("com/codename1/intents/") == 0) {
                    usesIntents = true;
                }
                // OidcClient + SystemBrowser rely on
                // ASWebAuthenticationSession (AuthenticationServices.framework,
                // iOS 12+).
                if (!usesOidc && cls.indexOf("com/codename1/io/oidc/") == 0) {
                    usesOidc = true;
                }
                // Sign in with Apple (ASAuthorizationAppleIDProvider) lives
                // in the same framework and only matters when the user
                // actually references AppleSignIn.
                if (cls.indexOf("com/codename1/social/AppleSignIn") == 0) {
                    usesAppleSignIn = true;
                    trace.saw("appleSignIn", cls);
                }
                // WebAuthn / passkeys (ASAuthorizationPlatformPublicKeyCredentialProvider)
                // also lives in AuthenticationServices.framework. Same gate
                // strategy: only enable the native bridge when the app
                // references com.codename1.io.webauthn.*
                if (!usesWebauthn
                        && cls.indexOf("com/codename1/io/webauthn/") == 0) {
                    usesWebauthn = true;
                }
                if (cls.indexOf("com/codename1/io/wifi/WiFi") == 0
                        && !cls.equals("com/codename1/io/wifi/WiFiDirect")) {
                    // WiFi info or scan/connect. iOS has no scan API so
                    // the WiFi entitlement we inject is hotspot config +
                    // wifi-info; we treat any use as info-capable and
                    // upgrade to hotspot config only when scan/connect
                    // is referenced (detected via method scan below).
                    usesWifiInfo = true;
                    trace.saw("wifiInfo", cls);
                }
                if (cls.indexOf("com/codename1/io/bonjour/") == 0) {
                    usesBonjour = true;
                    trace.saw("bonjour", cls);
                }
                // WiFi Direct / USB on iOS: not supported. We
                // intentionally do not inject entitlements -- the runtime
                // stub returns "unsupported" at call time.
            }

            @Override
            public void usesClassMethodWithBooleanArgument(String cls,
                    String method, Boolean value) {
                // Sensor write-through is HealthKit use. An app enables
                // it with SensorSessionOptions.setWriteToStore(true)
                // and need never name HealthStore, so the
                // sensors-package exemption -- there so a BLE-only app
                // is not linked against HealthKit -- hid the one call
                // in that package that genuinely needs it, and the
                // build omitted the framework, the entitlement and the
                // purpose-string check.
                //
                // The argument decides it, which is why this is not in
                // usesClassMethod: an explicit setWriteToStore(false)
                // is a BLE-only app switching the store off, and
                // reading it as store use linked that app against
                // HealthKit and demanded purpose strings for data it
                // had just declined to touch.
                // Asking for a fabric of this app's is what turns the
                // generated extension's commissioning implementation from
                // commented-out scaffolding into live code, and it ships
                // an operating-system Matter controller with it. The
                // argument decides it for the same reason it does above:
                // an explicit setCommissionToThisApp(false) is an app
                // saying it does NOT want that, and reading it as a
                // request would ship the controller to a build that had
                // just declined it.
                if ("com/codename1/home/commissioning/CommissioningRequest"
                        .equals(cls)
                        && "setCommissionToThisApp".equals(method)) {
                    if (value == null) {
                        // The argument is computed, so the build cannot
                        // tell what it will be. Collapsing that to "off"
                        // ships an app whose request is ignored; to "on"
                        // ships a Matter controller nobody asked for.
                        homeFabricAmbiguous = true;
                    } else if (value.booleanValue()) {
                        usesHomeOwnFabric = true;
                    } else {
                        usesHomeOwnFabricDeclined = true;
                    }
                }
                if (HealthManifestFragments.enablesSensorWriteThrough(
                        cls, method, value)) {
                    usesHealth = true;
                    usesHealthStore = true;
                    usesHealthWrite = true;
                    trace.saw("healthWrite", cls + "#" + method);
                    trace.saw("healthData", cls + "#" + method);
                    sensorWriteThrough = true;
                }
            }

            @Override
            public void usesClassMethod(String cls, String method) {
                // The catalog first: it decides frameworks and plist
                // entries for every feature, health included, and is
                // indifferent to what follows.
                aiAcc.consumeMethod(cls, method);
                if (PlatformFeatureCatalog.isLocalLlmCall(cls, method)) {
                    usesCn1LocalLlm = true;
                }
                if (PlatformFeatureCatalog.isSystemLlmUse(cls, method)) {
                    usesCn1SystemLlm = true;
                }
                // Display carries the contact picker too, and an app is
                // free to call it there instead of through ContactPicker.
                // The class reference cannot say so -- every app
                // references Display -- so the two entry points are named.
                // Missing one ships an iOS build with the picker compiled
                // out and every pick answering empty, while the same app
                // works on Android and in the simulator.
                if (!usesContactPicker
                        && "com/codename1/ui/Display".equals(cls)
                        && (method.indexOf("pickContacts") > -1
                            || method.indexOf("isContactPickerSupported") > -1)) {
                    usesContactPicker = true;
                }
                sawContacts(cls, method);
                // Health.getStore()/getWorkouts() mean a real platform
                // store; Health.getSensors() means BLE only. The class
                // reference alone cannot tell them apart, so the facade
                // is decided here.
                // SmartHome.read()/write()/refresh() touch the home;
                // SmartHome.getAvailability() asks whether HomeKit exists and
                // reads nothing. Both are the same class reference, so the
                // entitlement decision has to be made here.
                if ("com/codename1/home/commissioning/Commissioner"
                        .equals(cls)) {
                    // isSupported() and getStyle() ask whether this
                    // platform can add an accessory; anything else adds
                    // one. The class reference alone cannot tell them
                    // apart, and the difference is an entire generated
                    // extension target.
                    if (SmartHomeManifestFragments
                            .isCommissioningCall(method)) {
                        usesHomeCommissioning = true;
                        trace.saw("homeKit", cls + "#" + method);
                        trace.saw("matter", cls + "#" + method);
                    }
                }
                if ("com/codename1/home/SmartHome".equals(cls)) {
                    usesSmartHome = true;
                    if (SmartHomeManifestFragments.isAccessoryDataCall(method)) {
                        usesHomeAccessoryData = true;
                        trace.saw("homeKit", cls + "#" + method);
                    }
                }
                if ("com/codename1/health/Health".equals(cls)) {
                    usesHealth = true;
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
                    }
                    if (method.startsWith("getWorkouts")) {
                        usesHealthWorkout = true;
                        trace.saw("healthData", cls + "#" + method);
                        // The update string, as the Android hook demands the
                        // write direction. The class-reference branch sets this
                        // when a workout type is named, but an app that calls
                        // getWorkouts() and passes the facade around as Object
                        // never names one -- and was entitled for HealthKit with
                        // no string at all, so its first authorization request
                        // was refused.
                        //
                        // Not the share string: nothing in the workout package
                        // reads. The rollup is computed from the samples the app
                        // fed in, and end() writes them. Asking for a read
                        // purpose string an app cannot justify is the kind of
                        // over-declaration App Review pushes back on, and the
                        // build refused to proceed without it.
                        usesHealthWrite = true;
                        trace.saw("healthWrite", cls + "#" + method);
                        trace.saw("healthData", cls + "#" + method);
                    }
                    if (method.startsWith("getSensors")) {
                        // Same reason as Android: the sensor layer is
                        // built on the public bluetooth API, so an app
                        // that only calls getSensors() would otherwise
                        // ship without CoreBluetooth linked or
                        // CN1_INCLUDE_BLUETOOTH set.
                        usesBluetooth = true;
                        trace.saw("bluetooth", cls + "#" + method);
                    }
                }
                if (cls.indexOf("com/codename1/health/HealthStore") == 0) {
                    // Writing needs a separate privacy string from
                    // reading, and observers need a separate
                    // entitlement, so both are detected rather than
                    // assumed from mere health usage.
                    if (method.startsWith("write")
                            || method.startsWith("delete")) {
                        usesHealthWrite = true;
                        trace.saw("healthWrite", cls + "#" + method);
                        trace.saw("healthData", cls + "#" + method);
                    }
                    // Reading needs NSHealthShareUsageDescription and
                    // writing needs NSHealthUpdateUsageDescription.
                    // They are not interchangeable: iOS kills the app
                    // when it reads without the share string, so a
                    // read-only app that declared only the update
                    // string must not be waved through.
                    if (method.startsWith("read")
                            || method.startsWith("aggregate")
                            || method.startsWith("subscribe")
                            || method.startsWith("drainChanges")
                            || method.startsWith("hasAnyData")
                            || method.startsWith("requestAuthorization")) {
                        usesHealthRead = true;
                        trace.saw("healthRead", cls + "#" + method);
                        trace.saw("healthData", cls + "#" + method);
                    }
                    // Deliberately not set from subscribe() or
                    // drainChanges(). Neither registers an
                    // HKObserverQuery -- IOSHealthStore.doDrainChanges
                    // polls with sample queries -- so the
                    // background-delivery entitlement they used to
                    // trigger bought nothing, while demanding a
                    // provisioning-profile capability that a
                    // polling-only app has no reason to hold. Getting
                    // that wrong fails codesign with an opaque
                    // message. The explicit build hint still turns it
                    // on, for an app that knows it wants it.
                    // requestAuthorization takes a HealthAccess list whose
                    // contents the scanner cannot see, and asking for any
                    // write access needs the update string. Requiring both
                    // descriptions is the conservative reading; the
                    // alternative is a build that passes and an app that
                    // iOS kills the moment it requests share access.
                    if (method.startsWith("requestAuthorization")) {
                        usesHealthWrite = true;
                        trace.saw("healthWrite", cls + "#" + method);
                        trace.saw("healthData", cls + "#" + method);
                    }
                }
                if (cls.indexOf("com/codename1/calendar/LocalCalendarSource") == 0
                        || (cls.indexOf("com/codename1/calendar/CalendarManager") == 0
                        && (method.indexOf("getLocalSource") >= 0
                        || method.indexOf("getSources") >= 0))
                        || (cls.indexOf("com/codename1/ui/Display") == 0
                        && method.indexOf("getLocalCalendarSource") >= 0)) {
                    usesCalendarApi = true;
                    trace.saw("calendar", cls + "#" + method);
                }
                if (cls.indexOf("com/codename1/calendar/CalendarSource") == 0
                        || cls.indexOf("com/codename1/calendar/LocalCalendarSource") == 0) {
                    if (method.indexOf("Task") >= 0 || method.indexOf("Tasks") >= 0) {
                        usesCalendarTaskApi = true;
                    }
                    if (method.indexOf("Event") >= 0 || method.indexOf("Events") >= 0
                            || method.indexOf("FreeBusy") >= 0
                            || method.indexOf("Invitation") >= 0) {
                        usesCalendarEventApi = true;
                    }
                }
                if (cls.equals("com/codename1/io/wifi/WiFi")
                        && (method.indexOf("connect") > -1
                            || method.indexOf("disconnect") > -1)) {
                    usesWifiHotspotConfig = true;
                    trace.saw("wifiHotspot", cls + "#" + method);
                }
                // Apps that call the low-level CN/Display review entry point
                // directly (without the com.codename1.appreview facade) still
                // need StoreKit + the native bridge.
                if (!usesAppReview
                        && (cls.equals("com/codename1/ui/CN") || cls.equals("com/codename1/ui/Display"))
                        && method.indexOf("equestNativeInAppReview") > -1) {
                    usesAppReview = true;
                }
            }
        };
    }

    static boolean isSmartHomeSetupPayload(String cls) {
        return "com/codename1/home/commissioning/SetupPayload".equals(cls)
                || cls.indexOf(
                        "com/codename1/home/commissioning/SetupPayload$") == 0;
    }

    static boolean isSmartHomeAvailabilityType(String cls) {
        return "com/codename1/home/HomeAvailability".equals(cls)
                || "com/codename1/home/HomeBackend".equals(cls)
                || "com/codename1/home/HomeAuthorizationStatus".equals(cls)
                || "com/codename1/home/HomeError".equals(cls)
                || "com/codename1/home/HomeException".equals(cls)
                || "com/codename1/home/HomeConfigurationException".equals(cls);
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
                // Same exemption as the Android scanner, for the same
                // reason. A BLE-only listener branching on
                // getType().getKind(), or asking a unit for its dimension,
                // makes a direct enum reference -- and here the cost is
                // HealthKit linked and CN1_INCLUDE_HEALTH enabled for an app
                // that never opens the store, which on iOS also means the
                // HealthKit entitlement and the privacy usage strings the
                // build demands with it.
                || "com/codename1/health/HealthDataKind".equals(cls)
                || "com/codename1/health/HealthUnitDimension".equals(cls);
    }

    static boolean isVisionAnalyzerClass(String cls) {
        return "com/codename1/ai/vision/TextRecognizer".equals(cls)
                || "com/codename1/ai/vision/BarcodeScanner".equals(cls)
                || "com/codename1/ai/vision/CodeScanner".equals(cls)
                || "com/codename1/ai/vision/FaceDetector".equals(cls)
                || "com/codename1/ai/vision/ImageLabeler".equals(cls)
                || "com/codename1/ai/vision/PoseDetector".equals(cls)
                || "com/codename1/ai/vision/SelfieSegmenter".equals(cls)
                || "com/codename1/ai/vision/DocumentScanner".equals(cls);
    }

    /// The vision classes that drive the camera themselves. An app using one
    /// of these never names {@code com.codename1.camera} directly, so without
    /// this the AVFoundation natives behind the preview would be left out of
    /// the build.
    ///
    /// @param cls internal-form class name seen by the scan
    /// @return whether referencing it means the app opens a camera
    static boolean isCameraBackedVisionClass(String cls) {
        return "com/codename1/ai/vision/CodeScanner".equals(cls)
                || "com/codename1/ai/vision/VisionCameraView".equals(cls);
    }

    static boolean isLanguageFeatureClass(String cls) {
        return "com/codename1/ai/language/LanguageIdentifier".equals(cls)
                || "com/codename1/ai/language/Translator".equals(cls)
                || "com/codename1/ai/language/SmartReply".equals(cls);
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
        usesWebRtc |= found.contains("com/codename1/webrtc/");
        usesTapToPay |= found.contains("com/codename1/payment/terminal/tap/");
        return found;
    }

    /// Escapes the three characters that cannot sit in plist text content.
    ///
    /// Small and local rather than borrowed: the neighbouring builders each
    /// keep a private one, and a service UUID from a build hint is arbitrary
    /// text until something says otherwise.
    ///
    /// #### Parameters
    ///
    /// - `value`: the text
    ///
    /// #### Returns
    ///
    /// the escaped text
    /// Adds the nearby service types to the app's Bonjour array, MERGING
    /// with whatever is already declared rather than replacing it.
    ///
    /// Written through the `ios.NSBonjourServices` hint, the same route Matter
    /// commissioning uses, and NOT through `ios.plistInject`. The plist
    /// renderer emits the generated array only when the injected fragment has
    /// no `NSBonjourServices` key of its own -- a plist carrying the key twice
    /// keeps neither value reliably -- so injecting the key here silently
    /// suppressed every service the app had already declared. An app that
    /// commissions Matter accessories and also uses nearby transport lost
    /// `_matter._tcp.` and `_matterc._udp.` that way, and iOS then drops the
    /// mDNS traffic those need.
    ///
    /// A project that owns the key through `ios.plistInject` is refused
    /// rather than rewritten, again as Matter does: the fragment is the
    /// developer's own XML and reformatting it here would be guessing.
    ///
    /// @param request the build request
    /// @param serviceTypes the folded service types this app advertises
    /// @param usesBonjour whether the app also uses com.codename1.io.bonjour
    void mergeNearbyBonjourServices(BuildRequest request,
            List<String> serviceTypes, boolean usesBonjour)
            throws BuildException {
        // The com.codename1.io.bonjour block further down seeds _http._tcp.
        // only when the hint is still unset, which is its way of leaving a
        // project that named its own types alone. This merge runs FIRST and
        // creates the hint, so it would have taken that default away from an
        // app that uses both APIs and set nothing -- leaving the ordinary
        // Bonjour API unable to discover anything on iOS 14 and later.
        boolean seedHttp = usesBonjour
                && request.getArg("ios.NSBonjourServices", null) == null;
        List<String> needed = new ArrayList<String>();
        if (seedHttp) {
            needed.add("_http._tcp.");
        }
        for (int i = 0; i < serviceTypes.size(); i++) {
            // MultipeerConnectivity uses both transports for one service.
            needed.add("_" + serviceTypes.get(i) + "._tcp.");
            needed.add("_" + serviceTypes.get(i) + "._udp.");
        }
        if (WatchNativeBuilder.injectedPlistKeys(request)
                .contains("NSBonjourServices")) {
            List<String> declared = WatchNativeBuilder
                    .injectedPlistStringArray(request, "NSBonjourServices");
            List<String> missing = new ArrayList<String>();
            for (String service : needed) {
                if (!bonjourListed(declared, service)) {
                    missing.add(service);
                }
            }
            if (!missing.isEmpty()) {
                throw new BuildException(
                        "This app uses com.codename1.nearby.transport and "
                        + "declares NSBonjourServices through ios.plistInject, "
                        + "but that array does not list " + missing + ". iOS "
                        + "drops mDNS traffic for a service type the plist "
                        + "does not name, so the app would find no peers. Add "
                        + "those entries to the array in ios.plistInject, or "
                        + "remove the key from it and let the build declare "
                        + "the array through ios.NSBonjourServices.");
            }
            return;
        }
        String bonjour = request.getArg("ios.NSBonjourServices", "");
        List<String> existing = new ArrayList<String>();
        for (String entry : bonjour.split("[,;]")) {
            existing.add(entry.trim());
        }
        for (String service : needed) {
            if (bonjourListed(existing, service)) {
                continue;
            }
            existing.add(service);
            bonjour = bonjour.trim().length() == 0 ? service
                    : bonjour.trim() + "," + service;
        }
        request.putArgument("ios.NSBonjourServices", bonjour);
    }

    /// True when a Bonjour service type is already in a list, with or without
    /// its trailing dot -- both spellings appear in the wild and name the
    /// same service.
    static boolean bonjourListed(List<String> declared,
            String service) {
        String bare = service.endsWith(".")
                ? service.substring(0, service.length() - 1) : service;
        for (String entry : declared) {
            String trimmed = entry == null ? "" : entry.trim();
            if (trimmed.equals(service) || trimmed.equals(bare)) {
                return true;
            }
        }
        return false;
    }

    void applyCatalogPlistEntry(BuildRequest request,
                                        String[] plistEntry) {
        String privacyKey = plistEntry[0];
        String requestKey = "ios." + privacyKey;
        String value = request.getArg(requestKey, null);
        if (value == null) {
            value = plistEntry[1];
            request.putArgument(requestKey, value);
        }
        if (value != null
                && !privacyUsageDescriptions.containsKey(privacyKey)) {
            privacyUsageDescriptions.put(privacyKey, value);
        }
    }

    /// Treats a blank hint as missing.
    static String trimToNull(String v) {
        if (v == null) {
            return null;
        }
        String t = v.trim();
        return t.length() == 0 ? null : t;
    }

    boolean phoneUsesHealthData(BuildRequest request) {
        // App-wide, which is the grain the API scan works at and the grain this answer is
        // reported at. A per-root reachability walk used to narrow it per target; it was deleted
        // because the thing it protected against does not exist. ParparVM copies every non-class
        // file on the classpath into its output verbatim, so a native .m is staged and compiled
        // for whichever target lists it whether or not any Java stub references it -- the walk
        // never prevented the build failure it was written for. A native that cannot compile for
        // watchOS is guarded with TARGET_OS_WATCH in its own source, as the port guards its own in
        // 71 files, and watchNative.health overrides this answer when the scan is wrong.
        return usesHealthRead || usesHealthWrite || usesHealthWorkout
                || healthCapabilityDeclared(request);
    }

    /// HealthKit asked for explicitly, by any of its spellings.
    boolean healthCapabilityDeclared(BuildRequest request) {
        return
                // The parent entitlement asked for outright. Enumerating only the two
                // sub-capabilities missed the plainest declaration of all: a project with native
                // health code that says com.apple.developer.healthkit=true and supplies its purpose
                // string. The phone kept the entitlement it was handed and the watch, signed
                // independently, went without it.
                "true".equalsIgnoreCase(request.getArg(
                        "ios.entitlements.com.apple.developer.healthkit", "false"))
                || healthCapabilityRequested(request, "ios.health.backgroundDelivery",
                        "background-delivery")
                || healthCapabilityRequested(request, "ios.health.recalibrateEstimates",
                        "recalibrate-estimates");
    }

    /// A HealthKit sub-capability requested under either spelling: the short alias, or the
    /// canonical entitlement key written out in full. The generic renderer emits whatever is in the
    /// `ios.entitlements.*` namespace, so a project that used the long spelling got its
    /// sub-capability emitted while a gate reading only the aliases left the parent entitlement
    /// off -- the unsignable set the aliases exist to avoid, reached by the other spelling.
    static boolean healthCapabilityRequested(BuildRequest request, String alias,
            String suffix) {
        return "true".equalsIgnoreCase(request.getArg(alias, "false"))
                || "true".equalsIgnoreCase(request.getArg(
                        "ios.entitlements.com.apple.developer.healthkit." + suffix, "false"));
    }

    /// Whether `cls` is a health value type rather than the store.
    ///
    /// These travel through the BLE sensor layer, which needs no HealthKit
    /// entitlement, no framework and no purpose string.
    /**
     * Whether a {@code com.codename1.home} class is one an app can name while
     * only asking whether smart home is <b>available</b>.
     *
     * <p>The distinction earns its keep because the HomeKit entitlement has to
     * be granted on the App ID: an app that renders "smart home is not
     * supported on this device" and nothing else would otherwise be handed an
     * entitlement its profile does not carry, and fail codesigning for a
     * capability it never wanted. Exactly the trap the HealthKit block
     * documents.</p>
     *
     * <p>The capability enums are what such an app touches: it reads an
     * availability, branches on it, and possibly shows a typed error. None of
     * that reaches an accessory.</p>
     */
    /**
     * Whether {@code cls} is the Matter setup-payload parser, which needs
     * nothing from the platform.
     *
     * <p>It lives in {@code com.codename1.home.commissioning} because that is
     * where it belongs to a reader, but it is pure Java: it parses an
     * {@code MT:} QR string or a manual pairing code and checksums it, and it
     * never reaches a bridge, a native or an ecosystem SDK. An app that scans
     * a code and tells the user it is malformed -- before deciding whether to
     * commission at all, or to hand it to a hub over the network -- is doing
     * exactly that and nothing more.</p>
     *
     * <p>Without this exemption the package prefix alone would make such an
     * app declare a HomeKit purpose string, carry the restricted HomeKit and
     * Matter entitlements, own an app group and ship a generated
     * commissioning extension. It would fail the build for want of the
     * purpose string, or codesigning for want of the entitlement on its App
     * ID -- for a string parser.</p>
     */
    /**
     * Whether this build commissions onto a Matter fabric of the app's own.
     *
     * <p>Read in two places -- the define that decides what a successful flow
     * means, and the extension generator that decides what the flow does --
     * and they have to agree, so the decision lives in one place.</p>
     *
     * @param request the build request
     * @return true when the scanner saw the call or the hint asks for it
     */
    boolean matterOwnFabric(BuildRequest request)
            throws BuildException {
        String hint = request.getArg("ios.home.commissioning.fabric", null);
        if (hint != null) {
            // The hint settles it, whatever the code says: it exists for the
            // build whose call the scanner cannot read, and a developer who
            // wrote it down has answered the question this refuses over.
            //
            // Which is exactly why a typo cannot mean "no". Read as a plain
            // boolean, "treu" silently selected the ecosystem-only build and
            // overruled a setCommissionToThisApp(true) the scanner HAD seen,
            // so the app shipped without the controller it asked for and
            // nothing said why.
            String settled = hint.trim();
            if (!"true".equalsIgnoreCase(settled)
                    && !"false".equalsIgnoreCase(settled)) {
                throw new BuildException(
                        "ios.home.commissioning.fabric must be true or false,"
                        + " got '" + hint + "'. It decides whether this build"
                        + " ships a Matter controller and commissions"
                        + " accessories onto a fabric of your own, and it is"
                        + " read in preference to the code -- so a value"
                        + " neither this nor that would quietly build the"
                        + " opposite of what the app asked for.");
            }
            return "true".equalsIgnoreCase(settled);
        }
        if (homeFabricAmbiguous || (usesHomeOwnFabric
                && usesHomeOwnFabricDeclined)) {
            throw new BuildException(
                    "This app calls"
                    + " CommissioningRequest.setCommissionToThisApp() with"
                    + (homeFabricAmbiguous ? " a value this build cannot read"
                            : " both true and false")
                    + ", and the answer has to be the same for the whole"
                    + " build: the machinery that commissions onto a fabric"
                    + " of your own is an app extension generated now and run"
                    + " outside your process, so nothing at run time can turn"
                    + " it on or off per accessory.\n"
                    + "  Set ios.home.commissioning.fabric=true to build with"
                    + " it, or =false to build without it. The build hint is"
                    + " read in preference to the code, so the call can stay"
                    + " where it is.");
        }
        return usesHomeOwnFabric;
    }

    /**
     * Resolves the document provider hints. Unlike surfaces this needs no build-time manifest:
     * the tree is published at runtime and nothing about it is compiled into the native app, so
     * the only build-time decisions are the App Group, the name the location carries in the file
     * browser and the extension's deployment target.
     */
    void parseDocumentProviderHints(BuildRequest request) throws BuildException {
        // Two ways in, because two things need to agree. The classpath scan is the automatic
        // one and matches how surfaces decides. The explicit hint exists because the tools that
        // cannot read bytecode -- the Certificate Wizard, which creates the extension's App ID
        // and profile, and the signing preflight, which refuses a build that lacks them -- have
        // no other way to know this project wants the extension. Honouring it here is what keeps
        // those two from acting on an extension this builder would never have generated.
        documentProviderEnabled = (usesDocuments
                        || "true".equals(request.getArg("ios.documentProvider.enabled", "false")))
                && !"false".equals(request.getArg("ios.documentProvider.extension", "true"));
        if (documentProviderEnabled && !usesDocuments) {
            // cn1-rule: NotesOnlyFirst - the hint is named only where it is the cause
            trace.hinted("documents", "ios.documentProvider.enabled");
        }
        if (!documentProviderEnabled) {
            // Either the app never touches com.codename1.documents and never asked for the
            // extension, or the developer opted out with ios.documentProvider.extension=false.
            // In both cases the iOS lowering is skipped entirely and the API stays an inert
            // no-op at runtime.
            return;
        }
        String hintAppGroup = request.getArg("ios.documentProvider.appGroup", null);
        documentsAppGroup = hintAppGroup != null && hintAppGroup.length() > 0
                ? hintAppGroup : "group." + request.getPackageName();
        if (!isAppGroupIdentifier(documentsAppGroup)) {
            // Apple rejects the entitlement rather than the build, so this would otherwise
            // surface as a signing failure naming neither the hint nor the value. The whole
            // syntax is checked, not just the prefix: this value is written into the app plist,
            // the extension's plist and its entitlements, so a character that is significant in
            // XML produces a malformed file long before anything gets as far as signing.
            throw new BuildException("ios.documentProvider.appGroup must be an App Group "
                    + "identifier -- 'group.' followed by dot-separated alphanumeric segments, "
                    + "hyphens allowed (an Apple requirement); found '" + documentsAppGroup + "'");
        }
        // Decided here rather than when the target is generated, so the plist key below cannot
        // depend on which of the two runs first. It is the same comparison
        // IOSDocumentProviderExtensionBuilder makes when it picks which provider to emit.
        documentsUsesReplicatedApi = IOSDocumentProviderExtensionBuilder.compareVersions(
                request.getArg("ios.documentProvider.deploymentTarget",
                        IOSDocumentProviderExtensionBuilder.MIN_REPLICATED_IOS),
                IOSDocumentProviderExtensionBuilder.MIN_REPLICATED_IOS) >= 0;
        documentsDisplayName = request.getArg("ios.documentProvider.displayName",
                request.getDisplayName());
        if (documentsDisplayName == null || documentsDisplayName.length() == 0) {
            documentsDisplayName = request.getMainClass();
        }
    }

    /**
     * <p>An App Group identifier: {@code group.} followed by dot-separated segments of letters,
     * digits and hyphens.</p>
     *
     * <p>A positive pattern rather than a list of characters to reject, for the reason the Ruby
     * escaping beside it gives: the failure being prevented is "someone thought of a character I
     * did not". This value reaches an Info.plist, an entitlements file and the generated Ruby, so
     * the cost of a character nobody anticipated is a malformed file rather than a clear error.</p>
     */
    static boolean isAppGroupIdentifier(String value) {
        if (value == null || !value.startsWith("group.") || value.length() <= "group.".length()) {
            return false;
        }
        boolean segmentHasContent = false;
        for (int i = "group.".length(); i < value.length(); i++) {
            char c = value.charAt(i);
            if (c == '.') {
                if (!segmentHasContent) {
                    return false;
                }
                segmentHasContent = false;
            } else if ((c >= 'a' && c <= 'z') || (c >= 'A' && c <= 'Z')
                    || (c >= '0' && c <= '9') || c == '-') {
                segmentHasContent = true;
            } else {
                return false;
            }
        }
        return segmentHasContent;
    }

    /// Decides whether this build gets an invite App Clip, and under which
    /// app group.
    ///
    /// Called before the stub is written, because the stub is what registers
    /// the reader and it needs the group as a literal. The target generation
    /// runs much later and reads the same field, so the clip's entitlement and
    /// the application's registration cannot disagree -- they did while this
    /// was derived twice, and the symptom was a clip that stored a code into a
    /// container nothing read.
    ///
    /// @param request the build request, whose ios.app_groups is left alone
    ///                here; the enablement block adds the group
    void resolveInviteAppClipGroup(BuildRequest request) throws BuildException {
        inviteAppClipGroup = "";
        inviteAppClipTargetWanted = false;
        // Gated on usesInvites and NOTHING else, which is the point.
        //
        // Both hints here say "do not do this FOR me", and both were reading
        // as "turn the feature off". ios.invite.appClip says do not generate a
        // clip, which a developer sets when they ship one of their own;
        // ios.invite.universalLinks says do not inject the associated domain,
        // which they set when they manage the entitlement by hand. Either one
        // used to suppress the receiving side as well -- the app group, the
        // native define and the registration of IOSAppClipHandoff -- so a
        // correctly configured app whose own clip wrote the documented handoff
        // into the documented container had nothing reading it, and every iOS
        // install settled as no_match.
        //
        // What each hint governs is applied where that thing is done: the
        // domain append is guarded by universalLinks at its own call site, and
        // target generation by appClip just below.
        if (!usesInvites) {
            return;
        }
        String group = request.getArg("ios.invite.appGroup",
                InviteAppClipBuilder.defaultAppGroup(request.getPackageName()));
        group = group == null ? "" : group.trim();
        if (!group.startsWith("group.")) {
            throw new BuildException(
                    "ios.invite.appGroup must be an app group identifier starting "
                    + "\"group.\", got \"" + group + "\".");
        }
        inviteAppClipGroup = group;
        inviteAppClipTargetWanted =
                "true".equals(request.getArg("ios.invite.appClip", "true"));
    }

    /// Records a boolean CarPlay entitlement (e.g. com.apple.developer.carplay-audio) unless the
    /// project already set it explicitly, mirroring how the App Attest / Apple Sign-In entitlements
    /// are injected. The downstream entitlements generator emits these as &lt;true/&gt;.
    void putCarPlayEntitlement(BuildRequest request, String key) {
        if (request.getArg("ios.entitlements." + key, null) == null) {
            request.putArgument("ios.entitlements." + key, "true");
        }
    }

    /// The purpose strings the project declared as ios.NS*UsageDescription hints. The one for NFC
    /// is the only key of the family that does not start with NS.
    void collectPurposeStringHints(BuildRequest request) {
        for (String arg : request.getArgs()) {
            if ((arg.startsWith("ios.NS") || arg.startsWith("ios.NFC")) && arg.endsWith("UsageDescription")) {
                if (arg.toUpperCase().contains("PHOTOLIBRARY")) {
                    photoLibraryUsage = true;
                }
                privacyUsageDescriptions.put(arg.substring(arg.lastIndexOf(".")+1), request.getArg(arg, null));
            }
        }
    }

    /// What each package means when a submitted library is what uses it.
    private static final String[][] LIBRARY_FEATURES = {
        {"com/codename1/call/session/", "call"},
        {"com/codename1/call/voip/", "call", "callVoip", "push"},
        {"com/codename1/call/directory/", "callDirectory"},
        {"com/codename1/vpn/profile/", "vpn"},
        {"com/codename1/vpn/tunnel/", "vpnTunnel"},
        {"com/codename1/payment/terminal/tap/", "tapToPay"},
        {"com/codename1/nearby/ranging/", "nearbyRanging"},
        {"com/codename1/nearby/transport/", "nearbyTransport"},
    };

    /// The library scan answers for the submission as a whole, so the cause names no class.
    private void sawInLibrary(String prefix) {
        trace.scanning(IN_LIBRARY);
        for (String[] row : LIBRARY_FEATURES) {
            for (int i = 1; row[0].equals(prefix) && i < row.length; i++) {
                trace.saw(row[i], prefix);
            }
        }
        sawCatalogClass(prefix);
    }

    /// Adds what the submitted libraries use to the flags and to the catalog hits.
    ///
    /// @param buildinRes the submitted-libraries folder
    void foldInLibraryUsage(File buildinRes) {
        java.util.Set<String> callVpnFromLibraries =
                foldInCallAndVpnLibraryUsage(buildinRes);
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
            sawInLibrary(callVpnPrefix);
        }
        NearbyManifestFragments.NearbyUsage libraryNearby =
                NearbyManifestFragments.scanForNearbyUsage(buildinRes);
        if (!libraryNearby.isEmpty()) {
            debug("Nearby usage found inside a submitted library"
                    + (libraryNearby.usesRanging() ? " ranging" : "")
                    + (libraryNearby.usesTransport() ? " transport" : "")
                    + (libraryNearby.usesCompanion() ? " companion" : ""));
        }
        usesNearbyRanging |= libraryNearby.usesRanging();
        usesNearbyTransport |= libraryNearby.usesTransport();
        usesNearbyCompanion |= libraryNearby.usesCompanion();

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
            sawInLibrary("com/codename1/nearby/ranging/");
        }
        if (libraryNearby.usesTransport()) {
            aiAcc.consume("com/codename1/nearby/transport/");
            sawInLibrary("com/codename1/nearby/transport/");
        }
        if (libraryNearby.usesCompanion()) {
            aiAcc.consume("com/codename1/nearby/companion/");
            sawInLibrary("com/codename1/nearby/companion/");
        }
    }

    /// The calendar and reminder purpose strings.
    void calendarPurposeStrings(BuildRequest request) {
        if (usesCalendarApi) {
            // An unqualified local-source lookup defaults to event access. Task
            // methods, or an explicit reminder privacy hint, opt into reminders.
            boolean includeTasks = usesCalendarTaskApi
                    || request.getArg("ios.NSRemindersFullAccessUsageDescription", null) != null
                    || request.getArg("ios.NSRemindersUsageDescription", null) != null;
            boolean includeEvents = usesCalendarEventApi || !includeTasks;
            if (includeEvents) {
                String calendarDescription = request.getArg("ios.NSCalendarsFullAccessUsageDescription",
                        "This app uses your calendars to read and schedule events.");
                String calendarWriteDescription = request.getArg("ios.NSCalendarsWriteOnlyAccessUsageDescription",
                        "This app uses your calendar to schedule events.");
                declares("calendar", "NSCalendarsFullAccessUsageDescription",
                        "NSCalendarsWriteOnlyAccessUsageDescription", "NSCalendarsUsageDescription");
                privacyUsageDescriptions.put("NSCalendarsFullAccessUsageDescription", calendarDescription);
                privacyUsageDescriptions.put("NSCalendarsWriteOnlyAccessUsageDescription", calendarWriteDescription);
                // Retain the pre-iOS-17 key when an app supports older releases.
                privacyUsageDescriptions.put("NSCalendarsUsageDescription",
                        request.getArg("ios.NSCalendarsUsageDescription", calendarDescription));
                request.putArgument("ios.NSCalendarsFullAccessUsageDescription", calendarDescription);
                request.putArgument("ios.NSCalendarsWriteOnlyAccessUsageDescription", calendarWriteDescription);
                request.putArgument("ios.NSCalendarsUsageDescription",
                        request.getArg("ios.NSCalendarsUsageDescription", calendarDescription));
            }
            if (includeTasks) {
                String remindersDescription = request.getArg("ios.NSRemindersFullAccessUsageDescription",
                        "This app uses your reminders to read and schedule tasks.");
                declares("calendar", "NSRemindersFullAccessUsageDescription", "NSRemindersUsageDescription");
                privacyUsageDescriptions.put("NSRemindersFullAccessUsageDescription", remindersDescription);
                privacyUsageDescriptions.put("NSRemindersUsageDescription",
                        request.getArg("ios.NSRemindersUsageDescription", remindersDescription));
                request.putArgument("ios.NSRemindersFullAccessUsageDescription", remindersDescription);
                request.putArgument("ios.NSRemindersUsageDescription",
                        request.getArg("ios.NSRemindersUsageDescription", remindersDescription));
            }
        }
    }

    /// The purpose strings a matched catalog entry supplies when the project has none.
    void catalogPurposeStrings(BuildRequest request, PlatformFeatureCatalog.Entry entry) {
        for (String[] plistEntry : entry.iosPlistEntries()) {
            applyCatalogPlistEntry(request, plistEntry);
        }
    }

    /// Whether the application reads or writes the address book.
    /// Adds a class, or a method of it, to the scan, and records one that needs the contacts whatever came before.
    private void sawContacts(String cls, String method) {
        ContactsPermissionScan one = new ContactsPermissionScan();
        for (ContactsPermissionScan scan : new ContactsPermissionScan[] {contactsScan, one}) {
            if (method == null) {
                scan.usesClass(cls);
            } else {
                scan.usesClassMethod(cls, method);
            }
        }
        if (one.readPermissionRequired() || one.writePermissionRequired()) {
            trace.saw("contacts", method == null ? cls : cls + "#" + method);
        }
    }

    boolean usesContactsApi() {
        return contactsScan.readPermissionRequired()
                || contactsScan.writePermissionRequired();
    }

    /// The address book purpose string.
    void contactsPurposeString(BuildRequest request) {
        if (usesContactsApi()) {
            declares("contacts", "NSContactsUsageDescription");
            // iOS terminates an app that opens the address book with no purpose
            // string, so one the developer did not write is supplied.
            String contacts = privacyUsageDescriptions.get("NSContactsUsageDescription");
            if (contacts == null || contacts.trim().length() == 0) {
                privacyUsageDescriptions.put("NSContactsUsageDescription",
                        "Some functionality of the application requires access to your contacts.");
            }
        }
    }

    /// The location purpose string of a build with the Apple map provider.
    void mapsPurposeString(BuildRequest request) {
        trace.hinted("maps", "maps.provider");
        declares("maps", "NSLocationWhenInUseUsageDescription");
        // One that is turned off stays off.
        if (locationText(request) == null
                && !isOff(request.getArg("ios.NSLocationWhenInUseUsageDescription", null))
                && !isOff(request.getArg("ios.locationUsageDescription", null))) {
            request.putArgument("ios.NSLocationWhenInUseUsageDescription",
                    "Shows your location on the map.");
        }
    }

    /// Whether the build is signed for push notifications (`includePush`).
    void decidePush(BuildRequest request) throws BuildException {
        // ONE spelling of the hint from here down. The readers below
        // disagree -- one uses equals("true") and the calculation uses
        // equalsIgnoreCase -- so "TRUE" skipped the profile requirement
        // and then resolved to false anyway, producing a build with
        // PushKit, the voip background mode and no push entitlement.
        // Normalised once rather than asking every reader to agree; a
        // value that is not a case-insensitive true was already read as
        // false by all of them.
        String pushHint = request.getArg("ios.includePush", null);
        if (pushHint != null) {
            request.putArgument("ios.includePush",
                    "true".equalsIgnoreCase(pushHint.trim())
                            ? "true" : "false");
        }
        // A VoIP app that turned push OFF is a contradiction the build
        // cannot resolve for it. Inferring the default is not enough: an
        // explicit ios.includePush=false still wins below, so the app got
        // PushKit compiled in and the voip background mode declared while
        // includePush stayed false -- signed, installable, and unable to
        // receive the one kind of push the integration exists for.
        //
        // Refused rather than overridden: the hint is the project saying
        // something deliberate, and quietly ignoring it would ship a build
        // that disagrees with its own configuration. The way out is to
        // remove the hint or to stop referencing the package.
        // NOT normalised, and NOT a literal "false". The normalisation
        // above rewrites any explicit value that is not a trimmed,
        // case-insensitive "true" into "false", so " false ", "0" and
        // "no" all disable push -- and a check comparing against the
        // literal caught none of them. In the daemon the same check
        // runs BEFORE that normalisation, so it saw the raw value and
        // the hole was open there for every spelling.
        //
        // The predicate is the exact complement of the normalisation
        // rather than a list of the values it rejects, so the two
        // cannot come to disagree and the check does not depend on
        // which of them runs first.
        if (usesCallVoip && IPhoneBuilder.pushExplicitlyDisabled(
                request.getArg("ios.includePush", null))) {
            throw new BuildException("This app uses com.codename1.call.voip,"
                    + " which rings through a VoIP push, but ios.includePush"
                    + " does not read as true. The build would carry PushKit and the voip"
                    + " background mode with no push entitlement, so no"
                    + " incoming call could ever arrive. Remove"
                    + " ios.includePush=false, or stop referencing"
                    + " com.codename1.call.voip.");
        }
        if (usesCallVoip && request.getArg("ios.includePush", null) == null) {
            request.putArgument("ios.includePush", "true");
        }
        includePush = request.getArg("ios.includePush", "false").equalsIgnoreCase("true");
        if (includePush && pushHint != null) {
            trace.hinted("push", "ios.includePush");
        }
    }

    /// The merchant ids of an application that uses PlatformPay, as its in-app-payments entitlement.
    void applePayEntitlement(BuildRequest request) {
        if (!usesPlatformPay) {
            return;
        }
        // The value is the newline-separated list the entitlement writer
        // splits. That writer is the cloud builder's (BuildDaemon
        // IPhoneBuilder), which emits an <array> for a multi-line value and
        // XML-escapes each entry; a ONE-id list has no newline, so the key
        // must be in its ARRAY_VALUED_ENTITLEMENTS set too or a single
        // merchant id is written as a <string> Apple rejects. That set
        // lives in the BuildDaemon repository, not here.
        String merchants = request.getArg("ios.applePayMerchantIds", null);
        String ids = IPhoneBuilder.applePayMerchantEntitlement(merchants);
        boolean explicit = request.getArg("ios.entitlements.com.apple.developer.in-app-payments", null) != null;
        if (ids != null && !explicit) {
            request.putArgument("ios.entitlements.com.apple.developer.in-app-payments", ids);
        } else if (ids == null && !explicit) {
            log("PlatformPay is used but ios.applePayMerchantIds is not set or lists no id: Apple Pay "
                    + "needs the com.apple.developer.in-app-payments entitlement to show its sheet");
        }
    }

    /// The associated domains an app with invites declares: `applinks:` opens
    /// the installed app, `appclips:` offers the App Clip to everybody else.
    ///
    /// @param inviteHost the invite links' host
    /// @param shortHost  the short links' host, or empty for none
    /// @return the entitlement values
    static String[] inviteAssociatedDomains(String inviteHost, String shortHost) {
        if (shortHost.length() == 0) {
            return new String[] {"applinks:" + inviteHost, "appclips:" + inviteHost};
        }
        return new String[] {"applinks:" + inviteHost, "appclips:" + inviteHost,
            "applinks:" + shortHost, "appclips:" + shortHost};
    }

    /// The associated domains an application that hands out invite links needs.
    void inviteAssociatedDomains(BuildRequest request) {
        if (usesInvites
                && "true".equals(request.getArg("ios.invite.universalLinks", "true"))) {
            String inviteHost = InviteBuildHints.domain(request);
            String existingDomains = request.getArg("ios.associatedDomains", "");
            // TWO prefixes on the same host, and they do different jobs.
            //
            // applinks: is what opens an INSTALLED app from the link.
            // appclips: is what lets iOS offer the App Clip to somebody who
            // does not have the app -- which is the whole iOS attribution
            // path now, since the clip receives the invite url exactly and
            // hands the code to the app the person then installs. Declaring
            // only applinks: leaves that person with a Safari page and no
            // way to attribute the install that follows.
            String[] wanted = inviteAssociatedDomains(inviteHost, InviteBuildHints.shortDomain(request));
            for (String want : wanted) {
                if (IPhoneBuilder.declaresAssociatedDomain(existingDomains, want)) {
                    continue;
                }
                existingDomains = existingDomains.trim().length() == 0
                        ? want : existingDomains + "," + want;
                debug("Invite attribution: adding the associated domain " + want);
            }
            request.putArgument("ios.associatedDomains", existingDomains);
        }
    }

    /// Adds an App Group to the ones the application is entitled for, once.
    void entitleAppGroup(BuildRequest request, String group) {
        String appGroups = request.getArg("ios.app_groups", "");
        if (!IPhoneBuilder.declaresAppGroup(appGroups, group)) {
            request.putArgument("ios.app_groups",
                    IPhoneBuilder.appendAppGroup(appGroups, group));
        }
    }

    /// The NFC reader purpose string and entitlement.
    void nfcDeclarations(BuildRequest request) {
        if (!usesNfc) {
            return;
        }
        declares("nfc", "NFCReaderUsageDescription");
        // Default the NFC reader usage description if the developer
        // forgot the plist hint; Apple rejects builds that present
        // an NFCNDEFReaderSession without one.
        // Through applyCatalogPlistEntry, because the sweep over the hints ran before this and
        // an argument set here alone is never written.
        String text = "Hold near an NFC tag to continue";
        if (trimToNull(request.getArg("ios.NFCReaderUsageDescription", null)) == null) {
            // Apple refuses a blank text as it does a missing one.
            privacyUsageDescriptions.remove("NFCReaderUsageDescription");
            request.putArgument("ios.NFCReaderUsageDescription", text);
        }
        applyCatalogPlistEntry(request, new String[] {"NFCReaderUsageDescription", text});
        // Inject the canonical NFC entitlement keys. The developer
        // can override either via build hints.
        String formats = request.getArg(
                "ios.entitlements.com.apple.developer.nfc.readersession.formats",
                null);
        if (formats == null) {
            request.putArgument(
                    "ios.entitlements.com.apple.developer.nfc.readersession.formats",
                    "TAG\nNDEF");
        }
    }

    /// The background modes ios.bluetooth.background asks for.
    void bluetoothBackgroundModes(BuildRequest request) {
        if (!usesBluetooth) {
            return;
        }
        String btBackground = request.getArg("ios.bluetooth.background", "");
        if (btBackground.length() > 0) {
            trace.hinted("bluetooth", "ios.bluetooth.background");
            String modes = request.getArg("ios.background_modes", "");
            if (btBackground.contains("central")
                    && !modes.contains("bluetooth-central")) {
                modes = modes.length() == 0 ? "bluetooth-central"
                        : modes + ",bluetooth-central";
            }
            if (btBackground.contains("peripheral")
                    && !modes.contains("bluetooth-peripheral")) {
                if (!usesBluetoothPeripheral) {
                    log("Warning: ios.bluetooth.background requests the "
                            + "bluetooth-peripheral mode but the app never "
                            + "references com.codename1.bluetooth.le.server; "
                            + "adding it anyway.");
                }
                modes = modes.length() == 0 ? "bluetooth-peripheral"
                        : modes + ",bluetooth-peripheral";
            }
            request.putArgument("ios.background_modes", modes);
        }
    }

    /// Whether the build adds Matter accessories, which also makes it a HomeKit user.
    void decideMatterCommissioning(BuildRequest request) {
        matterExtensionEnabled = usesHomeCommissioning
                && !"false".equals(request.getArg(
                        "ios.home.commissioning", "true"));
        if (matterExtensionEnabled) {
            usesHomeAccessoryData = true;
        }
    }

    /// The HomeKit purpose string and entitlement.
    void homeKitDeclarations(BuildRequest request) throws BuildException {
        if (!usesSmartHome) {
            return;
        }
        if (usesHomeAccessoryData) {
            declares("homeKit", "NSHomeKitUsageDescription");
        }
        // iOS TERMINATES an app that creates HMHomeManager without a
        // usage description -- it does not fail gracefully, it kills
        // the process on launch. So this is a hard failure rather
        // than a defaulted placeholder, and for the same second
        // reason the health strings are: Apple reviews this text
        // against what the app actually does, so a generic string is
        // what gets it rejected, and injecting one would be a privacy
        // claim made in the developer's name.
        //
        // Trimmed, and blank counts as absent -- a hint present but
        // empty produces exactly the empty string iOS refuses.
        // "false" is this builder's way of suppressing a privacy
        // string -- the plist renderer skips any value equal to it --
        // so it means absent here, not present. Read as present, it
        // satisfied the requirement below and produced exactly the
        // app that requirement exists to prevent: linked, entitled,
        // and terminated on launch for a missing purpose string.
        // Either source: ios.plistInject is a supported way to
        // supply a purpose string, and reading only the direct hint
        // failed a build whose generated plist carries a perfectly
        // good disclosure. WatchNativeBuilder resolves the same two
        // sources for the watch.
        // Whichever of the two the RENDERER will use, not whichever
        // is set. ios.plistInject wins there, so a fragment carrying
        // this key as <false/> beside a perfectly good hint used to
        // pass -- and the plist shipped the false.
        String homeUsage = trimToNull(IPhoneBuilder.effectivePurposeString(request,
                "ios.NSHomeKitUsageDescription"));
        if ("false".equalsIgnoreCase(homeUsage)) {
            homeUsage = null;
        }
        if (homeUsage != null) {
            request.putArgument("ios.NSHomeKitUsageDescription",
                    homeUsage);
        }
        if (usesHomeAccessoryData && homeUsage == null) {
            throw new BuildException(
                "This app uses com.codename1.home but declares no "
              + "HomeKit privacy string.\n"
              + "  Add ios.NSHomeKitUsageDescription=<why your app "
              + "needs the user's home>\n"
              + "to codenameone_settings.properties. If ios.plistInject "
              + "declares the key, ITS value is the one that ships -- "
              + "make that a nonblank string.\n"
              + "iOS terminates "
              + "an app that reaches HomeKit without it, and "
              + "Codename One does not inject a placeholder: Apple "
              + "reviews this text against your app's behaviour and "
              + "rejects generic copy.");
        }

        // The entitlement, and ONLY for an app that touches the home.
        //
        // com.apple.developer.homekit has to be enabled on the App ID
        // and present in the provisioning profile, so entitling an
        // app that merely rendered "not supported on this device"
        // would fail its codesigning for a capability it never
        // wanted -- and the failure surfaces as an opaque codesign
        // error minutes into a cloud build. Exactly the trap the
        // HealthKit block below spells out.
        String homeEntitlement = request.getArg(
                "ios.entitlements.com.apple.developer.homekit", null);
        if (usesHomeAccessoryData && homeEntitlement != null
                && !"true".equalsIgnoreCase(homeEntitlement)) {
            // Refused rather than overridden, because neither reading
            // wins on its own: forcing it on contradicts an explicit
            // instruction, and honouring it signs the app without the
            // capability so every HomeKit call fails at runtime while
            // the build looked perfectly healthy.
            // Thrown, not logged. Executor.error only writes to the
            // log and returns, so the build carried on and shipped
            // the app the paragraph above says it must not -- the
            // refusal has to be a refusal, like the missing
            // usage-description path below.
            throw new BuildException(
                    "This app uses com.codename1.home but sets "
                    + "ios.entitlements.com.apple.developer.homekit="
                    + homeEntitlement + ". HomeKit cannot be used "
                    + "without that entitlement: the app would be "
                    + "signed without the capability and every "
                    + "accessory call would fail at runtime. Remove "
                    + "the hint to have it added for you, set it to "
                    + "true, or stop touching the home.");
        }
        if (usesHomeAccessoryData && homeEntitlement == null) {
            request.putArgument(
                "ios.entitlements.com.apple.developer.homekit",
                "true");
        }
    }

    /// What adding Matter accessories declares: the setup-payload entitlement, the app group shared
    /// with the extension, the Bluetooth background mode, two purpose strings and the Bonjour services.
    void matterDeclarations(BuildRequest request) throws BuildException {
        if (!matterExtensionEnabled) {
            return;
        }
        declares("matter", "NSBluetoothAlwaysUsageDescription", "NSLocalNetworkUsageDescription");
        String setupPayloadEntitlement = request.getArg(
                "ios.entitlements.com.apple.developer"
                + ".matter.allow-setup-payload", null);
        if (setupPayloadEntitlement == null) {
            request.putArgument("ios.entitlements.com.apple.developer"
                    + ".matter.allow-setup-payload", "true");
        } else if (!"true".equalsIgnoreCase(
                setupPayloadEntitlement)) {
            // Refused rather than honoured, for the same reason as
            // the HomeKit entitlement above: the renderer would emit
            // <false/> while everything else -- the framework, the
            // extension target, the bridge -- is still built, and
            // MatterAddDeviceRequest.perform() fails on the device
            // with nothing at build time to explain it. The way to
            // opt out is ios.home.commissioning=false, which turns
            // the whole thing off.
            throw new BuildException(
                    "This app adds Matter accessories but sets "
                    + "ios.entitlements.com.apple.developer.matter"
                    + ".allow-setup-payload="
                    + setupPayloadEntitlement + ". Commissioning "
                    + "cannot work without that entitlement. Remove "
                    + "the hint to have it added for you, set it to "
                    + "true, or set ios.home.commissioning=false to "
                    + "leave commissioning out of the build.");
        }
        // The app group is the only channel between the extension and
        // the app, and Apple refuses to launch an extension whose
        // group does not match its host's. ios.app_groups is the
        // established comma-separated hint the entitlements generator
        // already consumes, shared with the widgets flow.
        // Trimmed, and blank counts as absent. getArg keeps an
        // explicitly empty hint, and an empty group reaches the
        // extension's entitlements as "" -- which signs, and then
        // fails to launch, for a reason nothing reports.
        String matterGroup = request.getArg("ios.home.appGroup", "");
        matterGroup = matterGroup == null ? "" : matterGroup.trim();
        if (matterGroup.length() == 0) {
            matterGroup = MatterExtensionBuilder.defaultAppGroup(
                    request.getPackageName());
        } else if (!matterGroup.startsWith("group.")) {
            // Apple's own rule. Caught here rather than at codesign,
            // where it is an opaque provisioning error.
            throw new BuildException(
                    "ios.home.appGroup must be an app group "
                    + "identifier starting \"group.\", got \""
                    + matterGroup + "\".");
        }
        // Compared entry by entry, not as a substring: an app group
        // named group.com.acme.shared contains group.com.acme, and
        // deciding the group is already there on that basis entitles
        // the extension for one group and the host for another --
        // which fails signing, or launches an extension that cannot
        // reach its host.
        String appGroups = request.getArg("ios.app_groups", "");
        boolean present = false;
        for (String group : appGroups.split(",")) {
            if (group.trim().equals(matterGroup)) {
                present = true;
                break;
            }
        }
        if (!present) {
            request.putArgument("ios.app_groups",
                    IPhoneBuilder.appendAppGroup(appGroups, matterGroup));
        }
        matterAppGroup = matterGroup;
        // Commissioning talks to the accessory over BLE before it has
        // a network, and over mDNS afterwards. Both need declaring,
        // and the Bonjour service types are the ones the Matter
        // specification defines -- an app that omits them gets an
        // accessory that is found and then cannot be reached.
        String modes = request.getArg("ios.background_modes", "");
        if (!modes.contains("bluetooth-central")) {
            modes = modes.length() == 0 ? "bluetooth-central"
                    : modes + ",bluetooth-central";
            request.putArgument("ios.background_modes", modes);
        }
        // Through applyCatalogPlistEntry, which puts the value in
        // privacyUsageDescriptions as well as in the request. A bare
        // putArgument is too late to matter here: the one-time sweep
        // that copies ios.NS*UsageDescription hints into that map ran
        // long before this block, and the generated Info.plist is
        // written from the map -- so the defaults existed as build
        // arguments and never reached the device, leaving the Matter
        // flow to touch Bluetooth and the local network with no
        // declared purpose.
        // Refused before defaulting, because "false" suppresses the
        // string in the plist renderer while commissioning stays
        // fully enabled: the flow would reach Bluetooth and the local
        // network with no declaration, which iOS answers by killing
        // the app. ios.home.commissioning=false is the way to opt out
        // of the flow; there is no way to keep the flow and drop its
        // purpose strings.
        for (String matterPrivacyKey : new String[] {
                "ios.NSBluetoothAlwaysUsageDescription",
                "ios.NSLocalNetworkUsageDescription"}) {
            // Blank is a refusal too, from either source. An empty
            // hint survives applyCatalogPlistEntry -- it only fills a
            // MISSING value -- and an empty string in ios.plistInject
            // suppresses the generated default outright, so the app
            // reaches Bluetooth with an empty purpose string, which
            // iOS treats exactly as it treats none.
            // The value the RENDERER will use. ios.plistInject wins there, and
            // injectedPlistString alone cannot tell a key that is absent from one
            // given <false/> -- the first takes the generated default, the second
            // cannot, because the renderer drops the default for a key the fragment
            // already carries. Read as "absent", <false/> shipped a commissioning app
            // whose purpose string was the boolean false.
            String supplied = IPhoneBuilder.effectivePurposeString(request, matterPrivacyKey);
            if (supplied != null && supplied.trim().length() == 0) {
                supplied = "false";
            }
            if ("false".equalsIgnoreCase(supplied)) {
                throw new BuildException(
                        "This app adds Matter accessories but has "
                        + "no usable " + matterPrivacyKey + ": it is "
                        + "false, empty, or -- through "
                        + "ios.plistInject -- not a string at all. "
                        + "Commissioning "
                        + "uses Bluetooth to reach a new accessory "
                        + "and the local network to find it "
                        + "afterwards, and iOS terminates an app that "
                        + "does either without a purpose string -- "
                        + "and an empty one is no string at all. "
                        + "Supply one, or set "
                        + "ios.home.commissioning=false.");
            }
        }
        applyCatalogPlistEntry(request, new String[] {
            "NSBluetoothAlwaysUsageDescription",
            "Used to set up new smart home accessories."});
        applyCatalogPlistEntry(request, new String[] {
            "NSLocalNetworkUsageDescription",
            "Used to find smart home accessories on your network."});
        // Each service considered on its own. Matter needs both --
        // _matterc._udp. to find a commissionable accessory and
        // _matter._tcp. to talk to it afterwards -- and a project
        // that already declared one used to suppress the other, so
        // the accessory was discovered and then unreachable.
        // A project that declares the array through ios.plistInject
        // owns it: the plist renderer emits the generated array only
        // when the injected fragment has no NSBonjourServices key,
        // because a plist with the key twice keeps neither value
        // reliably. So the hint below would be written and then
        // silently dropped, and the build would ship a commissioning
        // app that cannot see a new accessory -- iOS 14 and later
        // drop mDNS traffic for a service type the plist does not
        // list. Refused instead, naming the service to add: the
        // fragment is the developer's own XML and rewriting it here
        // would be guessing at their formatting.
        // The key, not its name anywhere in the fragment. A
        // comment that mentions NSBonjourServices declares nothing,
        // and taking it for a declaration refused a build whose
        // plist was fine while suppressing the array the app needs.
        if (WatchNativeBuilder.injectedPlistKeys(request)
                .contains("NSBonjourServices")) {
            List<String> declared = WatchNativeBuilder
                    .injectedPlistStringArray(request,
                            "NSBonjourServices");
            for (String service : new String[] {"_matter._tcp",
                    "_matterc._udp"}) {
                // Whole entries, not a substring of the fragment: a
                // comment mentioning the service, or a longer name
                // like _matter._tcp.preview., is not the service type
                // iOS matches mDNS traffic against.
                boolean serviceDeclared = false;
                for (String entry : declared) {
                    if (entry.equals(service)
                            || entry.equals(service + ".")) {
                        serviceDeclared = true;
                        break;
                    }
                }
                if (!serviceDeclared) {
                    throw new BuildException(
                            "This app adds Matter accessories and "
                            + "declares NSBonjourServices through "
                            + "ios.plistInject, but that array does "
                            + "not list " + service + ". iOS drops "
                            + "mDNS traffic for a service type the "
                            + "plist does not name, so commissioning "
                            + "would never find an accessory. Add "
                            + service + ". to the array in "
                            + "ios.plistInject, or remove the key "
                            + "from it and let the build declare the "
                            + "array through ios.NSBonjourServices.");
                }
            }
        }
        String bonjour = request.getArg("ios.NSBonjourServices", "");
        for (String service : new String[] {"_matter._tcp.",
                "_matterc._udp."}) {
            boolean declared = false;
            for (String existing : bonjour.split(",")) {
                String trimmed = existing.trim();
                // With and without the trailing dot: both spellings
                // appear in the wild and mean the same service.
                if (trimmed.equals(service)
                        || (trimmed + ".").equals(service)) {
                    declared = true;
                    break;
                }
            }
            if (!declared) {
                bonjour = bonjour.trim().length() == 0 ? service
                        : bonjour.trim() + "," + service;
            }
        }
        request.putArgument("ios.NSBonjourServices", bonjour);
    }

    /// The HealthKit purpose strings, which the project has to supply.
    void healthPurposeStrings(BuildRequest request) throws BuildException {
        if (!usesHealthStore) {
            return;
        }
        if (usesHealthRead) {
            declares("healthRead", "NSHealthShareUsageDescription");
        }
        if (usesHealthWrite) {
            declares("healthWrite", "NSHealthUpdateUsageDescription");
        }
        // Trimmed, and blank counts as absent. A hint present
        // but empty produced an empty purpose string, which is
        // exactly what App Review rejects and what iOS enforces at
        // runtime -- the validation existed to prevent that.
        String share = healthText(request, "ios.NSHealthShareUsageDescription");
        String update = healthText(request, "ios.NSHealthUpdateUsageDescription");
        if (share != null) {
            request.putArgument("ios.NSHealthShareUsageDescription",
                    share);
        }
        if (update != null) {
            request.putArgument("ios.NSHealthUpdateUsageDescription",
                    update);
        }

        // Deliberately a hard failure rather than a defaulted
        // placeholder. Apple reviews health purpose strings against
        // what the app actually does, so a generic string is
        // precisely what gets the app rejected -- injecting one
        // would also be a privacy claim made in the developer's
        // name. Compare the camera/bluetooth entries in
        // PlatformFeatureCatalog, which do default their strings.
        // Availability alone needs no purpose string: checking
        // whether HKHealthStore exists reads nothing, so there is
        // no truthful text to demand. HealthKit still links.
        if (!usesHealthRead && !usesHealthWrite) {
            // nothing to validate
        } else if (share == null && update == null) {
            throw new BuildException(
                "This app uses com.codename1.health but declares no "
              + "HealthKit privacy strings.\n"
              + "  Add ios.NSHealthShareUsageDescription=<why your "
              + "app reads health data>\n"
              + "  and/or ios.NSHealthUpdateUsageDescription=<why "
              + "your app writes it>\n"
              + "to codenameone_settings.properties. Codename One "
              + "does not inject a placeholder: Apple reviews this "
              + "text against your app's behaviour and rejects "
              + "generic copy.");
        }
        if (usesHealthRead && share == null) {
            throw new BuildException(
                "This app reads health data (com.codename1.health "
              + "read/aggregate/subscribe) but declares no "
              + "ios.NSHealthShareUsageDescription build hint. "
              + "iOS terminates the app when it reads HealthKit "
              + "without it; the update string does not cover "
              + "reads.");
        }
        if (usesHealthWrite && update == null) {
            throw new BuildException(
                "This app writes health data (com.codename1.health "
              + "write/delete) but declares no "
              + "ios.NSHealthUpdateUsageDescription build hint. "
              + "HealthKit write authorization cannot be requested "
              + "without it.");
        }
    }

    /// The text of a health prompt as the plist will have it, or null. The application's own fragment wins
    /// over the hint, and a text that is turned off is not written, so it is missing too.
    private static String healthText(BuildRequest request, String hint) {
        String text = trimToNull(IPhoneBuilder.effectivePurposeString(request, hint));
        return isOff(text) ? null : text;
    }

    /// The HealthKit entitlement and its two sub-capabilities.
    void healthEntitlements(BuildRequest request) {
        if (!usesHealthStore) {
            return;
        }
        // HealthKit is entitlement-gated, unlike CoreBluetooth --
        // this has no Bluetooth precedent. The profile must also
        // carry the capability; without it the failure surfaces
        // much later as an opaque codesign error.
        //
        // Only for an app that touches health *data*. An
        // availability-only app is deliberately allowed to build
        // without purpose strings, because it accesses nothing --
        // so entitling it demanded a provisioning profile with a
        // capability its App ID may never have enabled, and an
        // otherwise harmless getAvailability() call failed
        // codesigning.
        // The explicit sub-capability hints count as usage too.
        // Each block below emits its sub-entitlement from the hint
        // alone, and a HealthKit sub-capability without
        // com.apple.developer.healthkit beneath it is not a
        // capability Apple can enable -- so an availability-only
        // app asking for background delivery produced an
        // entitlement set that could not be signed against a
        // profile and would not have worked if it had been.
        // The long-form keys count too. A sub-entitlement can be
        // asked for either through the ios.health.* alias or
        // written out in the ios.entitlements.* namespace, and
        // the generic renderer emits whatever is in that
        // namespace -- so an availability-only app that spelled
        // it out in full got its sub-capability emitted while
        // this gate, reading only the aliases, left
        // com.apple.developer.healthkit off. That is the same
        // unsignable entitlement set the aliases were fixed to
        // avoid, reachable by the other spelling.
        // The one expression, shared with the watch builder. Two copies of it came apart
        // once already: the watch read the scanner flags alone, so a project whose health
        // access is in native code -- declared only through the capability hints -- got an
        // entitled phone and an unentitled watch.
        boolean entitleHealthKit = phoneUsesHealthData(request);
        String healthKitEntitlement = request.getArg(
                "ios.entitlements.com.apple.developer.healthkit",
                null);
        if (entitleHealthKit && healthKitEntitlement != null
                && !"true".equalsIgnoreCase(healthKitEntitlement)) {
            // Refused rather than overridden. The app calls the
            // health store and the hint says not to entitle it,
            // and neither reading wins on its own: silently
            // forcing the entitlement on contradicts an explicit
            // instruction, while honouring it signs the app with
            // <false/> and every authorization request fails at
            // runtime with the build having looked perfectly
            // healthy. A missing HealthKit capability is a
            // developer bug this feature already fails the build
            // over -- see the usage strings -- so it fails here
            // too, saying which two things disagree.
            error("This app uses com.codename1.health but sets "
                    + "ios.entitlements.com.apple.developer"
                    + ".healthkit=" + healthKitEntitlement
                    + ". HealthKit cannot be used without that "
                    + "entitlement: the app would be signed "
                    + "without the capability and every "
                    + "authorization request would fail at "
                    + "runtime. Remove the hint to have it added "
                    + "for you, set it to true, or stop calling "
                    + "the health store.",
                    new RuntimeException(
                        "healthkit entitlement disabled"));
        }
        if (entitleHealthKit && healthKitEntitlement == null) {
            request.putArgument(
                "ios.entitlements.com.apple.developer.healthkit",
                "true");
        }
        for (String hint : new String[] {"ios.health.backgroundDelivery", "ios.health.recalibrateEstimates"}) {
            if ("true".equalsIgnoreCase(request.getArg(hint, "false"))) {
                trace.hinted("healthData", hint);
            }
        }
        boolean bgDelivery = "true".equalsIgnoreCase(
                request.getArg("ios.health.backgroundDelivery",
                        "false"));
        if (bgDelivery && request.getArg(
                "ios.entitlements.com.apple.developer.healthkit"
                + ".background-delivery", null) == null) {
            request.putArgument(
                "ios.entitlements.com.apple.developer.healthkit"
                + ".background-delivery", "true");
        }
        if ("true".equalsIgnoreCase(request.getArg(
                "ios.health.recalibrateEstimates", "false"))
                && request.getArg(
                    "ios.entitlements.com.apple.developer.healthkit"
                    + ".recalibrate-estimates", null) == null) {
            request.putArgument(
                "ios.entitlements.com.apple.developer.healthkit"
                + ".recalibrate-estimates", "true");
        }
    }

    /// The voip background mode.
    void voipBackgroundMode(BuildRequest request) throws BuildException {
        if (!usesCallVoip) {
            return;
        }
        // The voip background mode, added only for an app that
        // referenced the push package. Apple rejects an app that
        // carries it without a working call implementation, which
        // is the entire reason com.codename1.call.voip is a
        // separate package from com.codename1.call.session.
        // Only when the project is not already declaring the
        // array itself. Plist assembly REFUSES a build that uses
        // both ios.background_modes and a UIBackgroundModes in
        // ios.plistInject, so setting the hint unconditionally
        // broke apps whose injected array already carried voip --
        // a configuration that worked until the scanner noticed
        // com.codename1.call.voip.
        // COMMENTS STRIPPED: a commented-out UIBackgroundModes
        // array still matched both tests below, so the builder
        // skipped ios.background_modes for a key the parser had
        // already dropped -- an app registered for VoIP pushes
        // that nothing wakes.
        String injected = IPhoneBuilder.plistWithoutComments(
                request.getArg("ios.plistInject", ""));
        // The EXACT key: a fragment carrying MyUIBackgroundModes
        // matched a bare substring, so the builder treated the
        // background modes as user supplied, skipped
        // ios.background_modes, and left the real key absent --
        // an app registered for VoIP pushes that nothing wakes.
        if (IPhoneBuilder.plistKeyNamed(injected, "UIBackgroundModes", 0) >= 0) {
            if (!IPhoneBuilder.injectedModesIncludeVoip(injected)) {
                // Failed rather than warned. The two mechanisms
                // cannot be combined -- plist assembly refuses a
                // build that uses both -- so continuing would
                // ship an app that registers for VoIP pushes and
                // is never woken by one. That is precisely the
                // failure nobody can diagnose from a device.
                throw new BuildException("This app uses"
                        + " com.codename1.call.voip, which needs"
                        + " \"voip\" in UIBackgroundModes. The"
                        + " ios.plistInject build hint declares"
                        + " UIBackgroundModes itself and the two"
                        + " cannot be combined, so add <string>voip"
                        + "</string> to that array.");
            }
        } else {
            String modes = request.getArg("ios.background_modes", "");
            if (!IPhoneBuilder.listedModes(modes).contains("voip")) {
                request.putArgument("ios.background_modes",
                        modes.length() == 0 ? "voip"
                                : modes + ",voip");
            }
        }
    }

    /// The App Group shared with the Call Directory extension.
    void callDirectoryAppGroup(BuildRequest request) {
        if (!usesCallDirectory) {
            return;
        }
        // A present-but-empty hint is not an override: it
        // produced an empty App Group entitlement, no
        // CN1CallAppGroup in the host plist, and a profile check
        // that treated the empty requirement as satisfied -- so
        // the build reached signing with no shared container at
        // all.
        String groupHint = request.getArg("ios.call.appGroup", "");
        String group = groupHint.trim().length() > 0
                ? groupHint.trim()
                : IOSCallDirectoryExtensionBuilder
                        .defaultAppGroup(request.getPackageName());
        callDirectoryAppGroup = group;
        String appGroups = request.getArg("ios.app_groups", "");
        if (!IPhoneBuilder.declaresAppGroup(appGroups, group)) {
            // SPACE, not a comma. generateEntitlements splits
            // ios.app_groups on " " alone, so a comma-joined pair
            // came out as a single <string> "group.a,group.b"
            // that matches neither configured group -- and the
            // host then cannot reach the container it shares with
            // the extension. declaresAppGroup above tolerates
            // either separator when READING, which is what hid
            // this.
            request.putArgument("ios.app_groups",
                    IPhoneBuilder.appendAppGroup(appGroups, group));
        }
    }

    /// The microphone and camera purpose strings of an application that owns calls.
    void callPurposeStrings(BuildRequest request) throws BuildException {
        // SESSION or VOIP only. A directory-only app owns no calls
        // and never reaches AVAudioSession: it hands a list of
        // numbers to an extension and stops there, and the catalog
        // entry for com.codename1.call.directory says so by linking
        // CallKit and declaring no microphone string. Injecting the
        // disclosure for it shipped a voice-capture claim the app
        // cannot act on, and would REFUSE a project that set the
        // description to false -- rejecting it for declining a
        // disclosure it genuinely does not need. The Android path
        // already omits RECORD_AUDIO for directory-only usage.
        //
        // Straight into privacyUsageDescriptions rather than through
        // putArgument: the sweep that turns ios.NS*UsageDescription
        // args into that map runs EARLIER in this method, and the
        // plist is rendered from the map alone -- so the argument
        // this used to set was never read, and the safety net it was
        // meant to be did nothing. Which mattered: an app that
        // reaches the call API only from a cn1lib sets
        // usesCallSession through foldInCallAndVpnLibraryUsage but
        // produces no PlatformFeatureCatalog hit, so the catalog's
        // own microphone entry never fired either and the build
        // shipped with no purpose string at all. The calendar and
        // reminders strings are placed the same way.
        if (usesCallSession || usesCallVoip) {
            // A BLANK value is not a purpose string. The argument
            // sweep has already put the key in this map, so testing
            // containsKey alone kept an empty
            // ios.NSMicrophoneUsageDescription and the renderer
            // emitted an empty <string> -- which iOS treats exactly
            // as a missing one and terminates the app for. Blank
            // falls back to the default, as an absent hint does.
            declares("call", "NSMicrophoneUsageDescription");
            String micPurpose = IPhoneBuilder.effectivePurposeString(request,
                    "ios.NSMicrophoneUsageDescription");
            if (micPurpose != null
                    && micPurpose.trim().length() == 0) {
                micPurpose = null;
            }
            if ("false".equalsIgnoreCase(micPurpose)) {
                // Suppressing it outright is a decision this build
                // cannot honour: a call app reaches AVAudioSession's
                // record prompt by definition, and iOS TERMINATES an
                // app that asks for a protected resource with no
                // purpose string. Failing says so where it can still
                // be acted on, as the commissioning path does.
                throw new BuildException(
                        "This app uses com.codename1.call, which"
                        + " reaches the microphone, but its"
                        + " NSMicrophoneUsageDescription is false,"
                        + " empty, or -- through ios.plistInject --"
                        + " not a string at all. iOS terminates an"
                        + " app that asks for the microphone with no"
                        + " purpose string. Supply one through"
                        + " ios.NSMicrophoneUsageDescription.");
            }
            String existingMic = privacyUsageDescriptions.get(
                    "NSMicrophoneUsageDescription");
            if (existingMic == null
                    || existingMic.trim().length() == 0) {
                privacyUsageDescriptions.put(
                        "NSMicrophoneUsageDescription",
                        micPurpose != null ? micPurpose
                                : "Carries your voice during a call.");
            }
        }
        if ((usesCallSession || usesCallVoip)
                && CallManifestFragments.videoRequested(
                        request.getArg("ios.call.video", null),
                        request.getArg("call.video", null))) {
            // iOS refuses the camera prompt outright without a
            // purpose string, so a video app that asked for CAMERA
            // got a denial it could not clear. Behind the project's
            // own statement that it does video, unlike the
            // microphone -- and behind owning calls at all, because a
            // directory app has no media of any kind.
            //
            // Blank and false handled exactly as the microphone's
            // are, and placed in the map for the same reason. Here
            // the contradiction is sharper still: the project has
            // just said it does video.
            trace.hinted("callVideo", request.getArg("ios.call.video", null) != null
                    ? "ios.call.video" : "call.video");
            declares("callVideo", "NSCameraUsageDescription");
            String cameraPurpose = IPhoneBuilder.effectivePurposeString(request,
                    "ios.NSCameraUsageDescription");
            if (cameraPurpose != null
                    && cameraPurpose.trim().length() == 0) {
                cameraPurpose = null;
            }
            if ("false".equalsIgnoreCase(cameraPurpose)) {
                throw new BuildException(
                        "This app sets ios.call.video, so it asks for"
                        + " the camera, but its"
                        + " NSCameraUsageDescription is false, empty,"
                        + " or -- through ios.plistInject -- not a"
                        + " string at all. iOS refuses the camera"
                        + " prompt with no purpose string and the"
                        + " denial cannot be cleared. Supply one"
                        + " through ios.NSCameraUsageDescription, or"
                        + " turn ios.call.video off.");
            }
            String existingCamera = privacyUsageDescriptions.get(
                    "NSCameraUsageDescription");
            if (existingCamera == null
                    || existingCamera.trim().length() == 0) {
                privacyUsageDescriptions.put("NSCameraUsageDescription",
                        cameraPurpose != null ? cameraPurpose
                                : "Carries the video of a call.");
            }
        }
    }

    /// The Network Extension entitlement of a build that generates the packet-tunnel extension.
    void vpnTunnelEntitlement(BuildRequest request) throws BuildException {
        trace.hinted("vpnTunnel", "ios.vpn.tunnel");
        // The HOST carries the entitlement too, and this said the
        // opposite until a review pointed at the API. The extension
        // is not the only target that touches Network Extension: the
        // APP calls NETunnelProviderManager to save the provider
        // configuration and start the tunnel, and that needs
        // com.apple.developer.networking.networkextension with
        // packet-tunnel-provider on the app's own App ID. Signing
        // only the .appex leaves every save and start failing with a
        // permission error on a device, from a build that looked
        // complete.
        //
        // Injected HERE and never from a class reference, which is
        // the distinction that matters: Apple grants this one case by
        // case, so it may only be written for a project that said it
        // holds the grant -- and ios.vpn.tunnel is exactly that
        // statement. An App ID without it fails codesigning with a
        // message naming the entitlement and not the reason it
        // appeared, which is why referencing com.codename1.vpn.tunnel
        // alone still writes nothing.
        //
        // A project may write the key itself -- to ask for
        // app-proxy-provider alongside the tunnel, say -- and its
        // value is emitted as an <array> because the key is in the
        // renderer's array-valued set. What it may NOT do is leave
        // out the value this feature is: a blank hint counts as
        // absent, and a non-blank one that omits
        // packet-tunnel-provider is refused rather than quietly
        // replaced, exactly as the Personal VPN hint above is.
        //
        // The ios.entitlementsInject door is checked in the
        // BuildDaemon twin and deliberately not here, for the reason
        // the Personal VPN block gives: nothing in this file reads
        // that hint.
        String tunnelEntitlement = request.getArg(
                "ios.entitlements.com.apple.developer"
                + ".networking.networkextension", null);
        if (tunnelEntitlement == null
                || tunnelEntitlement.trim().length() == 0) {
            request.putArgument("ios.entitlements.com.apple.developer"
                    + ".networking.networkextension",
                    "packet-tunnel-provider");
        } else if (!IPhoneBuilder.entitlementArrayDeclares(tunnelEntitlement,
                "packet-tunnel-provider")) {
            throw new BuildException("ios.vpn.tunnel=true, so this app"
                    + " has to be signed with"
                    + " com.apple.developer.networking.networkextension"
                    + " including 'packet-tunnel-provider' -- that is"
                    + " the value that lets it start the provider."
                    + " The build hint"
                    + " ios.entitlements.com.apple.developer.networking"
                    + ".networkextension sets it to '"
                    + tunnelEntitlement.trim() + "', which does not"
                    + " include it. Add it on its own line, or remove"
                    + " the hint and let the build supply the value.");
        }
    }

    /// Whether the project declares the synced store itself, with ios.continuity.sync=true.
    void continuitySyncDeclared(BuildRequest request) {
        if ("true".equals(request.getArg("ios.continuity.sync", null))) {
            usesContinuity = true;
            usesContinuitySync = true;
            trace.hinted("continuitySync", "ios.continuity.sync");
        }
    }

    /// The entitlement behind the synced key/value store.
    void continuitySyncEntitlement(BuildRequest request) {
        if (usesContinuitySync
                && !"false".equals(request.getArg("ios.continuity.sync", "true"))) {
            String kvStore = request.getArg("ios.entitlements.com.apple.developer"
                    + ".ubiquity-kvstore-identifier", null);
            // A BLANK hint counts as absent, for the reason the VPN entitlement below
            // spells out: buildNamespacedEntitlements skips an empty value entirely, so a
            // project that set this to "" would suppress the generated entry and
            // contribute nothing itself -- shipping an app whose SyncedStore silently
            // stores nothing, which fails only at runtime on a device.
            if (kvStore == null || kvStore.trim().length() == 0) {
                request.putArgument("ios.entitlements.com.apple.developer"
                        + ".ubiquity-kvstore-identifier",
                        "$(TeamIdentifierPrefix)$(CFBundleIdentifier)");
            }
            // An explicit non-blank value is left exactly as the project wrote it. Unlike
            // the VPN entitlement there IS more than one legitimate value here -- an app
            // sharing a store with a sibling app names that sibling's container -- so
            // refusing anything but the default would break a configuration Apple
            // supports.
        }
    }

    /// The Personal VPN entitlement.
    void vpnEntitlement(BuildRequest request) throws BuildException {
        if (!usesManagedVpn) {
            return;
        }
        // Personal VPN. Self-serve: any paid account can enable the
        // capability on the App ID, but it must BE enabled or the app
        // will not sign.
        //
        // Deliberately the only entitlement written here. There is no
        // packet-tunnel branch: com.codename1.vpn.tunnel does not
        // exist, because a tunnel body cannot be written in this
        // framework -- the extension it runs in has no Java virtual
        // machine. Injecting the specially-granted networkextension
        // entitlement for a package nobody can import would fail
        // codesigning for no reason anyone could act on.
        //
        // The bare value is correct and a newline must NOT be added
        // to force the array. This key is in the renderer's
        // ARRAY_VALUED_ENTITLEMENTS set, so it is emitted as an
        // <array> however many entries it has -- which is the only
        // thing that CAN work here, because the newline convention
        // used for multi-element keys like the NFC formats cannot
        // express a ONE element array: the value is trimmed before it
        // is split, so "allow-vpn\n" and "allow-vpn" are the same
        // string and both used to come out as a <string>. Writing
        // "allow-vpn\n" here would either change nothing or, without
        // the trim, emit an empty second element that fails
        // codesigning differently.
        //
        // The RAW door -- ios.entitlementsInject, which replaces a
        // generated key rather than adding to it -- is checked in the
        // BuildDaemon twin and deliberately NOT here. Nothing in this
        // file reads that hint; the fragment is passed through and
        // merged by buildNamespacedEntitlements, which lives only
        // there. A copy here would be a check over a value this
        // builder never sees, so a twin diff showing this asymmetry
        // is reading the right answer.
        String vpnEntitlement = request.getArg("ios.entitlements.com"
                + ".apple.developer.networking.vpn.api", null);
        // A BLANK hint counts as absent. buildNamespacedEntitlements
        // skips an empty value entirely, so a configuration that set
        // this key to "" or to whitespace suppressed the generated
        // entry here and then contributed nothing itself -- shipping
        // an app that uses com.codename1.vpn.profile with no Personal
        // VPN entitlement, which fails only at runtime on a device.
        if (vpnEntitlement == null
                || vpnEntitlement.trim().length() == 0) {
            request.putArgument("ios.entitlements.com.apple.developer"
                    + ".networking.vpn.api", "allow-vpn");
        } else if (!"allow-vpn".equals(vpnEntitlement.trim())) {
            // A NON-BLANK override is the same hole one step over.
            // Blank was handled above because it silently suppressed
            // the entitlement; a value like "false" survives instead,
            // and the array renderer emits <string>false</string> --
            // an entitlement no profile grants, so the archive fails
            // at codesign in a message about the app rather than
            // about the value that caused it.
            //
            // Refused rather than replaced: the hint is the project
            // saying something deliberate, and overwriting it
            // silently would ship a build that disagrees with its own
            // configuration. allow-vpn is the only value Apple
            // defines for this key, so there is nothing else to
            // honour.
            throw new BuildException("This app uses"
                    + " com.codename1.vpn.profile, so its"
                    + " com.apple.developer.networking.vpn.api"
                    + " entitlement has to be 'allow-vpn' -- the only"
                    + " value Apple defines for it. The build hint"
                    + " ios.entitlements.com.apple.developer"
                    + ".networking.vpn.api sets it to '"
                    + vpnEntitlement.trim() + "', which no"
                    + " provisioning profile grants, so the archive"
                    + " would fail at codesign. Remove the hint and"
                    + " let the build supply the value.");
        }
    }

    /// The Tap to Pay entitlement.
    void tapToPayEntitlement(BuildRequest request) {
        if (!usesTapToPay) {
            return;
        }
        if (request.getArg(TAP_TO_PAY_ENTITLEMENT, null) == null) {
            request.putArgument(TAP_TO_PAY_ENTITLEMENT, "true");
        }
    }

    /// The entitlement and background mode of background ranging.
    void nearbyRangingDeclarations(BuildRequest request) {
        if (!usesNearbyRanging) {
            return;
        }
        // com.apple.developer.nearby-interaction stays behind the
        // hint, and is NOT injected for ordinary foreground
        // ranging.
        //
        // It was suggested that the entitlement gates access to
        // the framework itself rather than only background
        // execution, and that a foreground build therefore links
        // Nearby Interaction but cannot run an NISession. Three
        // things say otherwise, and all three are checkable
        // without a device:
        //
        //  - The entitlement arrived with iOS 16. Nearby
        //    Interaction shipped in iOS 14 and NISession.isSupported
        //    is deprecated FROM 16 -- so two OS versions of
        //    foreground ranging predate the entitlement entirely,
        //    and requiring it would have broken every app built
        //    against them.
        //  - NIError declares no missing-entitlement code. Its
        //    failures are InvalidConfiguration, SessionFailed,
        //    ResourceUsageTimeout, ActiveSessionsLimitExceeded,
        //    UserDidNotAllow, InvalidARConfiguration and
        //    AccessoryPeerDeviceUnavailable. What gates a session
        //    on consent is UserDidNotAllow, and what governs that
        //    is the NSNearbyInteraction* usage string the catalog
        //    entry already injects.
        //  - Apple documents the capability as permitting Nearby
        //    Interaction in the BACKGROUND.
        //
        // Injecting it unconditionally is not free: an entitlement
        // the App ID does not carry fails codesigning with an error
        // naming the entitlement and not the reason it appeared,
        // which is the trap com.apple.developer.homekit sets and
        // the reason that one is behind a hint too. So the cost of
        // being wrong in this direction is every ranging app
        // failing to sign; the cost of being wrong the other way
        // is background ranging needing one build hint.
        // RangingCapabilities.isBackgroundRangingSupported()
        // reports false regardless, so nothing promises it.
        if ("true".equalsIgnoreCase(request.getArg(
                "ios.nearby.background", "false"))) {
            trace.hinted("nearbyRanging", "ios.nearby.background");
            request.putArgument("ios.entitlements.com.apple"
                    + ".developer.nearby-interaction", "true");
            String modes = request.getArg("ios.background_modes",
                    "");
            if (!modes.contains("nearby-interaction")) {
                request.putArgument("ios.background_modes",
                        modes.length() == 0
                                ? "nearby-interaction"
                                : modes + ",nearby-interaction");
            }
        }
    }

    /// The Bonjour service types and the local-network purpose string of nearby transport.
    void nearbyTransportDeclarations(BuildRequest request) throws BuildException {
        if (!usesNearbyTransport) {
            return;
        }
        declares("nearbyTransport", "NSLocalNetworkUsageDescription");
        // iOS 14 refuses a MultipeerConnectivity browse whose
        // Bonjour service types are not declared, and the refusal
        // is a silent "no peers found" rather than an error.
        java.util.List<String> serviceTypes =
                IPhoneBuilder.bonjourServiceTypes(request);
        boolean hintSet = request
                .getArg("ios.nearby.serviceType", "").trim()
                .length() > 0;
        // Logged always. iOS browses only what is declared here,
        // and the runtime now REFUSES an undeclared type rather
        // than browsing into the void -- so a developer whose
        // service id is not on this line gets a build log that
        // says what to add, instead of an app that finds no peers.
        log("Nearby transport declares Bonjour service type(s) "
                + serviceTypes
                + (hintSet ? ""
                        : " (derived from the package name; set"
                        + " ios.nearby.serviceType to a"
                        + " comma-separated list of the service"
                        + " ids this app passes to"
                        + " startAdvertising)"));
        mergeNearbyBonjourServices(request, serviceTypes,
                usesBonjour);
        // The disclosure is MANDATORY, so an unusable one is
        // refused rather than shipped.
        //
        // The catalog supplies a default, but only where the app
        // set nothing: "false" suppresses the key outright and a
        // blank value renders an empty string, and iOS treats
        // either as no disclosure at all -- so MultipeerConnectivity
        // finds no peers and says nothing about why. Refused here,
        // before the cloud slot is spent, the way the Matter flow
        // refuses a build it knows cannot work.
        // The EFFECTIVE value, not the hint. ios.plistInject
        // wins over the hint in the renderer, so a fragment
        // declaring this key as <false/> or as a blank string
        // left the catalog's perfectly good default sitting in
        // the hint, unread -- and the validator that was meant
        // to catch exactly that passed it. effectivePurposeString
        // resolves what the plist will actually carry.
        String localNetwork = IPhoneBuilder.effectivePurposeString(request,
                "ios.NSLocalNetworkUsageDescription");
        if (localNetwork == null
                || localNetwork.trim().length() == 0
                || "false".equalsIgnoreCase(localNetwork.trim())) {
            throw new RuntimeException(
                    "This app uses com.codename1.nearby.transport,"
                    + " which iOS will not let discover or"
                    + " advertise without a local-network purpose"
                    + " string, and"
                    + " ios.NSLocalNetworkUsageDescription is set"
                    + " to '" + localNetwork + "'. Give it a"
                    + " sentence telling the user why the app"
                    + " looks for nearby devices, or remove the"
                    + " hint and let the build supply one.");
        }
    }

    /// The CarPlay entitlements of the categories the project asked for.
    void carPlayEntitlements(BuildRequest request) {
        if (!usesCar) {
            return;
        }
        // ios.carplay.audio / .messaging / .navigation / .poi -> the matching Apple CarPlay
        // entitlement. Default to the audio entitlement when no category is specified so a
        // basic browse/now-playing app works out of the box.
        boolean audio = request.getArg("ios.carplay.audio", "false").equals("true");
        boolean messaging = request.getArg("ios.carplay.messaging", "false").equals("true");
        boolean navigation = request.getArg("ios.carplay.navigation", "false").equals("true");
        boolean poi = request.getArg("ios.carplay.poi", "false").equals("true");
        if (!audio && !messaging && !navigation && !poi) {
            audio = true;
        }
        if (audio) {
            putCarPlayEntitlement(request, "com.apple.developer.carplay-audio");
        }
        if (messaging) {
            putCarPlayEntitlement(request, "com.apple.developer.carplay-communication");
        }
        if (navigation) {
            putCarPlayEntitlement(request, "com.apple.developer.carplay-maps");
        }
        if (poi) {
            putCarPlayEntitlement(request, "com.apple.developer.carplay-driving-task");
        }
    }

    /// The Sign in with Apple entitlement.
    void appleSignInEntitlement(BuildRequest request) {
        if (usesAppleSignIn) {
            if (request.getArg(
                    "ios.entitlements.com.apple.developer.applesignin",
                    null) == null) {
                request.putArgument(
                        "ios.entitlements.com.apple.developer.applesignin",
                        "Default");
            }
        }
    }

    /// The App Attest environment entitlement.
    void appAttestEntitlement(BuildRequest request) {
        if (appAttest) {
            trace.hinted("appAttest", "ios.appAttest");
        }
        if (appAttest && request.getArg(
                "ios.entitlements.com.apple.developer.devicecheck.appattest-environment",
                null) == null) {
            String appAttestEnv = request.getArg("ios.appAttest.environment",
                    request.getArg("ios.buildType", "debug").equals("debug") ? "development" : "production");
            request.putArgument(
                    "ios.entitlements.com.apple.developer.devicecheck.appattest-environment",
                    appAttestEnv);
        }
    }

    /// The time-sensitive and critical notification entitlements.
    void notificationEntitlements(BuildRequest request) {
        for (String hint : new String[] {"ios.timeSensitiveNotifications", "ios.criticalAlerts"}) {
            if ("true".equals(request.getArg(hint, "false"))) {
                trace.hinted("notifications", hint);
            }
        }
        if ("true".equals(request.getArg("ios.timeSensitiveNotifications", "false"))
                && request.getArg("ios.entitlements.com.apple.developer.usernotifications.time-sensitive", null) == null) {
            request.putArgument("ios.entitlements.com.apple.developer.usernotifications.time-sensitive", "true");
        }
        if ("true".equals(request.getArg("ios.criticalAlerts", "false"))
                && request.getArg("ios.entitlements.com.apple.developer.usernotifications.critical-alerts", null) == null) {
            request.putArgument("ios.entitlements.com.apple.developer.usernotifications.critical-alerts", "true");
        }
    }

    /// The entitlement and the location purpose string behind reading the Wi-Fi network name.
    void wifiInfoDeclarations(BuildRequest request) {
        if (!usesWifiInfo) {
            return;
        }
        declares("wifiInfo", "NSLocationWhenInUseUsageDescription");
        // Reading SSID/BSSID on iOS 13+ requires the wifi-info
        // entitlement AND a granted CoreLocation authorization.
        if (request.getArg(
                "ios.entitlements.com.apple.developer.networking.wifi-info",
                null) == null) {
            request.putArgument(
                    "ios.entitlements.com.apple.developer.networking.wifi-info",
                    "true");
        }
        // CoreLocation is what iOS checks behind the scenes for
        // CNCopyCurrentNetworkInfo. Default the description if the
        // developer did not set one; the user-facing prompt comes
        // from this string.
        if (request.getArg("ios.locationUsageDescription", null) == null
                && request.getArg("ios.NSLocationWhenInUseUsageDescription", null) == null) {
            request.putArgument("ios.locationUsageDescription",
                    "Allow access to your location to read the current Wi-Fi network name.");
        }
    }

    /// The hotspot configuration entitlement.
    void wifiHotspotEntitlement(BuildRequest request) {
        if (!usesWifiHotspotConfig) {
            return;
        }
        if (request.getArg(
                "ios.entitlements.com.apple.developer.networking.HotspotConfiguration",
                null) == null) {
            request.putArgument(
                    "ios.entitlements.com.apple.developer.networking.HotspotConfiguration",
                    "true");
        }
    }

    /// The local-network purpose string and the service types of Bonjour discovery.
    void bonjourDeclarations(BuildRequest request) {
        if (!usesBonjour) {
            return;
        }
        declares("bonjour", "NSLocalNetworkUsageDescription");
        // iOS 14 requires NSLocalNetworkUsageDescription before any
        // mDNS traffic can flow; without it discovery silently
        // returns nothing.
        if (request.getArg("ios.NSLocalNetworkUsageDescription", null) == null) {
            request.putArgument("ios.NSLocalNetworkUsageDescription",
                    "Allow access to devices on your local network to discover services advertised via Bonjour.");
        }
        // The NSBonjourServices array enumerates the service types
        // the app expects to discover. We seed it with HTTP since
        // that's the most common; developers should add specific
        // types via ios.NSBonjourServices = "_myapp._tcp.,_http._tcp."
        if (request.getArg("ios.NSBonjourServices", null) == null) {
            request.putArgument("ios.NSBonjourServices", "_http._tcp.");
        }
    }

    /// The card emulation entitlements.
    void nfcHceEntitlements(BuildRequest request) {
        if (usesNfcHce) {
            if (request.getArg(
                    "ios.entitlements.com.apple.developer.nfc.hce",
                    null) == null) {
                request.putArgument(
                        "ios.entitlements.com.apple.developer.nfc.hce",
                        "true");
            }
            String aids = request.getArg("ios.hceAids",
                    request.getArg("android.hceAids", null));
            if (aids != null && aids.length() > 0
                    && request.getArg(
                        "ios.entitlements.com.apple.developer.nfc.hce.iso7816.select-identifiers",
                        null) == null) {
                StringBuilder list = new StringBuilder();
                for (String aid : aids.split("[,;]")) {
                    aid = aid.trim();
                    if (aid.length() == 0) {
                        continue;
                    }
                    if (list.length() > 0) {
                        list.append("\n");
                    }
                    list.append(aid);
                }
                request.putArgument(
                        "ios.entitlements.com.apple.developer.nfc.hce.iso7816.select-identifiers",
                        list.toString());
            }
        }
    }

    /// Whether the build lets a debugger on the developer's machine attach.
    static boolean onDeviceDebugging(BuildRequest request) {
        return "true".equalsIgnoreCase(request.getArg("ios.onDeviceDebug", "false"))
                && "debug".equals(request.getArg("ios.buildType", "debug"));
    }

    /// The local-network purpose string of an on-device debugging build.
    void debugProxyPurposeString(BuildRequest request, String proxyHost) {
        if (!IPhoneBuilder.isLoopbackDebugProxyHost(proxyHost)) {
            trace.hinted("onDeviceDebug", "ios.onDeviceDebug");
            declares("onDeviceDebug", "NSLocalNetworkUsageDescription");
            applyCatalogPlistEntry(request, new String[] {
                "NSLocalNetworkUsageDescription",
                "Connects to the Codename One debugging proxy on your computer. "
                        + "This is a development build."});
        }
    }

    /// The Info.plist fragment with the collected purpose strings added.
    String appendPurposeStrings(String plist) {
        String inject = plist;
        // The keys the fragment DECLARES, not the text it happens to contain. A comment
        // mentioning NSBluetoothAlwaysUsageDescription -- or a purpose string of another key
        // that names it -- suppressed the generated value, and the app was terminated on the
        // device for a disclosure the build had approved. Recomputed here because everything
        // above appends to inject as it goes.
        java.util.List<String> declaredKeys = WatchNativeBuilder.injectedPlistKeys(inject);
        for (String privacyKey : privacyUsageDescriptions.keySet()) {
            if (!declaredKeys.contains(privacyKey)) {
                if (privacyKey.toLowerCase(java.util.Locale.ROOT).contains("location")) {
                    // We add location usage descriptions after when we deal with the ios.locationUsageDescription
                    // build hint.
                    continue;
                }
                String val = privacyUsageDescriptions.get(privacyKey);
                if (!isOff(val)) {
                    inject += "\n<key>"+privacyKey+"</key><string>"+val+"</string>";
                }
            }

        }
        return inject;
    }

    /// The text for location while the application is open: the hint named after the Info.plist
    /// key, else ios.locationUsageDescription, or null when neither is set. Builds once read only the
    /// general one here, so with both set the text of this prompt is the other one now: the hint that
    /// names the prompt did nothing.
    static String locationText(BuildRequest request) {
        return textOr(request.getArg("ios.NSLocationWhenInUseUsageDescription", null),
                textOr(request.getArg("ios.locationUsageDescription", null), null));
    }

    /// The define of CodenameOne_GLViewController.h that compiles in what a purpose string is for:
    /// NSCameraUsageDescription is INCLUDE_CAMERA_USAGE, and the one key without NS keeps its name.
    static String usageDefine(String privacyKey) {
        String name = privacyKey.startsWith("NS") ? privacyKey.substring(2) : privacyKey;
        return "INCLUDE_" + name.replace("UsageDescription", "_USAGE").toUpperCase(java.util.Locale.ROOT);
    }

    /// The text of a hint, or `otherwise` when it is not set, blank or turned off.
    private static String textOr(String hint, String otherwise) {
        return hint == null || hint.trim().isEmpty() || isOff(hint) ? otherwise : hint;
    }

    /// Whether a text is turned off. A settings file keeps the spaces after a value.
    private static boolean isOff(String hint) {
        return hint != null && "false".equalsIgnoreCase(hint.trim());
    }

    /// The Info.plist fragment with the location purpose strings.
    String appendLocationPurposeStrings(BuildRequest request, String plist, int xcodeVersion) {
        String text = locationText(request);
        if (text == null) {
            return plist;
        }
        boolean background = request.getArg("ios.background_modes", "").contains("location");
        if (xcodeVersion < 9) {
            return withKey(plist, background ? "NSLocationAlwaysUsageDescription"
                    : "NSLocationWhenInUseUsageDescription", text);
        }
        String inject = withKey(plist, "NSLocationWhenInUseUsageDescription", text);
        if (background) {
            // The general text is the older of the two, and the one written for the background.
            text = textOr(request.getArg("ios.NSLocationAlwaysUsageDescription", null),
                    textOr(request.getArg("ios.locationUsageDescription", null), text));
            inject = withKey(inject, "NSLocationAlwaysUsageDescription", text);
            inject = withKey(inject, "NSLocationAlwaysAndWhenInUseUsageDescription",
                    textOr(request.getArg("ios.NSLocationAlwaysAndWhenInUseUsageDescription", null), text));
        }
        return inject;
    }

    private static String withKey(String plist, String key, String text) {
        return plist.contains(key) ? plist : plist + "\n<key>" + key + "</key> \t<string>" + text + "</string>";
    }

    /// The BGTaskScheduler identifiers the build permits, or null.
    static String backgroundProcessingIds(BuildRequest request) {
        String backgroundProcessingIds = request.getArg("ios.backgroundProcessingIds", null);
        if (backgroundProcessingIds == null && "true".equals(request.getArg("ios.usesBackgroundProcessing", "false"))) {
            backgroundProcessingIds = request.getPackageName() + ".processing";
        }
        return backgroundProcessingIds;
    }

    /// The modes a build writes for `ios.background_modes`: they are separated by commas alone, and
    /// `music` is another name for `audio`.
    static List<String> writtenModes(String hint) {
        List<String> out = new ArrayList<String>();
        for (String mode : hint.split(",")) {
            String m = mode.trim();
            if (!m.isEmpty()) {
                out.add("music".equals(m) ? "audio" : m);
            }
        }
        return out;
    }

    /// The Info.plist fragment with the background modes added.
    String appendBackgroundModes(BuildRequest request, String plist) throws IOException {
        String inject = plist;
        String backgroundModesStr = request.getArg("ios.background_modes", null);
        if (includePush || "true".equals(request.getArg("ios.delayPushCompletion", "false")) ||
                "true".equals(request.getArg("delayPushCompletion", "false"))) {
            if (!includePush) {
                // cn1-rule: NotesOnlyFirst - the hint is named only where it is the cause
                trace.hinted("push", "true".equals(request.getArg("ios.delayPushCompletion", "false"))
                        ? "ios.delayPushCompletion" : "delayPushCompletion");
            }
            declares("push", "remote-notification");
            if (backgroundModesStr == null || !backgroundModesStr.contains("remote-notification")) {
                if (backgroundModesStr == null) {
                    backgroundModesStr = "";
                } else {
                    backgroundModesStr += ",";
                }
                backgroundModesStr += "remote-notification";
            }
        }

        // Constraint-aware background work / BackgroundTask map to BGTaskScheduler. The
        // permitted identifiers are declared via ios.backgroundProcessingIds (comma list,
        // default <packageName>.processing). Their presence implies the "processing"
        // background mode.
        String backgroundProcessingIds = backgroundProcessingIds(request);
        if (backgroundProcessingIds != null && backgroundProcessingIds.trim().length() > 0) {
            trace.hinted("backgroundProcessing",
                    request.getArg("ios.backgroundProcessingIds", null) != null
                            ? "ios.backgroundProcessingIds" : "ios.usesBackgroundProcessing");
            declares("backgroundProcessing", "processing");
            if (backgroundModesStr == null || !backgroundModesStr.contains("processing")) {
                backgroundModesStr = (backgroundModesStr == null || backgroundModesStr.trim().length() == 0)
                        ? "processing" : backgroundModesStr + ",processing";
            }
        }

        if (backgroundModesStr != null) {
            // The LIVE key, read the way the VoIP branch far above reads
            // it. A raw substring test saw a declaration the project had
            // COMMENTED OUT: that branch stripped comments, concluded the
            // project supplies no modes and set ios.background_modes, and
            // then this one found the commented text and refused the build
            // for using both mechanisms. The plist parser sees what the
            // stripped read sees, so this is the reading that matches what
            // ships.
            if (IPhoneBuilder.plistKeyNamed(IPhoneBuilder.plistWithoutComments(inject),
                    "UIBackgroundModes", 0) < 0) {
                inject += "\n<key>UIBackgroundModes</key><array>";
                for (String mode : writtenModes(backgroundModesStr)) {
                    inject += "<string>" + mode + "</string>\n";
                }
                inject += "</array>";
            } else {
                throw new IOException("You cannot use both ios.background_modes build hint and use UIBackgroundModes in the ios.plistInject build hint.  Choose one or the other");

            }
        }
        return inject;
    }
}
