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

import com.codenameone.examples.fieldline.repository.ScheduleRunRepository;
import com.codenameone.examples.fieldline.field.Planner;
import com.codenameone.examples.fieldline.domain.ScheduleRun;
import com.codename1.backend.annotations.Autowired;
import com.codename1.backend.test.BackendTest;
import com.codename1.backend.test.MockMvc;
import com.codename1.backend.test.MockRequestBuilder;
import com.codename1.backend.ResponseStatusException;
import com.codenameone.examples.fieldline.account.Accounts;
import com.codenameone.examples.fieldline.account.DemoAccounts;
import com.codenameone.examples.fieldline.api.AccountChangeDto;
import com.codenameone.examples.fieldline.api.UserDto;
import com.codenameone.examples.fieldline.field.Crew;
import org.junit.jupiter.api.Test;

import java.util.Map;
import java.util.List;

import static com.codename1.backend.test.MockMvcRequestBuilders.get;
import static com.codename1.backend.test.MockMvcRequestBuilders.post;
import static com.codename1.backend.test.MockMvcRequestBuilders.put;
import static com.codename1.backend.test.MockMvcResultMatchers.jsonPath;
import static com.codename1.backend.test.MockMvcResultMatchers.status;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/// The admin console's API: roles, suspension and the crew records.
@BackendTest
class AdminTest {
    @Autowired
    private MockMvc mvc;
    @Autowired
    private Accounts accounts;
    @Autowired
    private Crew crew;
    @Autowired
    private Planner planner;
    @Autowired
    private ScheduleRunRepository runs;

    private MockRequestBuilder as(MockRequestBuilder request, String token) {
        return request.header("Host", SignIn.HOST).header("Authorization", "Bearer " + token);
    }

    private String dispatcher() throws Exception {
        return SignIn.token(mvc, DemoAccounts.DISPATCHER, DemoAccounts.PASSWORD);
    }

    private String admin() throws Exception {
        return SignIn.token(mvc, DemoAccounts.ADMIN, DemoAccounts.PASSWORD);
    }

    @Test
    void onlyAnAdminReachesTheConsole() throws Exception {
        String dispatcher = SignIn.token(mvc, DemoAccounts.DISPATCHER, DemoAccounts.PASSWORD);
        mvc.perform(as(get("/api/admin/accounts"), dispatcher)).andExpect(status().isForbidden());
        mvc.perform(as(get("/api/admin/accounts"), admin())).andExpect(status().isOk())
                .andExpect(jsonPath("$[0].username").exists());
        // The demo crew, and whoever registered in a test before this one.
        assertTrue(Http.list(mvc, as(get("/api/admin/technicians"), admin())).size() >= 12);
    }

    @Test
    void aSuspendedAccountIsTurnedAwayAndTakenOffThePlan() throws Exception {
        String username = People.technician(accounts, "suspended");
        String token = SignIn.token(mvc, username, People.PASSWORD);
        mvc.perform(as(get("/api/my/availability"), token)).andExpect(status().isOk());

        mvc.perform(as(Http.body(post("/api/admin/accounts"), "{\"username\":\"" + username
                + "\",\"technician\":true,\"dispatcher\":false,\"admin\":false,"
                + "\"suspended\":true}"), admin()))
                .andExpect(status().isOk()).andExpect(jsonPath("$.suspended").value(true));
        // The token it already holds stops working on its next request.
        mvc.perform(as(get("/api/my/availability"), token)).andExpect(status().isUnauthorized());
        assertFalse(crew.of(username).isActive());

        mvc.perform(as(Http.body(post("/api/admin/accounts"), "{\"username\":\"" + username
                + "\",\"technician\":true,\"dispatcher\":true,\"admin\":false,"
                + "\"suspended\":false}"), admin()))
                .andExpect(status().isOk()).andExpect(jsonPath("$.dispatcher").value(true));
        assertTrue(crew.of(username).isActive());
        UserDto now = accounts.describe(username);
        assertTrue(now.dispatcher());
        assertFalse(now.suspended());
    }

    @Test
    void anAdminCannotLockThemselvesOut() throws Exception {
        mvc.perform(as(Http.body(post("/api/admin/accounts"), "{\"username\":\""
                + DemoAccounts.ADMIN + "\",\"technician\":false,\"dispatcher\":true,"
                + "\"admin\":false,\"suspended\":false}"), admin()))
                .andExpect(status().isBadRequest());
        mvc.perform(as(Http.body(post("/api/admin/accounts"), "{\"username\":\""
                + DemoAccounts.ADMIN + "\",\"technician\":false,\"dispatcher\":true,"
                + "\"admin\":true,\"suspended\":true}"), admin()))
                .andExpect(status().isBadRequest());
    }

    @Test
    void crewLimitsAreSavedAndChecked() throws Exception {
        String username = People.technician(accounts, "skilled");
        String id = crew.of(username).getId();
        mvc.perform(as(Http.body(post("/api/admin/technicians"), "{\"id\":\"" + id
                + "\",\"skills\":[\"HVAC\",\"GAS\"],\"maxDriveMinutes\":90,"
                + "\"regularMinutesPerWeek\":2400,\"maxMinutesPerWeek\":2700,\"active\":true}"),
                admin()))
                .andExpect(status().isOk()).andExpect(jsonPath("$.maxDriveMinutes").value(90));
        assertEquals(90, crew.of(username).getMaxDriveMinutes());
        // A week longer than seventy hours is a typo, not a plan.
        mvc.perform(as(Http.body(post("/api/admin/technicians"), "{\"id\":\"" + id
                + "\",\"skills\":[\"HVAC\"],\"maxDriveMinutes\":90,"
                + "\"regularMinutesPerWeek\":2400,\"maxMinutesPerWeek\":6000,\"active\":true}"),
                admin()))
                .andExpect(status().isBadRequest());
        mvc.perform(as(Http.body(post("/api/admin/technicians"), "{\"id\":\"" + id
                + "\",\"skills\":[],\"maxDriveMinutes\":90,"
                + "\"regularMinutesPerWeek\":2400,\"maxMinutesPerWeek\":2700,\"active\":true}"),
                admin()))
                .andExpect(status().isBadRequest());
        // Certificates carry an expiry, territories and the daily caps are kept.
        mvc.perform(as(Http.body(post("/api/admin/technicians"), "{\"id\":\"" + id
                + "\",\"skills\":[\"GAS\"],\"maxDriveMinutes\":90,"
                + "\"regularMinutesPerWeek\":2400,\"maxMinutesPerWeek\":2700,\"active\":true,"
                + "\"certifications\":[\"GAS_SAFE=2030-01-31\"],\"territories\":[\"NORTH\"],"
                + "\"maxJobsPerDay\":5,\"maxMinutesPerDay\":480}"), admin()))
                .andExpect(status().isOk()).andExpect(jsonPath("$.maxJobsPerDay").value(5))
                .andExpect(jsonPath("$.certifications[0]").value("GAS_SAFE=2030-01-31"));
        mvc.perform(as(Http.body(post("/api/admin/technicians"), "{\"id\":\"" + id
                + "\",\"skills\":[\"GAS\"],\"maxDriveMinutes\":90,"
                + "\"regularMinutesPerWeek\":2400,\"maxMinutesPerWeek\":2700,\"active\":true,"
                + "\"certifications\":[\"GAS_SAFE=next spring\"]}"), admin()))
                .andExpect(status().isBadRequest());
    }

    @Test
    void thePolicyIsAdminOnlyAndValidated() throws Exception {
        mvc.perform(as(get("/api/admin/policy"), admin())).andExpect(status().isOk())
                .andExpect(jsonPath("$.breakMinutes").value(30));
        mvc.perform(as(get("/api/admin/policy"), dispatcher())).andExpect(status().isForbidden());
    }

    @Test
    void theStaffingReportCoversEveryDay() throws Exception {
        // Two weeks is as far as the planner looks.
        for (int[] days : new int[][] {{7, 7}, {14, 14}, {28, 14}, {0, 1}}) {
            Map report = Http.json(mvc, as(get("/api/dispatch/staffing?days=" + days[0]), dispatcher()));
            assertEquals(days[1], ((List) report.get("days")).size());
            assertEquals(sum(report, "days"), sum(report, "technicians"));
        }
    }

    /// What the office may set, the technician can still save, and the reverse.
    @Test
    void bothSidesKeepTheSameLimits() throws Exception {
        String username = People.technician(accounts, "limited");
        String id = crew.of(username).getId();
        String office = "{\"id\":\"" + id + "\",\"skills\":[\"HVAC\"],\"maxDriveMinutes\":15,"
                + "\"regularMinutesPerWeek\":2250,\"maxMinutesPerWeek\":4200,\"active\":true}";
        mvc.perform(as(Http.body(post("/api/admin/technicians"), office), admin())).andExpect(status().isOk());
        String day = "{\"day\":1,\"start\":480,\"end\":960}";
        mvc.perform(People.asTechnician(Http.body(put("/api/my/availability"), limits(day, 15, 70, 37)), username))
                .andExpect(status().isOk());
        // Half an hour the technician's whole hours do not show is not lost.
        assertEquals(2250, crew.of(username).getRegularMinutesPerWeek());
        String theirs = "{\"id\":\"" + id + "\",\"skills\":[\"HVAC\"],\"maxDriveMinutes\":%d,"
                + "\"regularMinutesPerWeek\":%d,\"maxMinutesPerWeek\":%d,\"active\":true}";
        for (int[] edge : new int[][] {{15, 70, 37}, {480, 70, 70}, {15, 36, 37}, {15, 1, 1}, {15, 70, 71582790}, {15, 70, 0}}) {
            mvc.perform(People.asTechnician(Http.body(put("/api/my/availability"),
                    limits(day, edge[0], edge[1], edge[2])), username)).andExpect(status().isOk())
                    .andExpect(jsonPath("$.maxDriveMinutes").value(edge[0]))
                    .andExpect(jsonPath("$.maxHoursPerWeek").value(edge[1]));
            // Overtime is paid by these, so they are the office's alone.
            assertEquals(2250, crew.of(username).getRegularMinutesPerWeek());
            assertEquals(edge[1] * 60, crew.of(username).getMaxMinutesPerWeek());
            mvc.perform(as(Http.body(post("/api/admin/technicians"), String.format(java.util.Locale.ROOT, theirs, edge[0],
                    crew.of(username).getRegularMinutesPerWeek(), crew.of(username).getMaxMinutesPerWeek())),
                    admin())).andExpect(status().isOk());
        }
        for (int[] over : new int[][] {{15, 2220, 4260}, {481, 2220, 4200}, {14, 2220, 4200}, {15, 59, 2160}, {15, 60, 59}}) {
            mvc.perform(as(Http.body(post("/api/admin/technicians"),
                    String.format(java.util.Locale.ROOT, theirs, over[0], over[1], over[2])), admin())).andExpect(status().isBadRequest());
        }
        // The first three are too much for an int on the way.
        String[] wrong = {limits(day, 15, 71582790, 37), limits(day, 15, -71582787, 37),
            limits("{\"day\":1,\"start\":1,\"end\":-2147483648}", 15, 70, 37), limits(day, 15, 71, 37), limits(day, 481, 70, 37), limits(day, 14, 70, 37),
            limits(day, 15, 0, 37), limits("null", 15, 70, 37), limits(
                    "{\"day\":1,\"start\":0,\"end\":60},{\"day\":1,\"start\":60,\"end\":120},"
                    + "{\"day\":1,\"start\":120,\"end\":180},{\"day\":1,\"start\":180,\"end\":240}", 15, 70, 37)};
        for (String w : wrong) {
            assertEquals(400, Http.statusOf(mvc, People.asTechnician(Http.body(put("/api/my/availability"), w),
                    username)), w);
        }
        mvc.perform(as(Http.body(post("/api/admin/technicians"), office.replace("\"active\":true",
                "\"active\":true,\"certifications\":[null]")), admin())).andExpect(status().isBadRequest());
        // One of each, with one date.
        String gas = office.replace("\"active\":true", "\"active\":true,\"certifications\":[%s]");
        String dated = "\"GAS_SAFE=2027-03-31\"";
        mvc.perform(as(Http.body(post("/api/admin/technicians"), String.format(gas,
                String.join(",", java.util.Collections.nCopies(40, dated)))), admin()))
                .andExpect(status().isOk()).andExpect(jsonPath("$.certifications.length()").value(1));
        mvc.perform(as(Http.body(post("/api/admin/technicians"), String.format(gas, dated + ",\"GAS_SAFE\"")),
                admin())).andExpect(status().isBadRequest());
        mvc.perform(People.asTechnician(Http.body(post("/api/my/timeoff"),
                "{\"start\":-9223372036854775808,\"end\":" + (System.currentTimeMillis() + 86400000L) + "}"), username))
                .andExpect(status().isBadRequest());
    }

    private static String limits(String week, int drive, int max, int regular) {
        return "{\"week\":[" + week + "],\"maxDriveMinutes\":" + drive + ",\"maxHoursPerWeek\":" + max
                + ",\"regularHoursPerWeek\":" + regular + "}";
    }

    private static int sum(Map report, String rows) {
        int out = 0;
        for (Object row : (List) report.get(rows)) {
            out += (int) Http.number((Map) row, "workMinutes");
        }
        return out;
    }

    /// The whole crew reads the plan's history, and an address is not theirs to
    /// know. Nor does it stay when the account is closed.
    @Test
    void thePlansHistoryHasNoAddresses() throws Exception {
        String username = People.technician(accounts, "leaver");
        mvc.perform(as(Http.body(post("/api/admin/accounts"), "{\"username\":\"" + username
                + "\",\"technician\":true,\"dispatcher\":false,\"admin\":false,\"suspended\":true}"), admin()))
                .andExpect(status().isOk());
        boolean told = false;
        for (Object run : Http.list(mvc, as(get("/api/dispatch/runs"), dispatcher()))) {
            String summary = (String) ((Map) run).get("summary");
            told |= summary.startsWith("Crew changed: leaver");
            assertFalse(summary.contains("@"), summary);
        }
        assertTrue(told);

        String other = People.technician(accounts, "asker");
        planner.repair(Planner.CREW, "Crew changed", other);
        assertEquals(1, askedBy(other));
        // An earlier version put the address there.
        planner.repair(Planner.CREW, "Crew changed: " + other, "test");
        accounts.close(other, People.PASSWORD);
        assertEquals(0, askedBy(other));
        // It was still being worked out when the account was closed.
        planner.repair(Planner.CREW, "Crew changed", other);
        assertEquals(0, askedBy(other));
        for (ScheduleRun run : runs.findAll()) {
            assertFalse(run.getSummary().contains(other), run.getSummary());
        }
    }

    /// As when two admins withdraw each other's role at the same moment, and this
    /// is the second.
    @Test
    void whoIsNoAdminAnyMoreChangesNobody() throws Exception {
        String was = People.technician(accounts, "demoted");
        String other = People.technician(accounts, "still");
        ResponseStatusException refused = assertThrows(ResponseStatusException.class,
                () -> accounts.change(was, new AccountChangeDto(other, true, true, false, false)));
        assertEquals(403, refused.getStatus());
        assertFalse(accounts.describe(other).dispatcher());
    }

    private int askedBy(String username) {
        int out = 0;
        for (ScheduleRun run : runs.findAll()) {
            out += username.equals(run.getActor()) ? 1 : 0;
        }
        return out;
    }
}
