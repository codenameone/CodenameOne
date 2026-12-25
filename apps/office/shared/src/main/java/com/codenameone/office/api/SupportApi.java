/*
 * Copyright (c) 2026, Codename One and/or its affiliates. All rights reserved.
 * DO NOT ALTER OR REMOVE COPYRIGHT NOTICES OR THIS FILE HEADER.
 * This code is free software; you can redistribute it and/or modify it
 * under the terms of the GNU General Public License version 2 only, as
 * published by the Free Software Foundation.  Codename One designates this
 * particular file as subject to the "Classpath" exception as provided
 * by Oracle in the LICENSE file that accompanied this code.
 *
 * This code is distributed in the hope that it will be useful, but WITHOUT
 * ANY WARRANTY; without even the implied warranty of MERCHANTABILITY or
 * FITNESS FOR A PARTICULAR PURPOSE.  See the GNU General Public License
 * version 2 for more details (a copy is included in the LICENSE file that
 * accompanied this code).
 *
 * You should have received a copy of the GNU General Public License version
 * 2 along with this work; if not, write to the Free Software Foundation,
 * Inc., 51 Franklin St, Fifth Floor, Boston, MA 02110-1301 USA.
 *
 * Please contact Codename One through http://www.codenameone.com/ if you
 * need additional information or have any questions.
 */
package com.codenameone.office.api;

import com.codename1.annotations.rest.Body;
import com.codename1.annotations.rest.GET;
import com.codename1.annotations.rest.POST;
import com.codename1.annotations.rest.Query;
import com.codename1.annotations.rest.RestClient;
import com.codename1.io.rest.Response;
import com.codename1.util.OnComplete;

import java.util.List;

/// Chat with the people who run the server: every account has one conversation with
/// its administrators. Users reach it from Help > Contact Us, administrators answer
/// from the Support page of the Administration center.
///
/// A user's own calls need a signed-in session (an API key cannot speak for a person);
/// the `/api/admin/support` calls need the `ADMIN` role. Usernames travel as a query
/// parameter or in the body, never in the path.
@RestClient
public interface SupportApi {
    /// The caller's conversation, oldest first; reading it marks support's replies read.
    @GET("/api/support/messages")
    void messages(OnComplete<Response<List<SupportMessageDto>>> callback);

    /// Sends a message to support; only `body` and `client` are read.
    @POST("/api/support/messages")
    void send(@Body SupportMessageDto message, OnComplete<Response<SupportMessageDto>> callback);

    /// How many of support's replies the caller has not read.
    @GET("/api/support/status")
    void status(OnComplete<Response<SupportStatusDto>> callback);

    /// Every conversation, the latest first.
    @GET("/api/admin/support")
    void conversations(OnComplete<Response<List<SupportConversationDto>>> callback);

    /// One user's conversation, oldest first; reading it marks the user's messages read.
    @GET("/api/admin/support/messages")
    void conversation(@Query("user") String user, OnComplete<Response<List<SupportMessageDto>>> callback);

    /// Replies to `message.owner()`; only `owner` and `body` are read.
    @POST("/api/admin/support/messages")
    void reply(@Body SupportMessageDto message, OnComplete<Response<SupportMessageDto>> callback);
}
