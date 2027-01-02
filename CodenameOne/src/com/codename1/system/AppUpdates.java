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
package com.codename1.system;

import com.codename1.impl.HandlesSilentFailure;
import com.codename1.io.ConnectionRequest;
import com.codename1.io.JSONParser;
import com.codename1.io.NetworkManager;
import com.codename1.io.Preferences;
import com.codename1.io.Util;
import com.codename1.ui.CN;
import com.codename1.ui.Dialog;
import com.codename1.ui.Display;
import com.codename1.ui.plaf.UIManager;
import com.codename1.util.SuccessCallback;

import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;

/// Checks whether a newer version of the app is in the store, decides how
/// strongly the user should be pushed to install it, and helps them do so.
///
/// Two sources are combined:
///
/// - **The store.** On Android the check uses Google Play in-app updates,
///   which the build adds when this class is referenced. Everywhere else it
///   asks the App Store lookup service for the version published under the
///   bundle id. A web application has no store: its newer version is the one
///   deployed on its server, see below.
/// - **The update policy.** A minimum and a recommended version, set for the
///   app in the Codename One cloud console (App updates, under Build) or
///   through the `codenameone-cloud` MCP server, and fetched by the app on
///   every check. The latest version is filled in by the cloud when one of
///   the app's store submissions is approved. The cloud serves policies on
///   the Basic plan and higher; on a lower plan, including after a downgrade,
///   it answers an empty policy and the app falls back to the store version
///   alone. An app that manages its own configuration can set the same values
///   with `#setPolicy(String, String)`, which needs no plan.
///
/// The result carries an update level: `#LEVEL_NONE`, `#LEVEL_AVAILABLE`,
/// `#LEVEL_RECOMMENDED` or `#LEVEL_REQUIRED`. The last policy fetched is
/// remembered, so a required update still holds when the device is offline.
///
/// The simplest use is one call from `start()`, which shows a dismissible
/// prompt for a recommended update and a prompt that cannot be dismissed for
/// a required one:
///
/// ```java
/// public void start() {
///     // show the first form ...
///     AppUpdates.enforce();
/// }
/// ```
///
/// Or read the level and decide yourself:
///
/// ```java
/// AppUpdates.check(new SuccessCallback<AppUpdates.UpdateInfo>() {
///     public void onSucess(AppUpdates.UpdateInfo info) {
///         if (info.getLevel() >= AppUpdates.LEVEL_RECOMMENDED) {
///             AppUpdates.openStore();
///         }
///     }
/// });
/// ```
///
/// A browser downloads a new version of a web application in the background and
/// keeps running the old one until all of its tabs are closed. `#check(SuccessCallback)`
/// answers whether such a version is ready, and `#startUpdate(boolean)` switches
/// to it and reloads the page. The application is also told without asking: a
/// listener added with `com.codename1.ui.CN#addMessageListener` gets the message
/// `cn1-update-ready` (code 428) when a new version has been downloaded, or after
/// `start()` when one was ready before.
///
/// The prompt's text comes from the theme's localization bundle under the
/// keys `cn1.appUpdate.title`, `cn1.appUpdate.recommended`,
/// `cn1.appUpdate.required`, `cn1.appUpdate.update` and `cn1.appUpdate.later`;
/// a message set in the policy replaces the body text.
public final class AppUpdates {

    /// No update: the app is current, or nothing is known.
    public static final int LEVEL_NONE = 0;

    /// A newer version exists; nothing asks the user to install it.
    public static final int LEVEL_AVAILABLE = 1;

    /// The app is older than the recommended version: the user should
    /// update, and may decline.
    public static final int LEVEL_RECOMMENDED = 2;

    /// The app is older than the minimum version: it must be updated before
    /// it is used.
    public static final int LEVEL_REQUIRED = 3;

    static final String POLICY_PATH = "/api/v2/app-updates/policy";
    private static final String DEFAULT_BASE_URL = "https://cloud.codenameone.com";
    private static final String PREF = "cn1AppUpdates.";
    private static final int DEFAULT_RECOMMEND_INTERVAL_HOURS = 24;

    private static final ProviderHolder PROVIDER = new ProviderHolder();

    private AppUpdates() {
    }

    /// The result of `#check(SuccessCallback)`.
    public static final class UpdateInfo {
        private final boolean available;
        private final String storeVersion;
        private final String storeUrl;
        private final int level;
        private final String minimumVersion;
        private final String recommendedVersion;
        private final String message;
        private final int recommendIntervalHours;

        /// Creates a result with no policy: the level is `#LEVEL_AVAILABLE`
        /// when `available` is true and `#LEVEL_NONE` otherwise.
        ///
        /// #### Parameters
        ///
        /// - `available`: true when the store has a newer version
        ///
        /// - `storeVersion`: the store version, or null when unknown
        ///
        /// - `storeUrl`: the store page, or null when unknown
        public UpdateInfo(boolean available, String storeVersion, String storeUrl) {
            this(available ? LEVEL_AVAILABLE : LEVEL_NONE, storeVersion, storeUrl, null, null, null,
                    DEFAULT_RECOMMEND_INTERVAL_HOURS);
        }

        /// Creates a result with an update level.
        ///
        /// #### Parameters
        ///
        /// - `level`: one of the `LEVEL_` constants
        ///
        /// - `storeVersion`: the newest published version, or null
        ///
        /// - `storeUrl`: the store page, or null
        ///
        /// - `minimumVersion`: the policy's minimum version, or null
        ///
        /// - `recommendedVersion`: the policy's recommended version, or null
        ///
        /// - `message`: text to show the user instead of the default, or null
        ///
        /// - `recommendIntervalHours`: hours before a declined recommended
        ///   update is offered again
        public UpdateInfo(int level, String storeVersion, String storeUrl, String minimumVersion,
                          String recommendedVersion, String message, int recommendIntervalHours) {
            this.level = level < LEVEL_NONE ? LEVEL_NONE : Math.min(level, LEVEL_REQUIRED);
            this.available = this.level > LEVEL_NONE;
            this.storeVersion = storeVersion;
            this.storeUrl = storeUrl;
            this.minimumVersion = minimumVersion;
            this.recommendedVersion = recommendedVersion;
            this.message = message;
            this.recommendIntervalHours = recommendIntervalHours;
        }

        /// True when a newer version is available at any level.
        ///
        /// #### Returns
        ///
        /// true when an update is available
        public boolean isUpdateAvailable() {
            return available;
        }

        /// How strongly the user should be pushed to update.
        ///
        /// #### Returns
        ///
        /// one of `#LEVEL_NONE`, `#LEVEL_AVAILABLE`, `#LEVEL_RECOMMENDED`,
        /// `#LEVEL_REQUIRED`
        public int getLevel() {
            return level;
        }

        /// True when the app must be updated before it is used.
        ///
        /// #### Returns
        ///
        /// true for `#LEVEL_REQUIRED`
        public boolean isUpdateRequired() {
            return level == LEVEL_REQUIRED;
        }

        /// The newest published version.
        ///
        /// #### Returns
        ///
        /// the version string, or null when unknown
        public String getStoreVersion() {
            return storeVersion;
        }

        /// The store page of the app.
        ///
        /// #### Returns
        ///
        /// the URL, or null
        public String getStoreUrl() {
            return storeUrl;
        }

        /// The policy's minimum version; older versions must update.
        ///
        /// #### Returns
        ///
        /// the version, or null when there is no minimum
        public String getMinimumVersion() {
            return minimumVersion;
        }

        /// The policy's recommended version; older versions should update.
        ///
        /// #### Returns
        ///
        /// the version, or null when there is none
        public String getRecommendedVersion() {
            return recommendedVersion;
        }

        /// Text the policy asks to show the user.
        ///
        /// #### Returns
        ///
        /// the message, or null for the default text
        public String getMessage() {
            return message;
        }

        /// Hours before a declined recommended update is offered again by
        /// `#enforce()`.
        ///
        /// #### Returns
        ///
        /// the interval in hours
        public int getRecommendIntervalHours() {
            return recommendIntervalHours;
        }
    }

    /// A platform update service. The Android build registers the Google Play
    /// one and the JavaScript port the one for web applications; applications do
    /// not normally implement this.
    public interface Provider {
        /// Checks for an update and answers on any thread.
        ///
        /// #### Parameters
        ///
        /// - `callback`: receives the result
        void check(SuccessCallback<UpdateInfo> callback);

        /// Starts the update flow.
        ///
        /// #### Parameters
        ///
        /// - `immediate`: true for a blocking update, false to download in
        ///   the background
        ///
        /// #### Returns
        ///
        /// true when the flow started
        boolean startUpdate(boolean immediate);
    }

    /// Registers the platform provider. Internal: for ports and generated code,
    /// which inject the platform implementation here; applications do not call it.
    ///
    /// #### Parameters
    ///
    /// - `provider`: the provider, or null for the store lookup
    public static void setProvider(Provider provider) {
        PROVIDER.provider = provider;
    }

    /// Sets the update policy locally, for an app that keeps it in its own
    /// configuration (its own server, `com.codename1.cloud.RemoteConfig`)
    /// rather than in the Codename One cloud. A local policy replaces the
    /// cloud's and stops the cloud request. Pass two nulls to go back to the
    /// cloud policy.
    ///
    /// #### Parameters
    ///
    /// - `minimumVersion`: versions older than this must update, or null
    ///
    /// - `recommendedVersion`: versions older than this should update, or null
    public static void setPolicy(String minimumVersion, String recommendedVersion) {
        PROVIDER.localPolicy = minimumVersion == null && recommendedVersion == null
                ? null : new Policy(minimumVersion, recommendedVersion, null, null, null,
                DEFAULT_RECOMMEND_INTERVAL_HOURS);
    }

    /// Checks for a newer version and works out the update level. The
    /// callback is called once, on the EDT. Nothing here fails: when the store
    /// and the policy service are both unreachable the result uses the last
    /// policy fetched, or has `#LEVEL_NONE`.
    ///
    /// #### Parameters
    ///
    /// - `callback`: receives the result
    public static void check(SuccessCallback<UpdateInfo> callback) {
        if (callback == null) {
            throw new IllegalArgumentException("callback is required");
        }
        final SuccessCallback<UpdateInfo> edt = new EdtCallback(callback);
        final String current = Display.getInstance().getProperty("AppVersion", null);
        Policy local = PROVIDER.localPolicy;
        if (local != null) {
            checkStore(new Merge(local, current, edt));
            return;
        }
        String buildKey = Display.getInstance().getProperty("build_key", null);
        String packageName = Display.getInstance().getProperty("package_name", null);
        if (isEmpty(buildKey) || isEmpty(packageName)) {
            checkStore(new Merge(loadCachedPolicy(), current, edt));
            return;
        }
        PolicyRequest r = new PolicyRequest(current, edt);
        r.setUrl(policyEndpoint());
        r.setPost(false);
        r.addArgument("buildKey", buildKey);
        r.addArgument("packageName", packageName);
        r.addArgument("platform", platformId());
        String installer = Display.getInstance().getProperty("AppInstaller", null);
        if (installer != null) {
            r.addArgument("installer", installer);
        }
        String store = Display.getInstance().getProperty("AppStore", null);
        if (store != null) {
            r.addArgument("store", store);
        }
        if (current != null) {
            r.addArgument("version", current);
        }
        // Silent: an app's global network-error listener (the archetype's shows a dialog) must
        // not fire for a background check. The request hears of a refused connection itself and
        // answers from the cached policy, or an offline launch would skip a cached required
        // gate. The timer is for one that never ends.
        r.setFailSilently(true);
        r.setTimeout(POLICY_TIMEOUT_MS);
        final PolicyRequest req = r;
        // cn1-rule: TimerPastDeadline - this timer is the deadline itself, for a request that never ends
        CN.setTimeout(POLICY_TIMEOUT_MS + 2000, new Runnable() {
            @Override
            public void run() {
                req.finishFromCache();
            }
        });
        NetworkManager.getInstance().addToQueue(r);
    }

    /// Checks for an update and prompts the user according to its level: a
    /// dismissible prompt for `#LEVEL_RECOMMENDED`, shown again once the
    /// policy's interval has passed, and for `#LEVEL_REQUIRED` a prompt with
    /// no way out but the store, shown again whenever the user comes back
    /// without updating. Call it from `start()` after showing the first form,
    /// so it runs on every launch and resume.
    public static void enforce() {
        enforce(null);
    }

    /// Like `#enforce()`, and passes the result on after any prompt was
    /// handled. For a required update that is the fresh result that let the user
    /// past the gate. While another call's required prompt holds the gate, this
    /// call does not prompt again and its callback receives the required result at
    /// once: it is a decision to wait for, not permission to proceed.
    ///
    /// #### Parameters
    ///
    /// - `callback`: receives the result, or null
    public static void enforce(final SuccessCallback<UpdateInfo> callback) {
        check(new SuccessCallback<UpdateInfo>() {
            @Override
            public void onSucess(UpdateInfo info) {
                UpdateInfo decided = prompt(info);
                if (callback != null) {
                    callback.onSucess(decided);
                }
            }
        });
    }

    /// Shows the prompt the level calls for and answers the result that decided it.
    static UpdateInfo prompt(UpdateInfo info) {
        if (info.getLevel() == LEVEL_REQUIRED && hasNowhereToUpdate(info.getStoreUrl())) {
            // Every path to a required result passes here, the cached policy an offline launch
            // adopts included, so this is where a gate with no way out is refused.
            info = new UpdateInfo(LEVEL_RECOMMENDED, info.getStoreVersion(), info.getStoreUrl(),
                    info.getMinimumVersion(), info.getRecommendedVersion(), info.getMessage(),
                    info.getRecommendIntervalHours());
        }
        if (info.getLevel() == LEVEL_REQUIRED) {
            if (PROVIDER.prompting) {
                return info;
            }
            PROVIDER.prompting = true;
            try {
                String body = info.getMessage() != null ? info.getMessage()
                        : text("cn1.appUpdate.required", "This version is no longer supported. Please update to continue.");
                // Every way out of the dialog leads to the store, and the loop
                // brings the prompt back when the user returns without updating.
                // Play and the App Store always have a way to update (the Play flow,
                // the listing, the lookup's page), so the loop has no exit on purpose;
                // a store with none was turned into a prompt above.
                while (PROVIDER.requiredGate) {
                    Dialog.show(text("cn1.appUpdate.title", "Update"), body,
                            text("cn1.appUpdate.update", "Update"), null);
                    startUpdate(true);
                    // Ask again before closing the gate on the user once more: the developer
                    // may have lowered the minimum, removed the policy or lost the plan that
                    // serves it, and a user already behind the prompt must be let out.
                    UpdateInfo fresh = recheck();
                    if (fresh != null && fresh.getLevel() != LEVEL_REQUIRED) {
                        return fresh;
                    }
                }
            } finally {
                PROVIDER.prompting = false;
            }
            return info;
        }
        if (info.getLevel() == LEVEL_RECOMMENDED) {
            String key = PREF + "declined." + (info.getRecommendedVersion() == null ? "" : info.getRecommendedVersion());
            long declined = Preferences.get(key, 0L);
            long interval = info.getRecommendIntervalHours() * 3600000L;
            if (declined > 0 && System.currentTimeMillis() - declined < interval) {
                return info;
            }
            String body = info.getMessage() != null ? info.getMessage()
                    : text("cn1.appUpdate.recommended", "A new version is available. Update now?");
            if (Dialog.show(text("cn1.appUpdate.title", "Update"), body,
                    text("cn1.appUpdate.update", "Update"), text("cn1.appUpdate.later", "Later"))) {
                startUpdate(false);
            } else {
                Preferences.set(key, System.currentTimeMillis());
            }
        }
        return info;
    }

    /// Runs a fresh check and blocks (through `invokeAndBlock`) until it answers.
    /// No answer within the timeout keeps the gate closed: the cached policy
    /// still says the version is required.
    /// A fresh result, or null when none arrived in time (the gate then stays closed).
    private static UpdateInfo recheck() {
        final AtomicReference<UpdateInfo> level = new AtomicReference<UpdateInfo>();
        check(new SuccessCallback<UpdateInfo>() {
            @Override
            public void onSucess(UpdateInfo info) {
                level.set(info);
            }
        });
        final long deadline = System.currentTimeMillis() + RECHECK_TIMEOUT_MS;
        // Events are dropped while waiting: the required dialog has closed, and the form under
        // it must not take input before the answer decides whether the gate opens again.
        Display.getInstance().invokeAndBlock(new Runnable() {
            @Override
            public void run() {
                while (level.get() == null && System.currentTimeMillis() < deadline) {
                    Util.sleep(100);
                }
            }
        }, true);
        return level.get();
    }

    /// How long a policy request may take before the cached policy answers.
    private static final int POLICY_TIMEOUT_MS = 8000;

    /// Covers both stages end to end: the policy stage is answered (from the cache at worst) by
    /// its timer, then the store stage gets its own timer of the same length. A shorter wait
    /// expired while a lowered policy was still waiting on a silent store lookup, and the late
    /// answer reached nobody, so the gate stayed closed on every retry.
    private static final long RECHECK_TIMEOUT_MS = 2L * (POLICY_TIMEOUT_MS + 2000) + 2000;

    /// Starts the update: Play's update flow on Android, the switch to a new
    /// version that is ready in a web application, or the store page otherwise
    /// (see `#openStore()`). The switch reloads the page, so save the user's work
    /// first.
    ///
    /// #### Parameters
    ///
    /// - `immediate`: on Android, true for Play's blocking flow; ignored
    ///   elsewhere
    ///
    /// #### Returns
    ///
    /// true when a flow or store page was opened, or the page is about to reload
    public static boolean startUpdate(boolean immediate) {
        Provider p = PROVIDER.provider;
        // The provider is Google Play's update flow; an install from another store updates there.
        if (p != null && isPlayInstall() && p.startUpdate(immediate)) {
            return true;
        }
        return openStore();
    }

    /// Opens the app's page in the store, with no update flow. The page is
    /// the one the update policy names (the cloud keeps one per store), else the
    /// one an earlier `#check(SuccessCallback)` found, else on Android the page in
    /// the store that installed the app, when that store documents one: Google
    /// Play, Amazon and RuStore. Installs from Huawei, Samsung or ONE store need
    /// the policy's store page.
    ///
    /// #### Returns
    ///
    /// true when a store page was opened
    public static boolean openStore() {
        String url = getStoreUrl();
        if (url == null) {
            return false;
        }
        CN.execute(url);
        return true;
    }

    /// The store page `#openStore()` opens.
    ///
    /// #### Returns
    ///
    /// the URL, or null when none is known yet
    public static String getStoreUrl() {
        Policy local = PROVIDER.localPolicy;
        if (local != null && local.storeUrl != null) {
            return local.storeUrl;
        }
        String url = loadCachedPolicy().storeUrl;
        if (!isEmpty(url)) {
            return url;
        }
        if (PROVIDER.storeUrl != null) {
            return PROVIDER.storeUrl;
        }
        // A page a store lookup found on an earlier run: the required gate must still have
        // somewhere to send the user when this launch is offline.
        url = Preferences.get(PREF + "storeUrl", (String) null);
        if (!isEmpty(url)) {
            return url;
        }
        String bundleId = Display.getInstance().getProperty("package_name", null);
        if (!isEmpty(bundleId) && "and".equals(CN.getPlatformName())) {
            return androidStoreUrl(CN.getProperty("AppStore", null), bundleId);
        }
        return null;
    }

    /// Drops the store page learned from lookups (memory and preferences); for tests.
    static void forgetStoreUrl() {
        PROVIDER.storeUrl = null;
        Preferences.delete(PREF + "storeUrl");
    }

    /// Whether, on Android, Google Play serves this install's updates: Play's own installs, and
    /// installs no store claims (a sideload or a development install), which read Play's policy.
    /// True off Android, where the platform's one store and update provider apply.
    static boolean isPlayInstall() {
        if (!"and".equals(CN.getPlatformName())) {
            return true;
        }
        String store = CN.getProperty("AppStore", null);
        return store == null || "play".equals(store);
    }

    /// No destination for the Update button: no page from the policy, no page a store lookup
    /// found (now or on an earlier run) and, on Android, no documented page for the installing
    /// store (Huawei, Samsung, ONE store) and no Play update flow. Holds on every platform: an
    /// iOS app with a local minimum and a failed lookup has no page either. An Update button that
    /// opens nothing would lock the app for good, so a required update is asked instead.
    static boolean hasNowhereToUpdate(String url) {
        if (!isEmpty(url)) {
            return false;
        }
        if ("and".equals(CN.getPlatformName()) && isPlayInstall() && PROVIDER.provider != null) {
            return false;
        }
        return isEmpty(getStoreUrl());
    }

    /// The page of `packageName` in the Android store that installed it (the `AppStore`
    /// property's names), from each store's documented package-name link: Play's listing,
    /// Amazon's web link, which the Amazon Appstore app claims when installed and a browser opens
    /// otherwise (a bare `amzn://` link opens nothing without the app), RuStore's catalog page, which opens the RuStore app when it
    /// is installed. Huawei, Samsung and ONE store document no package-name detail link (ONE
    /// store's pages use its own product ids), so for them the policy's store page is the only
    /// one; null, rather than sending their users to Play.
    static String androidStoreUrl(String store, String packageName) {
        if (store == null || "play".equals(store)) {
            return "market://details?id=" + packageName;
        }
        if ("amazon".equals(store)) {
            return "https://www.amazon.com/gp/mas/dl/android?p=" + packageName;
        }
        if ("rustore".equals(store)) {
            return "https://www.rustore.ru/catalog/app/" + packageName;
        }
        return null;
    }

    /// Compares two dotted version strings numerically.
    ///
    /// #### Parameters
    ///
    /// - `a`: a version such as `1.10.2`
    ///
    /// - `b`: another version
    ///
    /// #### Returns
    ///
    /// a negative number, zero or a positive number as `a` is older, equal or
    /// newer than `b`
    public static int compareVersions(String a, String b) {
        String[] pa = Util.split(a == null ? "" : a, ".");
        String[] pb = Util.split(b == null ? "" : b, ".");
        int len = Math.max(pa.length, pb.length);
        for (int i = 0; i < len; i++) {
            int va = i < pa.length ? leadingNumber(pa[i]) : 0;
            int vb = i < pb.length ? leadingNumber(pb[i]) : 0;
            if (va != vb) {
                return va < vb ? -1 : 1;
            }
        }
        return 0;
    }

    /// The level of `current` against a policy and the store. Unknown values
    /// never raise the level: with no current version nothing is required.
    static int resolveLevel(String current, String minimum, String recommended, String latest,
                            boolean storeSaysNewer) {
        if (isEmpty(current)) {
            return storeSaysNewer ? LEVEL_AVAILABLE : LEVEL_NONE;
        }
        if (!isEmpty(minimum) && compareVersions(current, minimum) < 0) {
            return LEVEL_REQUIRED;
        }
        if (!isEmpty(recommended) && compareVersions(current, recommended) < 0) {
            return LEVEL_RECOMMENDED;
        }
        if (storeSaysNewer || (!isEmpty(latest) && compareVersions(current, latest) < 0)) {
            return LEVEL_AVAILABLE;
        }
        return LEVEL_NONE;
    }

    /// A store approval is not a release: an App Store build can wait for the developer to
    /// release it, or roll out in phases. When the store itself reports a live version older
    /// than the minimum, the user cannot update yet, so the gate becomes a prompt instead of
    /// locking the app. An unknown store version (offline, no lookup) keeps the gate.
    static int capToStore(int level, String minimum, String storeVersion) {
        if (level == LEVEL_REQUIRED && !isEmpty(storeVersion) && !isEmpty(minimum)
                && compareVersions(storeVersion, minimum) < 0) {
            return LEVEL_RECOMMENDED;
        }
        return level;
    }

    /// Android's counterpart of [#capToStore]. Google Play's publishing API reports a release
    /// as rolled out while it is still in review, so the cloud cannot know when Play sells a
    /// version; Play's in-app update answer can. It carries a version code whenever Play
    /// answered (and none on a failure, or on an install from another store, which Play does not
    /// serve), so an answer saying no update is available means there is nothing to install:
    /// a gate becomes a prompt and an announcement nothing.
    static int capToPlay(int level, UpdateInfo play) {
        if (play == null || play.isUpdateAvailable() || isEmpty(play.getStoreVersion())) {
            return level;
        }
        if (level == LEVEL_REQUIRED) {
            return LEVEL_RECOMMENDED;
        }
        return level == LEVEL_AVAILABLE ? LEVEL_NONE : level;
    }

    private static int leadingNumber(String s) {
        int v = 0;
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            if (c < '0' || c > '9') {
                break;
            }
            int d = c - '0';
            if (v > (MAX_COMPONENT - d) / 10) {
                // A date-style component (20241219123) would overflow an int and could go
                // negative. Saturate instead; the server compares with the same cap, so both
                // sides rank versions alike.
                return MAX_COMPONENT;
            }
            v = v * 10 + d;
        }
        return v;
    }

    /// The largest value a version component counts as: nine digits.
    static final int MAX_COMPONENT = 999999999;

    private static boolean isEmpty(String s) {
        return s == null || s.length() == 0;
    }

    private static String text(String key, String def) {
        return UIManager.getInstance().localize(key, def);
    }

    static String platformId() {
        String p = CN.getPlatformName();
        if ("and".equals(p)) {
            return "android";
        }
        return p == null ? "" : p;
    }

    private static String policyEndpoint() {
        String base = Display.getInstance().getProperty("cloudServerURL", DEFAULT_BASE_URL);
        if (isEmpty(base)) {
            base = DEFAULT_BASE_URL;
        }
        if (base.endsWith("/")) {
            base = base.substring(0, base.length() - 1);
        }
        return base + POLICY_PATH;
    }

    static UpdateInfo parseLookup(Map<String, Object> json, String currentVersion) {
        Object results = json.get("results");
        if (!(results instanceof List) || ((List) results).isEmpty()) {
            return new UpdateInfo(false, null, null);
        }
        Object first = ((List) results).get(0);
        if (!(first instanceof Map)) {
            return new UpdateInfo(false, null, null);
        }
        Map m = (Map) first;
        String version = str(m.get("version"));
        String url = str(m.get("trackViewUrl"));
        boolean newer = version != null && currentVersion != null
                && compareVersions(version, currentVersion) > 0;
        return new UpdateInfo(newer, version, url);
    }

    /// Whether a parsed response came from the policy service, which marks
    /// every answer, the empty one included, with `"v": 1`.
    static boolean isPolicyAnswer(Map<String, Object> json) {
        if (json == null) {
            return false;
        }
        Object v = json.get("v");
        return v instanceof Number && ((Number) v).intValue() == 1;
    }

    static Policy parsePolicy(Map<String, Object> json) {
        Object interval = json.get("recommendIntervalHours");
        int hours = interval instanceof Number ? ((Number) interval).intValue() : DEFAULT_RECOMMEND_INTERVAL_HOURS;
        return new Policy(str(json.get("minimumVersion")), str(json.get("recommendedVersion")),
                str(json.get("latestVersion")), str(json.get("storeUrl")), str(json.get("message")),
                hours > 0 ? hours : DEFAULT_RECOMMEND_INTERVAL_HOURS);
    }

    private static String str(Object o) {
        if (!(o instanceof String)) {
            return null;
        }
        String s = (String) o;
        return s.length() == 0 ? null : s;
    }

    /// Saves the policy as one value, so an interrupted save can never leave a new minimum
    /// paired with an old store URL: the device enforces it offline, so only a combination
    /// some policy actually sent may be read back.
    static void savePolicy(Policy p) {
        StringBuilder b = new StringBuilder();
        b.append(p.recommendIntervalHours).append(';');
        field(b, p.minimumVersion);
        field(b, p.recommendedVersion);
        field(b, p.latestVersion);
        field(b, p.storeUrl);
        field(b, p.message);
        Preferences.set(PREF + "policy", b.toString());
    }

    /// Length-prefixed, so any text (separators and newlines included) survives; "-" is null.
    private static void field(StringBuilder b, String v) {
        if (v == null) {
            b.append("-;");
        } else {
            b.append(v.length()).append(':').append(v);
        }
    }

    static Policy loadCachedPolicy() {
        String s = Preferences.get(PREF + "policy", (String) null);
        String[] f = new String[5];
        int hours = DEFAULT_RECOMMEND_INTERVAL_HOURS;
        if (s != null) {
            int semi = s.indexOf(';');
            int pos = semi + 1;
            try {
                hours = Integer.parseInt(s.substring(0, semi));
                for (int i = 0; i < f.length; i++) {
                    if (s.charAt(pos) == '-') {
                        pos += 2;
                        continue;
                    }
                    int colon = s.indexOf(':', pos);
                    int len = Integer.parseInt(s.substring(pos, colon));
                    f[i] = s.substring(colon + 1, colon + 1 + len);
                    pos = colon + 1 + len;
                }
            } catch (RuntimeException e) {
                // Unreadable (never written by this code): no cached policy at all, rather than
                // a part of one.
                f = new String[5];
                hours = DEFAULT_RECOMMEND_INTERVAL_HOURS;
            }
        }
        return new Policy(f[0], f[1], f[2], f[3], f[4], hours);
    }

    private static void checkStore(SuccessCallback<UpdateInfo> target) {
        // The policy is adopted whether or not the store answers: a lookup or provider that never
        // calls back (a provider stuck offline) answers "unknown"
        // after a deadline, so a cached gate still closes offline and a lowered one still opens.
        final AtomicBoolean answered = new AtomicBoolean();
        final SuccessCallback<UpdateInfo> deliver = target;
        final SuccessCallback<UpdateInfo> callback = new SuccessCallback<UpdateInfo>() {
            @Override
            public void onSucess(UpdateInfo info) {
                if (answered.compareAndSet(false, true)) {
                    deliver.onSucess(info == null ? new UpdateInfo(false, null, null) : info);
                }
            }
        };
        // cn1-rule: TimerPastDeadline - this timer is the deadline itself, for a request that never ends
        CN.setTimeout(POLICY_TIMEOUT_MS + 2000, new Runnable() {
            @Override
            public void run() {
                callback.onSucess(null);
            }
        });
        Provider p = PROVIDER.provider;
        if (p != null) {
            p.check(callback);
            return;
        }
        String bundleId = Display.getInstance().getProperty("package_name", null);
        String current = Display.getInstance().getProperty("AppVersion", null);
        if (isEmpty(bundleId) || "and".equals(CN.getPlatformName())) {
            // The lookup service lists App Store apps only; an Android package
            // name there is at best somebody else's app.
            callback.onSucess(new UpdateInfo(false, null, null));
            return;
        }
        LookupRequest r = new LookupRequest(current, callback);
        r.setUrl("https://itunes.apple.com/lookup");
        r.setPost(false);
        r.addArgument("bundleId", bundleId);
        r.setFailSilently(true);
        r.setTimeout(POLICY_TIMEOUT_MS);
        NetworkManager.getInstance().addToQueue(r);
    }

    /// An update policy: what the cloud answers, or what `setPolicy` set.
    static final class Policy {
        final String minimumVersion;
        final String recommendedVersion;
        final String latestVersion;
        final String storeUrl;
        final String message;
        final int recommendIntervalHours;

        Policy(String minimumVersion, String recommendedVersion, String latestVersion, String storeUrl,
                String message, int recommendIntervalHours) {
            this.minimumVersion = minimumVersion;
            this.recommendedVersion = recommendedVersion;
            this.latestVersion = latestVersion;
            this.storeUrl = storeUrl;
            this.message = message;
            this.recommendIntervalHours = recommendIntervalHours;
        }
    }

    /// Combines the store's answer with a policy into the final result.
    static final class Merge implements SuccessCallback<UpdateInfo> {
        private final Policy policy;
        private final String current;
        private final SuccessCallback<UpdateInfo> target;

        Merge(Policy policy, String current, SuccessCallback<UpdateInfo> target) {
            this.policy = policy;
            this.current = current;
            this.target = target;
        }

        @Override
        public void onSucess(UpdateInfo store) {
            UpdateInfo s = store == null ? new UpdateInfo(false, null, null) : store;
            if (s.getStoreUrl() != null) {
                PROVIDER.storeUrl = s.getStoreUrl();
                Preferences.set(PREF + "storeUrl", s.getStoreUrl());
            }
            int level = resolveLevel(current, policy.minimumVersion, policy.recommendedVersion,
                    policy.latestVersion, s.isUpdateAvailable());
            if (!"and".equals(CN.getPlatformName())) {
                // Play answers a version code, not the version name a policy is written in, so
                // the two cannot be compared; Play's immediate flow only offers what this user
                // can actually install.
                level = capToStore(level, policy.minimumVersion, s.getStoreVersion());
                // The cloud records an approval, the store attests availability: when the store
                // answers and sells nothing newer, there is nothing to offer yet.
                if (level == LEVEL_AVAILABLE && !isEmpty(s.getStoreVersion()) && !isEmpty(current)
                        && compareVersions(current, s.getStoreVersion()) >= 0) {
                    level = LEVEL_NONE;
                }
            } else {
                // Play Core answers "not available" for an install another store made too; that
                // says nothing about the store that install updates from.
                if (isPlayInstall()) {
                    level = capToPlay(level, s);
                }
            }
            String version = s.getStoreVersion();
            if (version == null || (policy.latestVersion != null && compareVersions(policy.latestVersion, version) > 0)) {
                version = policy.latestVersion;
            }
            String url = policy.storeUrl != null ? policy.storeUrl : s.getStoreUrl();
            if (level == LEVEL_REQUIRED && hasNowhereToUpdate(url)) {
                level = LEVEL_RECOMMENDED;
            }
            target.onSucess(new UpdateInfo(level, version, url, policy.minimumVersion,
                    policy.recommendedVersion, policy.message, policy.recommendIntervalHours));
        }
    }

    private static final class ProviderHolder {
        private Provider provider;
        private String storeUrl;
        private Policy localPolicy;
        private boolean prompting;
        private boolean requiredGate = true;
    }

    private static final class PolicyRequest extends ConnectionRequest implements HandlesSilentFailure {
        private final String current;
        private final SuccessCallback<UpdateInfo> callback;
        private Policy result;
        /// One answer per check, whichever comes first: the response, an error or the timer.
        private final AtomicBoolean answered = new AtomicBoolean();

        PolicyRequest(String current, SuccessCallback<UpdateInfo> callback) {
            this.current = current;
            this.callback = callback;
        }

        // Identity: two checks are separate requests, and ConnectionRequest's
        // value equality would let the queue merge them.
        @Override
        public boolean equals(Object o) {
            return o == this; //NOPMD CompareObjectsWithEquals
        }

        @Override
        public int hashCode() {
            return System.identityHashCode(this);
        }

        @Override
        protected void readResponse(InputStream input) throws IOException {
            Map<String, Object> json = new JSONParser().parseJSON(new InputStreamReader(input, "UTF-8"));
            // Only an answer from the policy service replaces the cache. A captive portal or a
            // proxy's page also answers 200, and saving what it parsed to would clear a
            // required gate; without the marker the cached policy stays in force.
            result = isPolicyAnswer(json) ? parsePolicy(json) : null;
        }

        @Override
        protected void postResponse() {
            if (!answered.compareAndSet(false, true)) {
                return;
            }
            Policy p = result;
            if (p == null) {
                p = loadCachedPolicy();
            } else {
                savePolicy(p);
            }
            checkStore(new Merge(p, current, callback));
        }

        void finishFromCache() {
            if (answered.compareAndSet(false, true)) {
                checkStore(new Merge(loadCachedPolicy(), current, callback));
            }
        }

        @Override
        protected void handleErrorResponseCode(int code, String message) {
            finishFromCache();
        }

        @Override
        protected void handleException(Exception err) {
            finishFromCache();
        }
    }

    private static final class LookupRequest extends ConnectionRequest implements HandlesSilentFailure {
        private final String current;
        private final SuccessCallback<UpdateInfo> callback;
        private UpdateInfo result;
        private final AtomicBoolean answered = new AtomicBoolean();

        LookupRequest(String current, SuccessCallback<UpdateInfo> callback) {
            this.current = current;
            this.callback = callback;
        }

        // Identity: two transfers of the same URL are separate requests, and
        // ConnectionRequest's value equality would let the queue merge them.
        @Override
        public boolean equals(Object o) {
            return o == this; //NOPMD CompareObjectsWithEquals
        }

        @Override
        public int hashCode() {
            return System.identityHashCode(this);
        }

        @Override
        protected void readResponse(InputStream input) throws IOException {
            Map<String, Object> json = new JSONParser().parseJSON(new InputStreamReader(input, "UTF-8"));
            result = parseLookup(json, current);
        }

        @Override
        protected void postResponse() {
            deliver(result);
        }

        /// Answers once, whichever of the response, an error or the timer comes first.
        void deliver(UpdateInfo info) {
            if (answered.compareAndSet(false, true)) {
                callback.onSucess(info == null ? new UpdateInfo(false, null, null) : info);
            }
        }

        @Override
        protected void handleErrorResponseCode(int code, String message) {
            deliver(null);
        }

        @Override
        protected void handleException(Exception err) {
            deliver(null);
        }
    }

    private static final class EdtCallback implements SuccessCallback<UpdateInfo> {
        private final SuccessCallback<UpdateInfo> target;

        EdtCallback(SuccessCallback<UpdateInfo> target) {
            this.target = target;
        }

        @Override
        public void onSucess(UpdateInfo value) {
            CN.callSerially(new Deliver(target, value));
        }
    }

    private static final class Deliver implements Runnable {
        private final SuccessCallback<UpdateInfo> target;
        private final UpdateInfo value;

        Deliver(SuccessCallback<UpdateInfo> target, UpdateInfo value) {
            this.target = target;
            this.value = value;
        }

        @Override
        public void run() {
            target.onSucess(value);
        }
    }
}
