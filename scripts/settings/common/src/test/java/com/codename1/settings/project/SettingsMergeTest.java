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

    @Test
    public void aKeyWrittenWithAColonIsRemovedAndReplaced() {
        HashSet<String> removed = new HashSet<String>();
        removed.add("url");
        assertEquals("a=1\n", SettingsProperties.merge("a=1\nurl: http://x?a=b\n",
                new LinkedHashMap<String, String>(), removed));
        Map<String, String> changed = new LinkedHashMap<String, String>();
        changed.put("url", "y");
        assertEquals("a=1\nurl=y\n", SettingsProperties.merge("a=1\nurl: http://x?a=b\n",
                changed, new HashSet<String>()));
    }

    @Test
    public void aContinuedValueGoesWithItsKey() {
        String disk = "k=a\\\n  b=c\nz=1\n";
        HashSet<String> removed = new HashSet<String>();
        removed.add("k");
        assertEquals("z=1\n", SettingsProperties.merge(disk, new LinkedHashMap<String, String>(), removed));
        Map<String, String> changed = new LinkedHashMap<String, String>();
        changed.put("z", "2");
        assertEquals("k=a\\\n  b=c\nz=2\n", SettingsProperties.merge(disk, changed, new HashSet<String>()));
    }

    @Test
    public void anExclamationCommentIsNotAKey() {
        Map<String, String> changed = new LinkedHashMap<String, String>();
        changed.put("a", "2");
        assertEquals("!note a=b\na=2\n", SettingsProperties.merge("!note a=b\na=1\n",
                changed, new HashSet<String>()));
    }

    @Test
    public void aValueEndingInAnEscapedBackslashDoesNotTakeTheNextLine() {
        String disk = "dir=C:\\\\keys\\\\\ny=1\n";
        HashSet<String> removed = new HashSet<String>();
        removed.add("dir");
        assertEquals("y=1\n", SettingsProperties.merge(disk, new LinkedHashMap<String, String>(), removed));
    }

    @Test
    public void aKeyAppendedAfterAnUnfinishedValueIsItsOwnLine() {
        // The file ends in a continuation with nothing after it. Appended as it was, the
        // new key read back as the rest of that value.
        Map<String, String> changed = new LinkedHashMap<String, String>();
        changed.put("z", "2");
        assertEquals("k=a\nz=2\n", SettingsProperties.merge("k=a\\\n", changed, new HashSet<String>()));
    }

    @Test
    public void theLineAfterABackslashEndsTheValueEvenIfItLooksLikeAComment() {
        // As java.util.Properties reads it: k is "a#note", and z is a key of its own that
        // removing k must leave alone.
        String out = SettingsProperties.merge("k=a\\\n#note\nz=1\nq=2\n", new LinkedHashMap<String, String>(),
                new HashSet<String>(Collections.singleton("k")));
        assertEquals("z=1\nq=2\n", out);
    }

    @Test
    public void continuedValuesAreReadAsTheBuildReadsThem() throws Exception {
        // The build loads this file with java.util.Properties; what Settings shows has to
        // be what the build will see.
        for (String text : new String[] {"k=a\\\n#note\nz=1\nq=2\n", "k=a\\\n\nz=1\n", "k=a\\\n  b\\\n  c\nz=1\n",
                "k=a\\\\\nz=1\n", "k=a\\", "k=a\\\r\n  b\r\nz=1\r\n", "ke\\\ny=1\nz=2\n"}) {
            java.util.Properties jdk = new java.util.Properties();
            jdk.load(new java.io.StringReader(text));
            Map<String, String> ours = new LinkedHashMap<String, String>();
            SettingsProperties.parseProperties(text, ours);
            assertEquals(new java.util.TreeMap<Object, Object>(jdk), new java.util.TreeMap<Object, Object>(ours), text);
        }
    }
}
