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
        response.header("Vary", "Cookie");
        response.header("Cache-Control", policy(target, Viewer.name().length() > 0,
                System.currentTimeMillis()));
    }

    static String policy(String target, boolean signedIn, long now) {
        int question = target.indexOf('?');
        String path = question < 0 ? target : target.substring(0, question);
        if (path.startsWith(WebSecurity.SIGN_IN)) {
            return FeedCaching.MINE;
        }
        if (signedIn) {
            return FeedCaching.PERSONAL;
        }
        if (path.startsWith("/web/hot")) {
            return FeedCaching.RANKED;
        }
        if (path.startsWith("/web/p/")) {
            return FeedCaching.BODIES;
        }
        if (path.startsWith("/web/u/") || path.startsWith("/web/g/")) {
            return FeedCaching.SETTINGS;
        }
        // The latest posts and a tag: an old page never changes, the newest
        // one changes all the time.
        String before = null;
        int at = target.indexOf("before=");
        if (at > 0) {
            int end = target.indexOf('&', at);
            before = target.substring(at + 7, end < 0 ? target.length() : end);
        }
        return FeedCaching.settled(before, now) ? FeedCaching.NEVER_CHANGES : FeedCaching.HEAD;
    }
}
