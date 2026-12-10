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

import com.codename1.appkit.Net;
import com.codenameone.examples.plaza.api.CountsDto;
import com.codenameone.examples.plaza.api.NameCountDto;
import com.codenameone.examples.plaza.api.PostDto;
import com.codenameone.examples.plaza.api.ViewerStateDto;
import com.codenameone.examples.plaza.net.Api;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;

/// Posts, their counts and what the reader did to them, by id.
///
/// Ids are always asked for sorted and comma joined, so the same set is the
/// same URL for every reader and a CDN can answer it. A post is fetched once;
/// counts and the reader's own reactions are asked again each time a page is
/// shown. A post that is not `live` is never kept.
public final class PostCache {
    private static final Map<String, PostDto> POSTS = new HashMap<String, PostDto>();
    private static final Map<String, CountsDto> COUNTS = new HashMap<String, CountsDto>();
    private static final Set<String> MINE = new HashSet<String>();
    private static final Set<String> SAVED = new HashSet<String>();
    // When the reader last toggled each post, on a counter, so the answer to a
    // viewer-state request sent before that toggle cannot undo it.
    private static final Map<String, Integer> TOGGLED = new HashMap<String, Integer>();
    private static int clock;
    // Toggles sent and not yet answered, per post: until the server has the
    // toggle, any viewer state it sends is older than what is on screen.
    private static final Map<String, Integer> IN_FLIGHT = new HashMap<String, Integer>();
    private static final Set<String> DEAD = new HashSet<String>();

    private PostCache() {
    }

    public static void clear() {
        POSTS.clear();
        COUNTS.clear();
        MINE.clear();
        SAVED.clear();
        DEAD.clear();
    }

    /// The post, or null when it is unknown or not live.
    public static PostDto post(String id) {
        return POSTS.get(id);
    }

    public static CountsDto counts(String id) {
        return COUNTS.get(id);
    }

    public static void put(CountsDto counts) {
        if (counts != null) {
            COUNTS.put(counts.id(), counts);
        }
    }

    public static void put(PostDto post) {
        if (post != null && "live".equals(post.state())) {
            POSTS.put(post.id(), post);
        }
    }

    public static void forget(String id) {
        POSTS.remove(id);
        COUNTS.remove(id);
        DEAD.add(id);
    }

    public static boolean reacted(String id, String kind) {
        return MINE.contains(id + ":" + kind);
    }

    /// The kind of reaction the reader has on the post other than a save, or null.
    public static String reaction(String id) {
        String prefix = id + ":";
        for (String entry : MINE) {
            if (entry.startsWith(prefix)) {
                return entry.substring(prefix.length());
            }
        }
        return null;
    }

    public static boolean saved(String id) {
        return SAVED.contains(id);
    }

    /// Applies a toggle at once, before the server has answered.
    public static void optimistic(String id, String kind, boolean on) {
        TOGGLED.put(id, Integer.valueOf(++clock));
        Integer flying = IN_FLIGHT.get(id);
        IN_FLIGHT.put(id, Integer.valueOf(flying == null ? 1 : flying.intValue() + 1));
        if ("save".equals(kind)) {
            if (on) {
                SAVED.add(id);
            } else {
                SAVED.remove(id);
            }
            return;
        }
        String old = reaction(id);
        if (old != null) {
            MINE.remove(id + ":" + old);
        }
        if (on) {
            MINE.add(id + ":" + kind);
        }
    }

    /// The server answered a toggle `optimistic` applied, either way.
    public static void answered(String id) {
        Integer flying = IN_FLIGHT.get(id);
        if (flying == null || flying.intValue() <= 1) {
            IN_FLIGHT.remove(id);
        } else {
            IN_FLIGHT.put(id, Integer.valueOf(flying.intValue() - 1));
        }
    }

    /// Counts one more answer to the post than the server last said, until
    /// the counts are next fetched.
    public static void commented(String id) {
        CountsDto old = COUNTS.get(id);
        if (old != null) {
            COUNTS.put(id, new CountsDto(id, old.reactions(), old.score(), old.comments() + 1, old.reposts()));
        }
    }

    /// How many reactions of `kind` the post has.
    public static int count(String id, String kind) {
        CountsDto counts = COUNTS.get(id);
        if (counts == null || counts.reactions() == null) {
            return 0;
        }
        int total = 0;
        for (NameCountDto each : counts.reactions()) {
            if (kind == null || kind.equals(each.name())) {
                total += each.count();
            }
        }
        return total;
    }

    /// Makes sure the posts, their counts and the reader's state are held for
    /// `ids`, then runs `done`.
    public static void fetch(List<String> ids, final Net.Failed failed, final Runnable done) {
        final TreeSet<String> all = new TreeSet<String>();
        final TreeSet<String> missing = new TreeSet<String>();
        for (String id : ids) {
            all.add(id);
            if (!POSTS.containsKey(id) && !DEAD.contains(id)) {
                missing.add(id);
            }
        }
        if (all.isEmpty()) {
            done.run();
            return;
        }
        final int[] pending = {1};
        final boolean[] failedOnce = {false};
        final Runnable finish = () -> {
            pending[0]--;
            if (pending[0] == 0) {
                done.run();
            }
        };
        final Net.Failed oneFailure = (status, message) -> {
            if (!failedOnce[0]) {
                failedOnce[0] = true;
                failed.failed(status, message);
            }
        };
        final String joined = join(all);
        if (!missing.isEmpty()) {
            pending[0]++;
            Api.feed().posts(join(missing), Net.to(found -> {
                for (PostDto post : found) {
                    if ("live".equals(post.state())) {
                        POSTS.put(post.id(), post);
                    } else {
                        DEAD.add(post.id());
                    }
                }
                finish.run();
            }, (status, message) -> {
                oneFailure.failed(status, message);
                finish.run();
            }));
        }
        pending[0]++;
        Api.feed().counts(joined, Net.to(found -> {
            for (CountsDto each : found) {
                COUNTS.put(each.id(), each);
            }
            finish.run();
        }, (status, message) -> {
            oneFailure.failed(status, message);
            finish.run();
        }));
        pending[0]++;
        final int asked = clock;
        Api.feed().mine(joined, Net.to(state -> {
            remember(all, state, asked);
            finish.run();
        }, (status, message) -> {
            oneFailure.failed(status, message);
            finish.run();
        }));
        finish.run();
    }

    private static void remember(Set<String> ids, ViewerStateDto state, int asked) {
        Set<String> settled = new HashSet<String>();
        for (String id : ids) {
            Integer toggled = TOGGLED.get(id);
            if ((toggled != null && toggled.intValue() > asked) || IN_FLIGHT.containsKey(id)) {
                // Toggled after this was asked: the toggle's own answer is newer.
                continue;
            }
            settled.add(id);
            String old = reaction(id);
            if (old != null) {
                MINE.remove(id + ":" + old);
            }
            SAVED.remove(id);
        }
        if (state == null) {
            return;
        }
        if (state.reactions() != null) {
            for (String entry : state.reactions()) {
                int colon = entry.indexOf(':');
                if (colon > 0 && settled.contains(entry.substring(0, colon))) {
                    MINE.add(entry);
                }
            }
        }
        if (state.saved() != null) {
            for (String id : state.saved()) {
                if (settled.contains(id)) {
                    SAVED.add(id);
                }
            }
        }
    }

    private static String join(Set<String> ids) {
        StringBuilder out = new StringBuilder();
        for (String id : ids) {
            if (out.length() > 0) {
                out.append(',');
            }
            out.append(id);
        }
        return out.toString();
    }
}
