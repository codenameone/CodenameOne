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
package com.codenameone.office;

import com.codename1.io.Preferences;
import com.codename1.testing.junit.CodenameOneTest;
import com.codenameone.office.commands.Ask;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/// The default-app offer: asked once on launch until settled, never on a platform without the
/// API, always reachable from Settings, and naming exactly the types the macOS build declares.
@CodenameOneTest
public class DefaultAppsTest {
    private final Set<String> defaults = new HashSet<String>();
    private final List<String> requested = new ArrayList<String>();
    private final List<String> asked = new ArrayList<String>();
    private final List<String> told = new ArrayList<String>();
    private boolean supported = true;
    private int answer = -1;

    @BeforeEach
    public void install() {
        Preferences.delete(DefaultApps.NEVER_KEY);
        DefaultApps.setPlatform(new DefaultApps.Platform() {
            @Override
            public boolean supported() {
                return supported;
            }

            @Override
            public boolean isDefault(String uti) {
                return defaults.contains(uti);
            }

            @Override
            public boolean makeDefault(String[] utis) {
                for (String u : utis) {
                    requested.add(u);
                }
                return true;
            }
        });
        Ask.setAnswers(new Ask.Answers() {
            @Override
            public String value(String title) {
                return null;
            }

            @Override
            public int choice(String title, String[] labels) {
                asked.add(title);
                return answer;
            }

            @Override
            public void told(String title, String text) {
                told.add(text);
            }
        });
    }

    @AfterEach
    public void uninstall() {
        DefaultApps.setPlatform(null);
        Ask.setAnswers(null);
        Preferences.delete(DefaultApps.NEVER_KEY);
    }

    @Test
    public void unsupportedPlatformIsNeverAsked() {
        supported = false;
        assertFalse(DefaultApps.shouldOfferOnLaunch());
        DefaultApps.offerOnLaunch();
        assertTrue(asked.isEmpty());
        DefaultApps.showSettings();
        assertEquals(1, told.size(), "Settings explains instead of offering");
        assertTrue(requested.isEmpty());
    }

    @Test
    public void dismissingAsksAgainNextLaunch() {
        answer = -1;
        DefaultApps.offerOnLaunch();
        assertEquals(1, asked.size());
        assertTrue(requested.isEmpty());
        assertTrue(DefaultApps.shouldOfferOnLaunch());
    }

    @Test
    public void dontAskAgainIsFinalButSettingsStillWorks() {
        answer = 1;
        DefaultApps.offerOnLaunch();
        assertTrue(requested.isEmpty());
        assertFalse(DefaultApps.shouldOfferOnLaunch());
        DefaultApps.offerOnLaunch();
        assertEquals(1, asked.size(), "not offered a second time");
        answer = 0;
        DefaultApps.showSettings();
        assertEquals(DefaultApps.formats().length, requested.size());
    }

    @Test
    public void makeDefaultRequestsOnlyTheMissingTypesOnce() {
        defaults.add("public.plain-text");
        answer = 0;
        DefaultApps.offerOnLaunch();
        assertEquals(DefaultApps.formats().length - 1, requested.size());
        assertFalse(requested.contains("public.plain-text"));
        assertFalse(DefaultApps.shouldOfferOnLaunch());
    }

    @Test
    public void notOfferedWhenAlreadyDefaultForEverything() {
        for (DefaultApps.Format f : DefaultApps.formats()) {
            defaults.add(f.getUti());
        }
        assertFalse(DefaultApps.shouldOfferOnLaunch());
        DefaultApps.showSettings();
        assertTrue(asked.isEmpty());
        assertEquals(1, told.size());
    }

    @Test
    public void everyFormatIsDeclaredInTheMacPlist() throws Exception {
        String settings = new String(Files.readAllBytes(new File("codenameone_settings.properties").toPath()),
                StandardCharsets.UTF_8);
        int at = settings.indexOf("codename1.arg.macos.plistInject=");
        assertTrue(at >= 0);
        String plist = settings.substring(at, settings.indexOf('\n', at));
        assertTrue(plist.contains("<key>LSItemContentTypes</key>"));
        assertTrue(plist.contains("<key>UTImportedTypeDeclarations</key>"));
        assertTrue(plist.contains("<key>UTExportedTypeDeclarations</key>"));
        assertTrue(plist.contains("<string>Default</string>"), "edited formats rank Default");
        for (DefaultApps.Format f : DefaultApps.formats()) {
            assertTrue(plist.contains("<string>" + f.getUti() + "</string>"), f.getUti() + " not declared");
        }
    }
}
