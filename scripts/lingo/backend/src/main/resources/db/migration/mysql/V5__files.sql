-- The tables that hold files, whose byte type each engine spells its own way.

CREATE TABLE certificate (
    id VARCHAR(64) NOT NULL PRIMARY KEY,
    username VARCHAR(190) NOT NULL,
    course_id VARCHAR(64) NOT NULL,
    learner_name VARCHAR(120) NOT NULL,
    course_title VARCHAR(160) NOT NULL,
    language VARCHAR(16) NOT NULL,
    issued_at BIGINT NOT NULL,
    minutes INTEGER NOT NULL,
    pdf LONGBLOB NOT NULL
);

CREATE INDEX certificate_username ON certificate (username);

CREATE TABLE upload (
    id VARCHAR(64) NOT NULL PRIMARY KEY,
    username VARCHAR(190) NOT NULL,
    mime VARCHAR(64) NOT NULL,
    data LONGBLOB NOT NULL,
    created_at BIGINT NOT NULL
);

CREATE TABLE signing_key (
    id VARCHAR(64) NOT NULL PRIMARY KEY,
    private_key LONGBLOB NOT NULL,
    certificate LONGBLOB NOT NULL,
    created_at BIGINT NOT NULL
);
