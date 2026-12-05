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

/// Approval chains and submission targets.
@RestClient
public interface WorkflowApi {
    @GET("/api/workflows/definitions")
    void definitions(OnComplete<Response<List<WorkflowDefinitionDto>>> callback);

    @PUT("/api/workflows/definitions")
    void define(@Body WorkflowDefinitionDto definition, OnComplete<Response<WorkflowDefinitionDto>> callback);

    @POST("/api/workflows")
    void start(@Body StartWorkflowDto start, OnComplete<Response<WorkflowDto>> callback);

    @POST("/api/workflows/{id}/decision")
    void decide(@Path("id") String id, @Body DecisionDto decision, OnComplete<Response<WorkflowDto>> callback);

    @GET("/api/workflows/pending")
    void pending(OnComplete<Response<List<WorkflowDto>>> callback);

    @GET("/api/workflows/{id}/history")
    void history(@Path("id") String id, OnComplete<Response<List<WorkflowEventDto>>> callback);

    @GET("/api/submit/targets")
    void targets(OnComplete<Response<List<SubmitTargetDto>>> callback);

    @PUT("/api/submit/targets")
    void saveTarget(@Body SubmitTargetDto target, OnComplete<Response<SubmitTargetDto>> callback);

    @POST("/api/submit")
    void submit(@Body SubmitDto submit, OnComplete<Response<WorkflowEventDto>> callback);

    /// The caller's own submissions, and those of the groups the caller leads when the
    /// privacy switch lets staff view submissions.
    @GET("/api/submissions")
    void submissions(OnComplete<Response<List<SubmissionDto>>> callback);

    /// One group's submissions, for its lead (when the switch allows) or an administrator.
    @GET("/api/submissions/groups/{id}")
    void groupSubmissions(@Path("id") String id, OnComplete<Response<List<SubmissionDto>>> callback);
}
