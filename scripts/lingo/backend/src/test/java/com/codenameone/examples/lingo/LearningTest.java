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
package com.codenameone.examples.lingo;

import com.codename1.backend.Base64;
import com.codename1.backend.annotations.Autowired;
import com.codename1.backend.test.BackendTest;
import com.codename1.backend.test.MockMvc;
import com.codenameone.examples.lingo.account.Accounts;
import com.codenameone.examples.lingo.account.DemoAccounts;
import com.codenameone.examples.lingo.domain.XpEvent;
import com.codenameone.examples.lingo.repository.XpEventRepository;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

import static com.codename1.backend.test.MockMvcRequestBuilders.get;
import static com.codename1.backend.test.MockMvcRequestBuilders.post;
import static com.codename1.backend.test.MockMvcResultMatchers.jsonPath;
import static com.codename1.backend.test.MockMvcResultMatchers.status;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.codename1.pdf.PdfSignatureInfo;

/// A course from joining it to its signed certificate, and the XP, streak
/// and badges earned on the way.
@BackendTest
class LearningTest {
    @Autowired
    private MockMvc mvc;
    @Autowired
    private Accounts accounts;
    @Autowired
    private XpEventRepository xpEvents;

    static String attempt(int score) {
        return "{\"score\":" + score + ",\"seconds\":120,\"spoken\":5}";
    }

    @Test
    void aCourseEndsWithASignedCertificateAnyoneCanCheck() throws Exception {
        String who = People.learner(accounts, "graduate");
        // Not joined yet: no lesson counts.
        mvc.perform(People.asLearner(Http.body(post("/api/lessons/french-essentials-1/attempt"),
                attempt(90)), who)).andExpect(status().isConflict());
        mvc.perform(People.asLearner(post("/api/courses/french-essentials/enroll"), who))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.enrolled").value(true));
        // Lessons open in order.
        mvc.perform(People.asLearner(Http.body(post("/api/lessons/french-essentials-3/attempt"),
                attempt(90)), who)).andExpect(status().isConflict());

        Map first = Http.json(mvc, People.asLearner(Http.body(
                post("/api/lessons/french-essentials-1/attempt"), attempt(100)), who));
        // The lesson's XP, five more for a perfect score, and each badge's.
        List unlocked = (List) first.get("unlocked");
        long badges = 0;
        for (Object badge : unlocked) {
            badges += Http.number((Map) badge, "xp");
        }
        assertEquals(10 + 4 * 2 + 5 + badges, Http.number(first, "xpEarned"));
        assertTrue(ids(unlocked).contains("first-words"), "first lesson badge: " + unlocked);
        assertTrue(ids(unlocked).contains("perfect-pitch"), "perfect score badge: " + unlocked);
        assertEquals(1L, Http.number((Map) first.get("stats"), "streak"));

        // A failed try earns a little and opens nothing.
        Map failed = Http.json(mvc, People.asLearner(Http.body(
                post("/api/lessons/french-essentials-2/attempt"), attempt(30)), who));
        assertEquals(2L, Http.number(failed, "xpEarned"));
        mvc.perform(People.asLearner(Http.body(post("/api/lessons/french-essentials-3/attempt"),
                attempt(90)), who)).andExpect(status().isConflict());

        Map last = null;
        for (int lesson = 2; lesson <= 4; lesson++) {
            last = Http.json(mvc, People.asLearner(Http.body(
                    post("/api/lessons/french-essentials-" + lesson + "/attempt"), attempt(85)),
                    who));
        }
        assertEquals(Boolean.TRUE, last.get("courseCompleted"));
        assertTrue(ids((List) last.get("unlocked")).contains("graduate"));
        String id = (String) last.get("certificateId");
        assertFalse(id == null || id.length() == 0);

        mvc.perform(People.asLearner(get("/api/certificates"), who))
                .andExpect(jsonPath("$[0].courseTitle").value("French Essentials"))
                .andExpect(jsonPath("$[0].learnerName").value("graduate"));

        Map pdf = Http.json(mvc, People.asLearner(get("/api/certificates/" + id + "/pdf"), who));
        byte[] bytes = Base64.decode((String) pdf.get("pdf"));
        List<PdfSignatureInfo> signatures = PdfSignatureInfo.find(bytes);
        assertEquals(1, signatures.size());
        assertTrue(signatures.get(0).isDigestValid());
        assertTrue(signatures.get(0).coversWholeDocument());

        // Anyone may check it, with no account.
        mvc.perform(get("/api/verify/" + id)).andExpect(status().isOk())
                .andExpect(jsonPath("$.found").value(true))
                .andExpect(jsonPath("$.valid").value(true))
                .andExpect(jsonPath("$.courseTitle").value("French Essentials"));
        String page = mvc.perform(get("/verify/" + id)).andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();
        assertTrue(page.contains("Genuine"), page);

        // Somebody else's certificate cannot be downloaded.
        String other = People.learner(accounts, "nosy");
        mvc.perform(People.asLearner(get("/api/certificates/" + id + "/pdf"), other))
                .andExpect(status().isNotFound());
        // Completing again issues no second certificate.
        Map again = Http.json(mvc, People.asLearner(Http.body(
                post("/api/lessons/french-essentials-4/attempt"), attempt(95)), who));
        assertEquals(id, again.get("certificateId"));
        assertEquals(1, Http.list(mvc, People.asLearner(get("/api/certificates"), who)).size());
    }

    @Test
    void theLeaderboardRanksThisWeek() throws Exception {
        List board = Http.list(mvc, People.asLearner(get("/api/leaderboard"),
                DemoAccounts.LEARNER));
        assertTrue(board.size() >= 6, "the demo classmates are on it: " + board);
        long previous = Long.MAX_VALUE;
        boolean me = false;
        for (Object row : board) {
            Map entry = (Map) row;
            assertTrue(Http.number(entry, "xp") <= previous);
            previous = Http.number(entry, "xp");
            me |= Boolean.TRUE.equals(entry.get("me"));
        }
        assertTrue(me);
    }

    private void earn(String username, int xp) {
        XpEvent e = new XpEvent();
        e.setId("board-" + username);
        e.setUsername(username);
        e.setLessonId("board");
        e.setXp(xp);
        e.setDay((int) (System.currentTimeMillis() / 86400000L));
        e.setCreatedAt(System.currentTimeMillis());
        xpEvents.insert(e);
    }

    @Test
    void aLearnerOutsideTheTopTwentyIsRankedAndPlacedLast() throws Exception {
        // Twenty-one learners far ahead of anyone else this week, and the
        // caller just behind them, so the caller ranks exactly 22nd.
        for (int iter = 0; iter < 21; iter++) {
            earn(People.learner(accounts, "sprinter" + iter), 1000000 + iter);
        }
        String me = People.learner(accounts, "chaser");
        earn(me, 999999);
        List board = Http.list(mvc, People.asLearner(get("/api/leaderboard"), me));
        assertEquals(21, board.size(), board.toString());
        for (int iter = 0; iter < 20; iter++) {
            Map entry = (Map) board.get(iter);
            assertEquals(iter + 1L, Http.number(entry, "rank"));
            assertEquals(1000020L - iter, Http.number(entry, "xp"));
            assertFalse(Boolean.TRUE.equals(entry.get("me")));
        }
        Map mine = (Map) board.get(20);
        assertTrue(Boolean.TRUE.equals(mine.get("me")), mine.toString());
        assertEquals(22L, Http.number(mine, "rank"));
        assertEquals(999999L, Http.number(mine, "xp"));
    }

    @Test
    void achievementsShowProgressTowardsEach() throws Exception {
        List all = Http.list(mvc, People.asLearner(get("/api/achievements"),
                DemoAccounts.SECOND_LEARNER));
        assertEquals(10, all.size());
        for (Object row : all) {
            Map a = (Map) row;
            assertTrue(Http.number(a, "progress") <= Http.number(a, "goal"), a.toString());
        }
    }

    @Test
    void theTutorSaysWhenNoCloudModelIsConfigured() throws Exception {
        String who = People.learner(accounts, "talker");
        mvc.perform(People.asLearner(Http.body(post("/api/tutor/reply"),
                "{\"language\":\"es-ES\",\"level\":\"A1\",\"scenario\":\"a cafe\","
                + "\"turns\":[{\"role\":\"user\",\"text\":\"Hola\"}]}"), who))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.available").value(false));
    }

    static List<String> ids(List achievements) {
        List<String> out = new java.util.ArrayList<String>();
        for (Object a : achievements) {
            out.add((String) ((Map) a).get("id"));
        }
        return out;
    }
}
