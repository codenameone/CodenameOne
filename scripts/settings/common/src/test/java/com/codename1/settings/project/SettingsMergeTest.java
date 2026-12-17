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
package com.codename1.settings.project;

import java.util.Collections;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.Map;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

public class SettingsMergeTest {
    private static final String DISK = "# signing\n"
            + "codename1.mac.certificate=/keys/mac.p12\n"
            + "codename1.arg.ios.newStorageLocation=true\n"
            + "codename1.arg.java.version=8\n";

    @Test
    public void aRemovedKeyLeavesTheFile() {
        String out = SettingsProperties.merge(DISK, new LinkedHashMap<String, String>(),
                new HashSet<String>(Collections.singleton("codename1.arg.ios.newStorageLocation")));
        assertEquals("# signing\ncodename1.mac.certificate=/keys/mac.p12\ncodename1.arg.java.version=8\n", out);
    }

    @Test
    public void onlyThisSessionsChangesAreWritten() {
        // The certificate line was written by another tool after this window loaded the
        // file; a save that changes java.version must leave it alone.
        Map<String, String> changed = new LinkedHashMap<String, String>();
        changed.put("codename1.arg.java.version", "17");
        changed.put("codename1.arg.android.debug", "true");
        String out = SettingsProperties.merge(DISK, changed, new HashSet<String>());
        assertEquals("# signing\ncodename1.mac.certificate=/keys/mac.p12\n"
                + "codename1.arg.ios.newStorageLocation=true\ncodename1.arg.java.version=17\n"
                + "codename1.arg.android.debug=true\n", out);
    }

    @Test
    public void aKeyWrittenTwiceKeepsOneLine() {
        Map<String, String> changed = new LinkedHashMap<String, String>();
        changed.put("a", "2");
        assertEquals("a=2\n", SettingsProperties.merge("a=0\na=1\n", changed, new HashSet<String>()));
    }
}
