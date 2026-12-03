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
/// com.codenameone.natives AARs, so Gradle must never ask Maven Central for
/// them: a throttled Central (429) is an error Gradle does not fall through, and
/// a nightly Android build of an AI sample failed on it. Central is listed ahead
/// of this block elsewhere, so only exclusiveContent protects the group.
class NativesRepositoryOrderTest {
    private static final String URL = "https://repo.codenameone.com/maven2";

    @Test
    void theNativesGroupIsExclusiveToItsRepository() {
        String block = AndroidGradleBuilder.defaultRepositories(true, URL, 8);
        assertTrue(block.startsWith("      exclusiveContent {\n"
                + "        forRepository { maven { url '" + URL + "' } }\n"
                + "        filter { includeGroup 'com.codenameone.natives' }\n"
                + "      }\n"), block);
        assertTrue(block.endsWith("      google()\n     mavenLocal()\n      mavenCentral()\n"), block);
    }

    @Test
    void gradleBeforeSevenGetsThePlainRepository() {
        String block = AndroidGradleBuilder.defaultRepositories(true, URL, 6);
        assertTrue(block.startsWith("      maven { url '" + URL + "' }\n"), block);
    }

    @Test
    void projectsWithoutNativesResolveAsBefore() {
        assertEquals("      google()\n     mavenLocal()\n      mavenCentral()\n",
                AndroidGradleBuilder.defaultRepositories(false, URL, 8));
    }
}
