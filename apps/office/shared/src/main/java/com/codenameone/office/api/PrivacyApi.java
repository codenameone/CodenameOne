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

/// The privacy policy, sensitivity labels and the checks the server makes
/// before content leaves it.
@RestClient
public interface PrivacyApi {
    @GET("/api/privacy")
    void privacy(OnComplete<Response<PrivacyDto>> callback);

    @PUT("/api/privacy")
    void update(@Body PrivacyDto privacy, OnComplete<Response<PrivacyDto>> callback);

    @GET("/api/documents/{id}/label")
    void label(@Path("id") String id, OnComplete<Response<LabelDto>> callback);

    @PUT("/api/documents/{id}/label")
    void setLabel(@Path("id") String id, @Body LabelDto label, OnComplete<Response<LabelDto>> callback);

    @POST("/api/documents/{id}/export")
    void export(@Path("id") String id, OnComplete<Response<ExportDto>> callback);

    /// What DLP finds in the document before `action` (`share`, `export`,
    /// `submit`): the finding, or an empty value when nothing was found or DLP is
    /// off. Under `block` the answer is a 403 naming the finding. Nothing is
    /// recorded; the user's choice is, through [#dlpChoice].
    @POST("/api/documents/{id}/dlp")
    void dlpCheck(@Path("id") String id, @Body LabelDto action, OnComplete<Response<LabelDto>> callback);

    /// Records the answer to a DLP warning, `action:proceed` or `action:cancel`.
    @POST("/api/documents/{id}/dlp-choice")
    void dlpChoice(@Path("id") String id, @Body LabelDto choice, OnComplete<Response<LabelDto>> callback);

    @POST("/api/documents/{id}/ai")
    void ai(@Path("id") String id, @Body LabelDto level, OnComplete<Response<LabelDto>> callback);

    /// The caller's classmates (one name per entry), which the Classroom
    /// preset limits nearby sharing to.
    @GET("/api/privacy/roster")
    void roster(OnComplete<Response<List<LabelDto>>> callback);

    @POST("/api/audit/search")
    void searchAudit(@Body AuditQueryDto query, OnComplete<Response<List<AuditDto>>> callback);
}
