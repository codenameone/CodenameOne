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
import com.codename1.util.OnComplete;
import com.codenameone.office.api.ContentDto;
import com.codenameone.office.api.DocumentApi;
import com.codenameone.office.api.DocumentDto;
import com.codenameone.office.api.NewDocumentDto;
import com.codenameone.office.storage.FileEntry;
import com.codenameone.office.storage.StorageProvider;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;

/// The documents an Office server stores for the signed-in account, its own and those
/// shared with it. Content travels Base64 in the contract's `data` field.
///
/// [StorageProvider] is synchronous, so each call waits for the REST answer the way
/// `AsyncResource.get` does, without blocking the EDT.
public final class ServerStorageProvider implements StorageProvider {
    /// A call on the contract, given the callback it completes.
    interface Call<T> {
        void run(DocumentApi api, OnComplete<Response<T>> done);
    }

    private final DocumentApi api;

    /// A provider over the server [OfficeServer] is connected to.
    public ServerStorageProvider() {
        this(OfficeServer.documents());
    }

    ServerStorageProvider(DocumentApi api) {
        this.api = api;
    }

    @Override
    public String getName() {
        String n = OfficeServer.name();
        return n == null ? "Office server" : n;
    }

    @Override
    public List<FileEntry> list() throws IOException {
        List<DocumentDto> docs = await((a, d) -> a.list(d));
        List<FileEntry> out = new ArrayList<FileEntry>();
        if (docs != null) {
            for (DocumentDto doc : docs) {
                out.add(new FileEntry(doc.id(), doc.title(), doc.updatedAt()));
            }
        }
        return out;
    }

    @Override
    public byte[] load(final String id) throws IOException {
        ContentDto c = await((a, d) -> a.content(id, d));
        if (c == null || c.data() == null) {
            throw new IOException("The server sent no content");
        }
        return Base64.decode(c.data().getBytes(StandardCharsets.US_ASCII));
    }

    @Override
    public String save(final String id, final String title, byte[] data) throws IOException {
        final String b64 = Base64.encodeNoNewline(data);
        DocumentDto doc;
        if (id == null) {
            doc = await((a, d) -> a.create(new NewDocumentDto(title, b64, false), d));
        } else {
            doc = await((a, d) -> a.save(id, new ContentDto(title, b64), d));
        }
        return doc == null || doc.id() == null ? id : doc.id();
    }

    @Override
    public void delete(final String id) throws IOException {
        this.<DocumentDto>await((a, d) -> a.delete(id, d));
    }

    private <T> T await(Call<T> call) throws IOException {
        if (api == null) {
            throw new IOException("Not connected to an Office server");
        }
        final AsyncResource<Response<T>> r = new AsyncResource<Response<T>>();
        call.run(api, resp -> r.complete(resp));
        Response<T> resp = r.get();
        int code = resp == null ? 0 : resp.getResponseCode();
        if (code < 200 || code >= 300) {
            throw new IOException(code == 0 ? "Could not reach the server"
                    : code == 401 ? "Sign in to the server again"
                    : code == 403 ? "You do not have access to that document"
                    : "The server answered " + code);
        }
        return resp.getResponseData();
    }

    @Override
    public String saveAs(String id, String name, byte[] data) throws IOException {
        throw new IOException(getName() + " keeps Codename One files only");
    }

    @Override
    public String renameTarget(String id, String name) {
        return null;
    }
}
