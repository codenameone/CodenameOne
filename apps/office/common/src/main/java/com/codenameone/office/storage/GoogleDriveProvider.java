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
package com.codenameone.office.storage;

import com.codename1.util.StringUtil;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.util.ArrayList;
import java.util.List;

/// Files in the user's Google Drive, through the Drive v3 REST API. The suite's files
/// carry their own MIME type, so the list shows them and nothing else of the user's;
/// the `drive.file` scope is enough, which is the one Google grants without a security
/// review because it reaches only files this app created or the user opened with it.
public final class GoogleDriveProvider extends CloudProvider {
    /// The OAuth scope to ask for.
    public static final String SCOPE = "https://www.googleapis.com/auth/drive.file";
    /// The MIME type the suite's files are stored with.
    public static final String MIME = "application/vnd.codenameone.office";
    private static final String API = "https://www.googleapis.com/drive/v3/files";
    private static final String UPLOAD = "https://www.googleapis.com/upload/drive/v3/files";
    private static final String BOUNDARY = "cn1office-part-boundary";

    /// A provider.
    ///
    /// #### Parameters
    ///
    /// - `http`: the network
    /// - `tokens`: the Google access token
    public GoogleDriveProvider(Http http, TokenSource tokens) {
        super(http, tokens);
    }

    @Override
    public String getName() {
        return "Google Drive";
    }

    @Override
    public List<FileEntry> list() throws IOException {
        StringBuilder types = new StringBuilder("mimeType='").append(MIME).append('\'');
        for (String m : mimes()) {
            types.append(" or mimeType='").append(m).append('\'');
        }
        String q = "(" + types + ") and trashed=false";
        byte[] b = call("GET", API + "?q=" + enc(q) + "&orderBy=modifiedTime%20desc"
                + "&fields=" + enc("files(id,name,modifiedTime)") + "&pageSize=1000", null, null);
        List<FileEntry> out = new ArrayList<FileEntry>();
        for (Object f : list(json(b), "files")) {
            String id = str(f, "id");
            if (id != null) {
                String name = str(f, "name");
                out.add(new FileEntry(id, title(name), time(str(f, "modifiedTime"))).format(format(name)));
            }
        }
        return out;
    }

    @Override
    public byte[] load(String id) throws IOException {
        return call("GET", API + "/" + enc(id) + "?alt=media", null, null);
    }

    @Override
    public String save(String id, String title, byte[] data) throws IOException {
        String meta = "{\"name\":\"" + jsonText(title + EXTENSION) + "\",\"mimeType\":\"" + MIME + "\"}";
        byte[] body = multipart(meta, MIME, data);
        String type = "multipart/related; boundary=" + BOUNDARY;
        if (id == null) {
            byte[] b = call("POST", UPLOAD + "?uploadType=multipart&fields=id", type, body);
            String created = str(json(b), "id");
            if (created == null) {
                throw new IOException("Google Drive returned no file id");
            }
            return created;
        }
        call("PATCH", UPLOAD + "/" + enc(id) + "?uploadType=multipart&fields=id", type, body);
        return id;
    }

    @Override
    public void delete(String id) throws IOException {
        call("DELETE", API + "/" + enc(id), null, null);
        com.codenameone.office.search.LocalSearch.get().remove(id);
    }

    @Override
    public String saveAs(String id, String name, byte[] data) throws IOException {
        String type = mime(name);
        String meta = "{\"name\":\"" + jsonText(name) + "\",\"mimeType\":\"" + type + "\"}";
        byte[] body = multipart(meta, type, data);
        String related = "multipart/related; boundary=" + BOUNDARY;
        if (id == null) {
            String created = str(json(call("POST", UPLOAD + "?uploadType=multipart&fields=id", related, body)), "id");
            if (created == null) {
                throw new IOException("Google Drive returned no file id");
            }
            return created;
        }
        // the name in the metadata renames the file when the title changed
        call("PATCH", UPLOAD + "/" + enc(id) + "?uploadType=multipart&fields=id", related, body);
        return id;
    }

    private static byte[] multipart(String meta, String type, byte[] data) throws IOException {
        ByteArrayOutputStream o = new ByteArrayOutputStream(data.length + 512);
        o.write(("--" + BOUNDARY + "\r\nContent-Type: application/json; charset=UTF-8\r\n\r\n").getBytes("UTF-8"));
        o.write(meta.getBytes("UTF-8"));
        o.write(("\r\n--" + BOUNDARY + "\r\nContent-Type: " + type + "\r\n\r\n").getBytes("UTF-8"));
        o.write(data);
        o.write(("\r\n--" + BOUNDARY + "--\r\n").getBytes("UTF-8"));
        return o.toByteArray();
    }

    static String jsonText(String s) {
        String r = StringUtil.replaceAll(s, "\\", "\\\\");
        r = StringUtil.replaceAll(r, "\"", "\\\"");
        StringBuilder b = new StringBuilder(r.length());
        for (int i = 0; i < r.length(); i++) {
            char c = r.charAt(i);
            if (c < 0x20) {
                String hex = Integer.toHexString(c);
                b.append("\\u00").append(hex.length() < 2 ? "0" + hex : hex);
            } else {
                b.append(c);
            }
        }
        return b.toString();
    }
}
