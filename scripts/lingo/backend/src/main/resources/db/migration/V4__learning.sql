-- Courses, lessons, progress, badges, community and payments.

CREATE TABLE course (
    id VARCHAR(64) NOT NULL PRIMARY KEY,
    title VARCHAR(160) NOT NULL,
    language VARCHAR(16) NOT NULL,
    level VARCHAR(8) NOT NULL,
    summary VARCHAR(1000) NOT NULL,
    kind VARCHAR(16) NOT NULL,
    creator VARCHAR(190) NOT NULL,
    price_cents INTEGER NOT NULL,
    accent VARCHAR(16) NOT NULL,
    published SMALLINT NOT NULL,
    created_at BIGINT NOT NULL
);

CREATE INDEX course_creator ON course (creator);

CREATE TABLE lesson (
    id VARCHAR(64) NOT NULL PRIMARY KEY,
    course_id VARCHAR(64) NOT NULL,
    position INTEGER NOT NULL,
    title VARCHAR(160) NOT NULL,
    kind VARCHAR(16) NOT NULL,
    summary VARCHAR(1000) NOT NULL,
    phrases TEXT NOT NULL,
    scenario VARCHAR(1000) NOT NULL,
    video_url VARCHAR(500) NOT NULL,
    minutes INTEGER NOT NULL,
    xp INTEGER NOT NULL
);

CREATE INDEX lesson_course ON lesson (course_id);

CREATE TABLE enrollment (
    id VARCHAR(64) NOT NULL PRIMARY KEY,
    username VARCHAR(190) NOT NULL,
    course_id VARCHAR(64) NOT NULL,
    enrolled_at BIGINT NOT NULL,
    completed_at BIGINT NOT NULL
);

CREATE INDEX enrollment_username ON enrollment (username);

CREATE TABLE lesson_result (
    id VARCHAR(64) NOT NULL PRIMARY KEY,
    username VARCHAR(190) NOT NULL,
    lesson_id VARCHAR(64) NOT NULL,
    course_id VARCHAR(64) NOT NULL,
    best_score INTEGER NOT NULL,
    attempts INTEGER NOT NULL,
    completed_at BIGINT NOT NULL
);

CREATE INDEX lesson_result_user ON lesson_result (username);

CREATE TABLE xp_event (
    id VARCHAR(64) NOT NULL PRIMARY KEY,
    username VARCHAR(190) NOT NULL,
    lesson_id VARCHAR(64) NOT NULL,
    xp INTEGER NOT NULL,
    day INTEGER NOT NULL,
    seconds INTEGER NOT NULL,
    created_at BIGINT NOT NULL
);

CREATE INDEX xp_event_day ON xp_event (day);

CREATE INDEX xp_event_user ON xp_event (username);

CREATE TABLE learner_stats (
    username VARCHAR(190) NOT NULL PRIMARY KEY,
    xp INTEGER NOT NULL,
    streak INTEGER NOT NULL,
    best_streak INTEGER NOT NULL,
    last_day INTEGER NOT NULL,
    freezes INTEGER NOT NULL,
    lessons_done INTEGER NOT NULL,
    seconds INTEGER NOT NULL,
    spoken INTEGER NOT NULL,
    perfect INTEGER NOT NULL,
    pro SMALLINT NOT NULL
);

CREATE TABLE earned_badge (
    id VARCHAR(64) NOT NULL PRIMARY KEY,
    username VARCHAR(190) NOT NULL,
    achievement_id VARCHAR(32) NOT NULL,
    unlocked_at BIGINT NOT NULL
);

CREATE INDEX earned_badge_username ON earned_badge (username);

CREATE TABLE comment (
    id VARCHAR(64) NOT NULL PRIMARY KEY,
    course_id VARCHAR(64) NOT NULL,
    parent_id VARCHAR(64) NOT NULL,
    author VARCHAR(190) NOT NULL,
    text VARCHAR(2000) NOT NULL,
    created_at BIGINT NOT NULL
);

CREATE INDEX comment_course ON comment (course_id);

CREATE TABLE live_session (
    id VARCHAR(64) NOT NULL PRIMARY KEY,
    title VARCHAR(160) NOT NULL,
    language VARCHAR(16) NOT NULL,
    level VARCHAR(8) NOT NULL,
    host VARCHAR(190) NOT NULL,
    starts_at BIGINT NOT NULL,
    minutes INTEGER NOT NULL,
    price_cents INTEGER NOT NULL,
    seats INTEGER NOT NULL,
    state VARCHAR(16) NOT NULL
);

CREATE TABLE seat (
    id VARCHAR(64) NOT NULL PRIMARY KEY,
    session_id VARCHAR(64) NOT NULL,
    username VARCHAR(190) NOT NULL,
    joined_at BIGINT NOT NULL
);

CREATE INDEX seat_session ON seat (session_id);

CREATE TABLE receipt (
    id VARCHAR(64) NOT NULL PRIMARY KEY,
    username VARCHAR(190) NOT NULL,
    kind VARCHAR(16) NOT NULL,
    target_id VARCHAR(64) NOT NULL,
    description VARCHAR(200) NOT NULL,
    amount_cents INTEGER NOT NULL,
    creator VARCHAR(190) NOT NULL,
    creator_share_cents INTEGER NOT NULL,
    created_at BIGINT NOT NULL
);

CREATE INDEX receipt_username ON receipt (username);

CREATE INDEX receipt_creator ON receipt (creator);
