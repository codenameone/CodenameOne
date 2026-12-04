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
/// suite keeps its files in the app's own folder (`special/approot`), which the
/// `Files.ReadWrite.AppFolder` permission reaches without access to the rest of the
/// drive.
public final class OneDriveProvider extends CloudProvider {
    /// The OAuth scopes to ask for.
    public static final String SCOPE = "Files.ReadWrite.AppFolder offline_access";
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
        String url = DRIVE + "/special/approot/children?$select=id,name,lastModifiedDateTime&$top=999";
        while (url != null) {
            java.util.Map<String, Object> page = json(call("GET", url, null, null));
            for (Object f : list(page, "value")) {
                String name = str(f, "name");
                String id = str(f, "id");
                if (name != null && id != null && (name.endsWith(EXTENSION) || format(name) != null)) {
                    names.put(id, name);
                    out.add(new FileEntry(id, title(name), time(str(f, "lastModifiedDateTime"))).format(format(name)));
                }
            }
            url = str(page, "@odata.nextLink");
        }
        java.util.Collections.sort(out, new LocalStorageProvider.NewestFirst());
        return out;
    }

    @Override
    public byte[] load(String id) throws IOException {
        return call("GET", DRIVE + "/items/" + enc(id) + "/content", null, null);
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
        call("PUT", DRIVE + "/items/" + enc(id) + "/content", type, data);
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
        call("PUT", DRIVE + "/items/" + enc(id) + "/content", type, data);
        if (!safe.equals(names.get(id))) {
            // the title changed: the item follows it
            call("PATCH", DRIVE + "/items/" + enc(id), "application/json",
                    ("{\"name\":\"" + GoogleDriveProvider.jsonText(safe) + "\"}").getBytes("UTF-8"));
            names.put(id, safe);
        }
        return id;
    }

    @Override
    public void delete(String id) throws IOException {
        call("DELETE", DRIVE + "/items/" + enc(id), null, null);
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
