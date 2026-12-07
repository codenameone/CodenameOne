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
package com.codenameone.examples.plaza.api;

import com.codename1.annotations.rest.GET;
import com.codename1.annotations.rest.Path;
import com.codename1.annotations.rest.Query;
import com.codename1.annotations.rest.RestClient;
import com.codename1.io.rest.Response;
import com.codename1.util.OnComplete;
import java.util.List;

/// Reading: feeds, which are pages of post ids, and the posts themselves, fetched by
/// id in batches.
///
/// The split is what lets a CDN carry the load. A public feed page is the same for
/// every reader and, once it is older than a minute, never changes, so it is cached
/// for a long time; a post body is cached by id and purged when the post is taken
/// down; the few things that are the reader's own -- their home feed, their
/// reactions -- are small and come from the server.
///
/// `before` is the cursor a page answered as `next`; empty for the newest page.
@RestClient
public interface FeedApi {
    /// The reader's own feed: the people and groups they follow, newest first.
    @GET("/api/feed/home")
    void home(@Query("before") String before, OnComplete<Response<FeedPageDto>> callback);

    /// Every public post, newest first.
    @GET("/api/feed/latest")
    void latest(@Query("before") String before, OnComplete<Response<FeedPageDto>> callback);

    /// Public posts in the network's ranked order (`TOP` or `HOT`). `page` counts from 0.
    @GET("/api/feed/ranked")
    void ranked(@Query("page") int page, OnComplete<Response<FeedPageDto>> callback);

    /// One person's posts that the reader may see.
    @GET("/api/feed/user/{username}")
    void user(@Path("username") String username, @Query("before") String before, OnComplete<Response<FeedPageDto>> callback);

    /// A group's posts.
    @GET("/api/feed/group/{id}")
    void group(@Path("id") String id, @Query("before") String before, OnComplete<Response<FeedPageDto>> callback);

    /// Public posts carrying a tag.
    @GET("/api/feed/tag/{tag}")
    void tag(@Path("tag") String tag, @Query("before") String before, OnComplete<Response<FeedPageDto>> callback);

    /// What the reader saved, most recently saved first.
    @GET("/api/feed/saved")
    void saved(@Query("before") String before, OnComplete<Response<FeedPageDto>> callback);

    /// Posts by id, comma separated, in the order asked.
    @GET("/api/posts")
    void posts(@Query("ids") String ids, OnComplete<Response<List<PostDto>>> callback);

    /// The changing numbers of posts by id, comma separated.
    @GET("/api/posts/counts")
    void counts(@Query("ids") String ids, OnComplete<Response<List<CountsDto>>> callback);

    /// What the reader did to posts by id, comma separated.
    @GET("/api/posts/mine")
    void mine(@Query("ids") String ids, OnComplete<Response<ViewerStateDto>> callback);

    /// A post's answers, oldest first, threaded answers after their parent.
    @GET("/api/posts/{id}/comments")
    void comments(@Path("id") String id, OnComplete<Response<List<CommentDto>>> callback);
}
