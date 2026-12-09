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

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;

/// Files in the user's OneDrive or SharePoint library, through Microsoft Graph. The
/// suite keeps its own files in the app folder (`special/approot`) and also lists the
/// Office files the user recently worked on anywhere, which needs `Files.ReadWrite.All`
/// (user consent, no admin approval).
public final class OneDriveProvider extends CloudProvider {
    /// The OAuth scopes to ask for.
    public static final String SCOPE = "Files.ReadWrite.All offline_access";
    private static final String DRIVE = "https://graph.microsoft.com/v1.0/me/drive";
    // the name each listed or written item has, so a save renames only when the title changed
    private final java.util.Map<String, String> names = new java.util.HashMap<String, String>();

    /// A provider.
    ///
    /// #### Parameters
    ///
    /// - `http`: the network
    /// - `tokens`: the Microsoft access token
    public OneDriveProvider(Http http, TokenSource tokens) {
        super(http, tokens);
    }

    @Override
    public String getName() {
        return "OneDrive";
    }

    @Override
    public List<FileEntry> list() throws IOException {
        List<FileEntry> out = new ArrayList<FileEntry>();
        java.util.Set<String> listed = new java.util.HashSet<String>();
        String url = DRIVE + "/special/approot/children?$select=id,name,lastModifiedDateTime&$top=999";
        while (url != null) {
            java.util.Map<String, Object> page = json(call("GET", url, null, null));
            for (Object f : list(page, "value")) {
                String name = str(f, "name");
                String id = str(f, "id");
                if (name != null && id != null && (name.endsWith(EXTENSION) || format(name) != null)) {
                    names.put(id, name);
                    listed.add(id);
                    out.add(new FileEntry(id, title(name), time(str(f, "lastModifiedDateTime"))).format(format(name)));
                }
            }
            url = str(page, "@odata.nextLink");
        }
        // Office files the user worked on anywhere: their OneDrive, files shared with
        // them and SharePoint libraries. A shared item lives in another drive, so its id
        // here is "driveId|itemId".
        byte[] recent;
        try {
            recent = call("GET", ROOT + "/me/drive/recent?$top=200", null, null);
        } catch (CloudException e) {
            if (e.getStatus() != 401 && e.getStatus() != 403) {
                throw e;
            }
            // a token granted before the wider scope reaches the app folder only; the
            // user sees the rest after signing in again
            recent = "{}".getBytes("UTF-8");
        }
        for (Object f : list(json(recent), "value")) {
            Object remote = f instanceof java.util.Map ? ((java.util.Map<?, ?>) f).get("remoteItem") : null;
            String name = str(f, "name");
            String id = str(f, "id");
            if (remote != null) {
                Object parent = ((java.util.Map<?, ?>) remote).get("parentReference");
                String driveId = str(parent, "driveId");
                id = driveId == null ? str(remote, "id") : driveId + "|" + str(remote, "id");
            }
            if (name != null && id != null && format(name) != null && listed.add(id)) {
                names.put(id, name);
                out.add(new FileEntry(id, title(name), time(str(f, "lastModifiedDateTime"))).format(format(name)));
            }
        }
        java.util.Collections.sort(out, new LocalStorageProvider.NewestFirst());
        return out;
    }

    private static final String ROOT = "https://graph.microsoft.com/v1.0";

    // the Graph path of an item, in this user's drive or, for "driveId|itemId", in
    // another drive (a shared file, a SharePoint library)
    private static String item(String id) {
        int bar = id.indexOf('|');
        if (bar > 0) {
            return ROOT + "/drives/" + enc(id.substring(0, bar)) + "/items/" + enc(id.substring(bar + 1));
        }
        return DRIVE + "/items/" + enc(id);
    }

    // If-Match with the eTag the file was loaded at; Graph answers 412 when it moved on
    private java.util.Map<String, String> ifMatch(String id) {
        String etag = getRevision(id);
        if (etag == null) {
            return null;
        }
        java.util.Map<String, String> h = new java.util.HashMap<String, String>();
        h.put("If-Match", etag);
        return h;
    }

    private String putContent(String id, String type, byte[] data) throws IOException {
        byte[] reply = call("PUT", item(id) + "/content", type, data, ifMatch(id));
        setRevision(id, str(json(reply), "eTag"));
        return id;
    }

    /// A folder (by item id) as a relay for encrypted shared editing.
    ///
    /// #### Parameters
    ///
    /// - `folderId`: the folder's item id, "driveId|itemId" for a shared folder
    ///
    /// #### Returns
    ///
    /// the folder
    @Override
    public IncrementalFolder folder(final String folderId) {
        return new IncrementalFolder() {
            // the deltaLink Graph handed back last time; null before the first update
            private String delta;
            // Graph answers /delta on a folder other than the root only on personal
            // OneDrive; a work or school drive refuses it, and a joiner cannot read the
            // owner's root feed, so such a folder is listed whole on each update instead
            private boolean listed;

            @Override
            public void update(java.util.Map<String, Blob> view) throws IOException {
                if (listed) {
                    fill(view, list());
                    return;
                }
                String url = delta == null ? item(folderId) + "/delta?$select=id,name,folder,deleted" : delta;
                java.util.Map<String, Blob> next = new java.util.HashMap<String, Blob>();
                if (delta != null) {
                    next.putAll(view);
                }
                int bar = folderId.indexOf('|');
                String self = bar > 0 ? folderId.substring(bar + 1) : folderId;
                String prefix = bar > 0 ? folderId.substring(0, bar + 1) : "";
                while (true) {
                    java.util.Map<String, Object> page;
                    try {
                        page = json(call("GET", url, null, null));
                    } catch (CloudException e) {
                        if (delta == null && e.getStatus() >= 400 && e.getStatus() < 500 && e.getStatus() != 401) {
                            listed = true;
                            fill(view, list());
                            return;
                        }
                        throw e;
                    }
                    for (Object f : CloudProvider.list(page, "value")) {
                        String id = str(f, "id");
                        if (id == null || id.equals(self) || obj(f, "folder") != null) {
                            continue;
                        }
                        String full = prefix + id;
                        java.util.Iterator<Blob> it = next.values().iterator();
                        while (it.hasNext()) {
                            if (full.equals(it.next().getId())) {
                                it.remove();
                            }
                        }
                        String name = str(f, "name");
                        if (obj(f, "deleted") == null && name != null) {
                            next.put(name, new Blob(full, name));
                        }
                    }
                    String more = str(page, "@odata.nextLink");
                    if (more == null) {
                        String link = str(page, "@odata.deltaLink");
                        if (link != null) {
                            delta = link;
                        }
                        break;
                    }
                    url = more;
                }
                fill(view, new ArrayList<Blob>(next.values()));
            }

            private void fill(java.util.Map<String, Blob> view, List<Blob> all) {
                view.clear();
                for (Blob b : all) {
                    view.put(b.getName(), b);
                }
            }

            @Override
            public List<Blob> list() throws IOException {
                List<Blob> out = new ArrayList<Blob>();
                String url = item(folderId) + "/children?$select=id,name&$top=999";
                while (url != null) {
                    java.util.Map<String, Object> page = json(call("GET", url, null, null));
                    for (Object f : CloudProvider.list(page, "value")) {
                        String id = str(f, "id");
                        String name = str(f, "name");
                        if (id != null && name != null) {
                            int bar = folderId.indexOf('|');
                            out.add(new Blob(bar > 0 ? folderId.substring(0, bar) + "|" + id : id, name));
                        }
                    }
                    url = str(page, "@odata.nextLink");
                }
                return out;
            }

            @Override
            public byte[] read(Blob blob) throws IOException {
                return call("GET", item(blob.getId()) + "/content", null, null);
            }

            @Override
            public void put(String name, byte[] data) throws IOException {
                // the path form creates or replaces by name in one request
                call("PUT", item(folderId) + ":/" + enc(name) + ":/content", "application/octet-stream", data);
            }

            @Override
            public void delete(Blob blob) throws IOException {
                try {
                    call("DELETE", item(blob.getId()), null, null);
                } catch (CloudException e) {
                    if (e.getStatus() != 404) {
                        throw e;
                    }
                }
            }
        };
    }

    /// Loads a file and keeps its eTag, which the next save sends as `If-Match`.
    // the drive id a reply's item lives in, prefixed to its id the way item() reads
    // it, so the id still opens the item for someone it is shared with
    private static String fullId(java.util.Map<String, Object> reply) throws IOException {
        String id = str(reply, "id");
        if (id == null) {
            throw new IOException("OneDrive returned no item id");
        }
        String drive = str(obj(reply, "parentReference"), "driveId");
        return drive == null ? id : drive + "|" + id;
    }

    private static String parent(String parentId) {
        return parentId == null ? DRIVE + "/root" : item(parentId);
    }

    @Override
    public List<FileEntry> listFolders(String parentId) throws IOException {
        List<FileEntry> out = new ArrayList<FileEntry>();
        String url = parent(parentId) + "/children?$select=id,name,folder,lastModifiedDateTime,parentReference&$top=999";
        while (url != null) {
            java.util.Map<String, Object> page = json(call("GET", url, null, null));
            for (Object f : list(page, "value")) {
                if (f instanceof java.util.Map && obj(f, "folder") != null && str(f, "name") != null) {
                    @SuppressWarnings("unchecked")
                    java.util.Map<String, Object> m = (java.util.Map<String, Object>) f;
                    out.add(new FileEntry(fullId(m), str(f, "name"), time(str(f, "lastModifiedDateTime"))));
                }
            }
            url = str(page, "@odata.nextLink");
        }
        return out;
    }

    @Override
    public String createFolder(String parentId, String name) throws IOException {
        String body = "{\"name\":\"" + GoogleDriveProvider.jsonText(name)
                + "\",\"folder\":{},\"@microsoft.graph.conflictBehavior\":\"rename\"}";
        return fullId(json(call("POST", parent(parentId) + "/children", "application/json",
                body.getBytes("UTF-8"))));
    }

    @Override
    public String saveInto(String folderId, String name, byte[] data) throws IOException {
        return fullId(json(call("PUT", item(folderId) + ":/" + enc(safeName(name)) + ":/content", mime(name), data)));
    }

    @Override
    public void share(String id, String email) throws IOException {
        String body = "{\"recipients\":[{\"email\":\"" + GoogleDriveProvider.jsonText(email)
                + "\"}],\"requireSignIn\":true,\"sendInvitation\":true,\"roles\":[\"write\"]}";
        call("POST", item(id) + "/invite", "application/json", body.getBytes("UTF-8"));
    }

    @Override
    public int unshare(String id, String email) throws IOException {
        List<String> drop = new ArrayList<String>();
        String url = item(id) + "/permissions";
        while (url != null) {
            java.util.Map<String, Object> page = json(call("GET", url, null, null));
            for (Object p : list(page, "value")) {
                // an accepted invitation names the person under grantedToV2 (grantedTo on
                // older drives), a pending one under invitation
                String[] seen = {str(obj(obj(p, "grantedToV2"), "user"), "email"),
                    str(obj(obj(p, "grantedTo"), "user"), "email"), str(obj(p, "invitation"), "email")};
                for (String address : seen) {
                    if (address != null && address.equalsIgnoreCase(email) && str(p, "id") != null) {
                        drop.add(str(p, "id"));
                        break;
                    }
                }
            }
            url = str(page, "@odata.nextLink");
        }
        for (String p : drop) {
            call("DELETE", item(id) + "/permissions/" + enc(p), null, null);
        }
        return drop.size();
    }

    @Override
    public String account() throws IOException {
        java.util.Map<String, Object> me = json(call("GET", ROOT + "/me?$select=mail,userPrincipalName", null, null));
        String a = str(me, "mail");
        if (a == null) {
            a = str(me, "userPrincipalName");
        }
        if (a == null) {
            throw new IOException("OneDrive named no account address");
        }
        return a;
    }

    @Override
    public byte[] load(String id) throws IOException {
        setRevision(id, str(json(call("GET", item(id) + "?$select=id,eTag", null, null)), "eTag"));
        return call("GET", item(id) + "/content", null, null);
    }

    @Override
    public String save(String id, String title, byte[] data) throws IOException {
        String type = "application/octet-stream";
        if (id == null) {
            // a simple upload; Graph caps it at 250 MB, far beyond any suite file
            byte[] b = call("PUT", DRIVE + "/special/approot:/" + enc(safeName(title) + EXTENSION)
                    + ":/content?@microsoft.graph.conflictBehavior=rename", type, data);
            String created = str(json(b), "id");
            if (created == null) {
                throw new IOException("OneDrive returned no item id");
            }
            return created;
        }
        putContent(id, type, data);
        return id;
    }

    @Override
    public String saveAs(String id, String name, byte[] data) throws IOException {
        String type = mime(name);
        String safe = safeName(name);
        if (id == null) {
            byte[] b = call("PUT", DRIVE + "/special/approot:/" + enc(safe)
                    + ":/content?@microsoft.graph.conflictBehavior=rename", type, data);
            String created = str(json(b), "id");
            if (created == null) {
                throw new IOException("OneDrive returned no item id");
            }
            names.put(created, safe);
            return created;
        }
        putContent(id, type, data);
        if (!safe.equals(names.get(id))) {
            // the title changed: the item follows it
            byte[] renamed = call("PATCH", item(id), "application/json",
                    ("{\"name\":\"" + GoogleDriveProvider.jsonText(safe) + "\"}").getBytes("UTF-8"));
            names.put(id, safe);
            setRevision(id, str(json(renamed), "eTag"));
        }
        return id;
    }

    @Override
    public void delete(String id) throws IOException {
        call("DELETE", item(id), null, null);
        com.codenameone.office.search.LocalSearch.get().remove(id);
    }

    /// OneDrive refuses these characters in a name; they become `_`.
    static String safeName(String title) {
        StringBuilder b = new StringBuilder(title.length());
        for (int i = 0; i < title.length(); i++) {
            char c = title.charAt(i);
            b.append("\"*:<>?/\\|#%".indexOf(c) >= 0 || c < 0x20 ? '_' : c);
        }
        return b.length() == 0 ? "Untitled" : b.toString();
    }
}
