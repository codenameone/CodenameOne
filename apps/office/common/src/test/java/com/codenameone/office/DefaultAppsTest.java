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
import com.codename1.ui.CN;
import com.codename1.ui.Display;
import com.codename1.ui.Form;
import com.codename1.ui.layouts.BorderLayout;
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

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

/// The default-app offer: one checklist of the office formats, asked once on a desktop's
/// launch until settled, never on a platform without the API, and naming exactly the types the
/// macOS build ranks Default.
@CodenameOneTest
public class DefaultAppsTest {
    private final Set<String> defaults = new HashSet<String>();
    private final List<String> requested = new ArrayList<String>();
    private final List<boolean[]> offered = new ArrayList<boolean[]>();
    private final List<Form> askedOver = new ArrayList<Form>();
    private final List<String> told = new ArrayList<String>();
    private boolean supported = true;
    private boolean desktop = true;
    private int answer = -1;
    private boolean[] tick;
    private int requests;

    @BeforeEach
    public void install() {
        Preferences.delete(DefaultApps.NEVER_KEY);
        DefaultApps.setPlatform(new DefaultApps.Platform() {
            @Override
            public boolean desktop() {
                return desktop;
            }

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
                requests++;
                for (String u : utis) {
                    requested.add(u);
                }
                return true;
            }

            @Override
            public int choose(String text, DefaultApps.Group[] groups, boolean[] checked, String[] actions) {
                offered.add(checked.clone());
                askedOver.add(CN.getCurrentForm());
                if (tick != null) {
                    System.arraycopy(tick, 0, checked, 0, checked.length);
                }
                return answer;
            }
        });
        Ask.setAnswers(new Ask.Answers() {
            @Override
            public String value(String title) {
                return null;
            }

            @Override
            public int choice(String title, String[] labels) {
                return -1;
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

    private static List<String> utis(String... groups) {
        List<String> out = new ArrayList<String>();
        for (DefaultApps.Group g : DefaultApps.groups()) {
            for (String name : groups) {
                if (name.equals(g.getLabel())) {
                    for (String u : g.getUtis()) {
                        out.add(u);
                    }
                }
            }
        }
        return out;
    }

    @Test
    public void oneChecklistOfficeFormatsPreselectedMarkdownNot() {
        answer = 0;
        DefaultApps.offerOnLaunch();
        assertEquals(1, offered.size());
        assertArrayEquals(new boolean[] {true, true, true, false}, offered.get(0));
        assertEquals(1, requests, "one request for everything checked, not one per group");
        assertEquals(utis("Documents", "Spreadsheets", "Presentations"), requested);
        for (String never : new String[] {"public.plain-text", "public.html", "public.svg-image",
                "public.comma-separated-values-text", "public.rtf", "net.daringfireball.markdown"}) {
            assertFalse(requested.contains(never), never + " must not be requested by default");
        }
    }

    @Test
    public void markdownOnlyWhenTheUserTicksIt() {
        answer = 0;
        tick = new boolean[] {false, false, false, true};
        DefaultApps.showSettings();
        assertEquals(utis("Markdown"), requested);
    }

    @Test
    public void typesAlreadyOursAreNotRequestedAgain() {
        defaults.addAll(utis("Documents"));
        defaults.add("com.microsoft.excel.xls");
        answer = 0;
        DefaultApps.offerOnLaunch();
        assertArrayEquals(new boolean[] {false, true, true, false}, offered.get(0),
                "a group that is already ours starts unchecked");
        assertFalse(requested.contains("com.microsoft.excel.xls"));
        assertEquals(utis("Spreadsheets", "Presentations").size() - 1, requested.size());
    }

    @Test
    public void unsupportedOrNonDesktopIsNeverAsked() {
        desktop = false;
        assertFalse(DefaultApps.shouldOfferOnLaunch());
        desktop = true;
        supported = false;
        assertFalse(DefaultApps.shouldOfferOnLaunch());
        DefaultApps.offerOnLaunch();
        DefaultApps.showSettings();
        assertTrue(offered.isEmpty());
        assertEquals(1, told.size(), "Settings explains instead of offering");
    }

    @Test
    public void cancelAsksAgainDontAskAgainIsFinal() {
        answer = -1;
        DefaultApps.offerOnLaunch();
        assertTrue(DefaultApps.shouldOfferOnLaunch());
        answer = 1;
        DefaultApps.offerOnLaunch();
        assertFalse(DefaultApps.shouldOfferOnLaunch());
        DefaultApps.offerOnLaunch();
        assertEquals(2, offered.size());
        assertTrue(requested.isEmpty());
    }

    @Test
    public void notOfferedWhenTheOfficeFormatsAreAlreadyOurs() {
        defaults.addAll(utis("Documents", "Spreadsheets", "Presentations"));
        assertFalse(DefaultApps.shouldOfferOnLaunch(), "Markdown alone never triggers the launch offer");
    }

    // the launch path itself: on a desktop, once the first form is up, the checklist opens
    // over that form -- the old launch hook was gated on CN.isDesktop(), which no test could
    // reach, so nothing ever proved the offer is actually made
    @Test
    public void launchOfferOpensOverTheFirstForm() throws Exception {
        final Form[] home = new Form[1];
        onEdt(() -> {
            home[0] = new Form("Office", new BorderLayout());
            home[0].show();
            DefaultApps.offerWhenShown(home[0]);
        });
        for (int i = 0; i < 50 && offered.isEmpty(); i++) {
            onEdt(() -> {
            });
            Thread.sleep(20);
        }
        assertEquals(1, offered.size(), "the launch offer was never made");
        assertSame(home[0], askedOver.get(0));
        desktop = false;
        Preferences.delete(DefaultApps.NEVER_KEY);
        onEdt(() -> DefaultApps.offerWhenShown(home[0]));
        Thread.sleep(100);
        onEdt(() -> {
        });
        assertEquals(1, offered.size(), "a device is never asked");
    }

    private static void onEdt(Runnable r) {
        if (CN.isEdt()) {
            r.run();
        } else {
            Display.getInstance().callSeriallyAndWait(r);
        }
    }

    @Test
    public void plistRanksOfficeFormatsDefaultAndTheRestAlternate() throws Exception {
        String settings = new String(Files.readAllBytes(new File("codenameone_settings.properties").toPath()),
                StandardCharsets.UTF_8);
        int at = settings.indexOf("codename1.arg.macos.plistInject=");
        assertTrue(at >= 0);
        String plist = settings.substring(at, settings.indexOf('\n', at));
        String[] dicts = plist.split("<dict>");
        for (DefaultApps.Group g : DefaultApps.groups()) {
            for (String u : g.getUtis()) {
                String rank = rankOf(dicts, u);
                if (g.isPreselected()) {
                    assertEquals("Default", rank, u);
                } else {
                    assertEquals("Alternate", rank, u + " is opt-in, so Open With only");
                }
            }
        }
        for (String u : new String[] {"public.plain-text", "public.html", "public.svg-image", "public.rtf",
                "public.comma-separated-values-text", "com.adobe.photoshop-image",
                "com.bohemiancoding.sketch.drawing", "com.apple.iwork.keynote.key"}) {
            assertEquals("Alternate", rankOf(dicts, u), u);
        }
    }

    private static String rankOf(String[] dicts, String uti) {
        String found = null;
        for (String d : dicts) {
            if (d.contains("<string>" + uti + "</string>") && d.contains("CFBundleTypeRole")) {
                int r = d.indexOf("<key>LSHandlerRank</key><string>");
                String rank = d.substring(r + 32, d.indexOf('<', r + 32));
                assertTrue(found == null, uti + " declared twice");
                found = rank;
            }
        }
        assertTrue(found != null, uti + " not declared");
        return found;
    }
}
