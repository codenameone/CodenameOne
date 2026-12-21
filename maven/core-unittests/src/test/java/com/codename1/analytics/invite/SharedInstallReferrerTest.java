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
import com.codename1.analytics.ConsentMode;
import com.codename1.analytics.CodenameOneAnalyticsProvider;
import com.codename1.io.Preferences;
import com.codename1.junit.FormTest;
import com.codename1.junit.UITestBase;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.AfterEach;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assertions.assertFalse;

/// The single install-referrer reader that Invites and the analytics install
/// source share: the store is asked once, and both get the same answer.
class SharedInstallReferrerTest extends UITestBase {

    /// A source that holds its answer until told, and counts the reads.
    private static final class Source implements InstallReferrerSource {
        int reads;
        boolean burnt;
        final List<InstallReferrerCallback> pending = new ArrayList<InstallReferrerCallback>();

        public boolean isSupported() {
            return !burnt;
        }

        public boolean discardReferrer() {
            burnt = true;
            return true;
        }

        public void requestReferrer(InstallReferrerCallback callback) {
            reads++;
            pending.add(callback);
        }

        void answerOldest(String raw, long begin) {
            pending.remove(0).onReferrer(raw, 5L, begin);
        }

        void answer(String raw, long begin) {
            List<InstallReferrerCallback> p = new ArrayList<InstallReferrerCallback>(pending);
            pending.clear();
            for (InstallReferrerCallback c : p) {
                c.onReferrer(raw, 5L, begin);
            }
        }
    }

    private static final class Answer implements InstallReferrerCallback {
        String raw;
        long click;
        String unavailable;

        public void onReferrer(String rawReferrer, long clickSeconds, long beginSeconds) {
            raw = rawReferrer;
            click = clickSeconds;
        }

        public void onUnavailable(String reason) {
            unavailable = reason;
        }
    }

    @AfterEach
    void cleanUp() {
        SharedInstallReferrer.clear();
        Preferences.delete(InstallSourceDimensions.PREF_RECORDED);
        InviteTestSupport.tearDown();
    }

    @FormTest
    void concurrentRequestsShareOneReadAndLaterOnesTheCache() {
        SharedInstallReferrer.clear();
        Source s = new Source();
        Answer a = new Answer();
        Answer b = new Answer();
        SharedInstallReferrer.request(s, a);
        SharedInstallReferrer.request(s, b);
        assertEquals(2, s.reads, "a request during a read still reaches the source");
        s.answer("utm_source=ads&code=x", 0L);
        assertEquals("utm_source=ads&code=x", a.raw);
        assertEquals("utm_source=ads&code=x", b.raw);
        Answer c = new Answer();
        SharedInstallReferrer.request(s, c);
        assertEquals(2, s.reads, "a later request is answered from the cache");
        assertEquals("utm_source=ads", c.raw, "only the kept pairs are cached");
        assertEquals(5L, c.click);
        s.burnt = true;
        assertTrue(SharedInstallReferrer.isSupported(s), "the cache answers after the source's flag is burnt");
    }

    @FormTest
    void aRetryAfterAHungReadIsAskedAndAnswersEveryone() {
        SharedInstallReferrer.clear();
        Source s = new Source();
        Answer first = new Answer();
        Answer retry = new Answer();
        SharedInstallReferrer.request(s, first);
        // The first bind never answers; the real source supersedes it, so only
        // the newest exchange is answered.
        SharedInstallReferrer.request(s, retry);
        assertEquals(2, s.reads, "the retry starts a fresh exchange");
        InstallReferrerCallback newest = s.pending.get(1);
        s.pending.clear();
        newest.onReferrer("utm_source=late", 0L, 0L);
        assertEquals("utm_source=late", first.raw);
        assertEquals("utm_source=late", retry.raw);
    }

    @FormTest
    void anEmptyAnswerIsNotCachedAndClearDropsTheCopy() {
        SharedInstallReferrer.clear();
        Source s = new Source();
        SharedInstallReferrer.request(s, new Answer());
        s.answer("", 0L);
        assertNull(SharedInstallReferrer.cached());
        SharedInstallReferrer.request(s, new Answer());
        s.answer("utm_source=x", 0L);
        assertEquals("utm_source=x", SharedInstallReferrer.cached());
        SharedInstallReferrer.clear();
        assertNull(SharedInstallReferrer.cached());
    }

    @FormTest
    void withoutInvitesTheReferrerIsForgottenOnceRecorded() {
        InviteTestSupport.freshInstall();
        Invites.registerInstallReferrerSource(null);
        SharedInstallReferrer.clear();
        Preferences.delete(InstallSourceDimensions.PREF_RECORDED);
        Analytics.addProvider(new CodenameOneAnalyticsProvider());
        Source s = new Source();
        InstallSource.recordFrom(s);
        s.answer("utm_source=ads", 0L);
        assertEquals("ads", Analytics.getDimensions().get(InstallSourceDimensions.DIMENSION_SOURCE));
        assertTrue(s.burnt, "the store's flag is burnt");
        assertNull(SharedInstallReferrer.cached(), "the copy is dropped");
    }

    @FormTest
    void analyticsReadsFirstAndInvitesGetsTheSameReferrer() {
        InviteTestSupport.freshInstall();
        SharedInstallReferrer.clear();
        Preferences.delete(InstallSourceDimensions.PREF_RECORDED);
        implementation.clearQueuedRequests();
        implementation.setAutoProcessConnections(false);
        Analytics.addProvider(new CodenameOneAnalyticsProvider());
        Source s = new Source();
        // As the generated code does: Invites gets the source first, the
        // analytics read runs after start().
        Invites.registerInstallReferrerSource(s);
        InstallSource.recordFrom(s);
        s.answer("utm_source=newsletter&utm_medium=email", 1700000060L);
        assertEquals("newsletter", Analytics.getDimensions().get(InstallSourceDimensions.DIMENSION_SOURCE));
        // Invites asks too: the store is not asked again, and the copy is kept for it.
        Answer invites = new Answer();
        SharedInstallReferrer.request(s, invites);
        assertEquals(1, s.reads);
        assertEquals("utm_source=newsletter&utm_medium=email", invites.raw);
        // A reset forgets the shared copy along with the attribution.
        Invites.reset();
        assertNull(SharedInstallReferrer.cached());
    }

    @FormTest
    void anAnswerArrivingAfterClearIsNotCachedOrDelivered() {
        SharedInstallReferrer.clear();
        Source s = new Source();
        Answer a = new Answer();
        SharedInstallReferrer.request(s, a);
        SharedInstallReferrer.clear();
        s.answer("utm_source=before_reset", 0L);
        assertNull(SharedInstallReferrer.cached(), "a late answer does not restore the copy");
        assertNull(Preferences.get(SharedInstallReferrer.PREF_RAW, (String) null));
        assertEquals(0L, Preferences.get(SharedInstallReferrer.PREF_CLICK, 0L));
        assertNull(a.raw, "a forgotten install's waiter is not answered");
    }

    @FormTest
    void withoutConsentRecordFromDoesNotAskTheStore() {
        InviteTestSupport.freshInstall();
        Invites.registerInstallReferrerSource(null);
        SharedInstallReferrer.clear();
        Analytics.addProvider(new CodenameOneAnalyticsProvider());
        Analytics.setConsentMode(ConsentMode.OPT_IN);
        Analytics.setConsent(null);
        Source s = new Source();
        InstallSource.recordFrom(s);
        assertEquals(0, s.reads, "the store is not asked without consent");
        assertNull(SharedInstallReferrer.cached());
    }

    @FormTest
    void theRawReferrerIsNeverWrittenToPreferences() {
        SharedInstallReferrer.clear();
        Source s = new Source();
        Answer a = new Answer();
        SharedInstallReferrer.request(s, a);
        String raw = "gclid=SECRET&utm_source=ads&utm_medium=cpc&utm_campaign=x&cn1_invite=abc&other=1";
        s.answer(raw, 0L);
        assertEquals(raw, a.raw, "the live answer is the whole referrer");
        String stored = Preferences.get(SharedInstallReferrer.PREF_RAW, (String) null);
        assertEquals("utm_source=ads&utm_medium=cpc&utm_campaign=x&cn1_invite=abc", stored);
        assertFalse(stored.contains("gclid"));
    }

    @FormTest
    void aStaleAnswerLeavesANewerWaiterWaiting() {
        SharedInstallReferrer.clear();
        Source s = new Source();
        Answer old = new Answer();
        SharedInstallReferrer.request(s, old);
        SharedInstallReferrer.clear();
        Answer fresh = new Answer();
        SharedInstallReferrer.request(s, fresh);
        s.answerOldest("utm_source=before_reset", 0L);
        assertNull(fresh.raw, "the stale answer is not delivered");
        s.answer("utm_source=after_reset", 0L);
        assertEquals("utm_source=after_reset", fresh.raw, "the newer exchange answers its waiter");
    }

    @FormTest
    void anEncodedKeyIsKeptAsTheDimensionsParserReadsIt() {
        assertEquals("utm%5Fsource=ads&utm_medium=cpc",
                SharedInstallReferrer.reduce("utm%5Fsource=ads&gclid=x&utm_medium=cpc"));
    }

    @FormTest
    void anAcknowledgedInviteKeepsTheCampaignUntilAnalyticsRecordsIt() {
        SharedInstallReferrer.clear();
        Source s = new Source();
        SharedInstallReferrer.request(s, new Answer());
        s.answer("utm_source=ads&cn1_invite=abc", 0L);
        SharedInstallReferrer.invitesDone();
        assertEquals("utm_source=ads", SharedInstallReferrer.cached(), "the invite pair goes, the campaign stays");
        Preferences.set(InstallSourceDimensions.PREF_RECORDED, true);
        SharedInstallReferrer.releaseIfDone();
        assertNull(SharedInstallReferrer.cached(), "released once analytics has recorded it");
    }
}
