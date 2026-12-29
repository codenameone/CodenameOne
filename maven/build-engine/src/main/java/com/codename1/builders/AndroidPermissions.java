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

import com.codename1.build.Log;
import com.codename1.build.shared.PlatformFeatureCatalog;
import com.codename1.builders.util.JSONParser;

import java.io.File;
import java.io.IOException;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/// The permissions and hardware features an Android build of an application would declare,
/// and why, answered without building it.
///
/// It runs the methods [AndroidGradleBuilder] inherits from [AndroidPermissionDecisions], in the
/// builder's order, over the same merged classes. What Gradle dependencies add to the merged
/// manifest is not known here; that takes a built project.
public final class AndroidPermissions {
    /// The API level a build targets when nothing pins it: the floor the builder raises
    /// the installed platform to.
    public static final int DEFAULT_TARGET_SDK = 36;

    private static final Pattern ELEMENT = Pattern.compile("<uses-(permission|feature)(?:-sdk-23)?\\s[^>]*>");

    private AndroidPermissions() {
    }

    /// One declaration of the manifest.
    public static final class Entry {
        private final String name;
        private final boolean feature;
        private final String element;
        private final List<PermissionTrace.Cause> causes;

        Entry(String name, boolean feature, String element, List<PermissionTrace.Cause> causes) {
            this.name = name;
            this.feature = feature;
            this.element = element;
            this.causes = causes;
        }

        /// The full name, `android.permission.CAMERA` or `android.hardware.camera`.
        public String name() {
            return name;
        }

        /// Whether this is a hardware or software feature rather than a permission.
        public boolean isFeature() {
            return feature;
        }

        /// The manifest element as the build writes it.
        public String element() {
            return element;
        }

        /// The last API level it applies to, or 0 for all of them.
        public int maxSdkVersion() {
            String v = attribute(element, "maxSdkVersion");
            return v != null && v.matches("[0-9]{1,4}") ? Integer.parseInt(v) : 0;
        }

        /// Whether a feature keeps the application off devices without it.
        public boolean isRequired() {
            return feature && !"false".equals(attribute(element, "required"));
        }

        /// What asked for it. Empty for what every build declares.
        public List<PermissionTrace.Cause> causes() {
            return causes;
        }
    }

    /// What a build would declare.
    public static final class Result {
        private final List<Entry> entries;
        private final List<String> problems;
        private final int targetSdk;

        Result(List<Entry> entries, List<String> problems, int targetSdk) {
            this.entries = Collections.unmodifiableList(entries);
            this.problems = Collections.unmodifiableList(problems);
            this.targetSdk = targetSdk;
        }

        /// The declarations, in manifest order.
        public List<Entry> entries() {
            return entries;
        }

        /// What the build would refuse, in the build's own words.
        public List<String> problems() {
            return problems;
        }

        /// The API level the build targets.
        public int targetSdk() {
            return targetSdk;
        }
    }

    /// Analyzes one application.
    ///
    /// @param classesDir the merged classes of the application and its cn1libs, without the framework
    /// @param libsDir the native libraries (`.jar`, `.aar`) the application ships, or null
    /// @param hints build hints by bare name, without the `codename1.arg.` prefix
    /// @param packageName the application's package
    /// @param log receives what the builder would log
    public static Result analyze(File classesDir, File libsDir, Map<String, String> hints, String packageName,
                                 Log log) throws IOException {
        BuildRequest request = new BuildRequest();
        for (Map.Entry<String, String> e : hints.entrySet()) {
            request.putArgument(e.getKey(), e.getValue());
        }
        request.setPackageName(packageName);
        return new Probe(log).run(classesDir, libsDir, request);
    }

    static String attribute(String element, String name) {
        Matcher m = Pattern.compile("android:" + name + "\\s*=\\s*[\"']([^\"']*)[\"']").matcher(element);
        return m.find() ? m.group(1) : null;
    }

    private static final class Probe extends AndroidPermissionDecisions {
        private final List<String> problems = new ArrayList<String>();

        Probe(Log log) {
            setLogger(log);
        }

        Result run(File classesDir, File libsDir, BuildRequest request) throws IOException {
            int targetSdk = parse(request.getArg("android.targetSDKVersion", null), DEFAULT_TARGET_SDK);
            declaredPermissions(request);
            formFactorFeatures(request);
            gpsPermission = "true".equals(request.getArg("android.gpsPermission", "false"));
            wakeLock = "true".equals(request.getArg("android.delayPushCompletion", "false"))
                    || "true".equals(request.getArg("delayPushCompletion", "false"));
            accessNetworkStatePermission = request.getArg("android.googleAdUnitId",
                    request.getArg("google.adUnitId", "")).length() > 0;
            if (accessNetworkStatePermission) {
                trace.hinted("accessNetworkStatePermission", request.getArg("android.googleAdUnitId", null) != null
                        ? "android.googleAdUnitId" : "google.adUnitId");
            }
            PlatformFeatureCatalog.Accumulator catalog = new PlatformFeatureCatalog.Accumulator();
            if (classesDir.isDirectory()) {
                scanClassesForPermissions(classesDir, permissionScanner(request, catalog, targetSdk));
            }
            if (libsDir != null && libsDir.isDirectory()) {
                foldInLibraryUsage(libsDir, catalog);
            }
            for (PlatformFeatureCatalog.Entry e : catalog.hits()) {
                catalogPermissions(request, e);
            }
            deviceFeaturePermissions(request, targetSdk);
            if (usesCallSession || usesCallVoip || usesCallDirectory) {
                callPermissions(request, targetSdk);
            }
            if (usesCustomTunnel) {
                tunnelPermissions();
            }
            if (usesHealthStore) {
                try {
                    healthPermissions(request, targetSdk);
                } catch (BuildException refused) {
                    problems.add(refused.getMessage());
                }
            }
            settleFineLocation();
            String permissions = "";
            if (usesSurfaces) {
                permissions = surfacePermissions(request);
                surfaces(new File(classesDir, "surfaces.json"));
            }
            int compileSdk = compileSdk(request, targetSdk);
            // Which push service a build uses depends on the service files beside the native
            // sources; C2DM is what remains when an application has none of them, and nothing
            // published today works that way.
            try {
                permissions += featurePermissions(request,
                        "true".equals(request.getArg("android.tapjackingGuard", "false")), false, compileSdk);
            } catch (BuildException refused) {
                problems.add(refused.getMessage());
            }
            if (purchasePermissions) {
                String store = "";
                try {
                    Set<String> stores = StoreBillingFragments.parse(
                            request.getArg("android.billing.store", AmazonBillingFragments.STORE_PLAY),
                            request.getArg("android.billing.stores", ""));
                    store = StoreBillingFragments.permissions(stores);
                } catch (IllegalArgumentException refused) {
                    problems.add(refused.getMessage());
                }
                permissions += store;
                traced("purchasePermissions", store);
            }
            String media = readMediaPermissions(request, targetSdk);
            String car = usesCar ? carPermissions(request) : "";
            String all = basePermissions(request, "false") + externalStoragePermission(request) + media
                    + permissions + car + "  " + xPermissions;
            return new Result(entries(all), problems, targetSdk);
        }

        /// What the build compiles against: the version its build tools are pinned to, raised by the target
        /// and by what the application uses. Without a pin, the newest platform the build installs.
        private int compileSdk(BuildRequest request, int targetSdk) {
            String tools = request.getArg("android.buildToolsVersion", null);
            if (tools != null && parse(tools.replaceAll("\\..*", ""), DEFAULT_TARGET_SDK) < 29) {
                // The least AndroidX takes, which every project of today's Gradle has.
                tools = "29";
            }
            boolean nearby = usesNearbyRanging || usesNearbyTransport || usesNearbyCompanion || usesNearbyPresence;
            int sdk = AndroidGradleBuilder.compileSdkInt(String.valueOf(DEFAULT_TARGET_SDK), tools,
                    String.valueOf(targetSdk), usesNearbyRanging, nearby, usesCallVoip, usesCustomTunnel);
            return sdk == 0 ? Math.max(DEFAULT_TARGET_SDK, targetSdk) : sdk;
        }

        /// Live activities are notifications on Android, and surfaces.json is what turns them on.
        private void surfaces(File json) throws IOException {
            if (!json.isFile()) {
                problems.add("This app uses com.codename1.surfaces but no surfaces.json was found in the project "
                        + "resources.");
                return;
            }
            try (InputStreamReader in = new InputStreamReader(Files.newInputStream(json.toPath()),
                    StandardCharsets.UTF_8)) {
                Object live = new JSONParser().parseJSON(in).get("liveActivities");
                if ("true".equals(String.valueOf(live))) {
                    postNotificationsPermission = true;
                    trace.sameCauses("postNotificationsPermission", "usesSurfaces");
                }
            }
        }

        private void formFactorFeatures(BuildRequest request) {
            String watchMain = request.getArg("watchMain", "").trim();
            String standalone = request.getArg("watchStandalone", "false");
            if (watchMain.length() > 0 && "true".equals(standalone)) {
                watchOnlyFeature("watchMain");
            } else if (!AndroidGradleBuilder.watchMainRetiresLegacyWear(watchMain, standalone)
                    && AndroidGradleBuilder.legacyWearMode(request.getArg("android.wear", "false"))) {
                watchOnlyFeature("android.wear");
            }
            if ("true".equals(request.getArg("android.tv", "false"))) {
                televisionFeatures();
            }
        }

        private List<Entry> entries(String fragment) {
            Map<String, Entry> out = new LinkedHashMap<String, Entry>();
            Matcher m = ELEMENT.matcher(withoutComments(fragment));
            while (m.find()) {
                String name = attribute(m.group(), "name");
                String key = m.group(1) + " " + name;
                if (name != null && !out.containsKey(key)) {
                    out.put(key, new Entry(name, "feature".equals(m.group(1)), m.group(), trace.causesOfEntry(key)));
                }
            }
            return new ArrayList<Entry>(out.values());
        }

        private static int parse(String value, int fallback) {
            return value != null && value.trim().matches("[0-9]{1,4}") ? Integer.parseInt(value.trim()) : fallback;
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
        public boolean build(File sourceZip, BuildRequest request) throws BuildException {
            throw new BuildException("This only answers which permissions a build would declare");
        }
    }
}
