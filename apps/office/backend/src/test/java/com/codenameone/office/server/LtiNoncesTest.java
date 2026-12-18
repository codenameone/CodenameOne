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
package com.codenameone.office.server;


import com.codenameone.office.server.workflow.LtiNonces;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/// A launch token is accepted once.
class LtiNoncesTest {
    @Test
    void aNonceOpensOneLaunchPerPlatformUntilItsTokenExpires() {
        LtiNonces nonces = new LtiNonces();
        Long exp = Long.valueOf(1300L);
        assertTrue(nonces.firstUse("https://lms.example", "n-1", exp, 1000L));
        assertFalse(nonces.firstUse("https://lms.example", "n-1", exp, 1001L), "a replay");
        assertTrue(nonces.firstUse("https://other.example", "n-1", exp, 1001L), "another platform's");
        assertTrue(nonces.firstUse("https://lms.example", "n-2", exp, 1001L));
        // a token with no nonce cannot be told from its replay
        assertFalse(nonces.firstUse("https://lms.example", null, exp, 1001L));
        assertFalse(nonces.firstUse("https://lms.example", "", exp, 1001L));
        // once the token has expired the signature check refuses it, so it is forgotten
        assertTrue(nonces.firstUse("https://lms.example", "n-1", Long.valueOf(2300L), 2000L));
        // no expiry stated: still remembered
        assertTrue(nonces.firstUse("https://lms.example", "n-3", null, 2000L));
        assertFalse(nonces.firstUse("https://lms.example", "n-3", null, 2001L));
    }

    @Test
    void aTokenGoodForLongerThanANonceIsKeptIsRefused() {
        LtiNonces nonces = new LtiNonces();
        // it could be used again once its nonce was forgotten
        assertFalse(nonces.firstUse("iss", "far", Long.valueOf(Long.MAX_VALUE), 1000L));
        assertFalse(nonces.firstUse("iss", "far", Long.valueOf(1000L + 86400L + 1L), 1000L));
        assertTrue(nonces.firstUse("iss", "day", Long.valueOf(1000L + 86400L), 1000L));
    }

    /// The token check accepts a token for a minute past its expiry, for clocks that
    /// disagree. The nonce has to be remembered at least that long.
    @Test
    void aNonceOutlivesItsTokenByTheClockSkewTheLaunchAllows() {
        LtiNonces nonces = new LtiNonces();
        assertTrue(nonces.firstUse("iss", "n", Long.valueOf(1300L), 1000L));
        assertFalse(nonces.firstUse("iss", "n", Long.valueOf(1300L), 1301L), "replayed a second after expiry");
        assertFalse(nonces.firstUse("iss", "n", Long.valueOf(1300L), 1360L), "replayed at the edge of the skew");
    }
}
