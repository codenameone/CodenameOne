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

/// The administrator's view of a server: its health, its storage, and its accounts.
/// Every call needs the `ADMIN` role.
@RestClient
public interface AdminApi {
    /// The server's version, uptime, database and connections.
    @GET("/api/admin/health")
    void health(OnComplete<Response<ServerHealthDto>> callback);

    /// The storage in use, in total and per owner.
    @GET("/api/admin/storage")
    void storage(OnComplete<Response<StorageUsageDto>> callback);

    /// Every storage account, with what it holds.
    @GET("/api/admin/storage/accounts")
    void storageAccounts(OnComplete<Response<List<StorageAccountDto>>> callback);

    /// Grants a user, a group or the organization a storage plan, or changes the one
    /// it has, then recounts so its documents move to it.
    @POST("/api/admin/storage/accounts")
    void grantStorage(@Body StorageAccountDto account, OnComplete<Response<StorageAccountDto>> callback);

    /// Ends the storage plan `account.ownerKind()`/`account.ownerId()` holds; the
    /// accounts left.
    @POST("/api/admin/storage/accounts/revoke")
    void revokeStorage(@Body StorageAccountDto account, OnComplete<Response<List<StorageAccountDto>>> callback);

    /// Sets the free tier's quota for everyone no account covers.
    @POST("/api/admin/storage/defaults")
    void storageDefaults(@Body StorageDefaultsDto defaults, OnComplete<Response<StorageDefaultsDto>> callback);

    /// Rebuilds every account's usage from the documents, and answers the storage view.
    @POST("/api/admin/storage/recount")
    void recountStorage(OnComplete<Response<StorageUsageDto>> callback);

    /// The accounts whose name contains `q`, every account when it is empty.
    @GET("/api/admin/users")
    void users(@Query("q") String q, OnComplete<Response<List<AdminUserDto>>> callback);

    /// Enables or disables an account and grants or revokes the administrator role, as
    /// `user.enabled()` and `user.admin()` say; disabling ends every session it holds.
    @POST("/api/admin/users")
    void update(@Body AdminUserDto user, OnComplete<Response<AdminUserDto>> callback);
}
