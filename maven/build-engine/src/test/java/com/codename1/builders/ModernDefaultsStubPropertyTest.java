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

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** The modernDefaults build hint reaches the generated application, and only when it is on. */
class ModernDefaultsStubPropertyTest {
    private static BuildRequest with(String value) {
        BuildRequest r = new BuildRequest();
        r.putArgument("modernDefaults", value);
        return r;
    }

    @Test
    void theHintBecomesADisplayProperty() {
        String line = Executor.modernDefaultsStubProperty(with("true"));
        assertTrue(line.contains("setProperty(\"modernDefaults\", \"true\")"), line);
        assertEquals(line, Executor.modernDefaultsStubProperty(with(" TRUE ")));
    }

    @Test
    void anExistingProjectIsLeftAlone() {
        assertEquals("", Executor.modernDefaultsStubProperty(new BuildRequest()));
        assertEquals("", Executor.modernDefaultsStubProperty(with("false")));
    }

    @Test
    void theWebLauncherPublishesIt() {
        assertTrue(JavaScriptBuildHints.launcherProperties(with("true")).contains("\"modernDefaults\", \"true\""));
        assertEquals("", JavaScriptBuildHints.launcherProperties(new BuildRequest()));
    }

    @Test
    void theWebReadsTheHintAsTheOthersDo() {
        assertTrue(JavaScriptBuildHints.launcherProperties(with(" TRUE ")).contains("\"modernDefaults\", \"true\""));
        assertTrue(JavaScriptBuildHints.launcherProperties(with("no")).contains("\"modernDefaults\", \"false\""));
    }

    @Test
    void theAndroidManifestHasItOnlyWhenItIsOn() {
        assertTrue(Executor.modernDefaultsMetaData(with("true")).contains("android:name=\"codename1.modernDefaults\""));
        assertEquals("", Executor.modernDefaultsMetaData(with("false")));
        assertEquals("", Executor.modernDefaultsMetaData(new BuildRequest()));
    }

    /** The lines of appProperties run again at each return to the foreground, and would undo the word above. */
    @Test
    void appPropertiesDoesNotWriteItASecondTime() {
        BuildRequest r = with("TRUE");
        r.putArgument("appProperties", "modernDefaults,other");
        r.putArgument("other", "1");
        String lines = AppPropertyHints.stubProperties(r);
        assertTrue(lines.contains("\"other\""), lines);
        assertEquals(-1, lines.indexOf("modernDefaults"), lines);
    }
}
