/*
 * Copyright (c) 2012, Codename One and/or its affiliates. All rights reserved.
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

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Locale;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class SimulatorSandboxTest {
    @TempDir
    Path tmp;

    @Test
    void theSandboxIsASiblingOfTheAppHome() {
        File base = tmp.resolve(".cn1").toFile();
        assertEquals(new File(tmp.toFile(), ".cn1-sandbox-42"), SimulatorSandbox.sandboxFor(base, "42"));
    }

    @Test
    void deletesOnlyOldSandboxes() throws IOException {
        File base = tmp.resolve(".cn1").toFile();
        // No process has this id, so the run that made it is gone.
        File old = SimulatorSandbox.sandboxFor(base, "2147483646");
        String self = java.lang.management.ManagementFactory.getRuntimeMXBean().getName().split("@")[0];
        File live = SimulatorSandbox.sandboxFor(base, self);
        File fresh = SimulatorSandbox.sandboxFor(base, "2");
        File lookalike = tmp.resolve(".cn1-sandbox-keep").toFile();
        for (File d : new File[] {base, old, fresh, lookalike, live}) {
            assertTrue(d.mkdirs());
            Files.write(new File(d, "data").toPath(), new byte[] {1});
        }
        long now = System.currentTimeMillis();
        long dayAndABit = SimulatorSandbox.STALE_MILLIS + 60_000;
        for (File d : new File[] {base, old, lookalike, live}) {
            assertTrue(d.setLastModified(now - dayAndABit));
        }
        SimulatorSandbox.deleteStale(base, now);
        // The simulator runs on 11+, where a dead run's sandbox goes; on 8 nothing can tell, so it stays.
        assertEquals(SimulatorSandbox.isAlive("2147483646"), old.exists(),
                "a day-old sandbox a killed run left is deleted where liveness can be asked");
        assertTrue(fresh.isDirectory(), "a sandbox that may belong to a running simulator is kept");
        assertTrue(new File(base, "data").isFile(), "the developer's app home is never touched");
        assertTrue(live.isDirectory(), "an old sandbox whose run is still going is kept");
        assertTrue(lookalike.isDirectory(), "only <base>-sandbox-<digits> is ever deleted");
    }

    @Test
    void aLocaleImpliesFreshStorage() {
        assertTrue(SimulatorSandbox.freshStorage("he", null));
        assertFalse(SimulatorSandbox.freshStorage(null, null));
        assertFalse(SimulatorSandbox.freshStorage("he", "false"));
        assertTrue(SimulatorSandbox.freshStorage(null, "1"));
        assertTrue(SimulatorSandbox.freshStorage(null, "TRUE"));
    }

    @Test
    void parsesLocaleTags() {
        Locale before = Locale.getDefault();
        String lang = System.getProperty("user.language");
        String country = System.getProperty("user.country");
        try {
            assertEquals(new Locale("he", "IL"), SimulatorSandbox.applyLocale("he-IL"));
            assertEquals(new Locale("he", "IL"), Locale.getDefault());
            assertEquals(new Locale("fr", "CA"), SimulatorSandbox.applyLocale("fr_CA"));
            assertEquals(new Locale("de"), SimulatorSandbox.applyLocale("de"));
            Locale zh = SimulatorSandbox.applyLocale("zh-Hant-TW");
            assertEquals("Hant", zh.getScript());
            assertEquals("TW", zh.getCountry());
            org.junit.jupiter.api.Assertions.assertThrows(IllegalArgumentException.class,
                    () -> SimulatorSandbox.applyLocale("123"));
        } finally {
            Locale.setDefault(before);
            System.setProperty("user.language", lang);
            if (country != null) {
                System.setProperty("user.country", country);
            } else {
                System.clearProperty("user.country");
            }
        }
    }
}
