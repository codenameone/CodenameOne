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
package com.codenameone.office.server;

import com.codename1.io.rest.Response;
import com.codename1.util.AsyncResource;
import com.codename1.util.Base64;
import com.codenameone.office.api.BlobDto;
import com.codenameone.office.api.DocumentApi;
import com.codenameone.office.sync.ClipBlobs;

import java.io.IOException;
import java.nio.charset.StandardCharsets;

/// The blob store of a server document's live session: each blob is one
/// `/api/documents/{id}/blobs/{name}`, written by editors and read by everyone the document
/// is shared with. In an end-to-end encrypted document the blobs arrive here already sealed
/// by [ClipBlobs], so the server keeps ciphertext only.
public final class RelayClipStore implements ClipBlobs.Store {
    private final DocumentApi api;
    private final String documentId;

    /// The store of one document.
    ///
    /// #### Parameters
    ///
    /// - `api`: the server's document API
    /// - `documentId`: the document
    public RelayClipStore(DocumentApi api, String documentId) {
        this.api = api;
        this.documentId = documentId;
    }

    @Override
    public void put(final String name, byte[] data) throws IOException {
        final BlobDto body = new BlobDto(Base64.encodeNoNewline(data));
        Response<BlobDto> r = await(new Call() {
            @Override
            public void run(AsyncResource<Response<BlobDto>> into) {
                api.putBlob(documentId, name, body, resp -> into.complete(resp));
            }
        });
        int code = code(r);
        if (code == 413) {
            throw new IOException("The server has no room for more of this document's clips");
        }
        if (code < 200 || code >= 300) {
            throw new IOException(code == 0 ? "Could not reach the server" : "The server refused a clip (" + code + ")");
        }
    }

    @Override
    public byte[] get(final String name) throws IOException {
        Response<BlobDto> r = await(new Call() {
            @Override
            public void run(AsyncResource<Response<BlobDto>> into) {
                api.blob(documentId, name, resp -> into.complete(resp));
            }
        });
        int code = code(r);
        if (code == 404) {
            return new byte[0];
        }
        if (code < 200 || code >= 300 || r.getResponseData() == null || r.getResponseData().data() == null) {
            throw new IOException(code == 0 ? "Could not reach the server" : "The server refused a clip (" + code + ")");
        }
        return Base64.decode(r.getResponseData().data().getBytes(StandardCharsets.UTF_8));
    }

    private interface Call {
        void run(AsyncResource<Response<BlobDto>> into);
    }

    private static Response<BlobDto> await(Call c) {
        AsyncResource<Response<BlobDto>> r = new AsyncResource<Response<BlobDto>>();
        c.run(r);
        return r.get();
    }

    private static int code(Response<BlobDto> r) {
        return r == null ? 0 : r.getResponseCode();
    }
}
