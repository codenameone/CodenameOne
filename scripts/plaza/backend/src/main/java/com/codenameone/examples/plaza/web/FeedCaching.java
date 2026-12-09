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
package com.codenameone.examples.plaza.web;

import com.codename1.backend.HttpServer;
import com.codename1.backend.annotations.Component;
import com.codename1.backend.web.HandlerInterceptor;
import com.codename1.backend.web.HandlerMethod;

/// The cache headers of every read, which is what lets a CDN in front of one
/// small server answer most of the traffic.
///
/// The rules, by what a response depends on:
///
/// - **The same for everyone and never changing**: a feed page whose cursor is
///   older than [#SETTLE_MILLIS]. Ids are time ordered and a page keeps the ids
///   of posts taken down later (their bodies answer a tombstone), so once no
///   post can still arrive below its cursor the page's bytes are fixed. Kept
///   for a year by the CDN, an hour by the app.
/// - **The same for everyone, changing**: the newest page of a feed (seconds),
///   ranked feeds (half a minute), post bodies (five minutes, purged by their
///   `Surrogate-Key` and `Cache-Tag` when a post is taken down), counts
///   (seconds) and the network's settings (half a minute).
/// - **The reader's own**: the home feed, saved posts, the reader's reactions,
///   notifications, and anything answered differently for a signed-in reader
///   -- a person's posts a follower may see, a profile with the relation in it.
///   `private`, so no shared cache keeps them: a request that carries
///   `Authorization` is never stored by a shared cache on a path whose answer
///   depends on who asks.
///
/// Writes and errors are left alone; the server's default is not to cache.
@Component
public class FeedCaching implements HandlerInterceptor {
    /// How long after a moment an id from it may still be written: two
    /// servers' clocks, and fan-out that lands after the post. A page whose
    /// cursor is older than this cannot gain an entry.
    public static final long SETTLE_MILLIS = 60000L;

    // tag::plaza-cache-policies[]
    public static final String NEVER_CHANGES = "public, max-age=3600, s-maxage=31536000";
    public static final String HEAD = "public, max-age=5, s-maxage=5, stale-while-revalidate=30";
    public static final String RANKED = "public, max-age=30, s-maxage=30, stale-while-revalidate=60";
    public static final String BODIES = "public, max-age=60, s-maxage=300, stale-while-revalidate=60";
    public static final String COUNTS = "public, max-age=10, s-maxage=10, stale-while-revalidate=20";
    public static final String SETTINGS = "public, max-age=30, s-maxage=30, stale-while-revalidate=300";
    public static final String MINE = "private, no-store";
    public static final String PERSONAL = "private, max-age=10";
    // end::plaza-cache-policies[]

    @Override
    public void postHandle(HttpServer.Request request, HandlerMethod handler,
            HttpServer.Response response) throws Exception {
        if (response == null || response.getStatus() != 200
                || !"GET".equals(request.getMethod())) {
            return;
        }
        String policy = policy(request.getTarget(), request.getHeader("Authorization") != null,
                System.currentTimeMillis());
        if (policy == null) {
            return;
        }
        response.header("Cache-Control", policy);
        if (policy.startsWith("public")) {
            // A visitor and a member get different answers on one URL; a cache
            // that ignored the token would hand a member the visitor's copy.
            response.header("Vary", "Authorization");
        }
        String tags = tags(request.getTarget());
        if (tags != null) {
            response.header("Surrogate-Key", tags);
            response.header("Cache-Tag", tags.replace(' ', ','));
        }
    }

    /// The `Cache-Control` of a GET of `target`, or null to leave it alone.
    static String policy(String target, boolean signedIn, long now) {
        String path = path(target);
        if ("/api/network".equals(path)) {
            return SETTINGS;
        }
        if ("/api/feed/home".equals(path) || "/api/feed/saved".equals(path)
                || "/api/posts/mine".equals(path) || path.startsWith("/api/notifications")
                || path.startsWith("/api/people/requests")) {
            return MINE;
        }
        if ("/api/feed/ranked".equals(path)) {
            return RANKED;
        }
        boolean publicOnly = "/api/feed/latest".equals(path) || path.startsWith("/api/feed/tag/");
        boolean perReader = path.startsWith("/api/feed/user/")
                || path.startsWith("/api/feed/group/");
        if (publicOnly || perReader) {
            if (perReader && signedIn) {
                return PERSONAL;
            }
            return settled(query(target, "before"), now) ? NEVER_CHANGES : HEAD;
        }
        if ("/api/posts/counts".equals(path)) {
            return COUNTS;
        }
        if ("/api/posts".equals(path) || path.endsWith("/comments")) {
            // A signed-in reader is also sent what only followers may see.
            return signedIn ? PERSONAL : BODIES;
        }
        if (path.startsWith("/api/people") || path.startsWith("/api/groups")) {
            return signedIn ? PERSONAL : SETTINGS;
        }
        return null;
    }

    /// Whether a page that starts below `before` can no longer change. An id's
    /// first twelve hex digits are the millisecond it was made in.
    static boolean settled(String before, long now) {
        if (before == null || before.length() < 12) {
            return false;
        }
        long made = 0;
        for (int iter = 0; iter < 12; iter++) {
            int digit = Character.digit(before.charAt(iter), 16);
            if (digit < 0) {
                return false;
            }
            made = made * 16 + digit;
        }
        return now - made > SETTLE_MILLIS;
    }

    /// The purge keys of a post-body or comments response, `post-<id>` a post.
    static String tags(String target) {
        String path = path(target);
        if ("/api/posts".equals(path)) {
            String ids = query(target, "ids");
            if (ids == null) {
                return null;
            }
            StringBuilder out = new StringBuilder();
            int start = 0;
            while (start < ids.length()) {
                int comma = ids.indexOf(',', start);
                int end = comma < 0 ? ids.length() : comma;
                if (end > start) {
                    if (out.length() > 0) {
                        out.append(' ');
                    }
                    out.append(key(ids.substring(start, end)));
                }
                start = end + 1;
            }
            return out.length() == 0 ? null : out.toString();
        }
        if (path.startsWith("/api/posts/") && path.endsWith("/comments")) {
            return key(path.substring("/api/posts/".length(),
                    path.length() - "/comments".length()));
        }
        return null;
    }

    /// The purge key of one post.
    public static String key(String postId) {
        return "post-" + postId;
    }

    /// The purge key of one upload.
    public static String mediaKey(String mediaId) {
        return "media-" + mediaId;
    }

    private static String path(String target) {
        int question = target.indexOf('?');
        return question < 0 ? target : target.substring(0, question);
    }

    private static String query(String target, String name) {
        int question = target.indexOf('?');
        if (question < 0) {
            return null;
        }
        String query = target.substring(question + 1);
        int start = 0;
        while (start < query.length()) {
            int amp = query.indexOf('&', start);
            int end = amp < 0 ? query.length() : amp;
            int eq = query.indexOf('=', start);
            if (eq > start && eq < end && query.substring(start, eq).equals(name)) {
                // Ids and cursors are hex; only a comma arrives escaped.
                return query.substring(eq + 1, end).replace("%2C", ",").replace("%2c", ",");
            }
            start = end + 1;
        }
        return null;
    }
}
