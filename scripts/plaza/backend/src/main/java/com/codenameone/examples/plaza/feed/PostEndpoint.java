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
import com.codenameone.examples.plaza.api.CountDto;
import com.codenameone.examples.plaza.api.CountsDto;
import com.codenameone.examples.plaza.api.MediaDto;
import com.codenameone.examples.plaza.api.MediaUploadDto;
import com.codenameone.examples.plaza.api.NewCommentDto;
import com.codenameone.examples.plaza.api.NewPostDto;
import com.codenameone.examples.plaza.api.PostApiServer;
import com.codenameone.examples.plaza.api.PostDto;
import com.codenameone.examples.plaza.api.ReactDto;
import com.codenameone.examples.plaza.api.ReportDto;

/// The server's half of `PostApi`: every call needs a signed-in member.
@Component
public class PostEndpoint implements PostApiServer {
    private final Posts posts;

    public PostEndpoint(Posts posts) {
        this.posts = posts;
    }

    @Override
    public PostDto publish(NewPostDto body) throws Exception {
        return posts.publish(Caller.name(), body);
    }

    @Override
    public PostDto remove(String id) throws Exception {
        return posts.remove(Caller.name(), id, Viewer.staff());
    }

    @Override
    public CountsDto react(String id, ReactDto body) throws Exception {
        return posts.react(Caller.name(), id, body);
    }

    @Override
    public CommentDto comment(String id, NewCommentDto body) throws Exception {
        return posts.comment(Caller.name(), id, body);
    }

    @Override
    public CommentDto removeComment(String id) throws Exception {
        return posts.removeComment(Caller.name(), id, Viewer.staff());
    }

    @Override
    public CountDto report(ReportDto body) throws Exception {
        return posts.report(Caller.name(), body);
    }

    @Override
    public MediaDto upload(MediaUploadDto body) throws Exception {
        return posts.upload(Caller.name(), body);
    }
}
