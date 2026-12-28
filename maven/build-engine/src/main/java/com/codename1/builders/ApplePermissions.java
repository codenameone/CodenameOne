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
import com.codename1.builders.MacOSXcodeProject.MacOSCapabilities;
import com.codename1.build.Log;
import java.io.File;
import java.io.IOException;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Properties;
import java.util.TreeMap;
import java.util.TreeSet;

/// The purpose strings, entitlements and background modes an iOS or a macOS build of an
/// application declares, and why, without running one: no Xcode, no Mac.
///
/// Nothing is decided here. The iOS answer comes from [ApplePermissionDecisions], the very
/// methods [IPhoneBuilder] runs, called in its order; the macOS one from the scanners of
/// [MacOSNativeBuilder] and from [MacOSXcodeProject].
public final class ApplePermissions {

    private static final String ENTITLEMENT_HINT = "ios.entitlements.";
    private static final String APP_GROUPS = "com.apple.security.application-groups";
    private static final String ASSOCIATED_DOMAINS = "com.apple.developer.associated-domains";
    private static final String APS_ENVIRONMENT = "aps-environment";
    private static final String NFC_READER = "NFCReaderUsageDescription";
    private static final String LOCATION = "NSLocationWhenInUseUsageDescription";
    private static final String DEFAULTS = "defaults";

    /// The plist rules every Xcode a build accepts today shares.
    private static final int XCODE_VERSION = 26;

    private ApplePermissions() {
    }

    /// A sentence the system shows when it asks the user for access.
    public static final class PurposeString {
        private final String key;
        private final String text;
        private final boolean builderDefault;

        PurposeString(String key, String text, boolean builderDefault) {
            this.key = key;
            this.text = text;
            this.builderDefault = builderDefault;
        }

        /// The Info.plist key, NSCameraUsageDescription.
        public String key() {
            return key;
        }

        /// The sentence.
        public String text() {
            return text;
        }

        /// Whether the build made the sentence up, because the project supplied none.
        public boolean isBuilderDefault() {
            return builderDefault;
        }
    }

    /// What one application bundle declares. The [PermissionTrace] knows purpose strings,
    /// entitlements and background modes by the names used here.
    public static final class Result {
        private final Map<String, PurposeString> purposeStrings = new LinkedHashMap<String, PurposeString>();
        private final Map<String, String> entitlements = new LinkedHashMap<String, String>();
        private final List<String> backgroundModes = new ArrayList<String>();
        private final List<String> messages = new ArrayList<String>();
        private final List<String> errors = new ArrayList<String>();
        private final List<String> missing = new ArrayList<String>();
        private final List<String> notes = new ArrayList<String>();
        private final PermissionTrace trace;
        private Result watch;
        private Result tv;

        Result(PermissionTrace trace) {
            this.trace = trace;
        }

        /// Info.plist key to purpose string, sorted by key.
        public Map<String, PurposeString> purposeStrings() {
            return Collections.unmodifiableMap(purposeStrings);
        }

        /// Entitlement key to value, sorted by key. The value is spelled as the build hint spells
        /// it: `true`, a string, or the entries of an array one to a line.
        public Map<String, String> entitlements() {
            return Collections.unmodifiableMap(entitlements);
        }

        /// The background modes, in the order the build writes them.
        public List<String> backgroundModes() {
            return Collections.unmodifiableList(backgroundModes);
        }

        /// Why each of them is declared.
        public PermissionTrace trace() {
            return trace;
        }

        /// What the build would refuse, in the words it would use.
        public List<String> messages() {
            return Collections.unmodifiableList(messages);
        }

        /// What the build would report as an error and then go on, so the application lacks it.
        public List<String> errors() {
            return Collections.unmodifiableList(errors);
        }

        /// The purpose strings a watch application is built without, although watchOS refuses the
        /// feature then. One is enough where the build cannot tell which it needs.
        public List<String> missing() {
            return Collections.unmodifiableList(missing);
        }

        /// What this result cannot show, or what the build sets and then never writes.
        public List<String> notes() {
            return Collections.unmodifiableList(notes);
        }

        /// The watch application's own bundle, or null when the build has none.
        public Result watch() {
            return watch;
        }

        /// The tvOS application's own bundle, or null when the build has none.
        public Result tv() {
            return tv;
        }

        private void purpose(String key, String text, boolean builderDefault) {
            purposeStrings.put(key, new PurposeString(key, text, builderDefault));
        }
    }

    /// What an iOS build declares.
    ///
    /// @param classesDir the application's compiled classes
    /// @param libsDir the libraries submitted beside them as archives, or null
    /// @param hints the build hints, without the codename1.arg. prefix
    /// @param mainClassPackage the application's package, which names its app groups
    /// @param log receives what the build would log; may be null
    public static Result ios(File classesDir, File libsDir, Properties hints, String mainClassPackage,
            Log log) {
        return new IosPlan(request(hints, mainClassPackage), log).run(classesDir, libsDir);
    }

    /// What a native macOS build declares. The entitlements are those of every signing channel
    /// the build produces, together.
    ///
    /// @param classesDir the application's compiled classes
    /// @param libsDir the libraries submitted beside them as archives, or null
    /// @param hints the build hints, without the codename1.arg. prefix
    /// @param mainClassPackage the application's package
    /// @param log receives what the build would log; may be null
    public static Result macos(File classesDir, File libsDir, Properties hints, String mainClassPackage,
            Log log) {
        return new MacPlan(hints, mainClassPackage, log).run(classesDir, libsDir);
    }

    private static BuildRequest request(Properties hints, String mainClassPackage) {
        BuildRequest request = new BuildRequest();
        request.setPackageName(mainClassPackage);
        if (hints != null) {
            for (String name : hints.stringPropertyNames()) {
                request.putArgument(name, hints.getProperty(name));
            }
        }
        return request;
    }

    private static boolean isDirectory(File dir) {
        return dir != null && dir.isDirectory();
    }

    private static boolean isPurposeKey(String key) {
        return key.endsWith("UsageDescription");
    }

    private static boolean isBlank(String s) {
        return s == null || s.trim().length() == 0;
    }

    private static String messageOf(Exception ex) {
        return ex.getMessage() == null ? ex.toString() : ex.getMessage();
    }

    /// One feature's decision, as the build takes it.
    private interface Decision {
        void take() throws Exception; // NOPMD SignatureDeclareThrowsException - the decisions throw several types
    }

    /// The iOS decisions, taken in the order IPhoneBuilder takes them.
    private static final class IosPlan extends ApplePermissionDecisions {
        private final BuildRequest request;
        private final Properties original = new Properties();
        private final Result result = new Result(trace);
        private String watchAppGroup;

        IosPlan(BuildRequest request, Log log) {
            this.request = request;
            for (String arg : request.getArgs()) {
                original.setProperty(arg, request.getArg(arg, ""));
            }
            setLogger(log);
        }

        Result run(final File classesDir, final File libsDir) {
            appAttest = request.getArg("ios.appAttest", "false").equals("true");
            collectPurposeStringHints(request);
            traceHints();
            step("scan", new Decision() {
                @Override
                public void take() throws IOException {
                    setPermissionScanExcludes(request.getArg("ios.featureScanExclude", null));
                    if (isDirectory(classesDir)) {
                        scanClassesForPermissions(classesDir, permissionScanner());
                    }
                    if (isDirectory(libsDir)) {
                        foldInLibraryUsage(libsDir);
                    }
                }
            });
            collected(classesDir);
            connectivity();
            personalData();
            calls();
            networkExtensions();
            platformServices();
            render();
            watchAndTv();
            return result;
        }

        /// The app group the widgets and the application meet in, which surfaces.json names.
        private void surfaces(File classesDir) throws BuildException {
            SurfacesManifest manifest = SurfacesManifest.read(classesDir, request);
            boolean watch = manifest.hasWatchSurface() && IPhoneBuilder.watchTargetEnabled(request);
            if (watch || manifest.hasPhoneSurface()) {
                String group = manifest.usableAppGroup();
                entitleAppGroup(request, group);
                watchAppGroup = watch ? group : null;
            }
        }

        private void collected(final File classesDir) {
            step("calendar", () -> calendarPurposeStrings(request));
            if (usesSurfaces && !"false".equals(request.getArg("ios.surfaces.extension", "true"))) {
                step("surfaces", () -> surfaces(classesDir));
            }
            step("documents", () -> parseDocumentProviderHints(request));
            for (final PlatformFeatureCatalog.Entry entry : aiAcc.hits()) {
                for (String[] plistEntry : entry.iosPlistEntries()) {
                    declares(entry.description(), plistEntry[0]);
                }
                step(entry.description(), () -> catalogPurposeStrings(request, entry));
            }
            step("contacts", () -> contactsPurposeString(request));
            if ("apple".equals(MapsProviderInjector.resolveProvider(request, "ios"))) {
                step("maps", () -> mapsPurposeString(request));
            }
            step("invites", () -> resolveInviteAppClipGroup(request));
        }

        private void connectivity() {
            step("push", () -> decidePush(request));
            step("applePay", () -> applePayEntitlement(request));
            continuitySyncDeclared(request);
            step("invites", () -> inviteAssociatedDomains(request));
            if (inviteAppClipGroup.length() > 0) {
                step("invites", () -> entitleAppGroup(request, inviteAppClipGroup));
            }
            step("nfc", () -> nfcDeclarations(request));
            step("bluetooth", () -> bluetoothBackgroundModes(request));
        }

        private void personalData() {
            decideMatterCommissioning(request);
            step("homeKit", () -> homeKitDeclarations(request));
            if (matterExtensionEnabled) {
                step("matter", () -> matterOwnFabric(request));
            }
            step("matter", () -> matterDeclarations(request));
            step("healthData", () -> healthPurposeStrings(request));
            step("healthData", () -> healthEntitlements(request));
        }

        private void calls() {
            step("callVoip", () -> voipBackgroundMode(request));
            step("callDirectory", () -> callDirectoryAppGroup(request));
            step("call", () -> callPurposeStrings(request));
        }

        private void networkExtensions() {
            final VpnTunnelNativeBuilder tunnel = new VpnTunnelNativeBuilder(null);
            step("vpnTunnel", () -> {
                tunnel.parseHints(request, usesCustomTunnel);
                if (tunnel.isEnabled()) {
                    vpnTunnelEntitlement(request);
                }
            });
            step("continuitySync", () -> continuitySyncEntitlement(request));
            step("vpn", () -> vpnEntitlement(request));
            step("tapToPay", () -> tapToPayEntitlement(request));
            step("nearbyRanging", () -> nearbyRangingDeclarations(request));
            step("nearbyTransport", () -> nearbyTransportDeclarations(request));
        }

        private void platformServices() {
            step("carPlay", () -> carPlayEntitlements(request));
            if (documentProviderEnabled && documentsAppGroup != null) {
                step("documents", () -> entitleAppGroup(request, documentsAppGroup));
            }
            step("appleSignIn", () -> appleSignInEntitlement(request));
            step("appAttest", () -> appAttestEntitlement(request));
            step("notifications", () -> notificationEntitlements(request));
            step("wifiInfo", () -> wifiInfoDeclarations(request));
            step("wifiHotspot", () -> wifiHotspotEntitlement(request));
            step("bonjour", () -> bonjourDeclarations(request));
            step("nfcHce", () -> nfcHceEntitlements(request));
            if (onDeviceDebugging(request)) {
                step("onDeviceDebug", () -> debugProxyPurposeString(request,
                        request.getArg("ios.onDeviceDebug.proxyHost", "127.0.0.1")));
            }
        }

        /// The build reports these and carries on, which is no comfort to the application.
        @Override
        protected synchronized void error(String s, Throwable ex) {
            result.errors.add(s);
            super.error(s, ex);
        }

        /// Takes one decision and gives whatever it added to the feature. A refusal is a message:
        /// the features after it still get their answer.
        private void step(String feature, Decision decision) {
            Collection<String> before = declared();
            try {
                decision.take();
            } catch (Exception ex) { // NOPMD AvoidCatchingGenericException - whatever stops the build is a message
                result.messages.add(messageOf(ex));
            }
            trace.step(feature, before, declared());
        }

        /// Everything asked for so far.
        private Collection<String> declared() {
            Collection<String> out = new TreeSet<String>(privacyUsageDescriptions.keySet());
            for (String arg : request.getArgs()) {
                String entry = entryOfHint(arg);
                if (entry != null) {
                    out.add(entry);
                }
            }
            out.addAll(writtenModes(request.getArg("ios.background_modes", "")));
            return out;
        }

        /// The one entry a hint declares by being set, or null.
        private String entryOfHint(String hint) {
            if ("ios.locationUsageDescription".equals(hint)) {
                return LOCATION;
            }
            if (hint.startsWith("ios.N") && isPurposeKey(hint)) {
                return hint.substring("ios.".length());
            }
            if (hint.startsWith(ENTITLEMENT_HINT)) {
                return hint.substring(ENTITLEMENT_HINT.length());
            }
            if ("ios.app_groups".equals(hint)) {
                return APP_GROUPS;
            }
            return "ios.associatedDomains".equals(hint) ? ASSOCIATED_DOMAINS : null;
        }

        /// What the project asked for itself has the hint for a cause.
        private void traceHints() {
            for (String hint : new TreeSet<String>(original.stringPropertyNames())) {
                String entry = entryOfHint(hint);
                if (entry != null) {
                    hinted(hint, Collections.singleton(entry));
                }
            }
            hinted("ios.background_modes", writtenModes(request.getArg("ios.background_modes", "")));
            hinted("ios.plistInject", WatchNativeBuilder.injectedPlistKeys(request));
            hinted("ios.plistInject",
                    WatchNativeBuilder.injectedPlistStringArray(request, "UIBackgroundModes"));
        }

        private void hinted(String hint, Collection<String> entries) {
            if (!entries.isEmpty()) {
                trace.hinted(hint, hint);
                declares(hint, entries.toArray(new String[0]));
            }
        }

        /// Assembles the plist fragment as the build does and reads the answer back from it, so
        /// that what is shown is what would be written and not what was meant to be.
        private void render() {
            final BuildRequest plist = new BuildRequest();
            plist.putArgument("ios.plistInject", appendLocationPurposeStrings(request,
                    appendPurposeStrings(request.getArg("ios.plistInject", "")), XCODE_VERSION));
            step("backgroundModes", () -> plist.putArgument("ios.plistInject",
                    appendBackgroundModes(request, plist.getArg("ios.plistInject", ""))));
            List<String> keys = WatchNativeBuilder.injectedPlistKeys(plist);
            for (String key : new TreeSet<String>(keys)) {
                String text = isPurposeKey(key) ? WatchNativeBuilder.injectedPlistString(plist, key) : null;
                if (text != null) {
                    result.purpose(key, text, !suppliedByProject(key));
                    if (key.startsWith("NSLocationAlways")) {
                        hinted("ios.background_modes", Collections.singleton(key));
                    }
                }
            }
            Collection<String> switchedOff = new TreeSet<String>();
            for (String hint : request.getArgs()) {
                String entry = entryOfHint(hint);
                if (entry != null && "false".equals(request.getArg(hint, null))) {
                    switchedOff.add(entry);
                }
            }
            for (String entry : declared()) {
                if (isPurposeKey(entry) && !keys.contains(entry) && !switchedOff.contains(entry)) {
                    result.notes.add(entry + " is set, but the build does not write it to Info.plist"
                            + (entry.contains("Location")
                                    ? ": it needs a text for location while the application is open, and"
                                            + " the location background mode for the others."
                                    : "."));
                }
            }
            for (String mode : WatchNativeBuilder.injectedPlistStringArray(plist, "UIBackgroundModes")) {
                if (!result.backgroundModes.contains(mode)) {
                    result.backgroundModes.add(mode);
                }
            }
            collectEntitlements();
        }

        private boolean suppliedByProject(String key) {
            if (WatchNativeBuilder.injectedPlistKeys(original.getProperty("ios.plistInject", "")).contains(key)
                    || !isBlank(original.getProperty("ios." + key))) {
                return true;
            }
            // The key iOS 16 and older read takes the text of the one that replaced it.
            if ("NSRemindersUsageDescription".equals(key) || "NSCalendarsUsageDescription".equals(key)) {
                return !isBlank(original.getProperty("ios." + key.replace("Usage", "FullAccessUsage")));
            }
            // A location key without a text of its own takes the one of another.
            return key.startsWith("NSLocation") && (!isBlank(original.getProperty("ios.locationUsageDescription"))
                    || !isBlank(original.getProperty("ios." + LOCATION)));
        }

        private void collectEntitlements() {
            Map<String, String> found = new TreeMap<String, String>();
            for (String arg : request.getArgs()) {
                String value = request.getArg(arg, "");
                if (arg.startsWith(ENTITLEMENT_HINT) && !isBlank(value)) {
                    found.put(arg.substring(ENTITLEMENT_HINT.length()), value);
                }
            }
            array(found, APP_GROUPS, request.getArg("ios.app_groups", ""), "[,\\s]+");
            array(found, ASSOCIATED_DOMAINS, request.getArg("ios.associatedDomains", ""), ",");
            if (includePush && !found.containsKey(APS_ENVIRONMENT)) {
                found.put(APS_ENVIRONMENT,
                        "debug".equals(request.getArg("ios.buildType", "debug")) ? "development" : "production");
                declares("push", APS_ENVIRONMENT);
            }
            result.entitlements.putAll(found);
        }

        private static void array(Map<String, String> out, String key, String value, String separator) {
            StringBuilder lines = new StringBuilder();
            for (String entry : value.split(separator)) {
                if (!isBlank(entry)) {
                    lines.append(lines.length() == 0 ? "" : "\n").append(entry.trim());
                }
            }
            if (lines.length() > 0) {
                out.put(key, lines.toString());
            }
        }

        /// The bundles that are signed on their own and carry an Info.plist of their own.
        private void watchAndTv() {
            WatchNativeBuilder watch = new WatchNativeBuilder(null);
            watch.parseHints(request);
            if (watch.isEnabled()) {
                result.watch = watchResult(watch);
            }
            if (TvNativeBuilder.isRequested(request)) {
                result.tv = new Result(trace);
                String why = TvNativeBuilder.localNetworkPurpose(request);
                if (why != null) {
                    String key = "NSLocalNetworkUsageDescription";
                    result.tv.purpose(key, why, !suppliedByProject(key));
                }
            }
        }

        private Result watchResult(WatchNativeBuilder watch) {
            Result out = new Result(trace);
            Map<String, String> strings =
                    new TreeMap<String, String>(WatchNativeBuilder.watchPurposeStrings(request));
            for (Map.Entry<String, String> e : strings.entrySet()) {
                out.purpose(e.getKey(), e.getValue(), !suppliedByProject(e.getKey()));
            }
            boolean workout = watch.declaresWorkoutProcessing();
            boolean health = watch.watchUsesHealth(phoneUsesHealthData(request));
            if (workout) {
                out.backgroundModes.add("workout-processing");
                hinted("watchNative.health.workoutProcessing", Collections.singleton("workout-processing"));
            }
            if (health) {
                String plist = WatchNativeBuilder.watchEntitlementsPlist(request, String.valueOf(workout));
                String dict = plist.substring(plist.indexOf("<dict>") + "<dict>".length(),
                        plist.lastIndexOf("</dict>"));
                for (String key : new TreeSet<String>(WatchNativeBuilder.injectedPlistKeys(dict))) {
                    out.entitlements.put(key, "true");
                }
            }
            if (watchAppGroup != null) {
                out.entitlements.put(APP_GROUPS, watchAppGroup);
            }
            String contradiction = watch.contradiction();
            if (contradiction != null) {
                out.errors.add(contradiction);
            }
            String share = strings.get("NSHealthShareUsageDescription");
            String update = strings.get("NSHealthUpdateUsageDescription");
            boolean writes = usesHealthWrite || usesHealthWorkout || workout;
            if (WatchNativeBuilder.needsPurposeString(health, share, update, workout, usesHealthRead, writes)) {
                String missing = WatchNativeBuilder.missingPurposeStrings(share, update, usesHealthRead, writes);
                for (String key : new String[] {"NSHealthShareUsageDescription", "NSHealthUpdateUsageDescription"}) {
                    if (missing.contains(key) && (usesHealthRead || writes || out.missing.isEmpty())) {
                        out.missing.add(key);
                    }
                }
            }
            return out;
        }

        @Override
        protected String getDeviceIdCode() {
            return "";
        }

        @Override
        protected String generatePeerComponentCreationCode(String methodCallString) {
            return "";
        }

        @Override
        protected String convertPeerComponentToNative(String param) {
            return "";
        }

        @Override
        public boolean build(File sourceZip, BuildRequest request) {
            throw new UnsupportedOperationException("This plans a build; it does not run one");
        }
    }

    /// The capabilities of a macOS application, by the name the trace gives them.
    private enum Capability {
        CAMERA, MICROPHONE, BLUETOOTH, LOCATION, SERVER_SOCKETS, CALENDAR, PUSH;

        String feature() {
            return this == SERVER_SOCKETS ? "serverSockets" : name().toLowerCase(java.util.Locale.ROOT);
        }

        boolean in(MacOSCapabilities caps) {
            switch (this) {
                case CAMERA: return caps.usesCamera;
                case MICROPHONE: return caps.usesMicrophone;
                case BLUETOOTH: return caps.usesBluetooth;
                case LOCATION: return caps.usesLocation;
                case SERVER_SOCKETS: return caps.usesServerSockets;
                case CALENDAR: return caps.usesCalendar;
                default: return caps.usesPush;
            }
        }

        void set(MacOSCapabilities caps, boolean value) {
            switch (this) {
                case CAMERA: caps.usesCamera = value; break;
                case MICROPHONE: caps.usesMicrophone = value; break;
                case BLUETOOTH: caps.usesBluetooth = value; break;
                case LOCATION: caps.usesLocation = value; break;
                case SERVER_SOCKETS: caps.usesServerSockets = value; break;
                case CALENDAR: caps.usesCalendar = value; break;
                default: caps.usesPush = value; break;
            }
        }
    }

    /// The macOS decisions.
    private static final class MacPlan {
        private final Properties hints = new Properties();
        private final String packageName;
        private final MacOSNativeBuilder builder = new MacOSNativeBuilder();
        private final PermissionTrace trace = new PermissionTrace();
        private final Result result = new Result(trace);

        MacPlan(Properties hints, String packageName, Log log) {
            if (hints != null) {
                for (String name : hints.stringPropertyNames()) {
                    this.hints.setProperty(name, hints.getProperty(name));
                }
            }
            this.packageName = packageName;
            builder.setLogger(log);
        }

        Result run(File classesDir, File libsDir) {
            MacScan scan = new MacScan(trace);
            try {
                if (isDirectory(classesDir)) {
                    builder.scanClassesForPermissions(classesDir, scan);
                }
                if (isDirectory(libsDir)) {
                    builder.scanClassesForPermissions(libsDir, scan);
                }
                MacOSBuildHints parsed = parse(hints);
                Map<String, String> entitlements = entitlements(parsed, scan.found);
                Map<String, String> strings = purposeStrings(parsed, scan.found);
                explain(scan.found, keys(entitlements, strings));
                result.entitlements.putAll(entitlements);
                for (Map.Entry<String, String> e : strings.entrySet()) {
                    result.purpose(e.getKey(), e.getValue(), isBlank(parsed.getUsageDescription(e.getKey()))
                            && !injected(parsed).containsKey(e.getKey()));
                }
                result.notes.addAll(parsed.getWarnings());
            } catch (IOException ex) {
                result.messages.add(messageOf(ex));
            } catch (RuntimeException ex) {
                result.messages.add(messageOf(ex));
            }
            return result;
        }

        private MacOSBuildHints parse(Properties from) {
            final BuildRequest request = request(from, packageName);
            MacOSBuildHints parsed = new MacOSBuildHints();
            parsed.parse(new MacOSBuildHints.HintSource() {
                @Override
                public String get(String key, String defaultValue) {
                    return request.getArg(key, defaultValue);
                }
            }, packageName);
            return parsed;
        }

        /// Finds the cause of each entry by taking the causes away one at a time: an entry that a
        /// capability or a hint is the reason for is not there without it.
        private void explain(MacOSCapabilities found, Collection<String> all) {
            Collection<String> unexplained = new TreeSet<String>(all);
            for (Capability c : Capability.values()) {
                if (c.in(found)) {
                    c.set(found, false);
                    Collection<String> without = declared(hints, found);
                    c.set(found, true);
                    trace.step(c.feature(), without, all);
                    unexplained.retainAll(without);
                }
            }
            for (String hint : new TreeSet<String>(hints.stringPropertyNames())) {
                if (explains(hint)) {
                    Properties rest = new Properties();
                    rest.putAll(hints);
                    rest.remove(hint);
                    Collection<String> without = declared(rest, found);
                    if (!without.containsAll(all)) {
                        trace.hinted(hint, hint);
                        trace.step(hint, without, all);
                        unexplained.retainAll(without);
                    }
                }
            }
            explainTogether(found, unexplained);
            trace.step(DEFAULTS, Collections.<String>emptySet(), unexplained);
        }

        private static boolean explains(String hint) {
            return hint.startsWith("macos.") || hint.startsWith("macNative.") || hint.startsWith("ios.NS")
                    || "ios.locationUsageDescription".equals(hint)
                    || hint.endsWith("plistInject");
        }

        /// An entry with two causes is there without either of them, so each is tried alone as well.
        private void explainTogether(MacOSCapabilities found, Collection<String> unexplained) {
            Collection<String> open = new TreeSet<String>(unexplained);
            Properties rest = new Properties();
            for (String hint : hints.stringPropertyNames()) {
                if (!explains(hint)) {
                    rest.setProperty(hint, hints.getProperty(hint));
                }
            }
            MacOSCapabilities none = new MacOSCapabilities();
            Collection<String> always = declared(rest, none);
            for (Capability c : Capability.values()) {
                if (c.in(found)) {
                    c.set(none, true);
                    alone(c.feature(), declared(rest, none), always, open, unexplained);
                    c.set(none, false);
                }
            }
            for (String hint : new TreeSet<String>(hints.stringPropertyNames())) {
                if (explains(hint)) {
                    rest.setProperty(hint, hints.getProperty(hint));
                    Collection<String> with = declared(rest, none);
                    rest.remove(hint);
                    if (!always.containsAll(with)) {
                        trace.hinted(hint, hint);
                    }
                    alone(hint, with, always, open, unexplained);
                }
            }
        }

        private void alone(String cause, Collection<String> with, Collection<String> always, Collection<String> open,
                           Collection<String> unexplained) {
            Collection<String> added = new TreeSet<String>(with);
            added.removeAll(always);
            added.retainAll(open);
            trace.step(cause, Collections.<String>emptySet(), added);
            unexplained.removeAll(added);
        }

        private Collection<String> declared(Properties from, MacOSCapabilities caps) {
            MacOSBuildHints parsed = parse(from);
            return keys(entitlements(parsed, caps), purposeStrings(parsed, caps));
        }

        private static Collection<String> keys(Map<String, String> a, Map<String, String> b) {
            Collection<String> out = new TreeSet<String>(a.keySet());
            out.addAll(b.keySet());
            return out;
        }

        private static Map<String, String> entitlements(MacOSBuildHints parsed, MacOSCapabilities caps) {
            Map<String, String> out = new TreeMap<String, String>();
            for (String channel : parsed.getChannels()) {
                MacOSBuildHints.EntitlementOverrides overrides = parsed.entitlementsFor(channel);
                Map<String, Object> ent = MacOSXcodeProject.entitlements(
                        MacOSBuildHints.DISTRIBUTION_APP_STORE.equals(channel), overrides, caps,
                        parsed.isLoadsExternalCode());
                for (Map.Entry<String, Object> e : ent.entrySet()) {
                    out.put(e.getKey(), String.valueOf(e.getValue()));
                }
                out.putAll(fragment(overrides.getExtra()));
            }
            return out;
        }

        private static Map<String, String> purposeStrings(MacOSBuildHints parsed, MacOSCapabilities caps) {
            Map<String, String> out = new TreeMap<String, String>();
            for (Map.Entry<String, Object> e
                    : MacOSNativeBuilder.purposeStrings(parsed, caps, caps.usesCalendar).entrySet()) {
                out.put(e.getKey(), String.valueOf(e.getValue()));
            }
            for (Map.Entry<String, String> e : injected(parsed).entrySet()) {
                if (isPurposeKey(e.getKey())) {
                    out.put(e.getKey(), e.getValue());
                }
            }
            return out;
        }

        /// The members macos.plistInject adds, in either of its forms.
        private static Map<String, String> injected(MacOSBuildHints parsed) {
            String inject = parsed.getPlistInject();
            if (isBlank(inject) || MacOSXcodeProject.isRawPlistFragment(inject)) {
                return fragment(inject);
            }
            Map<String, String> out = new LinkedHashMap<String, String>();
            for (String line : inject.split("\n")) {
                int eq = line.indexOf('=');
                if (eq > 0) {
                    out.put(line.substring(0, eq).trim(), line.substring(eq + 1).trim());
                }
            }
            return out;
        }

        /// The members of a raw plist fragment; one that is not a string is named by its element.
        private static Map<String, String> fragment(String xml) {
            Map<String, String> out = new LinkedHashMap<String, String>();
            if (isBlank(xml)) {
                return out;
            }
            BuildRequest holder = new BuildRequest();
            holder.putArgument("ios.plistInject", xml);
            for (String key : MacOSXcodeProject.injectedPlistKeys(xml)) {
                String text = WatchNativeBuilder.injectedPlistString(holder, key);
                out.put(key, text == null
                        ? String.valueOf(WatchNativeBuilder.injectedPlistValueTag(holder, key)) : text);
            }
            return out;
        }
    }

    /// Runs the macOS build's two scanners side by side and tells which class made each
    /// reference: a capability is cleared after every callback, so each reference that turns it
    /// on is seen to.
    private static final class MacScan implements Executor.ClassScanner {
        private final PermissionTrace trace;
        private final MacOSCapabilities found = new MacOSCapabilities();
        private final MacOSCapabilities seen = new MacOSCapabilities();
        private final boolean[] bluetooth = {false};
        private final boolean[] calendar = {false};
        private final boolean[] push = {false};
        private final Executor.ClassScanner capabilities = new MacOSNativeBuilder.CapabilityScanner(seen);
        // The other features it looks for decide what is compiled in, not what is asked for.
        private final Executor.ClassScanner features = new MacOSNativeBuilder.NativeFeatureScanner(
                new boolean[1], new boolean[1], new boolean[1], bluetooth, calendar, push,
                new boolean[1], new boolean[1], new boolean[1], new boolean[1]);

        MacScan(PermissionTrace trace) {
            this.trace = trace;
        }

        @Override
        public void scanningType(String cls) {
            trace.scanning(cls);
            capabilities.scanningType(cls);
            features.scanningType(cls);
        }

        @Override
        public void implementsInterface(String cls, String iface) {
            capabilities.implementsInterface(cls, iface);
            features.implementsInterface(cls, iface);
        }

        @Override
        public void usesClass(String cls) {
            capabilities.usesClass(cls);
            features.usesClass(cls);
            record(cls);
        }

        @Override
        public void usesClassMethod(String cls, String method) {
            capabilities.usesClassMethod(cls, method);
            features.usesClassMethod(cls, method);
            record(cls + "#" + method);
        }

        @Override
        public void usesClassMethodWithBooleanArgument(String cls, String method, Boolean value) {
            capabilities.usesClassMethodWithBooleanArgument(cls, method, value);
            features.usesClassMethodWithBooleanArgument(cls, method, value);
            record(cls + "#" + method);
        }

        private void record(String api) {
            seen.usesBluetooth |= bluetooth[0];
            seen.usesCalendar |= calendar[0];
            seen.usesPush |= push[0];
            bluetooth[0] = false;
            calendar[0] = false;
            push[0] = false;
            for (Capability c : Capability.values()) {
                if (c.in(seen)) {
                    trace.saw(c.feature(), api);
                    c.set(found, true);
                    c.set(seen, false);
                }
            }
        }
    }
}
