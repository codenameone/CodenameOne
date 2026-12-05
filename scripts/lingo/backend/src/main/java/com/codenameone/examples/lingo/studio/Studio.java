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
package com.codenameone.examples.lingo.studio;

import com.codename1.appkit.server.Text;
import com.codename1.backend.Base64;
import com.codename1.backend.ResponseStatusException;
import com.codename1.backend.annotations.Component;
import com.codename1.backend.annotations.Transactional;
import com.codenameone.examples.lingo.Ids;
import com.codenameone.examples.lingo.api.CourseDraftDto;
import com.codenameone.examples.lingo.api.CourseDto;
import com.codenameone.examples.lingo.api.LessonDraftDto;
import com.codenameone.examples.lingo.api.LessonDto;
import com.codenameone.examples.lingo.api.LiveDraftDto;
import com.codenameone.examples.lingo.api.LiveSessionDto;
import com.codenameone.examples.lingo.api.PhraseDto;
import com.codenameone.examples.lingo.api.StudioDto;
import com.codenameone.examples.lingo.api.UploadDto;
import com.codenameone.examples.lingo.api.UploadedDto;
import com.codenameone.examples.lingo.community.Community;
import com.codenameone.examples.lingo.domain.Course;
import com.codenameone.examples.lingo.domain.Lesson;
import com.codenameone.examples.lingo.domain.LiveSession;
import com.codenameone.examples.lingo.domain.Receipt;
import com.codenameone.examples.lingo.domain.Upload;
import com.codenameone.examples.lingo.learn.Learning;
import com.codenameone.examples.lingo.live.LiveHub;
import com.codenameone.examples.lingo.repository.CourseRepository;
import com.codenameone.examples.lingo.repository.EnrollmentRepository;
import com.codenameone.examples.lingo.repository.LessonRepository;
import com.codenameone.examples.lingo.repository.LiveSessionRepository;
import com.codenameone.examples.lingo.repository.ReceiptRepository;
import com.codenameone.examples.lingo.repository.UploadRepository;
import java.io.IOException;
import java.util.ArrayList;
import java.util.List;

/// A creator's studio: courses written lesson by lesson, recorded lessons
/// uploaded, live tutorials scheduled and hosted.
@Component
public class Studio {
    static final String[] LEVELS = {"A1", "A2", "B1", "B2", "C1", "C2"};
    static final String[] KINDS = {"phrases", "conversation", "video"};
    static final String[] LANGUAGES = {"es-ES", "fr-FR", "de-DE", "it-IT", "pt-BR", "ja-JP"};
    static final String[] ACCENTS = {"indigo", "coral", "teal", "amber", "rose", "sky"};
    /// The largest recorded lesson, before base 64.
    static final int MAX_UPLOAD = 8 * 1024 * 1024;

    private final CourseRepository courses;
    private final LessonRepository lessons;
    private final LiveSessionRepository sessions;
    private final UploadRepository uploads;
    private final ReceiptRepository receipts;
    private final EnrollmentRepository enrollments;
    private final Learning learning;
    private final Community community;
    private final LiveHub hub;

    public Studio(CourseRepository courses, LessonRepository lessons,
            LiveSessionRepository sessions, UploadRepository uploads, ReceiptRepository receipts,
            EnrollmentRepository enrollments, Learning learning, Community community,
            LiveHub hub) {
        this.courses = courses;
        this.lessons = lessons;
        this.sessions = sessions;
        this.uploads = uploads;
        this.receipts = receipts;
        this.enrollments = enrollments;
        this.learning = learning;
        this.community = community;
        this.hub = hub;
    }

    @Transactional(readOnly = true)
    public StudioDto studio(String username) {
        List<CourseDto> mine = new ArrayList<CourseDto>();
        int learners = 0;
        for (Course course : courses.findByCreatorOrderByCreatedAtAsc(username)) {
            mine.add(learning.dto(course, username, null));
            learners += (int) enrollments.countByCourseId(course.getId());
        }
        List<LiveSessionDto> hosted = new ArrayList<LiveSessionDto>();
        for (LiveSession session : sessions.findByHostOrderByStartsAtAsc(username)) {
            hosted.add(community.dto(session, username));
        }
        int earned = 0;
        for (Receipt receipt : receipts.findByCreatorOrderByCreatedAtDesc(username)) {
            earned += receipt.getCreatorShareCents();
        }
        return new StudioDto(mine, hosted, earned, learners);
    }

    @Transactional
    public CourseDto createCourse(String username, CourseDraftDto draft) throws IOException {
        if (draft == null) {
            throw new ResponseStatusException(400, "A course needs a title");
        }
        Course course = new Course();
        course.setId(Ids.next());
        course.setTitle(Text.required(draft.title(), 160, "A title"));
        course.setLanguage(Text.oneOf(draft.language(), LANGUAGES, "es-ES", "A language"));
        course.setLevel(Text.oneOf(draft.level(), LEVELS, "A1", "A level"));
        course.setSummary(Text.optional(draft.summary(), 1000, "A summary"));
        course.setKind("community");
        course.setCreator(username);
        if (draft.priceCents() < 0 || draft.priceCents() > 20000) {
            throw new ResponseStatusException(400, "A price is between 0 and 200");
        }
        course.setPriceCents(draft.priceCents());
        course.setAccent(Text.oneOf(draft.accent(), ACCENTS, "indigo", "A colour"));
        course.setCreatedAt(System.currentTimeMillis());
        courses.save(course);
        return learning.dto(course, username, null);
    }

    @Transactional
    public LessonDto addLesson(String username, String courseId, LessonDraftDto draft)
            throws IOException {
        Course course = own(username, courseId);
        if (draft == null) {
            throw new ResponseStatusException(400, "A lesson needs a title");
        }
        Lesson lesson = new Lesson();
        lesson.setId(Ids.next());
        lesson.setCourseId(course.getId());
        lesson.setPosition((int) lessons.countByCourseId(course.getId()) + 1);
        lesson.setTitle(Text.required(draft.title(), 160, "A title"));
        lesson.setKind(Text.oneOf(draft.kind(), KINDS, "phrases", "A kind of lesson"));
        lesson.setSummary(Text.optional(draft.summary(), 1000, "A summary"));
        List<PhraseDto> phrases = draft.phrases() == null ? new ArrayList<PhraseDto>()
                : draft.phrases();
        if (phrases.size() > 30) {
            throw new ResponseStatusException(400, "A lesson has at most 30 phrases");
        }
        for (PhraseDto phrase : phrases) {
            Text.required(phrase.text(), 200, "A phrase");
        }
        if ("phrases".equals(lesson.getKind()) && phrases.isEmpty()) {
            throw new ResponseStatusException(400, "Add a phrase to say");
        }
        lesson.setPhrases(Learning.phrasesJson(phrases));
        lesson.setScenario(Text.optional(draft.scenario(), 1000, "A scenario"));
        String video = Text.optional(draft.videoUrl(), 500, "A video");
        if ("video".equals(lesson.getKind()) && video.length() == 0) {
            throw new ResponseStatusException(400, "Record or link the video first");
        }
        lesson.setVideoUrl(video);
        lesson.setMinutes(Math.max(1, Math.min(60, draft.minutes())));
        lesson.setXp(10 + lesson.getMinutes() * 2);
        lessons.save(lesson);
        return Learning.dto(lesson, false, 0, false);
    }

    @Transactional
    public CourseDto publish(String username, String courseId) {
        Course course = own(username, courseId);
        if (lessons.countByCourseId(course.getId()) == 0) {
            throw new ResponseStatusException(409, "Add a lesson before publishing");
        }
        course.setPublished(true);
        courses.save(course);
        return learning.dto(course, username, null);
    }

    @Transactional
    public UploadedDto upload(String username, UploadDto upload) throws IOException {
        if (upload == null || upload.data() == null) {
            throw new ResponseStatusException(400, "Nothing to upload");
        }
        String mime = upload.mime() == null ? "" : upload.mime();
        if (!mime.startsWith("video/") && !mime.startsWith("audio/")) {
            throw new ResponseStatusException(415, "Upload a video or a recording");
        }
        if (upload.data().length() > MAX_UPLOAD / 3 * 4 + 4) {
            throw new ResponseStatusException(413, "A recording is at most 8 MB");
        }
        byte[] data;
        try {
            data = Base64.decode(upload.data());
        } catch (RuntimeException malformed) {
            throw new ResponseStatusException(400, "That is not base 64");
        }
        Upload row = new Upload();
        row.setId(Ids.next());
        row.setUsername(username);
        row.setMime(Text.required(mime, 64, "A type"));
        row.setData(data);
        row.setCreatedAt(System.currentTimeMillis());
        uploads.save(row);
        return new UploadedDto("/media/" + row.getId(), data.length);
    }

    @Transactional
    public LiveSessionDto schedule(String username, LiveDraftDto draft) throws IOException {
        if (draft == null) {
            throw new ResponseStatusException(400, "A session needs a title");
        }
        LiveSession session = new LiveSession();
        session.setId(Ids.next());
        session.setTitle(Text.required(draft.title(), 160, "A title"));
        session.setLanguage(Text.oneOf(draft.language(), LANGUAGES, "es-ES", "A language"));
        session.setLevel(Text.oneOf(draft.level(), LEVELS, "A1", "A level"));
        session.setHost(username);
        long now = System.currentTimeMillis();
        session.setStartsAt(draft.startsAt() < now ? now : draft.startsAt());
        session.setMinutes(Math.max(15, Math.min(180, draft.minutes())));
        if (draft.priceCents() < 0 || draft.priceCents() > 20000) {
            throw new ResponseStatusException(400, "A price is between 0 and 200");
        }
        session.setPriceCents(draft.priceCents());
        session.setSeats(Math.max(1, Math.min(12, draft.seats())));
        session.setState("scheduled");
        sessions.save(session);
        return community.dto(session, username);
    }

    @Transactional
    public LiveSessionDto start(String username, String id) {
        return move(username, id, "live");
    }

    @Transactional
    public LiveSessionDto end(String username, String id) {
        return move(username, id, "ended");
    }

    private LiveSessionDto move(String username, String id, String state) {
        LiveSession session = community.session(id);
        if (!session.getHost().equals(username)) {
            throw new ResponseStatusException(404, "No such session");
        }
        if ("ended".equals(session.getState())) {
            throw new ResponseStatusException(409, "That session has ended");
        }
        session.setState(state);
        sessions.save(session);
        hub.sessionChanged(session.getId(), state, community.members(session.getId()));
        return community.dto(session, username);
    }

    private Course own(String username, String courseId) {
        Course course = courseId == null ? null : courses.findById(courseId);
        if (course == null || !course.getCreator().equals(username)) {
            throw new ResponseStatusException(404, "No such course");
        }
        return course;
    }
}
