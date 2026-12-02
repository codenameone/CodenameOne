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

import com.codename1.io.ConnectionRequest;
import com.codename1.io.JSONParser;
import com.codename1.io.NetworkManager;
import com.codename1.io.Util;
import com.codename1.ui.CN;
import com.codename1.ui.Display;
import com.codename1.util.SuccessCallback;

import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.util.List;
import java.util.Map;

/// Checks whether a newer version of the app is in the store and helps the
/// user install it.
///
/// On Android the check uses Google Play in-app updates, which the build adds
/// when this class is referenced. `#startUpdate(boolean)` then shows Play's
/// own flexible or immediate update flow. Everywhere else the check asks the
/// App Store lookup service for the version published under the bundle id,
/// and `#startUpdate(boolean)` opens the store page.
///
/// ```java
/// AppUpdates.check(new SuccessCallback<AppUpdates.UpdateInfo>() {
///     public void onSucess(AppUpdates.UpdateInfo info) {
///         if (info.isUpdateAvailable()) {
///             AppUpdates.startUpdate(false);
///         }
///     }
/// });
/// ```
public final class AppUpdates {
    private static final ProviderHolder PROVIDER = new ProviderHolder();

    private AppUpdates() {
    }

    /// The result of `#check(SuccessCallback)`.
    public static final class UpdateInfo {
        private final boolean available;
        private final String storeVersion;
        private final String storeUrl;

        /// Creates a result.
        ///
        /// #### Parameters
        ///
        /// - `available`: true when the store has a newer version
        ///
        /// - `storeVersion`: the store version, or null when unknown
        ///
        /// - `storeUrl`: the store page, or null when unknown
        public UpdateInfo(boolean available, String storeVersion, String storeUrl) {
            this.available = available;
            this.storeVersion = storeVersion;
            this.storeUrl = storeUrl;
        }

        /// True when the store has a newer version.
        ///
        /// #### Returns
        ///
        /// true when an update is available
        public boolean isUpdateAvailable() {
            return available;
        }

        /// The version in the store.
        ///
        /// #### Returns
        ///
        /// the version string, or null when the platform does not say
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
    }

    /// A platform update service. The Android build registers the Google Play
    /// one; applications do not normally implement this.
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

    /// Checks for a newer version. The callback is called on the EDT; on a
    /// failure it gets an `UpdateInfo` with no update and no version.
    ///
    /// #### Parameters
    ///
    /// - `callback`: receives the result
    public static void check(SuccessCallback<UpdateInfo> callback) {
        if (callback == null) {
            throw new IllegalArgumentException("callback is required");
        }
        SuccessCallback<UpdateInfo> edt = new EdtCallback(callback);
        Provider p = PROVIDER.provider;
        if (p != null) {
            p.check(edt);
            return;
        }
        String bundleId = Display.getInstance().getProperty("package_name", null);
        String current = Display.getInstance().getProperty("AppVersion", null);
        if (bundleId == null || bundleId.length() == 0) {
            edt.onSucess(new UpdateInfo(false, null, null));
            return;
        }
        LookupRequest r = new LookupRequest(current, edt);
        r.setUrl("https://itunes.apple.com/lookup");
        r.setPost(false);
        r.addArgument("bundleId", bundleId);
        r.setFailSilently(true);
        NetworkManager.getInstance().addToQueue(r);
    }

    /// Starts the update: Play's update flow on Android, or the store page
    /// that an earlier `#check(SuccessCallback)` found.
    ///
    /// #### Parameters
    ///
    /// - `immediate`: on Android, true for Play's blocking flow; ignored
    ///   elsewhere
    ///
    /// #### Returns
    ///
    /// true when a flow or store page was opened
    public static boolean startUpdate(boolean immediate) {
        Provider p = PROVIDER.provider;
        if (p != null) {
            return p.startUpdate(immediate);
        }
        String url = PROVIDER.storeUrl;
        if (url == null) {
            String bundleId = Display.getInstance().getProperty("package_name", null);
            if (bundleId == null) {
                return false;
            }
            if ("and".equals(CN.getPlatformName())) {
                url = "market://details?id=" + bundleId;
            } else {
                return false;
            }
        }
        CN.execute(url);
        return true;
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

    private static int leadingNumber(String s) {
        int v = 0;
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            if (c < '0' || c > '9') {
                break;
            }
            v = v * 10 + (c - '0');
        }
        return v;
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
        Object v = m.get("version");
        Object u = m.get("trackViewUrl");
        String version = v instanceof String ? (String) v : null;
        String url = u instanceof String ? (String) u : null;
        boolean newer = version != null && currentVersion != null
                && compareVersions(version, currentVersion) > 0;
        return new UpdateInfo(newer, version, url);
    }

    private static final class ProviderHolder {
        private Provider provider;
        private String storeUrl;
    }

    private static final class LookupRequest extends ConnectionRequest {
        private final String current;
        private final SuccessCallback<UpdateInfo> callback;
        private UpdateInfo result;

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
            UpdateInfo r = result == null ? new UpdateInfo(false, null, null) : result;
            if (r.getStoreUrl() != null) {
                PROVIDER.storeUrl = r.getStoreUrl();
            }
            callback.onSucess(r);
        }

        @Override
        protected void handleErrorResponseCode(int code, String message) {
            callback.onSucess(new UpdateInfo(false, null, null));
        }

        @Override
        protected void handleIOException(IOException err) {
            callback.onSucess(new UpdateInfo(false, null, null));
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
