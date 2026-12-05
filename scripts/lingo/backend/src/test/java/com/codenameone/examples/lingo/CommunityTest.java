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
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

import static com.codename1.backend.test.MockMvcRequestBuilders.get;
import static com.codename1.backend.test.MockMvcRequestBuilders.post;
import static com.codename1.backend.test.MockMvcResultMatchers.jsonPath;
import static com.codename1.backend.test.MockMvcResultMatchers.status;
import static org.junit.jupiter.api.Assertions.assertEquals;

import static org.junit.jupiter.api.Assertions.assertTrue;


/// Paying creators: courses, seats, Pro and tips; questions and answers;
/// and the studio where a creator writes, records and hosts.
@BackendTest
class CommunityTest {
    @Autowired
    private MockMvc mvc;
    @Autowired
    private Accounts accounts;

    @Test
    void aPaidCourseIsBoughtOnceAndTheCreatorEarnsTheirShare() throws Exception {
        String who = People.learner(accounts, "buyer");
        mvc.perform(People.asLearner(post("/api/courses/rolling-r/enroll"), who))
                .andExpect(status().is(402));
        String buy = "{\"kind\":\"course\",\"targetId\":\"rolling-r\",\"amountCents\":499,"
                + "\"method\":\"card\"}";
        mvc.perform(People.asLearner(Http.body(post("/api/purchases"),
                buy.replace("card", "declined")), who)).andExpect(status().is(402));
        Map before = Http.json(mvc, People.asCreator(get("/api/studio"), DemoAccounts.CREATOR));
        mvc.perform(People.asLearner(Http.body(post("/api/purchases"), buy), who))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.amountCents").value(499))
                .andExpect(jsonPath("$.creatorShareCents").value(349));
        mvc.perform(People.asLearner(Http.body(post("/api/purchases"), buy), who))
                .andExpect(status().isConflict());
        mvc.perform(People.asLearner(post("/api/courses/rolling-r/enroll"), who))
                .andExpect(status().isOk());
        Map after = Http.json(mvc, People.asCreator(get("/api/studio"), DemoAccounts.CREATOR));
        assertEquals(Http.number(before, "earningsCents") + 349,
                Http.number(after, "earningsCents"));

        // A tip goes to the creator whole, and earns the patron badge.
        mvc.perform(People.asLearner(Http.body(post("/api/purchases"),
                "{\"kind\":\"tip\",\"targetId\":\"madrid-cafe\",\"amountCents\":300,"
                + "\"method\":\"card\"}"), who))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.creatorShareCents").value(300));
        mvc.perform(People.asLearner(Http.body(post("/api/purchases"),
                "{\"kind\":\"tip\",\"targetId\":\"spanish-travel\",\"amountCents\":300,"
                + "\"method\":\"card\"}"), who)).andExpect(status().isBadRequest());
        Map wallet = Http.json(mvc, People.asLearner(get("/api/wallet"), who));
        assertEquals(2, ((List) wallet.get("receipts")).size());
        List badges = Http.list(mvc, People.asLearner(get("/api/achievements"), who));
        boolean patron = false;
        for (Object b : badges) {
            patron |= "patron".equals(((Map) b).get("id")) && Boolean.TRUE.equals(((Map) b).get("unlocked"));
        }
        assertTrue(patron);
    }

    @Test
    void questionsAreAnsweredOneLevelDeep() throws Exception {
        String who = People.learner(accounts, "asker");
        Map q = Http.json(mvc, People.asLearner(Http.body(
                post("/api/courses/madrid-cafe/comments"),
                "{\"text\":\"Is a cortado stronger than a latte?\"}"), who));
        Map a = Http.json(mvc, People.asCreator(Http.body(
                post("/api/courses/madrid-cafe/comments"),
                "{\"text\":\"Yes, much less milk.\",\"parentId\":\"" + q.get("id") + "\"}"),
                DemoAccounts.CREATOR));
        assertEquals(Boolean.TRUE, a.get("creator"));
        // A reply to the answer joins the same thread, under the question.
        mvc.perform(People.asLearner(Http.body(post("/api/courses/madrid-cafe/comments"),
                "{\"text\":\"Thanks!\",\"parentId\":\"" + a.get("id") + "\"}"), who))
                .andExpect(jsonPath("$.parentId").value((String) q.get("id")));
        mvc.perform(People.asLearner(Http.body(post("/api/courses/madrid-cafe/comments"),
                "{\"text\":\"Hm\",\"parentId\":\"nonexistent\"}"), who))
                .andExpect(status().isNotFound());
        mvc.perform(People.asLearner(Http.body(post("/api/courses/madrid-cafe/comments"),
                "{\"text\":\"\"}"), who)).andExpect(status().isBadRequest());
        List thread = Http.list(mvc, People.asLearner(get("/api/courses/madrid-cafe/comments"),
                who));
        assertTrue(thread.size() >= 2);
    }

    @Test
    void aCreatorWritesRecordsPublishesAndHosts() throws Exception {
        // A creator of its own: the demo creator's studio is what other
        // tests count.
        String creator = People.learner(accounts, "author");
        Map course = Http.json(mvc, People.asCreator(Http.body(post("/api/studio/courses"),
                "{\"title\":\"Italian for food lovers\",\"language\":\"it-IT\",\"level\":\"A1\","
                + "\"summary\":\"Menus and markets\",\"priceCents\":0,\"accent\":\"teal\"}"),
                creator));
        String id = (String) course.get("id");
        mvc.perform(People.asCreator(post("/api/studio/courses/" + id + "/publish"), creator))
                .andExpect(status().isConflict());

        byte[] clip = {0, 0, 0, 24, 'f', 't', 'y', 'p', 'm', 'p', '4', '2'};
        Map uploaded = Http.json(mvc, People.asCreator(Http.body(post("/api/studio/uploads"),
                "{\"name\":\"intro.mp4\",\"mime\":\"video/mp4\",\"data\":\""
                + Base64.encode(clip) + "\"}"), creator));
        String url = (String) uploaded.get("url");
        assertTrue(url.startsWith("/media/"));
        mvc.perform(People.asCreator(Http.body(post("/api/studio/uploads"),
                "{\"name\":\"x.exe\",\"mime\":\"application/octet-stream\",\"data\":\"AA==\"}"),
                creator)).andExpect(status().isUnsupportedMediaType());
        // The recording plays from its address, a range at a time.
        mvc.perform(get(url).header("Range", "bytes=4-7")).andExpect(status().isPartialContent())
                .andExpect(com.codename1.backend.test.MockMvcResultMatchers.header()
                        .string("Content-Range", "bytes 4-7/12"));

        mvc.perform(People.asCreator(Http.body(post("/api/studio/courses/" + id + "/lessons"),
                "{\"title\":\"Welcome\",\"kind\":\"video\",\"videoUrl\":\"" + url
                + "\",\"minutes\":2}"), creator)).andExpect(status().isOk())
                .andExpect(jsonPath("$.position").value(1));
        mvc.perform(People.asCreator(Http.body(post("/api/studio/courses/" + id + "/lessons"),
                "{\"title\":\"Ordering\",\"kind\":\"phrases\",\"minutes\":3,\"phrases\":"
                + "[{\"text\":\"Un caffe, per favore\",\"translation\":\"A coffee, please\","
                + "\"hint\":\"\"}]}"), creator)).andExpect(status().isOk())
                .andExpect(jsonPath("$.position").value(2));
        mvc.perform(People.asCreator(post("/api/studio/courses/" + id + "/publish"), creator))
                .andExpect(jsonPath("$.published").value(true));
        // Somebody else's course is not theirs to change.
        String rival = People.learner(accounts, "rival");
        mvc.perform(People.asCreator(post("/api/studio/courses/" + id + "/publish"), rival))
                .andExpect(status().isNotFound());

        Map live = Http.json(mvc, People.asCreator(Http.body(post("/api/studio/live"),
                "{\"title\":\"Market words\",\"language\":\"it-IT\",\"level\":\"A1\","
                + "\"startsAt\":0,\"minutes\":30,\"priceCents\":0,\"seats\":3}"), creator));
        String session = (String) live.get("id");
        String learner = People.learner(accounts, "attendee");
        mvc.perform(People.asLearner(post("/api/live/" + session + "/join"), learner))
                .andExpect(status().isOk()).andExpect(jsonPath("$.joined").value(true));
        mvc.perform(People.asCreator(post("/api/studio/live/" + session + "/start"), creator))
                .andExpect(jsonPath("$.state").value("live"));
        mvc.perform(People.asCreator(post("/api/studio/live/" + session + "/end"), creator))
                .andExpect(jsonPath("$.state").value("ended"));
        mvc.perform(People.asLearner(post("/api/live/" + session + "/join"),
                People.learner(accounts, "late"))).andExpect(status().isConflict());
    }

    @Test
    void aPaidSeatMustBeBought() throws Exception {
        List sessions = Http.list(mvc, People.asLearner(get("/api/live"), DemoAccounts.LEARNER));
        String paid = null;
        for (Object s : sessions) {
            if (Http.number((Map) s, "priceCents") > 0) {
                paid = (String) ((Map) s).get("id");
            }
        }
        String who = People.learner(accounts, "seatless");
        mvc.perform(People.asLearner(post("/api/live/" + paid + "/join"), who))
                .andExpect(status().is(402));
        long price = 0;
        for (Object s : sessions) {
            if (paid.equals(((Map) s).get("id"))) {
                price = Http.number((Map) s, "priceCents");
            }
        }
        mvc.perform(People.asLearner(Http.body(post("/api/purchases"),
                "{\"kind\":\"live\",\"targetId\":\"" + paid + "\",\"amountCents\":"
                + price + ",\"method\":\"card\"}"), who))
                .andExpect(status().isOk());
        mvc.perform(People.asLearner(post("/api/live/" + paid + "/join"), who))
                .andExpect(status().isOk());
    }
}
