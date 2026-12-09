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
package com.codenameone.examples.plaza.feed;

import com.codename1.backend.Base64;
import com.codename1.backend.Crypto;
import com.codename1.backend.ResponseStatusException;
import com.codename1.backend.annotations.Component;
import com.codename1.backend.annotations.Transactional;
import com.codenameone.examples.plaza.Ids;
import com.codenameone.examples.plaza.account.Accounts;
import com.codenameone.examples.plaza.account.Moderation;
import com.codenameone.examples.plaza.api.CommentDto;
import com.codenameone.examples.plaza.api.CountDto;
import com.codenameone.examples.plaza.api.CountsDto;
import com.codenameone.examples.plaza.api.MediaDto;
import com.codenameone.examples.plaza.api.MediaUploadDto;
import com.codenameone.examples.plaza.api.NetworkDto;
import com.codenameone.examples.plaza.api.NewCommentDto;
import com.codenameone.examples.plaza.api.NewPostDto;
import com.codenameone.examples.plaza.api.PostDto;
import com.codenameone.examples.plaza.api.PostTypeDto;
import com.codenameone.examples.plaza.api.ReactDto;
import com.codenameone.examples.plaza.api.ReportDto;
import com.codenameone.examples.plaza.api.UserDto;
import com.codenameone.examples.plaza.domain.ContentReport;
import com.codenameone.examples.plaza.domain.Follow;
import com.codenameone.examples.plaza.domain.GroupMember;
import com.codenameone.examples.plaza.domain.InboxEntry;
import com.codenameone.examples.plaza.domain.Media;
import com.codenameone.examples.plaza.domain.Post;
import com.codenameone.examples.plaza.domain.PostComment;
import com.codenameone.examples.plaza.domain.PostTag;
import com.codenameone.examples.plaza.domain.Reaction;
import com.codenameone.examples.plaza.domain.SavedPost;
import com.codenameone.examples.plaza.live.LiveHub;
import com.codenameone.examples.plaza.media.BlobStore;
import com.codenameone.examples.plaza.network.Network;
import com.codenameone.examples.plaza.web.FeedCaching;
import com.codenameone.examples.plaza.repository.ContentReportRepository;
import com.codenameone.examples.plaza.repository.FollowRepository;
import com.codenameone.examples.plaza.repository.GroupMemberRepository;
import com.codenameone.examples.plaza.repository.InboxEntryRepository;
import com.codenameone.examples.plaza.repository.MediaRepository;
import com.codenameone.examples.plaza.repository.PostCommentRepository;
import com.codenameone.examples.plaza.repository.PostRepository;
import com.codenameone.examples.plaza.repository.PostTagRepository;
import com.codenameone.examples.plaza.repository.ReactionRepository;
import com.codenameone.examples.plaza.repository.SavedPostRepository;
import com.codenameone.examples.plaza.repository.SocialGroupRepository;
import com.codenameone.examples.plaza.social.Notices;

import java.io.IOException;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/// Writing: publishing and taking down posts, reactions, answers, reports and
/// media. The rules come from the network's settings, read for each call, so a
/// published change applies to the very next post.
///
/// A post taken down keeps its row, its inbox entries and its tag rows and only
/// changes state: pages of ids must read the same before and after, because a
/// CDN holds them. Moderation uses [#hide(String)] and [#restore(String)].
@Component
public class Posts {
    private static final long MAX_IMAGE = 8L * 1024L * 1024L;
    private static final long MAX_VIDEO = 25L * 1024L * 1024L;

    private final Network network;
    private final Accounts accounts;
    private final Access access;
    private final Notices notices;
    private final CdnPurger purger;
    private final Counters counters;
    private final Views views;
    private final Moderation moderation;
    private final LiveHub live;
    private final BlobStore blobs;
    private final PostRepository posts;
    private final PostTagRepository tags;
    private final InboxEntryRepository inbox;
    private final FollowRepository follows;
    private final GroupMemberRepository members;
    private final SocialGroupRepository groups;
    private final MediaRepository media;
    private final ReactionRepository reactions;
    private final SavedPostRepository saved;
    private final PostCommentRepository comments;
    private final ContentReportRepository reports;

    public Posts(Network network, Accounts accounts, Access access, Notices notices,
            CdnPurger purger, Counters counters, Views views, Moderation moderation, LiveHub live, BlobStore blobs,
            PostRepository posts, PostTagRepository tags, InboxEntryRepository inbox,
            FollowRepository follows, GroupMemberRepository members,
            SocialGroupRepository groups, MediaRepository media, ReactionRepository reactions,
            SavedPostRepository saved,
            PostCommentRepository comments, ContentReportRepository reports) {
        this.network = network;
        this.accounts = accounts;
        this.access = access;
        this.notices = notices;
        this.purger = purger;
        this.counters = counters;
        this.views = views;
        this.moderation = moderation;
        this.live = live;
        this.blobs = blobs;
        this.posts = posts;
        this.tags = tags;
        this.inbox = inbox;
        this.follows = follows;
        this.members = members;
        this.groups = groups;
        this.media = media;
        this.reactions = reactions;
        this.saved = saved;
        this.comments = comments;
        this.reports = reports;
    }

    private UserDto member(String username) throws IOException {
        UserDto me = accounts.describe(username);
        if (!me.member() || me.suspended()) {
            throw new ResponseStatusException(403, "Your account cannot do that");
        }
        return me;
    }

    private static String clean(String value) {
        return value == null ? "" : value.trim();
    }

    private Post visible(String id, Access.Reader reader) {
        Post post = posts.findById(id);
        if (post == null || !reader.canSee(post)) {
            throw new ResponseStatusException(404, "No such post");
        }
        return post;
    }

    private static boolean http(String link) {
        return link.regionMatches(true, 0, "http://", 0, 7)
                || link.regionMatches(true, 0, "https://", 0, 8);
    }

    private static String hourAgo() {
        String hex = Long.toHexString(System.currentTimeMillis() - 3600000L);
        StringBuilder out = new StringBuilder();
        for (int iter = hex.length(); iter < 12; iter++) {
            out.append('0');
        }
        return out.append(hex).toString();
    }

    // ---- posts ----

    @Transactional
    public PostDto publish(String author, NewPostDto wanted) throws IOException {
        NetworkDto cfg = network.current();
        UserDto me = member(author);
        boolean staff = me.moderator() || me.admin();
        if (wanted == null) {
            throw new ResponseStatusException(400, "No post");
        }
        PostTypeDto type = Network.type(cfg, clean(wanted.type()));
        if (type == null) {
            throw new ResponseStatusException(422, "Unknown post type");
        }
        if (type.staffOnly() && !staff) {
            throw new ResponseStatusException(403, "Only staff may post that type");
        }
        String title = clean(wanted.title());
        String text = clean(wanted.text());
        String link = clean(wanted.link());
        if (title.length() > 0 && !type.title()) {
            throw new ResponseStatusException(422, "This type has no title");
        }
        if (text.length() > 0 && !type.text()) {
            throw new ResponseStatusException(422, "This type has no text");
        }
        if (link.length() > 0 && !type.link()) {
            throw new ResponseStatusException(422, "This type has no link");
        }
        if (title.length() > 200) {
            throw new ResponseStatusException(422, "The title is longer than 200 characters");
        }
        if (text.length() > type.textMax()) {
            throw new ResponseStatusException(422, "The text is longer than " + type.textMax());
        }
        if (link.length() > 500 || link.length() > 0 && !http(link)) {
            throw new ResponseStatusException(422, "The link must be an http or https address");
        }
        List<String> tagList = new ArrayList<String>();
        List<String> askedTags = wanted.tags() == null ? new ArrayList<String>() : wanted.tags();
        for (int iter = 0; iter < askedTags.size(); iter++) {
            String tag = Text.tag(askedTags.get(iter));
            if (tag.length() == 0) {
                throw new ResponseStatusException(422, "A tag has only letters, digits and _");
            }
            if (!tagList.contains(tag)) {
                tagList.add(tag);
            }
        }
        if (tagList.size() > 10) {
            throw new ResponseStatusException(422, "At most 10 tags");
        }
        if (!tagList.isEmpty() && !type.tags()) {
            throw new ResponseStatusException(422, "This type has no tags");
        }
        List<String> mediaIds = checkMedia(author, type, wanted.media());
        String repostOf = clean(wanted.repostOf());
        Access.Reader reader = access.reader(author, staff);
        Post original = null;
        if (repostOf.length() > 0) {
            if (!cfg.reposts()) {
                throw new ResponseStatusException(403, "Reposts are off");
            }
            original = posts.findById(repostOf);
            if (original == null || !Access.PUBLIC.equals(original.getVisibility())
                    || !Access.LIVE.equals(original.getState()) || !reader.canSee(original)) {
                throw new ResponseStatusException(422, "That post cannot be reposted");
            }
        } else if (type.requireMedia() && mediaIds.isEmpty()) {
            throw new ResponseStatusException(422, "This type needs a picture or a video");
        }
        if (repostOf.length() == 0 && title.length() == 0 && text.length() == 0
                && link.length() == 0 && mediaIds.isEmpty()) {
            throw new ResponseStatusException(422, "Nothing to post");
        }
        if (Text.hasWord(title, cfg.bannedWords()) || Text.hasWord(text, cfg.bannedWords())) {
            throw new ResponseStatusException(422, "The post uses a word this network does not allow");
        }
        String group = clean(wanted.group());
        if (group.length() > 0) {
            if (!cfg.groups() || groups.findById(group) == null) {
                throw new ResponseStatusException(422, "No such " + cfg.groupNoun());
            }
            if (members.findById(GroupMember.key(group, author)) == null) {
                throw new ResponseStatusException(403, "Join the " + cfg.groupNoun() + " first");
            }
        }
        if (cfg.postsPerHour() > 0
                && posts.countByAuthorAndIdGreaterThan(author, hourAgo()) >= cfg.postsPerHour()) {
            throw new ResponseStatusException(429, "Too many posts this hour");
        }
        String visibility = visibility(cfg, clean(wanted.visibility()));
        Post post = new Post();
        post.setId(Ids.next());
        post.setAuthor(author);
        post.setType(type.id());
        post.setGroupId(group);
        post.setCreatedAt(Instant.now());
        post.setTitle(title);
        post.setBody(text);
        post.setLink(link);
        post.setTags(Text.join(tagList));
        post.setMedia(Text.join(mediaIds));
        post.setRepostOf(repostOf);
        post.setVisibility(visibility);
        post.setState(Access.LIVE);
        posts.insert(post);
        for (int iter = 0; iter < tagList.size(); iter++) {
            PostTag row = new PostTag();
            row.setId(PostTag.key(tagList.get(iter), post.getId()));
            row.setTag(tagList.get(iter));
            row.setPostId(post.getId());
            row.setVisibility(visibility);
            tags.insert(row);
        }
        if (original != null) {
            counters.reposted(original.getId(), 1);
            notices.add(original.getAuthor(), "repost", author, original.getId(), "");
        }
        fanOut(cfg, post);
        List<Post> one = new ArrayList<Post>();
        one.add(post);
        return views.posts(one).get(0);
    }

    private static String visibility(NetworkDto cfg, String asked) {
        if ("OPEN".equals(cfg.relationship())) {
            return Access.PUBLIC;
        }
        String chosen = cfg.defaultVisibility();
        if (cfg.visibilityChoice() && asked.length() > 0) {
            if (!Access.PUBLIC.equals(asked) && !Access.FOLLOWERS.equals(asked)
                    && !Access.FRIENDS.equals(asked)) {
                throw new ResponseStatusException(422, "Unknown visibility");
            }
            chosen = asked;
        }
        if (Access.FRIENDS.equals(chosen) && !"FRIEND".equals(cfg.relationship())) {
            chosen = Access.FOLLOWERS;
        }
        return chosen;
    }

    private List<String> checkMedia(String author, PostTypeDto type, List<String> asked)
            throws IOException {
        List<String> ids = new ArrayList<String>();
        for (int iter = 0; asked != null && iter < asked.size(); iter++) {
            String id = clean(asked.get(iter));
            if (id.length() > 0 && !ids.contains(id)) {
                ids.add(id);
            }
        }
        if (ids.isEmpty()) {
            return ids;
        }
        List<Media> found = media.findByIdIn(ids);
        int images = 0;
        int videos = 0;
        for (int iter = 0; iter < found.size(); iter++) {
            if ("video".equals(found.get(iter).getKind())) {
                videos++;
            } else {
                images++;
            }
        }
        if (found.size() != ids.size()) {
            throw new ResponseStatusException(422, "Unknown media");
        }
        if (images > type.images() || videos > (type.video() ? 1 : 0)) {
            throw new ResponseStatusException(422, "Too much media for this type");
        }
        // The id is the digest of the bytes, so two members who upload the same
        // file share one row, owned by the first. Anyone who can name it holds
        // the bytes already; the row only has to exist.
        return ids;
    }

    // tag::plaza-fan-out[]
    private void fanOut(NetworkDto cfg, Post post) throws IOException {
        Set<String> to = new HashSet<String>();
        to.add(post.getAuthor());
        if (post.getGroupId().length() > 0) {
            List<GroupMember> in = members.findByGroupId(post.getGroupId());
            for (int iter = 0; iter < in.size(); iter++) {
                to.add(in.get(iter).getUsername());
            }
        } else if (follows.countByFolloweeAndState(post.getAuthor(), Access.ACCEPTED)
                <= cfg.celebrityThreshold()) {
            List<Follow> fans = follows.findByFolloweeAndState(post.getAuthor(), Access.ACCEPTED);
            boolean friendsOnly = Access.FRIENDS.equals(post.getVisibility());
            for (int iter = 0; iter < fans.size(); iter++) {
                String fan = fans.get(iter).getFollower();
                if (!friendsOnly || follows.findById(Follow.key(post.getAuthor(), fan)) != null) {
                    to.add(fan);
                }
            }
        }
        if (post.getRepostOf().length() > 0) {
            // Not into the home of whoever wrote the original: they have it
            // already, and they hear of the repost as a notice. A popular post
            // otherwise came back to its author once per person who shared it.
            Post original = posts.findById(post.getRepostOf());
            if (original != null && !original.getAuthor().equals(post.getAuthor())) {
                to.remove(original.getAuthor());
            }
        }
        for (String name : to) {
            InboxEntry entry = new InboxEntry();
            entry.setId(InboxEntry.key(name, post.getId()));
            entry.setUsername(name);
            entry.setPostId(post.getId());
            entry.setAuthor(post.getAuthor());
            entry.setCreatedAt(post.getCreatedAt());
            inbox.insert(entry);
        }
    }
    // end::plaza-fan-out[]

    /// Takes down a post: its author, or a moderator or admin. Answers the
    /// tombstone. The row stays in every page it was in.
    @Transactional
    public PostDto remove(String username, String id, boolean staff) throws IOException {
        Post post = posts.findById(id);
        if (post == null) {
            throw new ResponseStatusException(404, "No such post");
        }
        if (!staff && !username.equals(post.getAuthor())) {
            throw new ResponseStatusException(403, "Not your post");
        }
        if (Access.LIVE.equals(post.getState())) {
            setState(post, Access.DELETED);
        }
        List<Post> one = new ArrayList<Post>();
        one.add(post);
        return views.posts(one).get(0);
    }

    /// Hides a live post (moderation). Answers false when it was not live.
    @Transactional
    public boolean hide(String id) throws IOException {
        Post post = posts.findById(id);
        if (post == null || !Access.LIVE.equals(post.getState())) {
            return false;
        }
        setState(post, Access.HIDDEN);
        return true;
    }

    /// Brings a hidden post back. A post its author deleted stays deleted.
    @Transactional
    public boolean restore(String id) throws IOException {
        Post post = posts.findById(id);
        if (post == null || !Access.HIDDEN.equals(post.getState())) {
            return false;
        }
        setState(post, Access.LIVE);
        return true;
    }

    private void setState(Post post, String state) {
        boolean wasLive = Access.LIVE.equals(post.getState());
        post.setState(state);
        posts.save(post);
        if (wasLive && post.getRepostOf().length() > 0) {
            counters.reposted(post.getRepostOf(), -1);
        } else if (Access.LIVE.equals(state) && post.getRepostOf().length() > 0) {
            counters.reposted(post.getRepostOf(), 1);
        }
        List<String> keys = new ArrayList<String>();
        keys.add(FeedCaching.key(post.getId()));
        if (!Access.LIVE.equals(state)) {
            // A hidden or deleted post's pictures leave the CDN with it.
            for (String media : Text.split(post.getMedia())) {
                if (media.length() > 0) {
                    keys.add(FeedCaching.mediaKey(media));
                }
            }
        }
        purger.purge(keys);
    }

    // ---- reactions ----

    @Transactional
    public CountsDto react(String username, String id, ReactDto wanted) throws IOException {
        NetworkDto cfg = network.current();
        member(username);
        if (wanted == null || clean(wanted.kind()).length() == 0) {
            throw new ResponseStatusException(400, "No reaction");
        }
        Post post = visible(id, access.reader(username, false));
        if (!Access.LIVE.equals(post.getState())) {
            throw new ResponseStatusException(404, "No such post");
        }
        String kind = clean(wanted.kind());
        if ("save".equals(kind)) {
            if (!cfg.saves()) {
                throw new ResponseStatusException(403, "Saving is off");
            }
            String key = SavedPost.key(username, id);
            boolean has = saved.findById(key) != null;
            if (wanted.on() && !has) {
                SavedPost row = new SavedPost();
                row.setId(key);
                row.setUsername(username);
                row.setPostId(id);
                row.setCreatedAt(Instant.now());
                saved.insert(row);
            } else if (!wanted.on() && has) {
                saved.deleteById(key);
            }
            return numbers(post, cfg);
        }
        if (!cfg.reactions().contains(kind)) {
            throw new ResponseStatusException(422, "Unknown reaction");
        }
        String key = Reaction.key(id, username, kind);
        boolean has = reactions.findById(key) != null;
        if (wanted.on() && !has) {
            if (!"SINGLE".equals(cfg.reactionStyle())) {
                List<Reaction> mine = reactions.findByPostIdAndUsername(id, username);
                for (int iter = 0; iter < mine.size(); iter++) {
                    unreact(post, cfg, mine.get(iter));
                }
            }
            Reaction row = new Reaction();
            row.setId(key);
            row.setPostId(id);
            row.setUsername(username);
            row.setKind(kind);
            row.setCreatedAt(Instant.now());
            reactions.insert(row);
            adjust(post, kind, 1, "down".equals(kind) && "VOTE".equals(cfg.reactionStyle()) ? -1 : 1);
            notices.add(post.getAuthor(), "reaction", username, id, kind);
        } else if (!wanted.on() && has) {
            unreact(post, cfg, reactions.findById(key));
        }
        return numbers(post, cfg);
    }

    /// Counts a reaction on or off. Only in memory: [Counters] writes it, and
    /// the answer is read through [Views], which adds what is pending.
    private void adjust(Post post, String kind, int delta, int scoreDelta) {
        counters.reacted(post.getId(), kind, delta, scoreDelta);
    }

    private void unreact(Post post, NetworkDto cfg, Reaction row) {
        reactions.deleteById(row.getId());
        adjust(post, row.getKind(), -1,
                "down".equals(row.getKind()) && "VOTE".equals(cfg.reactionStyle()) ? 1 : -1);
    }

    private CountsDto numbers(Post post, NetworkDto cfg) {
        List<Post> one = new ArrayList<Post>();
        one.add(post);
        return views.counts(one, cfg).get(0);
    }

    // ---- comments ----

    @Transactional
    public CommentDto comment(String username, String postId, NewCommentDto wanted)
            throws IOException {
        NetworkDto cfg = network.current();
        member(username);
        if ("OFF".equals(cfg.comments())) {
            throw new ResponseStatusException(403, "Comments are off");
        }
        Post post = visible(postId, access.reader(username, false));
        if (!Access.LIVE.equals(post.getState())) {
            throw new ResponseStatusException(404, "No such post");
        }
        String text = wanted == null ? "" : clean(wanted.text());
        if (text.length() == 0 || text.length() > 2000) {
            throw new ResponseStatusException(422, "An answer is 1 to 2000 characters");
        }
        if (Text.hasWord(text, cfg.bannedWords())) {
            throw new ResponseStatusException(422, "The answer uses a word this network does not allow");
        }
        String parentId = wanted.parentId() == null ? "" : clean(wanted.parentId());
        PostComment parent = null;
        int depth = 0;
        if ("FLAT".equals(cfg.comments())) {
            parentId = "";
        } else if (parentId.length() > 0) {
            parent = comments.findById(parentId);
            if (parent == null || !postId.equals(parent.getPostId())) {
                throw new ResponseStatusException(422, "No such answer to reply to");
            }
            depth = parent.getDepth() + 1;
            if (depth > cfg.commentDepth()) {
                throw new ResponseStatusException(422, "Answers nest at most " + cfg.commentDepth());
            }
        }
        PostComment row = new PostComment();
        row.setId(Ids.next());
        row.setPostId(postId);
        row.setParentId(parentId);
        row.setAuthor(username);
        row.setBody(text);
        row.setCreatedAt(Instant.now());
        row.setDepth(depth);
        row.setState(Access.LIVE);
        comments.insert(row);
        counters.commented(postId, 1);
        Set<String> told = new HashSet<String>();
        told.add(username);
        told.add(post.getAuthor());
        notices.add(post.getAuthor(), "reply", username, postId, text);
        if (parent != null && told.add(parent.getAuthor())) {
            notices.add(parent.getAuthor(), "reply", username, postId, text);
        }
        List<String> mentioned = mentions(text);
        for (int iter = 0; iter < mentioned.size(); iter++) {
            if (told.add(mentioned.get(iter))) {
                notices.add(mentioned.get(iter), "mention", username, postId, text);
            }
        }
        List<PostComment> one = new ArrayList<PostComment>();
        one.add(row);
        return views.comments(one).get(0);
    }

    /// The accounts an answer names with `@`, in order, without repeats.
    private List<String> mentions(String text) {
        List<String> out = new ArrayList<String>();
        int at = text.indexOf('@');
        while (at >= 0) {
            int end = at + 1;
            while (end < text.length() && " \t\r\n,;:!?()<>\"'".indexOf(text.charAt(end)) < 0) {
                end++;
            }
            String name = text.substring(at + 1, end);
            while (name.endsWith(".")) {
                name = name.substring(0, name.length() - 1);
            }
            if (name.length() > 0 && !out.contains(name) && accounts.exists(name)) {
                out.add(name);
            }
            at = text.indexOf('@', at + 1);
        }
        return out;
    }

    @Transactional
    public CommentDto removeComment(String username, String id, boolean staff) throws IOException {
        PostComment row = comments.findById(id);
        if (row == null) {
            throw new ResponseStatusException(404, "No such answer");
        }
        if (!staff && !username.equals(row.getAuthor())) {
            throw new ResponseStatusException(403, "Not your answer");
        }
        if (Access.LIVE.equals(row.getState())) {
            row.setState(Access.DELETED);
            comments.save(row);
            counters.commented(row.getPostId(), -1);
            answersChanged(row.getPostId());
        }
        List<PostComment> one = new ArrayList<PostComment>();
        one.add(row);
        return views.comments(one).get(0);
    }

    /// Purges a post's answers from the CDN, which keeps them a few minutes
    /// under the post's key: a removed answer must not outlive its removal.
    public void answersChanged(String postId) {
        List<String> keys = new ArrayList<String>();
        keys.add(FeedCaching.key(postId));
        purger.purge(keys);
    }

    // ---- reports ----

    @Transactional
    public CountDto report(String reporter, ReportDto wanted) throws IOException {
        NetworkDto cfg = network.current();
        member(reporter);
        if (wanted == null) {
            throw new ResponseStatusException(400, "No report");
        }
        String kind = clean(wanted.targetKind());
        String targetId = clean(wanted.targetId());
        if (!"post".equals(kind) && !"comment".equals(kind)) {
            throw new ResponseStatusException(422, "Report a post or a comment");
        }
        if (!cfg.reportReasons().contains(clean(wanted.reason()))) {
            throw new ResponseStatusException(422, "Unknown reason");
        }
        String postId = targetId;
        if ("comment".equals(kind)) {
            PostComment c = comments.findById(targetId);
            if (c == null) {
                throw new ResponseStatusException(404, "No such answer");
            }
            postId = c.getPostId();
        }
        Post post = visible(postId, access.reader(reporter, false));
        List<ContentReport> before = reports.findByTargetKindAndTargetId(kind, targetId);
        for (int iter = 0; iter < before.size(); iter++) {
            if (reporter.equals(before.get(iter).getReporter())) {
                return new CountDto((int) reports.countByTargetKindAndTargetIdAndState(kind,
                        targetId, "OPEN"));
            }
        }
        ContentReport row = new ContentReport();
        row.setId(Ids.next());
        row.setTargetKind(kind);
        row.setTargetId(targetId);
        row.setPostId(postId);
        row.setReporter(reporter);
        row.setReason(clean(wanted.reason()));
        row.setCreatedAt(Instant.now());
        row.setState("OPEN");
        reports.insert(row);
        posts.addReports(postId, 1);
        int open = (int) reports.countByTargetKindAndTargetIdAndState(kind, targetId, "OPEN");
        if ("post".equals(kind) && cfg.autoHideReports() > 0 && open >= cfg.autoHideReports()
                && hide(postId)) {
            moderation.record(post.getAuthor(), "system", "autohide",
                    "post " + postId + " after " + open + " reports");
        }
        Map<String, Object> frame = new HashMap<String, Object>();
        frame.put("type", "report");
        frame.put("targetKind", kind);
        frame.put("targetId", targetId);
        live.toStaff(frame);
        return new CountDto(open);
    }

    // ---- media ----

    @Transactional
    public MediaDto upload(String owner, MediaUploadDto wanted) throws IOException {
        member(owner);
        if (wanted == null || wanted.dataBase64() == null) {
            throw new ResponseStatusException(400, "No media");
        }
        String type = clean(wanted.contentType());
        boolean image = "image/jpeg".equals(type) || "image/png".equals(type)
                || "image/webp".equals(type) || "image/gif".equals(type);
        boolean video = "video/mp4".equals(type) || "video/webm".equals(type);
        if (!image && !video) {
            throw new ResponseStatusException(415, "Unsupported media type");
        }
        byte[] bytes;
        try {
            bytes = Base64.decode(wanted.dataBase64());
        } catch (RuntimeException bad) {
            throw new ResponseStatusException(400, "The data is not base64");
        }
        if (bytes == null || bytes.length == 0) {
            throw new ResponseStatusException(400, "No data");
        }
        if (bytes.length > (image ? MAX_IMAGE : MAX_VIDEO)) {
            throw new ResponseStatusException(413, "Too large");
        }
        String id = Ids.hex(Crypto.sha256(bytes));
        Media row = media.findById(id);
        if (row == null) {
            row = new Media();
            row.setId(id);
            row.setKind(image ? "image" : "video");
            row.setContentType(type);
            row.setWidth(Math.max(0, wanted.width()));
            row.setHeight(Math.max(0, wanted.height()));
            row.setBytes(bytes.length);
            row.setOwner(owner);
            row.setCreatedAt(Instant.now());
            media.insert(row);
        }
        blobs.put(id, bytes);
        return Views.media(row);
    }
}
