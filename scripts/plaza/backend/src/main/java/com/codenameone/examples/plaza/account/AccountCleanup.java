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
package com.codenameone.examples.plaza.account;

import com.codename1.backend.annotations.Component;
import com.codenameone.examples.plaza.domain.GroupMember;
import com.codenameone.examples.plaza.domain.Post;
import com.codenameone.examples.plaza.domain.PostComment;
import com.codenameone.examples.plaza.domain.Reaction;
import com.codenameone.examples.plaza.domain.ReactionCount;
import com.codenameone.examples.plaza.feed.CdnPurger;
import com.codenameone.examples.plaza.web.FeedCaching;
import com.codenameone.examples.plaza.repository.ContentReportRepository;
import com.codenameone.examples.plaza.repository.FollowRepository;
import com.codenameone.examples.plaza.repository.GroupMemberRepository;
import com.codenameone.examples.plaza.repository.InboxEntryRepository;
import com.codenameone.examples.plaza.repository.LiveTicketRepository;
import com.codenameone.examples.plaza.repository.MediaRepository;
import com.codenameone.examples.plaza.repository.NotificationRepository;
import com.codenameone.examples.plaza.repository.PostCommentRepository;
import com.codenameone.examples.plaza.repository.PostRepository;
import com.codenameone.examples.plaza.repository.ReactionCountRepository;
import com.codenameone.examples.plaza.repository.ReactionRepository;
import com.codenameone.examples.plaza.repository.SavedPostRepository;
import com.codenameone.examples.plaza.repository.SocialGroupRepository;
import com.codenameone.examples.plaza.repository.PhoneCodeRepository;
import com.codenameone.examples.plaza.repository.PreferenceRepository;
import com.codenameone.examples.plaza.repository.PushDeviceRepository;

import java.util.ArrayList;
import java.util.List;

/// Removes what a closed account leaves behind besides its sign-in and profile:
/// its settings, its pending phone code, its live-channel tickets and its push
/// devices, and what it did in the network: posts and answers (kept as
/// tombstones, so pages of ids stay as they were), reactions, follows, inbox,
/// saved posts, memberships, notices, reports and uploads.
@Component
public class AccountCleanup {
    private final PreferenceRepository preferences;
    private final PhoneCodeRepository codes;
    private final LiveTicketRepository tickets;
    private final PushDeviceRepository pushDevices;
    private final PostRepository posts;
    private final PostCommentRepository comments;
    private final ReactionRepository reactions;
    private final ReactionCountRepository counts;
    private final FollowRepository follows;
    private final InboxEntryRepository inbox;
    private final SavedPostRepository saved;
    private final GroupMemberRepository members;
    private final SocialGroupRepository groups;
    private final NotificationRepository notifications;
    private final ContentReportRepository reports;
    private final MediaRepository media;
    private final CdnPurger purger;

    public AccountCleanup(PreferenceRepository preferences, PhoneCodeRepository codes,
            LiveTicketRepository tickets, PushDeviceRepository pushDevices,
            PostRepository posts, PostCommentRepository comments, ReactionRepository reactions,
            ReactionCountRepository counts, FollowRepository follows,
            InboxEntryRepository inbox, SavedPostRepository saved,
            GroupMemberRepository members, SocialGroupRepository groups,
            NotificationRepository notifications, ContentReportRepository reports,
            MediaRepository media, CdnPurger purger) {
        this.posts = posts;
        this.comments = comments;
        this.reactions = reactions;
        this.counts = counts;
        this.follows = follows;
        this.inbox = inbox;
        this.saved = saved;
        this.members = members;
        this.groups = groups;
        this.notifications = notifications;
        this.reports = reports;
        this.media = media;
        this.purger = purger;
        this.preferences = preferences;
        this.codes = codes;
        this.tickets = tickets;
        this.pushDevices = pushDevices;
    }

    public void removeEverythingOf(String username) {
        preferences.deleteByUsername(username);
        codes.deleteByUsername(username);
        tickets.deleteByUsername(username);
        pushDevices.deleteByUsername(username);
        List<String> purge = new ArrayList<String>();
        List<Post> mine = posts.findByAuthor(username);
        for (int iter = 0; iter < mine.size(); iter++) {
            Post post = mine.get(iter);
            if (!"deleted".equals(post.getState())) {
                post.setState("deleted");
                posts.save(post);
                purge.add(FeedCaching.key(post.getId()));
            }
        }
        List<PostComment> answers = comments.findByAuthor(username);
        for (int iter = 0; iter < answers.size(); iter++) {
            PostComment answer = answers.get(iter);
            if ("live".equals(answer.getState())) {
                answer.setState("deleted");
                comments.save(answer);
                posts.addComments(answer.getPostId(), -1);
                String key = FeedCaching.key(answer.getPostId());
                if (!purge.contains(key)) {
                    purge.add(key);
                }
            }
        }
        // Their reactions leave the numbers of other people's posts too.
        List<Reaction> given = reactions.findByUsername(username);
        for (int iter = 0; iter < given.size(); iter++) {
            Reaction r = given.get(iter);
            String key = ReactionCount.key(r.getPostId(), r.getKind());
            if (counts.findById(key) != null) {
                counts.add(key, -1);
            }
            posts.addReactions(r.getPostId(), -1);
            posts.addScore(r.getPostId(), "down".equals(r.getKind()) ? 1 : -1);
        }
        reactions.deleteByUsername(username);
        follows.deleteByFollower(username);
        follows.deleteByFollowee(username);
        inbox.deleteByUsername(username);
        saved.deleteByUsername(username);
        List<GroupMember> joined = members.findByUsername(username);
        for (int iter = 0; iter < joined.size(); iter++) {
            groups.addMembers(joined.get(iter).getGroupId(), -1);
        }
        members.deleteByUsername(username);
        notifications.deleteByUsername(username);
        notifications.deleteByActor(username);
        reports.deleteByReporter(username);
        media.deleteByOwner(username);
        if (!purge.isEmpty()) {
            purger.purge(purge);
        }
    }
}
