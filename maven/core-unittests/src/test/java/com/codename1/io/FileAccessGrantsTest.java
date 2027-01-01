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
package com.codename1.io;

import com.codename1.junit.UITestBase;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class FileAccessGrantsTest extends UITestBase {
    private String originalLocation;

    @BeforeEach
    void setUpGrants() {
        originalLocation = Preferences.getPreferencesLocation();
        Preferences.setPreferencesLocation("FileAccessGrantsTest-" + System.nanoTime());
        Preferences.clearAll();
        FileAccessGrants.resetForTesting();
    }

    @AfterEach
    void tearDownGrants() {
        Preferences.clearAll();
        if (originalLocation != null) {
            Preferences.setPreferencesLocation(originalLocation);
        }
        FileAccessGrants.resetForTesting();
        implementation.setFileGrantsSandboxed(false);
        implementation.getFileGrantResolutions().clear();
    }

    @Test
    void unsandboxedPlatformsRememberPathsWithoutGrants() {
        assertFalse(FileAccessGrants.isRequired());
        assertTrue(FileAccessGrants.retain("/Users/pat/Report.docx"));
        assertTrue(FileAccessGrants.isRetained("file:///Users/pat/Report.docx"));
        assertArrayEquals(new String[] {"file:///Users/pat/Report.docx"}, FileAccessGrants.restore());
        FileAccessGrants.release("/Users/pat/Report.docx");
        assertEquals(0, FileAccessGrants.getRetainedPaths().length);
    }

    @Test
    void retainingTwiceKeepsOneEntryAndFolderSeparatorIsDropped() {
        FileAccessGrants.retain("file:///Users/pat/Dropbox/");
        FileAccessGrants.retain("/Users/pat/Dropbox");
        assertArrayEquals(new String[] {"file:///Users/pat/Dropbox"}, FileAccessGrants.getRetainedPaths());
    }

    @Test
    void sandboxedRestoreRefreshesStaleFollowsMovedAndKeepsUnreachable() {
        implementation.setFileGrantsSandboxed(true);
        assertTrue(FileAccessGrants.isRequired());
        FileAccessGrants.retain("/Users/pat/a.docx");
        FileAccessGrants.retain("/Users/pat/b.docx");
        FileAccessGrants.retain("/Users/pat/c.docx");
        implementation.getFileGrantResolutions().put("bm:file:///Users/pat/a.docx",
                new String[] {"file:///Users/pat/a.docx", "fresh-a"});
        implementation.getFileGrantResolutions().put("bm:file:///Users/pat/b.docx",
                new String[] {"file:///Users/pat/Moved/b.docx", null});
        implementation.getFileGrantResolutions().put("bm:file:///Users/pat/c.docx", null);

        String[] now = FileAccessGrants.restore();
        assertArrayEquals(new String[] {"file:///Users/pat/a.docx", "file:///Users/pat/Moved/b.docx"}, now);
        assertTrue(Preferences.get("cn1.fileAccessGrants", "").contains("fresh-a"));
        // a drive that is not connected today is there tomorrow, and its grant with it
        assertTrue(FileAccessGrants.isRetained("/Users/pat/c.docx"));

        // a second call in the same run resolves nothing again
        implementation.getFileGrantResolutions().put("fresh-a", null);
        assertEquals(2, FileAccessGrants.restore().length);

        FileAccessGrants.resetForTesting();
        implementation.getFileGrantResolutions().put("fresh-a", new String[] {"file:///Users/pat/a.docx", null});
        implementation.getFileGrantResolutions().put("bm:file:///Users/pat/c.docx",
                new String[] {"file:///Users/pat/c.docx", null});
        assertEquals(3, FileAccessGrants.restore().length);
    }

    @Test
    void unusablePathsAreRefused() {
        assertFalse(FileAccessGrants.retain(null));
        assertFalse(FileAccessGrants.retain("  "));
        assertFalse(FileAccessGrants.retain("/a\tb"));
    }
}
