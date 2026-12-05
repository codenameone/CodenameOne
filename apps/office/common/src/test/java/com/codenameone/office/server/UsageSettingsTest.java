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
package com.codenameone.office.server;

import com.codename1.testing.junit.CodenameOneTest;
import com.codenameone.office.commands.OfficeCommand;
import com.codenameone.office.commands.UsageDocs;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertTrue;

/// The settings half of the usage gate: every settings screen and option, and every privacy
/// switch the server offers, has an entry with real prose; and so does every task page.
@CodenameOneTest
public class UsageSettingsTest {

    private static List<String> findings(UsageDocs docs, List<String> ids) {
        List<String> out = new ArrayList<String>();
        for (String id : ids) {
            UsageDocs.Entry e = docs.get(id);
            if (e == null) {
                out.add("no entry for " + id);
                continue;
            }
            OfficeCommand probe = new OfficeCommand(id, "Settings", "Settings", id, (char) 0, a -> { });
            if (UsageDocs.isFiller(probe, e.getBody())) {
                out.add("filler entry for " + id);
            }
        }
        return out;
    }

    private static List<String> required() {
        List<String> ids = new ArrayList<String>();
        for (String s : UsageDocs.settings()) {
            ids.add(s);
        }
        for (String t : PrivacyController.TOGGLES) {
            ids.add("settings.privacy." + t);
        }
        for (String t : UsageDocs.tasks()) {
            ids.add(t);
        }
        return ids;
    }

    @Test
    void everySettingAndTaskIsDocumented() {
        List<String> found = findings(UsageDocs.bundled(), required());
        assertTrue(found.isEmpty(), found.toString());
    }

    @Test
    void aMissingSettingFailsTheGate() {
        UsageDocs docs = UsageDocs.parse("## settings.appearance\nOk.\n");
        List<String> found = findings(docs, required());
        assertTrue(found.contains("filler entry for settings.appearance"), found.toString());
        assertTrue(found.contains("no entry for settings.privacy.watermark"), found.toString());
    }
}
