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
package com.codename1.cloud.supabase;

import com.codename1.cloud.CloudHttp;
import com.codename1.cloud.CloudHttpTransport;
import com.codename1.util.AsyncResource;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/// Supabase Storage: upload, download and remove objects in buckets, and
/// build public URLs for public buckets.
public class SupabaseStorage {
    private final Supabase supabase;

    SupabaseStorage(Supabase supabase) {
        this.supabase = supabase;
    }

    String objectUrl(String bucket, String path) {
        return supabase.getUrl() + "/storage/v1/object/" + CloudHttp.encodeComponent(bucket) + "/"
                + CloudHttp.encodePath(path);
    }

    /// Uploads an object.
    ///
    /// #### Parameters
    ///
    /// - `bucket`: the bucket
    ///
    /// - `path`: the object path inside the bucket, `folder/file.png`
    ///
    /// - `data`: the content
    ///
    /// - `contentType`: the MIME type
    ///
    /// - `upsert`: true to replace an existing object
    ///
    /// #### Returns
    ///
    /// the response, holding the object `Key`
    public AsyncResource<Map<String, Object>> upload(String bucket, String path, byte[] data, String contentType,
                                                     boolean upsert) {
        final AsyncResource<Map<String, Object>> out = new AsyncResource<Map<String, Object>>();
        Map<String, String> h = new HashMap<String, String>();
        h.put("Content-Type", contentType);
        h.put("x-upsert", upsert ? "true" : "false");
        supabase.send("POST", objectUrl(bucket, path), h, data, new CloudHttpTransport.Handler() {
            @Override
            public void onResponse(int status, byte[] body, Map<String, String> headers) {
                if (!CloudHttp.failed(out, status, body)) {
                    out.complete(CloudHttp.parseJson(body));
                }
            }
        });
        return out;
    }

    /// Downloads an object with the current user's credentials.
    ///
    /// #### Parameters
    ///
    /// - `bucket`: the bucket
    ///
    /// - `path`: the object path
    ///
    /// #### Returns
    ///
    /// the bytes
    public AsyncResource<byte[]> download(String bucket, String path) {
        final AsyncResource<byte[]> out = new AsyncResource<byte[]>();
        supabase.send("GET", objectUrl(bucket, path), null, null, new CloudHttpTransport.Handler() {
            @Override
            public void onResponse(int status, byte[] body, Map<String, String> headers) {
                if (!CloudHttp.failed(out, status, body)) {
                    out.complete(body);
                }
            }
        });
        return out;
    }

    /// Removes objects from a bucket.
    ///
    /// #### Parameters
    ///
    /// - `bucket`: the bucket
    ///
    /// - `paths`: the object paths
    ///
    /// #### Returns
    ///
    /// completes with true when the request succeeds
    public AsyncResource<Boolean> remove(String bucket, String... paths) {
        final AsyncResource<Boolean> out = new AsyncResource<Boolean>();
        List<Object> l = new ArrayList<Object>();
        for (int i = 0; i < paths.length; i++) {
            l.add(paths[i]);
        }
        Map<String, Object> body = new HashMap<String, Object>();
        body.put("prefixes", l);
        Map<String, String> h = new HashMap<String, String>();
        h.put("Content-Type", "application/json; charset=utf-8");
        supabase.send("DELETE", supabase.getUrl() + "/storage/v1/object/" + CloudHttp.encodeComponent(bucket), h,
                CloudHttp.toJson(body), new CloudHttpTransport.Handler() {
                    @Override
                    public void onResponse(int status, byte[] resp, Map<String, String> headers) {
                        if (!CloudHttp.failed(out, status, resp)) {
                            out.complete(Boolean.TRUE);
                        }
                    }
                });
        return out;
    }

    /// The URL of an object in a public bucket. It makes no request.
    ///
    /// #### Parameters
    ///
    /// - `bucket`: the bucket
    ///
    /// - `path`: the object path
    ///
    /// #### Returns
    ///
    /// the URL
    public String getPublicUrl(String bucket, String path) {
        return supabase.getUrl() + "/storage/v1/object/public/" + CloudHttp.encodeComponent(bucket) + "/"
                + CloudHttp.encodePath(path);
    }
}
