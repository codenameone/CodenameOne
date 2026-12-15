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

/// Files in the user's Google Drive, through the Drive v3 REST API, called straight from
/// the device with the token [CloudAccounts] obtained there. The list shows the suite's
/// files, office documents, and Google Docs, Sheets and Slides, which are exported to and
/// imported from DOCX, XLSX and PPTX. Listing the person's existing files needs the full
/// `drive` scope ([#SCOPE]); `drive.file` reaches only what this app created or opened.
public final class GoogleDriveProvider extends CloudProvider {
    /// The OAuth scope asked for by default: full Drive, so existing Docs can be browsed.
    public static final String SCOPE = "https://www.googleapis.com/auth/drive";
    /// The MIME type the suite's files are stored with.
    public static final String MIME = "application/vnd.codenameone.office";
    private static final String API = "https://www.googleapis.com/drive/v3/files";
    private static final String ABOUT = "https://www.googleapis.com/drive/v3/about";
    private static final String CHANGES = "https://www.googleapis.com/drive/v3/changes";
    private static final String FOLDER = "application/vnd.google-apps.folder";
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
        for (String[] n : NATIVE) {
            types.append(" or mimeType='").append(n[0]).append('\'');
        }
        String q = "(" + types + ") and trashed=false" + (sharedOnly ? " and sharedWithMe" : "");
        byte[] b = call("GET", API + "?q=" + enc(q) + "&orderBy=modifiedTime%20desc"
                + "&fields=" + enc("files(id,name,mimeType,modifiedTime,parents,capabilities(canEdit))")
                + "&pageSize=1000", null, null);
        List<FileEntry> out = new ArrayList<FileEntry>();
        java.util.Map<FileEntry, String> parents = new java.util.HashMap<FileEntry, String>();
        for (Object f : list(json(b), "files")) {
            String id = str(f, "id");
            if (id != null) {
                String name = str(f, "name");
                String[] n = nativeType(str(f, "mimeType"));
                FileEntry e = new FileEntry(id, n.length == 0 ? title(name) : name, time(str(f, "modifiedTime")));
                if (n.length == 0) {
                    e.format(format(name));
                } else {
                    natives.put(id, n);
                    e.format(n[1]).nativeSuite("Google");
                }
                noteEditable(id, obj(f, "capabilities"));
                Object ps = f instanceof java.util.Map ? ((java.util.Map<?, ?>) f).get("parents") : null;
                if (ps instanceof List && !((List<?>) ps).isEmpty()) {
                    parents.put(e, String.valueOf(((List<?>) ps).get(0)));
                }
                out.add(e);
            }
        }
        if (namesFolders && !parents.isEmpty()) {
            nameFolders(parents);
        }
        return out;
    }

    // every listed file names the folder it is in: one listing of the folders the account
    // can see, a file in the top of My Drive (whose parent is the root, not a listed folder)
    // named after it, and a file whose folder is not the account's (shared with it on its
    // own) left unnamed
    private void nameFolders(java.util.Map<FileEntry, String> parents) throws IOException {
        java.util.Map<String, String> names = new java.util.HashMap<String, String>();
        String root = str(json(call("GET", API + "/root?fields=id", null, null)), "id");
        byte[] b = call("GET", API + "?q=" + enc("mimeType='" + FOLDER + "' and trashed=false")
                + "&fields=" + enc("files(id,name)") + "&pageSize=1000", null, null);
        for (Object f : list(json(b), "files")) {
            String id = str(f, "id");
            if (id != null) {
                names.put(id, str(f, "name"));
            }
        }
        for (java.util.Map.Entry<FileEntry, String> e : parents.entrySet()) {
            String name = e.getValue().equals(root) ? "My Drive" : names.get(e.getValue());
            if (name != null) {
                e.getKey().location(name);
            }
        }
    }

    private boolean sharedOnly;
    private boolean namesFolders;
    // the files this account may only view or comment on: a save cannot go back into them
    private final java.util.Set<String> readOnly = new java.util.HashSet<String>();

    /// Lists only the files others shared with the account (Drive's "Shared with me").
    ///
    /// #### Returns
    ///
    /// this provider
    public GoogleDriveProvider sharedWithMe() {
        sharedOnly = true;
        return this;
    }

    /// Names each listed file's folder, which costs a listing of the folders as well.
    ///
    /// #### Returns
    ///
    /// this provider
    public GoogleDriveProvider namingFolders() {
        namesFolders = true;
        return this;
    }

    /// Whether a save can go back into the file: false for a file the account may only view
    /// or comment on, whose saves become a copy in My Drive instead.
    ///
    /// #### Parameters
    ///
    /// - `id`: the file
    ///
    /// #### Returns
    ///
    /// false when Drive said the account cannot edit it
    public boolean canEdit(String id) {
        return !readOnly.contains(id);
    }

    /// Saves an office file as a new Google file of the same kind as `id`, in My Drive: Drive
    /// converts the upload, so the copy is a Google Doc, Sheet or Slides file like the one it
    /// copies.
    ///
    /// #### Parameters
    ///
    /// - `id`: the Google file it is a copy of
    /// - `name`: the copy's name with its office extension
    /// - `data`: the office file
    ///
    /// #### Returns
    ///
    /// the copy's id
    ///
    /// #### Throws
    ///
    /// - `IOException`: when Drive refuses
    public String saveCopy(String id, String name, byte[] data) throws IOException {
        String[] n = natives.get(id);
        if (n == null) {
            return saveAs(null, name, data);
        }
        String meta = "{\"name\":\"" + jsonText(title(name)) + "\",\"mimeType\":\"" + n[0] + "\"}";
        byte[] reply = call("POST", UPLOAD + "?uploadType=multipart&fields=id,version",
                "multipart/related; boundary=" + BOUNDARY, multipart(meta, mime(name), data));
        String created = str(json(reply), "id");
        if (created == null) {
            throw new IOException("Google Drive returned no file id");
        }
        natives.put(created, n);
        setRevision(created, str(json(reply), "version"));
        return created;
    }

    /// The name a copy of a file the account cannot edit is saved under.
    ///
    /// #### Parameters
    ///
    /// - `title`: the file's name
    ///
    /// #### Returns
    ///
    /// the copy's name
    public static String copyName(String title) {
        return title + " (your copy)";
    }

    private void noteEditable(String id, java.util.Map<String, Object> caps) {
        if (caps != null && "false".equals(str(caps, "canEdit"))) {
            readOnly.add(id);
        } else if (caps != null) {
            readOnly.remove(id);
        }
    }

    // Google's own types and the office format each is exported to and imported from
    private static final String[][] NATIVE = {
        {"application/vnd.google-apps.document", "docx"},
        {"application/vnd.google-apps.spreadsheet", "xlsx"},
        {"application/vnd.google-apps.presentation", "pptx"}
    };
    // the native files seen, by id, so a save goes back into the same Google file
    private final java.util.Map<String, String[]> natives = new java.util.HashMap<String, String[]>();

    private static String[] nativeType(String mimeType) {
        for (String[] n : NATIVE) {
            if (n[0].equals(mimeType)) {
                return n;
            }
        }
        return new String[0];
    }

    /// Whether a file is a Google Doc, Sheet or Slides file.
    ///
    /// #### Parameters
    ///
    /// - `id`: the file id, as listed or loaded
    ///
    /// #### Returns
    ///
    /// true for a native Google file
    public boolean isNative(String id) {
        return natives.containsKey(id);
    }

    /// Loads a file. A Google Doc, Sheet or Slides file is exported as DOCX, XLSX or
    /// PPTX (Drive caps an export at 10 MB). The file's `version` is kept: Drive bumps
    /// it on every change, native files included, which `headRevisionId` does not cover.
    @Override
    public byte[] load(String id) throws IOException {
        java.util.Map<String, Object> meta = json(call("GET", API + "/" + enc(id)
                + "?fields=id,mimeType,version,capabilities(canEdit)", null, null));
        String[] n = nativeType(str(meta, "mimeType"));
        noteEditable(id, obj(meta, "capabilities"));
        byte[] data;
        if (n.length == 0) {
            data = call("GET", API + "/" + enc(id) + "?alt=media", null, null);
        } else {
            natives.put(id, n);
            data = call("GET", API + "/" + enc(id) + "/export?mimeType=" + enc(mime("x." + n[1])), null, null);
        }
        setRevision(id, str(meta, "version"));
        return data;
    }

    // Drive's v3 update honours no If-Match, so the version is compared just before the
    // write. The window between the check and the write is a real race, narrow next to
    // an editing session; Graph, which has If-Match, closes it.
    private void checkRevision(String id) throws IOException {
        String known = getRevision(id);
        if (known == null) {
            return;
        }
        String now = str(json(call("GET", API + "/" + enc(id) + "?fields=version", null, null)), "version");
        if (now != null && !now.equals(known)) {
            throw new RevisionConflictException("Google Drive file " + id + " is at version " + now
                    + ", loaded at " + known);
        }
    }

    private void recordVersion(String id, byte[] reply) throws IOException {
        setRevision(id, str(json(reply), "version"));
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
        checkRevision(id);
        recordVersion(id, call("PATCH", UPLOAD + "/" + enc(id) + "?uploadType=multipart&fields=id,version", type, body));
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
        if (id != null && natives.containsKey(id) && readOnly.contains(id)) {
            // a file the account may only view: the save becomes a Google file of the same
            // kind in My Drive, which the person was told when the file opened (copyName),
            // and later saves go to that copy
            return saveCopy(id, copyName(title(name)) + "." + format(name), data);
        }
        if (id != null && natives.containsKey(id)) {
            // back into the same Google file: no mimeType in the metadata, so Drive keeps
            // the native type and converts the uploaded OOXML into it; the id, the sharing
            // and the revision history stay the file's own
            checkRevision(id);
            String nativeMeta = "{\"name\":\"" + jsonText(title(name)) + "\"}";
            recordVersion(id, call("PATCH", UPLOAD + "/" + enc(id) + "?uploadType=multipart&fields=id,version",
                    "multipart/related; boundary=" + BOUNDARY, multipart(nativeMeta, type, data)));
            return id;
        }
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
        checkRevision(id);
        recordVersion(id, call("PATCH", UPLOAD + "/" + enc(id) + "?uploadType=multipart&fields=id,version", related,
                body));
        return id;
    }

    /// Saves a file written to a temporary file on this device, streaming it to Drive in a
    /// resumable upload of [#chunk()]-sized pieces: the file is never held whole. A piece
    /// that fails is retried from what Drive says it already holds, which may be part of
    /// the piece. The file keeps the semantics of [#saveAs(String, String, byte[])]: the
    /// version check, and a Google file staying a Google file.
    ///
    /// #### Parameters
    ///
    /// - `id`: the file, or null for a new one
    /// - `name`: its name
    /// - `temp`: the file to upload
    ///
    /// #### Returns
    ///
    /// the file's id
    ///
    /// #### Throws
    ///
    /// - `IOException`: when the upload fails
    @Override
    public String saveAsFile(String id, String name, String temp) throws IOException {
        if (id != null && readOnly.contains(id)) {
            // the copy is made in one request, as saveAs makes it
            java.io.InputStream in = com.codename1.io.FileSystemStorage.getInstance().openInputStream(temp);
            try {
                return saveAs(id, name, com.codename1.io.Util.readInputStream(in));
            } finally {
                in.close();
            }
        }
        String type = mime(name);
        String meta;
        if (id != null && natives.containsKey(id)) {
            meta = "{\"name\":\"" + jsonText(title(name)) + "\"}";
        } else {
            meta = "{\"name\":\"" + jsonText(name) + "\",\"mimeType\":\"" + type + "\"}";
        }
        if (id != null) {
            checkRevision(id);
        }
        long total = fileSize(temp);
        java.util.Map<String, String> h = new java.util.LinkedHashMap<String, String>();
        h.put("Content-Type", "application/json; charset=UTF-8");
        h.put("X-Upload-Content-Type", type);
        h.put("X-Upload-Content-Length", Long.toString(total));
        Http.Reply init = id == null
                ? raw("POST", UPLOAD + "?uploadType=resumable&fields=id,version", h, meta.getBytes("UTF-8"), true)
                : raw("PATCH", UPLOAD + "/" + enc(id) + "?uploadType=resumable&fields=id,version", h,
                        meta.getBytes("UTF-8"), true);
        if (!init.ok()) {
            if (init.getStatus() == 412) {
                throw new RevisionConflictException(getName() + " refused the upload of " + name);
            }
            throw new CloudException(init.getStatus(), getName() + " answered " + init.getStatus()
                    + " starting the upload of " + name);
        }
        String session = init.header("Location");
        if (session == null) {
            throw new IOException("Google Drive started no upload session for " + name);
        }
        byte[] done = upload(session, temp, total);
        String created = str(json(done), "id");
        if (id == null) {
            if (created == null) {
                throw new IOException("Google Drive returned no file id");
            }
            setRevision(created, str(json(done), "version"));
            return created;
        }
        recordVersion(id, done);
        return id;
    }

    // sends the file to a resumable session; answers the final reply's body
    private byte[] upload(String session, String temp, long total) throws IOException {
        byte[] buf = new byte[(int) Math.min(chunk(), Math.max(total, 1))];
        long at = 0;
        int failures = 0;
        java.io.InputStream in = openAt(temp, 0);
        long inAt = 0;
        try {
            while (true) {
                java.util.Map<String, String> h = new java.util.LinkedHashMap<String, String>();
                byte[] body;
                if (total == 0) {
                    h.put("Content-Range", "bytes */0");
                    body = new byte[0];
                } else {
                    if (inAt != at) {
                        in.close();
                        in = openAt(temp, at);
                        inAt = at;
                    }
                    int n = fill(in, buf, (int) Math.min(buf.length, total - at));
                    inAt += n;
                    if (n <= 0) {
                        throw new IOException("The file " + temp + " ended at " + at + " of " + total);
                    }
                    body = piece(buf, n);
                    h.put("Content-Range", "bytes " + at + "-" + (at + n - 1) + "/" + total);
                }
                Http.Reply r;
                try {
                    r = raw("PUT", session, h, body, true);
                } catch (IOException e) {
                    r = null;
                }
                if (r != null && (r.getStatus() == 200 || r.getStatus() == 201)) {
                    return r.getBody();
                }
                if (r != null && r.getStatus() == 308) {
                    failures = 0;
                    at = committed(r.header("Range"));
                    continue;
                }
                if (r != null && r.getStatus() >= 400 && r.getStatus() < 500 && r.getStatus() != 408
                        && r.getStatus() != 429) {
                    throw new CloudException(r.getStatus(), getName() + " answered " + r.getStatus()
                            + " for a piece of the upload");
                }
                failures++;
                if (failures > RETRIES) {
                    throw new IOException("Google Drive kept failing the upload at byte " + at);
                }
                // ask how much arrived, then go on from there
                java.util.Map<String, String> q = new java.util.LinkedHashMap<String, String>();
                q.put("Content-Range", "bytes */" + total);
                Http.Reply s;
                try {
                    s = raw("PUT", session, q, new byte[0], true);
                } catch (IOException e) {
                    continue;
                }
                if (s.getStatus() == 200 || s.getStatus() == 201) {
                    return s.getBody();
                }
                if (s.getStatus() == 308) {
                    at = committed(s.header("Range"));
                } else if (s.getStatus() == 404 || s.getStatus() == 410) {
                    throw new CloudException(s.getStatus(), "Google Drive dropped the upload session");
                }
            }
        } finally {
            in.close();
        }
    }

    // "bytes=0-1234" is what Drive holds; no header means nothing yet
    static long committed(String range) {
        if (range == null) {
            return 0;
        }
        int dash = range.lastIndexOf('-');
        if (dash < 0) {
            return 0;
        }
        try {
            return Long.parseLong(range.substring(dash + 1).trim()) + 1;
        } catch (NumberFormatException e) {
            return 0;
        }
    }

    @Override
    public String loadToFile(String id, String ext) throws IOException {
        java.util.Map<String, Object> meta = json(call("GET", API + "/" + enc(id) + "?fields=id,mimeType,version",
                null, null));
        if (nativeType(str(meta, "mimeType")).length != 0) {
            return null;
        }
        String version = str(meta, "version");
        String target = cacheFile(id, version, ext);
        if (!com.codename1.io.FileSystemStorage.getInstance().exists(target)) {
            download(API + "/" + enc(id) + "?alt=media", true, target);
        }
        setRevision(id, version);
        return target;
    }

    /// A Drive folder as a relay for encrypted shared editing.
    ///
    /// #### Parameters
    ///
    /// - `folderId`: the folder's id
    ///
    /// #### Returns
    ///
    /// the folder
    @Override
    public IncrementalFolder folder(final String folderId) {
        return new IncrementalFolder() {
            // name to id, from the last listing, so put replaces rather than duplicates
            private final java.util.Map<String, String> ids = new java.util.HashMap<String, String>();
            // where Drive's change feed stood after the last update; null before the first
            private String token;

            @Override
            public void update(java.util.Map<String, Blob> view) throws IOException {
                if (token == null) {
                    // the token is taken before the listing, so a change made while the
                    // listing runs is reported again rather than lost
                    String start = str(json(call("GET", CHANGES + "/startPageToken", null, null)), "startPageToken");
                    List<Blob> all = list();
                    view.clear();
                    for (Blob b : all) {
                        view.put(b.getName(), b);
                    }
                    token = start;
                    return;
                }
                // the feed covers the whole drive the app can see; a change counts here
                // only while the file's parents name this folder. Applied into a copy,
                // so a failure part way leaves the view and the token as they were.
                java.util.Map<String, Blob> next = new java.util.HashMap<String, Blob>(view);
                String page = token;
                while (true) {
                    java.util.Map<String, Object> m = json(call("GET", CHANGES + "?pageToken=" + enc(page)
                            + "&pageSize=1000&fields=" + enc("nextPageToken,newStartPageToken,"
                            + "changes(fileId,removed,file(name,parents,trashed))"), null, null));
                    for (Object c : CloudProvider.list(m, "changes")) {
                        String id = str(c, "fileId");
                        if (id == null) {
                            continue;
                        }
                        removeId(next, id);
                        java.util.Map<String, Object> f = obj(c, "file");
                        if ("true".equals(str(c, "removed")) || f == null || "true".equals(str(f, "trashed"))
                                || !CloudProvider.list(f, "parents").contains(folderId)) {
                            continue;
                        }
                        String name = str(f, "name");
                        if (name != null) {
                            next.put(name, new Blob(id, name));
                            ids.put(name, id);
                        }
                    }
                    String more = str(m, "nextPageToken");
                    if (more == null) {
                        String fresh = str(m, "newStartPageToken");
                        token = fresh == null ? page : fresh;
                        break;
                    }
                    page = more;
                }
                view.clear();
                view.putAll(next);
            }

            private void removeId(java.util.Map<String, Blob> view, String id) {
                java.util.Iterator<Blob> it = view.values().iterator();
                while (it.hasNext()) {
                    Blob b = it.next();
                    if (id.equals(b.getId())) {
                        ids.remove(b.getName());
                        it.remove();
                    }
                }
            }

            @Override
            public List<Blob> list() throws IOException {
                List<Blob> out = new ArrayList<Blob>();
                String q = "'" + folderId + "' in parents and trashed=false";
                String page = null;
                do {
                    java.util.Map<String, Object> m = json(call("GET", API + "?q=" + enc(q) + "&pageSize=1000&fields="
                            + enc("nextPageToken,files(id,name)") + (page == null ? "" : "&pageToken=" + enc(page)),
                            null, null));
                    for (Object f : CloudProvider.list(m, "files")) {
                        String id = str(f, "id");
                        String name = str(f, "name");
                        if (id != null && name != null) {
                            ids.put(name, id);
                            out.add(new Blob(id, name));
                        }
                    }
                    page = str(m, "nextPageToken");
                } while (page != null);
                return out;
            }

            @Override
            public byte[] read(Blob blob) throws IOException {
                return call("GET", API + "/" + enc(blob.getId()) + "?alt=media", null, null);
            }

            @Override
            public void put(String name, byte[] data) throws IOException {
                String id = ids.get(name);
                if (id == null) {
                    // Drive allows two files of one name; ask before creating, so a
                    // replica's key or presence put before its first listing replaces
                    // rather than duplicates
                    String q = "name='" + StringUtil.replaceAll(StringUtil.replaceAll(name, "\\", "\\\\"), "'", "\\'")
                            + "' and '" + folderId + "' in parents and trashed=false";
                    for (Object f : CloudProvider.list(json(call("GET", API + "?q=" + enc(q) + "&fields="
                            + enc("files(id)"), null, null)), "files")) {
                        id = str(f, "id");
                    }
                }
                String type = "application/octet-stream";
                if (id != null) {
                    call("PATCH", UPLOAD + "/" + enc(id) + "?uploadType=media&fields=id", type, data);
                    return;
                }
                String meta = "{\"name\":\"" + jsonText(name) + "\",\"parents\":[\"" + jsonText(folderId) + "\"]}";
                String created = str(json(call("POST", UPLOAD + "?uploadType=multipart&fields=id",
                        "multipart/related; boundary=" + BOUNDARY, multipart(meta, type, data))), "id");
                if (created != null) {
                    ids.put(name, created);
                }
            }

            @Override
            public void delete(Blob blob) throws IOException {
                try {
                    call("DELETE", API + "/" + enc(blob.getId()), null, null);
                } catch (CloudException e) {
                    if (e.getStatus() != 404) {
                        throw e;
                    }
                }
                ids.remove(blob.getName());
            }
        };
    }

    @Override
    public List<FileEntry> listFolders(String parentId) throws IOException {
        String q = "mimeType='" + FOLDER + "' and '" + quote(parentId == null ? "root" : parentId)
                + "' in parents and trashed=false";
        List<FileEntry> out = new ArrayList<FileEntry>();
        String page = null;
        do {
            java.util.Map<String, Object> m = json(call("GET", API + "?q=" + enc(q) + "&orderBy=name&pageSize=1000"
                    + "&fields=" + enc("nextPageToken,files(id,name,modifiedTime)")
                    + (page == null ? "" : "&pageToken=" + enc(page)), null, null));
            for (Object f : list(m, "files")) {
                String id = str(f, "id");
                String name = str(f, "name");
                if (id != null && name != null) {
                    out.add(new FileEntry(id, name, time(str(f, "modifiedTime"))));
                }
            }
            page = str(m, "nextPageToken");
        } while (page != null);
        return out;
    }

    @Override
    public String createFolder(String parentId, String name) throws IOException {
        String meta = "{\"name\":\"" + jsonText(name) + "\",\"mimeType\":\"" + FOLDER + "\""
                + (parentId == null ? "" : ",\"parents\":[\"" + jsonText(parentId) + "\"]") + "}";
        String id = str(json(call("POST", API + "?fields=id", "application/json; charset=UTF-8",
                meta.getBytes("UTF-8"))), "id");
        if (id == null) {
            throw new IOException("Google Drive returned no folder id");
        }
        return id;
    }

    @Override
    public String saveInto(String folderId, String name, byte[] data) throws IOException {
        // the suite's own files carry its type, which is what list() finds them by
        String type = name.endsWith(EXTENSION) ? MIME : mime(name);
        String meta = "{\"name\":\"" + jsonText(name) + "\",\"mimeType\":\"" + type + "\",\"parents\":[\""
                + jsonText(folderId) + "\"]}";
        String id = str(json(call("POST", UPLOAD + "?uploadType=multipart&fields=id",
                "multipart/related; boundary=" + BOUNDARY, multipart(meta, type, data))), "id");
        if (id == null) {
            throw new IOException("Google Drive returned no file id");
        }
        return id;
    }

    @Override
    public void share(String id, String email) throws IOException {
        String body = "{\"type\":\"user\",\"role\":\"writer\",\"emailAddress\":\"" + jsonText(email) + "\"}";
        call("POST", API + "/" + enc(id) + "/permissions?sendNotificationEmail=true&fields=id",
                "application/json; charset=UTF-8", body.getBytes("UTF-8"));
    }

    @Override
    public int unshare(String id, String email) throws IOException {
        int removed = 0;
        String page = null;
        List<String> drop = new ArrayList<String>();
        do {
            java.util.Map<String, Object> m = json(call("GET", API + "/" + enc(id) + "/permissions?fields="
                    + enc("nextPageToken,permissions(id,emailAddress)")
                    + (page == null ? "" : "&pageToken=" + enc(page)), null, null));
            for (Object p : list(m, "permissions")) {
                String address = str(p, "emailAddress");
                if (address != null && address.equalsIgnoreCase(email) && str(p, "id") != null) {
                    drop.add(str(p, "id"));
                }
            }
            page = str(m, "nextPageToken");
        } while (page != null);
        for (String p : drop) {
            call("DELETE", API + "/" + enc(id) + "/permissions/" + enc(p), null, null);
            removed++;
        }
        return removed;
    }

    @Override
    public String account() throws IOException {
        String a = str(obj(json(call("GET", ABOUT + "?fields=" + enc("user(emailAddress)"), null, null)), "user"),
                "emailAddress");
        if (a == null) {
            throw new IOException("Google Drive named no account address");
        }
        return a;
    }

    // a value inside a single quoted Drive query string
    private static String quote(String s) {
        return StringUtil.replaceAll(StringUtil.replaceAll(s, "\\", "\\\\"), "'", "\\'");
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
