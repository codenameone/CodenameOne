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
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

/// The Codename One natives repository is the only home of the
/// com.codenameone.natives AARs, so it must be asked before Maven Central: a
/// throttled Central (429) is an error Gradle does not fall through, and a
/// nightly Android build of an AI sample failed on it.
class NativesRepositoryOrderTest {
    private static final String URL = "https://repo.codenameone.com/maven2";

    @Test
    void nativesRepositoryComesBeforeCentralAndOnlyServesItsGroup() {
        String block = AndroidGradleBuilder.defaultRepositories(true, URL, 8);
        int natives = block.indexOf(URL);
        assertTrue(natives >= 0, block);
        assertTrue(natives < block.indexOf("mavenCentral()"), block);
        assertTrue(natives < block.indexOf("google()"), block);
        assertTrue(block.indexOf("includeGroup 'com.codenameone.natives'") > natives, block);
    }

    @Test
    void oldGradleGetsThePlainRepositoryWithoutAContentFilter() {
        String block = AndroidGradleBuilder.defaultRepositories(true, URL, 5);
        assertTrue(block.startsWith("      maven { url '" + URL + "' }\n"), block);
    }

    @Test
    void projectsWithoutNativesResolveAsBefore() {
        assertEquals("      google()\n     mavenLocal()\n      mavenCentral()\n",
                AndroidGradleBuilder.defaultRepositories(false, URL, 8));
    }
}
