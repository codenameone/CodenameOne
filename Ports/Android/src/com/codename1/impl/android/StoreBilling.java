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
package com.codename1.impl.android;

import android.content.Context;
import android.util.Log;

/// Chooses, at run time, which store's in-app purchase system an application
/// built for several stores talks to.
///
/// One APK serves every store: the build adds the SDK of each store the
/// `android.billing.stores` build hint names, and the generated activity
/// constructs the matching [IBillingSupport] through a [Factory], by name, so
/// nothing is looked up reflectively and R8 cannot break the choice. Which one
/// runs is decided here, once per process:
///
/// 1. the channel the build server stamped into a store variant's signing block
///    (`android.storeVariants`), which is authoritative because it is what that
///    store was sent;
/// 2. otherwise the package that installed the app, as Android reports it;
/// 3. otherwise Google Play.
///
/// It fails closed to Play: a store whose billing was not built in, an unknown
/// installer, a sideload or an exception all answer Play. That is what keeps a
/// Play install from ever being offered another payment method (Play's
/// Payments policy), whatever else the APK carries.
///
/// One adapter runs per process and only it restores. An Amazon-only app
/// (`android.billing.store=amazon`) built its Amazon support unconditionally;
/// moved to a multi-store list it reaches Amazon only through a stamped channel
/// or Amazon's installer, so a sideloaded or unrecognised install sees Play and
/// not its Amazon purchases. Ship the Amazon build through `android.storeVariants`
/// (or keep the single-store setting) to keep Amazon authoritative. Likewise a
/// selected store whose SDK fails to start falls back to Play, which recovers
/// nothing of that store's: billing degrades rather than the app failing.
public final class StoreBilling {

    /// Google Play Billing.
    public static final String PLAY = "play";
    public static final String AMAZON = "amazon";
    public static final String HUAWEI = "huawei";
    public static final String SAMSUNG = "samsung";
    public static final String ONESTORE = "onestore";
    public static final String RUSTORE = "rustore";

    /// Builds the billing support for one store. Generated into the activity by
    /// the builder, with a branch for each store it compiled in.
    public interface Factory {
        /// The support for `store`, or null when that store was not built in.
        IBillingSupport create(String store);
    }

    private static String selected;

    private StoreBilling() {
    }

    /// The support for the store this install belongs to, among `builtIn`.
    ///
    /// #### Parameters
    ///
    /// - `ctx`: the activity
    /// - `builtIn`: the stores compiled into this build, Play included when it is
    /// - `factory`: constructs the chosen one
    ///
    /// #### Returns
    ///
    /// the support, or null when not even Play was built in
    public static IBillingSupport create(Context ctx, String[] builtIn, Factory factory) {
        String store = select(ctx, builtIn);
        IBillingSupport s = null;
        try {
            s = factory.create(store);
        } catch (Throwable e) {
            // Throwable, not RuntimeException: a store SDK class R8 or the device
            // cannot load surfaces as a LinkageError, and must cost the store, not the app.
            Log.e("Codename One", "billing for " + store + " failed to start; using Google Play", e);
        }
        if (s == null && !PLAY.equals(store) && contains(builtIn, PLAY)) {
            selected = PLAY;
            s = factory.create(PLAY);
        }
        return s;
    }

    /// The store chosen for this process; Play before [#create] has run.
    public static String selectedStore() {
        return selected == null ? PLAY : selected;
    }

    /// The store this copy was distributed through, whatever billing it built in: the
    /// stamped channel, else the installer, else null (sideload, Play's own installs
    /// answer "play"). App updates and analytics read it; billing keeps its own fallback.
    static String installStore(Context ctx) {
        try {
            String store = storeOfChannel(AndroidImplementation.distributionChannel(ctx));
            return store != null ? store : storeOfInstaller(installerOf(ctx));
        } catch (RuntimeException e) {
            return null;
        }
    }

    /// Picks the store; see the class description for the order.
    static String select(Context ctx, String[] builtIn) {
        if (selected != null) {
            return selected;
        }
        String store = null;
        try {
            store = storeOfChannel(AndroidImplementation.distributionChannel(ctx));
            if (store == null) {
                store = storeOfInstaller(installerOf(ctx));
            }
        } catch (RuntimeException e) {
            store = null;
        }
        if (store == null || !contains(builtIn, store)) {
            store = PLAY;
        }
        selected = store;
        return store;
    }

    /// The billing store a stamped channel id stands for, or null. Channel ids
    /// are the ones `android.storeVariants` writes.
    static String storeOfChannel(String channel) {
        if (channel == null) {
            return null;
        }
        String[] known = {AMAZON, HUAWEI, SAMSUNG, ONESTORE, RUSTORE};
        for (String k : known) {
            if (k.equalsIgnoreCase(channel.trim())) {
                return k;
            }
        }
        if ("galaxy".equalsIgnoreCase(channel.trim())) {
            return SAMSUNG;
        }
        if ("google".equalsIgnoreCase(channel.trim()) || PLAY.equalsIgnoreCase(channel.trim())) {
            return PLAY;
        }
        return null;
    }

    /// The billing store an installer package stands for, or null.
    static String storeOfInstaller(String installer) {
        if (installer == null) {
            return null;
        }
        if ("com.android.vending".equals(installer) || "com.google.android.feedback".equals(installer)) {
            return PLAY;
        }
        if ("com.amazon.venezia".equals(installer) || installer.startsWith("com.amazon.")) {
            return AMAZON;
        }
        if ("com.huawei.appmarket".equals(installer)) {
            return HUAWEI;
        }
        if ("com.sec.android.app.samsungapps".equals(installer)) {
            return SAMSUNG;
        }
        if ("com.skt.skaf.A000Z00040".equals(installer) || installer.startsWith("com.onestore.")
                || "com.kt.olleh.storefront".equals(installer) || "com.lguplus.appstore".equals(installer)) {
            return ONESTORE;
        }
        if ("ru.vk.store".equals(installer)) {
            return RUSTORE;
        }
        return null;
    }

    /// Deprecated in API 30 in favour of `getInstallSourceInfo`, which this
    /// module's platform jar predates; it is not removed and still answers the
    /// installing package, so no reflection is needed.
    @SuppressWarnings("deprecation")
    static String installerOf(Context ctx) {
        try {
            return ctx.getPackageManager().getInstallerPackageName(ctx.getPackageName());
        } catch (RuntimeException e) {
            return null;
        }
    }

    private static boolean contains(String[] a, String v) {
        if (a == null) {
            return false;
        }
        for (String s : a) {
            if (v.equals(s)) {
                return true;
            }
        }
        return false;
    }
}
