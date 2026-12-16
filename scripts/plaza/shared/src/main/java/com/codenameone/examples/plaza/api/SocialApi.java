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
import com.codename1.annotations.rest.GET;
import com.codename1.annotations.rest.POST;
import com.codename1.annotations.rest.Path;
import com.codename1.annotations.rest.Query;
import com.codename1.annotations.rest.RestClient;
import com.codename1.io.rest.Response;
import com.codename1.util.OnComplete;
import java.util.List;

/// People, how they are connected, groups, and notifications.
@RestClient
public interface SocialApi {
    /// A person as the reader sees them.
    @GET("/api/people/{username}")
    void person(@Path("username") String username, OnComplete<Response<ProfileCardDto>> callback);

    /// Follows a person, or asks to be their friend, or asks to follow a private account.
    @POST("/api/people/{username}/follow")
    void follow(@Path("username") String username, OnComplete<Response<ProfileCardDto>> callback);

    /// Stops following, withdraws a request, or ends a friendship.
    @POST("/api/people/{username}/unfollow")
    void unfollow(@Path("username") String username, OnComplete<Response<ProfileCardDto>> callback);

    /// Accepts a request from a person.
    @POST("/api/people/{username}/accept")
    void accept(@Path("username") String username, OnComplete<Response<ProfileCardDto>> callback);

    /// Declines a request from a person.
    @POST("/api/people/{username}/decline")
    void decline(@Path("username") String username, OnComplete<Response<ProfileCardDto>> callback);

    /// Requests waiting for the reader's answer.
    @GET("/api/people/requests")
    void requests(OnComplete<Response<List<ProfileCardDto>>> callback);

    /// Who follows a person (or their friends).
    @GET("/api/people/{username}/followers")
    void followers(@Path("username") String username, OnComplete<Response<List<ProfileCardDto>>> callback);

    /// Whom a person follows.
    @GET("/api/people/{username}/following")
    void following(@Path("username") String username, OnComplete<Response<List<ProfileCardDto>>> callback);

    /// People whose name or handle starts with `q`.
    @GET("/api/people")
    void search(@Query("q") String q, OnComplete<Response<List<ProfileCardDto>>> callback);

    /// The network's groups.
    @GET("/api/groups")
    void groups(OnComplete<Response<List<GroupDto>>> callback);

    /// Starts a group.
    @POST("/api/groups")
    void createGroup(@Body NewGroupDto group, OnComplete<Response<GroupDto>> callback);

    /// Joins a group.
    @POST("/api/groups/{id}/join")
    void join(@Path("id") String id, OnComplete<Response<GroupDto>> callback);

    /// Leaves a group.
    @POST("/api/groups/{id}/leave")
    void leave(@Path("id") String id, OnComplete<Response<GroupDto>> callback);

    /// The reader's notifications, newest first.
    @GET("/api/notifications")
    void notifications(OnComplete<Response<List<NotificationDto>>> callback);

    /// Marks every notification read. Answers how many are unread now (0).
    @POST("/api/notifications/read")
    void markRead(OnComplete<Response<CountDto>> callback);
}
