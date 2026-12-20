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

import com.codename1.io.Log;
import com.codename1.io.Preferences;
import com.codename1.ui.Display;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/// The one reader of the store's install referrer, shared by [Invites] and by
/// [InstallSource] (the install-source dimensions every Codename One analytics
/// app records).
///
/// The Android source answers a given exchange once, and a second concurrent
/// read supersedes the first: two consumers asking the source directly would
/// make one of them lose its answer. So both ask here. The first answer is
/// kept in [Preferences] and every later request -- this launch or the next
/// -- is answered from that copy without binding the store service again.
/// Requests made while a read is in flight still reach the source (which
/// supersedes the older exchange), and whichever answer arrives goes to every
/// request waiting at that moment.
///
/// The copy is dropped by [#clear()] when Invites tells the source to burn its
/// one-shot flag (the code is durable) or forgets the install (a reset), so a
/// cached referrer can never restore an attribution an erasure removed. Only a
/// referrer that carries something is kept; "no referrer" is answered once and
/// left to the source, which records that itself.
///
/// Every method runs on the EDT, and answers are marshalled there.
final class SharedInstallReferrer {
    static final String PREF_RAW = "cn1$installReferrer$raw";
    static final String PREF_CLICK = "cn1$installReferrer$click";
    static final String PREF_BEGIN = "cn1$installReferrer$begin";

    // The requests waiting for the read in flight; every answer drains it.
    private static final List<InstallReferrerCallback> WAITING = new ArrayList<InstallReferrerCallback>();

    private SharedInstallReferrer() {
    }

    /// True when a referrer is cached or the source can still be asked.
    static boolean isSupported(InstallReferrerSource source) {
        if (cached() != null || !WAITING.isEmpty()) {
            return true;
        }
        if (source == null) {
            return false;
        }
        try {
            return source.isSupported();
        } catch (Throwable t) {
            Log.e(t);
            return false;
        }
    }

    /// Answers `callback` from the cache, by joining the read in flight, or by
    /// starting one. Throws what the source throws when it is asked.
    static void request(InstallReferrerSource source, InstallReferrerCallback callback) {
        String raw = cached();
        if (raw != null) {
            callback.onReferrer(raw, Preferences.get(PREF_CLICK, 0L), Preferences.get(PREF_BEGIN, 0L));
            return;
        }
        // Every request still goes to the source. The Android source supersedes
        // an older exchange with a newer one, which is how a retry recovers from
        // a bind that never answered; joining the hung read instead would leave
        // every later retry in this process waiting on it. Whichever exchange
        // answers, every waiter gets that one answer.
        WAITING.add(callback);
        try {
            source.requestReferrer(new InstallReferrerCallback() {
                @Override
                public void onReferrer(final String rawReferrer, final long clickSeconds,
                        final long beginSeconds) {
                    onEdt(new Runnable() {
                        @Override
                        public void run() {
                            if (rawReferrer != null && rawReferrer.length() > 0) {
                                Map<String, Object> m = new HashMap<String, Object>();
                                m.put(PREF_RAW, rawReferrer);
                                m.put(PREF_CLICK, Long.valueOf(clickSeconds));
                                m.put(PREF_BEGIN, Long.valueOf(beginSeconds));
                                Preferences.set(m);
                            }
                            for (InstallReferrerCallback c : drain()) {
                                try {
                                    c.onReferrer(rawReferrer, clickSeconds, beginSeconds);
                                } catch (Throwable t) {
                                    Log.e(t);
                                }
                            }
                        }
                    });
                }

                @Override
                public void onUnavailable(final String reason) {
                    onEdt(new Runnable() {
                        @Override
                        public void run() {
                            for (InstallReferrerCallback c : drain()) {
                                try {
                                    c.onUnavailable(reason);
                                } catch (Throwable t) {
                                    Log.e(t);
                                }
                            }
                        }
                    });
                }
            });
        } catch (RuntimeException e) {
            WAITING.remove(callback);
            throw e;
        }
    }

    /// Forgets the requests waiting on a read, when the source is replaced.
    static void resetWaiting() {
        WAITING.clear();
    }

    /// Drops the cached referrer. Called when the source's one-shot flag is
    /// burnt or the install is forgotten.
    static void clear() {
        Preferences.delete(PREF_RAW);
        Preferences.delete(PREF_CLICK);
        Preferences.delete(PREF_BEGIN);
    }

    static String cached() {
        String raw = Preferences.get(PREF_RAW, (String) null);
        return raw == null || raw.length() == 0 ? null : raw;
    }

    // Every request waiting now, once: the source promises a single answer per
    // exchange, and a superseded exchange that answers anyway finds no one.
    private static List<InstallReferrerCallback> drain() {
        List<InstallReferrerCallback> out = new ArrayList<InstallReferrerCallback>(WAITING);
        WAITING.clear();
        return out;
    }

    private static void onEdt(Runnable r) {
        Display d = Display.getInstance();
        if (d == null || d.isEdt()) {
            r.run();
        } else {
            d.callSerially(r);
        }
    }
}
