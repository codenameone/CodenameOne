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

import com.codename1.backend.ResponseStatusException;
import com.codename1.backend.annotations.Component;
import com.codename1.backend.annotations.Transactional;
import com.codenameone.examples.plaza.api.CommentDto;
import com.codenameone.examples.plaza.api.CountsDto;
import com.codenameone.examples.plaza.api.FeedPageDto;
import com.codenameone.examples.plaza.api.NetworkDto;
import com.codenameone.examples.plaza.api.PostDto;
import com.codenameone.examples.plaza.api.ViewerStateDto;
import com.codenameone.examples.plaza.domain.Follow;
import com.codenameone.examples.plaza.domain.InboxEntry;
import com.codenameone.examples.plaza.domain.Post;
import com.codenameone.examples.plaza.domain.PostComment;
import com.codenameone.examples.plaza.domain.PostTag;
import com.codenameone.examples.plaza.domain.Reaction;
import com.codenameone.examples.plaza.domain.SavedPost;
import com.codenameone.examples.plaza.network.Network;
import com.codenameone.examples.plaza.repository.FollowRepository;
import com.codenameone.examples.plaza.repository.InboxEntryRepository;
import com.codenameone.examples.plaza.repository.PostCommentRepository;
import com.codenameone.examples.plaza.repository.PostRepository;
import com.codenameone.examples.plaza.repository.PostTagRepository;
import com.codenameone.examples.plaza.repository.ReactionRepository;
import com.codenameone.examples.plaza.repository.SavedPostRepository;

import java.io.IOException;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/// Reading: pages of post ids, the posts, their numbers and their answers.
///
/// A page is fifty ids; `next` is the last id when the page was full and is
/// null otherwise. The cursor of the newest page is `g`, which sorts after any
/// hex id. Taken-down posts stay in the pages, so a page never changes.
@Component
public class Feeds {
    static final String FIRST = "g";
    static final int PAGE = 50;
    private static final int POOL = 1000;
    private static final long RANKED_MILLIS = 30000L;

    private final Network network;
    private final Access access;
    private final Views views;
    private final PostRepository posts;
    private final PostTagRepository tags;
    private final InboxEntryRepository inbox;
    private final FollowRepository follows;
    private final SavedPostRepository saved;
    private final ReactionRepository reactions;
    private final PostCommentRepository comments;

    private String rankedKey = "";
    private long rankedAt;
    private List<String> rankedIds = new ArrayList<String>();

    public Feeds(Network network, Access access, Views views, PostRepository posts,
            PostTagRepository tags, InboxEntryRepository inbox, FollowRepository follows,
            SavedPostRepository saved, ReactionRepository reactions,
            PostCommentRepository comments) {
        this.network = network;
        this.access = access;
        this.views = views;
        this.posts = posts;
        this.tags = tags;
        this.inbox = inbox;
        this.follows = follows;
        this.saved = saved;
        this.reactions = reactions;
        this.comments = comments;
    }

    private static String cursor(String before) {
        return before == null || before.trim().length() == 0 ? FIRST : before.trim();
    }

    private static FeedPageDto page(List<String> ids, int raw) {
        return new FeedPageDto(ids, raw >= PAGE && !ids.isEmpty() ? lastOf(ids) : null);
    }

    private static String lastOf(List<String> ids) {
        return ids.get(ids.size() - 1);
    }

    private static List<String> idsOf(List<Post> rows) {
        List<String> out = new ArrayList<String>();
        for (int iter = 0; iter < rows.size(); iter++) {
            out.add(rows.get(iter).getId());
        }
        return out;
    }

    /// A page of ids from post rows the reader may see; `next` follows the raw
    /// page, so a page thinned by visibility does not end the feed.
    private static FeedPageDto visiblePage(List<Post> rows, Access.Reader reader) {
        List<String> ids = new ArrayList<String>();
        for (int iter = 0; iter < rows.size(); iter++) {
            if (reader.canSee(rows.get(iter))) {
                ids.add(rows.get(iter).getId());
            }
        }
        String next = rows.size() >= PAGE ? rows.get(rows.size() - 1).getId() : null;
        return new FeedPageDto(ids, next);
    }

    @Transactional(readOnly = true)
    public FeedPageDto latest(String before) {
        List<Post> rows = posts.findTop50ByVisibilityAndIdLessThanOrderByIdDesc(Access.PUBLIC,
                cursor(before));
        return visiblePage(rows, access.reader());
    }

    @Transactional(readOnly = true)
    public FeedPageDto ranked(int page) throws IOException {
        NetworkDto cfg = network.current();
        List<String> all = rankedList(cfg);
        int from = Math.max(0, page) * PAGE;
        List<String> out = new ArrayList<String>();
        for (int iter = from; iter < all.size() && out.size() < PAGE; iter++) {
            out.add(all.get(iter));
        }
        return new FeedPageDto(out, null);
    }

    private synchronized List<String> rankedList(NetworkDto cfg) {
        String key = cfg.ordering() + ":" + cfg.topWindowHours() + ":" + cfg.hotHalfLifeHours();
        long now = System.currentTimeMillis();
        if (key.equals(rankedKey) && now - rankedAt < RANKED_MILLIS) {
            return rankedIds;
        }
        final boolean hot = !"TOP".equals(cfg.ordering());
        long since = now - (long) cfg.topWindowHours() * 3600000L;
        List<Post> pool = new ArrayList<Post>();
        String before = FIRST;
        while (pool.size() < POOL) {
            List<Post> rows = posts.findTop50ByVisibilityAndStateAndIdLessThanOrderByIdDesc(
                    Access.PUBLIC, Access.LIVE, before);
            for (int iter = 0; iter < rows.size(); iter++) {
                if (hot || rows.get(iter).getCreatedAt().toEpochMilli() >= since) {
                    pool.add(rows.get(iter));
                }
            }
            if (rows.size() < PAGE || !hot && rows.get(rows.size() - 1).getCreatedAt()
                    .toEpochMilli() < since) {
                break;
            }
            before = rows.get(rows.size() - 1).getId();
        }
        final Map<String, Double> weight = new HashMap<String, Double>();
        for (int iter = 0; iter < pool.size(); iter++) {
            Post p = pool.get(iter);
            double w = p.getScore();
            if (hot) {
                double ageHours = (now - p.getCreatedAt().toEpochMilli()) / 3600000.0;
                w = (Math.max(p.getScore(), 0) + 1)
                        / Math.pow(2.0, ageHours / Math.max(1, cfg.hotHalfLifeHours()));
            }
            weight.put(p.getId(), Double.valueOf(w));
        }
        Collections.sort(pool, new Comparator<Post>() {
            @Override
            public int compare(Post a, Post b) {
                int c = Double.compare(weight.get(b.getId()).doubleValue(),
                        weight.get(a.getId()).doubleValue());
                return c != 0 ? c : b.getId().compareTo(a.getId());
            }
        });
        rankedIds = idsOf(pool);
        rankedKey = key;
        rankedAt = now;
        return rankedIds;
    }

    @Transactional(readOnly = true)
    public FeedPageDto user(String username, String before) {
        Access.Reader reader = access.reader();
        List<Post> rows;
        if (reader.staff() || reader.signedIn() && reader.name().equals(username)) {
            rows = posts.findTop50ByAuthorAndIdLessThanOrderByIdDesc(username, cursor(before));
        } else {
            List<String> allowed = reader.visibilitiesOf(username);
            if (allowed.isEmpty()) {
                return new FeedPageDto(new ArrayList<String>(), null);
            }
            rows = posts.findTop50ByAuthorAndVisibilityInAndIdLessThanOrderByIdDesc(username,
                    allowed, cursor(before));
        }
        // Group posts follow the group's rule on top of the author's.
        return visiblePage(rows, reader);
    }

    @Transactional(readOnly = true)
    public FeedPageDto group(String id, String before) {
        List<Post> rows = posts.findTop50ByGroupIdAndIdLessThanOrderByIdDesc(id, cursor(before));
        return visiblePage(rows, access.reader());
    }

    @Transactional(readOnly = true)
    public FeedPageDto tag(String tag, String before) {
        String folded = Text.tag(tag);
        if (folded.length() == 0) {
            return new FeedPageDto(new ArrayList<String>(), null);
        }
        List<PostTag> rows = tags.findTop50ByTagAndVisibilityAndPostIdLessThanOrderByPostIdDesc(
                folded, Access.PUBLIC, cursor(before));
        List<String> ids = new ArrayList<String>();
        for (int iter = 0; iter < rows.size(); iter++) {
            ids.add(rows.get(iter).getPostId());
        }
        return page(ids, rows.size());
    }

    @Transactional(readOnly = true)
    public FeedPageDto saved(String username, String before) {
        List<SavedPost> rows = saved.findTop50ByUsernameAndPostIdLessThanOrderByPostIdDesc(
                username, cursor(before));
        List<String> ids = new ArrayList<String>();
        for (int iter = 0; iter < rows.size(); iter++) {
            ids.add(rows.get(iter).getPostId());
        }
        return page(ids, rows.size());
    }

    /// The reader's inbox page merged with what the people they follow who are
    /// over the celebrity threshold posted, which was never fanned out.
    @Transactional(readOnly = true)
    public FeedPageDto home(String username, String before) throws IOException {
        NetworkDto cfg = network.current();
        String from = cursor(before);
        Access.Reader reader = access.reader(username, false);
        Set<String> seen = new HashSet<String>();
        List<String> ids = new ArrayList<String>();
        List<InboxEntry> mine = inbox.findTop50ByUsernameAndPostIdLessThanOrderByPostIdDesc(
                username, from);
        for (int iter = 0; iter < mine.size(); iter++) {
            if (seen.add(mine.get(iter).getPostId())) {
                ids.add(mine.get(iter).getPostId());
            }
        }
        List<Follow> followed = follows.findTop200ByFollowerAndStateOrderByCreatedAtDesc(username,
                Access.ACCEPTED);
        for (int iter = 0; iter < followed.size(); iter++) {
            String author = followed.get(iter).getFollowee();
            if (follows.countByFolloweeAndState(author, Access.ACCEPTED) <= cfg.celebrityThreshold()) {
                continue;
            }
            List<Post> rows = posts.findTop50ByAuthorAndIdLessThanOrderByIdDesc(author, from);
            for (int p = 0; p < rows.size(); p++) {
                if (reader.canSee(rows.get(p)) && seen.add(rows.get(p).getId())) {
                    ids.add(rows.get(p).getId());
                }
            }
        }
        Collections.sort(ids, Collections.reverseOrder());
        if (ids.size() > PAGE) {
            ids = new ArrayList<String>(ids.subList(0, PAGE));
        }
        return new FeedPageDto(ids, ids.size() >= PAGE ? lastOf(ids) : null);
    }

    private static List<String> idList(String ids) {
        List<String> out = new ArrayList<String>();
        List<String> parts = Text.split(ids);
        for (int iter = 0; iter < parts.size() && out.size() < 100; iter++) {
            if (!out.contains(parts.get(iter))) {
                out.add(parts.get(iter));
            }
        }
        return out;
    }

    /// The posts the reader may see among `ids`, in the order asked.
    private List<Post> visibleInOrder(String ids, Access.Reader reader) {
        List<String> asked = idList(ids);
        List<Post> out = new ArrayList<Post>();
        if (asked.isEmpty()) {
            return out;
        }
        List<Post> found = posts.findByIdIn(asked);
        Map<String, Post> byId = new HashMap<String, Post>();
        for (int iter = 0; iter < found.size(); iter++) {
            byId.put(found.get(iter).getId(), found.get(iter));
        }
        for (int iter = 0; iter < asked.size(); iter++) {
            Post p = byId.get(asked.get(iter));
            if (p != null && reader.canSee(p)) {
                out.add(p);
            }
        }
        return out;
    }

    @Transactional(readOnly = true)
    public List<PostDto> posts(String ids) {
        return views.posts(visibleInOrder(ids, access.reader()));
    }

    @Transactional(readOnly = true)
    public List<CountsDto> counts(String ids) throws IOException {
        return views.counts(visibleInOrder(ids, access.reader()), network.current());
    }

    @Transactional(readOnly = true)
    public ViewerStateDto mine(String username, String ids) {
        List<String> asked = idList(ids);
        List<String> kinds = new ArrayList<String>();
        List<String> keep = new ArrayList<String>();
        if (!asked.isEmpty()) {
            List<Reaction> rows = reactions.findByUsernameAndPostIdIn(username, asked);
            for (int iter = 0; iter < rows.size(); iter++) {
                kinds.add(rows.get(iter).getPostId() + ":" + rows.get(iter).getKind());
            }
            List<SavedPost> marked = saved.findByUsernameAndPostIdIn(username, asked);
            for (int iter = 0; iter < marked.size(); iter++) {
                keep.add(marked.get(iter).getPostId());
            }
        }
        return new ViewerStateDto(kinds, keep);
    }

    @Transactional(readOnly = true)
    public List<CommentDto> comments(String id) {
        Post post = posts.findById(id);
        if (post == null || !access.reader().canSee(post)) {
            throw new ResponseStatusException(404, "No such post");
        }
        List<PostComment> all = new ArrayList<PostComment>();
        String[] states = {Access.LIVE, Access.DELETED, Access.HIDDEN};
        for (int s = 0; s < states.length; s++) {
            // Not "": Oracle stores the empty string as NULL, and "id > NULL" matches nothing.
            // Every id is 32 hex digits, so each sorts after "0".
            String after = "0";
            while (all.size() < 5000) {
                List<PostComment> rows = comments
                        .findTop50ByPostIdAndStateAndIdGreaterThanOrderByIdAsc(id, states[s], after);
                all.addAll(rows);
                if (rows.size() < PAGE) {
                    break;
                }
                after = rows.get(rows.size() - 1).getId();
            }
        }
        Collections.sort(all, new Comparator<PostComment>() {
            @Override
            public int compare(PostComment a, PostComment b) {
                return a.getId().compareTo(b.getId());
            }
        });
        Map<String, List<PostComment>> children = new HashMap<String, List<PostComment>>();
        Set<String> known = new HashSet<String>();
        for (int iter = 0; iter < all.size(); iter++) {
            known.add(all.get(iter).getId());
        }
        for (int iter = 0; iter < all.size(); iter++) {
            PostComment c = all.get(iter);
            String parent = known.contains(c.getParentId()) ? c.getParentId() : "";
            List<PostComment> list = children.get(parent);
            if (list == null) {
                list = new ArrayList<PostComment>();
                children.put(parent, list);
            }
            list.add(c);
        }
        List<PostComment> ordered = new ArrayList<PostComment>();
        walk(children, "", ordered);
        return views.comments(ordered);
    }

    private static void walk(Map<String, List<PostComment>> children, String parent,
            List<PostComment> out) {
        List<PostComment> list = children.get(parent);
        for (int iter = 0; list != null && iter < list.size(); iter++) {
            out.add(list.get(iter));
            walk(children, list.get(iter).getId(), out);
        }
    }
}
