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

import com.codename1.backend.annotations.Autowired;
import com.codename1.backend.test.BackendTest;
import com.codenameone.examples.fieldline.account.DemoAccounts;
import com.codenameone.examples.fieldline.domain.Catalog;
import com.codenameone.examples.fieldline.domain.Job;
import com.codenameone.examples.fieldline.domain.Signature;
import com.codenameone.examples.fieldline.domain.Technician;
import com.codenameone.examples.fieldline.repository.JobRepository;
import com.codenameone.examples.fieldline.repository.ScheduleRunRepository;
import com.codenameone.examples.fieldline.repository.SignatureRepository;
import com.codenameone.examples.fieldline.repository.TechnicianRepository;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;

/// The demo week, and what a planner run leaves alone in it.
// Its own database, and so its own server: it starts from a week nobody has planned
// since, and leaves one with a technician taken out.
@BackendTest(properties = "cn1.datasource.url=:memory:")
class DemoFieldTest {
    @Autowired
    private DemoAccounts demo;
    @Autowired
    private Planner planner;
    @Autowired
    private JobRepository jobs;
    @Autowired
    private ScheduleRunRepository runs;
    @Autowired
    private SignatureRepository signatures;
    @Autowired
    private TechnicianRepository technicians;

    private String held() throws Exception {
        String out = "";
        for (Job job : jobs.findAll()) {
            if (Catalog.isHeld(job.getStatus())) {
                out += job.getPreviousTechId().equals("t110") ? "A" : job.getPreviousTechId().equals("t112") ? "B" : "?";
            }
        }
        return out.length() == 2 && out.contains("A") && out.contains("B") ? "both" : out;
    }

    private void release(String techId, boolean plan) throws Exception {
        for (Job job : jobs.findAll()) {
            if (plan || techId.equals(job.getPreviousTechId())) {
                job.setPreviousTechId("");
                job.setStatus(Catalog.UNASSIGNED);
                job.setTechId("");
                job.setPlannedStart(0);
                jobs.save(job);
            }
        }
    }

    @Test
    void aFirstStartThatWasStoppedGoesOnAndTheSignedStays() throws Exception {
        assertEquals("both", held());
        demo.seed();
        assertEquals("both", held());
        release("t112", false);
        demo.seed();
        assertEquals("both", held(), "stopped between the two");
        release("", true);
        runs.deleteAll();
        demo.seed();
        assertEquals(1, runs.count(), "stopped before there was a plan");
        assertEquals("both", held());

        Job mine = null;
        for (Job job : jobs.findAll()) {
            if ("t102".equals(job.getTechId()) && Catalog.SCHEDULED.equals(job.getStatus())) {
                mine = job;
            }
        }
        assertNotNull(mine);
        mine.setStatus(Catalog.ON_SITE);
        mine.setActualStart(System.currentTimeMillis());
        jobs.save(mine);
        Signature signature = new Signature();
        signature.setJobId(mine.getId());
        signature.setSignerName("Chris Customer");
        signature.setSignedAt(System.currentTimeMillis());
        signatures.insert(signature);
        Technician tech = technicians.findById("t102");
        tech.setActive(false);
        technicians.save(tech);
        planner.optimize("test");
        assertEquals("t102", jobs.findById(mine.getId()).getTechId());
        assertEquals(Catalog.ON_SITE, jobs.findById(mine.getId()).getStatus());
    }
}
