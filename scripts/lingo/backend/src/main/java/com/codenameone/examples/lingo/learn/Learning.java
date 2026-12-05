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
import com.codename1.backend.ResponseStatusException;
import com.codename1.backend.annotations.Component;
import com.codename1.backend.annotations.Transactional;
import com.codename1.orm.repository.PageRequest;
import com.codenameone.examples.lingo.Ids;
import com.codenameone.examples.lingo.api.AchievementDto;
import com.codenameone.examples.lingo.api.AttemptDto;
import com.codenameone.examples.lingo.api.CourseDetailDto;
import com.codenameone.examples.lingo.api.CourseDto;
import com.codenameone.examples.lingo.api.LeaderEntryDto;
import com.codenameone.examples.lingo.api.LessonDto;
import com.codenameone.examples.lingo.api.PhraseDto;
import com.codenameone.examples.lingo.api.ProgressDto;
import com.codenameone.examples.lingo.api.StatsDto;
import com.codenameone.examples.lingo.cert.Certificates;
import com.codenameone.examples.lingo.domain.Course;
import com.codenameone.examples.lingo.domain.EarnedBadge;
import com.codenameone.examples.lingo.domain.Enrollment;
import com.codenameone.examples.lingo.domain.LearnerStats;
import com.codenameone.examples.lingo.domain.Lesson;
import com.codenameone.examples.lingo.domain.LessonResult;
import com.codenameone.examples.lingo.domain.Profile;
import com.codenameone.examples.lingo.domain.Receipt;
import com.codenameone.examples.lingo.domain.XpEvent;
import com.codenameone.examples.lingo.repository.CertificateRepository;
import com.codenameone.examples.lingo.repository.CourseRepository;
import com.codenameone.examples.lingo.repository.EarnedBadgeRepository;
import com.codenameone.examples.lingo.repository.EnrollmentRepository;
import com.codenameone.examples.lingo.repository.LearnerStatsRepository;
import com.codenameone.examples.lingo.repository.LessonRepository;
import com.codenameone.examples.lingo.repository.LessonResultRepository;
import com.codenameone.examples.lingo.repository.ProfileRepository;
import com.codenameone.examples.lingo.repository.ReceiptRepository;
import com.codenameone.examples.lingo.repository.XpEventRepository;
import java.io.IOException;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/// Progress through courses: experience, levels, streaks, badges and the
/// moment a course is finished and its certificate issued.
///
/// Every number is the server's. The app reports a score and how long a
/// lesson took; what that earns is worked out here, from the lesson's own
/// value, so the leaderboard means something.
@Component
public class Learning {
    /// The experience a day's goal asks for.
    public static final int DAILY_GOAL = 50;
    /// The score a lesson needs to count as done.
    public static final int PASS = 60;
    static final long DAY = 24L * 60 * 60 * 1000;
    /// A freeze is earned every seven days of streak, and at most this many
    /// are kept: a missed day spends one instead of the streak.
    static final int MAX_FREEZES = 2;

    private final CourseRepository courses;
    private final LessonRepository lessons;
    private final EnrollmentRepository enrollments;
    private final LessonResultRepository results;
    private final XpEventRepository events;
    private final LearnerStatsRepository statsRepository;
    private final EarnedBadgeRepository badges;
    private final ReceiptRepository receipts;
    private final CertificateRepository certificateRows;
    private final ProfileRepository profiles;
    private final Certificates certificates;

    public Learning(CourseRepository courses, LessonRepository lessons,
            EnrollmentRepository enrollments, LessonResultRepository results,
            XpEventRepository events, LearnerStatsRepository statsRepository,
            EarnedBadgeRepository badges, ReceiptRepository receipts,
            CertificateRepository certificateRows, ProfileRepository profiles,
            Certificates certificates) {
        this.courses = courses;
        this.lessons = lessons;
        this.enrollments = enrollments;
        this.results = results;
        this.events = events;
        this.statsRepository = statsRepository;
        this.badges = badges;
        this.receipts = receipts;
        this.certificateRows = certificateRows;
        this.profiles = profiles;
        this.certificates = certificates;
    }

    static int today() {
        return (int) (System.currentTimeMillis() / DAY);
    }

    // ------------------------------------------------------------------
    // The catalogue

    @Transactional(readOnly = true)
    public List<CourseDto> courses(String username) {
        Map<String, Enrollment> mine = enrollmentsOf(username);
        List<Course> all = courses.findByPublishedTrueOrderByCreatedAtAsc();
        List<CourseDto> out = new ArrayList<CourseDto>();
        if (all.isEmpty()) {
            return out;
        }
        // The catalogue in a fixed number of queries: per course, dto() asked
        // for lessons, results, a receipt, a profile and an enrollment count.
        List<String> ids = new ArrayList<String>();
        List<String> creators = new ArrayList<String>();
        for (Course course : all) {
            ids.add(course.getId());
            // A house course has no creator (nameOf answers "Lingo" for it);
            // a null or empty id is no profile key, so it stays out of the lookup.
            String creator = course.getCreator();
            if (creator != null && creator.length() > 0 && !creators.contains(creator)) {
                creators.add(creator);
            }
        }
        Map<String, Object[]> sizes = byFirst(lessons.sizes(ids));
        Map<String, Object[]> enrolled = byFirst(enrollments.countsByCourse(ids));
        Map<String, Object[]> done = byFirst(results.completedByCourse(username));
        java.util.Set<String> bought = new java.util.HashSet<String>(receipts.targetsOf(username, "course"));
        Map<String, String> names = new HashMap<String, String>();
        if (!creators.isEmpty()) {
            for (Profile profile : profiles.findAllById(creators)) {
                names.put(profile.getUsername(), profile.getDisplayName());
            }
        }
        for (Course course : all) {
            String id = course.getId();
            Enrollment enrollment = mine.get(id);
            Object[] size = sizes.get(id);
            String creator = course.getCreator();
            String name = creator == null || creator.length() == 0 ? "Lingo"
                    : names.containsKey(creator) ? names.get(creator) : "";
            boolean owns = course.getPriceCents() == 0 || course.getCreator().equals(username)
                    || bought.contains(id);
            out.add(new CourseDto(id, course.getTitle(), course.getLanguage(),
                    course.getLevel(), course.getSummary(), course.getKind(), creator,
                    name, course.getPriceCents(), size == null ? 0 : num(size[1]),
                    size == null ? 0 : num(size[2]), enrollment != null, owns,
                    enrollment == null || !done.containsKey(id) ? 0 : num(done.get(id)[1]),
                    course.getAccent(), course.isPublished(),
                    enrolled.containsKey(id) ? num(enrolled.get(id)[1]) : 0));
        }
        return out;
    }

    private static Map<String, Object[]> byFirst(List<Object[]> rows) {
        Map<String, Object[]> out = new HashMap<String, Object[]>();
        for (Object[] row : rows) {
            out.put(String.valueOf(row[0]), row);
        }
        return out;
    }

    private static int num(Object o) {
        return o instanceof Number ? ((Number) o).intValue() : 0;
    }

    @Transactional(readOnly = true)
    public CourseDetailDto course(String username, String id) {
        Course course = visible(username, id);
        Enrollment enrollment = enrollmentsOf(username).get(id);
        return new CourseDetailDto(dto(course, username, enrollment),
                lessonsOf(course, username));
    }

    @Transactional
    public CourseDto enroll(String username, String id) throws IOException {
        Course course = visible(username, id);
        if (!owns(username, course)) {
            throw new ResponseStatusException(402, "Buy this course to join it");
        }
        Enrollment enrollment = enrollmentsOf(username).get(id);
        if (enrollment == null) {
            enrollment = new Enrollment();
            enrollment.setId(Ids.sha256(username + "|" + id));
            enrollment.setUsername(username);
            enrollment.setCourseId(id);
            enrollment.setEnrolledAt(System.currentTimeMillis());
            enrollments.save(enrollment);
            unlock(username, stats(username, true));
        }
        return dto(course, username, enrollment);
    }

    /// A course anybody may see: published, or the caller's own draft.
    Course visible(String username, String id) {
        Course course = id == null ? null : courses.findById(id);
        if (course == null || (!course.isPublished() && !course.getCreator().equals(username))) {
            throw new ResponseStatusException(404, "No such course");
        }
        return course;
    }

    /// Whether `username` may take `course`: it is free, theirs, or bought.
    public boolean owns(String username, Course course) {
        return course.getPriceCents() == 0 || course.getCreator().equals(username)
                || receipts.existsByUsernameAndKindAndTargetId(username, "course", course.getId());
    }

    public CourseDto dto(Course course, String username, Enrollment enrollment) {
        List<Lesson> all = lessons.findByCourseIdOrderByPositionAsc(course.getId());
        int minutes = 0;
        for (Lesson lesson : all) {
            minutes += lesson.getMinutes();
        }
        int done = 0;
        if (enrollment != null) {
            for (LessonResult result : results.findByUsernameAndCourseId(username,
                    course.getId())) {
                if (result.getCompletedAt() > 0) {
                    done++;
                }
            }
        }
        return new CourseDto(course.getId(), course.getTitle(), course.getLanguage(),
                course.getLevel(), course.getSummary(), course.getKind(), course.getCreator(),
                nameOf(course.getCreator()), course.getPriceCents(), all.size(), minutes,
                enrollment != null, owns(username, course), done, course.getAccent(),
                course.isPublished(), (int) enrollments.countByCourseId(course.getId()));
    }

    List<LessonDto> lessonsOf(Course course, String username) {
        Map<String, LessonResult> mine = new HashMap<String, LessonResult>();
        for (LessonResult result : results.findByUsernameAndCourseId(username, course.getId())) {
            mine.put(result.getLessonId(), result);
        }
        List<LessonDto> out = new ArrayList<LessonDto>();
        boolean open = true;
        for (Lesson lesson : lessons.findByCourseIdOrderByPositionAsc(course.getId())) {
            LessonResult result = mine.get(lesson.getId());
            boolean completed = result != null && result.getCompletedAt() > 0;
            out.add(dto(lesson, completed, result == null ? 0 : result.getBestScore(), !open));
            // Each lesson opens when the one before it is done.
            open = completed;
        }
        return out;
    }

    public static LessonDto dto(Lesson lesson, boolean completed, int best, boolean locked) {
        return new LessonDto(lesson.getId(), lesson.getCourseId(), lesson.getPosition(),
                lesson.getTitle(), lesson.getKind(), lesson.getSummary(),
                phrases(lesson.getPhrases()), lesson.getScenario(), lesson.getVideoUrl(),
                lesson.getMinutes(), lesson.getXp(), completed, best, locked);
    }

    /// The phrases of a lesson, kept as a JSON array of objects.
    public static List<PhraseDto> phrases(String json) {
        List<PhraseDto> out = new ArrayList<PhraseDto>();
        if (json == null || json.length() == 0) {
            return out;
        }
        try {
            Object tree = Json.parse(json);
            if (tree instanceof List) {
                for (Object item : (List) tree) {
                    if (item instanceof Map) {
                        Map row = (Map) item;
                        out.add(new PhraseDto(text(row.get("text")),
                                text(row.get("translation")), text(row.get("hint"))));
                    }
                }
            }
        } catch (IOException malformed) {
            return out;
        }
        return out;
    }

    public static String phrasesJson(List<PhraseDto> phrases) {
        List<Map<String, Object>> rows = new ArrayList<Map<String, Object>>();
        for (int iter = 0; phrases != null && iter < phrases.size(); iter++) {
            PhraseDto phrase = phrases.get(iter);
            Map<String, Object> row = new LinkedHashMap<String, Object>();
            row.put("text", phrase.text() == null ? "" : phrase.text());
            row.put("translation", phrase.translation() == null ? "" : phrase.translation());
            row.put("hint", phrase.hint() == null ? "" : phrase.hint());
            rows.add(row);
        }
        return Json.write(rows);
    }

    private static String text(Object value) {
        return value instanceof String ? (String) value : "";
    }

    // ------------------------------------------------------------------
    // A finished lesson

    @Transactional
    public ProgressDto attempt(String username, String lessonId, AttemptDto attempt)
            throws IOException {
        Lesson lesson = lessonId == null ? null : lessons.findById(lessonId);
        if (lesson == null || attempt == null) {
            throw new ResponseStatusException(404, "No such lesson");
        }
        Course course = visible(username, lesson.getCourseId());
        Enrollment enrollment = enrollmentsOf(username).get(course.getId());
        if (enrollment == null) {
            throw new ResponseStatusException(409, "Join the course first");
        }
        List<LessonDto> path = lessonsOf(course, username);
        for (LessonDto step : path) {
            if (step.id().equals(lessonId) && step.locked()) {
                throw new ResponseStatusException(409, "Finish the lesson before this one first");
            }
        }
        int score = Math.max(0, Math.min(100, attempt.score()));
        int seconds = Math.max(0, Math.min(3600, attempt.seconds()));
        int spoken = Math.max(0, Math.min(100, attempt.spoken()));
        long now = System.currentTimeMillis();

        LessonResult result = null;
        for (LessonResult r : results.findByUsernameAndCourseId(username, course.getId())) {
            if (r.getLessonId().equals(lessonId)) {
                result = r;
            }
        }
        boolean first = result == null || result.getCompletedAt() == 0;
        if (result == null) {
            result = new LessonResult();
            result.setId(Ids.sha256(username + "|" + lessonId));
            result.setUsername(username);
            result.setLessonId(lessonId);
            result.setCourseId(course.getId());
        }
        result.setAttempts(result.getAttempts() + 1);
        result.setBestScore(Math.max(result.getBestScore(), score));
        boolean passed = score >= PASS;
        if (passed && result.getCompletedAt() == 0) {
            result.setCompletedAt(now);
        }
        results.save(result);

        // Full value the first time a lesson is passed, a fifth of it for
        // practising one again, and a little for trying.
        int xp;
        if (!passed) {
            xp = 2;
        } else if (first) {
            xp = lesson.getXp() * score / 100 + (score == 100 ? 5 : 0);
        } else {
            xp = Math.max(1, lesson.getXp() / 5);
        }
        LearnerStats stats = stats(username, true);
        int day = today();
        practised(stats, day);
        stats.setXp(stats.getXp() + xp);
        stats.setSeconds(stats.getSeconds() + seconds);
        stats.setSpoken(stats.getSpoken() + spoken);
        if (passed && first) {
            stats.setLessonsDone(stats.getLessonsDone() + 1);
        }
        if (score == 100) {
            stats.setPerfect(stats.getPerfect() + 1);
        }
        statsRepository.save(stats);
        record(username, lessonId, xp, seconds, day, now);

        boolean completed = false;
        String certificateId = "";
        if (passed && enrollment.getCompletedAt() == 0 && allDone(username, course)) {
            enrollment.setCompletedAt(now);
            enrollments.save(enrollment);
            completed = true;
            certificateId = certificates.issue(username, course, lessonMinutes(course)).getId();
        } else if (enrollment.getCompletedAt() != 0) {
            // Practising a finished course: the app still links to the one
            // certificate issued for it.
            certificateId = certificates.issue(username, course, lessonMinutes(course)).getId();
        }
        List<AchievementDto> unlocked = unlock(username, stats);
        int earned = xp;
        for (AchievementDto badge : unlocked) {
            earned += badge.xp();
        }
        return new ProgressDto(earned, describe(username, stats), unlocked, completed,
                certificateId);
    }

    /// Moves the streak to `day`: on from yesterday, kept by a freeze over
    /// one missed day, or started again.
    static void practised(LearnerStats stats, int day) {
        int last = stats.getLastDay();
        if (last == day) {
            return;
        }
        if (last == day - 1) {
            stats.setStreak(stats.getStreak() + 1);
        } else if (last == day - 2 && stats.getFreezes() > 0 && stats.getStreak() > 0) {
            stats.setFreezes(stats.getFreezes() - 1);
            stats.setStreak(stats.getStreak() + 1);
        } else {
            stats.setStreak(1);
        }
        if (stats.getStreak() % 7 == 0 && stats.getFreezes() < MAX_FREEZES) {
            stats.setFreezes(stats.getFreezes() + 1);
        }
        stats.setBestStreak(Math.max(stats.getBestStreak(), stats.getStreak()));
        stats.setLastDay(day);
    }

    private void record(String username, String lessonId, int xp, int seconds, int day, long now)
            throws IOException {
        XpEvent event = new XpEvent();
        event.setId(Ids.next());
        event.setUsername(username);
        event.setLessonId(lessonId == null ? "" : lessonId);
        event.setXp(xp);
        event.setDay(day);
        event.setSeconds(seconds);
        event.setCreatedAt(now);
        events.save(event);
    }

    private boolean allDone(String username, Course course) {
        List<Lesson> all = lessons.findByCourseIdOrderByPositionAsc(course.getId());
        if (all.isEmpty()) {
            return false;
        }
        int done = 0;
        for (LessonResult result : results.findByUsernameAndCourseId(username, course.getId())) {
            if (result.getCompletedAt() > 0) {
                done++;
            }
        }
        return done >= all.size();
    }

    private int lessonMinutes(Course course) {
        int minutes = 0;
        for (Lesson lesson : lessons.findByCourseIdOrderByPositionAsc(course.getId())) {
            minutes += lesson.getMinutes();
        }
        return minutes;
    }

    // ------------------------------------------------------------------
    // Standing

    /// The running totals of `username`, or blank ones when there are none yet.
    /// Never writes, so a read-only transaction can call it: the build rejects a
    /// read-only method that can reach `stats(username, true)`'s save.
    public LearnerStats currentStats(String username) {
        LearnerStats stats = statsRepository.findById(username);
        if (stats == null) {
            stats = new LearnerStats();
            stats.setUsername(username);
        }
        return stats;
    }

    /// The running totals of `username`, made when `create` and missing.
    public LearnerStats stats(String username, boolean create) {
        LearnerStats stats = statsRepository.findById(username);
        if (stats == null) {
            stats = new LearnerStats();
            stats.setUsername(username);
            if (create) {
                statsRepository.save(stats);
            }
        }
        return stats;
    }

    @Transactional(readOnly = true)
    public StatsDto stats(String username) {
        return describe(username, currentStats(username));
    }

    StatsDto describe(String username, LearnerStats stats) {
        int day = today();
        int[] week = new int[7];
        for (XpEvent event : events.findByUsernameAndDayGreaterThanEqual(username, day - 6)) {
            int at = event.getDay() - (day - 6);
            if (at >= 0 && at < 7) {
                week[at] += event.getXp();
            }
        }
        List<Integer> days = new ArrayList<Integer>();
        for (int value : week) {
            days.add(Integer.valueOf(value));
        }
        int level = level(stats.getXp());
        // A streak that missed yesterday (and has no freeze to cover it)
        // reads as gone, though the row keeps it until the next lesson.
        int streak = stats.getStreak();
        if (stats.getLastDay() < day - 1
                && !(stats.getLastDay() == day - 2 && stats.getFreezes() > 0)) {
            streak = 0;
        }
        return new StatsDto(stats.getXp(), level, stats.getXp() - levelStart(level),
                levelStart(level + 1) - levelStart(level), streak, stats.getBestStreak(),
                week[6], DAILY_GOAL, stats.getLessonsDone(), stats.getSeconds() / 60,
                stats.getFreezes(), stats.isPro(), days);
    }

    /// Level n starts at 50 n (n - 1) experience: 0, 100, 300, 600 ...
    static int levelStart(int level) {
        return 50 * level * (level - 1);
    }

    static int level(int xp) {
        int level = 1;
        while (levelStart(level + 1) <= xp) {
            level++;
        }
        return level;
    }

    @Transactional(readOnly = true)
    public List<AchievementDto> achievements(String username) {
        Map<String, Long> held = new HashMap<String, Long>();
        for (EarnedBadge badge : badges.findByUsername(username)) {
            held.put(badge.getAchievementId(), Long.valueOf(badge.getUnlockedAt()));
        }
        Badges.Counts counts = counts(username, currentStats(username));
        List<AchievementDto> out = new ArrayList<AchievementDto>();
        for (Badges.Badge badge : Badges.ALL) {
            Long at = held.get(badge.id);
            out.add(badge.dto(counts.value(badge.metric), at == null ? 0 : at.longValue()));
        }
        return out;
    }

    /// Awards whatever `stats` now earns and answers what was new. Called
    /// after anything that moves a count: a lesson, a tip, a course joined.
    @Transactional
    public List<AchievementDto> unlock(String username, LearnerStats stats) throws IOException {
        List<String> held = new ArrayList<String>();
        for (EarnedBadge badge : badges.findByUsername(username)) {
            held.add(badge.getAchievementId());
        }
        List<AchievementDto> out = new ArrayList<AchievementDto>();
        long now = System.currentTimeMillis();
        Badges.Counts counts = counts(username, stats);
        for (Badges.Badge badge : Badges.earned(counts, held)) {
            EarnedBadge row = new EarnedBadge();
            row.setId(Ids.sha256(username + "|" + badge.id));
            row.setUsername(username);
            row.setAchievementId(badge.id);
            row.setUnlockedAt(now);
            badges.save(row);
            stats.setXp(stats.getXp() + badge.xp);
            out.add(badge.dto(counts.value(badge.metric), now));
        }
        if (!out.isEmpty()) {
            statsRepository.save(stats);
            int total = 0;
            for (AchievementDto badge : out) {
                total += badge.xp();
            }
            record(username, "", total, 0, today(), now);
        }
        return out;
    }

    private Badges.Counts counts(String username, LearnerStats stats) {
        List<String> languages = new ArrayList<String>();
        for (Enrollment enrollment : enrollments.findByUsername(username)) {
            Course course = courses.findById(enrollment.getCourseId());
            if (course != null && !languages.contains(prefix(course.getLanguage()))) {
                languages.add(prefix(course.getLanguage()));
            }
        }
        int tips = 0;
        for (Receipt receipt : receipts.findByUsernameOrderByCreatedAtDesc(username)) {
            if ("tip".equals(receipt.getKind())) {
                tips++;
            }
        }
        return new Badges.Counts(stats,
                certificateRows.findByUsernameOrderByIssuedAtDesc(username).size(),
                languages.size(), tips);
    }

    /// `es` of `es-ES`: two courses in one language and two regions are
    /// still one language.
    static String prefix(String tag) {
        int dash = tag.indexOf('-');
        return dash < 0 ? tag : tag.substring(0, dash);
    }

    /// This week's experience, Monday to now, highest first, with the
    /// caller's own row marked.
    @Transactional(readOnly = true)
    public List<LeaderEntryDto> leaderboard(String username) {
        int day = today();
        // Day 0 of the epoch was a Thursday; Monday is three days later.
        int monday = day - ((day + 3) % 7);
        // Summed, ordered and cut in SQL; the caller's own row is placed by
        // counting who ranks ahead, so the cost no longer grows with the week.
        List<String> names = new ArrayList<String>();
        List<Integer> xp = new ArrayList<Integer>();
        for (Object[] row : events.totalsSince(monday, new PageRequest(0, 20))) {
            names.add(String.valueOf(row[0]));
            xp.add(Integer.valueOf(num(row[1])));
        }
        int myRank = names.indexOf(username) + 1;
        if (myRank == 0) {
            int mine = events.totalOf(username, monday).intValue();
            myRank = events.countAhead(monday, mine, username).intValue() + 1;
            int at = Math.min(myRank - 1, names.size());
            names.add(at, username);
            xp.add(at, Integer.valueOf(mine));
        }
        Map<String, Profile> shown = new HashMap<String, Profile>();
        for (Profile profile : profiles.findAllById(names)) {
            shown.put(profile.getUsername(), profile);
        }
        List<LeaderEntryDto> out = new ArrayList<LeaderEntryDto>();
        for (int iter = 0; iter < names.size(); iter++) {
            String name = names.get(iter);
            boolean me = name.equals(username);
            if (iter >= 20 && !me) {
                continue;
            }
            Profile profile = shown.get(name);
            if (profile == null) {
                continue;
            }
            LearnerStats stats = currentStats(name);
            out.add(new LeaderEntryDto(me ? myRank : iter + 1, profile.getDisplayName(),
                    xp.get(iter).intValue(), stats.getStreak(), me));
        }
        return out;
    }

    private Map<String, Enrollment> enrollmentsOf(String username) {
        Map<String, Enrollment> out = new HashMap<String, Enrollment>();
        for (Enrollment enrollment : enrollments.findByUsername(username)) {
            out.put(enrollment.getCourseId(), enrollment);
        }
        return out;
    }

    String nameOf(String username) {
        if (username == null || username.length() == 0) {
            return "Lingo";
        }
        Profile profile = profiles.findById(username);
        return profile == null ? "" : profile.getDisplayName();
    }
}
