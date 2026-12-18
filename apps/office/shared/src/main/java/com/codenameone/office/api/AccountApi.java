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
import com.codename1.annotations.rest.RestClient;
import com.codename1.io.rest.Response;
import com.codename1.util.OnComplete;

/// Opening an account and asking who is signed in. Signing in itself is the
/// server's OAuth 2 authorization-code flow (`/login`, `/oauth2/authorize`,
/// `/oauth2/token`), which the app-kit's sign-in client drives.
@RestClient
public interface AccountApi {
    @POST("/api/account/register")
    void register(@Body RegisterDto request, OnComplete<Response<UserDto>> callback);

    /// Invites an address to open an account, for a server whose
    /// `office.registration` is `invite`. Admins only: 403 for anybody else.
    @POST("/api/account/invites")
    void invite(@Body InviteDto request, OnComplete<Response<InviteDto>> callback);

    /// Deletes the caller's own account and everything it owns, for good: its
    /// documents (also for the people they were shared with), its keys, API keys and
    /// memberships. 400 when the address typed is not the caller's, 403 for a wrong
    /// password, 409 while the organization is under legal hold or the caller is its
    /// only administrator.
    @POST("/api/account/delete")
    void delete(@Body DeleteAccountDto request, OnComplete<Response<UserDto>> callback);

    @GET("/api/me")
    void me(OnComplete<Response<UserDto>> callback);
}
