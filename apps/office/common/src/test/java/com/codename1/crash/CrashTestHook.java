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

/// Reaches `CrashProtection`'s package-private test hooks from the office tests, which point
/// uploads at a local fake: no office test may ever reach the real crash endpoint.
public final class CrashTestHook {
    /// The prefix crash records are stored under.
    public static final String STORAGE_PREFIX = CrashProtection.STORAGE_PREFIX;

    /// Where uploads go in every test JVM: the discard port of the loopback address.
    public static final String BLOCKED = "http://127.0.0.1:9/office-tests-never-upload";

    private CrashTestHook() {
    }

    /// Points uploads at a URL.
    ///
    /// #### Parameters
    ///
    /// - `url`: the fake endpoint
    public static void endpoint(String url) {
        if (url == null || url.startsWith(CrashProtection.DEFAULT_ENDPOINT)) {
            throw new IllegalArgumentException("A test may never point uploads at the real crash endpoint");
        }
        CrashProtection.setEndpointForTesting(url);
    }

    /// Points uploads at a port nothing listens on, so an upload a test enables fails
    /// locally instead of reaching the network. [CrashUploadGuard] calls it before any
    /// test of the JVM runs.
    public static void blockUploads() {
        CrashProtection.setEndpointForTesting(BLOCKED);
    }

    /// The URL an upload would be sent to now.
    ///
    /// #### Returns
    ///
    /// the endpoint uploads are posted to
    public static String currentEndpoint() {
        // read, not called: the field is private and core has no getter for it
        try {
            java.lang.reflect.Field f = CrashProtection.class.getDeclaredField("endpoint");
            f.setAccessible(true);
            return (String) f.get(null);
        } catch (ReflectiveOperationException e) {
            throw new IllegalStateException("CrashProtection no longer keeps its endpoint in a field", e);
        }
    }

    /// Whether `url` is the real, production crash endpoint.
    ///
    /// #### Parameters
    ///
    /// - `url`: an endpoint
    ///
    /// #### Returns
    ///
    /// true for the production endpoint
    public static boolean isReal(String url) {
        return url != null && url.startsWith(CrashProtection.DEFAULT_ENDPOINT);
    }
}
