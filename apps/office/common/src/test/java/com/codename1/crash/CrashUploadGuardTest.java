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
package com.codename1.crash;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;

/// The JVM-wide guard: before any test sets anything, an upload is already pointed
/// away from the production crash endpoint, and nothing can point it back.
public class CrashUploadGuardTest {
    @Test
    public void noTestJvmUploadsToTheRealEndpoint() {
        String now = CrashTestHook.currentEndpoint();
        assertFalse(CrashTestHook.isReal(now), "uploads in a test JVM go to " + now);
    }

    @Test
    public void theRealEndpointCannotBeSetFromATest() {
        assertThrows(IllegalArgumentException.class,
                () -> CrashTestHook.endpoint(CrashProtection.DEFAULT_ENDPOINT));
        assertFalse(CrashTestHook.isReal(CrashTestHook.currentEndpoint()));
    }

    @Test
    public void theGuardBlocksUploads() {
        new CrashUploadGuard().launcherSessionOpened(null);
        assertEquals(CrashTestHook.BLOCKED, CrashTestHook.currentEndpoint());
    }
}
