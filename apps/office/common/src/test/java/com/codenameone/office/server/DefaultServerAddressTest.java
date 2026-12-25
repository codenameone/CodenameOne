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

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/// The address the app connects to by itself, as an Android emulator has to reach it.
public class DefaultServerAddressTest {
    /// localhost on Android is the phone, which runs no server; the computer an emulator runs
    /// on is 10.0.2.2 from inside it.
    @Test
    public void localhostOnAndroidIsTheEmulatorsHost() {
        assertEquals("http://10.0.2.2:8080", OfficeServer.onAndroid("http://localhost:8080"));
        assertEquals("http://10.0.2.2:9/x", OfficeServer.onAndroid("http://127.0.0.1:9/x"));
        assertEquals("https://qc.codenameone.com", OfficeServer.onAndroid("https://qc.codenameone.com"));
    }

    /// In a browser the page the server served is already on that server, so Connect to Server
    /// is not offered there; a page from anywhere else, or a server on another host, still is.
    @Test
    public void aPageIsServedByTheServerAtItsOrigin() {
        assertTrue(OfficeServer.servedFrom("http://localhost:8090", "http://localhost:8090"));
        assertTrue(OfficeServer.servedFrom("http://localhost:8090", "http://localhost:8090/"));
        assertTrue(OfficeServer.servedFrom("https://Office.Example.com/api", "https://office.example.com"));
        assertFalse(OfficeServer.servedFrom("http://localhost:8090", "http://localhost:8080"));
        assertFalse(OfficeServer.servedFrom("http://localhost:80901", "http://localhost:8090"),
                "a longer port is another server");
        assertFalse(OfficeServer.servedFrom("https://office.example.com", "https://example.com"));
        assertFalse(OfficeServer.servedFrom(null, "http://localhost:8090"), "no server connected");
        assertFalse(OfficeServer.servedFrom("http://localhost:8090", null), "not a page");
        assertFalse(OfficeServer.servedFrom("http://localhost:8090", "file://"), "a page from no server");
    }

    // the app no longer allows plain http on Android: a typed http:// address said only "could
    // not reach", with nothing about why
    @Test
    public void aPhoneExplainsWhyItWillNotUsePlainHttp() {
        String why = OfficeServer.plainHttpRefused("http://office.example.org", "and");
        assertTrue(why != null && why.contains("https://"), String.valueOf(why));
        assertNotNull(OfficeServer.plainHttpRefused("http://office.example.org:8080", "ios"));
        assertNotNull(OfficeServer.plainHttpRefused("http://localhost.example.org", "and"), "not the device");
        assertNull(OfficeServer.plainHttpRefused("https://office.example.org", "and"));
        assertNull(OfficeServer.plainHttpRefused("http://localhost:8080", "ios"), "development");
        assertNull(OfficeServer.plainHttpRefused("http://10.0.2.2:8080", "and"), "the emulator's host");
        assertNull(OfficeServer.plainHttpRefused("http://office.example.org", "mac"), "a desktop decides");
        assertNull(OfficeServer.plainHttpRefused("http://office.example.org", "HTML5"), "a browser decides");
    }

    @Test
    public void aPageOnPlainHttpSaysItCannotKeepASignIn() {
        String why = OfficeServer.insecurePageRefused("http://office.example.org:8080");
        assertNotNull(why);
        assertTrue(why.indexOf("https://") >= 0, why);
        assertNull(OfficeServer.insecurePageRefused("https://office.example.org"));
        assertNull(OfficeServer.insecurePageRefused("http://localhost:8080"), "this computer");
        assertNull(OfficeServer.insecurePageRefused("http://127.0.0.1:8080"), "this computer");
        assertNull(OfficeServer.insecurePageRefused(null), "not a page");
    }

    @Test
    public void aSignInRunsInTheBrowserOnlyOnTheServersOwnOrigin() {
        assertTrue(OfficeServer.sameOrigin("http://localhost:8080", "http://localhost:8080"));
        assertTrue(OfficeServer.sameOrigin("https://office.example.com/api", "https://Office.Example.com/"));
        assertFalse(OfficeServer.sameOrigin("http://localhost:8080", "http://localhost:8095"));
        assertFalse(OfficeServer.sameOrigin("https://office.example.com", "http://office.example.com"));
        assertFalse(OfficeServer.sameOrigin(null, "http://localhost:8080"));
        assertFalse(OfficeServer.sameOrigin("http://localhost:8080", null));
    }
}
