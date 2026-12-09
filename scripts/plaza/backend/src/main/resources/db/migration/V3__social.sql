-- The social network: network settings, posts and everything around them.
--
-- Written once for SQLite, PostgreSQL and MySQL, like V1: a yes/no is a SMALLINT 0/1 and a
-- time is milliseconds since the epoch in a BIGINT. The ORM has no composite keys, so a
-- table keyed by a pair has one VARCHAR id made of the two (postId:username) beside
-- the separate columns that queries use.

-- One published version of the network-wide settings. The newest version wins.
CREATE TABLE network_setting (
    id VARCHAR(32) NOT NULL PRIMARY KEY,
    version BIGINT NOT NULL,
    body TEXT NOT NULL,
    published_at BIGINT NOT NULL,
    published_by VARCHAR(190) NOT NULL
);

-- A post: text, link, media or a repost, in the global feed, a group or a profile.
CREATE TABLE post (
    id VARCHAR(32) NOT NULL PRIMARY KEY,
    author VARCHAR(190) NOT NULL,
    type VARCHAR(32) NOT NULL,
    group_id VARCHAR(32) NOT NULL,
    created_at BIGINT NOT NULL,
    title VARCHAR(200) NOT NULL,
    body TEXT NOT NULL,
    link VARCHAR(500) NOT NULL,
    tags VARCHAR(500) NOT NULL,
    media VARCHAR(1000) NOT NULL,
    repost_of VARCHAR(32) NOT NULL,
    visibility VARCHAR(16) NOT NULL,
    state VARCHAR(16) NOT NULL,
    reactions INTEGER NOT NULL,
    score INTEGER NOT NULL,
    comments INTEGER NOT NULL,
    reposts INTEGER NOT NULL,
    reports INTEGER NOT NULL
);
CREATE INDEX post_author_id ON post (author, id);
CREATE INDEX post_group_id_id ON post (group_id, id);
CREATE INDEX post_visibility_state_id ON post (visibility, state, id);

-- Which posts carry a tag. The id is tag:postId.
CREATE TABLE post_tag (
    id VARCHAR(400) NOT NULL PRIMARY KEY,
    tag VARCHAR(64) NOT NULL,
    post_id VARCHAR(32) NOT NULL,
    visibility VARCHAR(16) NOT NULL
);
CREATE INDEX post_tag_post_id ON post_tag (post_id);

-- One member reacting to a post. The id is postId:username:kind.
CREATE TABLE reaction (
    id VARCHAR(400) NOT NULL PRIMARY KEY,
    post_id VARCHAR(32) NOT NULL,
    username VARCHAR(190) NOT NULL,
    kind VARCHAR(32) NOT NULL,
    created_at BIGINT NOT NULL
);
CREATE INDEX reaction_username_post_id ON reaction (username, post_id);
CREATE INDEX reaction_post_id ON reaction (post_id);

-- How many reactions of one kind a post has. The id is postId:kind.
CREATE TABLE reaction_count (
    id VARCHAR(400) NOT NULL PRIMARY KEY,
    post_id VARCHAR(32) NOT NULL,
    kind VARCHAR(32) NOT NULL,
    total INTEGER NOT NULL
);
CREATE INDEX reaction_count_post_id ON reaction_count (post_id);

-- A comment on a post, or a reply to another comment.
CREATE TABLE post_comment (
    id VARCHAR(32) NOT NULL PRIMARY KEY,
    post_id VARCHAR(32) NOT NULL,
    parent_id VARCHAR(32) NOT NULL,
    author VARCHAR(190) NOT NULL,
    body VARCHAR(2000) NOT NULL,
    created_at BIGINT NOT NULL,
    depth INTEGER NOT NULL,
    state VARCHAR(16) NOT NULL
);
CREATE INDEX post_comment_post_id_id ON post_comment (post_id, id);
CREATE INDEX post_comment_author ON post_comment (author);

-- One member following another. State is ACCEPTED or PENDING. The id is follower:followee.
CREATE TABLE follow (
    id VARCHAR(400) NOT NULL PRIMARY KEY,
    follower VARCHAR(190) NOT NULL,
    followee VARCHAR(190) NOT NULL,
    state VARCHAR(16) NOT NULL,
    created_at BIGINT NOT NULL
);
CREATE INDEX follow_followee_state ON follow (followee, state);
CREATE INDEX follow_follower_state ON follow (follower, state);

-- A post fanned out into one member's home feed. The id is username:postId.
CREATE TABLE inbox_entry (
    id VARCHAR(400) NOT NULL PRIMARY KEY,
    username VARCHAR(190) NOT NULL,
    post_id VARCHAR(32) NOT NULL,
    author VARCHAR(190) NOT NULL,
    created_at BIGINT NOT NULL
);
CREATE INDEX inbox_username_post_id ON inbox_entry (username, post_id);
CREATE INDEX inbox_author ON inbox_entry (author);
CREATE INDEX inbox_post_id ON inbox_entry (post_id);

-- A post a member saved. The id is username:postId.
CREATE TABLE saved_post (
    id VARCHAR(400) NOT NULL PRIMARY KEY,
    username VARCHAR(190) NOT NULL,
    post_id VARCHAR(32) NOT NULL,
    created_at BIGINT NOT NULL
);
CREATE INDEX saved_post_username_post_id ON saved_post (username, post_id);
CREATE INDEX saved_post_post_id ON saved_post (post_id);

-- A group members can join and post into.
CREATE TABLE social_group (
    id VARCHAR(32) NOT NULL PRIMARY KEY,
    name VARCHAR(100) NOT NULL,
    description VARCHAR(500) NOT NULL,
    created_by VARCHAR(190) NOT NULL,
    created_at BIGINT NOT NULL,
    members INTEGER NOT NULL
);

-- A member of a group. The id is groupId:username.
CREATE TABLE group_member (
    id VARCHAR(400) NOT NULL PRIMARY KEY,
    group_id VARCHAR(32) NOT NULL,
    username VARCHAR(190) NOT NULL,
    created_at BIGINT NOT NULL
);
CREATE INDEX group_member_username ON group_member (username);
CREATE INDEX group_member_group_id ON group_member (group_id);

-- A member reporting a post or a comment. State is OPEN or CLOSED.
CREATE TABLE content_report (
    id VARCHAR(32) NOT NULL PRIMARY KEY,
    target_kind VARCHAR(16) NOT NULL,
    target_id VARCHAR(32) NOT NULL,
    post_id VARCHAR(32) NOT NULL,
    reporter VARCHAR(190) NOT NULL,
    reason VARCHAR(64) NOT NULL,
    created_at BIGINT NOT NULL,
    state VARCHAR(16) NOT NULL
);
CREATE INDEX content_report_state ON content_report (state);
CREATE INDEX content_report_post_id ON content_report (post_id);
CREATE UNIQUE INDEX content_report_target_kind_target_id_reporter_uq ON content_report (target_kind, target_id, reporter);

-- Something that happened to a member: a reply, a reaction, a follow, a mention.
CREATE TABLE notification (
    id VARCHAR(32) NOT NULL PRIMARY KEY,
    username VARCHAR(190) NOT NULL,
    kind VARCHAR(16) NOT NULL,
    actor VARCHAR(190) NOT NULL,
    post_id VARCHAR(32) NOT NULL,
    body VARCHAR(280) NOT NULL,
    created_at BIGINT NOT NULL,
    seen SMALLINT NOT NULL
);
CREATE INDEX notification_username_id ON notification (username, id);
CREATE INDEX notification_post_id ON notification (post_id);

-- An uploaded image or video, keyed by the SHA-256 of its bytes.
CREATE TABLE media (
    id VARCHAR(64) NOT NULL PRIMARY KEY,
    kind VARCHAR(8) NOT NULL,
    content_type VARCHAR(64) NOT NULL,
    width INTEGER NOT NULL,
    height INTEGER NOT NULL,
    bytes BIGINT NOT NULL,
    owner VARCHAR(190) NOT NULL,
    created_at BIGINT NOT NULL
);
CREATE INDEX media_owner ON media (owner);

