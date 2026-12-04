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

import com.codename1.backend.Json;
import com.codename1.backend.test.MockMvc;
import com.codename1.backend.test.MockRequestBuilder;
import com.codenameone.examples.ledge.account.Accounts;
import com.codename1.gaming.platformer.Replay;
import com.codenameone.examples.ledge.api.RegisterDto;
import com.codenameone.examples.ledge.domain.RunTicket;
import com.codenameone.examples.ledge.domain.ScoreRun;
import com.codenameone.examples.ledge.levels.LevelPack;
import com.codenameone.examples.ledge.levels.Scoring;
import com.codenameone.examples.ledge.repository.RunTicketRepository;
import com.codenameone.examples.ledge.repository.ScoreRunRepository;
import java.time.Instant;
import java.util.List;
import java.util.Map;

import static com.codename1.backend.test.MockMvcRequestBuilders.post;
import static com.codename1.backend.test.MockMvcResultMatchers.status;
import static com.codename1.backend.test.SecurityMockMvcRequestPostProcessors.jwt;

/// The steps most tests take: making a player, calling the API as them, and
/// reading what came back.
public final class Api {
    public static final String PASSWORD = "a-long-password";

    private Api() {
    }

    /// A fresh player of the test's own, so no test meets what another left.
    public static String player(Accounts accounts, String name) throws Exception {
        return accounts.register(new RegisterDto(name + "@test.example", PASSWORD, name)).username();
    }

    public static MockRequestBuilder as(MockRequestBuilder request, String username) {
        return request.with(jwt().subject(username).authorities("ROLE_PLAYER"));
    }

    public static MockRequestBuilder asAdmin(MockRequestBuilder request, String username) {
        return request.with(jwt().subject(username).authorities("ROLE_PLAYER", "ROLE_ADMIN"));
    }

    public static MockRequestBuilder body(MockRequestBuilder request, String json) {
        return request.contentType("application/json").content(json);
    }

    public static Map json(MockMvc mvc, MockRequestBuilder request) throws Exception {
        return Json.parseObject(mvc.perform(request).andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString());
    }

    public static List list(MockMvc mvc, MockRequestBuilder request) throws Exception {
        return (List) Json.parse(mvc.perform(request).andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString());
    }

    public static int statusOf(MockMvc mvc, MockRequestBuilder request) throws Exception {
        return mvc.perform(request).andReturn().getResponse().getStatus();
    }

    public static long number(Map object, String field) {
        return ((Number) object.get(field)).longValue();
    }

    /// A ticket for `level` (a level id or `daily`), as the app asks before a run.
    public static Map ticket(MockMvc mvc, String who, String level) throws Exception {
        return json(mvc, as(body(post("/api/runs/start"), "{\"level\":\"" + level + "\"}"), who));
    }

    /// A ticket for `level` whose seed is pinned to 1, the seed the shipped
    /// solver inputs finish every level on. Returns the token.
    public static String pinnedTicket(MockMvc mvc, RunTicketRepository tickets, String who, String level)
            throws Exception {
        String token = (String) ticket(mvc, who, level).get("token");
        RunTicket t = tickets.findById(token);
        t.setSeed(1);
        tickets.save(t);
        return token;
    }

    /// Submits `log` against `token` claiming `ticks` and `hash`, after
    /// letting as much wall-clock time pass as the run lasts.
    public static Map submit(MockMvc mvc, String who, String token, String log, int ticks, long hash)
            throws Exception {
        Clock.shiftForTests((ticks / Scoring.TICKS_PER_SECOND + 1) * 1000L);
        try {
            return json(mvc, as(body(post("/api/runs"), run(token, log, ticks, hash)), who));
        } finally {
            Clock.shiftForTests(0);
        }
    }

    /// Plays level `index` honestly: the shipped solver input on seed 1.
    public static Map play(MockMvc mvc, RunTicketRepository tickets, String who, int index) throws Exception {
        String token = pinnedTicket(mvc, tickets, who, LevelPack.IDS[index]);
        Replay.Result r = demo(index);
        return submit(mvc, who, token, LevelPack.demo(index), r.getTicks(), r.getHash());
    }

    /// What the solver input of level `index` replays to on seed 1.
    public static Replay.Result demo(int index) {
        return Scoring.replay(index, 1, LevelPack.demo(index));
    }

    /// A stored run with any score, for tests of the boards rather than of
    /// verification.
    public static ScoreRun stored(ScoreRunRepository runs, String who, String level, long score, int ticks,
            long when) throws Exception {
        ScoreRun r = new ScoreRun();
        r.setId(Ids.next());
        r.setUsername(who);
        r.setLevel(level);
        r.setScore(score);
        r.setTicks(ticks);
        r.setStars(1);
        r.setSeed(1);
        r.setLog("");
        r.setDay(Clock.dayOf(when));
        r.setCreatedAt(Instant.ofEpochMilli(when));
        runs.insert(r);
        return r;
    }

    public static String run(String token, String log, int ticks, long hash) {
        return "{\"token\":\"" + token + "\",\"log\":\"" + log + "\",\"ticks\":" + ticks
                + ",\"hash\":" + hash + "}";
    }
}
