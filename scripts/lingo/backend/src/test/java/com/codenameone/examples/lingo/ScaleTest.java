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

import com.codename1.backend.DataSource;
import com.codename1.backend.annotations.Autowired;
import com.codename1.backend.test.BackendTest;
import com.codenameone.examples.lingo.account.Accounts;
import com.codenameone.examples.lingo.api.CourseDto;
import com.codenameone.examples.lingo.domain.XpEvent;
import com.codenameone.examples.lingo.learn.Learning;
import com.codenameone.examples.lingo.repository.XpEventRepository;
import java.util.List;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/// The weekly leaderboard and the course list cost what they show: ten times
/// the learners, their XP and their enrollments leave the statements and rows
/// of both where they were.
@BackendTest
class ScaleTest {
    @Autowired
    private Accounts accounts;
    @Autowired
    private Learning learning;
    @Autowired
    private XpEventRepository xpEvents;
    @Autowired
    private DataSource db;

    @AfterEach
    void dropSeeds() throws Exception {
        Scale.cleanup(db);
    }

    @Test
    void leaderboardAndCoursesDoNotGrowWithOtherLearners() throws Exception {
        final String me = People.learner(accounts, "scalelearner");
        XpEvent e = new XpEvent();
        e.setId("scale-" + me);
        e.setUsername(me);
        e.setLessonId("scale");
        e.setXp(5000000);
        e.setDay((int) (System.currentTimeMillis() / 86400000L));
        e.setCreatedAt(System.currentTimeMillis());
        xpEvents.insert(e);
        Scale.forget(db, "XpEvent", "id = '" + e.getId() + "'");
        String courseId = null;
        for (CourseDto c : learning.courses(me)) {
            if (courseId == null && c.priceCents() == 0) {
                courseId = c.id();
            }
        }
        assertTrue(courseId != null, "no free course to enroll in");
        learning.enroll(me, courseId);
        seed(me, "a", 200);
        long[] board = Scale.measure(() -> assertEquals(20, learning.leaderboard(me).size()));
        final int shown = learning.courses(me).size();
        long[] list = Scale.measure(() -> assertEquals(shown, learning.courses(me).size()));
        assertTrue(board[0] > 0 && list[0] > 0, "the probe saw no statements");
        seed(me, "b", 2000);
        assertTrue(count("xp_event", "username LIKE 'scb%'") == 2000, "XP seed missing");
        assertTrue(count("enrollment", "course_id = '" + courseId + "'") > 2200, "enrollment seed missing");
        long[] board2 = Scale.measure(() -> assertEquals(20, learning.leaderboard(me).size()));
        assertEquals(board[0], board2[0]);
        assertTrue(board2[1] <= board[1], board2[1] + " rows, was " + board[1]);
        long[] list2 = Scale.measure(() -> assertEquals(shown, learning.courses(me).size()));
        assertEquals(list[0], list2[0]);
        assertTrue(list2[1] <= list[1], list2[1] + " rows, was " + list[1]);
    }

    private long count(String table, String where) throws Exception {
        List rs = db.query("SELECT COUNT(*) AS n FROM " + table + " WHERE " + where, new Object[0]);
        return ((Number) ((java.util.Map) rs.get(0)).get("n")).longValue();
    }

    /// `count` learners, each with a profile and with less XP than `me` this week, each enrolled in
    /// the course `me` is enrolled in.
    private void seed(String me, String tag, int count) throws Exception {
        Scale.copies(db, "XpEvent", "username = '" + me + "'", count,
                "id", "'sc" + tag + "' || seq.i",
                "username", "'sc" + tag + "' || seq.i",
                "xp", "src.xp - 1000 - seq.i");
        Scale.copies(db, "Profile", "username = '" + me + "'", count,
                "username", "'sc" + tag + "' || seq.i");
        Scale.copies(db, "Enrollment", "username = '" + me + "'", count,
                "id", "'sc" + tag + "' || seq.i",
                "username", "'sc" + tag + "' || seq.i");
    }
}
