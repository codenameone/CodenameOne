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

import com.codename1.util.Base64;

import java.io.IOException;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/// Google Drive over a signed-in Google web session (`GoogleSession`), in place of the API
/// sign-in's `GoogleDriveProvider`, whose behaviour it keeps: Google Docs, Sheets and
/// Slides export to DOCX, XLSX and PPTX and save back into the same Google file; a version
/// changed since loading is a conflict, never overwritten; a file the account may only view
/// saves as a Google copy. Every call is a `google-drive-ops.js` operation. What the
/// session does not offer (folders, sharing, delete, streamed uploads) refuses with a
/// message rather than reaching for the API, which this session has no token for.
final class GoogleSessionProvider extends GoogleDriveProvider {
    private static final String[][] NATIVE = {
        {"application/vnd.google-apps.document", "docx"},
        {"application/vnd.google-apps.spreadsheet", "xlsx"},
        {"application/vnd.google-apps.presentation", "pptx"}
    };

    private final GoogleSession session;
    private final boolean shared;
    private final Map<String, String[]> natives = new HashMap<String, String[]>();
    private final Set<String> readOnly = new HashSet<String>();

    GoogleSessionProvider(GoogleSession session, boolean shared) {
        super(new Http() {
            @Override
            public Reply send(String method, String url, Map<String, String> headers, byte[] body)
                    throws IOException {
                throw new IOException("Not available with the Google sign-in in this app.");
            }
        }, () -> "session");
        this.session = session;
        this.shared = shared;
    }

    private static String[] nativeType(Object mimeType) {
        for (String[] n : NATIVE) {
            if (n[0].equals(mimeType)) {
                return n;
            }
        }
        return new String[0];
    }

    @Override
    public List<FileEntry> list() throws IOException {
        List<Object> types = new ArrayList<Object>();
        types.add(MIME);
        for (String m : mimes()) {
            types.add(m);
        }
        for (String[] n : NATIVE) {
            types.add(n[0]);
        }
        Map<String, Object> args = new LinkedHashMap<String, Object>();
        args.put("types", types);
        args.put("shared", Boolean.valueOf(shared));
        args.put("nameFolders", Boolean.TRUE);
        List<FileEntry> out = new ArrayList<FileEntry>();
        for (Object f : list(session.call("list", args), "files")) {
            String id = str(f, "id");
            if (id != null) {
                out.add(entry(f, id));
            }
        }
        return out;
    }

    private FileEntry entry(Object f, String id) {
        String name = str(f, "name");
        String[] n = nativeType(str(f, "mimeType"));
        FileEntry e = new FileEntry(id, n.length == 0 ? title(name) : name, time(str(f, "modifiedTime")));
        if (n.length == 0) {
            e.format(format(name));
        } else {
            natives.put(id, n);
            e.format(n[1]).nativeSuite("Google");
        }
        noteFile(id, f);
        String folder = str(f, "folder");
        if (folder != null) {
            e.location(folder);
        }
        return e;
    }

    private void noteFile(String id, Object f) {
        if ("false".equals(str(f, "canEdit"))) {
            readOnly.add(id);
        } else {
            readOnly.remove(id);
        }
    }

    @Override
    public boolean canEdit(String id) {
        return !readOnly.contains(id);
    }

    @Override
    public boolean isNative(String id) {
        return natives.containsKey(id);
    }

    @Override
    public byte[] load(String id) throws IOException {
        Map<String, Object> exportAs = new LinkedHashMap<String, Object>();
        for (String[] n : NATIVE) {
            exportAs.put(n[0], mime("x." + n[1]));
        }
        Map<String, Object> args = new LinkedHashMap<String, Object>();
        args.put("id", id);
        args.put("exportAs", exportAs);
        Map<String, Object> r = session.call("export", args);
        Map<String, Object> f = obj(r, "file");
        String[] n = nativeType(str(f, "mimeType"));
        if (n.length > 0) {
            natives.put(id, n);
        }
        noteFile(id, f);
        setRevision(id, str(f, "version"));
        String data = str(r, "data");
        return data == null ? new byte[0] : Base64.decode(data.getBytes("UTF-8"));
    }

    // replaces a file's content; the script compares the version first, so a change made
    // since loading fails as a conflict and is left alone. As with the API, the window
    // between the check and the write is a real, narrow race
    private String update(String id, String name, String type, byte[] data) throws IOException {
        Map<String, Object> args = new LinkedHashMap<String, Object>();
        args.put("id", id);
        args.put("data", Base64.encodeNoNewline(data));
        args.put("type", type);
        if (name != null) {
            args.put("name", name);
        }
        String known = getRevision(id);
        if (known != null) {
            args.put("expectVersion", known);
        }
        setRevision(id, str(session.call("update", args), "version"));
        return id;
    }

    private String create(String name, String type, String as, byte[] data) throws IOException {
        Map<String, Object> args = new LinkedHashMap<String, Object>();
        args.put("name", name);
        args.put("data", Base64.encodeNoNewline(data));
        args.put("type", type);
        if (as != null) {
            args.put("as", as);
        }
        Map<String, Object> r = session.call("create", args);
        String created = str(r, "id");
        if (created == null) {
            throw new IOException("Google Drive returned no file id");
        }
        setRevision(created, str(r, "version"));
        return created;
    }

    @Override
    public String save(String id, String title, byte[] data) throws IOException {
        return id == null ? create(title + EXTENSION, MIME, null, data) : update(id, title + EXTENSION, MIME, data);
    }

    @Override
    public String saveCopy(String id, String name, byte[] data) throws IOException {
        String[] n = natives.get(id);
        if (n == null) {
            return saveAs(null, name, data);
        }
        String created = create(title(name), mime(name), n[0], data);
        natives.put(created, n);
        return created;
    }

    @Override
    public String saveAs(String id, String name, byte[] data) throws IOException {
        if (id != null && natives.containsKey(id) && readOnly.contains(id)) {
            // a file the account may only view: the person was told when it opened
            return saveCopy(id, copyName(title(name)) + "." + format(name), data);
        }
        if (id != null && natives.containsKey(id)) {
            // no mimeType: Drive converts the upload and the file stays a Google file
            return update(id, title(name), mime(name), data);
        }
        return id == null ? create(name, mime(name), null, data) : update(id, name, mime(name), data);
    }

    // the session sends a file in one message; a streamed upload has no counterpart there
    @Override
    public String saveAsFile(String id, String name, String temp) throws IOException {
        java.io.InputStream in = com.codename1.io.FileSystemStorage.getInstance().openInputStream(temp);
        try {
            return saveAs(id, name, com.codename1.io.Util.readInputStream(in));
        } finally {
            in.close();
        }
    }

    // null asks the caller to load(): a Google file is exported, never cached as a download
    @Override
    public String loadToFile(String id, String ext) {
        return null;
    }

    @Override
    public String account() throws IOException {
        String a = str(session.call("account", new LinkedHashMap<String, Object>()), "email");
        if (a == null) {
            throw new IOException("Google Drive named no account address");
        }
        return a;
    }
}
