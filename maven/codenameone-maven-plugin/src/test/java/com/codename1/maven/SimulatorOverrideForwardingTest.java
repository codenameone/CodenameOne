/*
 * Copyright (c) 2012, Codename One and/or its affiliates. All rights reserved.
 * DO NOT ALTER OR REMOVE COPYRIGHT NOTICES OR THIS FILE HEADER.
 *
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

import org.junit.Test;

import java.util.Properties;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

/**
 * A build hint or an entry point overridden on the command line has to survive
 * both hops before it reaches the running simulator: {@code cn1:run} spawns a
 * nested Maven build, and that build forks the simulator JVM.
 *
 * <p>Neither hop carried anything, so {@code -Dcodename1.arg.desktop.titleBar}
 * was accepted, printed in the build's own property dump, and then silently
 * ignored -- while the identical command line changed a device build. The
 * simulator even has a guard for it, publishing an annotated hint only where no
 * system property claims the key; nothing ever set one, so the guard was
 * inert.</p>
 */
public class SimulatorOverrideForwardingTest {

    /** Hop one: cn1:run to the nested build. */
    @Test
    public void theNestedBuildInheritsTheCodenameOneCommandLine() {
        Properties user = new Properties();
        user.setProperty("codename1.arg.desktop.titleBar", "NATIVE");
        user.setProperty("codename1.mainName", "OverriddenApp");
        user.setProperty("unrelated.property", "no");

        Properties nested = AbstractCN1Mojo.nestedBuildProperties(user);
        assertEquals("NATIVE", nested.getProperty("codename1.arg.desktop.titleBar"));
        assertEquals("OverriddenApp", nested.getProperty("codename1.mainName"));
        // Only the codename1 namespace, the same rule the hint overlay applies.
        assertNull(nested.getProperty("unrelated.property"));
        assertEquals("javase", nested.getProperty("codename1.platform"));
    }

    /**
     * A command line that pins Codename One's version pins the nested build's too.
     * Without it, {@code mvn cn1:run -Dcn1.version=8.0-SNAPSHOT} ran the simulator on
     * the release the pom names.
     */
    @Test
    public void theNestedBuildKeepsTheCommandLinesCodenameOneVersion() {
        Properties user = new Properties();
        user.setProperty("cn1.version", "8.0-SNAPSHOT");
        user.setProperty("cn1.plugin.version", "8.0-SNAPSHOT");
        Properties nested = AbstractCN1Mojo.nestedBuildProperties(user);
        assertEquals("8.0-SNAPSHOT", nested.getProperty("cn1.version"));
        assertEquals("8.0-SNAPSHOT", nested.getProperty("cn1.plugin.version"));
    }

    /** No version on the command line: the nested build reads the pom's, as before. */
    @Test
    public void withoutAVersionTheNestedBuildReadsThePom() {
        Properties nested = AbstractCN1Mojo.nestedBuildProperties(new Properties());
        assertNull(nested.getProperty("cn1.version"));
        assertNull(nested.getProperty("cn1.plugin.version"));
        Properties debug = new Properties();
        AbstractCN1Mojo.forwardVersionProperties(null, debug);
        assertTrue(debug.isEmpty());
    }

    /** ...and this goal IS the javase simulator, whatever the command line says. */
    @Test
    public void theNestedBuildStaysOnJavase() {
        Properties user = new Properties();
        user.setProperty("codename1.platform", "android");
        assertEquals("javase",
                AbstractCN1Mojo.nestedBuildProperties(user).getProperty("codename1.platform"));
    }

    /** With no session there is nothing to inherit, and the platform still holds. */
    @Test
    public void withoutASessionThePlatformIsStillSet() {
        assertEquals("javase",
                AbstractCN1Mojo.nestedBuildProperties(null).getProperty("codename1.platform"));
    }

    /**
     * Hop two: the nested build to the forked simulator.
     *
     * <p>Only what {@code -D} passed, never the settings file's own hints:
     * publishing those as system properties would outrank the file itself in
     * {@code buildHint()} and hide the both-declared conflict the simulator
     * reports.</p>
     */
    @Test
    public void onlyCommandLineHintsAreForwardedToTheFork() {
        Properties user = new Properties();
        user.setProperty("codename1.arg.desktop.titleBar", "NATIVE");
        user.setProperty("codename1.mainName", "OverriddenApp");
        user.setProperty("maven.test.skip", "true");

        Properties forwarded = AbstractCN1Mojo.commandLineBuildHints(user);
        assertEquals("NATIVE", forwarded.getProperty("codename1.arg.desktop.titleBar"));
        // The identity pair travels separately, as its own two properties.
        assertNull(forwarded.getProperty("codename1.mainName"));
        assertNull(forwarded.getProperty("maven.test.skip"));
        assertEquals(1, forwarded.size());
    }

    /** No session, nothing forwarded -- and no exception. */
    @Test
    public void withoutASessionNothingIsForwarded() {
        assertEquals(0, AbstractCN1Mojo.commandLineBuildHints(null).size());
    }

    /**
     * The channel that actually reaches the running simulator.
     *
     * <p>The simulator is not started by any mojo of ours: the generated javase
     * POM runs it through {@code exec:exec} with a fixed argument list, and that
     * POM cannot be changed for a project that already exists.
     * {@code simulator.properties} can be, and
     * {@code Simulator.loadSimulatorProperties} copies every key in it into the
     * system properties before the annotated hints are published.</p>
     */
    @Test
    public void theSimulatorPropertiesCarryTheOverrides() {
        Properties user = new Properties();
        user.setProperty("codename1.arg.desktop.titleBar", "NATIVE");
        user.setProperty("maven.test.skip", "true");

        Properties effective = new Properties();
        effective.setProperty("codename1.mainName", "OverriddenApp");
        effective.setProperty("codename1.packageName", "com.example");
        // The settings file's own hints are in here too, and must NOT travel:
        // a system property outranks the file in buildHint(), which would hide
        // the both-declared conflict the simulator reports.
        effective.setProperty("codename1.arg.ios.pods", "Alamofire");

        Properties simulator = new Properties();
        PrepareSimulatorClasspathMojo.addCommandLineOverrides(simulator, user, effective);

        assertEquals("NATIVE", simulator.getProperty("codename1.arg.desktop.titleBar"));
        assertEquals("OverriddenApp", simulator.getProperty("codename1.mainName"));
        assertEquals("com.example", simulator.getProperty("codename1.packageName"));
        assertNull(simulator.getProperty("codename1.arg.ios.pods"));
        assertNull(simulator.getProperty("maven.test.skip"));
    }

    /** Nothing overridden and nothing resolved leaves the file as it was. */
    @Test
    public void theSimulatorPropertiesGainNothingWhenNothingWasOverridden() {
        Properties simulator = new Properties();
        simulator.setProperty("cn1.maven.compileClasspathElements", "/a:/b");
        PrepareSimulatorClasspathMojo.addCommandLineOverrides(simulator, null, null);
        assertEquals(1, simulator.size());
    }
}
