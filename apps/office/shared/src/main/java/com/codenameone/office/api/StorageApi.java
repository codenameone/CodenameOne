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

import java.util.List;

/// The caller's own storage.
///
/// A write that would take the paying account over its quota answers 413 with a JSON
/// body whose `error` is `quota` (see `StoragePlanDto` for the account fields, plus
/// `usedBytes`, `quotaBytes`, `requestedBytes`, `canUpgrade` and `message`); a live
/// session is closed with code 4413 instead.
@RestClient
public interface StorageApi {
    /// Who pays for the caller's documents, what that holds and may hold.
    @GET("/api/storage")
    void storage(OnComplete<Response<StoragePlanDto>> callback);

    /// The vendors a bucket of the account's own can come from, with the fields to
    /// fill and the steps to get them.
    @GET("/api/storage/providers")
    void providers(OnComplete<Response<List<StorageProviderDto>>> callback);

    /// Where the documents of the caller's paying account live.
    @GET("/api/storage/backend")
    void backend(OnComplete<Response<StorageBackendDto>> callback);

    /// Connects a bucket: verifies, creates it when missing, probes it, stores the
    /// credentials encrypted and starts moving the account's documents there. A
    /// failure answers 200 with `ok` false and a guided message, never a stack trace.
    @POST("/api/storage/connect")
    void connect(@Body StorageConnectDto request, OnComplete<Response<StorageConnectResultDto>> callback);

    /// How far the move of the caller's paying account's documents has got.
    @GET("/api/storage/migration")
    void migration(OnComplete<Response<StorageMigrationDto>> callback);

    /// Moves the account's documents back to the server's own store, then forgets the
    /// bucket. Answers 413 with a guided body when they would not fit its quota there.
    @POST("/api/storage/disconnect")
    void disconnect(@Body StorageDisconnectDto request, OnComplete<Response<StorageConnectResultDto>> callback);
}
