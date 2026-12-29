/*
 * Copyright (c) 2026, Codename One and/or its affiliates.
 *
 * Permission is hereby granted, free of charge, to any person obtaining a copy
 * of this software and associated documentation files (the "Software"), to
 * deal in the Software without restriction, including without limitation the
 * rights to use, copy, modify, merge, publish, distribute, sublicense, and/or
 * sell copies of the Software, and to permit persons to whom the Software is
 * furnished to do so.
 *
 * THE SOFTWARE IS PROVIDED "AS IS", WITHOUT WARRANTY OF ANY KIND, EXPRESS OR
 * IMPLIED, INCLUDING BUT NOT LIMITED TO THE WARRANTIES OF MERCHANTABILITY,
 * FITNESS FOR A PARTICULAR PURPOSE AND NONINFRINGEMENT. IN NO EVENT SHALL THE
 * AUTHORS OR COPYRIGHT HOLDERS BE LIABLE FOR ANY CLAIM, DAMAGES OR OTHER
 * LIABILITY, WHETHER IN AN ACTION OF CONTRACT, TORT OR OTHERWISE, ARISING
 * FROM, OUT OF OR IN CONNECTION WITH THE SOFTWARE OR THE USE OR OTHER DEALINGS
 * IN THE SOFTWARE.
 */
package com.codenameone.examples.fieldline.field;

import com.codename1.backend.ResponseStatusException;
import com.codename1.backend.DataIntegrityViolationException;
import com.codename1.backend.ConcurrencyFailureException;
import com.codename1.backend.DataSource;
import com.codename1.backend.TransactionException;
import com.codename1.backend.Transactions;
import com.codename1.backend.annotations.Autowired;
import com.codename1.backend.test.BackendTest;
import com.codename1.orm.session.OptimisticLockException;
import com.codename1.orm.session.PersistenceException;
import com.codenameone.examples.fieldline.api.ScheduleRunDto;
import com.codenameone.examples.fieldline.domain.Job;
import com.codenameone.examples.fieldline.repository.JobRepository;

import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.util.HashMap;
import java.util.Map;
import java.util.Objects;

import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/// The plan and the phones change the same jobs, so one of them can come second.
@BackendTest
class PlannerRetryTest {
    @Autowired
    private Planner planner;
    @Autowired
    private JobRepository jobs;
    @Autowired
    private DataSource db;

    private int run(final int failures, final PersistenceException error) throws IOException {
        final int[] runs = new int[1];
        planner.publish(new Planner.Change() {
            @Override
            public ScheduleRunDto run() {
                if (runs[0]++ < failures) {
                    throw error;
                }
                return null;
            }
        });
        return runs[0];
    }

    @Test
    void aPlanThatCameSecondIsMadeAgain() throws Exception {
        assertEquals(3, run(2, new OptimisticLockException("stale")));
        assertEquals(2, run(1, new PersistenceException("no", new ConcurrencyFailureException("deadlock"))));
        assertThrows(OptimisticLockException.class, () -> run(4, new OptimisticLockException("stale")));
        assertThrows(PersistenceException.class, () -> run(1, new PersistenceException("no", new IOException("full"))));
    }

    /// A saved row is written at the commit when nothing asks for it earlier.
    @Test
    void aJobThatIsStaleAtTheCommitIsAConflictToo() throws Exception {
        final String id = jobs.findAll().get(0).getId();
        final int[] runs = new int[1];
        planner.publish(new Planner.Change() {
            @Override
            public ScheduleRunDto run() throws IOException {
                final boolean stale = runs[0]++ == 0;
                try {
                    Transactions.execute(new Transactions.Work() {
                        @Override
                        public Object run() throws Exception {
                            Job job = jobs.findById(id);
                            job.setNotes("run " + runs[0]);
                            jobs.save(job);
                            if (stale) {
                                db.execute("UPDATE job SET version = version + 1 WHERE id = ?", new Object[] {id});
                            }
                            return null;
                        }
                    });
                } catch (TransactionException error) {
                    assertTrue(new Conflicts().changed(error).startsWith("Somebody changed this"));
                    throw error;
                } catch (IOException error) {
                    throw error;
                } catch (Exception error) {
                    throw new IllegalStateException(error);
                }
                return null;
            }
        });
        assertEquals(2, runs[0]);
        assertEquals("run 2", jobs.findById(id).getNotes());
    }

    /// Whoever saved something is not told to do it again.
    @Test
    void aRepairThatKeepsComingSecondIsLeftToTheNextRun() throws Exception {
        for (final Exception error : new Exception[] {new OptimisticLockException("stale"),
            new ConcurrencyFailureException("deadlock"), new IOException("disk full")}) {
            final int[] runs = new int[1];
            Planner.Change body = new Planner.Change() {
                @Override
                public ScheduleRunDto run() throws IOException {
                    runs[0]++;
                    if (error instanceof IOException) {
                        throw (IOException) error;
                    }
                    throw (RuntimeException) error;
                }
            };
            if (Conflicts.isOne(error)) {
                planner.repair("TEST", body);
                assertEquals(4, runs[0]);
            } else {
                assertThrows(IOException.class, () -> planner.repair("TEST", body));
                assertEquals(1, runs[0]);
            }
        }
    }

    /// Each job it writes is one that a phone's change could collide with.
    @Test
    void onlyJobsThatMoveAreWritten() throws Exception {
        planner.optimize("test");
        Map<String, Job> before = new HashMap<String, Job>();
        for (Job job : jobs.findAll()) {
            before.put(job.getId(), job);
        }
        planner.optimize("test");
        int same = 0;
        for (Job job : jobs.findAll()) {
            Job was = before.get(job.getId());
            if (was.getPlannedStart() == job.getPlannedStart() && Objects.equals(was.getTechId(), job.getTechId())
                    && was.getPlannedEnd() == job.getPlannedEnd() && was.getSequence() == job.getSequence()
                    && was.getTravelBefore() == job.getTravelBefore() && was.getStatus().equals(job.getStatus())
                    && Objects.equals(was.getUnassignedReason(), job.getUnassignedReason())
                    && Objects.equals(was.getPreviousTechId(), job.getPreviousTechId())) {
                assertEquals(was.getVersion(), job.getVersion(), job.getId());
                same++;
            }
        }
        assertTrue(same > 0);
    }

    /// The second of two who sign at once finds out as the transaction ends.
    @Test
    void aSecondSignatureIsAConflict() {
        for (RuntimeException twice : new RuntimeException[] {
            new TransactionException("no", new DataIntegrityViolationException("duplicate key")),
            new PersistenceException("no", new DataIntegrityViolationException("duplicate key"))}) {
            RuntimeException told = Jobs.signedMeanwhile(twice);
            assertEquals(409, ((ResponseStatusException) told).getStatus());
            assertTrue(told.getMessage().contains("already signed"));
        }
        RuntimeException other = new TransactionException("no", new java.io.IOException("disk full"));
        assertSame(other, Jobs.signedMeanwhile(other));
    }
}
