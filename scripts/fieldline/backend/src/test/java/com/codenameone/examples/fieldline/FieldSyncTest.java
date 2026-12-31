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
package com.codenameone.examples.fieldline;

import com.codenameone.examples.fieldline.repository.JobCheckRepository;
import com.codenameone.examples.fieldline.domain.Work;
import com.codenameone.examples.fieldline.domain.Signature;
import com.codenameone.examples.fieldline.domain.JobPhoto;
import com.codenameone.examples.fieldline.domain.JobCheck;
import com.codename1.backend.Json;
import com.codename1.backend.annotations.Autowired;
import com.codename1.backend.test.BackendTest;
import com.codename1.backend.test.MockMvc;
import com.codename1.backend.test.MockRequestBuilder;
import com.codename1.impl.orm.sync.SyncCodec;
import com.codename1.orm.session.OptimisticLockException;
import com.codenameone.examples.fieldline.account.DemoAccounts;
import com.codenameone.examples.fieldline.api.PolicyDto;
import com.codenameone.examples.fieldline.domain.Job;
import com.codenameone.examples.fieldline.field.Planner;
import com.codenameone.examples.fieldline.field.Timekeeping;
import com.codenameone.examples.fieldline.repository.JobRepository;
import com.codenameone.examples.fieldline.repository.TimeEntryRepository;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static com.codename1.backend.test.MockMvcRequestBuilders.get;
import static com.codename1.backend.test.MockMvcRequestBuilders.post;
import static com.codename1.backend.test.MockMvcRequestBuilders.put;
import static com.codename1.backend.test.MockMvcResultMatchers.status;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/// What a technician's phone may read and write through sync: their own work,
/// under the same rules as the REST calls.
@BackendTest
class FieldSyncTest {
    private static final String ME = DemoAccounts.TECHNICIAN;

    @Autowired
    private MockMvc mvc;
    @Autowired
    private JobRepository jobs;
    @Autowired
    private JobCheckRepository checks;
    @Autowired
    private TimeEntryRepository times;
    @Autowired
    private Timekeeping timekeeping;
    @Autowired
    private Planner planner;

    private static Map<String, Object> map(Object... pairs) {
        Map<String, Object> out = new LinkedHashMap<String, Object>();
        for (int iter = 0; iter < pairs.length; iter += 2) {
            out.put((String) pairs[iter], pairs[iter + 1]);
        }
        return out;
    }

    private Map sync(String user, Object... operations) throws Exception {
        List<Object> push = new ArrayList<Object>();
        if (operations.length > 0) {
            push.add(map("id", "t" + System.nanoTime(), "ops", Arrays.asList(operations)));
        }
        return Http.json(mvc, People.asTechnician(Http.body(post("/api/sync"),
                Json.write(map("scopes", map(), "push", push))), user));
    }

    private static Map<String, Object> change(String entity, String key, Object before, Object after) {
        return map("e", entity, "k", key, "b", before, "a", after);
    }

    /// The rows of an entity a phone without any receives, by key.
    private Map<String, Map> rows(String user, String entity) throws Exception {
        Map<String, Map> out = new LinkedHashMap<String, Map>();
        for (Object o : (List) sync(user).get("rows")) {
            Map row = (Map) o;
            if (entity.equals(row.get("e")) && row.get("r") != null) {
                out.put((String) row.get("k"), (Map) row.get("r"));
            }
        }
        return out;
    }

    private static Map result(Map answer) {
        return (Map) ((List) answer.get("results")).get(0);
    }

    private String refused(String user, Map<String, Object> operation) throws Exception {
        Map result = result(sync(user, operation));
        assertEquals("refused", result.get("status"), String.valueOf(operation));
        String reason = (String) result.get("reason");
        assertTrue(reason.length() > 0);
        return reason;
    }

    private void answer(String jobId) throws Exception {
        int checks = 0;
        for (Map check : rows(ME, "JobCheck").values()) {
            if (jobId.equals(check.get("jobId"))) {
                checks++;
                assertEquals("ok", result(sync(ME, change("JobCheck", (String) check.get("id"),
                        map("result", check.get("result")), map("result", "PASS")))).get("status"));
            }
        }
        assertTrue(checks > 0);
    }

    private static MockRequestBuilder send(byte[] file, String ref) {
        return People.asTechnician(put("/api/sync/file").header("X-Sync-File", ref).queryParam("at", "0")
                .contentType("application/octet-stream").content(file), ME);
    }

    private Map scheduled(String user) throws Exception {
        for (Map job : rows(user, "Job").values()) {
            if ("SCHEDULED".equals(job.get("status"))) {
                return job;
            }
        }
        throw new AssertionError(user + " has no work");
    }

    /// A request that waited on a phone while somebody else signed in there.
    @Test
    void editsOfOneTechnicianAreNotTakenFromAnother() throws Exception {
        assertEquals(ME, sync(ME).get("user"));
        mvc.perform(People.asTechnician(Http.body(post("/api/sync"),
                Json.write(map("user", "somebody@fieldline.example", "scopes", map()))), ME))
                .andExpect(status().isConflict());
    }

    @Test
    void aPhoneHoldsItsTechniciansWorkAndNobodyElses() throws Exception {
        Map<String, Map> mine = rows(ME, "Job");
        assertFalse(mine.isEmpty());
        String me = (String) mine.values().iterator().next().get("techId");
        for (Map job : mine.values()) {
            assertEquals(me, job.get("techId"));
            assertNotNull(rows(ME, "Site").get(job.get("siteId")));
        }
        assertFalse(rows(ME, "JobCheck").isEmpty());
        for (Map check : rows(ME, "JobCheck").values()) {
            assertTrue(mine.containsKey(check.get("jobId")));
        }
        // The office has no jobs of its own to carry around.
        Map office = Http.json(mvc, People.asDispatcher(Http.body(post("/api/sync"), "{}"),
                DemoAccounts.DISPATCHER));
        assertTrue(((List) office.get("rows")).isEmpty());
        assertEquals(401, Http.statusOf(mvc, Http.body(post("/api/sync"), "{}")));
    }

    @Test
    void whatWasDoneOfflineIsHeldToTheRules() throws Exception {
        Map job = scheduled(ME);
        String id = (String) job.get("id");
        Map result = result(sync(ME, change("Job", id, map("status", "SCHEDULED"), map("status", "EN_ROUTE"))));
        assertEquals("ok", result.get("status"), String.valueOf(result));
        assertEquals("EN_ROUTE", Http.json(mvc, People.asTechnician(get("/api/jobs/" + id), ME)).get("status"));

        refused(ME, change("Job", id, map("status", "EN_ROUTE"), map("status", "SCHEDULED")));
        assertEquals(Work.INCOMPLETE, refused(ME, change("Job", id, map("status", "EN_ROUTE"), map("status", "COMPLETED"))));
        String now = String.valueOf(System.currentTimeMillis());
        String open = refused(ME, change("Job", id, map("status", "EN_ROUTE", "actualStart", "0", "actualEnd", "0"),
                map("status", "COMPLETED", "actualStart", now, "actualEnd", now)));
        assertTrue(open.startsWith("Answer every checklist line first"), open);
        refused(ME, change("Job", id, map("techId", job.get("techId")), map("techId", "t104")));
        refused(ME, change("Job", id, map("id", id), null));
        refused(ME, change("Site", (String) job.get("siteId"), map("name", "x"), map("name", "y")));
        Map check = null;
        for (Map c : rows(ME, "JobCheck").values()) {
            check = id.equals(c.get("jobId")) ? c : check;
        }
        refused(ME, change("JobCheck", (String) check.get("id"), map("result", ""), map("result", "MAYBE")));
        refused(ME, change("JobCheck", (String) check.get("id"), map("label", check.get("label")),
                map("label", "Nothing to do")));

        // Somebody else's.
        Map<String, Map> theirs = rows(DemoAccounts.SECOND_TECHNICIAN, "Job");
        assertFalse(theirs.isEmpty());
        for (Map other : theirs.values()) {
            refused(ME, change("Job", (String) other.get("id"), map("notes", ""), map("notes", "Mine now")));
        }
    }

    private void policy(PolicyDto p, int rounding, int autoOut) throws Exception {
        planner.changePolicy(new PolicyDto(p.breakMinutes(), p.breakAfterMinutes(), p.breakBeforeMinutes(),
                p.strictTerritories(), p.travelWeight(), p.overtimeWeight(), p.latenessWeight(), p.continuityWeight(),
                p.balanceWeight(), p.territoryWeight(), p.urgentSlaHours(), p.routineSlaHours(), p.rushAmFrom(),
                p.rushAmTo(), p.rushPmFrom(), p.rushPmTo(), p.rushExtraPct(), rounding, autoOut), "admin");
    }

    /// Of the company's rules a phone gets those it needs, and no others.
    @Test
    void thePlannersRulesStayOnTheServer() throws Exception {
        PolicyDto rules = Planner.toDto(planner.policy());
        planner.changePolicy(rules, "admin");
        Map<String, Map> clock = rows(ME, "ClockRules");
        assertEquals(1, clock.size());
        assertEquals(3, clock.values().iterator().next().size(), String.valueOf(clock));
        assertTrue(rows(ME, "PlannerPolicy").isEmpty());
        // What changes for the server's clock changes for theirs.
        int rounding = rules.timeRoundingMinutes();
        int autoOut = rules.autoClockOutHours();
        try {
            policy(rules, 10, 9);
            assertEquals(10, planner.policy().getTimeRoundingMinutes());
            assertEquals(9, planner.policy().getAutoClockOutHours());
            Map phone = rows(ME, "ClockRules").values().iterator().next();
            assertEquals("10", String.valueOf(phone.get("timeRoundingMinutes")));
            assertEquals("9", String.valueOf(phone.get("autoClockOutHours")));
        } finally {
            policy(rules, rounding, autoOut);
        }
    }

    /// The server gave up on a shift before the phone could say when it ended.
    @Test
    void aRealClockOutReplacesTheAssumedOne() throws Exception {
        String me = (String) scheduled(ME).get("techId");
        long hour = 3600000L;
        long began = System.currentTimeMillis() / hour * hour - 30 * hour;
        String start = String.valueOf(began);
        for (String[] entry : new String[][] {{"te-sync-6", "SHIFT"}, {"te-sync-7", "JOB"}}) {
            assertEquals("ok", result(sync(ME, change("TimeEntry", entry[0], null, map("id", entry[0], "techId", me,
                    "kind", entry[1], "jobId", "", "startAt", start, "endAt", "0")))).get("status"));
        }
        timekeeping.clockedInAt(me);
        long assumed = times.findById("te-sync-6").getEndAt();
        assertTrue(assumed > began + 9 * hour);
        assertEquals(assumed, times.findById("te-sync-7").getEndAt());

        String real = String.valueOf(began + 9 * hour);
        for (String id : new String[] {"te-sync-6", "te-sync-7"}) {
            assertEquals("ok", result(sync(ME, change("TimeEntry", id, map("endAt", "0"), map("endAt", real))))
                    .get("status"));
            assertEquals(began + 9 * hour, times.findById(id).getEndAt());
            refused(ME, change("TimeEntry", id, map("endAt", real), map("endAt", String.valueOf(began + hour))));
        }
    }

    @Test
    void onlyOwnAndPlausibleTime() throws Exception {
        String me = (String) scheduled(ME).get("techId");
        long now = System.currentTimeMillis();
        Map<String, Object> span = map("id", "te-sync-1", "techId", me, "kind", "SHIFT", "jobId", "",
                "startAt", String.valueOf(now - 3600000), "endAt", "0");
        assertEquals("ok", result(sync(ME, change("TimeEntry", "te-sync-1", null, span))).get("status"));
        assertEquals("ok", result(sync(ME, change("TimeEntry", "te-sync-1", map("endAt", "0"),
                map("endAt", String.valueOf(now))))).get("status"));
        refused(ME, change("TimeEntry", "te-sync-1", map("endAt", String.valueOf(now)),
                map("endAt", String.valueOf(now - 60000))));
        refused(ME, change("TimeEntry", "te-sync-1", map("endAt", String.valueOf(now)), map("endAt", "0")));
        refused(ME, change("TimeEntry", "te-sync-1", map("startAt", span.get("startAt")),
                map("startAt", String.valueOf(now - 9 * 3600000L))));
        Map<String, Object> other = map("id", "te-sync-2", "techId", "t104", "kind", "SHIFT", "jobId", "",
                "startAt", String.valueOf(now), "endAt", "0");
        refused(ME, change("TimeEntry", "te-sync-2", null, other));
        other.put("techId", me);
        other.put("startAt", String.valueOf(now + 86400000L));
        refused(ME, change("TimeEntry", "te-sync-2", null, other));
        // One that began again in 2020, whose hours nobody would find.
        other.put("startAt", "1577880000000");
        refused(ME, change("TimeEntry", "te-sync-2", null, other));
        other.put("startAt", "-1");
        refused(ME, change("TimeEntry", "te-sync-2", null, other));
    }

    private Map<String, Object> signature(String job, String signer, int size) throws Exception {
        return map("jobId", job, "signerName", signer, "png", SyncCodec.fileReference(new byte[size]), "signedAt",
                String.valueOf(System.currentTimeMillis()), "lat", "0", "lng", "0", "reportHash", "x");
    }

    /// What the customer signed stays as it was, whoever writes and whatever with.
    @Test
    void aSignedRecordIsClosed() throws Exception {
        Map job = scheduled(ME);
        String id = (String) job.get("id");
        String now = String.valueOf(System.currentTimeMillis());
        refused(ME, change("Signature", id, null, signature(id, "Ann Customer", 300)));
        Map result = result(sync(ME, change("Job", id, map("status", "SCHEDULED", "actualStart", "0"),
                map("status", "ON_SITE", "actualStart", now))));
        assertEquals("ok", result.get("status"), String.valueOf(result));
        refused(ME, change("Signature", id, null, signature(id, "", 300)));
        refused(ME, change("Signature", id, null, signature(id, "Ann Customer", 300001)));
        for (String time : new String[] {"0", "1577880000000", String.valueOf(System.currentTimeMillis() + 7200000L)}) {
            Map<String, Object> wrong = signature(id, "Ann Customer", 300);
            wrong.put("signedAt", time);
            refused(ME, change("Signature", id, null, wrong));
        }
        Map<String, Object> nowhere = signature(id, "Ann Customer", 300);
        nowhere.put("lat", "999");
        refused(ME, change("Signature", id, null, nowhere));
        nowhere = signature(id, "Ann Customer", 300);
        nowhere.put("png", String.valueOf(nowhere.get("png")).replace(".", ".0"));
        refused(ME, change("Signature", id, null, nowhere));
        answer(id);
        // The customer signs a record with a note this server has not got yet.
        Map<String, Object> signature = signature(id, "Ann Customer", 300);
        signature.put("reportHash", sealed(id, "As signed", signature));
        result = result(sync(ME, change("Signature", id, null, signature)));
        assertEquals("ok", result.get("status"), String.valueOf(result));

        refused(ME, change("Signature", id, map("signerName", "Ann Customer"), map("signerName", "Somebody")));
        refused(ME, change("Job", id, map("notes", job.get("notes")), map("notes", "Later")));
        assertEquals(refused(ME, change("Job", id, map("notes", job.get("notes")), map("notes", "Later"))),
                refused(ME, finished(job, "Later")));
        refused(ME, change("JobPhoto", "p-sync-8", null, map("id", "p-sync-8", "jobId", id, "takenAt", now, "note",
                "", "mime", "image/png", "data", SyncCodec.fileReference(new byte[9]), "diagnosis", "")));
        int checks = 0;
        for (Map check : rows(ME, "JobCheck").values()) {
            if (id.equals(check.get("jobId"))) {
                checks++;
                refused(ME, change("JobCheck", (String) check.get("id"), map("result", check.get("result")),
                        map("result", "NA")));
            }
        }
        assertTrue(checks > 0);
        // What it was signed with may still arrive.
        result = result(sync(ME, finished(job, "As signed")));
        assertEquals("ok", result.get("status"), String.valueOf(result));
        assertEquals("As signed", jobs.findById(id).getNotes());
    }

    private static Map<String, Object> finished(Map job, String notes) {
        return change("Job", (String) job.get("id"),
                map("notes", job.get("notes"), "status", "ON_SITE", "actualEnd", "0"),
                map("notes", notes, "status", "COMPLETED", "actualEnd", String.valueOf(System.currentTimeMillis())));
    }

    /// The hash a phone stores with a signature, of the job with these notes.
    private String sealed(String id, String notes, Map<String, Object> signed) throws Exception {
        Job job = jobs.findById(id);
        job.setNotes(notes);
        Signature s = new Signature();
        s.setJobId(id);
        s.setSignerName((String) signed.get("signerName"));
        s.setPng((String) signed.get("png"));
        s.setSignedAt(Long.parseLong((String) signed.get("signedAt")));
        return Work.seal(job, checks.ofJob(id), Collections.<JobPhoto>emptyList(), s);
    }

    /// The planner counts a job that was begun and never ended as worked on until now.
    @Test
    void aStepComesWithItsTime() throws Exception {
        String id = (String) scheduled(ME).get("id");
        // An inspection would need a signature as well, and which one is planned
        // depends on the day.
        Job plain = jobs.findById(id);
        plain.setKind("REPAIR");
        jobs.save(plain);
        String now = String.valueOf(System.currentTimeMillis());
        refused(ME, change("Job", id, map("status", "SCHEDULED"), map("status", "ON_SITE")));
        refused(ME, change("Job", id, map("actualStart", "0"), map("actualStart", now)));
        refused(ME, change("Job", id, map("status", "SCHEDULED", "actualStart", "0", "actualEnd", "0"),
                map("status", "ON_SITE", "actualStart", now, "actualEnd", now)));
        answer(id);
        refused(ME, change("Job", id, map("status", "SCHEDULED", "actualStart", "0"),
                map("status", "COMPLETED", "actualStart", now)));
        Map result = result(sync(ME, change("Job", id, map("status", "SCHEDULED", "actualStart", "0", "actualEnd", "0"),
                map("status", "COMPLETED", "actualStart", now, "actualEnd", now))));
        assertEquals("ok", result.get("status"), String.valueOf(result));
    }

    /// Nobody has to settle what both sides agree on.
    @Test
    void aJobThatBothFinishedIsFinished() throws Exception {
        String id = (String) scheduled(ME).get("id");
        long now = System.currentTimeMillis();
        Job job = jobs.findById(id);
        job.setStatus("COMPLETED");
        job.setActualStart(now - 120000);
        job.setActualEnd(now - 60000);
        jobs.save(job);
        Map result = result(sync(ME, change("Job", id, map("status", "SCHEDULED", "actualStart", "0", "actualEnd", "0"),
                map("status", "COMPLETED", "actualStart", String.valueOf(now - 90000), "actualEnd", String.valueOf(now)))));
        assertEquals("ok", result.get("status"), String.valueOf(result));
        assertEquals(now - 60000, jobs.findById(id).getActualEnd());
        refused(ME, change("Job", id, map("notes", job.getNotes()), map("notes", "Later")));
    }

    /// The phone and the office change one job from the same version of it.
    @Test
    void whoComesSecondIsTold() throws Exception {
        String id = (String) scheduled(ME).get("id");
        Job stale = jobs.findById(id);
        assertEquals("ok", result(sync(ME, change("Job", id, map("notes", stale.getNotes()),
                map("notes", "Gate code 7")))).get("status"));
        stale.setPriority(stale.getPriority() + 1);
        assertThrows(OptimisticLockException.class, () -> jobs.save(stale));
        assertEquals("Gate code 7", jobs.findById(id).getNotes());
    }

    @Test
    void aRecordFromAPhoneIsWholeAndPlausible() throws Exception {
        Map job = scheduled(ME);
        String id = (String) job.get("id");
        StringBuilder text = new StringBuilder();
        while (text.length() <= 2000) {
            text.append("0123456789");
        }
        refused(ME, change("Job", id, map("notes", job.get("notes")), map("notes", text.toString())));
        refused(ME, change("Job", id, map("status", "SCHEDULED"), map("status", null)));
        for (String time : new String[] {"1577880000000", String.valueOf(System.currentTimeMillis() + 7200000L), "-5"}) {
            refused(ME, change("Job", id, map("status", "SCHEDULED", "actualStart", "0"),
                    map("status", "ON_SITE", "actualStart", time)));
        }
        Map<String, Object> photo = map("id", "p-sync-9", "jobId", id, "takenAt",
                String.valueOf(System.currentTimeMillis()), "note", text.toString(), "mime", "image/png", "data",
                SyncCodec.fileReference(new byte[9]), "diagnosis", "");
        refused(ME, change("JobPhoto", "p-sync-9", null, photo));
        photo.put("note", null);
        refused(ME, change("JobPhoto", "p-sync-9", null, photo));
        photo.put("note", "");
        photo.put("mime", "text/html");
        refused(ME, change("JobPhoto", "p-sync-9", null, photo));
        photo.put("mime", "image/png");
        for (String time : new String[] {"1577880000000", String.valueOf(System.currentTimeMillis() + 7200000L), "0", "-1"}) {
            Map<String, Object> wrong = new java.util.HashMap<String, Object>(photo);
            wrong.put("takenAt", time);
            refused(ME, change("JobPhoto", "p-sync-9", null, wrong));
        }
        photo.put("diagnosis", null);
        refused(ME, change("JobPhoto", "p-sync-9", null, photo));
        List<JobCheck> lines = checks.ofJob(id);
        assertFalse(lines.isEmpty());
        refused(ME, change("JobCheck", lines.get(0).getId(), map("note", lines.get(0).getNote()),
                map("note", text.toString())));
    }

    @Test
    void aPhotoIsLookedAtOnceItHasArrived() throws Exception {
        String id = (String) scheduled(ME).get("id");
        byte[] picture = java.util.Base64.getDecoder().decode(FieldTest.PIXEL);
        String ref = SyncCodec.fileReference(picture);
        Map<String, Object> none = map("id", "p-sync-0", "jobId", id, "takenAt",
                String.valueOf(System.currentTimeMillis()), "note", "", "mime", "image/png", "data", "x.5",
                "diagnosis", "");
        refused(ME, change("JobPhoto", "p-sync-0", null, none));
        Map<String, Object> photo = map("id", "p-sync-1", "jobId", id, "takenAt",
                String.valueOf(System.currentTimeMillis()), "note", "", "mime", "image/png", "data", ref,
                "diagnosis", "");
        assertEquals(404, Http.statusOf(mvc, send(picture, ref)));
        assertEquals("ok", result(sync(ME, change("JobPhoto", "p-sync-1", null, photo))).get("status"));
        List before = Http.list(mvc, People.asTechnician(get("/api/jobs/" + id + "/photos"), ME));
        assertEquals(null, ((Map) before.get(0)).get("data"));
        assertEquals(200, Http.statusOf(mvc, send(picture, ref)));

        String diagnosis = "";
        for (int iter = 0; iter < 600 && diagnosis.length() == 0; iter++) {
            Thread.sleep(50);
            Map row = rows(ME, "JobPhoto").get("p-sync-1");
            // A row that changes while an answer is made comes with the next one.
            diagnosis = row == null ? "" : (String) row.get("diagnosis");
        }
        assertTrue(diagnosis.length() > 0);
        List after = Http.list(mvc, People.asTechnician(get("/api/jobs/" + id + "/photos"), ME));
        assertEquals(FieldTest.PIXEL, ((Map) after.get(0)).get("data"));
    }
}
