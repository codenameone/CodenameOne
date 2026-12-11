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
package com.codename1.impl.android;

import android.content.Context;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageManager;
import com.codename1.util.AsyncResource;

/// The one place outside an optional feature package that talks to Google Play
/// services, the Play Store or Firebase.
///
/// Codename One applications run unmodified on Android builds that ship without
/// Google's apps -- GrapheneOS, CalyxOS, /e/OS, LineageOS without GApps, Amazon
/// and Huawei devices -- and on GrapheneOS where Play services is installed as an
/// ordinary sandboxed app that the user may remove at any time. On those devices
/// the Play services client libraries are still inside the APK, so nothing fails
/// to load; what fails is the service behind them. A `GoogleApiClient` never
/// connects, a `Task` completes with `API_UNAVAILABLE`, and a connection
/// resolution shows the "Get Google Play services" prompt. Every entry point
/// therefore asks [#isPlayServicesAvailable(Context)] first and falls back or
/// reports itself unsupported.
///
/// Nothing here names a Google type at compile time. Everything is reached by
/// name, so the class compiles into the port jar and loads on a device where the
/// libraries were never bundled. `scripts/check-android-gms-isolation.py` holds
/// the rest of the port to that: a class that names a Google Play type must be
/// listed there, and must be one that guards its calls this way.
///
/// Package visibility: from API 30 `PackageManager` only answers for packages the
/// manifest declares in `<queries>`. The builder declares both packages below for
/// every application, so these lookups see them.
public final class GoogleServices {
    /// The package of Google Play services.
    public static final String PLAY_SERVICES_PACKAGE = "com.google.android.gms";

    /// The package of the Google Play Store.
    public static final String PLAY_STORE_PACKAGE = "com.android.vending";

    private static final String LEGACY_MARKET_PACKAGE = "com.google.market";

    private static final String API_AVAILABILITY =
            "com.google.android.gms.common.GoogleApiAvailability";

    private GoogleServices() {
    }

    /// Whether Google Play services is installed, enabled and usable here.
    ///
    /// The package must be present and enabled -- a user can disable it, and
    /// GrapheneOS lets them uninstall it. When the application bundles the Play
    /// services base library its own verdict is asked as well, so a version too
    /// missing, disabled or invalid service answers false rather than handing the
    /// caller a client that will never connect. An outdated or updating service
    /// still answers true: Play services recovers from both by itself.
    ///
    /// #### Parameters
    ///
    /// - `context`: any context of the application
    ///
    /// #### Returns
    ///
    /// true only when calls into Play services can succeed
    public static boolean isPlayServicesAvailable(Context context) {
        if (context == null || !isPackageEnabled(context, PLAY_SERVICES_PACKAGE)) {
            return false;
        }
        try {
            Class<?> availability = Class.forName(API_AVAILABILITY);
            Object instance = availability.getMethod("getInstance").invoke(null);
            Object result = availability.getMethod("isGooglePlayServicesAvailable", Context.class)
                    .invoke(instance, context);
            if (!(result instanceof Integer)) {
                return false;
            }
            // ConnectionResult codes. SUCCESS (0) is plainly present. So are
            // SERVICE_VERSION_UPDATE_REQUIRED (2) and SERVICE_UPDATING (18): that is
            // a Google device whose Play services is outdated or mid-update, where
            // the client recovers or prompts the update, exactly as before this
            // check existed. Answering false there would lock such a device into the
            // fallbacks for the whole process. SERVICE_MISSING, SERVICE_DISABLED and
            // SERVICE_INVALID are the de-Googled cases.
            int code = ((Integer) result).intValue();
            return code == 0 || code == 2 || code == 18;
        } catch (ClassNotFoundException notBundled) {
            // The application never bundled the base library, so nothing in it will
            // call the service through a client; the installed package is the answer.
            return true;
        } catch (Throwable err) {
            return false;
        }
    }

    /// Whether the Google Play Store is installed and enabled.
    ///
    /// Play Core APIs -- in-app review, Play Integrity -- are served by the store,
    /// not by Play services, so they ask this instead.
    ///
    /// #### Parameters
    ///
    /// - `context`: any context of the application
    ///
    /// #### Returns
    ///
    /// true when the Play Store app is present and enabled
    public static boolean isPlayStoreInstalled(Context context) {
        return context != null && (isPackageEnabled(context, PLAY_STORE_PACKAGE)
                || isPackageEnabled(context, LEGACY_MARKET_PACKAGE));
    }

    /// Whether `packageName` is installed and enabled.
    ///
    /// #### Parameters
    ///
    /// - `context`: any context of the application
    /// - `packageName`: the package to look up
    ///
    /// #### Returns
    ///
    /// true when it is installed and not disabled
    public static boolean isPackageEnabled(Context context, String packageName) {
        try {
            ApplicationInfo info = context.getPackageManager().getApplicationInfo(packageName, 0);
            return info != null && info.enabled;
        } catch (PackageManager.NameNotFoundException absent) {
            return false;
        } catch (Throwable err) {
            return false;
        }
    }

    /// Subscribes to or unsubscribes from a Firebase Cloud Messaging topic.
    ///
    /// Topics are an FCM feature. Without Play services, or with another push
    /// transport registered, there is nothing to subscribe on the device and the
    /// application's server has to do the fan-out; this says so in the log.
    ///
    /// #### Parameters
    ///
    /// - `context`: any context of the application
    /// - `methodName`: `subscribeToTopic` or `unsubscribeFromTopic`
    /// - `topic`: the topic name
    static void firebaseTopic(Context context, String methodName, String topic) {
        if (!isPlayServicesAvailable(context)) {
            com.codename1.io.Log.p("Google Play services is not available; topic '" + topic
                    + "' subscription must be handled server side");
            return;
        }
        try {
            Class<?> cls = Class.forName("com.google.firebase.messaging.FirebaseMessaging");
            Object instance = cls.getMethod("getInstance").invoke(null);
            cls.getMethod(methodName, String.class).invoke(instance, topic);
        } catch (ClassNotFoundException notAvailable) {
            com.codename1.io.Log.p("Firebase Cloud Messaging is not available; topic '" + topic
                    + "' subscription must be handled server side");
        } catch (Throwable t) {
            com.codename1.io.Log.e(t);
        }
    }

    private static IntegrityProvider integrity;

    /// Installs the Play Integrity implementation. Called by the generated stub of
    /// an app built with `android.playIntegrity`, after the port has started, so it
    /// also starts the Standard provider warm-up the port could not start without
    /// it.
    ///
    /// #### Parameters
    ///
    /// - `provider`: the implementation, or null for none
    public static void setIntegrityProvider(IntegrityProvider provider) {
        integrity = provider;
        standardProvider = null;
        if (provider != null) {
            prewarmStandardIntegrity(AndroidNativeUtil.getContext());
        }
    }

    private static final String NOT_BUNDLED =
            "Google Play Integrity is not bundled. Enable the android.playIntegrity build hint.";

    private static final String NO_PLAY_STORE =
            "Google Play Integrity needs the Google Play Store, which is not installed";

    /// Whether the Play Integrity library is bundled and the Play Store that
    /// serves it is installed.
    ///
    /// #### Parameters
    ///
    /// - `context`: any context of the application
    ///
    /// #### Returns
    ///
    /// true when a token request can be attempted
    static boolean isPlayIntegritySupported(Context context) {
        return integrity != null && isPlayStoreInstalled(context);
    }

    /// Requests a Play Integrity token for `nonce`, completing `result`.
    ///
    /// #### Parameters
    ///
    /// - `context`: any context of the application
    /// - `nonce`: the request nonce
    /// - `result`: completed with the token or an error
    static void requestIntegrityToken(Context context, String nonce, final AsyncResource<String> result) {
        IntegrityProvider p = integrity;
        if (p == null) {
            result.error(new UnsupportedOperationException(NOT_BUNDLED));
            return;
        }
        if (context != null && !isPlayStoreInstalled(context)) {
            // Answered here with a reason a developer can act on, rather than as
            // Play Core's numeric error code from a service that is not there.
            result.error(new UnsupportedOperationException(NO_PLAY_STORE));
            return;
        }
        try {
            p.requestToken(context, nonce, complete(result));
        } catch (Throwable t) {
            result.error(t);
        }
    }

    /// The application meta-data key carrying the Google Cloud project number the
    /// Standard flow needs. The builder writes it from the
    /// `android.playIntegrity.cloudProjectNumber` hint, prefixed with
    /// [#CLOUD_PROJECT_PREFIX]: a bare twelve digit value would be parsed by the
    /// manifest as a number and overflow the int Android stores it in.
    static final String CLOUD_PROJECT_META = "codename1.playIntegrity.cloudProjectNumber";

    /// See [#CLOUD_PROJECT_META].
    static final String CLOUD_PROJECT_PREFIX = "p";

    /// The prepared `StandardIntegrityTokenProvider`, null until a prepare succeeds.
    /// Touched only from Play Core's callbacks, which run on the main thread, and
    /// from `requestStandardIntegrityToken`, which the port also posts there.
    private static Object standardProvider;

    /// Requests waiting for the prepare in flight.
    private static final java.util.ArrayList<Runnable> PENDING_PREPARE = new java.util.ArrayList<Runnable>();

    /// Whether a prepare is in flight.
    private static boolean preparing;

    /// Reads the configured Cloud project number, or 0 when the hint is not set.
    ///
    /// #### Parameters
    ///
    /// - `context`: any context of the application
    ///
    /// #### Returns
    ///
    /// the project number, or 0
    static long cloudProjectNumber(Context context) {
        if (cachedCloudProject >= 0) {
            return cachedCloudProject;
        }
        return readCloudProjectNumber(context);
    }

    /// The project number once read, -1 before. It comes from the APK's manifest,
    /// so it cannot change while the process lives. Only a successful read is
    /// cached: a PackageManager failure is retried on the next call.
    private static long cachedCloudProject = -1;

    private static long readCloudProjectNumber(Context context) {
        try {
            ApplicationInfo info = context.getPackageManager().getApplicationInfo(
                    context.getPackageName(), PackageManager.GET_META_DATA);
            if (info.metaData == null) {
                cachedCloudProject = 0;
                return 0;
            }
            Object v = info.metaData.get(CLOUD_PROJECT_META);
            if (v instanceof String) {
                String str = (String) v;
                if (str.startsWith(CLOUD_PROJECT_PREFIX)) {
                    str = str.substring(CLOUD_PROJECT_PREFIX.length());
                }
                cachedCloudProject = Long.parseLong(str.trim());
                return cachedCloudProject;
            }
            cachedCloudProject = 0;
        } catch(Throwable t) {
            // Missing package info or a malformed number: the flow is not configured.
        }
        return 0;
    }

    static void prewarmStandardIntegrity(final Context context) {
        if (integrity == null || context == null || cloudProjectNumber(context) == 0
                || !isPlayStoreInstalled(context)) {
            return;
        }
        runOnMain(new Runnable() {
            public void run() {
                if (standardProvider == null) {
                    prepareStandard(context, null);
                }
            }
        });
    }

    static void requestStandardIntegrityToken(final Context context, final String requestHash,
            final AsyncResource<String> result) {
        if (requestHash == null || requestHash.length() == 0 || requestHash.length() > 500) {
            result.error(new IllegalArgumentException(
                    "requestHash must be between 1 and 500 characters"));
            return;
        }
        if (integrity == null) {
            result.error(new UnsupportedOperationException(NOT_BUNDLED));
            return;
        }
        if (context == null || cloudProjectNumber(context) == 0) {
            result.error(new UnsupportedOperationException(
                    "Standard Play Integrity requests need the android.playIntegrity.cloudProjectNumber build hint"));
            return;
        }
        if (!isPlayStoreInstalled(context)) {
            result.error(new UnsupportedOperationException(NO_PLAY_STORE));
            return;
        }
        runOnMain(new Runnable() {
            public void run() {
                requestStandard(context, requestHash, result, true);
            }
        });
    }

    private static void runOnMain(Runnable r) {
        new android.os.Handler(android.os.Looper.getMainLooper()).post(r);
    }

    private static void requestStandard(final Context context, final String requestHash,
            final AsyncResource<String> result, final boolean retryOnInvalid) {
        if (standardProvider == null) {
            prepareStandard(context, new Runnable() {
                public void run() {
                    if (standardProvider == null) {
                        result.error(lastPrepareError != null ? lastPrepareError
                                : new IllegalStateException("Play Integrity provider could not be prepared"));
                    } else {
                        requestStandard(context, requestHash, result, false);
                    }
                }
            });
            return;
        }
        final IntegrityProvider p = integrity;
        try {
            p.requestStandardToken(standardProvider, requestHash, new IntegrityProvider.Callback<String>() {
                public void success(String token) {
                    deliver(result, token);
                }

                public void failure(Throwable err) {
                    if (retryOnInvalid && p.isProviderInvalid(err)) {
                        standardProvider = null;
                        requestStandard(context, requestHash, result, false);
                    } else {
                        result.error(err);
                    }
                }
            });
        } catch (Throwable t) {
            result.error(t);
        }
    }

    private static Throwable lastPrepareError;

    private static void prepareStandard(Context context, Runnable then) {
        if (then != null) {
            PENDING_PREPARE.add(then);
        }
        if (preparing) {
            return;
        }
        preparing = true;
        try {
            integrity.prepareStandard(context, cloudProjectNumber(context), new IntegrityProvider.Callback<Object>() {
                public void success(Object provider) {
                    standardProvider = provider;
                    lastPrepareError = null;
                    finishPrepare();
                }

                public void failure(Throwable err) {
                    lastPrepareError = err;
                    finishPrepare();
                }
            });
        } catch (Throwable t) {
            lastPrepareError = t;
            finishPrepare();
        }
    }

    private static void finishPrepare() {
        preparing = false;
        Runnable[] waiting = PENDING_PREPARE.toArray(new Runnable[PENDING_PREPARE.size()]);
        PENDING_PREPARE.clear();
        for (int i = 0; i < waiting.length; i++) {
            waiting[i].run();
        }
    }

    private static IntegrityProvider.Callback<String> complete(final AsyncResource<String> result) {
        return new IntegrityProvider.Callback<String>() {
            public void success(String token) {
                deliver(result, token);
            }

            public void failure(Throwable err) {
                result.error(err);
            }
        };
    }

    private static void deliver(AsyncResource<String> result, String token) {
        if (token != null) {
            result.complete(token);
        } else {
            result.error(new IllegalStateException("Play Integrity returned no token"));
        }
    }
}
