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
package com.codename1.analytics.invite;

import com.codename1.analytics.Analytics;
import com.codename1.io.Log;
import com.codename1.io.Preferences;

/// Records where the app was installed from (the Play campaign, source and
/// medium) as analytics dimensions, for every application that reports to
/// the Codename One analytics provider -- not only the ones that use [Invites].
///
/// The Codename One build calls [#recordFrom(InstallReferrerSource)] once per
/// launch on Android when the application references
/// `CodenameOneAnalyticsProvider`; an application does not call it. The store
/// is asked once: the answer is shared with Invites through the same cached
/// read, so an app that uses both still hands Invites the exact referrer.
/// Dimensions are written once, when the Codename One provider is registered
/// and analytics consent allows it; a launch where either is missing does not
/// ask the store at all, and a later launch asks again.
public final class InstallSource {
    private InstallSource() {
    }

    /// Once the dimensions are written, an app without Invites has no further
    /// use for the referrer: the store's flag is burnt so it is not read again,
    /// and the shared copy (which can carry campaign ids) is dropped. With
    /// Invites, both are Invites' to release, once its own record is durable.
    static void forgetOnceRecorded(InstallReferrerSource source) {
        if (!Preferences.get(InstallSourceDimensions.PREF_RECORDED, false)) {
            return;
        }
        if (Invites.hasReferrerSource()) {
            // Invites holds the store's flag; the copy goes once Invites has
            // read a referrer with no invite (an invite code is released on ack).
            SharedInstallReferrer.releaseIfDone();
            return;
        }
        try {
            if (source.discardReferrer()) {
                SharedInstallReferrer.clear();
            }
        } catch (Throwable t) {
            Log.e(t);
        }
    }

    /// Reads the install referrer through the shared reader and records the
    /// install-source dimensions from it. Never throws.
    ///
    /// #### Parameters
    ///
    /// - `source`: the platform's install-referrer source
    public static void recordFrom(InstallReferrerSource source) {
        try {
            if (source == null || Preferences.get(InstallSourceDimensions.PREF_RECORDED, false)
                    || !SharedInstallReferrer.isSupported(source)) {
                return;
            }
            // Nothing is read or cached before it could be recorded: without
            // the Codename One provider or analytics consent this launch does
            // nothing, and a later launch asks again.
            if (!InstallSourceDimensions.canRecord()) {
                return;
            }
            final InstallReferrerSource src = source;
            // Analytics.resetClientId() while this read is pending must not see
            // the old install's campaign recorded under the new id.
            final String issuedFor = Analytics.clientId();
            SharedInstallReferrer.request(source, new InstallReferrerCallback() {
                @Override
                public void onReferrer(String rawReferrer, long referrerClickSeconds,
                        long installBeginSeconds) {
                    if (!issuedFor.equals(Analytics.clientId())) {
                        SharedInstallReferrer.clear();
                        return;
                    }
                    InstallSourceDimensions.record(rawReferrer, installBeginSeconds);
                    forgetOnceRecorded(src);
                }

                @Override
                public void onUnavailable(String reason) {
                }
            });
        } catch (Throwable t) {
            Log.e(t);
        }
    }
}
