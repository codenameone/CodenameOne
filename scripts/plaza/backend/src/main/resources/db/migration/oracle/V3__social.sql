-- The Oracle version of ../V3__social.sql. Text columns are nullable (Oracle stores
-- '' as NULL; the ORM reads NULL back as ''), long text is a CLOB.

-- One published version of the network-wide settings. The newest version wins.
CREATE TABLE network_setting (
    id VARCHAR2(32 CHAR) NOT NULL PRIMARY KEY,
    version NUMBER(19) NOT NULL,
    body CLOB,
    published_at NUMBER(19) NOT NULL,
    published_by VARCHAR2(190 CHAR)
);

-- A post: text, link, media or a repost, in the global feed, a group or a profile.
CREATE TABLE post (
    id VARCHAR2(32 CHAR) NOT NULL PRIMARY KEY,
    author VARCHAR2(190 CHAR),
    type VARCHAR2(32 CHAR),
    group_id VARCHAR2(32 CHAR),
    created_at NUMBER(19) NOT NULL,
    title VARCHAR2(200 CHAR),
    body CLOB,
    link VARCHAR2(500 CHAR),
    tags VARCHAR2(500 CHAR),
    media VARCHAR2(1000 CHAR),
    repost_of VARCHAR2(32 CHAR),
    visibility VARCHAR2(16 CHAR),
    state VARCHAR2(16 CHAR),
    reactions NUMBER(10) NOT NULL,
    score NUMBER(10) NOT NULL,
    comments NUMBER(10) NOT NULL,
    reposts NUMBER(10) NOT NULL,
    reports NUMBER(10) NOT NULL
);
CREATE INDEX post_author_id ON post (author, id);
CREATE INDEX post_group_id_id ON post (group_id, id);
CREATE INDEX post_visibility_state_id ON post (visibility, state, id);

-- Which posts carry a tag. The id is tag:postId.
CREATE TABLE post_tag (
    id VARCHAR2(400 CHAR) NOT NULL PRIMARY KEY,
    tag VARCHAR2(64 CHAR),
    post_id VARCHAR2(32 CHAR),
    visibility VARCHAR2(16 CHAR)
);
CREATE INDEX post_tag_post_id ON post_tag (post_id);

-- One member reacting to a post. The id is postId:username:kind.
CREATE TABLE reaction (
    id VARCHAR2(400 CHAR) NOT NULL PRIMARY KEY,
    post_id VARCHAR2(32 CHAR),
    username VARCHAR2(190 CHAR),
    kind VARCHAR2(32 CHAR),
    created_at NUMBER(19) NOT NULL
);
CREATE INDEX reaction_username_post_id ON reaction (username, post_id);
CREATE INDEX reaction_post_id ON reaction (post_id);

-- How many reactions of one kind a post has. The id is postId:kind.
CREATE TABLE reaction_count (
    id VARCHAR2(400 CHAR) NOT NULL PRIMARY KEY,
    post_id VARCHAR2(32 CHAR),
    kind VARCHAR2(32 CHAR),
    total NUMBER(10) NOT NULL
);
CREATE INDEX reaction_count_post_id ON reaction_count (post_id);

-- A comment on a post, or a reply to another comment.
CREATE TABLE post_comment (
    id VARCHAR2(32 CHAR) NOT NULL PRIMARY KEY,
    post_id VARCHAR2(32 CHAR),
    parent_id VARCHAR2(32 CHAR),
    author VARCHAR2(190 CHAR),
    body VARCHAR2(2000 CHAR),
    created_at NUMBER(19) NOT NULL,
    depth NUMBER(10) NOT NULL,
    state VARCHAR2(16 CHAR)
);
CREATE INDEX post_comment_post_id_id ON post_comment (post_id, id);
CREATE INDEX post_comment_author ON post_comment (author);

-- One member following another. State is ACCEPTED or PENDING. The id is follower:followee.
CREATE TABLE follow (
    id VARCHAR2(400 CHAR) NOT NULL PRIMARY KEY,
    follower VARCHAR2(190 CHAR),
    followee VARCHAR2(190 CHAR),
    state VARCHAR2(16 CHAR),
    created_at NUMBER(19) NOT NULL
);
CREATE INDEX follow_followee_state ON follow (followee, state);
CREATE INDEX follow_follower_state ON follow (follower, state);

-- A post fanned out into one member's home feed. The id is username:postId.
CREATE TABLE inbox_entry (
    id VARCHAR2(400 CHAR) NOT NULL PRIMARY KEY,
    username VARCHAR2(190 CHAR),
    post_id VARCHAR2(32 CHAR),
    author VARCHAR2(190 CHAR),
    created_at NUMBER(19) NOT NULL
);
CREATE INDEX inbox_username_post_id ON inbox_entry (username, post_id);
CREATE INDEX inbox_author ON inbox_entry (author);
CREATE INDEX inbox_post_id ON inbox_entry (post_id);

-- A post a member saved. The id is username:postId.
CREATE TABLE saved_post (
    id VARCHAR2(400 CHAR) NOT NULL PRIMARY KEY,
    username VARCHAR2(190 CHAR),
    post_id VARCHAR2(32 CHAR),
    created_at NUMBER(19) NOT NULL
);
CREATE INDEX saved_post_username_post_id ON saved_post (username, post_id);
CREATE INDEX saved_post_post_id ON saved_post (post_id);

-- A group members can join and post into.
CREATE TABLE social_group (
    id VARCHAR2(32 CHAR) NOT NULL PRIMARY KEY,
    name VARCHAR2(100 CHAR),
    description VARCHAR2(500 CHAR),
    created_by VARCHAR2(190 CHAR),
    created_at NUMBER(19) NOT NULL,
    members NUMBER(10) NOT NULL
);

-- A member of a group. The id is groupId:username.
CREATE TABLE group_member (
    id VARCHAR2(400 CHAR) NOT NULL PRIMARY KEY,
    group_id VARCHAR2(32 CHAR),
    username VARCHAR2(190 CHAR),
    created_at NUMBER(19) NOT NULL
);
CREATE INDEX group_member_username ON group_member (username);
CREATE INDEX group_member_group_id ON group_member (group_id);

-- A member reporting a post or a comment. State is OPEN or CLOSED.
CREATE TABLE content_report (
    id VARCHAR2(32 CHAR) NOT NULL PRIMARY KEY,
    target_kind VARCHAR2(16 CHAR),
    target_id VARCHAR2(32 CHAR),
    post_id VARCHAR2(32 CHAR),
    reporter VARCHAR2(190 CHAR),
    reason VARCHAR2(64 CHAR),
    created_at NUMBER(19) NOT NULL,
    state VARCHAR2(16 CHAR)
);
CREATE INDEX content_report_state ON content_report (state);
CREATE INDEX content_report_post_id ON content_report (post_id);
CREATE UNIQUE INDEX content_report_target_kind_target_id_reporter_uq ON content_report (target_kind, target_id, reporter);

-- Something that happened to a member: a reply, a reaction, a follow, a mention.
CREATE TABLE notification (
    id VARCHAR2(32 CHAR) NOT NULL PRIMARY KEY,
    username VARCHAR2(190 CHAR),
    kind VARCHAR2(16 CHAR),
    actor VARCHAR2(190 CHAR),
    post_id VARCHAR2(32 CHAR),
    body VARCHAR2(280 CHAR),
    created_at NUMBER(19) NOT NULL,
    seen NUMBER(5) NOT NULL
);
CREATE INDEX notification_username_id ON notification (username, id);
CREATE INDEX notification_post_id ON notification (post_id);

-- An uploaded image or video, keyed by the SHA-256 of its bytes.
CREATE TABLE media (
    id VARCHAR2(64 CHAR) NOT NULL PRIMARY KEY,
    kind VARCHAR2(8 CHAR),
    content_type VARCHAR2(64 CHAR),
    width NUMBER(10) NOT NULL,
    height NUMBER(10) NOT NULL,
    bytes NUMBER(19) NOT NULL,
    owner VARCHAR2(190 CHAR),
    created_at NUMBER(19) NOT NULL
);
CREATE INDEX media_owner ON media (owner);

