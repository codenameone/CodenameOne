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

import com.codename1.appkit.server.Caller;
import com.codename1.backend.annotations.Component;
import com.codenameone.examples.plaza.api.CommentDto;
import com.codenameone.examples.plaza.api.CountsDto;
import com.codenameone.examples.plaza.api.FeedApiServer;
import com.codenameone.examples.plaza.api.FeedPageDto;
import com.codenameone.examples.plaza.api.PostDto;
import com.codenameone.examples.plaza.api.ViewerStateDto;

import java.util.List;

/// The server's half of `FeedApi`. The public feeds and post reads are open to
/// visitors; the home feed, saved posts and what the reader did need a member.
@Component
public class FeedEndpoint implements FeedApiServer {
    private final Feeds feeds;

    public FeedEndpoint(Feeds feeds) {
        this.feeds = feeds;
    }

    @Override
    public FeedPageDto home(String before) throws Exception {
        return feeds.home(Caller.name(), before);
    }

    @Override
    public FeedPageDto latest(String before) throws Exception {
        return feeds.latest(before);
    }

    @Override
    public FeedPageDto ranked(int page) throws Exception {
        return feeds.ranked(page);
    }

    @Override
    public FeedPageDto user(String username, String before) throws Exception {
        return feeds.user(username, before);
    }

    @Override
    public FeedPageDto group(String id, String before) throws Exception {
        return feeds.group(id, before);
    }

    @Override
    public FeedPageDto tag(String tag, String before) throws Exception {
        return feeds.tag(tag, before);
    }

    @Override
    public FeedPageDto saved(String before) throws Exception {
        return feeds.saved(Caller.name(), before);
    }

    @Override
    public List<PostDto> posts(String ids) throws Exception {
        return feeds.posts(ids);
    }

    @Override
    public List<CountsDto> counts(String ids) throws Exception {
        return feeds.counts(ids);
    }

    @Override
    public ViewerStateDto mine(String ids) throws Exception {
        return feeds.mine(Caller.name(), ids);
    }

    @Override
    public List<CommentDto> comments(String id) throws Exception {
        return feeds.comments(id);
    }
}
