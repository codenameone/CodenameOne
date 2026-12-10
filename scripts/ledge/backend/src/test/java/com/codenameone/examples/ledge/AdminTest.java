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
package com.codenameone.examples.ledge;

import com.codename1.backend.annotations.Autowired;
import com.codename1.backend.test.BackendTest;
import com.codename1.backend.test.MockMvc;
import com.codenameone.examples.ledge.account.Accounts;
import com.codenameone.examples.ledge.admin.Flags;
import com.codenameone.examples.ledge.repository.RunTicketRepository;
import com.codenameone.examples.ledge.repository.ScoreRunRepository;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

import static com.codename1.backend.test.MockMvcRequestBuilders.get;
import static com.codename1.backend.test.MockMvcRequestBuilders.post;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/// The console: every route is ADMIN-only, every action lands in the audit
/// log, and REMOVE on a flag takes the run off the boards.
@BackendTest
class AdminTest {
    private static final String ADMIN = "admin@ledge.example";

    @Autowired
    private MockMvc mvc;
    @Autowired
    private Accounts accounts;
    @Autowired
    private RunTicketRepository tickets;
    @Autowired
    private ScoreRunRepository runs;
    @Autowired
    private Flags flags;

    @Test
    void everyRouteNeedsTheAdminRole() throws Exception {
        String who = Api.player(accounts, "nosy");
        assertEquals(403, Api.statusOf(mvc, Api.as(get("/api/admin/stats"), who)));
        assertEquals(403, Api.statusOf(mvc, Api.as(get("/api/admin/audit"), who)));
        assertEquals(403, Api.statusOf(mvc, Api.as(Api.body(post("/api/admin/players/" + who + "/action"),
                "{\"action\":\"BAN\",\"reason\":\"me\",\"days\":0}"), who)));
        assertEquals(403, Api.statusOf(mvc, Api.as(Api.body(post("/api/admin/daily"), "{\"seed\":1}"), who)));
        Map stats = Api.json(mvc, Api.asAdmin(get("/api/admin/stats"), ADMIN));
        assertTrue(Api.number(stats, "players") >= 19);
        assertTrue(Api.number(stats, "flagsOpen") >= 1);
        assertFalse(Api.list(mvc, Api.asAdmin(get("/api/admin/players?q=ledge"), ADMIN)).isEmpty());
    }

    @Test
    void aBanTakesAPlayerOffTheBoardsAndIsAudited() throws Exception {
        String who = Api.player(accounts, "banned");
        Api.play(mvc, tickets, who, 0);
        Api.stored(runs, who, "1-3", 12345678, 3000, System.currentTimeMillis());
        assertEquals(who, top("1-3", "TODAY", who));
        Map banned = Api.json(mvc, Api.asAdmin(Api.body(post("/api/admin/players/" + who + "/action"),
                "{\"action\":\"BAN\",\"reason\":\"test ban\",\"days\":0}"), ADMIN));
        assertTrue((Boolean) banned.get("suspended"));
        assertFalse(who.equals(top("1-3", "TODAY", "player@ledge.example")));
        assertTrue(audited(who, "BAN"));
        Api.json(mvc, Api.asAdmin(Api.body(post("/api/admin/players/" + who + "/action"),
                "{\"action\":\"UNBAN\",\"reason\":\"appeal\",\"days\":0}"), ADMIN));
        assertEquals(who, top("1-3", "TODAY", "player@ledge.example"));
        Map reset = Api.json(mvc, Api.asAdmin(Api.body(post("/api/admin/players/" + who + "/action"),
                "{\"action\":\"RESET_SCORES\",\"reason\":\"start over\",\"days\":0}"), ADMIN));
        assertEquals("0000000000000", reset.get("progress"));
        assertFalse(who.equals(top("1-3", "TODAY", "player@ledge.example")));
        assertTrue(audited(who, "RESET_SCORES"));
    }

    @Test
    void removingAFlaggedRunStrikesItAndRecomputesTheBest() throws Exception {
        String who = Api.player(accounts, "suspect");
        Map first = Api.play(mvc, tickets, who, 0);
        assertTrue((Boolean) first.get("accepted"));
        Api.play(mvc, tickets, who, 1);
        flags.report(who, "test report");
        assertTrue((Boolean) Api.json(mvc, Api.as(get("/api/me"), who)).get("flagged"));
        String flag = null;
        for (Object f : Api.list(mvc, Api.asAdmin(get("/api/admin/flags?open=true"), ADMIN))) {
            if (who.equals(((Map) f).get("username"))) {
                flag = (String) ((Map) f).get("id");
            }
        }
        assertTrue(flag != null);
        Map closed = Api.json(mvc, Api.asAdmin(Api.body(post("/api/admin/flags/" + flag + "/resolve"),
                "{\"verdict\":\"REMOVE\"}"), ADMIN));
        assertFalse((Boolean) closed.get("open"));
        Map me = Api.json(mvc, Api.as(get("/api/me"), who));
        String progress = (String) me.get("progress");
        assertTrue(progress.charAt(0) > '0');
        assertEquals('0', progress.charAt(1));
        assertFalse((Boolean) me.get("flagged"));
        for (Object row : Api.list(mvc, Api.as(get("/api/leaderboard?level=1-2&period=ALL"), who))) {
            assertFalse(who.equals(((Map) row).get("username")));
        }
        assertEquals(409, Api.statusOf(mvc, Api.asAdmin(Api.body(post("/api/admin/flags/" + flag + "/resolve"),
                "{\"verdict\":\"KEEP\"}"), ADMIN)));
        assertTrue(audited(who, "FLAG REMOVE"));
    }

    @Test
    void aBroadcastIsAuditedAndCountsItsAudience() throws Exception {
        String who = Api.player(accounts, "listener");
        Api.json(mvc, Api.as(Api.body(post("/api/account/push"),
                "{\"provider\":\"fcm\",\"token\":\"device-token-for-listener-0001\",\"platform\":\"ios\"}"), who));
        Map sent = Api.json(mvc, Api.asAdmin(Api.body(post("/api/admin/broadcast"),
                "{\"title\":\"New scarf\",\"body\":\"Gold is in the shop\",\"days\":0}"), ADMIN));
        assertTrue(Api.number(sent, "targets") >= 1);
        assertTrue(audited("", "BROADCAST"));
    }

    private String top(String level, String period, String asker) throws Exception {
        List board = Api.list(mvc, Api.as(get("/api/leaderboard?level=" + level + "&period=" + period), asker));
        return board.isEmpty() ? null : (String) ((Map) board.get(0)).get("username");
    }

    private boolean audited(String username, String action) throws Exception {
        for (Object a : Api.list(mvc, Api.asAdmin(get("/api/admin/audit"), ADMIN))) {
            Map row = (Map) a;
            if (username.equals(row.get("username")) && action.equals(row.get("action"))
                    && ADMIN.equals(row.get("admin"))) {
                return true;
            }
        }
        return false;
    }

    /// A run that died on the way is replayed by the server and lands on the
    /// death map at the tile it died on; players cannot read the map.
    @Test
    void deathsLandOnTheMap() throws Exception {
        String who = Api.player(accounts, "faller");
        Map ticket = Api.ticket(mvc, who, "1-1");
        StringBuilder log = new StringBuilder();
        com.codename1.gaming.platformer.InputLog in = new com.codename1.gaming.platformer.InputLog();
        for (int t = 0; t < 3600; t++) {
            in.add(com.codename1.gaming.platformer.Input.RIGHT
                    | (t % 40 < 12 ? com.codename1.gaming.platformer.Input.JUMP : 0));
        }
        log.append(in.encode());
        com.codename1.gaming.platformer.Replay.Result r = com.codenameone.examples.ledge.levels.Scoring.replay(0,
                Api.number(ticket, "seed"), log.toString());
        assertTrue(r.getDeaths() > 0 && !r.isComplete(), "the blind run dies");
        Map before = Api.json(mvc, Api.asAdmin(get("/api/admin/heatmap/1-1"), ADMIN));
        Map refused = Api.submit(mvc, who, (String) ticket.get("token"), log.toString(), r.getTicks(), r.getHash());
        assertFalse((Boolean) refused.get("accepted"));
        Map after = Api.json(mvc, Api.asAdmin(get("/api/admin/heatmap/1-1"), ADMIN));
        assertEquals(Api.number(before, "deaths") + r.getDeaths(), Api.number(after, "deaths"));
        assertEquals(403, Api.statusOf(mvc, Api.as(get("/api/admin/heatmap/1-1"), who)));
        assertEquals(404, Api.statusOf(mvc, Api.asAdmin(get("/api/admin/heatmap/9-9"), ADMIN)));
    }
}
