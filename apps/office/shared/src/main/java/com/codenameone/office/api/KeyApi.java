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
import com.codename1.annotations.rest.DELETE;
import com.codename1.annotations.rest.GET;
import com.codename1.annotations.rest.POST;
import com.codename1.annotations.rest.PUT;
import com.codename1.annotations.rest.Path;
import com.codename1.annotations.rest.RestClient;
import com.codename1.io.rest.Response;
import com.codename1.util.OnComplete;

import java.util.List;

/// End-to-end encryption key exchange. The server stores public keys and
/// wrapped document keys only; it never holds a key that opens a document.
@RestClient
public interface KeyApi {
    /// Publishes the public keys of one of the caller's devices, replacing that device's
    /// earlier ones; the account's other devices keep theirs.
    @PUT("/api/keys")
    void publish(@Body KeyDto keys, OnComplete<Response<KeyDto>> callback);

    /// The caller's own published keys and device certificates, so a new device
    /// can find the account chain and an existing one a device awaiting approval.
    @GET("/api/keys")
    void own(OnComplete<Response<KeyDto>> callback);

    /// Removes the keys one device of the caller's account published: a request turned
    /// down, or a device revoked. `device` is the hex SHA-256 of the device's KEM key.
    @DELETE("/api/keys/{device}")
    void forgetDevice(@Path("device") String device, OnComplete<Response<KeyDto>> callback);

    /// The published keys of every member of a document; members only.
    @GET("/api/documents/{id}/keys")
    void members(@Path("id") String id, OnComplete<Response<List<KeyDto>>> callback);

    /// The caller's own wraps of a document, every epoch; members only.
    @GET("/api/documents/{id}/wraps")
    void wraps(@Path("id") String id, OnComplete<Response<List<WrapDto>>> callback);

    /// Stores wraps: the owner's for any epoch up to the next, another member's only for
    /// their own account's devices and only for an epoch that exists.
    @POST("/api/documents/{id}/wraps")
    void rotate(@Path("id") String id, @Body RotateDto wraps, OnComplete<Response<List<WrapDto>>> callback);
}
