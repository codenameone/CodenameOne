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
import com.codename1.annotations.rest.Path;
import com.codename1.annotations.rest.RestClient;
import com.codename1.io.rest.Response;
import com.codename1.util.OnComplete;

import java.util.List;

/// The caller's API keys: what a script or another service signs in with instead
/// of a session. A key is sent as `Authorization: Bearer cn1o_...` or as
/// `X-API-Key: cn1o_...`.
///
/// Keys are managed from a signed-in session only; a request made with an API
/// key cannot list, create or revoke keys, so a narrow key cannot mint a wider
/// one. An organization admin sees and may revoke every key.
@RestClient
public interface ApiKeysApi {
    @GET("/api/apikeys")
    void list(OnComplete<Response<List<ApiKeyDto>>> callback);

    /// Makes a key; the answer is the only one that carries `secret`.
    @POST("/api/apikeys")
    void create(@Body ApiKeyDto key, OnComplete<Response<ApiKeyDto>> callback);

    @POST("/api/apikeys/{id}/revoke")
    void revoke(@Path("id") String id, OnComplete<Response<ApiKeyDto>> callback);
}
