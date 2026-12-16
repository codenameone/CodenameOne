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

import com.codename1.backend.annotations.Component;
import com.codename1.backend.annotations.PreDestroy;
import com.codename1.backend.annotations.Scheduled;
import com.codename1.backend.annotations.Transactional;
import com.codenameone.examples.plaza.domain.ReactionCount;
import com.codenameone.examples.plaza.repository.PostRepository;
import com.codenameone.examples.plaza.repository.ReactionCountRepository;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/// The changing numbers of posts, kept off the request path.
///
/// A reaction used to cost a request four writes to rows every other reader of
/// a popular post also wanted. Now the *who* (the reaction row) is written at
/// once, and the *how many* is added to a map in memory, which a job writes in
/// one transaction every two seconds -- a popular post takes one update for a
/// burst of thousands of reactions. The counters are derivable from the
/// reaction rows, so a crash loses at most two seconds of them.
///
/// Readers add what is pending to what is stored (see [Views]), so whoever
/// reacted sees their own change on the next read. One lock guards the map; a
/// flush swaps it for an empty one inside that lock and writes the old one
/// outside it.
@Component
public class Counters {
    /// What is waiting to be written for one post.
    public static final class Delta {
        private int reactions;
        private int score;
        private int comments;
        private int reposts;
        private final Map<String, Integer> kinds = new HashMap<String, Integer>();

        public int reactions() {
            return reactions;
        }

        public int score() {
            return score;
        }

        public int comments() {
            return comments;
        }

        public int reposts() {
            return reposts;
        }

        /// The change per reaction kind.
        public Map<String, Integer> kinds() {
            return kinds;
        }

        void add(Delta other) {
            reactions += other.reactions;
            score += other.score;
            comments += other.comments;
            reposts += other.reposts;
            for (Map.Entry<String, Integer> e : other.kinds.entrySet()) {
                addKind(e.getKey(), e.getValue().intValue());
            }
        }

        void addKind(String kind, int delta) {
            Integer now = kinds.get(kind);
            kinds.put(kind, Integer.valueOf((now == null ? 0 : now.intValue()) + delta));
        }
    }

    private final PostRepository posts;
    private final ReactionCountRepository counts;
    private final Object lock = new Object();
    private Map<String, Delta> pending = new HashMap<String, Delta>();

    public Counters(PostRepository posts, ReactionCountRepository counts) {
        this.posts = posts;
        this.counts = counts;
    }

    private Delta of(Map<String, Delta> map, String postId) {
        Delta d = map.get(postId);
        if (d == null) {
            d = new Delta();
            map.put(postId, d);
        }
        return d;
    }

    /// A reaction of `kind` counted on (`+1`) or off (`-1`), moving the score
    /// by `scoreDelta`.
    public void reacted(String postId, String kind, int delta, int scoreDelta) {
        synchronized (lock) {
            Delta d = of(pending, postId);
            d.reactions += delta;
            d.score += scoreDelta;
            d.addKind(kind, delta);
        }
    }

    /// An answer added (`+1`) or removed (`-1`).
    public void commented(String postId, int delta) {
        synchronized (lock) {
            of(pending, postId).comments += delta;
        }
    }

    /// A repost added or taken down.
    public void reposted(String postId, int delta) {
        synchronized (lock) {
            of(pending, postId).reposts += delta;
        }
    }

    /// A copy of what is pending for these posts; posts with nothing pending
    /// are absent.
    public Map<String, Delta> pendingFor(List<String> ids) {
        Map<String, Delta> out = new HashMap<String, Delta>();
        synchronized (lock) {
            if (pending.isEmpty()) {
                return out;
            }
            for (int iter = 0; iter < ids.size(); iter++) {
                Delta d = pending.get(ids.get(iter));
                if (d != null) {
                    Delta copy = new Delta();
                    copy.add(d);
                    out.put(ids.get(iter), copy);
                }
            }
        }
        return out;
    }

    @Scheduled(fixedDelay = 2000, initialDelay = 2000, lock = "plaza-counters")
    public void job() {
        try {
            flush();
        } catch (RuntimeException failed) {
            System.err.println("counters: " + failed); // NOPMD SystemPrintln - no logger in a sample
        }
    }

    /// Writes everything pending, in one transaction. On a failure the batch
    /// goes back to the map, so nothing is lost.
    @PreDestroy
    @Transactional
    public void flush() {
        Map<String, Delta> batch;
        synchronized (lock) {
            if (pending.isEmpty()) {
                return;
            }
            batch = pending;
            pending = new HashMap<String, Delta>();
        }
        try {
            write(batch);
        } catch (RuntimeException failed) {
            synchronized (lock) {
                for (Map.Entry<String, Delta> e : batch.entrySet()) {
                    of(pending, e.getKey()).add(e.getValue());
                }
            }
            throw failed;
        }
    }

    private void write(Map<String, Delta> batch) {
        for (Map.Entry<String, Delta> e : batch.entrySet()) {
            String id = e.getKey();
            Delta d = e.getValue();
            if (d.reactions != 0) {
                posts.addReactions(id, d.reactions);
            }
            if (d.score != 0) {
                posts.addScore(id, d.score);
            }
            if (d.comments != 0) {
                posts.addComments(id, d.comments);
            }
            if (d.reposts != 0) {
                posts.addReposts(id, d.reposts);
            }
            List<String> kinds = new ArrayList<String>(d.kinds.keySet());
            for (int iter = 0; iter < kinds.size(); iter++) {
                int delta = d.kinds.get(kinds.get(iter)).intValue();
                if (delta != 0) {
                    bump(id, kinds.get(iter), delta);
                }
            }
        }
    }

    private void bump(String postId, String kind, int delta) {
        String key = ReactionCount.key(postId, kind);
        if (counts.findById(key) == null) {
            ReactionCount row = new ReactionCount();
            row.setId(key);
            row.setPostId(postId);
            row.setKind(kind);
            row.setTotal(Math.max(delta, 0));
            counts.insert(row);
        } else {
            counts.add(key, delta);
        }
    }
}
