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
package com.codename1.impl.javase;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * The addresses a simulator browser window hands to its load listeners although
 * a web view cannot load them: OAuth redirects to an app's own scheme.
 */
public class AbstractBrowserWindowSETest {

    @Test
    public void anAppsRedirectIsAnAppAddress() {
        assertTrue(AbstractBrowserWindowSE.isAppSchemeUrl("com.example.app:/oauth2redirect?code=abc&state=xyz"));
        assertTrue(AbstractBrowserWindowSE.isAppSchemeUrl("ca.weblite.xataworks.mobile:/oauth2redirect?code=1"));
        assertTrue(AbstractBrowserWindowSE.isAppSchemeUrl("myapp://callback"));
        assertTrue(AbstractBrowserWindowSE.isAppSchemeUrl("my-app+x.y:/cb"));
    }

    @Test
    public void webAddressesAreNot() {
        assertFalse(AbstractBrowserWindowSE.isAppSchemeUrl("https://accounts.example.com/connect"));
        assertFalse(AbstractBrowserWindowSE.isAppSchemeUrl("HTTP://example.com/"));
        assertFalse(AbstractBrowserWindowSE.isAppSchemeUrl("file:/tmp/page.html"));
        assertFalse(AbstractBrowserWindowSE.isAppSchemeUrl("about:blank"));
        assertFalse(AbstractBrowserWindowSE.isAppSchemeUrl("data:text/html,hi"));
        assertFalse(AbstractBrowserWindowSE.isAppSchemeUrl("blob:https://example.com/1"));
        assertFalse(AbstractBrowserWindowSE.isAppSchemeUrl("jar:file:/a.jar!/x.html"));
        assertFalse(AbstractBrowserWindowSE.isAppSchemeUrl("javascript:void(0)"));
    }

    @Test
    public void onlySchemesTheJdkDoesNotHandleGetTheAppHandler() {
        assertTrue(AbstractBrowserWindowSE.isUnhandledAppScheme("ca.weblite.xataworks.mobile"));
        assertTrue(AbstractBrowserWindowSE.isUnhandledAppScheme("myapp"));
        assertFalse(AbstractBrowserWindowSE.isUnhandledAppScheme("http"));
        assertFalse(AbstractBrowserWindowSE.isUnhandledAppScheme("https"));
        assertFalse(AbstractBrowserWindowSE.isUnhandledAppScheme("file"));
        assertFalse(AbstractBrowserWindowSE.isUnhandledAppScheme("jar"));
        assertFalse(AbstractBrowserWindowSE.isUnhandledAppScheme("ftp"));
        assertFalse(AbstractBrowserWindowSE.isUnhandledAppScheme("mailto"));
        assertFalse(AbstractBrowserWindowSE.isUnhandledAppScheme(null));
    }

    @Test
    public void notAnAddressIsNot() {
        assertFalse(AbstractBrowserWindowSE.isAppSchemeUrl(null));
        assertFalse(AbstractBrowserWindowSE.isAppSchemeUrl(""));
        assertFalse(AbstractBrowserWindowSE.isAppSchemeUrl("/relative/path"));
        assertFalse(AbstractBrowserWindowSE.isAppSchemeUrl(":nothing"));
        assertFalse(AbstractBrowserWindowSE.isAppSchemeUrl("1app:/cb"));
        assertFalse(AbstractBrowserWindowSE.isAppSchemeUrl("a b:/cb"));
    }
}
