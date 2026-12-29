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

import com.codename1.junit.EdtTest;
import com.codename1.junit.UITestBase;
import org.junit.jupiter.api.Test;

import java.io.OutputStream;

import static org.junit.jupiter.api.Assertions.*;

class BackgroundTransferPartialTest extends UITestBase {

    private java.util.concurrent.CountDownLatch over;

    /// No answer comes before a test is over: the network thread would have its say
    /// about the files the tests have here.
    @org.junit.jupiter.api.BeforeEach
    void holdTheNetwork() {
        // One instance runs all the tests.
        final java.util.concurrent.CountDownLatch held = new java.util.concurrent.CountDownLatch(1);
        over = held;
        implementation.setNetworkMockHandler(connection -> {
            boolean done = false;
            while (!done) {
                try {
                    held.await();
                    done = true;
                } catch (InterruptedException killed) {
                    // It stays with this connection.
                    done = false;
                }
            }
            connection.respond(200, "OK", new byte[0]);
        });
    }

    @org.junit.jupiter.api.AfterEach
    void releaseTheNetwork() {
        implementation.clearNetworkMocks();
        over.countDown();
    }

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
        write(target + ".part.3", "left");
        write(target + ".part.10", "left");
        write(target + ".part2", "the application's");
        BackgroundTransfer.Transfer transfer = BackgroundTransfer.download("http://localhost/a", target, null);
        transfer.cancel();
        assertEquals(3L, fs.getLength(target));
        assertFalse(fs.exists(BackgroundTransfer.asidePath(target)));
        assertTrue(fs.exists(target + ".old"));
        assertFalse(fs.exists(target + ".part.3"));
        assertFalse(fs.exists(target + ".part.10"));
        assertTrue(fs.exists(target + ".part2"));
        fs.delete(target + ".part2");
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

    /// What a download from a server that sends `new` tells its listener.
    private String answered(String target) {
        implementation.setNetworkMockHandler(connection -> connection.respond(200, "OK", new byte[] {'n', 'e', 'w'}));
        final java.util.List<String> heard = new java.util.ArrayList<String>();
        BackgroundTransfer.download("http://localhost/new", target, new BackgroundTransfer.Listener() {
            @Override
            public void onProgress(BackgroundTransfer.Transfer transfer, long done, long total) {
            }

            @Override
            public void onComplete(BackgroundTransfer.Transfer transfer, boolean success, int status) {
                heard.add(success + " " + status);
            }
        });
        assertTrue(waitUntil(() -> !heard.isEmpty()));
        assertEquals(1, heard.size());
        return heard.get(0);
    }

    @EdtTest
    void whatTheServerSendsIsAtTheTarget() throws Exception {
        FileSystemStorage fs = FileSystemStorage.getInstance();
        String target = fs.getAppHomePath() + "bt-target10.bin";
        write(target, "older");
        assertEquals("true 200", answered(target));
        assertEquals("new", Util.readToString(fs.openInputStream(target)));
        assertFalse(fs.exists(target + ".part"));
        fs.delete(target);
    }

    /// The server's 200 says nothing about the file, which is still the old one.
    @EdtTest
    void aFileThatCannotBePutInItsPlaceIsNoSuccess() throws Exception {
        FileSystemStorage fs = FileSystemStorage.getInstance();
        String target = fs.getAppHomePath() + "bt-target11.bin";
        write(target, "older");
        implementation.setUnrenamable(target + ".part");
        try {
            assertEquals("false -1", answered(target));
        } finally {
            implementation.setUnrenamable(null);
        }
        assertEquals("older", Util.readToString(fs.openInputStream(target)));
        assertFalse(fs.exists(target + ".part"));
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
        assertEquals(target + ".part", second.part);
        // Its network thread began to write before that.
        second.writing.set(true);
        second.finish(-1);
        BackgroundTransfer.Transfer third = BackgroundTransfer.download("http://localhost/a", target, null);
        assertEquals(target + ".part.2", third.part);
        third.cancel();
        second.writing.set(false);
        BackgroundTransfer.Transfer fourth = BackgroundTransfer.download("http://localhost/a", target, null);
        assertEquals(target + ".part", fourth.part);
        fourth.cancel();
    }

    /// The network thread writes after the end was told, and cleans up by itself.
    @Test
    void whatIsWrittenAfterTheEndIsDeleted() throws Exception {
        FileSystemStorage fs = FileSystemStorage.getInstance();
        for (final boolean before : new boolean[] {true, false}) {
            String target = fs.getAppHomePath() + "bt-target9.bin";
            final BackgroundTransfer.Transfer[] transfer = new BackgroundTransfer.Transfer[1];
            transfer[0] = BackgroundTransfer.download("http://localhost/a", target, null);
            BackgroundTransfer.Transfer next = null;
            if (before) {
                transfer[0].finish(-1);
                next = BackgroundTransfer.download("http://localhost/a", target, null);
                assertEquals(transfer[0].part, next.part);
                write(next.part, "next");
            }
            java.lang.reflect.Field field = BackgroundTransfer.Transfer.class.getDeclaredField("request");
            field.setAccessible(true);
            ((ConnectionRequest) field.get(transfer[0])).readResponse(new java.io.InputStream() {
                private int left = 3;

                @Override
                public int read() {
                    if (left == 1) {
                        transfer[0].finish(-1);
                    }
                    return left-- > 0 ? 1 : -1;
                }
            });
            // That of the next one is not touched.
            assertEquals(before, fs.exists(transfer[0].part));
            if (next != null) {
                next.cancel();
            }
            assertFalse(fs.exists(target));
            assertFalse(transfer[0].writing.get());
        }
    }

    /// The network thread of a cancelled download can still be at its file.
    @Test
    void twoDownloadsNeverShareATemporaryFile() throws Exception {
        String target = FileSystemStorage.getInstance().getAppHomePath() + "bt-target6.bin";
        BackgroundTransfer.Transfer first = BackgroundTransfer.download("http://localhost/a", target, null);
        BackgroundTransfer.Transfer second = BackgroundTransfer.download("http://localhost/b", target, null);
        first.writing.set(true);
        first.cancel();
        // What ended downloads left is deleted when one starts, and this one goes on.
        write(second.part, "half");
        BackgroundTransfer.Transfer third = BackgroundTransfer.download("http://localhost/c", target, null);
        assertEquals(target + ".part", first.part);
        assertEquals(target + ".part.2", second.part);
        assertEquals(target + ".part.3", third.part);
        assertTrue(FileSystemStorage.getInstance().exists(second.part));
        first.writing.set(false);
        second.cancel();
        third.cancel();
    }
}
