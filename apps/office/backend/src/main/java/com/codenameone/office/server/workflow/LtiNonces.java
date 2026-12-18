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
package com.codenameone.office.server.workflow;

import com.codename1.backend.Transactions;
import com.codenameone.office.server.Ids;

import java.io.IOException;
import java.util.HashMap;
import java.util.Iterator;
import java.util.Map;

/// The launch nonces already used, so a launch token is accepted once.
///
/// A launch arrives as an `id_token` the platform signed, posted through the
/// learner's browser. The signature says who it was issued for, not who is
/// presenting it: without this, a token seen in a proxy log or a browser history
/// could be posted again inside another Office session until it expires, and that
/// session's submissions would go to the platform under the token's learner. LTI
/// 1.3 requires the tool to refuse a nonce it has seen; this is that check.
///
/// A used nonce is a row in the database, keyed by a digest of the platform and the
/// nonce, so it is refused after a restart and by every server instance that shares
/// the database: the second insert of one key fails whichever instance tries it. The
/// map in memory answers the common case without a query and is all there is when no
/// repository was given.
public final class LtiNonces {
    /// How long a nonce is kept when its token states no usable expiry, in seconds.
    static final long DEFAULT_SECONDS = 3600L;
    /// How long past its expiry a nonce is remembered: twice the clock skew the token
    /// check allows.
    static final long SKEW_SECONDS = 120L;

    /// The longest a nonce is kept, in seconds.
    static final long MAX_SECONDS = 86400L;

    /// How many live nonces are kept before launches are refused.
    static final int MAX_KEPT = 200000;

    private static final long SWEEP_SECONDS = 60L;

    private long swept;

    private final Map<String, Long> used = new HashMap<String, Long>();

    private final LtiUsedNonceRepository stored;

    /// Nonces kept in memory only, for one process.
    public LtiNonces() {
        this(null);
    }

    /// Nonces kept in the database.
    ///
    /// #### Parameters
    ///
    /// - `stored`: where used nonces are kept, or null for memory only
    public LtiNonces(LtiUsedNonceRepository stored) {
        this.stored = stored;
    }

    /// Records the nonce, and says whether this is its first use.
    ///
    /// #### Parameters
    ///
    /// - `issuer`: the platform that issued the token
    /// - `nonce`: the token's `nonce` claim; a missing or empty one is never a first use
    /// - `expires`: the token's `exp` in epoch seconds, or null
    /// - `now`: the time in epoch seconds
    public synchronized boolean firstUse(String issuer, String nonce, Long expires, long now) {
        if (nonce == null || nonce.length() == 0) {
            return false;
        }
        // swept once a minute, not on every launch, and whenever the cache is full
        if (now - swept >= SWEEP_SECONDS || used.size() >= MAX_KEPT) {
            swept = now;
            if (stored != null) {
                stored.deleteByExpiresLessThan(now);
            }
            for (Iterator<Map.Entry<String, Long>> it = used.entrySet().iterator(); it.hasNext();) {
                if (it.next().getValue().longValue() <= now) {
                    it.remove();
                }
            }
        }
        String key = issuer + '\n' + nonce;
        Long seen = used.get(key);
        if (seen != null && seen.longValue() > now) {
            return false;
        }
        // full of nonces that are all still live: refusing a launch is the safe answer,
        // forgetting one would let it be used twice
        if (seen == null && used.size() >= MAX_KEPT) {
            return false;
        }
        // never kept past a day, whatever the token claims: its expiry is the platform's
        // to state, and the launch itself refuses a token that has expired
        if (expires != null && expires.longValue() > now + MAX_SECONDS) {
            // a token good for longer than a nonce is remembered could be used again
            // once it was forgotten
            return false;
        }
        // remembered past the expiry by more than the clock skew the token check allows,
        // or the token would still be accepted after its nonce was forgotten
        long until = expires != null && expires.longValue() > now
                ? expires.longValue() + SKEW_SECONDS : now + DEFAULT_SECONDS;
        if (stored != null && !store(key, until, now)) {
            return false;
        }
        used.put(key, Long.valueOf(until));
        if (stored != null && Transactions.isActive()) {
            // a launch that fails after this rolls the stored nonce back; this instance
            // must forget it too, or the platform's retry of that launch is a replay here
            final String rolledBack = key;
            Transactions.registerSynchronization(new Transactions.Synchronization() {
                @Override
                public void afterCompletion(Transactions.Outcome outcome) {
                    if (outcome == Transactions.Outcome.ROLLED_BACK) {
                        forget(rolledBack);
                    }
                }
            });
        }
        return true;
    }

    private synchronized void forget(String key) {
        used.remove(key);
    }

    // false when the nonce is already there: used before a restart, or on another instance
    private boolean store(String key, long until, long now) {
        String id;
        try {
            id = Ids.sha256(key);
        } catch (IOException e) {
            return false;
        }
        LtiUsedNonce seen = stored.findById(id);
        if (seen != null && seen.getExpires() > now) {
            return false;
        }
        LtiUsedNonce row = new LtiUsedNonce();
        row.setId(id);
        row.setExpires(until);
        try {
            if (seen == null) {
                stored.insert(row);
            } else {
                stored.save(row);
            }
        } catch (RuntimeException raced) {
            // another instance stored the same nonce between the read and the insert
            return false;
        }
        return true;
    }
}
