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
package com.codenameone.examples.brickyard;

import com.codename1.backend.annotations.Autowired;
import com.codename1.backend.test.BackendTest;
import com.codename1.backend.test.MockMvc;
import com.codenameone.examples.brickyard.account.Accounts;
import com.codenameone.examples.brickyard.leaderboard.Leaderboards;

import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.Test;

import static com.codename1.backend.test.MockMvcRequestBuilders.get;
import static com.codename1.backend.test.MockMvcRequestBuilders.post;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/// Server-authoritative leaderboards, their anti-cheat bound, and badges.
@BackendTest
class LeaderboardTest {
    @Autowired
    private MockMvc mvc;

    @Autowired
    private Accounts accounts;

    @Autowired
    private Leaderboards leaderboards;

    private void score(String id, String user, long delta) throws Exception {
        Api.json(mvc, Api.asEngine(Api.body(post("/api/leaderboards/" + id + "/scores"),
                "{\"stat\":\"Wins\",\"userId\":\"" + user + "\",\"delta\":" + delta + "}")));
    }

    @Test
    void theBoardRanksTotalsForEachPeriodAndForFriends() throws Exception {
        String owner = Api.player(accounts, "boardowner");
        String id = Api.experience(mvc, owner, "PUBLIC", "ALL");
        Api.publishSample(mvc, owner, id);
        String a = Api.player(accounts, "racer");
        String b = Api.player(accounts, "runner");
        String c = Api.player(accounts, "jumper");
        score(id, a, 3);
        score(id, b, 5);
        score(id, a, 4);
        score(id, c, 1);
        List all = Api.list(mvc, Api.as(get("/api/leaderboards/" + id + "/Wins?period=all&limit=2"), a));
        assertEquals(2, all.size());
        assertEquals(com.codenameone.examples.brickyard.leaderboard.Leaderboards.publicId(a),
                ((Map) all.get(0)).get("userId"));
        // A username is an e-mail address; what other players are shown is the display name.
        String shown = String.valueOf(((Map) all.get(0)).get("name"));
        assertTrue(shown.length() > 0 && shown.indexOf('@') < 0, shown);
        Map experience = Api.json(mvc, Api.as(get("/api/experiences/" + id), a));
        String by = String.valueOf(experience.get("ownerName"));
        assertTrue(by.length() > 0 && by.indexOf('@') < 0, by);
        assertEquals(7L, Api.number((Map) all.get(0), "value"));
        assertEquals(2L, Api.number((Map) all.get(1), "rank"));
        assertEquals(3, Api.list(mvc, Api.as(get("/api/leaderboards/" + id + "/Wins?period=daily&limit=10"),
                a)).size());
        assertEquals(3, Api.list(mvc, Api.as(get("/api/leaderboards/" + id + "/Wins?period=weekly&limit=10"),
                a)).size());
        Api.befriend(mvc, a, c);
        List friends = Api.list(mvc, Api.as(get("/api/leaderboards/" + id + "/Wins/friends?period=all"), a));
        assertEquals(2, friends.size());
        assertTrue(!friends.toString().contains(b));
    }

    @Test
    void tiesBreakByUserAndTheFriendsBoardRanksTheCallerAmongFriends() throws Exception {
        String owner = Api.player(accounts, "tieowner");
        String id = Api.experience(mvc, owner, "PUBLIC", "ALL");
        Api.publishSample(mvc, owner, id);
        String x = Api.player(accounts, "tiedone");
        String y = Api.player(accounts, "tiedtwo");
        String me = Api.player(accounts, "trailer");
        String stranger = Api.player(accounts, "outsider");
        // Totals across several writes: x 2+3, y 5 in one, me 1+1, stranger 9.
        score(id, x, 2);
        score(id, y, 5);
        score(id, x, 3);
        score(id, me, 1);
        score(id, stranger, 9);
        score(id, me, 1);
        List all = Api.list(mvc, Api.as(get("/api/leaderboards/" + id + "/Wins?period=all&limit=10"), me));
        assertEquals(4, all.size());
        assertEquals(Leaderboards.publicId(stranger), ((Map) all.get(0)).get("userId"));
        // x and y tie on 5: the lower username is ranked first, the ranks stay distinct.
        String first = x.compareTo(y) < 0 ? x : y;
        String second = first == x ? y : x;
        assertEquals(Leaderboards.publicId(first), ((Map) all.get(1)).get("userId"));
        assertEquals(Leaderboards.publicId(second), ((Map) all.get(2)).get("userId"));
        assertEquals(5L, Api.number((Map) all.get(1), "value"));
        assertEquals(5L, Api.number((Map) all.get(2), "value"));
        assertEquals(3L, Api.number((Map) all.get(2), "rank"));
        assertEquals(Leaderboards.publicId(me), ((Map) all.get(3)).get("userId"));
        assertEquals(2L, Api.number((Map) all.get(3), "value"));
        assertEquals(4L, Api.number((Map) all.get(3), "rank"));
        // Friends only: the stranger's 9 is left out and the caller is ranked
        // among their friends, below both tied friends.
        Api.befriend(mvc, me, x);
        Api.befriend(mvc, me, y);
        List friends = Api.list(mvc, Api.as(get("/api/leaderboards/" + id + "/Wins/friends?period=all"), me));
        assertEquals(3, friends.size());
        assertEquals(Leaderboards.publicId(first), ((Map) friends.get(0)).get("userId"));
        assertEquals(1L, Api.number((Map) friends.get(0), "rank"));
        assertEquals(Leaderboards.publicId(second), ((Map) friends.get(1)).get("userId"));
        assertEquals(Leaderboards.publicId(me), ((Map) friends.get(2)).get("userId"));
        assertEquals(3L, Api.number((Map) friends.get(2), "rank"));
        assertEquals(2L, Api.number((Map) friends.get(2), "value"));
    }

    @Test
    void aPlayerClientCannotWriteAScore() throws Exception {
        String owner = Api.player(accounts, "honest");
        String id = Api.experience(mvc, owner, "PUBLIC", "ALL");
        assertEquals(403, Api.statusOf(mvc, Api.as(Api.body(post("/api/leaderboards/" + id + "/scores"),
                "{\"stat\":\"Wins\",\"userId\":\"" + owner + "\",\"delta\":1}"), owner)));
    }

    @Test
    void aWriteOutOfBoundsIsRejectedAndFlagged() throws Exception {
        String owner = Api.player(accounts, "strict");
        String id = Api.experience(mvc, owner, "PUBLIC", "ALL");
        Api.publishSample(mvc, owner, id);
        String cheat = Api.player(accounts, "cheater");
        Api.json(mvc, Api.as(Api.body(post("/api/experiences/" + id + "/bounds"),
                "{\"stat\":\"Wins\",\"maxPerMinute\":100}"), owner));
        score(id, cheat, 60);
        assertEquals(422, Api.statusOf(mvc, Api.asEngine(Api.body(post("/api/leaderboards/" + id + "/scores"),
                "{\"stat\":\"Wins\",\"userId\":\"" + cheat + "\",\"delta\":50}"))));
        assertEquals(1, leaderboards.flagsOf(id).size());
        assertEquals(cheat, leaderboards.flagsOf(id).get(0).getUserId());
        List board = Api.list(mvc, Api.as(get("/api/leaderboards/" + id + "/Wins?period=all&limit=10"), cheat));
        assertEquals(60L, Api.number((Map) board.get(0), "value"));
    }

    @Test
    void anEngineAwardsABadgeOnce() throws Exception {
        String owner = Api.player(accounts, "badgemaker");
        String id = Api.experience(mvc, owner, "PUBLIC", "ALL");
        Map badge = Api.json(mvc, Api.as(Api.body(post("/api/experiences/" + id + "/badges"),
                "{\"name\":\"First Steps\",\"description\":\"Joined\"}"), owner));
        String badgeId = (String) badge.get("id");
        String player = Api.player(accounts, "achiever");
        String award = "{\"userId\":\"" + player + "\"}";
        assertEquals(403, Api.statusOf(mvc, Api.as(Api.body(post("/api/badges/" + badgeId + "/award"), award),
                player)));
        Api.json(mvc, Api.asEngine(Api.body(post("/api/badges/" + badgeId + "/award"), award)));
        Api.json(mvc, Api.asEngine(Api.body(post("/api/badges/" + badgeId + "/award"), award)));
        List mine = Api.list(mvc, Api.as(get("/api/me/badges"), player));
        assertEquals(1, mine.size());
        assertEquals(badgeId, ((Map) mine.get(0)).get("badgeId"));
        assertEquals("First Steps", ((Map) mine.get(0)).get("name"), "an award carries its badge's name");
    }
}
