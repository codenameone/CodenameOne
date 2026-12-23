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
package com.codename1.builders;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

/// The generated registration of the Play Install Referrer source: one shared
/// instance for Invites and for the analytics install source.
class AndroidInstallReferrerRegistrationTest {
    @Test
    void neitherFeatureRegistersNothing() {
        assertEquals("", AndroidGradleBuilder.installReferrerRegistration(false, false));
    }

    @Test
    void analyticsAloneRecordsTheInstallSourceAfterStart() {
        String s = AndroidGradleBuilder.installReferrerRegistration(false, true);
        assertTrue(s.contains("new com.codename1.impl.android.referrer.AndroidInstallReferrer()"), s);
        assertTrue(s.contains("callSerially"), s);
        assertTrue(s.contains("InstallSource.recordFrom(cn1Referrer)"), s);
        assertFalse(s.contains("Invites"), s);
    }

    @Test
    void bothShareOneSource() {
        String s = AndroidGradleBuilder.installReferrerRegistration(true, true);
        assertTrue(s.indexOf("new com.codename1.impl.android.referrer.AndroidInstallReferrer()") >= 0, s);
        assertEquals(s.indexOf("new com.codename1"), s.lastIndexOf("new com.codename1"), s);
        assertTrue(s.contains("Invites.registerInstallReferrerSource(cn1Referrer)"), s);
        assertTrue(s.contains("InstallSource.recordFrom(cn1Referrer)"), s);
    }
}
