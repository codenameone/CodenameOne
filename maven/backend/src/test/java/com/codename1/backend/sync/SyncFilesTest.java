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
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.codename1.backend.sync.Fixture.Check;
import com.codename1.backend.sync.Fixture.Job;
import com.codename1.impl.orm.SessionImpl;
import com.codename1.impl.orm.SqlAccess;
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
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

/// Photos beside the rows, between the device's own store and the server's.
class SyncFilesTest {
    private static final List<String> NONE = Collections.<String>emptyList();
    private static final long MAX = 10 * 1024 * 1024;
    private static final int P = SyncFiles.MIN_PART;

    private Fixture fixture;
    private Fixture.Rules rules;
    private SyncServer server;
    private SyncFiles files;

    private void open(String engine) throws Exception {
        fixture = new Fixture(engine);
        rules = new Fixture.Rules();
        server = SyncServer.open(fixture.entities, rules);
        files = new SyncFiles(fixture.entities);
        fixture.write(s -> {
            for (String tech : new String[] {"ann", "bob"}) {
                Job job = new Job();
                job.id = "job-" + tech;
                job.tech = tech;
                s.persist(job);
            }
        });
    }

    @AfterEach
    void close() {
        if (fixture != null) {
            fixture.close();
        }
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
            if (part == null || !device.files(f -> f.receive(ref, f.have(ref), part)).booleanValue()) {
                return false;
            }
        }
        return true;
    }

    @ParameterizedTest
    @ValueSource(strings = {"SQLITE", "POSTGRES", "MYSQL", "SQLSERVER", "ORACLE"})
    void aPictureGoesFromDeviceToDevice(String engine) throws Exception {
        Transfer.run(engine);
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
            assertTrue(tablet.files(f -> f.receive(ref, 0, first)).booleanValue());
            // Once more, from a request that was under way when the app opened its sync
            // anew: it is not what comes next.
            assertTrue(tablet.files(f -> f.receive(ref, 0, first)).booleanValue());
            assertEquals(first.length, tablet.files(f -> f.have(ref)).longValue());
            // An answer with nothing in it takes nothing away.
            assertFalse(tablet.files(f -> f.receive(ref, f.have(ref), new byte[0])).booleanValue());
            assertEquals(first.length, tablet.files(f -> f.have(ref)).longValue());
            assertNull(tablet.files(f -> f.read(ref)));
            assertTrue(download(tablet, ref));
            assertArrayEquals(content, tablet.files(f -> f.read(ref)));
            assertNull(tablet.files(f -> f.nextDownload(NONE)));
            assertNull(files.get("bob", rules, ref, 0));

            // The job goes to bob, and the photo with it.
            fixture.write(s -> s.find(Job.class, "job-ann").tech = "bob");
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
            byte[] content = photo(3, 5 * P);
            String ref = ann.files(f -> f.add(content));
            check(ann, "c1", ref);
            ann.settle(server);
            Callable<Long> sender = () -> {
                long at = 0;
                for (int tries = 0; at < content.length; tries++) {
                    assertTrue(tries < 100, "still at " + at);
                    at = files.put("ann", rules, ref, at, Arrays.copyOfRange(content, (int) at, (int) at + P), MAX);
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
            try {
                assertFalse(tablet.files(f -> f.receive(ref, f.have(ref), new byte[0])).booleanValue());
                assertFalse(tablet.files(f -> f.receive(ref, 0, wrong)).booleanValue());
                assertFalse(tablet.files(f -> f.isHere(ref)).booleanValue());
                assertTrue(tablet.files(f -> f.receive(ref, 0, content)).booleanValue());
            } finally {
                tablet.close();
            }
            for (String odd : new String[] {null, "", "x", ref + "0", ref.replace('.', '-'), ref.substring(0, 65)}) {
                assertNull(files.read(odd));
                assertEquals(SyncFiles.NOT_READABLE, files.put("ann", rules, odd, 0, content, MAX));
            }
        } finally {
            ann.close();
        }
    }

    /// A part that was under way when the account went brings the name back.
    @Test
    void whoSentAFileIsForgottenAsWell() throws Exception {
        open("SQLITE");
        // Any name can be one, also what looks like a mark of ours.
        Device ann = new Device("|");
        try {
            ann.settle(server);
            ann.edit(s -> {
                Job job = new Job();
                job.id = "job-|";
                job.tech = "|";
                s.persist(job);
            });
            byte[] content = photo(4, 3 * P);
            String ref = ann.files(f -> f.add(content));
            check(ann, "c1", ref);
            ann.settle(server);
            assertEquals(SyncFiles.DAMAGED, files.put("|", rules, ref, 0, new byte[3 * P], MAX));
            assertEquals(SyncFiles.PART_TOO_LARGE, files.put("|", rules, ref, 0, new byte[SyncFiles.MAX_PART + 1], MAX));
            assertEquals(P, files.put("|", rules, ref, 0, Arrays.copyOf(content, P), MAX));
            assertEquals(1, senders());
            SyncServer.forgetUser(fixture.entities, "|");
            assertEquals(0, senders());
            assertEquals(2 * P, files.put("|", rules, ref, P, Arrays.copyOfRange(content, P, 2 * P), MAX));
            assertEquals(0, senders());
            assertEquals(3 * P, files.put("|", rules, ref, 2 * P, Arrays.copyOfRange(content, 2 * P, 3 * P), MAX));
            fixture.forget(ref);
            assertEquals(P, files.put("|", rules, ref, 0, Arrays.copyOf(content, P), MAX));
            assertEquals(1, senders());
            fixture.write(s -> {
                for (String table : new String[] {SyncLog.APPLIED + " SET applied = applied",
                    SyncFiles.FILES + " SET created = created"}) {
                    s.sqlAccess().execute("UPDATE " + table + " - 700000", new Object[0]);
                }
            });
            server.prune(1000L * 60 * 60);
            assertEquals(0, senders());
        } finally {
            ann.close();
        }
    }

    private int senders() throws Exception {
        Session s = fixture.entities.openSession();
        try {
            return ((Number) ((com.codename1.impl.orm.SessionImpl) s).sqlAccess().query("SELECT COUNT(*) FROM "
                    + SyncFiles.FILES + " WHERE sender IS NOT NULL", new Object[0],
                    new int[] {com.codename1.impl.orm.Attribute.BIGINT}).get(0)[0]).intValue();
        } finally {
            s.close();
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
            byte[] content = photo(6, 2 * P);
            String ref = ann.files(f -> f.add(content));
            check(ann, "c1", ref);
            check(bob, "c2", ref);
            ann.settle(server);
            bob.settle(server);
            byte[] wrong = photo(7, P);
            assertEquals(P, files.put("bob", rules, ref, 0, wrong, MAX));
            byte[] rest = Arrays.copyOfRange(content, P, 2 * P);
            assertEquals(0, files.put("ann", rules, ref, P, rest, MAX), "ann is to start over");
            assertEquals(P, files.put("ann", rules, ref, 0, Arrays.copyOf(content, P), MAX));
            assertEquals(2 * P, files.put("ann", rules, ref, P, rest, MAX));
            assertArrayEquals(content, files.read(ref));
        } finally {
            ann.close();
            bob.close();
        }
    }

    @ParameterizedTest
    @ValueSource(strings = {"SQLITE", "POSTGRES", "MYSQL", "SQLSERVER", "ORACLE"})
    void theServerStoresAFileADeviceSentBadly(String engine) throws Exception {
        open(engine);
        Device ann = new Device("ann");
        try {
            ann.settle(server);
            byte[] content = photo(9, 2 * P);
            String ref = ann.files(f -> f.add(content));
            check(ann, "c1", ref);
            ann.settle(server);
            assertEquals(P, files.put("ann", rules, ref, 0, photo(10, P), MAX));
            assertEquals(ref, files.store(content));
            assertArrayEquals(content, files.read(ref));
        } finally {
            ann.close();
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
        }
    }

    private static final long HOUR = 60L * 60 * 1000;

    /// Makes a file look as if it had come long ago.
    private void age(String ref) throws Exception {
        fixture.write(s -> {
            SqlAccess sql = s.sqlAccess();
            sql.execute("UPDATE " + sql.quote(SyncFiles.FILES) + " SET " + sql.quote("created") + " = 1 WHERE "
                    + sql.quote("ref") + " = ?", new Object[] {ref});
        });
    }

    /// Stored again it is about to be used, however long it has been there.
    @ParameterizedTest
    @ValueSource(strings = {"SQLITE", "POSTGRES", "MYSQL", "SQLSERVER", "ORACLE"})
    void aFileStoredAgainIsNew(String engine) throws Exception {
        open(engine);
        byte[] content = photo(8, 3000);
        String made = files.store(content);
        age(made);
        assertEquals(made, files.store(content));
        server.prune(HOUR);
        assertNotNull(files.read(made));
        age(made);
        server.prune(HOUR);
        assertNull(files.read(made));

        // One of which only a part arrived long ago.
        fixture.write(s -> {
            SqlAccess sql = s.sqlAccess();
            sql.execute("INSERT INTO " + sql.quote(SyncFiles.FILES) + " (" + sql.quote("ref") + ", "
                    + sql.quote("received") + ", " + sql.quote("created") + ", " + sql.quote("sender")
                    + ") VALUES (?, 0, 1, ?)", new Object[] {made, "ann"});
        });
        assertEquals(made, files.store(content));
        server.prune(HOUR);
        assertNotNull(files.read(made));
    }

    /// The clean-up is deleting it at that moment.
    @ParameterizedTest
    @ValueSource(strings = {"POSTGRES", "MYSQL", "SQLSERVER", "ORACLE"})
    void aFileStoredWhileItIsDeletedIsThere(String engine) throws Exception {
        open(engine);
        byte[] content = photo(24, 3000);
        String made = files.store(content);
        ExecutorService threads = Executors.newFixedThreadPool(1);
        Session s = fixture.entities.openSession();
        try {
            s.beginTransaction();
            SqlAccess sql = ((SessionImpl) s).sqlAccess();
            for (String table : new String[] {SyncFiles.FILES, SyncFiles.PARTS}) {
                sql.execute("DELETE FROM " + sql.quote(table) + " WHERE " + sql.quote("ref") + " = ?",
                        new Object[] {made});
            }
            java.util.concurrent.CountDownLatch started = new java.util.concurrent.CountDownLatch(1);
            Future<String> stored = threads.submit(() -> {
                started.countDown();
                return files.store(content);
            });
            assertTrue(started.await(30, java.util.concurrent.TimeUnit.SECONDS));
            Thread.sleep(500);
            assertFalse(stored.isDone(), "It did not wait for the deletion");
            s.commitTransaction();
            assertEquals(made, stored.get(30, java.util.concurrent.TimeUnit.SECONDS));
        } finally {
            s.close();
            threads.shutdownNow();
        }
        assertArrayEquals(content, files.read(made));
    }

    /// One picture of two rows is one file: it is sent once, and it stays as long
    /// as one of them does.
    @ParameterizedTest
    @ValueSource(strings = {"SQLITE"})
    void aFileOfTwoRows(String engine) throws Exception {
        open(engine);
        Device ann = new Device("ann");
        try {
            ann.settle(server);
            byte[] content = photo(9, 3000);
            String ref = ann.files(f -> f.add(content));
            assertEquals(ref, ann.files(f -> f.add(content)));
            check(ann, "c1", ref);
            check(ann, "c2", ref);
            ann.settle(server);
            assertEquals(1, ann.files(f -> f.pending()).intValue());
            assertEquals(3000, upload(ann, 1));
            assertEquals(0, ann.files(f -> f.pending()).intValue());
            assertEquals(Arrays.asList("ann " + ref), rules.arrived);
            ann.edit(session -> session.remove(session.find(Check.class, "c1")));
            ann.settle(server);
            ann.execute("UPDATE cn1_sync_file SET created = 1, unused = 1");
            collect(ann);
            age(ref);
            server.prune(HOUR);
            assertArrayEquals(content, ann.files(f -> f.read(ref)));
            assertArrayEquals(content, files.read(ref));
        } finally {
            ann.close();
        }
    }

    /// What the server stored has no limit, and a device that has it asks whether
    /// it is there still.
    @ParameterizedTest
    @ValueSource(strings = {"SQLITE"})
    void aFileThatIsHereIsNotTooLarge(String engine) throws Exception {
        open(engine);
        Device ann = new Device("ann");
        try {
            ann.settle(server);
            String made = files.store(photo(15, 3000));
            check(ann, "c1", made);
            ann.settle(server);
            assertEquals(3000, files.put("ann", rules, made, 3000, new byte[0], 1000));
        } finally {
            ann.close();
        }
    }

    /// A row lets go of a file that came long ago: it is kept as long again, for
    /// somebody to put it back.
    @ParameterizedTest
    @ValueSource(strings = {"SQLITE", "POSTGRES", "MYSQL", "SQLSERVER", "ORACLE"})
    void aFileIsKeptForATimeAfterItsLastRow(String engine) throws Exception {
        open(engine);
        Device ann = new Device("ann");
        try {
            ann.settle(server);
            for (boolean deleted : new boolean[] {false, true}) {
                String made = files.store(photo(deleted ? 16 : 17, 3000));
                check(ann, "c1", made);
                ann.settle(server);
                age(made);
                server.prune(HOUR);
                assertNotNull(files.read(made));
                if (deleted) {
                    ann.edit(session -> session.remove(session.find(Check.class, "c1")));
                } else {
                    check(ann, "c1", null);
                }
                ann.settle(server);
                server.prune(HOUR);
                assertNotNull(files.read(made));
                age(made);
                server.prune(HOUR);
                assertNull(files.read(made));
            }
        } finally {
            ann.close();
        }
    }

    /// A row begins to refer to a file that came long ago while the server clears up,
    /// which cannot see that row yet.
    @ParameterizedTest
    @ValueSource(strings = {"POSTGRES", "MYSQL", "SQLSERVER", "ORACLE"})
    void aFileIsNotDeletedUnderARowThatIsAboutToReferToIt(String engine) throws Exception {
        open(engine);
        final String made = files.store(photo(18, 3000));
        age(made);
        ExecutorService threads = Executors.newSingleThreadExecutor();
        try {
            final List<Future<?>> pruned = new java.util.ArrayList<Future<?>>();
            com.codename1.backend.Transactions.execute(() -> {
                fixture.write(s -> {
                    Check check = new Check();
                    check.id = "c1";
                    check.job = "job-ann";
                    check.photo = made;
                    s.persist(check);
                });
                com.codename1.impl.backend.BackendAccess access = com.codename1.impl.backend.BackendAccess.get();
                final com.codename1.impl.backend.BackendAccess.CommitStep step = access.commitStep();
                access.atCommit(new com.codename1.impl.backend.BackendAccess.CommitStep() {
                    @Override
                    public void record() throws java.io.IOException {
                        step.record();
                        // All was recorded, and nothing is committed.
                        fixture.write(s -> assertNotEquals("1", String.valueOf(s.sqlAccess().query("SELECT "
                                + s.sqlAccess().quote("created") + " FROM " + s.sqlAccess().quote(SyncFiles.FILES),
                                new Object[0], new int[] {com.codename1.impl.orm.Attribute.BIGINT}).get(0)[0])));
                        java.util.concurrent.CountDownLatch begun = new java.util.concurrent.CountDownLatch(1);
                        pruned.add(threads.submit((Callable<Object>) () -> {
                            begun.countDown();
                            server.prune(HOUR);
                            return null;
                        }));
                        try {
                            assertTrue(begun.await(60, java.util.concurrent.TimeUnit.SECONDS));
                            pruned.get(0).get(1, java.util.concurrent.TimeUnit.SECONDS);
                        } catch (java.util.concurrent.TimeoutException waits) {
                            // For the row of the file, until the commit.
                        } catch (Exception error) {
                            throw new AssertionError(error);
                        }
                    }

                    @Override
                    public void committed() {
                        step.committed();
                    }
                });
                return null;
            });
            pruned.get(0).get(60, java.util.concurrent.TimeUnit.SECONDS);
            assertNotNull(files.read(made));
        } finally {
            SyncServerTest.end(threads);
        }
    }

    /// A row of a tenant has the same picture as the one that is sent for no tenant.
    @ParameterizedTest
    @ValueSource(strings = {"SQLITE"})
    void aTenantsRowDoesNotKeepTheRulesFromAFile(String engine) throws Exception {
        open(engine);
        com.codename1.impl.orm.Models.register(new Fixture.JobModel() {
            @Override
            public int tenantIndex() {
                return 3;
            }

            @Override
            public boolean syncFile(int index) {
                return index == 1;
            }
        });
        Fixture.Rules everybody = new Fixture.Rules() {
            @Override
            public java.util.Collection<String> scopesFor(String user, Session session) {
                return Collections.singletonList("all");
            }

            @Override
            public java.util.Collection<String> scopesOf(Object row, Session session) {
                return Collections.singletonList("all");
            }
        };
        server = SyncServer.open(fixture.entities, everybody);
        byte[] content = photo(18, 3000);
        String ref = com.codename1.impl.orm.sync.SyncCodec.fileReference(content);
        com.codename1.backend.tenancy.TenantContext.runAs("a", () -> {
            fixture.write(s -> {
                Job job = new Job();
                job.id = "of-a";
                job.title = ref;
                s.persist(job);
            });
            return null;
        });
        fixture.write(s -> {
            Check check = new Check();
            check.id = "c1";
            check.job = "none";
            check.photo = ref;
            s.persist(check);
        });
        assertEquals(3000, files.put("ann", everybody, ref, 0, content, MAX));
        assertEquals(Arrays.asList("ann " + ref), everybody.arrived);
    }

    /// A picture of last month whose row lets go of it now is kept a day from here.
    @ParameterizedTest
    @ValueSource(strings = {"SQLITE"})
    void aFileIsKeptOnTheDeviceAfterItsLastRow(String engine) throws Exception {
        open(engine);
        Device ann = new Device("ann");
        try {
            String ref = ann.files(f -> f.add(photo(25, 3000)));
            check(ann, "c1", ref);
            ann.settle(server);
            upload(ann, 9);
            ann.execute("UPDATE cn1_sync_file SET created = 1, unused = 1");
            collect(ann);
            check(ann, "c1", null);
            ann.settle(server);
            collect(ann);
            assertTrue(ann.files(f -> f.isHere(ref)).booleanValue());
            ann.execute("UPDATE cn1_sync_file SET unused = 1");
            collect(ann);
            assertFalse(ann.files(f -> f.isHere(ref)).booleanValue());
        } finally {
            ann.close();
        }
    }

    /// It is damaged here, and offered to the server that has it.
    @ParameterizedTest
    @ValueSource(strings = {"SQLITE"})
    void aDamagedFileThatWasOfferedAgainIsReadAgain(String engine) throws Exception {
        open(engine);
        Device ann = new Device("ann");
        try {
            String ref = ann.files(f -> f.add(photo(26, 3000)));
            ann.execute("UPDATE cn1_sync_file SET sent = size");
            ann.execute("DELETE FROM cn1_sync_part");
            java.io.IOException missing = org.junit.jupiter.api.Assertions.assertThrows(java.io.IOException.class,
                    () -> ann.files(f -> f.read(ref)));
            assertFalse(missing.getMessage().contains(ref), missing.getMessage());
            ann.files(f -> {
                f.forgetSent(ref);
                return null;
            });
            assertEquals(0L, ann.files(f -> f.have(ref)).longValue());
        } finally {
            ann.close();
        }
    }

    private static void collect(Device device) throws Exception {
        device.files(f -> {
            f.collect(System.currentTimeMillis() - HOUR);
            return null;
        });
    }

    /// The same picture is chosen again before its first row was ever saved.
    @ParameterizedTest
    @ValueSource(strings = {"SQLITE"})
    void whatIsAddedAgainOnTheDeviceIsNewThere(String engine) throws Exception {
        open(engine);
        Device ann = new Device("ann");
        try {
            byte[] content = photo(10, 250 * 1000);
            String ref = ann.files(f -> f.add(content));
            ann.execute("UPDATE cn1_sync_file SET created = 1, unused = 1");
            assertEquals(ref, ann.files(f -> f.add(content)));
            collect(ann);
            assertArrayEquals(content, ann.files(f -> f.read(ref)));
            ann.execute("UPDATE cn1_sync_file SET created = 1, unused = 1");
            collect(ann);
            assertFalse(ann.files(f -> f.isHere(ref)).booleanValue());

            // A database that lost a part of one: it is neither read nor sent.
            ann.settle(server);
            check(ann, "c1", ann.files(f -> f.add(content)));
            ann.settle(server);
            ann.execute("DELETE FROM cn1_sync_part WHERE start = 0");
            org.junit.jupiter.api.Assertions.assertThrows(java.io.IOException.class, () -> ann.files(f -> f.read(ref)));
            assertNull(ann.files(f -> f.nextUpload(NONE)));
            assertEquals("A part of the file is missing on this device", ann.files(f -> f.reason(ref)));
            assertEquals(Collections.singletonList(ref), ann.files(f -> f.refused()));
            // Chosen once more there is all of it again.
            assertEquals(ref, ann.files(f -> f.add(content)));
            assertArrayEquals(content, ann.files(f -> f.read(ref)));
            assertNull(ann.files(f -> f.reason(ref)));
            assertEquals(content.length, upload(ann, 9));
        } finally {
            ann.close();
        }
    }

    /// Every part asks for the next one, so files that wait must not be looked at
    /// each time.
    @ParameterizedTest
    @ValueSource(strings = {"SQLITE"})
    void whatIsUnderWayIsSentBeforeWhatWaits(String engine) throws Exception {
        open(engine);
        Device ann = new Device("ann");
        try {
            ann.settle(server);
            String waits = ann.files(f -> f.add(photo(20, 3000)));
            String large = ann.files(f -> f.add(photo(21, 300 * 1000)));
            String small = ann.files(f -> f.add(photo(22, 3000)));
            check(ann, "c2", large);
            check(ann, "c3", small);
            ann.settle(server);
            check(ann, "c1", waits);
            assertEquals(large, ann.files(f -> f.nextUpload(NONE)).ref);
            ann.execute("UPDATE cn1_sync_file SET created = 9999999999999 WHERE ref = '" + large + "'");
            assertEquals(small, ann.files(f -> f.nextUpload(NONE)).ref);
            ann.files(f -> {
                f.sent(large, FileStore.PART);
                return null;
            });
            assertEquals(large, ann.files(f -> f.nextUpload(NONE)).ref);
            assertEquals(FileStore.PART, ann.files(f -> f.nextUpload(NONE)).start);
            assertNull(ann.files(f -> f.nextUpload(Arrays.asList(large, small))));
        } finally {
            ann.close();
        }
    }

    /// Adding it failed half way in a transaction the application committed.
    @ParameterizedTest
    @ValueSource(strings = {"SQLITE"})
    void partsLeftOfAFileDoNotGetIntoTheDownload(String engine) throws Exception {
        open(engine);
        Device ann = new Device("ann");
        try {
            byte[] content = photo(23, 300 * 1000);
            String ref = ann.files(f -> f.add(content));
            ann.execute("UPDATE cn1_sync_file SET have = 0, state = 3 WHERE ref = '" + ref + "'");
            assertFalse(ann.files(f -> f.isHere(ref)).booleanValue());
            assertTrue(ann.files(f -> f.receive(ref, 0, Arrays.copyOf(content, 200 * 1000))).booleanValue());
            assertTrue(ann.files(f -> f.receive(ref, 200 * 1000, Arrays.copyOfRange(content, 200 * 1000,
                    content.length)))
                    .booleanValue());
            assertArrayEquals(content, ann.files(f -> f.read(ref)));
        } finally {
            ann.close();
        }
    }

    /// Given up it stays readable here, and chosen again it is sent after all.
    @ParameterizedTest
    @ValueSource(strings = {"SQLITE"})
    void aFileThatWasGivenUpCanBeAddedAgain(String engine) throws Exception {
        open(engine);
        Device ann = new Device("ann");
        try {
            ann.settle(server);
            byte[] content = photo(12, 200 * 1000);
            String ref = ann.files(f -> f.add(content));
            check(ann, "c1", ref);
            ann.settle(server);
            ann.files(f -> {
                f.refuse(ref, "too large");
                f.discard(ref);
                return null;
            });
            assertNull(ann.files(f -> f.reason(ref)));
            assertEquals(NONE, ann.files(f -> f.refused()));
            assertNull(ann.files(f -> f.nextUpload(NONE)));
            assertArrayEquals(content, ann.files(f -> f.read(ref)));
            assertEquals(ref, ann.files(f -> f.add(content)));
            assertArrayEquals(content, ann.files(f -> f.read(ref)));
            assertEquals(1, ann.files(f -> f.pending()).intValue());
            assertEquals(content.length, upload(ann, 9));
            assertArrayEquals(content, files.read(ref));
        } finally {
            ann.close();
        }
    }

    /// Each part is a row, and a device that asks late is told it is done.
    @ParameterizedTest
    @ValueSource(strings = {"SQLITE"})
    void partsHaveASmallestSize(String engine) throws Exception {
        open(engine);
        Device ann = new Device("ann");
        try {
            ann.settle(server);
            int whole = 128 * 1024;
            byte[] content = photo(13, whole + 10);
            String ref = ann.files(f -> f.add(content));
            check(ann, "c1", ref);
            ann.settle(server);
            assertEquals(SyncFiles.PART_TOO_SMALL, files.put("ann", rules, ref, 0, Arrays.copyOf(content, P - 1), MAX));
            assertEquals(whole - 1, files.put("ann", rules, ref, 0, Arrays.copyOf(content, whole - 1), MAX));
            // The rest of a part, and the end of the file.
            assertEquals(whole, files.put("ann", rules, ref, whole - 1,
                    Arrays.copyOfRange(content, whole - 1, whole), MAX));
            byte[] end = Arrays.copyOfRange(content, whole, whole + 10);
            assertEquals(whole + 10, files.put("ann", rules, ref, whole, end, MAX));
            assertEquals(whole + 10, files.put("ann", rules, ref, whole + 10, end, MAX));
            assertArrayEquals(content, files.read(ref));
        } finally {
            ann.close();
        }
    }

    /// The entity had a field for files once, and rows from then.
    @ParameterizedTest
    @ValueSource(strings = {"SQLITE"})
    void aRowTakesTheFilesOfAFormerFieldWithIt(String engine) throws Exception {
        open(engine);
        Device ann = new Device("ann");
        try {
            ann.settle(server);
            byte[] content = photo(14, 3000);
            String ref = ann.files(f -> f.add(content));
            check(ann, "c1", ref);
            ann.settle(server);
            upload(ann, 9);
            com.codename1.impl.orm.Models.register(new Fixture.CheckModel() {
                @Override
                public boolean syncFile(int index) {
                    return false;
                }
            });
            server.prune(-1000);
            assertNotNull(files.read(ref));
            fixture.write(s -> s.remove(s.find(Check.class, "c1")));
            server.prune(-1000);
            assertNull(files.read(ref));
        } finally {
            ann.close();
        }
    }
}
