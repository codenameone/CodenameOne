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
package com.codename1.certificatewizard.api;

import java.util.ArrayList;
import java.util.List;

public final class WizardDecisions {
    public static final String WIDGET_EXTENSION_SUFFIX = ".CN1Widgets";

    /// The document provider extension's App ID is the app's plus this, matching the target name
    /// IPhoneBuilder generates and the PRODUCT_BUNDLE_IDENTIFIER it stamps on it. Apple signs an
    /// extension against its own App ID, so a mismatch here is a signing failure at archive time.
    public static final String DOCUMENT_PROVIDER_EXTENSION_SUFFIX = ".CN1Documents";

    private WizardDecisions() {
    }

    public static String widgetExtensionBundleId(String mainBundleId) {
        if (mainBundleId == null || mainBundleId.trim().isEmpty()) {
            return null;
        }
        return mainBundleId.trim() + WIDGET_EXTENSION_SUFFIX;
    }

    public static String documentProviderExtensionBundleId(String mainBundleId) {
        if (mainBundleId == null || mainBundleId.trim().isEmpty()) {
            return null;
        }
        return mainBundleId.trim() + DOCUMENT_PROVIDER_EXTENSION_SUFFIX;
    }

    /// The document provider's App ID, honouring a target renamed through its build settings.
    ///
    /// The project can override PRODUCT_BUNDLE_IDENTIFIER for the generated target and the
    /// builder applies it, so provisioning the default name would create an App ID and profiles
    /// for a target nobody is building -- setup reporting success and the build then failing in
    /// signing. The provisioning preflight reads the same override.
    public static String documentProviderExtensionBundleId(String mainBundleId, String override) {
        if (override != null && !override.trim().isEmpty()) {
            return override.trim();
        }
        return documentProviderExtensionBundleId(mainBundleId);
    }

    /// The App Groups a project declares in ios.app_groups.
    ///
    /// Commas AND whitespace, which is how IPhoneBuilder reads the same hint and how the
    /// documented format writes it. Splitting on commas alone turned "group.a group.b" into one
    /// identifier: the wizard then tried to create a group by that impossible name instead of
    /// preserving the two the project already had, and the App ID lost both.
    public static java.util.List<String> declaredAppGroups(String declared) {
        java.util.List<String> groups = new java.util.ArrayList<String>();
        if (declared == null) {
            return groups;
        }
        for (String token : declared.split("[,\\s]+")) {
            String trimmed = token.trim();
            if (!trimmed.isEmpty() && !groups.contains(trimmed)) {
                groups.add(trimmed);
            }
        }
        return groups;
    }

    public static String defaultAppGroup(String packageName) {
        if (packageName == null || packageName.trim().isEmpty()) {
            return null;
        }
        return "group." + packageName.trim();
    }

    public static boolean profileRequiresDevices(String profileType) {
        return "IOS_APP_DEVELOPMENT".equals(profileType) || "IOS_APP_ADHOC".equals(profileType)
                || "MAC_APP_DEVELOPMENT".equals(profileType)
                || "MAC_CATALYST_APP_DEVELOPMENT".equals(profileType);
    }

    public static String requiredCertificateType(String profileType) {
        if ("IOS_APP_DEVELOPMENT".equals(profileType)) {
            return "IOS_DEVELOPMENT";
        }
        if ("MAC_APP_DEVELOPMENT".equals(profileType) || "MAC_CATALYST_APP_DEVELOPMENT".equals(profileType)) {
            return "MAC_APP_DEVELOPMENT";
        }
        if ("MAC_APP_STORE".equals(profileType) || "MAC_CATALYST_APP_STORE".equals(profileType)) {
            return "MAC_APP_DISTRIBUTION";
        }
        if ("MAC_APP_DIRECT".equals(profileType) || "MAC_CATALYST_APP_DIRECT".equals(profileType)) {
            return "DEVELOPER_ID_APPLICATION";
        }
        return "IOS_DISTRIBUTION";
    }

    /// Whether a certificate of this type can sign a profile that requires `required`.
    ///
    /// Not an equality test, because Apple's generic "Apple Development" (DEVELOPMENT) and "Apple
    /// Distribution" (DISTRIBUTION) types supersede the platform-specific ones and are valid
    /// wherever those are. An account whose certificates came back from a reconcile holding only
    /// those was told it had no compatible certificate at all and sent off to generate a
    /// redundant one. isDevelopmentCertificate in the wizard already counts DEVELOPMENT as a
    /// development certificate for both platforms, so this is the same reading applied to the
    /// distribution half.
    ///
    /// Deliberately not a "kind" test: DEVELOPER_ID_APPLICATION and MAC_INSTALLER_DISTRIBUTION are
    /// distribution certificates too, and neither can sign what the other is for. Only the two
    /// generic types widen anything.
    public static boolean certificateTypeSatisfies(String required, String certificateType) {
        if (required == null || certificateType == null) {
            return false;
        }
        if (required.equals(certificateType)) {
            return true;
        }
        if ("DEVELOPMENT".equals(certificateType)) {
            return "IOS_DEVELOPMENT".equals(required) || "MAC_APP_DEVELOPMENT".equals(required);
        }
        if ("DISTRIBUTION".equals(certificateType)) {
            return "IOS_DISTRIBUTION".equals(required) || "MAC_APP_DISTRIBUTION".equals(required);
        }
        return false;
    }

    /// The first https address in a message, without the punctuation of the sentence around it, or null.
    public static String firstLink(String message) {
        int from = message == null ? -1 : message.indexOf("https://");
        if (from < 0) {
            return null;
        }
        int to = from;
        while (to < message.length() && " \t\r\n()<>\"'".indexOf(message.charAt(to)) < 0) {
            to++;
        }
        while (".,;:!?".indexOf(message.charAt(to - 1)) >= 0) {
            to--;
        }
        return to - from > "https://".length() ? message.substring(from, to) : null;
    }

    public static List<SigningState.Certificate> compatibleCertificates(SigningState state, String profileType) {
        String required = requiredCertificateType(profileType);
        List<SigningState.Certificate> out = new ArrayList<SigningState.Certificate>();
        for (SigningState.Certificate c : state.certificates) {
            if ("ACTIVE".equals(c.status()) && certificateTypeSatisfies(required, c.certificateType())
                    && c.appleCertId() != null && c.privateKeyPresent()) {
                out.add(c);
            }
        }
        return out;
    }

    /// The certificate the overview's "Apple distribution certificate" card is about, or null when
    /// the account has none.
    ///
    /// It reported `certificates.get(0)` -- the first row of an unfiltered list -- so an account
    /// holding a Mac certificate was told "Apple distribution certificate: Ready" beside the name
    /// of a MAC APP DISTRIBUTION certificate, which cannot sign an iOS build and was never going
    /// to be chosen for one (issue #5773). Nothing downstream was wrong; the panel was. Answering
    /// from [#compatibleCertificates] makes the card agree with the code that actually picks.
    public static SigningState.Certificate distributionCertificateForOverview(SigningState state) {
        List<SigningState.Certificate> compatible = compatibleCertificates(state, "IOS_APP_STORE");
        return compatible.isEmpty() ? null : compatible.get(0);
    }

    /// The profile the overview's "App Store profile" card is about, or null when there is none.
    ///
    /// Same defect, same shape: `profiles.get(0)` called a Development profile the App Store
    /// profile. Three things have to match, and each has been wrong in this card at some point:
    ///
    ///  - the TYPE, because a Development profile is not an App Store profile;
    ///  - the STATE, because a profile Apple has marked INVALID is one the next build cannot
    ///    sign with, and "Ready" is the same false assurance;
    ///  - the BUNDLE ID, because the card speaks for THIS project. An account accumulates
    ///    profiles for every app its team ships, and once "Sync with Apple" imports the whole
    ///    account rather than only what this wizard created, another app's App Store profile is
    ///    the likely first match -- announced "Ready" here and then refused by
    ///    IOSProvisioningPreflight, which compares the same two things.
    ///
    /// `projectBundleId` null or blank means the project's identifier could not be read, and the
    /// filter is skipped rather than guessed: the same rule the preflight follows, because a card
    /// reading "None yet" beside a perfectly good profile is its own kind of wrong.
    public static SigningState.Profile appStoreProfileForOverview(SigningState state,
                                                                  String projectBundleId) {
        String wanted = projectBundleId == null ? null : projectBundleId.trim();
        for (SigningState.Profile p : state.profiles) {
            if (!"IOS_APP_STORE".equals(p.profileType())
                    || !(p.status() == null || "ACTIVE".equals(p.status()))) {
                continue;
            }
            if (wanted != null && !wanted.isEmpty() && !wanted.equals(p.bundleId())) {
                continue;
            }
            return p;
        }
        return null;
    }

    /// The one input still missing before a profile can be created, phrased for the user, or null
    /// when nothing is. Reported in the same order the dialog lays the sections out, so the
    /// message always points at the first thing above the button rather than at whichever check
    /// happens to be written first.
    public static String describeMissingProfileInput(String profileType, String bundleId,
                                                     List<String> certificateIds, List<String> deviceIds,
                                                     String name) {
        if (profileType == null) {
            return "Choose a profile type to continue.";
        }
        if (bundleId == null) {
            return "Choose the bundle ID this profile is for.";
        }
        if (certificateIds == null || certificateIds.isEmpty()) {
            return "Choose a " + humanCertificateType(requiredCertificateType(profileType)) + " certificate.";
        }
        if (profileRequiresDevices(profileType) && (deviceIds == null || deviceIds.isEmpty())) {
            return "Select at least one device for this profile type.";
        }
        if (name == null || name.trim().isEmpty()) {
            return "Enter a name for the profile.";
        }
        return null;
    }

    private static String humanCertificateType(String certificateType) {
        if (certificateType == null) {
            return "signing";
        }
        return certificateType.replace("IOS_", "").replace("MAC_", "Mac ")
                .replace("DEVELOPER_ID_", "Developer ID ").replace('_', ' ').toLowerCase();
    }

    /// The certificates a profile of this type may be created against.
    ///
    /// Deliberately weaker than [#compatibleCertificates]: creating a profile sends only the
    /// certificate's Apple ID, so a locally stored private key is not needed for it. That key is
    /// needed to EXPORT the .p12 afterwards, which is why the auto-setup and reuse path insists
    /// on it -- but insisting on it here hides a perfectly valid certificate that came back from
    /// a sync with Apple and tells its owner to generate a second one they do not need.
    ///
    /// The type match is kept, because that one is not a preference: Apple rejects a profile
    /// whose certificate is the wrong kind for it.
    public static List<SigningState.Certificate> profileCertificateChoices(SigningState state, String profileType) {
        String required = requiredCertificateType(profileType);
        List<SigningState.Certificate> out = new ArrayList<SigningState.Certificate>();
        for (SigningState.Certificate c : state.certificates) {
            if ("ACTIVE".equals(c.status()) && certificateTypeSatisfies(required, c.certificateType())
                    && c.appleCertId() != null) {
                out.add(c);
            }
        }
        return out;
    }

    /// The App IDs that belong to the project the wizard was opened from: its own bundle
    /// identifier, and the ones the wizard derives from it for the extensions a build
    /// generates (`.CN1Widgets`, `.CN1Documents`).
    ///
    /// An account accumulates App IDs -- one per app, per test, per colleague -- and the
    /// profile dialog offered all of them with equal weight, which is a list to search
    /// rather than a choice to make when exactly one of them can sign this project
    /// (issue #5654). The full list stays one click away rather than being removed: a
    /// profile for a bundle the project does not declare is unusual, not wrong.
    ///
    /// Empty when the project's identifier is not registered at all, so a caller can tell
    /// "nothing to narrow to" from "narrowed to one" and fall back to the whole list
    /// instead of showing an empty picker.
    public static List<SigningState.BundleId> projectBundleIds(List<SigningState.BundleId> all,
                                                               String projectBundleId) {
        List<SigningState.BundleId> out = new ArrayList<SigningState.BundleId>();
        if (all == null || projectBundleId == null || projectBundleId.trim().isEmpty()) {
            return out;
        }
        String wanted = projectBundleId.trim();
        for (SigningState.BundleId b : all) {
            String identifier = b.identifier() == null ? null : b.identifier().trim();
            if (identifier == null) {
                continue;
            }
            if (identifier.equals(wanted) || identifier.startsWith(wanted + ".")) {
                out.add(b);
            }
        }
        return out;
    }

    /// Whether an App ID registered for `platform` covers a profile that needs `required`.
    ///
    /// Apple's App ID identifiers are unique across the whole account rather than per
    /// platform, so an identifier already registered for iOS cannot be registered a
    /// second time for macOS -- the attempt comes back as "An App ID with Identifier
    /// '...' is not available. Please enter a different string." (issue #5652). A
    /// registration marked UNIVERSAL already covers both, and one whose platform the
    /// service does not report cannot be told apart from it, so both count: reading them
    /// as "not the platform I need" is what sent automatic setup off to create the
    /// duplicate Apple always refuses.
    public static boolean bundlePlatformSatisfies(String required, String platform) {
        if (required == null || platform == null || platform.trim().isEmpty()) {
            return true;
        }
        String actual = platform.trim();
        return required.equals(actual) || "UNIVERSAL".equals(actual);
    }

    /// The App IDs a profile of this platform can be created against.
    ///
    /// The dialog used to list every App ID whatever the profile type was, so a Mac App
    /// Store profile could be pointed at an iOS App ID and Apple rejected the request --
    /// the same "the wizard said it was fine" gap the certificate list closed. The
    /// certificate section beside it is filtered exactly this way.
    ///
    /// Note this excludes the KNOWN WRONG platform rather than requiring the known right
    /// one, for the reason [#isUsableDevice] gives: UNIVERSAL covers both, and a value the
    /// service did not report must not empty the picker. Offering one App ID too many
    /// costs a rejected request; offering none costs the whole flow.
    public static List<SigningState.BundleId> usableBundleIds(List<SigningState.BundleId> all,
                                                              String requiredPlatform) {
        List<SigningState.BundleId> out = new ArrayList<SigningState.BundleId>();
        if (all == null) {
            return out;
        }
        for (SigningState.BundleId b : all) {
            if (bundlePlatformSatisfies(requiredPlatform, b.platform())) {
                out.add(b);
            }
        }
        return out;
    }

    /// The installer certificate type that goes with an application certificate, or null when
    /// the type signs nothing that is packaged.
    ///
    /// A Mac `.pkg` is signed by `productbuild` with an installer certificate, which is a
    /// different certificate from the one that signs the application inside it: "3rd Party Mac
    /// Developer Installer" for the App Store, "Developer ID Installer" for direct download. The
    /// cloud builder imports ONE PKCS#12 per build, so the installer identity has to travel in
    /// the same file as the application identity. The wizard used to install the application
    /// identity alone, and every Mac App Store build signed that way stopped at the package.
    public static String installerCertificateType(String applicationCertificateType) {
        if ("MAC_APP_DISTRIBUTION".equals(applicationCertificateType)
                || "DISTRIBUTION".equals(applicationCertificateType)) {
            return "MAC_INSTALLER_DISTRIBUTION";
        }
        // Not DEVELOPER_ID_APPLICATION_G2: the signing service pairs the three types above
        // and refuses an installer for any other, which would fail the whole install over a
        // certificate that channel does not require.
        if ("DEVELOPER_ID_APPLICATION".equals(applicationCertificateType)) {
            return "DEVELOPER_ID_INSTALLER";
        }
        return null;
    }

    /// Whether a build signed for this profile type cannot be produced without an installer
    /// identity. The App Store takes a signed `.pkg` and nothing else. Developer ID ships a
    /// `.dmg` unless the project asks for a package, so there the installer is paired when the
    /// account has one and is not demanded when it does not.
    public static boolean installerRequired(String profileType) {
        // Not Catalyst: that slice is exported by the iOS build, which never runs productbuild
        // and reads no installer identity.
        return "MAC_APP_STORE".equals(profileType);
    }

    /// The installer certificate to put in the same PKCS#12 as `application`: the active one of
    /// the matching type that expires last and whose private key is held, or null. A certificate
    /// that was only synced from Apple has no key here and cannot be exported, so it is never
    /// the answer however valid it is.
    public static SigningState.Certificate installerFor(SigningState state, SigningState.Certificate application) {
        String type = application == null ? null : installerCertificateType(application.certificateType());
        if (type == null || state == null) {
            return null;
        }
        SigningState.Certificate best = null;
        long now = System.currentTimeMillis();
        for (SigningState.Certificate c : state.certificates) {
            if (!type.equals(c.certificateType()) || !"ACTIVE".equals(c.status()) || !c.privateKeyPresent()) {
                continue;
            }
            if (c.expiresAt() != null && c.expiresAt().longValue() <= now) {
                continue;
            }
            if (best == null || expiry(c) > expiry(best)) {
                best = c;
            }
        }
        return best;
    }

    private static long expiry(SigningState.Certificate c) {
        return c.expiresAt() == null ? Long.MAX_VALUE : c.expiresAt().longValue();
    }

    /// The name a builder finds a certificate of this type by, or null for a type no Mac build
    /// is signed with.
    ///
    /// It is the leading part of the certificate's common name, which is what `codesign`,
    /// `productbuild` and `security find-identity` all match on. The Mac builder's own default
    /// for the App Store is "Apple Distribution"; a MAC_APP_DISTRIBUTION certificate is named
    /// "3rd Party Mac Developer Application", so a project signed with one has to say so or the
    /// build looks for an identity the PKCS#12 does not hold.
    public static String signingIdentityName(String certificateType) {
        if ("MAC_APP_DISTRIBUTION".equals(certificateType)) {
            return "3rd Party Mac Developer Application";
        }
        if ("DISTRIBUTION".equals(certificateType)) {
            return "Apple Distribution";
        }
        if ("DEVELOPER_ID_APPLICATION".equals(certificateType)
                || "DEVELOPER_ID_APPLICATION_G2".equals(certificateType)) {
            return "Developer ID Application";
        }
        if ("MAC_INSTALLER_DISTRIBUTION".equals(certificateType)) {
            return "3rd Party Mac Developer Installer";
        }
        if ("DEVELOPER_ID_INSTALLER".equals(certificateType)) {
            return "Developer ID Installer";
        }
        return null;
    }

    /// The certificate types the wizard can generate, and how they are labelled.
    ///
    /// Kept here rather than inside the dialog so the set is one thing: every type
    /// [#requiredCertificateType] can ask for has to appear in it, or a picker that sends someone
    /// to the certificate dialog to satisfy that requirement leads them nowhere.
    public static final String[] GENERATABLE_CERTIFICATE_TYPES = {
        "IOS_DISTRIBUTION", "IOS_DEVELOPMENT", "MAC_APP_DISTRIBUTION",
        "MAC_APP_DEVELOPMENT", "DEVELOPER_ID_APPLICATION", "MAC_INSTALLER_DISTRIBUTION"};

    public static final String[] GENERATABLE_CERTIFICATE_LABELS = {
        "iOS Distribution", "iOS Development", "Mac App Store",
        "Mac Development", "Developer ID", "Mac Installer"};

    /// Whether a project's `ios.includePush` hint asks for push notifications.
    ///
    /// Read exactly the way IPhoneBuilder reads it -- absent is off, and only a trimmed,
    /// case-insensitive "true" is on -- because the App ID capability and the entitlement
    /// the build stamps on the app have to agree. Automatic setup used to pass a hardcoded
    /// true instead, so a project that never asked for push got an App ID carrying the
    /// capability, and every profile issued from it carried it too (issue #5657).
    public static boolean pushRequested(String includePushHint) {
        return includePushHint != null && "true".equalsIgnoreCase(includePushHint.trim());
    }

    /// Whether a project needs the push capability, reading the hint AND the one other
    /// thing in the settings file that implies it.
    ///
    /// IPhoneBuilder turns an absent `ios.includePush` into true for an app that
    /// references `com.codename1.call.voip`, because a VoIP call rings through a push --
    /// and it makes that inference from a scan of the compiled classes, which the wizard
    /// does not have and must not guess at. What the wizard can read is the project
    /// declaring the voip background mode, which is the same statement made in the
    /// settings file, and provisions it without inferring anything.
    ///
    /// Only when the hint is absent, and absent means the key is not there at all.
    /// `ios.includePush=` with nothing after it is the project speaking, not silence:
    /// IPhoneBuilder normalises every non-null value that is not a trimmed "true" to
    /// "false", and makes this inference only when the argument is null -- an empty value
    /// is preserved by getArg, so the build it produces does not request push. Reading it
    /// as absent here would put the capability on the App ID, and invalidate and reissue
    /// every profile under it, for a build that never asks for push.
    ///
    /// The residue is a VoIP app that declares neither: the builder infers push for it
    /// from the class scan and the App ID will not grant it. That one is fixed by setting
    /// `ios.includePush=true`, which is what the builder's own error tells a VoIP project
    /// whose hint disagrees.
    public static boolean pushRequested(String includePushHint, String backgroundModesHint) {
        if (pushRequested(includePushHint)) {
            return true;
        }
        return includePushHint == null && declaresVoipBackgroundMode(backgroundModesHint);
    }

    /// Whether a macOS build will carry the APNs entitlement, from the hint that decides
    /// it: `macos.entitlements.apsEnvironment` (or the older `macNative.` spelling).
    ///
    /// Read exactly as MacOSBuildHints.EntitlementOverrides.push does -- `false` and
    /// `none` suppress the entitlement and any other value selects an environment -- so
    /// the Mac App ID grants what the Mac build declares. The two are not the same
    /// question as the iOS one and are deliberately not shared: `ios.includePush` on an
    /// iOS-only push app must not put the capability on a Mac App ID, and the entitlement
    /// here is emitted for a Developer ID build too, not only a store one.
    ///
    /// An absent hint is false, where the builder falls back to scanning the application's
    /// compiled classes for a push registration call. That scan is not reproducible here
    /// and deliberately not approximated: the wizard has no bytecode reader, it is usually
    /// run before the project has ever been compiled -- so a scan would answer "no push"
    /// for exactly the projects that need it, silently -- and a cruder test on what a class
    /// merely names would provision App IDs nobody asked to change, which is the whole of
    /// issue #5657. A build whose entitlement the App ID does not grant is answered by the
    /// Enable push action on the bundle IDs page instead.
    public static boolean macPushRequested(String apsEnvironmentHint) {
        if (apsEnvironmentHint == null || apsEnvironmentHint.trim().isEmpty()) {
            return false;
        }
        String value = apsEnvironmentHint.trim();
        return !"false".equalsIgnoreCase(value) && !"none".equalsIgnoreCase(value);
    }

    /// Whether `ios.background_modes` lists the VoIP mode.
    ///
    /// Matched as a whole token, the way IPhoneBuilder matches it: "remote-notification"
    /// contains no mode as a substring, but "myvoipmode" contains "voip", and a substring
    /// test reads that as VoIP already being declared.
    public static boolean declaresVoipBackgroundMode(String backgroundModes) {
        if (backgroundModes == null) {
            return false;
        }
        for (String token : backgroundModes.split("[,\\s]+")) {
            if ("voip".equalsIgnoreCase(token.trim())) {
                return true;
            }
        }
        return false;
    }

    /// Apple's BundleIdPlatform for the devices a profile of this type can name.
    public static String devicePlatformFor(String profileType) {
        return profileType != null
                && (profileType.startsWith("MAC_APP_") || profileType.startsWith("MAC_CATALYST_APP_"))
                ? "MAC_OS" : "IOS";
    }

    /// Whether Apple will accept this device in a new profile of this type. A device that has been
    /// disabled is still listed on the account, and naming it gets the whole request rejected --
    /// so the same predicate has to decide what a picker OFFERS and what automatic setup SENDS, or
    /// a "select all" quietly builds a request that cannot succeed. The platform matters the same
    /// way: an iPhone cannot be named in a Mac development profile.
    ///
    /// Note the platform test excludes the KNOWN WRONG one rather than requiring the known right
    /// one. The field is an untyped string in the API, documented only as "Apple
    /// BundleIdPlatform", so a value we did not anticipate -- UNIVERSAL, empty, something added
    /// later -- must not silently empty the picker and make a profile type uncreatable. Offering
    /// one device too many costs a rejected request; offering none costs the whole flow.
    public static boolean isUsableDevice(SigningState.Device device, String profileType) {
        if (device == null || !("ENABLED".equals(device.status()) || "ACTIVE".equals(device.status()))) {
            return false;
        }
        String platform = device.platform();
        if (platform == null || platform.trim().isEmpty()) {
            return true;
        }
        String wrong = "MAC_OS".equals(devicePlatformFor(profileType)) ? "IOS" : "MAC_OS";
        return !wrong.equals(platform.trim());
    }

    /// The subset of `selectedIds` that a profile of this type may still name.
    ///
    /// A selection outlives the profile type it was made under: pick devices for iOS Development,
    /// switch to Mac Development, and the picker correctly stops showing those iPhones while the
    /// selection quietly keeps them. canCreateProfile then reads a satisfied device requirement
    /// and the request goes to Apple naming devices of the wrong platform -- invisible, because
    /// nothing on screen shows them any more.
    public static List<String> retainUsableDevices(SigningState state, String profileType,
                                                   List<String> selectedIds) {
        List<String> out = new ArrayList<String>();
        if (selectedIds == null || !profileRequiresDevices(profileType)) {
            return out;
        }
        for (SigningState.Device d : usableDevices(state, profileType)) {
            if (selectedIds.contains(d.id())) {
                out.add(d.id());
            }
        }
        return out;
    }

    public static List<SigningState.Device> usableDevices(SigningState state, String profileType) {
        List<SigningState.Device> out = new ArrayList<SigningState.Device>();
        for (SigningState.Device d : state.devices) {
            if (isUsableDevice(d, profileType)) {
                out.add(d);
            }
        }
        return out;
    }

    public static boolean canCreateProfile(String profileType, String bundleId, List<String> certificateIds,
                                           List<String> deviceIds, String name) {
        if (profileType == null || bundleId == null || certificateIds == null || certificateIds.isEmpty()) {
            return false;
        }
        if (name == null || name.trim().isEmpty()) {
            return false;
        }
        return !profileRequiresDevices(profileType) || (deviceIds != null && !deviceIds.isEmpty());
    }
}
