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
package com.codenameone.examples.plaza.moderation;

import com.codename1.backend.ResponseStatusException;
import com.codename1.backend.annotations.Component;
import com.codename1.backend.annotations.Transactional;
import com.codenameone.examples.plaza.account.Moderation;
import com.codenameone.examples.plaza.api.ModerationActionDto;
import com.codenameone.examples.plaza.api.NameCountDto;
import com.codenameone.examples.plaza.api.ReportItemDto;
import com.codenameone.examples.plaza.domain.ContentReport;
import com.codenameone.examples.plaza.domain.Post;
import com.codenameone.examples.plaza.domain.PostComment;
import com.codenameone.examples.plaza.feed.Access;
import com.codenameone.examples.plaza.feed.Posts;
import com.codenameone.examples.plaza.repository.ContentReportRepository;
import com.codenameone.examples.plaza.repository.PostCommentRepository;
import com.codenameone.examples.plaza.repository.PostRepository;
import com.codenameone.examples.plaza.social.Notices;

import java.io.IOException;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/// The queue of reported posts and answers, and what a moderator does with one.
///
/// Reports are grouped by what they are about, so five people reporting one
/// post are one line with a count. Whatever the moderator decides, the target's
/// open reports are closed and the decision is written to the author's record.
@Component
public class ReportQueue {
    static final String OPEN = "OPEN";
    static final String CLOSED = "CLOSED";
    private static final String LAST = "g";
    private static final int PREVIEW = 140;
    private static final int MAX_REPORTS = 2000;

    private final ContentReportRepository reports;
    private final PostRepository posts;
    private final PostCommentRepository comments;
    private final Posts postService;
    private final Moderation moderation;
    private final Notices notices;

    public ReportQueue(ContentReportRepository reports, PostRepository posts,
            PostCommentRepository comments, Posts postService, Moderation moderation,
            Notices notices) {
        this.reports = reports;
        this.posts = posts;
        this.comments = comments;
        this.postService = postService;
        this.moderation = moderation;
        this.notices = notices;
    }

    /// What is open, the most reported first.
    @Transactional(readOnly = true)
    public List<ReportItemDto> queue() throws IOException {
        List<ContentReport> open = new ArrayList<ContentReport>();
        String before = LAST;
        while (open.size() < MAX_REPORTS) {
            List<ContentReport> page = reports.findTop50ByStateAndIdLessThanOrderByIdDesc(OPEN,
                    before);
            if (page.isEmpty()) {
                break;
            }
            open.addAll(page);
            before = page.get(page.size() - 1).getId();
        }
        Map<String, List<ContentReport>> grouped = new LinkedHashMap<String, List<ContentReport>>();
        for (int iter = 0; iter < open.size(); iter++) {
            ContentReport row = open.get(iter);
            String key = row.getTargetKind() + ":" + row.getTargetId();
            List<ContentReport> list = grouped.get(key);
            if (list == null) {
                list = new ArrayList<ContentReport>();
                grouped.put(key, list);
            }
            list.add(row);
        }
        List<ReportItemDto> out = new ArrayList<ReportItemDto>();
        for (List<ContentReport> group : grouped.values()) {
            ReportItemDto item = item(group, group.size());
            if (item != null) {
                out.add(item);
            }
        }
        Collections.sort(out, new Comparator<ReportItemDto>() {
            @Override
            public int compare(ReportItemDto a, ReportItemDto b) {
                if (a.reports() != b.reports()) {
                    return b.reports() - a.reports();
                }
                return Long.compare(a.firstReported(), b.firstReported());
            }
        });
        return out;
    }

    /// Hides, restores or dismisses a target, and answers its line of the queue.
    @Transactional
    public ReportItemDto act(String moderator, String kind, String id,
            ModerationActionDto wanted) throws IOException {
        if (wanted == null || wanted.action() == null) {
            throw new ResponseStatusException(400, "No action");
        }
        boolean post = "post".equals(kind);
        if (!post && !"comment".equals(kind)) {
            throw new ResponseStatusException(422, "A post or a comment");
        }
        String action = wanted.action().trim();
        if (!"hide".equals(action) && !"restore".equals(action) && !"dismiss".equals(action)) {
            throw new ResponseStatusException(422, "Hide, restore or dismiss");
        }
        String reason = wanted.reason() == null ? "" : wanted.reason().trim();
        String author;
        String postId;
        if (post) {
            Post row = posts.findById(id);
            if (row == null) {
                throw new ResponseStatusException(404, "No such post");
            }
            author = row.getAuthor();
            postId = row.getId();
        } else {
            PostComment row = comments.findById(id);
            if (row == null) {
                throw new ResponseStatusException(404, "No such answer");
            }
            author = row.getAuthor();
            postId = row.getPostId();
        }
        if ("hide".equals(action)) {
            if (post) {
                postService.hide(id);
            } else {
                setComment(id, Access.LIVE, Access.HIDDEN, -1);
            }
        } else if ("restore".equals(action)) {
            if (post) {
                postService.restore(id);
            } else {
                setComment(id, Access.HIDDEN, Access.LIVE, 1);
            }
        }
        // A hidden target keeps its reports open, so it stays in the queue,
        // marked hidden, where a moderator can still restore it. Restoring or
        // dismissing is what closes them.
        boolean close = !"hide".equals(action);
        List<ContentReport> all = reports.findByTargetKindAndTargetId(kind, id);
        int open = 0;
        for (int iter = 0; iter < all.size(); iter++) {
            ContentReport row = all.get(iter);
            if (OPEN.equals(row.getState())) {
                open++;
                if (close) {
                    row.setState(CLOSED);
                    reports.save(row);
                }
            }
        }
        moderation.record(author, moderator, action, reason);
        if ("hide".equals(action)) {
            notices.add(author, "moderation", "", postId, "Your "
                    + (post ? "post" : "answer") + " was hidden by a moderator"
                    + (reason.length() > 0 ? ": " + reason : ""));
        }
        ReportItemDto item = all.isEmpty() ? null : item(all, open);
        if (item == null) {
            return new ReportItemDto(kind, id, postId, author, preview(kind, id), new ArrayList<NameCountDto>(),
                    0, 0L, isHidden(kind, id));
        }
        return item;
    }

    private void setComment(String id, String from, String to, int delta) {
        PostComment row = comments.findById(id);
        if (row != null && from.equals(row.getState())) {
            row.setState(to);
            comments.save(row);
            posts.addComments(row.getPostId(), delta);
            postService.answersChanged(row.getPostId());
        }
    }

    /// One line from the reports of a target; null when the target is gone.
    private ReportItemDto item(List<ContentReport> group, int count) {
        ContentReport first = group.get(0);
        String kind = first.getTargetKind();
        String id = first.getTargetId();
        Map<String, Integer> reasons = new LinkedHashMap<String, Integer>();
        long earliest = Long.MAX_VALUE;
        for (int iter = 0; iter < group.size(); iter++) {
            ContentReport row = group.get(iter);
            Integer have = reasons.get(row.getReason());
            reasons.put(row.getReason(), Integer.valueOf(have == null ? 1 : have.intValue() + 1));
            earliest = Math.min(earliest, row.getCreatedAt().toEpochMilli());
        }
        String author;
        String postId = first.getPostId();
        if ("post".equals(kind)) {
            Post post = posts.findById(id);
            if (post == null) {
                return null;
            }
            author = post.getAuthor();
        } else {
            PostComment comment = comments.findById(id);
            if (comment == null) {
                return null;
            }
            author = comment.getAuthor();
        }
        List<NameCountDto> named = new ArrayList<NameCountDto>();
        for (Map.Entry<String, Integer> entry : reasons.entrySet()) {
            named.add(new NameCountDto(entry.getKey(), entry.getValue().intValue()));
        }
        Collections.sort(named, new Comparator<NameCountDto>() {
            @Override
            public int compare(NameCountDto a, NameCountDto b) {
                return b.count() - a.count();
            }
        });
        return new ReportItemDto(kind, id, postId, author, preview(kind, id), named, count,
                earliest, isHidden(kind, id));
    }

    private boolean isHidden(String kind, String id) {
        if ("post".equals(kind)) {
            Post post = posts.findById(id);
            return post != null && Access.HIDDEN.equals(post.getState());
        }
        PostComment comment = comments.findById(id);
        return comment != null && Access.HIDDEN.equals(comment.getState());
    }

    private String preview(String kind, String id) {
        String text;
        if ("post".equals(kind)) {
            Post post = posts.findById(id);
            if (post == null) {
                return "";
            }
            text = post.getTitle().length() > 0 && post.getBody().length() > 0
                    ? post.getTitle() + " - " + post.getBody()
                    : post.getTitle().length() > 0 ? post.getTitle() : post.getBody();
        } else {
            PostComment comment = comments.findById(id);
            text = comment == null ? "" : comment.getBody();
        }
        return text.length() > PREVIEW ? text.substring(0, PREVIEW) : text;
    }
}
