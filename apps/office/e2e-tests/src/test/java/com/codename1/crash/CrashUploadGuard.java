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

import org.junit.platform.launcher.LauncherSession;
import org.junit.platform.launcher.LauncherSessionListener;

/// Keeps the end-to-end test JVM away from the real crash endpoint: the JUnit platform
/// loads it through `META-INF/services` when the launcher session opens, before any
/// test runs, and an upload anything turns on then goes to a closed loopback port.
/// The same guard as the common module's, which this module's tests cannot see.
public final class CrashUploadGuard implements LauncherSessionListener {
    /// Where uploads go in this JVM.
    public static final String BLOCKED = "http://127.0.0.1:9/office-tests-never-upload";

    @Override
    public void launcherSessionOpened(LauncherSession session) {
        CrashProtection.setEndpointForTesting(BLOCKED);
    }
}
