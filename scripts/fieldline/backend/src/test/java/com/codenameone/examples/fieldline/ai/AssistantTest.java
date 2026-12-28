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
package com.codenameone.examples.fieldline.ai;

import com.codename1.backend.ConcurrencyFailureException;
import com.codename1.backend.ResponseStatusException;
import com.codename1.backend.annotations.Autowired;
import com.codename1.backend.test.BackendTest;
import com.codename1.orm.session.OptimisticLockException;
import com.codename1.orm.session.PersistenceException;
import com.codenameone.examples.fieldline.account.Accounts;
import com.codenameone.examples.fieldline.account.DemoAccounts;
import com.codenameone.examples.fieldline.api.AssistantRequestDto;
import com.codenameone.examples.fieldline.api.RegisterDto;
import com.codenameone.examples.fieldline.api.UserDto;
import com.codenameone.examples.fieldline.domain.Catalog;
import com.codenameone.examples.fieldline.domain.Job;
import com.codenameone.examples.fieldline.domain.JobCheck;
import com.codenameone.examples.fieldline.field.Conflicts;
import com.codenameone.examples.fieldline.field.Crew;
import com.codenameone.examples.fieldline.field.Horizon;
import com.codenameone.examples.fieldline.field.Planner;
import com.codenameone.examples.fieldline.repository.JobCheckRepository;
import com.codenameone.examples.fieldline.repository.JobRepository;

import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/// What the assistant's tools answer, and how a change that came second is told.
@BackendTest
class AssistantTest {
    @Autowired
    private Assistant assistant;
    @Autowired
    private Accounts accounts;
    @Autowired
    private Planner planner;
    @Autowired
    private JobRepository jobs;
    @Autowired
    private JobCheckRepository checks;

    @Test
    void aTimeIsOneOfTheDay() {
        assertEquals("10:15", planner.horizon().time(assistant.at(1, "10:15")));
        for (String wrong : new String[] {"25:00", "24:00", "9:75", "-1:30", "9", "9:x", null}) {
            assertEquals(400, assertThrows(ResponseStatusException.class, () -> assistant.at(0, wrong)).getStatus());
        }
    }

    @Test
    void twoPeopleOfOneFirstNameAreToldApart() throws Exception {
        accounts.register(new RegisterDto("zorro.a@test.example", "a-long-password", "Zorro Alba", "+15550113"));
        assertEquals("Zorro Alba", assistant.mentioned(Words.fold("Zorro is out tomorrow")).getName());
        accounts.register(new RegisterDto("zorro.b@test.example", "a-long-password", "Zorro Bern", "+15550114"));
        assertEquals("Zorro Bern", assistant.mentioned(Words.fold("Zorro Bern is out tomorrow")).getName());
        ResponseStatusException asked = assertThrows(ResponseStatusException.class,
                () -> assistant.mentioned(Words.fold("Zorro is out tomorrow")));
        assertEquals(409, asked.getStatus());
        assertTrue(asked.getMessage().contains("Zorro Alba") && asked.getMessage().contains("Zorro Bern"));
        assertNull(assistant.mentioned(Words.fold("Nobody is out tomorrow")));
        assertNull(assistant.absent(Words.fold("Nobody is out tomorrow")));
        // The whole name further on is somebody else's.
        for (String unclear : new String[] {"Zorro is out tomorrow, Zorro Bern covers", "Zorro is out"}) {
            assertEquals(409, assertThrows(ResponseStatusException.class,
                    () -> assistant.absent(Words.fold(unclear))).getStatus(), unclear);
        }
    }

    /// The plan of the wrong person must not change.
    @Test
    void theOneWhoIsOutIsMeant() throws Exception {
        accounts.register(new RegisterDto("ursa@test.example", "a-long-password", "Ursa Holt", "+15550121"));
        accounts.register(new RegisterDto("vito@test.example", "a-long-password", "Vito Holt", "+15550122"));
        for (String said : new String[] {"Have Vito cover for Ursa, who is out tomorrow", "Ursa is sick, Vito Holt covers",
                "Ursa Holt will be out", "Mark Ursa off on friday", "Vito, Ursa's off", "out tomorrow: Ursa"}) {
            assertEquals("Ursa Holt", assistant.absent(Words.fold(said)).getName(), said);
        }
        for (String said : new String[] {"Ursa is not out tomorrow", "Ursa isn't sick", "Is Ursa off tomorrow?",
                "Ursa is back from time off", "What if Ursa is out?", "Don't mark Ursa off", "Ursa cannot be out tomorrow",
                "Ursa hasn't been out", "Cancel Ursa's day off", "Could Ursa be out tomorrow", "Has Ursa called in sick",
                "Who covers for Ursa when she is off", "Can Ursa take the off-hours job", "Ursa was out yesterday",
                "Ursa is out until friday", "Ursa is out on monday and tuesday", "Who is out, Ursa"}) {
            assertNull(assistant.absent(Words.fold(said)), said);
        }
        for (String said : new String[] {"Ursa and Vito are out", "Sick today: Ursa. Vito covers",
                "Ursa is out and Vito is off", "Ursa, Vito are out", "Ursa, Vito will be out"}) {
            ResponseStatusException asked = assertThrows(ResponseStatusException.class,
                    () -> assistant.absent(Words.fold(said)), said);
            assertTrue(asked.getMessage().contains("Ursa Holt") && asked.getMessage().contains("Vito Holt"), said);
        }
    }

    @Test
    void aQuestionChangesNoPlan() throws Exception {
        accounts.register(new RegisterDto("tilda@test.example", "a-long-password", "Tilda Voss", "+15550123"));
        UserDto office = accounts.describe(DemoAccounts.DISPATCHER);
        Assistant.Turn turn = new Assistant.Turn();
        assertTrue(assistant.rules(office, new AssistantRequestDto("Tilda is out tomorrow?", null, null), turn)
                .startsWith("Who is out?"));
        assertTrue(turn.actions.isEmpty());
    }

    /// The assistant shows no more of a job than the job's own page.
    @Test
    void aJobIsShownToWhoeverHasIt() throws Exception {
        accounts.register(new RegisterDto("quill@test.example", "a-long-password", "Quill Dorn", "+15550124"));
        UserDto me = accounts.describe("quill@test.example");
        Job theirs = null;
        Job free = null;
        for (Job job : jobs.findAll()) {
            if (job.getTechId().length() == 0) {
                free = job;
            } else if (!job.getTechId().equals(me.techId())) {
                theirs = job;
            }
        }
        UserDto nobody = new UserDto(me.username(), me.displayName(), "", true, false, false, false, "", "en");
        for (UserDto user : new UserDto[] {me, nobody}) {
            for (Job job : new Job[] {theirs, free}) {
                if (job == null) {
                    continue;
                }
                String id = job.getId();
                assertEquals(403, assertThrows(ResponseStatusException.class, () -> assistant.jobDetails(user, id))
                        .getStatus());
                assertEquals("", assistant.aboutJob(user, id));
                assertNull(assistant.assetOf(user, id));
            }
        }
        assertTrue(assistant.aboutJob(accounts.describe(DemoAccounts.DISPATCHER), theirs.getId()).length() > 0);
    }

    @Test
    void whomTheCustomerDoesNotWantIsNoSubstitute() {
        int seen = 0;
        for (Job job : jobs.findAll()) {
            for (String id : Catalog.split(job.getExcludedTechs())) {
                seen++;
                assertFalse(assistant.substitutes(job.getId()).contains("(" + id + ")"), job.getId());
            }
        }
        assertTrue(seen > 0);
    }

    @Test
    void initialsAreWholeCharacters() {
        assertEquals("DO", Crew.initials("Dana Ortiz"));
        assertEquals("CH", Crew.initials("Cher"));
        assertEquals("X", Crew.initials("x"));
        String wrench = new String(Character.toChars(0x1F527));
        assertEquals(wrench + "L", Crew.initials(wrench + "y Lee"));
        assertEquals("A" + wrench, Crew.initials("a" + wrench));
    }

    /// Another name in the sentence is somebody else, also one written in full.
    @Test
    void aSentenceIsAboutWhoItNamesFirst() throws Exception {
        accounts.register(new RegisterDto("xenia@test.example", "a-long-password", "Xenia Holt", "+15550115"));
        accounts.register(new RegisterDto("yusuf@test.example", "a-long-password", "Yusuf Holt", "+15550116"));
        assertEquals("Xenia Holt",
                assistant.mentioned(Words.fold("Xenia is out tomorrow, Yusuf Holt covers")).getName());
        assertEquals("Yusuf Holt",
                assistant.mentioned(Words.fold("Yusuf is out tomorrow, give Xenia the jobs")).getName());
    }

    @Test
    void aWholeNameIsOneAndNotTheStartOfAnother() throws Exception {
        accounts.register(new RegisterDto("wanda.a@test.example", "a-long-password", "Wanda Lee", "+15550117"));
        accounts.register(new RegisterDto("wanda.b@test.example", "a-long-password", "Wanda Leeson", "+15550118"));
        assertEquals("Wanda Lee", assistant.technician("wanda lee").getName());
        assertEquals(409, assertThrows(ResponseStatusException.class, () -> assistant.technician("Wanda")).getStatus());
        // Two of the very same name are told apart by their ids.
        accounts.register(new RegisterDto("wanda.c@test.example", "a-long-password", "Wanda Lee", "+15550119"));
        String asked = assertThrows(ResponseStatusException.class,
                () -> assistant.mentioned(Words.fold("Wanda Lee is out tomorrow"))).getMessage();
        String id = asked.substring(asked.indexOf('(') + 1, asked.indexOf(')'));
        assertEquals("Wanda Lee", assistant.technician(id).getName());
        for (String said : new String[] {"Wanda Lee (" + id + ") is out tomorrow", id + " is out tomorrow"}) {
            assertEquals(id, assistant.absent(Words.fold(said)).getId(), said);
            assertEquals(id, assistant.mentioned(Words.fold(said)).getId(), said);
        }
        // The longer of two names is a name as well.
        accounts.register(new RegisterDto("wanda.d@test.example", "a-long-password", "Wanda Lee Smith", "+15550120"));
        assertEquals("Wanda Lee Smith", assistant.absent(Words.fold("Wanda Lee Smith is out")).getName());
    }

    /// The step before it stands, and is told; this one can be tried again.
    @Test
    void aRefusedStepIsAnAnswer() throws Exception {
        UserDto office = accounts.describe(DemoAccounts.DISPATCHER);
        Assistant.Turn turn = new Assistant.Turn();
        Map<String, Object> use = Diagnostician.map("id", "u1", "name", "job_details",
                "input", Diagnostician.map("job_id", "none"));
        Map<String, Object> result = assistant.step(office, use, turn);
        assertEquals("u1", result.get("tool_use_id"));
        assertEquals(Boolean.TRUE, result.get("is_error"));
        assertEquals("No job none", result.get("content"));
        assertTrue(Assistant.changed(new OptimisticLockException("stale")).contains("this step was not done"));
        PersistenceException broken = new PersistenceException("no", new IOException("disk full"));
        assertEquals(broken, assertThrows(PersistenceException.class, () -> Assistant.changed(broken)));

        JobCheck check = null;
        for (Job job : jobs.findAll()) {
            List<JobCheck> all = checks.ofJob(job.getId());
            if (!all.isEmpty()) {
                check = all.get(0);
                break;
            }
        }
        use.put("input", Diagnostician.map("job_id", check.getJobId()));
        result = assistant.step(office, use, turn);
        assertNull(result.get("is_error"));
        assertTrue(String.valueOf(result.get("content")).contains(check.getLabel()));
    }

    @Test
    void aDayHasTheJobsPlannedForIt() {
        Horizon h = planner.horizon();
        for (int day = 0; day < 3; day++) {
            String list = assistant.listJobs(day, "");
            for (Job job : jobs.inSpan(h.dayStart(day), h.dayStart(day + 1))) {
                boolean then = job.getPlannedStart() <= 0
                        || job.getPlannedStart() >= h.dayStart(day) && job.getPlannedStart() < h.dayStart(day + 1);
                assertEquals(then, list.contains(job.getId() + " | "), job.getId() + " on day " + day);
            }
        }
    }

    @Test
    void onlyAConflictIsToldAsOne() {
        Conflicts conflicts = new Conflicts();
        PersistenceException deadlock = new PersistenceException("no", new ConcurrencyFailureException("deadlock"));
        PersistenceException other = new PersistenceException("no", new IOException("disk full"));
        assertTrue(conflicts.changed(deadlock).startsWith("Somebody changed this"));
        assertTrue(conflicts.changed(new OptimisticLockException("stale")).startsWith("Somebody changed this"));
        assertFalse(Conflicts.isOne(other));
        assertEquals(other, assertThrows(PersistenceException.class, () -> conflicts.changed(other)));
    }
}
