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
package com.codename1.python.runtime;

import static org.junit.jupiter.api.Assertions.assertEquals;

import org.junit.jupiter.api.Test;

/// Python's working directory starts in the application's home, and has to be
/// a rooted path there: `os.path.abspath` puts a relative name under it, and
/// the file system hands the result to the port as `file://` plus the path.
/// The home URLs below are the ports' own, each with the native path the port
/// reads it as.
class Cn1FileSystemHomeTest {

    @Test
    void theSimulatorsHomeAliasIsTheDirectoryItNames() {
        // JavaSEPort.getAppHomePath with the file system not exposed. It once
        // gave "home", and a relative name opened at /home on the host.
        assertEquals("/Users/me/.cn1-app",
                Cn1FileSystem.homeOf("file://home/", "/Users/me/.cn1-app/"));
        assertEquals("/C:/Users/me/.cn1-app",
                Cn1FileSystem.homeOf("file://home/", "C:/Users/me\\.cn1-app\\"));
    }

    @Test
    void aDesktopApplicationsOneSlashUrlIsTheDirectoryItNames() {
        // JavaSEPort.getAppHomePath with the file system exposed: a File's URI,
        // which has one slash. It was kept whole, "file:" and all.
        assertEquals("/Users/me/.app",
                Cn1FileSystem.homeOf("file:/Users/me/.app/", "/Users/me/.app/"));
        assertEquals("/C:/Users/me/.app",
                Cn1FileSystem.homeOf("file:/C:/Users/me/.app/", "C:/Users/me/.app/"));
    }

    @Test
    void aWindowsDriveUrlIsRooted() {
        // The native Windows port's "file://" + "C:/...".
        assertEquals("/C:/Users/me/AppData/app",
                Cn1FileSystem.homeOf("file://C:/Users/me/AppData/app/", "C:/Users/me/AppData/app/"));
    }

    @Test
    void aHomeThatStripsToARootedPathIsUnchanged() {
        // iOS, Android and Linux, whose URLs carry three slashes, and the
        // JavaScript port's root. The native path is not consulted.
        assertEquals("/var/mobile/Containers/Data/Application/X/Documents",
                Cn1FileSystem.homeOf("file:///var/mobile/Containers/Data/Application/X/Documents/", "ignored"));
        assertEquals("/data/user/0/com.example/files",
                Cn1FileSystem.homeOf("file:///data/user/0/com.example/files/", "ignored"));
        assertEquals("/", Cn1FileSystem.homeOf("file:///", "ignored"));
    }
}
