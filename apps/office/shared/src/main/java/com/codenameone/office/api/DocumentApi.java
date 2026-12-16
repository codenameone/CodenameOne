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

/// The documents a signed-in user owns or has been given.
///
/// A document the caller may not see answers 404, whether or not it exists. A
/// reader that tries to save answers 403, and so does anyone but the owner who
/// tries to delete a document or change who it is shared with.
@RestClient
public interface DocumentApi {
    @GET("/api/documents")
    void list(OnComplete<Response<List<DocumentDto>>> callback);

    @POST("/api/documents")
    void create(@Body NewDocumentDto document, OnComplete<Response<DocumentDto>> callback);

    @GET("/api/documents/{id}/content")
    void content(@Path("id") String id, OnComplete<Response<ContentDto>> callback);

    @PUT("/api/documents/{id}/content")
    void save(@Path("id") String id, @Body ContentDto content,
            OnComplete<Response<DocumentDto>> callback);

    @DELETE("/api/documents/{id}")
    void delete(@Path("id") String id, OnComplete<Response<DocumentDto>> callback);

    /// The caller's trashed documents.
    @GET("/api/trash")
    void trash(OnComplete<Response<List<DocumentDto>>> callback);

    /// Takes a document out of the trash; owner only.
    @POST("/api/trash/{id}/restore")
    void restore(@Path("id") String id, OnComplete<Response<DocumentDto>> callback);

    @GET("/api/documents/{id}/shares")
    void shares(@Path("id") String id, OnComplete<Response<List<ShareDto>>> callback);

    /// Shares the document with someone, or changes their role.
    @PUT("/api/documents/{id}/shares")
    void share(@Path("id") String id, @Body ShareDto share,
            OnComplete<Response<List<ShareDto>>> callback);

    /// Takes the document back from someone; only `username` is read.
    @POST("/api/documents/{id}/shares/remove")
    void unshare(@Path("id") String id, @Body ShareDto share,
            OnComplete<Response<List<ShareDto>>> callback);

    /// The document's public links, owner only. A listed link carries no token.
    @GET("/api/documents/{id}/links")
    void links(@Path("id") String id, OnComplete<Response<List<LinkDto>>> callback);

    /// Creates a public link, owner only, where the organization's policy and the
    /// document's label allow one. The answer is the only place the token appears.
    @POST("/api/documents/{id}/links")
    void createLink(@Path("id") String id, @Body NewLinkDto link,
            OnComplete<Response<LinkDto>> callback);

    /// Revokes a public link, owner only; the links that remain.
    @DELETE("/api/documents/{id}/links/{link}")
    void revokeLink(@Path("id") String id, @Path("link") String link,
            OnComplete<Response<List<LinkDto>>> callback);

    /// Switches the document between end-to-end encrypted and server processed, owner
    /// only. The body's `data` replaces the content (sealed when `endToEnd`, plain
    /// otherwise), and the server drops the operation log, the snapshot and every key
    /// wrap, because none of them is in the new form.
    @PUT("/api/documents/{id}/mode")
    void convert(@Path("id") String id, @Body NewDocumentDto mode,
            OnComplete<Response<DocumentDto>> callback);

    /// A ticket for the document's live channel, `/ws/doc`.
    @POST("/api/documents/{id}/ticket")
    void ticket(@Path("id") String id, OnComplete<Response<TicketDto>> callback);

    /// Stores one blob of the document's live session under `name`, replacing one of that
    /// name; an editor or the owner only. Names are letters, digits, `.`, `-` and `_`. A
    /// blob past 8 MB, or one that takes the document's blobs past their quota, answers 413.
    @PUT("/api/documents/{id}/blobs/{name}")
    void putBlob(@Path("id") String id, @Path("name") String name, @Body BlobDto blob,
            OnComplete<Response<BlobDto>> callback);

    /// Reads one blob of the document's live session; 404 when there is none of that name.
    @GET("/api/documents/{id}/blobs/{name}")
    void blob(@Path("id") String id, @Path("name") String name, OnComplete<Response<BlobDto>> callback);
}
