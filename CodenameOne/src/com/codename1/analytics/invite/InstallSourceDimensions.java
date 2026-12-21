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
import com.codename1.analytics.AnalyticsConsent;
import com.codename1.analytics.AnalyticsProvider;
import com.codename1.analytics.CodenameOneAnalyticsProvider;
import com.codename1.analytics.ConsentMode;
import com.codename1.io.Log;
import com.codename1.io.Preferences;
import com.codename1.io.Util;
import java.util.List;

/// Turns the store's install referrer into user-level analytics dimensions,
/// so the build cloud can split retention and goals by the campaign an
/// install came from.
///
/// The values go out as ordinary custom dimensions -- the `dimensions` object
/// of every Codename One analytics batch -- under the reserved `cn1_` prefix,
/// so `Analytics.resetClientId()` erases them with the rest of the framework's
/// identifying dimensions. They are persisted by `Analytics.setDimension`, so
/// every later event carries them too, and they are transmitted only past the
/// facade's analytics consent gate, like any other dimension.
///
/// Only the Play Install Referrer feeds this, read through
/// `SharedInstallReferrer`: the Android source answers one exchange at a time,
/// so [Invites] and [InstallSource] (which the build calls for every app that
/// reports to the Codename One provider) share one cached read rather than
/// each asking the store. `com.codename1.analytics` must not reach into this
/// package itself, for the platform-catalog reason `Invites` explains at
/// `ensureProvider()`; the build makes that call instead.
///
/// iOS has no install referrer at all. Apple's campaign token (`ct`) and
/// provider token appear only in Apple's own App Store Connect reports, never
/// on the device, so nothing is sent there -- not even a guessed
/// `app_store`, which would make an unknown source look like a known one. The
/// server joins those installs to campaigns by day and country instead.
final class InstallSourceDimensions {
    static final String DIMENSION_SOURCE = "cn1_install_source";
    static final String DIMENSION_MEDIUM = "cn1_install_medium";
    static final String DIMENSION_CAMPAIGN = "cn1_install_campaign";
    static final String DIMENSION_DAY = "cn1_install_day";

    // Set once a referrer has been turned into dimensions, so a later answer
    // (a retried read, a re-attribution) never rewrites the install's origin,
    // and an erasure that cleared the dimensions is not undone by them coming
    // back.
    static final String PREF_RECORDED = "cn1$installSourceRecorded";

    private static final int MAX_VALUE = 100;

    private InstallSourceDimensions() {
    }

    /// Records the referrer once, when the Codename One provider is active and
    /// analytics consent is satisfied. Never throws.
    static void record(String rawReferrer, long installBeginSeconds) {
        try {
            if (Preferences.get(PREF_RECORDED, false) || !canRecord()) {
                return;
            }
            String source = param(rawReferrer, "utm_source");
            String medium = param(rawReferrer, "utm_medium");
            String campaign = param(rawReferrer, "utm_campaign");
            String day = installBeginSeconds > 0 ? utcDay(installBeginSeconds) : null;
            if (source == null && medium == null && campaign == null && day == null) {
                return;
            }
            Analytics.setDimension(DIMENSION_SOURCE, source);
            Analytics.setDimension(DIMENSION_MEDIUM, medium);
            Analytics.setDimension(DIMENSION_CAMPAIGN, campaign);
            Analytics.setDimension(DIMENSION_DAY, day);
            Preferences.set(PREF_RECORDED, true);
        } catch (Throwable t) {
            Log.e(t);
        }
    }

    /// True when the Codename One provider is registered and analytics
    /// consent allows recording.
    static boolean canRecord() {
        return providerActive() && allowed();
    }

    private static boolean providerActive() {
        List<AnalyticsProvider> providers = Analytics.getProviders();
        for (AnalyticsProvider p : providers) {
            if (p instanceof CodenameOneAnalyticsProvider) {
                return true;
            }
        }
        return false;
    }

    // The same gate Invites uses: what the Analytics facade would allow.
    private static boolean allowed() {
        AnalyticsConsent c = Analytics.getConsent();
        if (Analytics.getConsentMode() == ConsentMode.OPT_OUT) {
            return c == null || c.isAnalytics();
        }
        return c != null && c.isAnalytics();
    }

    /// The URL-decoded value of `name` in a query string, matching keys after
    /// an ASCII case fold, or null when absent or empty.
    static String param(String query, String name) {
        if (query == null || query.length() == 0) {
            return null;
        }
        int start = 0;
        int len = query.length();
        while (start <= len) {
            int amp = query.indexOf('&', start);
            if (amp < 0) {
                amp = len;
            }
            int eq = query.indexOf('=', start);
            if (eq > start && eq < amp) {
                String key = asciiLower(decode(query.substring(start, eq)).trim());
                if (key.equals(name)) {
                    String value = decode(query.substring(eq + 1, amp)).trim();
                    if (value.length() == 0) {
                        return null;
                    }
                    return value.length() > MAX_VALUE ? value.substring(0, MAX_VALUE) : value;
                }
            }
            start = amp + 1;
        }
        return null;
    }

    /// A query key as [#param] compares it: URL-decoded, trimmed, ASCII lower case.
    static String decodeKey(String key) {
        return asciiLower(decode(key).trim());
    }

    private static String decode(String s) {
        try {
            return Util.decode(s, "UTF-8", true);
        } catch (Throwable t) {
            // A malformed escape: keep the raw text rather than lose the field.
            return s;
        }
    }

    private static String asciiLower(String s) {
        StringBuilder b = null;
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            if (c >= 'A' && c <= 'Z') {
                if (b == null) {
                    b = new StringBuilder(s);
                }
                b.setCharAt(i, (char) (c + 32));
            }
        }
        return b == null ? s : b.toString();
    }

    /// `yyyy-MM-dd` in UTC for seconds since the epoch, by civil-from-days
    /// arithmetic (no Calendar or TimeZone needed).
    static String utcDay(long epochSeconds) {
        long days = epochSeconds / 86400L;
        if (epochSeconds % 86400L < 0) {
            days--;
        }
        long z = days + 719468L;
        long era = (z >= 0 ? z : z - 146096L) / 146097L;
        long doe = z - era * 146097L;
        long yoe = (doe - doe / 1460L + doe / 36524L - doe / 146096L) / 365L;
        long y = yoe + era * 400L;
        long doy = doe - (365L * yoe + yoe / 4L - yoe / 100L);
        long mp = (5L * doy + 2L) / 153L;
        long d = doy - (153L * mp + 2L) / 5L + 1L;
        long m = mp < 10L ? mp + 3L : mp - 9L;
        if (m <= 2L) {
            y++;
        }
        StringBuilder b = new StringBuilder(10);
        b.append(y).append('-');
        if (m < 10L) {
            b.append('0');
        }
        b.append(m).append('-');
        if (d < 10L) {
            b.append('0');
        }
        b.append(d);
        return b.toString();
    }
}
