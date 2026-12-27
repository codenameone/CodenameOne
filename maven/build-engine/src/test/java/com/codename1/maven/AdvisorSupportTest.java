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
package com.codename1.maven;

import com.codename1.build.BuildFailureException;

import java.io.File;
import java.io.IOException;
import java.nio.file.Path;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class AdvisorSupportTest {
    @TempDir
    Path dir;

    private List<String> args(Map<String, String> settings, String... options) throws BuildFailureException {
        return AdvisorSupport.project(dir.toFile(), Collections.singletonList(new File(dir.toFile(), "classes")),
                Collections.<File>emptyList(), settings, options(options), dir.toFile());
    }

    private static Map<String, String> options(String... options) {
        Map<String, String> o = new HashMap<String, String>();
        for (int i = 0; i < options.length; i += 2) {
            o.put(options[i], options[i + 1]);
        }
        return o;
    }

    @Test
    void onlyTheSettingsOfTheApplicationArePassedOn() throws Exception {
        Map<String, String> settings = new HashMap<String, String>();
        settings.put("codename1.arg.ios.newStorageLocation", "true");
        settings.put("maven.repo.local", "elsewhere");
        List<String> args = args(settings);
        assertTrue(args.contains("codename1.arg.ios.newStorageLocation=true"), args.toString());
        assertFalse(args.toString().contains("elsewhere"), args.toString());
    }

    @Test
    void aFlagWithoutAValueMeansYes() throws Exception {
        assertTrue(args(options(), "network", "").contains("--network"));
        assertFalse(args(options(), "network", "false").contains("--network"));
        assertThrows(BuildFailureException.class, () -> args(options(), "network", "yes"));
        assertTrue(AdvisorSupport.isHeadless("", options()));
        assertFalse(AdvisorSupport.isHeadless(null, options("network", "true")));
        assertTrue(AdvisorSupport.isHeadless(null, options("failOn", "warning")));
    }

    @Test
    void addressesKeepTheirCommasAndNeedTheNetwork() throws Exception {
        List<String> args = args(options(), "network", "true", "urls", "https://a.com/x,y,https://b.com/?c=1&d=2");
        assertTrue(args.contains("https://a.com/x,y"), args.toString());
        assertTrue(args.contains("https://b.com/?c=1&d=2"), args.toString());
        assertThrows(BuildFailureException.class, () -> args(options(), "urls", "https://a.com/"));
    }

    @Test
    void aFileThatIsNotThereStopsTheBuildAndNotTheWindow() throws IOException {
        BuildFailureException e = assertThrows(BuildFailureException.class, () -> args(options(), "policy", "gone.md"));
        assertTrue(e.getMessage().contains("advisor.policy"), e.getMessage());
    }

    @Test
    void aBindingIsOneLineForEachArgument() {
        String binding = AdvisorSupport.binding(java.util.Arrays.asList("C:\\new", "a\nb\rc"));
        assertEquals("# Codename One App Advisor binding\narg=C:\\\\new\narg=a\\nb\\rc\n", binding);
    }
}
