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
import org.junit.jupiter.api.Test;

import java.io.OutputStream;

import static org.junit.jupiter.api.Assertions.*;

class BackgroundTransferPartialTest extends UITestBase {

    private static void write(String path, String text) throws Exception {
        OutputStream os = FileSystemStorage.getInstance().openOutputStream(path);
        os.write(text.getBytes("UTF-8"));
        os.close();
    }

    @Test
    void aFailedDownloadLeavesTheTargetAndNoPartialFile() throws Exception {
        FileSystemStorage fs = FileSystemStorage.getInstance();
        String target = fs.getAppHomePath() + "bt-target.bin";
        String part = BackgroundTransfer.partPath(target);
        assertEquals(target + ".part", part);
        write(target, "old");
        write(part, "half");
        assertFalse(BackgroundTransfer.commitDownload(part, target, false));
        assertFalse(fs.exists(part));
        assertTrue(fs.exists(target));
        fs.delete(target);
    }

    @Test
    void aSuccessfulDownloadReplacesTheTarget() throws Exception {
        FileSystemStorage fs = FileSystemStorage.getInstance();
        String target = fs.getAppHomePath() + "bt-target2.bin";
        String part = BackgroundTransfer.partPath(target);
        write(target, "old");
        write(part, "new");
        assertTrue(BackgroundTransfer.commitDownload(part, target, true));
        assertFalse(fs.exists(part));
        assertTrue(fs.exists(target));
        assertEquals(3L, fs.getLength(target));
        fs.delete(target);
    }
}
