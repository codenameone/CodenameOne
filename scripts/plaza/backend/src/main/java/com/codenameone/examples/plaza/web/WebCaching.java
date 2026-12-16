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
import com.codenameone.examples.plaza.feed.Viewer;

/// The cache policies of the web version, the API's own ([FeedCaching]) for
/// the same content. A visitor's page is the same for every visitor, so a shared
/// cache may keep it; a member's page shows what they reacted to and saved, and
/// is theirs alone. `Vary: Cookie` keeps the two apart in a cache in between.
@Component
public class WebCaching implements HandlerInterceptor {
    @Override
    public void postHandle(HttpServer.Request request, HandlerMethod handler,
            HttpServer.Response response) throws Exception {
        String target = request.getTarget();
        if (response == null || !target.startsWith("/web") || target.startsWith("/web/theme.css")) {
            return;
        }
        if (response.getStatus() != 200 || !"GET".equals(request.getMethod())) {
            response.header("Cache-Control", FeedCaching.MINE);
            return;
        }
        // A "load more" request asks for the same URL as the page and gets
        // only the cards: the header it sends must key the cache too, or a
        // visitor opening the link could be handed the bare fragment.
        response.header("Vary", "Cookie, HX-Request");
        response.header("Cache-Control", policy(target, Viewer.name().length() > 0));
        // A post's own page holds its text, so a takedown must reach it: it
        // carries the same purge key as the post's body in the API.
        String post = postId(target);
        if (post != null) {
            response.header("Surrogate-Key", FeedCaching.key(post));
            response.header("Cache-Tag", FeedCaching.key(post));
        }
    }

    static String policy(String target, boolean signedIn) {
        int question = target.indexOf('?');
        String path = question < 0 ? target : target.substring(0, question);
        if (path.startsWith(WebSecurity.SIGN_IN)) {
            return FeedCaching.MINE;
        }
        if (signedIn) {
            return FeedCaching.PERSONAL;
        }
        // Every visitor page shows posts' text: the latest posts, a tag, hot,
        // a profile, a group, and a post -- whose page, for a repost, shows the
        // original, which a purge of the repost's key does not reach. So every
        // one is kept only as long as the newest page; the purge key a post's
        // own page carries clears it sooner still.
        return FeedCaching.HEAD;
    }

    /// The post a `/web/p/<id>` page shows, or null for any other page.
    static String postId(String target) {
        if (!target.startsWith("/web/p/")) {
            return null;
        }
        int end = target.length();
        for (int iter = 7; iter < target.length(); iter++) {
            char c = target.charAt(iter);
            if (c == '?' || c == '/' || c == '#') {
                end = iter;
                break;
            }
        }
        return end > 7 ? target.substring(7, end) : null;
    }
}
