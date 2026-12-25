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
package com.codenameone.office.storage;

import com.codename1.io.FileSystemStorage;
import com.codename1.testing.junit.CodenameOneTest;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/// A file opened from the device is never listed as edited on January 1, 1970.
@CodenameOneTest
public class RecentFilesTimeTest {
    @Test
    public void aPlatformWithNoModificationTimeFallsBackToTheOpenTime() {
        // the iOS and Mac ports answer 0 for every file
        assertEquals(5000L, LocalStorageProvider.recentTime(0, Long.valueOf(5000L), 9000L));
        assertEquals(9000L, LocalStorageProvider.recentTime(0, null, 9000L));
        assertEquals(7000L, LocalStorageProvider.recentTime(7000L, Long.valueOf(5000L), 9000L));
    }

    @Test
    public void theAppsOwnFilesKeepTheTimeTheyWereSaved() {
        // iOS answers 0 without a privacy-manifest reason; the provider's own save time stands in
        assertEquals(5000L, LocalStorageProvider.modifiedTime(0, 5000L));
        assertEquals(7000L, LocalStorageProvider.modifiedTime(7000L, 5000L));
        assertEquals(0L, LocalStorageProvider.modifiedTime(0, 0));
        // and a time nobody knows is not shown as a date
        assertEquals("", com.codenameone.office.ui.Shell.ago("Edited", 0, 9000L));
        assertEquals("Edited just now", com.codenameone.office.ui.Shell.ago("Edited", 8000L, 9000L));
    }

    @Test
    public void theOpenTimeSurvivesTheRecentList() throws Exception {
        FileSystemStorage fs = FileSystemStorage.getInstance();
        String dir = fs.getAppHomePath() + "recent-time-test/";
        fs.mkdir(dir);
        long before = System.currentTimeMillis();
        new LocalStorageProvider(dir).remember("file:///nowhere/a.docx");
        // a fresh provider reads it back from the list file
        long opened = new LocalStorageProvider(dir).openedAt("file:///nowhere/a.docx");
        assertTrue(opened >= before, "opened at " + opened);
    }
}
