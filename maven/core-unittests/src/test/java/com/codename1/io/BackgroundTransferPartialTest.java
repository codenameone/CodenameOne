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

    /// The process ended while the old file was replaced.
    @Test
    void anInterruptedReplacementIsUndone() throws Exception {
        FileSystemStorage fs = FileSystemStorage.getInstance();
        String target = fs.getAppHomePath() + "bt-target3.bin";
        write(BackgroundTransfer.asidePath(target), "old");
        write(target + ".old", "the application's");
        write(target + ".part3", "left");
        write(target + ".part12", "left");
        write(target + ".part2x", "the application's");
        BackgroundTransfer.Transfer transfer = BackgroundTransfer.download("http://localhost/a", target, null);
        transfer.cancel();
        assertEquals(3L, fs.getLength(target));
        assertFalse(fs.exists(BackgroundTransfer.asidePath(target)));
        assertTrue(fs.exists(target + ".old"));
        assertFalse(fs.exists(target + ".part3"));
        assertFalse(fs.exists(target + ".part12"));
        assertTrue(fs.exists(target + ".part2x"));
        fs.delete(target + ".part2x");
        // It ended after the new file was there. The old one must not come back
        // once the application has deleted this one.
        write(BackgroundTransfer.asidePath(target), "outdated");
        BackgroundTransfer.download("http://localhost/a", target, null).cancel();
        assertEquals(3L, fs.getLength(target));
        assertFalse(fs.exists(BackgroundTransfer.asidePath(target)));
        fs.delete(target);
        fs.delete(target + ".old");
    }

    @Test
    void aReplacementLeavesTheApplicationsOldFile() throws Exception {
        FileSystemStorage fs = FileSystemStorage.getInstance();
        String target = fs.getAppHomePath() + "bt-target4.bin";
        String part = BackgroundTransfer.partPath(target);
        write(target, "old");
        write(target + ".old", "the application's");
        write(part, "newer");
        assertTrue(BackgroundTransfer.commitDownload(part, target, true));
        assertEquals(5L, fs.getLength(target));
        assertTrue(fs.exists(target + ".old"));
        assertFalse(fs.exists(BackgroundTransfer.asidePath(target)));
        fs.delete(target);
        fs.delete(target + ".old");
    }

    @Test
    void aFileThatCannotBeReplacedStays() throws Exception {
        FileSystemStorage fs = FileSystemStorage.getInstance();
        String target = fs.getAppHomePath() + "bt-target5.bin";
        String part = BackgroundTransfer.partPath(target);
        write(target, "old");
        write(part, "newer");
        implementation.setRenameDisabled(true);
        try {
            assertFalse(BackgroundTransfer.commitDownload(part, target, true));
        } finally {
            implementation.setRenameDisabled(false);
        }
        assertEquals(3L, fs.getLength(target));
        assertFalse(fs.exists(part));
        fs.delete(target);
    }

    /// The old file is aside already when the new one cannot take its place.
    @Test
    void anOldFileComesBackWhenTheNewOneCannotBeMoved() throws Exception {
        FileSystemStorage fs = FileSystemStorage.getInstance();
        String target = fs.getAppHomePath() + "bt-target7.bin";
        String part = BackgroundTransfer.partPath(target);
        write(target, "old");
        write(part, "newer");
        implementation.setUnrenamable(part);
        try {
            assertFalse(BackgroundTransfer.commitDownload(part, target, true));
        } finally {
            implementation.setUnrenamable(null);
        }
        assertEquals(3L, fs.getLength(target));
        assertFalse(fs.exists(part));
        assertFalse(fs.exists(BackgroundTransfer.asidePath(target)));
        fs.delete(target);
    }

    /// A timeout is told before the request is killed, so its network thread can
    /// still be at the file when the listener starts again.
    @Test
    void aDownloadAfterATimeoutHasItsOwnTemporaryFile() {
        String target = FileSystemStorage.getInstance().getAppHomePath() + "bt-target8.bin";
        BackgroundTransfer.Transfer first = BackgroundTransfer.download("http://localhost/a", target, null);
        first.finish(-1);
        BackgroundTransfer.Transfer second = BackgroundTransfer.download("http://localhost/a", target, null);
        assertEquals(target + ".part2", second.part);
        second.cancel();
    }

    /// The network thread of a cancelled download can still be at its file.
    @Test
    void twoDownloadsNeverShareATemporaryFile() {
        String target = FileSystemStorage.getInstance().getAppHomePath() + "bt-target6.bin";
        BackgroundTransfer.Transfer first = BackgroundTransfer.download("http://localhost/a", target, null);
        BackgroundTransfer.Transfer second = BackgroundTransfer.download("http://localhost/b", target, null);
        first.cancel();
        BackgroundTransfer.Transfer third = BackgroundTransfer.download("http://localhost/c", target, null);
        assertEquals(target + ".part", first.part);
        assertEquals(target + ".part2", second.part);
        assertEquals(target + ".part3", third.part);
        second.cancel();
        third.cancel();
    }
}
