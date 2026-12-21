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
import com.codename1.analytics.CodenameOneAnalyticsProvider;
import com.codename1.io.Preferences;
import com.codename1.junit.FormTest;
import com.codename1.junit.UITestBase;
import java.util.Map;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

class InstallSourceDimensionsTest extends UITestBase {

    @AfterEach
    void cleanUp() {
        Preferences.delete(InstallSourceDimensions.PREF_RECORDED);
        InviteTestSupport.tearDown();
    }

    private static void referrer(final String raw, final long begin) {
        Invites.registerInstallReferrerSource(new InstallReferrerSource() {
            public boolean isSupported() {
                return true;
            }

            public boolean discardReferrer() {
                return true;
            }

            public void requestReferrer(InstallReferrerCallback callback) {
                callback.onReferrer(raw, 0L, begin);
            }
        });
    }

    private void start(boolean withProvider) {
        InviteTestSupport.freshInstall();
        Preferences.delete(InstallSourceDimensions.PREF_RECORDED);
        implementation.clearQueuedRequests();
        implementation.setAutoProcessConnections(false);
        if (withProvider) {
            Analytics.addProvider(new CodenameOneAnalyticsProvider());
        }
    }

    @FormTest
    void campaignReferrerBecomesDimensions() {
        start(true);
        // 1700000060 s is 2023-11-14 UTC.
        referrer("UTM_Source=google%2Dads&utm_medium=cpc&Utm_Campaign=Spring+Sale%21", 1700000060L);
        Invites.checkForInvite();
        Map<String, String> d = Analytics.getDimensions();
        assertEquals("google-ads", d.get(InstallSourceDimensions.DIMENSION_SOURCE));
        assertEquals("cpc", d.get(InstallSourceDimensions.DIMENSION_MEDIUM));
        assertEquals("Spring Sale!", d.get(InstallSourceDimensions.DIMENSION_CAMPAIGN));
        assertEquals("2023-11-14", d.get(InstallSourceDimensions.DIMENSION_DAY));
    }

    @FormTest
    void recordedOnceOnly() {
        start(true);
        referrer("utm_source=first", 0L);
        Invites.checkForInvite();
        InstallSourceDimensions.record("utm_source=second", 0L);
        assertEquals("first", Analytics.getDimensions().get(InstallSourceDimensions.DIMENSION_SOURCE));
        assertNull(Analytics.getDimensions().get(InstallSourceDimensions.DIMENSION_DAY));
    }

    @FormTest
    void nothingWithoutTheCodenameOneProvider() {
        start(false);
        referrer("utm_source=google-play&utm_medium=organic", 1700000060L);
        Invites.checkForInvite();
        assertNull(Analytics.getDimensions().get(InstallSourceDimensions.DIMENSION_SOURCE));
    }

    @FormTest
    void nothingWithoutConsent() {
        start(true);
        Analytics.setConsent(AnalyticsConsent.denied());
        InstallSourceDimensions.record("utm_source=google-play", 1700000060L);
        assertNull(Analytics.getDimensions().get(InstallSourceDimensions.DIMENSION_SOURCE));
    }

    @FormTest
    void erasureClearsThem() {
        start(true);
        InstallSourceDimensions.record("utm_source=google-play&utm_medium=organic", 1700000060L);
        assertEquals("google-play", Analytics.getDimensions().get(InstallSourceDimensions.DIMENSION_SOURCE));
        Analytics.resetClientId();
        assertNull(Analytics.getDimensions().get(InstallSourceDimensions.DIMENSION_SOURCE));
        assertNull(Analytics.getDimensions().get(InstallSourceDimensions.DIMENSION_DAY));
    }

    @Test
    void parsingAndDays() {
        assertNull(InstallSourceDimensions.param("utm_source=", "utm_source"));
        assertNull(InstallSourceDimensions.param("", "utm_source"));
        assertEquals("a%zz", InstallSourceDimensions.param("x=1&utm_source=a%zz", "utm_source"));
        assertEquals("1970-01-01", InstallSourceDimensions.utcDay(0L));
        assertEquals("2000-02-29", InstallSourceDimensions.utcDay(951782400L));
    }
}
