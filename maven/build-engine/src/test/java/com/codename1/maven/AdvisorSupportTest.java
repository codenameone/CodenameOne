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
    void onlySourcesTheAdvisorWouldMissAreNamed() throws Exception {
        List<String> roots = new java.util.ArrayList<String>();
        for (String r : new String[] {"src/main/java", "src/shared/java", "target/generated-sources/x"}) {
            File f = new File(dir.toFile(), r);
            assertTrue(f.mkdirs());
            roots.add(f.getPath());
        }
        roots.add(new File(dir.toFile(), "src/none").getPath());
        List<String> args = args(options());
        AdvisorSupport.sources(args, dir.toFile(), roots, new File(dir.toFile(), "target"));
        assertEquals(new File(dir.toFile(), "src/shared/java").getAbsolutePath(), args.get(args.indexOf("--sources") + 1));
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

    /// A tool that answers how much it was given, or ends without reading any of it.
    public static final class Echo {
        private Echo() {
        }

        public static void main(String[] args) throws IOException {
            int n = 0;
            if (args.length == 0) {
                while (System.in.read() >= 0) {
                    n++;
                }
            }
            System.out.println("read " + n);
        }
    }

    private static List<String> drain(String input, String... args) throws Exception {
        List<String> command = new java.util.ArrayList<String>(java.util.Arrays.asList(
                new File(System.getProperty("java.home"), "bin/java").getPath(), "-cp",
                new File(Echo.class.getProtectionDomain().getCodeSource().getLocation().toURI()).getPath(),
                Echo.class.getName()));
        command.addAll(java.util.Arrays.asList(args));
        List<String> lines = new java.util.ArrayList<String>();
        assertEquals(0, UiDiffSupport.drain(new ProcessBuilder(command).redirectErrorStream(true), input, lines::add));
        return lines;
    }

    @Test
    void aToolGetsAllOfItsInputOrNone() throws Exception {
        char[] big = new char[2000000];
        java.util.Arrays.fill(big, 'x');
        assertTrue(drain(new String(big)).contains("read 2000000"));
        // Little enough to wait in the buffer until the stream is closed.
        assertTrue(drain("few", "leave").contains("read 0"));
        assertTrue(drain(new String(big), "leave").contains("read 0"), "a tool that does not read still ends the wait");
    }

    @Test
    void aBindingIsOneLineForEachArgument() {
        String binding = AdvisorSupport.binding(java.util.Arrays.asList("C:\\new", "a\nb\rc"));
        assertEquals("# Codename One App Advisor binding\narg=C:\\\\new\narg=a\\nb\\rc\n", binding);
    }

    @Test
    void theRuntimeOfAPythonApplicationIsReviewed() {
        assertTrue(AdvisorSupport.isMerged("com.codenameone", "codenameone-python-runtime"));
        assertFalse(AdvisorSupport.isMerged("com.codenameone", "codenameone-core"));
        assertFalse(AdvisorSupport.isMerged("com.codenameone", "java-runtime"));
    }
}
