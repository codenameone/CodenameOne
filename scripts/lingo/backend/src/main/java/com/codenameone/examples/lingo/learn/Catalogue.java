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
package com.codenameone.examples.lingo.learn;

import com.codename1.backend.Json;
import com.codename1.backend.annotations.Component;
import com.codename1.backend.annotations.Transactional;
import com.codenameone.examples.lingo.Ids;
import com.codenameone.examples.lingo.api.PhraseDto;
import com.codenameone.examples.lingo.domain.Course;
import com.codenameone.examples.lingo.domain.Enrollment;
import com.codenameone.examples.lingo.domain.LearnerStats;
import com.codenameone.examples.lingo.domain.Lesson;
import com.codenameone.examples.lingo.domain.LessonResult;
import com.codenameone.examples.lingo.domain.LiveSession;
import com.codenameone.examples.lingo.domain.Upload;
import com.codenameone.examples.lingo.domain.XpEvent;
import com.codenameone.examples.lingo.repository.CourseRepository;
import com.codenameone.examples.lingo.repository.EnrollmentRepository;
import com.codenameone.examples.lingo.repository.LearnerStatsRepository;
import com.codenameone.examples.lingo.repository.LessonRepository;
import com.codenameone.examples.lingo.repository.LessonResultRepository;
import com.codenameone.examples.lingo.repository.LiveSessionRepository;
import com.codenameone.examples.lingo.repository.UploadRepository;
import com.codenameone.examples.lingo.repository.XpEventRepository;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/// The courses a new server starts with, from `seed/courses.json`.
///
/// The AI-guided courses are seeded everywhere: they are the product, and a
/// deployment without a catalogue has nothing to teach. The community
/// courses, their recorded lessons and the live tutorials belong to the demo
/// creator, so they are seeded only on a development profile, with some
/// progress for the demo learners so the screens have something to show.
@Component
public class Catalogue {
    static final String RESOURCE = "/seed/courses.json";

    private final CourseRepository courses;
    private final LessonRepository lessons;
    private final UploadRepository uploads;
    private final LiveSessionRepository sessions;
    private final EnrollmentRepository enrollments;
    private final LessonResultRepository results;
    private final XpEventRepository events;
    private final LearnerStatsRepository stats;

    public Catalogue(CourseRepository courses, LessonRepository lessons, UploadRepository uploads,
            LiveSessionRepository sessions, EnrollmentRepository enrollments,
            LessonResultRepository results, XpEventRepository events,
            LearnerStatsRepository stats) {
        this.courses = courses;
        this.lessons = lessons;
        this.uploads = uploads;
        this.sessions = sessions;
        this.enrollments = enrollments;
        this.results = results;
        this.events = events;
        this.stats = stats;
    }

    /// Adds every course not yet in the database. `creator` owns the
    /// community courses; null leaves them out.
    @Transactional
    public void seed(String creator) throws IOException {
        Map root = Json.parseObject(read(RESOURCE, "UTF-8"));
        long now = System.currentTimeMillis();
        int order = 0;
        for (Object item : (List) root.get("courses")) {
            Map c = (Map) item;
            boolean community = Boolean.TRUE.equals(c.get("community"));
            String id = (String) c.get("id");
            order++;
            if ((community && creator == null) || courses.findById(id) != null) {
                continue;
            }
            Course course = new Course();
            course.setId(id);
            course.setTitle((String) c.get("title"));
            course.setLanguage((String) c.get("language"));
            course.setLevel((String) c.get("level"));
            course.setSummary((String) c.get("summary"));
            course.setAccent((String) c.get("accent"));
            course.setKind(community ? "community" : "ai");
            course.setCreator(community ? creator : "");
            course.setPriceCents(((Number) c.get("price")).intValue());
            course.setPublished(true);
            // Seconds apart, in file order: the catalogue lists by creation.
            course.setCreatedAt(now - 100000L + order * 1000L);
            courses.save(course);
            int position = 0;
            for (Object l : (List) c.get("lessons")) {
                lessons.save(lesson(course, (Map) l, ++position, creator));
            }
        }
    }

    private Lesson lesson(Course course, Map l, int position, String creator) throws IOException {
        Lesson lesson = new Lesson();
        lesson.setId(course.getId() + "-" + position);
        lesson.setCourseId(course.getId());
        lesson.setPosition(position);
        lesson.setTitle((String) l.get("title"));
        lesson.setKind((String) l.get("kind"));
        lesson.setSummary((String) l.get("summary"));
        List<PhraseDto> phrases = new ArrayList<PhraseDto>();
        Object rows = l.get("phrases");
        if (rows instanceof List) {
            for (Object row : (List) rows) {
                List p = (List) row;
                phrases.add(new PhraseDto((String) p.get(0), (String) p.get(1), (String) p.get(2)));
            }
        }
        lesson.setPhrases(Learning.phrasesJson(phrases));
        Object scenario = l.get("scenario");
        lesson.setScenario(scenario instanceof String ? (String) scenario : "");
        Object video = l.get("video");
        if (video instanceof String) {
            Upload upload = new Upload();
            upload.setId(Ids.next());
            upload.setUsername(creator == null ? "" : creator);
            upload.setMime("video/mp4");
            upload.setData(bytes("/seed/" + video));
            upload.setCreatedAt(System.currentTimeMillis());
            uploads.save(upload);
            lesson.setVideoUrl("/media/" + upload.getId());
        }
        int minutes = ((Number) l.get("minutes")).intValue();
        lesson.setMinutes(minutes);
        lesson.setXp(10 + minutes * 2);
        return lesson;
    }

    /// The demo creator's live tutorials: one on now-ish and free, one paid
    /// tomorrow.
    @Transactional
    public void seedLive(String host) throws IOException {
        if (!sessions.findByHostOrderByStartsAtAsc(host).isEmpty()) {
            return;
        }
        long hour = 60L * 60 * 1000;
        long now = System.currentTimeMillis();
        sessions.save(live(host, "Pronunciation clinic: the Spanish R", "A2", now + hour / 4, 30,
                0, 8));
        sessions.save(live(host, "Mock DELE speaking exam", "B1", now + 26 * hour, 45, 1200, 4));
        sessions.save(live(host, "Tapas vocabulary night", "A1", now + 50 * hour, 40, 500, 10));
    }

    private static LiveSession live(String host, String title, String level, long at, int minutes,
            int price, int seats) throws IOException {
        LiveSession session = new LiveSession();
        session.setId(Ids.next());
        session.setTitle(title);
        session.setLanguage("es-ES");
        session.setLevel(level);
        session.setHost(host);
        session.setStartsAt(at);
        session.setMinutes(minutes);
        session.setPriceCents(price);
        session.setSeats(seats);
        session.setState("scheduled");
        return session;
    }

    /// Progress for a demo learner: enrolled in the travel course with its
    /// first `done` lessons passed, `xp` spread over the last `days` days.
    @Transactional
    public void seedProgress(String username, int done, int xp, int days) throws IOException {
        if (stats.findById(username) != null) {
            return;
        }
        long now = System.currentTimeMillis();
        int today = Learning.today();
        Enrollment enrollment = new Enrollment();
        enrollment.setId(Ids.sha256(username + "|spanish-travel"));
        enrollment.setUsername(username);
        enrollment.setCourseId("spanish-travel");
        enrollment.setEnrolledAt(now - days * Learning.DAY);
        enrollments.save(enrollment);
        for (int iter = 1; iter <= done; iter++) {
            LessonResult result = new LessonResult();
            result.setId(Ids.sha256(username + "|spanish-travel-" + iter));
            result.setUsername(username);
            result.setLessonId("spanish-travel-" + iter);
            result.setCourseId("spanish-travel");
            result.setBestScore(78 + iter * 4);
            result.setAttempts(1);
            result.setCompletedAt(now - (done - iter) * Learning.DAY);
            results.save(result);
        }
        for (int day = 0; day < days; day++) {
            XpEvent event = new XpEvent();
            event.setId(Ids.next());
            event.setUsername(username);
            event.setLessonId("");
            event.setXp(xp / days);
            event.setDay(today - day);
            event.setSeconds(300);
            event.setCreatedAt(now - day * Learning.DAY);
            events.save(event);
        }
        LearnerStats row = new LearnerStats();
        row.setUsername(username);
        row.setXp(xp / days * days);
        row.setStreak(days);
        row.setBestStreak(days);
        row.setLastDay(today);
        row.setLessonsDone(done);
        row.setSeconds(days * 300);
        row.setSpoken(done * 5);
        stats.save(row);
    }

    static String read(String resource, String charset) throws IOException {
        return new String(bytes(resource), charset);
    }

    static byte[] bytes(String resource) throws IOException {
        try (InputStream in = Catalogue.class.getResourceAsStream(resource)) {
            if (in == null) {
                throw new IOException("Missing resource " + resource);
            }
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            byte[] buf = new byte[8192];
            int n;
            while ((n = in.read(buf)) > 0) {
                out.write(buf, 0, n);
            }
            return out.toByteArray();
        }
    }
}
