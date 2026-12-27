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
package com.codename1.backend.sync;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.codename1.backend.sync.Fixture.Check;
import com.codename1.backend.sync.Fixture.Job;
import com.codename1.impl.orm.sync.FileStore;
import com.codename1.orm.session.Session;
import java.util.Arrays;
import java.util.Collection;
import java.util.Collections;
import java.util.List;
import java.util.Random;
import java.util.concurrent.Callable;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

/// Photos beside the rows, between the device's own store and the server's.
class SyncFilesTest {
    private static final List<String> NONE = Collections.<String>emptyList();
    private static final long MAX = 10 * 1024 * 1024;

    private Fixture fixture;
    private Fixture.Rules rules;
    private SyncServer server;
    private SyncFiles files;

    private void open(String engine) throws Exception {
        fixture = new Fixture(engine);
        rules = new Fixture.Rules();
        server = SyncServer.open(fixture.entities, rules);
        files = new SyncFiles(fixture.entities);
        Session s = fixture.entities.openSession();
        s.beginTransaction();
        for (String tech : new String[] {"ann", "bob"}) {
            Job job = new Job();
            job.id = "job-" + tech;
            job.tech = tech;
            s.persist(job);
        }
        s.commitTransaction();
        s.close();
    }

    private static byte[] photo(int seed, int size) {
        byte[] result = new byte[size];
        new Random(seed).nextBytes(result);
        return result;
    }

    private static void check(Device device, final String id, final String ref) {
        device.edit(session -> {
            Check check = session.find(Check.class, id);
            boolean fresh = check == null;
            if (fresh) {
                check = new Check();
                check.id = id;
                check.job = "job-" + device.user;
            }
            check.photo = ref;
            if (fresh) {
                session.persist(check);
            }
        });
    }

    /// Sends parts until there is nothing to send, or `parts` were.
    private long upload(Device device, int parts) throws Exception {
        long last = 0;
        for (int i = 0; i < parts; i++) {
            final FileStore.Part part = device.files(f -> f.nextUpload(NONE));
            if (part == null) {
                break;
            }
            last = files.put(device.user, rules, part.ref, part.start, part.content, MAX);
            if (last < 0) {
                break;
            }
            final long there = last;
            device.files(f -> {
                f.sent(part.ref, there);
                return null;
            });
        }
        return last;
    }

    private boolean download(Device device, final String ref) throws Exception {
        while (!device.files(f -> f.isHere(ref)).booleanValue()) {
            final byte[] part = files.get(device.user, rules, ref, device.files(f -> f.have(ref)).longValue());
            if (part == null || !device.files(f -> f.receive(ref, part)).booleanValue()) {
                return false;
            }
        }
        return true;
    }

    @ParameterizedTest
    @ValueSource(strings = {"SQLITE", "POSTGRES", "MYSQL", "SQLSERVER", "ORACLE"})
    void aPhotoFollowsItsRow(String engine) throws Exception {
        open(engine);
        Device ann = new Device("ann");
        Device tablet = new Device("ann");
        Device bob = new Device("bob");
        try {
            for (Device device : Arrays.asList(ann, tablet, bob)) {
                device.settle(server);
            }
            byte[] content = photo(1, 3 * FileStore.PART + 77);
            String ref = ann.files(f -> f.add(content));
            assertNull(ann.files(f -> f.nextUpload(NONE)), "no row speaks of it");
            check(ann, "c1", ref);
            assertEquals(1, ann.files(f -> f.pending()).intValue());
            assertNull(ann.files(f -> f.nextUpload(NONE)), "its row is not there yet");
            assertEquals(SyncFiles.NOT_READABLE, files.put("ann", rules, ref, 0, new byte[] {1}, MAX));
            ann.settle(server);
            assertEquals(SyncFiles.NOT_READABLE, files.put("bob", rules, ref, 0, new byte[] {1}, MAX));
            assertEquals(SyncFiles.TOO_LARGE, files.put("ann", rules, ref, 0, new byte[] {1}, 1000));

            // Cut off after two parts, of which the second reply is lost.
            upload(ann, 1);
            FileStore.Part lost = ann.files(f -> f.nextUpload(NONE));
            assertEquals(FileStore.PART, lost.start);
            files.put("ann", rules, ref, lost.start, lost.content, MAX);
            assertNull(files.read(ref));
            tablet.settle(server);
            assertFalse(download(tablet, ref));
            assertEquals(Collections.<String>emptyList(), rules.arrived);
            assertEquals(content.length, upload(ann, 100));
            assertEquals(Collections.singletonList("ann " + ref), rules.arrived);
            assertEquals(0, ann.files(f -> f.pending()).intValue());
            assertArrayEquals(content, files.read(ref));

            // Another device of the same user, cut off as well.
            assertEquals(ref, tablet.files(f -> f.nextDownload(NONE)));
            byte[] first = files.get("ann", rules, ref, 0);
            assertTrue(tablet.files(f -> f.receive(ref, first)).booleanValue());
            assertNull(tablet.files(f -> f.read(ref)));
            assertTrue(download(tablet, ref));
            assertArrayEquals(content, tablet.files(f -> f.read(ref)));
            assertNull(tablet.files(f -> f.nextDownload(NONE)));
            assertNull(files.get("bob", rules, ref, 0));

            // The job goes to bob, and the photo with it.
            Session s = fixture.entities.openSession();
            s.beginTransaction();
            s.find(Job.class, "job-ann").tech = "bob";
            s.commitTransaction();
            s.close();
            bob.settle(server);
            assertTrue(download(bob, ref));
            assertNull(files.get("ann", rules, ref, 0));

            // The server's own file.
            String made = files.store(photo(2, 200000));
            assertEquals(made, files.store(photo(2, 200000)));
            server.prune(-1000);
            assertNull(files.read(made), "no row refers to it");
            assertNotNull(files.read(ref));
            check(bob, "c1", null);
            bob.settle(server);
            server.prune(-1000);
            assertNull(files.read(ref));

            // Bob has second thoughts; the server let go of the file meanwhile.
            check(bob, "c1", ref);
            bob.settle(server);
            assertEquals(content.length, upload(bob, 100));
            assertArrayEquals(content, files.read(ref));
        } finally {
            ann.close();
            tablet.close();
            bob.close();
            fixture.close();
        }
    }

    @ParameterizedTest
    @ValueSource(strings = {"SQLITE", "POSTGRES", "MYSQL", "SQLSERVER", "ORACLE"})
    void sentTwiceAtOnceItIsStoredOnce(String engine) throws Exception {
        open(engine);
        Device ann = new Device("ann");
        ExecutorService threads = Executors.newFixedThreadPool(3);
        try {
            ann.settle(server);
            byte[] content = photo(3, 5 * 1000);
            String ref = ann.files(f -> f.add(content));
            check(ann, "c1", ref);
            ann.settle(server);
            Callable<Long> sender = () -> {
                long at = 0;
                while (at < content.length) {
                    at = files.put("ann", rules, ref, at, Arrays.copyOfRange(content, (int) at, (int) at + 1000), MAX);
                    assertTrue(at >= 0, "answered " + at);
                }
                return Long.valueOf(at);
            };
            for (Future<Long> done : threads.invokeAll(Arrays.asList(sender, sender, sender))) {
                assertEquals(content.length, done.get().longValue());
            }
            assertArrayEquals(content, files.read(ref));
        } finally {
            threads.shutdown();
            ann.close();
            fixture.close();
        }
    }

    @ParameterizedTest
    @ValueSource(strings = {"SQLITE"})
    void damagedContentIsNeverKept(String engine) throws Exception {
        open(engine);
        Device ann = new Device("ann");
        try {
            ann.settle(server);
            byte[] content = photo(4, 3000);
            String ref = ann.files(f -> f.add(content));
            check(ann, "c1", ref);
            ann.settle(server);
            byte[] wrong = content.clone();
            wrong[2999]++;
            assertEquals(SyncFiles.DAMAGED, files.put("ann", rules, ref, 0, wrong, MAX));
            assertEquals(SyncFiles.DAMAGED, files.put("ann", rules, ref, 0, new byte[3001], MAX));
            assertEquals(content.length, upload(ann, 9));
            Device tablet = new Device("ann");
            assertFalse(tablet.files(f -> f.receive(ref, wrong)).booleanValue());
            assertFalse(tablet.files(f -> f.isHere(ref)).booleanValue());
            assertTrue(tablet.files(f -> f.receive(ref, content)).booleanValue());
            tablet.close();
            for (String odd : new String[] {null, "", "x", ref + "0", ref.replace('.', '-'), ref.substring(0, 65)}) {
                assertNull(files.read(odd));
                assertEquals(SyncFiles.NOT_READABLE, files.put("ann", rules, odd, 0, content, MAX));
            }
        } finally {
            ann.close();
            fixture.close();
        }
    }

    /// What is cleaned up on a device, and what never is.
    @ParameterizedTest
    @ValueSource(strings = {"SQLITE"})
    void aDeviceKeepsWhatIsSpokenOf(String engine) throws Exception {
        open(engine);
        Device ann = new Device("ann");
        try {
            ann.settle(server);
            String used = ann.files(f -> f.add(photo(5, 10)));
            String left = ann.files(f -> f.add(photo(6, 10)));
            String queued = ann.files(f -> f.add(photo(7, 10)));
            check(ann, "c1", queued);
            check(ann, "c1", used);
            long later = System.currentTimeMillis() + 1000;
            ann.files(f -> {
                f.collect(later);
                return null;
            });
            assertTrue(ann.files(f -> f.isHere(used)).booleanValue());
            assertTrue(ann.files(f -> f.isHere(queued)).booleanValue());
            assertFalse(ann.files(f -> f.isHere(left)).booleanValue());

            ann.files(f -> {
                f.refuse(used, "too large");
                return null;
            });
            ann.settle(server);
            assertNull(ann.files(f -> f.nextUpload(NONE)));
            assertEquals("too large", ann.files(f -> f.reason(used)));
            ann.files(f -> {
                f.retry(used);
                return null;
            });
            assertEquals(10, upload(ann, 9));
        } finally {
            ann.close();
            fixture.close();
        }
    }

    /// Two devices of different users send one file, and one of them is broken.
    @ParameterizedTest
    @ValueSource(strings = {"SQLITE", "POSTGRES", "MYSQL", "SQLSERVER", "ORACLE"})
    void anotherUsersBadPartIsNotHeldAgainstThisOne(String engine) throws Exception {
        open(engine);
        Device ann = new Device("ann");
        Device bob = new Device("bob");
        try {
            ann.settle(server);
            bob.settle(server);
            byte[] content = photo(6, 2000);
            String ref = ann.files(f -> f.add(content));
            check(ann, "c1", ref);
            check(bob, "c2", ref);
            ann.settle(server);
            bob.settle(server);
            byte[] wrong = photo(7, 1000);
            assertEquals(1000, files.put("bob", rules, ref, 0, wrong, MAX));
            byte[] rest = Arrays.copyOfRange(content, 1000, 2000);
            assertEquals(0, files.put("ann", rules, ref, 1000, rest, MAX), "ann is to start over");
            assertEquals(1000, files.put("ann", rules, ref, 0, Arrays.copyOf(content, 1000), MAX));
            assertEquals(2000, files.put("ann", rules, ref, 1000, rest, MAX));
            assertArrayEquals(content, files.read(ref));
        } finally {
            ann.close();
            bob.close();
            fixture.close();
        }
    }

    @ParameterizedTest
    @ValueSource(strings = {"SQLITE", "POSTGRES", "MYSQL", "SQLSERVER", "ORACLE"})
    void theServerStoresAFileADeviceSentBadly(String engine) throws Exception {
        open(engine);
        Device ann = new Device("ann");
        try {
            ann.settle(server);
            byte[] content = photo(9, 2000);
            String ref = ann.files(f -> f.add(content));
            check(ann, "c1", ref);
            ann.settle(server);
            assertEquals(1000, files.put("ann", rules, ref, 0, photo(10, 1000), MAX));
            assertEquals(ref, files.store(content));
            assertArrayEquals(content, files.read(ref));
        } finally {
            ann.close();
            fixture.close();
        }
    }

    @ParameterizedTest
    @ValueSource(strings = "SQLITE")
    void aRuleThatThrowsDoesNotStopTheFiles(String engine) throws Exception {
        open(engine);
        Device ann = new Device("ann");
        try {
            ann.settle(server);
            byte[] content = photo(11, 100);
            String ref = ann.files(f -> f.add(content));
            check(ann, "c1", ref);
            ann.settle(server);
            Fixture.Rules broken = new Fixture.Rules() {
                @Override
                public void fileArrived(String user, String reference, Collection<?> rows) {
                    throw new IllegalStateException("a rule with a bug");
                }
            };
            assertEquals(100, files.put("ann", broken, ref, 0, content, MAX));
        } finally {
            ann.close();
            fixture.close();
        }
    }

    /// Stored again it is about to be used, however long it has been there.
    @ParameterizedTest
    @ValueSource(strings = {"SQLITE", "POSTGRES", "MYSQL", "SQLSERVER", "ORACLE"})
    void aFileStoredAgainIsNew(String engine) throws Exception {
        open(engine);
        try {
            String made = files.store(photo(8, 3000));
            Thread.sleep(1100);
            assertEquals(made, files.store(photo(8, 3000)));
            server.prune(600);
            assertNotNull(files.read(made));
            Thread.sleep(700);
            server.prune(600);
            assertNull(files.read(made));
        } finally {
            fixture.close();
        }
    }
}
