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

/// Groups -- classes, divisions, teams, projects -- and every way into one. An
/// administrator manages every group; a group's leads manage their own. Each
/// way of joining makes the same membership and records how it was made.
@RestClient
public interface GroupsApi {
    /// The caller's groups; for an administrator, every group.
    @GET("/api/groups")
    void groups(OnComplete<Response<List<GroupDto>>> callback);

    /// Creates a group (administrators only).
    @POST("/api/groups")
    void create(@Body GroupDto group, OnComplete<Response<GroupDto>> callback);

    /// Changes a group's kind, parent, term, archive flag or preset.
    @PUT("/api/groups/{id}")
    void update(@Path("id") String id, @Body GroupDto group, OnComplete<Response<GroupDto>> callback);

    @GET("/api/groups/{id}/members")
    void members(@Path("id") String id, OnComplete<Response<List<MemberDto>>> callback);

    /// Everybody a target naming the group reaches, as user names in `value`:
    /// the active members of the group and of every active group under it, so a
    /// grade reaches all its classes. An archived group reaches nobody.
    @GET("/api/groups/{id}/reach")
    void reach(@Path("id") String id, OnComplete<Response<List<LabelDto>>> callback);

    /// Adds a member or changes their role or window.
    @PUT("/api/groups/{id}/members")
    void assign(@Path("id") String id, @Body MemberDto member, OnComplete<Response<MemberDto>> callback);

    /// Removes the member named by `value`.
    @POST("/api/groups/{id}/members/remove")
    void remove(@Path("id") String id, @Body LabelDto username, OnComplete<Response<LabelDto>> callback);

    /// Imports a CSV roster, or with `dryRun` reports what it would change.
    @POST("/api/groups/{id}/import")
    void importRoster(@Path("id") String id, @Body RosterDto roster,
            OnComplete<Response<RosterReportDto>> callback);

    /// Replaces the LTI members of a group with a roster service's list, matched
    /// by external id so a renamed account keeps its place.
    @POST("/api/groups/{id}/lti-sync")
    void ltiSync(@Path("id") String id, @Body RosterDto roster, OnComplete<Response<RosterReportDto>> callback);

    @POST("/api/groups/{id}/invites")
    void invite(@Path("id") String id, @Body GroupInviteDto invite, OnComplete<Response<GroupInviteDto>> callback);

    /// Joins with an invite code; the answer is `joined` or `pending`.
    @POST("/api/groups/join")
    void join(@Body LabelDto code, OnComplete<Response<LabelDto>> callback);

    /// Asks to join a group; a lead decides.
    @POST("/api/groups/{id}/requests")
    void request(@Path("id") String id, OnComplete<Response<LabelDto>> callback);

    @GET("/api/groups/{id}/requests")
    void requests(@Path("id") String id, OnComplete<Response<List<MemberDto>>> callback);

    /// Decides a request: `value` is `username:approve` or `username:deny`.
    @POST("/api/groups/{id}/requests/decide")
    void decide(@Path("id") String id, @Body LabelDto decision, OnComplete<Response<LabelDto>> callback);
}
