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

import com.codename1.annotations.rest.Body;
import com.codename1.annotations.rest.POST;
import com.codename1.annotations.rest.Path;
import com.codename1.annotations.rest.RestClient;
import com.codename1.io.rest.Response;
import com.codename1.util.OnComplete;

/// Writing: posts, answers, reactions, reports and media.
@RestClient
public interface PostApi {
    /// Publishes a post, checked against its type in the network's settings.
    @POST("/api/posts")
    void publish(@Body NewPostDto post, OnComplete<Response<PostDto>> callback);

    /// Takes down one's own post (or any, for a moderator). Answers the tombstone.
    @POST("/api/posts/{id}/remove")
    void remove(@Path("id") String id, OnComplete<Response<PostDto>> callback);

    /// Turns a reaction on or off, and answers the post's numbers after it.
    @POST("/api/posts/{id}/react")
    void react(@Path("id") String id, @Body ReactDto reaction, OnComplete<Response<CountsDto>> callback);

    /// Writes an answer.
    @POST("/api/posts/{id}/comments")
    void comment(@Path("id") String id, @Body NewCommentDto comment, OnComplete<Response<CommentDto>> callback);

    /// Takes down one's own answer (or any, for a moderator).
    @POST("/api/comments/{id}/remove")
    void removeComment(@Path("id") String id, OnComplete<Response<CommentDto>> callback);

    /// Reports a post or an answer. Answers how many have reported it.
    @POST("/api/reports")
    void report(@Body ReportDto report, OnComplete<Response<CountDto>> callback);

    /// Stores an image or a video for a post to attach.
    @POST("/api/media")
    void upload(@Body MediaUploadDto media, OnComplete<Response<MediaDto>> callback);
}
