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
import com.codename1.annotations.rest.PUT;
import com.codename1.annotations.rest.Path;
import com.codename1.annotations.rest.RestClient;
import com.codename1.io.rest.Response;
import com.codename1.util.OnComplete;

import java.util.List;

/// The server settings, for administrators only. Every change is audited and applies
/// without a restart. The secrets are `lti-file` (signs LTI file links) and `scim` (the
/// SCIM bearer token).
@RestClient
public interface ServerSettingsApi {
    @GET("/api/settings")
    void settings(OnComplete<Response<ServerSettingsDto>> callback);

    @PUT("/api/settings")
    void update(@Body ServerSettingsDto settings, OnComplete<Response<ServerSettingsDto>> callback);

    @POST("/api/settings/secrets/{name}")
    void secret(@Path("name") String name, @Body SecretDto secret, OnComplete<Response<SecretDto>> callback);

    @GET("/api/settings/lti")
    void platforms(OnComplete<Response<List<LtiPlatformDto>>> callback);

    @PUT("/api/settings/lti")
    void savePlatform(@Body LtiPlatformDto platform, OnComplete<Response<List<LtiPlatformDto>>> callback);

    @POST("/api/settings/lti/remove")
    void removePlatform(@Body LtiPlatformDto platform, OnComplete<Response<List<LtiPlatformDto>>> callback);
}
