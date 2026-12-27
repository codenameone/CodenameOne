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

import com.codename1.backend.ConcurrencyFailureException;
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
            if (was.getPlannedStart() == job.getPlannedStart() && was.getTechId().equals(job.getTechId())
                    && was.getPlannedEnd() == job.getPlannedEnd() && was.getSequence() == job.getSequence()
                    && was.getTravelBefore() == job.getTravelBefore() && was.getStatus().equals(job.getStatus())) {
                assertEquals(was.getVersion(), job.getVersion(), job.getId());
                same++;
            }
        }
        assertTrue(same > 0);
    }
}
