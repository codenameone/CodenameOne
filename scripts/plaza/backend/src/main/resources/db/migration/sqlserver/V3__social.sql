-- The SQL Server version of ../V3__social.sql: NVARCHAR under a binary collation,
-- NVARCHAR(MAX) for long text.

-- One published version of the network-wide settings. The newest version wins.
CREATE TABLE network_setting (
    id NVARCHAR(32) COLLATE Latin1_General_100_BIN2 NOT NULL PRIMARY KEY,
    version BIGINT NOT NULL,
    body NVARCHAR(MAX) COLLATE Latin1_General_100_BIN2 NOT NULL,
    published_at BIGINT NOT NULL,
    published_by NVARCHAR(190) COLLATE Latin1_General_100_BIN2 NOT NULL
);

-- A post: text, link, media or a repost, in the global feed, a group or a profile.
CREATE TABLE post (
    id NVARCHAR(32) COLLATE Latin1_General_100_BIN2 NOT NULL PRIMARY KEY,
    author NVARCHAR(190) COLLATE Latin1_General_100_BIN2 NOT NULL,
    type NVARCHAR(32) COLLATE Latin1_General_100_BIN2 NOT NULL,
    group_id NVARCHAR(32) COLLATE Latin1_General_100_BIN2 NOT NULL,
    created_at BIGINT NOT NULL,
    title NVARCHAR(200) COLLATE Latin1_General_100_BIN2 NOT NULL,
    body NVARCHAR(MAX) COLLATE Latin1_General_100_BIN2 NOT NULL,
    link NVARCHAR(500) COLLATE Latin1_General_100_BIN2 NOT NULL,
    tags NVARCHAR(500) COLLATE Latin1_General_100_BIN2 NOT NULL,
    media NVARCHAR(1000) COLLATE Latin1_General_100_BIN2 NOT NULL,
    repost_of NVARCHAR(32) COLLATE Latin1_General_100_BIN2 NOT NULL,
    visibility NVARCHAR(16) COLLATE Latin1_General_100_BIN2 NOT NULL,
    state NVARCHAR(16) COLLATE Latin1_General_100_BIN2 NOT NULL,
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
    id NVARCHAR(400) COLLATE Latin1_General_100_BIN2 NOT NULL PRIMARY KEY,
    tag NVARCHAR(64) COLLATE Latin1_General_100_BIN2 NOT NULL,
    post_id NVARCHAR(32) COLLATE Latin1_General_100_BIN2 NOT NULL,
    visibility NVARCHAR(16) COLLATE Latin1_General_100_BIN2 NOT NULL
);
CREATE INDEX post_tag_post_id ON post_tag (post_id);

-- One member reacting to a post. The id is postId:username:kind.
CREATE TABLE reaction (
    id NVARCHAR(400) COLLATE Latin1_General_100_BIN2 NOT NULL PRIMARY KEY,
    post_id NVARCHAR(32) COLLATE Latin1_General_100_BIN2 NOT NULL,
    username NVARCHAR(190) COLLATE Latin1_General_100_BIN2 NOT NULL,
    kind NVARCHAR(32) COLLATE Latin1_General_100_BIN2 NOT NULL,
    created_at BIGINT NOT NULL
);
CREATE INDEX reaction_username_post_id ON reaction (username, post_id);
CREATE INDEX reaction_post_id ON reaction (post_id);

-- How many reactions of one kind a post has. The id is postId:kind.
CREATE TABLE reaction_count (
    id NVARCHAR(400) COLLATE Latin1_General_100_BIN2 NOT NULL PRIMARY KEY,
    post_id NVARCHAR(32) COLLATE Latin1_General_100_BIN2 NOT NULL,
    kind NVARCHAR(32) COLLATE Latin1_General_100_BIN2 NOT NULL,
    total INTEGER NOT NULL
);
CREATE INDEX reaction_count_post_id ON reaction_count (post_id);

-- A comment on a post, or a reply to another comment.
CREATE TABLE post_comment (
    id NVARCHAR(32) COLLATE Latin1_General_100_BIN2 NOT NULL PRIMARY KEY,
    post_id NVARCHAR(32) COLLATE Latin1_General_100_BIN2 NOT NULL,
    parent_id NVARCHAR(32) COLLATE Latin1_General_100_BIN2 NOT NULL,
    author NVARCHAR(190) COLLATE Latin1_General_100_BIN2 NOT NULL,
    body NVARCHAR(2000) COLLATE Latin1_General_100_BIN2 NOT NULL,
    created_at BIGINT NOT NULL,
    depth INTEGER NOT NULL,
    state NVARCHAR(16) COLLATE Latin1_General_100_BIN2 NOT NULL
);
CREATE INDEX post_comment_post_id_id ON post_comment (post_id, id);
CREATE INDEX post_comment_author ON post_comment (author);

-- One member following another. State is ACCEPTED or PENDING. The id is follower:followee.
CREATE TABLE follow (
    id NVARCHAR(400) COLLATE Latin1_General_100_BIN2 NOT NULL PRIMARY KEY,
    follower NVARCHAR(190) COLLATE Latin1_General_100_BIN2 NOT NULL,
    followee NVARCHAR(190) COLLATE Latin1_General_100_BIN2 NOT NULL,
    state NVARCHAR(16) COLLATE Latin1_General_100_BIN2 NOT NULL,
    created_at BIGINT NOT NULL
);
CREATE INDEX follow_followee_state ON follow (followee, state);
CREATE INDEX follow_follower_state ON follow (follower, state);

-- A post fanned out into one member's home feed. The id is username:postId.
CREATE TABLE inbox_entry (
    id NVARCHAR(400) COLLATE Latin1_General_100_BIN2 NOT NULL PRIMARY KEY,
    username NVARCHAR(190) COLLATE Latin1_General_100_BIN2 NOT NULL,
    post_id NVARCHAR(32) COLLATE Latin1_General_100_BIN2 NOT NULL,
    author NVARCHAR(190) COLLATE Latin1_General_100_BIN2 NOT NULL,
    created_at BIGINT NOT NULL
);
CREATE INDEX inbox_username_post_id ON inbox_entry (username, post_id);
CREATE INDEX inbox_author ON inbox_entry (author);
CREATE INDEX inbox_post_id ON inbox_entry (post_id);

-- A post a member saved. The id is username:postId.
CREATE TABLE saved_post (
    id NVARCHAR(400) COLLATE Latin1_General_100_BIN2 NOT NULL PRIMARY KEY,
    username NVARCHAR(190) COLLATE Latin1_General_100_BIN2 NOT NULL,
    post_id NVARCHAR(32) COLLATE Latin1_General_100_BIN2 NOT NULL,
    created_at BIGINT NOT NULL
);
CREATE INDEX saved_post_username_post_id ON saved_post (username, post_id);
CREATE INDEX saved_post_post_id ON saved_post (post_id);

-- A group members can join and post into.
CREATE TABLE social_group (
    id NVARCHAR(32) COLLATE Latin1_General_100_BIN2 NOT NULL PRIMARY KEY,
    name NVARCHAR(100) COLLATE Latin1_General_100_BIN2 NOT NULL,
    description NVARCHAR(500) COLLATE Latin1_General_100_BIN2 NOT NULL,
    created_by NVARCHAR(190) COLLATE Latin1_General_100_BIN2 NOT NULL,
    created_at BIGINT NOT NULL,
    members INTEGER NOT NULL
);

-- A member of a group. The id is groupId:username.
CREATE TABLE group_member (
    id NVARCHAR(400) COLLATE Latin1_General_100_BIN2 NOT NULL PRIMARY KEY,
    group_id NVARCHAR(32) COLLATE Latin1_General_100_BIN2 NOT NULL,
    username NVARCHAR(190) COLLATE Latin1_General_100_BIN2 NOT NULL,
    created_at BIGINT NOT NULL
);
CREATE INDEX group_member_username ON group_member (username);
CREATE INDEX group_member_group_id ON group_member (group_id);

-- A member reporting a post or a comment. State is OPEN or CLOSED.
CREATE TABLE content_report (
    id NVARCHAR(32) COLLATE Latin1_General_100_BIN2 NOT NULL PRIMARY KEY,
    target_kind NVARCHAR(16) COLLATE Latin1_General_100_BIN2 NOT NULL,
    target_id NVARCHAR(32) COLLATE Latin1_General_100_BIN2 NOT NULL,
    post_id NVARCHAR(32) COLLATE Latin1_General_100_BIN2 NOT NULL,
    reporter NVARCHAR(190) COLLATE Latin1_General_100_BIN2 NOT NULL,
    reason NVARCHAR(64) COLLATE Latin1_General_100_BIN2 NOT NULL,
    created_at BIGINT NOT NULL,
    state NVARCHAR(16) COLLATE Latin1_General_100_BIN2 NOT NULL
);
CREATE INDEX content_report_state ON content_report (state);
CREATE INDEX content_report_post_id ON content_report (post_id);
CREATE UNIQUE INDEX content_report_target_kind_target_id_reporter_uq ON content_report (target_kind, target_id, reporter);

-- Something that happened to a member: a reply, a reaction, a follow, a mention.
CREATE TABLE notification (
    id NVARCHAR(32) COLLATE Latin1_General_100_BIN2 NOT NULL PRIMARY KEY,
    username NVARCHAR(190) COLLATE Latin1_General_100_BIN2 NOT NULL,
    kind NVARCHAR(16) COLLATE Latin1_General_100_BIN2 NOT NULL,
    actor NVARCHAR(190) COLLATE Latin1_General_100_BIN2 NOT NULL,
    post_id NVARCHAR(32) COLLATE Latin1_General_100_BIN2 NOT NULL,
    body NVARCHAR(280) COLLATE Latin1_General_100_BIN2 NOT NULL,
    created_at BIGINT NOT NULL,
    seen SMALLINT NOT NULL
);
CREATE INDEX notification_username_id ON notification (username, id);
CREATE INDEX notification_post_id ON notification (post_id);

-- An uploaded image or video, keyed by the SHA-256 of its bytes.
CREATE TABLE media (
    id NVARCHAR(64) COLLATE Latin1_General_100_BIN2 NOT NULL PRIMARY KEY,
    kind NVARCHAR(8) COLLATE Latin1_General_100_BIN2 NOT NULL,
    content_type NVARCHAR(64) COLLATE Latin1_General_100_BIN2 NOT NULL,
    width INTEGER NOT NULL,
    height INTEGER NOT NULL,
    bytes BIGINT NOT NULL,
    owner NVARCHAR(190) COLLATE Latin1_General_100_BIN2 NOT NULL,
    created_at BIGINT NOT NULL
);
CREATE INDEX media_owner ON media (owner);

