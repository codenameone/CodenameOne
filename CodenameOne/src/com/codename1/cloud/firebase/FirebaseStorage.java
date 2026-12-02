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
package com.codename1.cloud.firebase;

import com.codename1.cloud.CloudHttp;
import com.codename1.cloud.CloudHttpException;
import com.codename1.cloud.CloudHttpTransport;
import com.codename1.cloud.ConnectionRequestHttpTransport;
import com.codename1.ui.CN;
import com.codename1.util.AsyncResource;
import com.codename1.util.SuccessCallback;

import java.util.HashMap;
import java.util.Map;

/// Cloud Storage for Firebase over its REST API, in pure Java.
///
/// Paths are object names inside the bucket, `avatars/42.png` for example.
/// Requests carry the ID token of the `TokenProvider`, so your storage
/// security rules apply. A 401 refreshes the token once and retries.
///
/// ```java
/// FirebaseStorage storage = new FirebaseStorage("my-project.appspot.com");
/// storage.setTokenProvider(new FirebaseAuthTokenProvider());
/// byte[] data = "hello".getBytes();
/// storage.upload("notes/hello.txt", data, "text/plain").ready(new SuccessCallback<Map<String, Object>>() {
///     public void onSucess(Map<String, Object> meta) {
///         Log.p("Uploaded " + meta.get("name"));
///     }
/// });
/// ```
public class FirebaseStorage {
    /// The chunk size of resumable uploads. Google requires a multiple of 256 KiB.
    public static final int DEFAULT_CHUNK_SIZE = 256 * 1024 * 4;

    private final String bucket;
    private String host = "https://firebasestorage.googleapis.com";
    private TokenProvider tokenProvider;
    private CloudHttpTransport transport = new ConnectionRequestHttpTransport();
    private int chunkSize = DEFAULT_CHUNK_SIZE;
    /// How many times a failed chunk is resumed before the upload fails.
    static final int MAX_CHUNK_RETRIES = 4;
    /// The first resume waits this long; each later one twice as long. Tests set 0.
    int retryDelayMillis = 1000;

    /// Receives the progress of an upload.
    public interface UploadProgress {
        /// Called on the EDT after each chunk. It runs from the transport's response
        /// handler, which the `CloudHttpTransport` contract calls on the EDT, so no
        /// further marshalling happens here.
        ///
        /// #### Parameters
        ///
        /// - `sent`: the bytes the server has accepted
        ///
        /// - `total`: the total size
        void onProgress(long sent, long total);
    }

    /// Creates a client for a bucket.
    ///
    /// #### Parameters
    ///
    /// - `bucket`: the bucket name, `my-project.appspot.com` or `my-project.firebasestorage.app`
    public FirebaseStorage(String bucket) {
        this.bucket = bucket;
    }

    /// Sets the source of ID tokens. Without one requests are anonymous.
    ///
    /// #### Parameters
    ///
    /// - `tokenProvider`: the token provider
    public void setTokenProvider(TokenProvider tokenProvider) {
        this.tokenProvider = tokenProvider;
    }

    /// Replaces the HTTP transport, for tests or a custom stack.
    ///
    /// #### Parameters
    ///
    /// - `transport`: the transport
    public void setTransport(CloudHttpTransport transport) {
        this.transport = transport;
    }

    /// Points the client at another host, such as the Storage emulator.
    ///
    /// #### Parameters
    ///
    /// - `host`: the scheme and host, `http://10.0.2.2:9199` for example
    public void setHost(String host) {
        this.host = host;
    }

    /// Sets the chunk size of resumable uploads. It is rounded down to a
    /// multiple of 256 KiB.
    ///
    /// #### Parameters
    ///
    /// - `chunkSize`: the chunk size in bytes
    public void setChunkSize(int chunkSize) {
        int unit = 256 * 1024;
        this.chunkSize = Math.max(unit, chunkSize / unit * unit);
    }

    String objectsUrl() {
        return host + "/v0/b/" + CloudHttp.encodeComponent(bucket) + "/o";
    }

    String objectUrl(String path) {
        return objectsUrl() + "/" + CloudHttp.encodeComponent(path);
    }

    /// Uploads an object in a single request. Use `uploadResumable` for large data.
    ///
    /// #### Parameters
    ///
    /// - `path`: the object name
    ///
    /// - `data`: the content
    ///
    /// - `contentType`: the MIME type
    ///
    /// #### Returns
    ///
    /// the object metadata the server returns
    public AsyncResource<Map<String, Object>> upload(String path, byte[] data, String contentType) {
        AsyncResource<Map<String, Object>> out = new AsyncResource<Map<String, Object>>();
        Map<String, String> h = new HashMap<String, String>();
        h.put("Content-Type", contentType);
        call("POST", objectsUrl() + "?uploadType=media&name=" + CloudHttp.encodeComponent(path), h, data,
                new MetaHandler(out), true);
        return out;
    }

    /// Uploads an object with the resumable protocol, one chunk per request,
    /// and reports progress after each chunk.
    ///
    /// A chunk that fails with a network error or a 5xx status is resumed: the
    /// client asks the server how much it has received
    /// (`X-Goog-Upload-Command: query`) and continues from there, up to four
    /// times per chunk with a doubling delay. An upload the server reports as
    /// cancelled fails.
    ///
    /// #### Parameters
    ///
    /// - `path`: the object name
    ///
    /// - `data`: the content
    ///
    /// - `contentType`: the MIME type
    ///
    /// - `progress`: receives progress, may be null
    ///
    /// #### Returns
    ///
    /// the object metadata the server returns after the last chunk
    public AsyncResource<Map<String, Object>> uploadResumable(String path, byte[] data, String contentType,
                                                             UploadProgress progress) {
        AsyncResource<Map<String, Object>> out = new AsyncResource<Map<String, Object>>();
        Map<String, String> h = new HashMap<String, String>();
        h.put("Content-Type", "application/json; charset=utf-8");
        h.put("X-Goog-Upload-Protocol", "resumable");
        h.put("X-Goog-Upload-Command", "start");
        h.put("X-Goog-Upload-Header-Content-Length", String.valueOf(data.length));
        h.put("X-Goog-Upload-Header-Content-Type", contentType);
        Map<String, Object> meta = new HashMap<String, Object>();
        meta.put("name", path);
        meta.put("contentType", contentType);
        call("POST", objectsUrl() + "?name=" + CloudHttp.encodeComponent(path), h, CloudHttp.toJson(meta),
                new ResumableStart(this, out, data, progress), true);
        return out;
    }

    void sendChunk(String uploadUrl, byte[] data, int offset, AsyncResource<Map<String, Object>> out,
                   UploadProgress progress) {
        sendChunk(uploadUrl, data, offset, out, progress, 0);
    }

    void sendChunk(String uploadUrl, byte[] data, int offset, AsyncResource<Map<String, Object>> out,
                   UploadProgress progress, int attempt) {
        int len = Math.min(chunkSize, data.length - offset);
        boolean last = offset + len >= data.length;
        byte[] chunk = new byte[len];
        System.arraycopy(data, offset, chunk, 0, len);
        Map<String, String> h = new HashMap<String, String>();
        h.put("X-Goog-Upload-Command", last ? "upload, finalize" : "upload");
        h.put("X-Goog-Upload-Offset", String.valueOf(offset));
        call("POST", uploadUrl, h, chunk,
                new ChunkHandler(this, uploadUrl, data, offset + len, last, out, progress, attempt), true);
    }

    /// Asks the server how much of the upload it has, after `delay`, and resumes.
    void queryUpload(final String uploadUrl, final byte[] data, final AsyncResource<Map<String, Object>> out,
                     final UploadProgress progress, final int attempt) {
        Runnable r = new Runnable() {
            @Override
            public void run() {
                Map<String, String> h = new HashMap<String, String>();
                h.put("X-Goog-Upload-Command", "query");
                call("POST", uploadUrl, h, new byte[0],
                        new QueryHandler(FirebaseStorage.this, uploadUrl, data, out, progress, attempt), true);
            }
        };
        int delay = retryDelayMillis << (attempt - 1);
        if (delay <= 0) {
            r.run();
        } else {
            CN.setTimeout(delay, r);
        }
    }

    static boolean retriable(int status) {
        return status == 0 || status >= 500;
    }

    static boolean cancelled(Map<String, String> headers) {
        String st = headers == null ? null : headers.get("x-goog-upload-status");
        return st != null && st.equalsIgnoreCase("cancelled");
    }

    /// Downloads the content of an object.
    ///
    /// #### Parameters
    ///
    /// - `path`: the object name
    ///
    /// #### Returns
    ///
    /// the bytes
    public AsyncResource<byte[]> download(String path) {
        AsyncResource<byte[]> out = new AsyncResource<byte[]>();
        call("GET", objectUrl(path) + "?alt=media", null, null, new BytesHandler(out), true);
        return out;
    }

    /// Deletes an object.
    ///
    /// #### Parameters
    ///
    /// - `path`: the object name
    ///
    /// #### Returns
    ///
    /// completes with true when the object is gone
    public AsyncResource<Boolean> delete(String path) {
        AsyncResource<Boolean> out = new AsyncResource<Boolean>();
        call("DELETE", objectUrl(path), null, null, new DoneHandler(out), true);
        return out;
    }

    /// Reads the metadata of an object: `name`, `size`, `contentType`,
    /// `updated`, `metadata` and the download tokens.
    ///
    /// #### Parameters
    ///
    /// - `path`: the object name
    ///
    /// #### Returns
    ///
    /// the metadata
    public AsyncResource<Map<String, Object>> getMetadata(String path) {
        AsyncResource<Map<String, Object>> out = new AsyncResource<Map<String, Object>>();
        call("GET", objectUrl(path), null, null, new MetaHandler(out), true);
        return out;
    }

    /// Changes metadata fields of an object, `contentType` or `metadata` for example.
    ///
    /// #### Parameters
    ///
    /// - `path`: the object name
    ///
    /// - `fields`: the fields to change
    ///
    /// #### Returns
    ///
    /// the updated metadata
    public AsyncResource<Map<String, Object>> updateMetadata(String path, Map<String, Object> fields) {
        AsyncResource<Map<String, Object>> out = new AsyncResource<Map<String, Object>>();
        Map<String, String> h = new HashMap<String, String>();
        h.put("Content-Type", "application/json; charset=utf-8");
        call("PATCH", objectUrl(path), h, CloudHttp.toJson(fields), new MetaHandler(out), true);
        return out;
    }

    /// Builds a long-lived download URL from the object's download token.
    /// Anyone with the URL can read the object.
    ///
    /// #### Parameters
    ///
    /// - `path`: the object name
    ///
    /// #### Returns
    ///
    /// the URL; fails when the object has no download token
    public AsyncResource<String> getDownloadUrl(final String path) {
        final AsyncResource<String> out = new AsyncResource<String>();
        getMetadata(path).ready(new UrlFromMeta(this, path, out)).except(new Forward(out));
        return out;
    }

    String downloadUrl(String path, Map<String, Object> meta) {
        String tokens = CloudHttp.str(meta, "downloadTokens");
        if (tokens == null || tokens.length() == 0) {
            return null;
        }
        int comma = tokens.indexOf(',');
        String token = comma < 0 ? tokens : tokens.substring(0, comma);
        return objectUrl(path) + "?alt=media&token=" + CloudHttp.encodeComponent(token);
    }

    void call(final String method, final String url, final Map<String, String> headers, final byte[] body,
              final CloudHttpTransport.Handler handler, boolean retry) {
        Map<String, String> h = headers == null ? new HashMap<String, String>() : new HashMap<String, String>(headers);
        String token = tokenProvider == null ? null : tokenProvider.getIdToken();
        if (token != null) {
            h.put("Authorization", "Firebase " + token);
        }
        if (retry && tokenProvider != null) {
            transport.send(method, url, h, body, new RetryOn401(this, method, url, headers, body, handler));
        } else {
            transport.send(method, url, h, body, handler);
        }
    }

    TokenProvider getTokenProvider() {
        return tokenProvider;
    }

    private static final class RetryOn401 implements CloudHttpTransport.Handler {
        private final FirebaseStorage s;
        private final String method;
        private final String url;
        private final Map<String, String> headers;
        private final byte[] body;
        private final CloudHttpTransport.Handler handler;

        RetryOn401(FirebaseStorage s, String method, String url, Map<String, String> headers, byte[] body,
                   CloudHttpTransport.Handler handler) {
            this.s = s;
            this.method = method;
            this.url = url;
            this.headers = headers;
            this.body = body;
            this.handler = handler;
        }

        @Override
        public void onResponse(final int status, final byte[] resp, final Map<String, String> h) {
            if (status != 401) {
                handler.onResponse(status, resp, h);
                return;
            }
            s.getTokenProvider().refreshIdToken().ready(new SuccessCallback<String>() {
                @Override
                public void onSucess(String t) {
                    s.call(method, url, headers, body, handler, false);
                }
            }).except(new SuccessCallback<Throwable>() {
                @Override
                public void onSucess(Throwable t) {
                    handler.onResponse(status, resp, h);
                }
            });
        }
    }

    private static final class MetaHandler implements CloudHttpTransport.Handler {
        private final AsyncResource<Map<String, Object>> out;

        MetaHandler(AsyncResource<Map<String, Object>> out) {
            this.out = out;
        }

        @Override
        public void onResponse(int status, byte[] body, Map<String, String> headers) {
            if (!CloudHttp.failed(out, status, body)) {
                out.complete(CloudHttp.parseJson(body));
            }
        }
    }

    private static final class BytesHandler implements CloudHttpTransport.Handler {
        private final AsyncResource<byte[]> out;

        BytesHandler(AsyncResource<byte[]> out) {
            this.out = out;
        }

        @Override
        public void onResponse(int status, byte[] body, Map<String, String> headers) {
            if (!CloudHttp.failed(out, status, body)) {
                out.complete(body);
            }
        }
    }

    private static final class DoneHandler implements CloudHttpTransport.Handler {
        private final AsyncResource<Boolean> out;

        DoneHandler(AsyncResource<Boolean> out) {
            this.out = out;
        }

        @Override
        public void onResponse(int status, byte[] body, Map<String, String> headers) {
            if (!CloudHttp.failed(out, status, body)) {
                out.complete(Boolean.TRUE);
            }
        }
    }

    private static final class ResumableStart implements CloudHttpTransport.Handler {
        private final FirebaseStorage s;
        private final AsyncResource<Map<String, Object>> out;
        private final byte[] data;
        private final UploadProgress progress;

        ResumableStart(FirebaseStorage s, AsyncResource<Map<String, Object>> out, byte[] data,
                       UploadProgress progress) {
            this.s = s;
            this.out = out;
            this.data = data;
            this.progress = progress;
        }

        @Override
        public void onResponse(int status, byte[] body, Map<String, String> headers) {
            if (CloudHttp.failed(out, status, body)) {
                return;
            }
            String uploadUrl = headers == null ? null : headers.get("x-goog-upload-url");
            if (uploadUrl == null) {
                out.error(new CloudHttpException(status, "Missing X-Goog-Upload-URL"));
                return;
            }
            s.sendChunk(uploadUrl, data, 0, out, progress);
        }
    }

    private static final class ChunkHandler implements CloudHttpTransport.Handler {
        private final FirebaseStorage s;
        private final String uploadUrl;
        private final byte[] data;
        private final int next;
        private final boolean last;
        private final AsyncResource<Map<String, Object>> out;
        private final UploadProgress progress;
        private final int attempt;

        ChunkHandler(FirebaseStorage s, String uploadUrl, byte[] data, int next, boolean last,
                     AsyncResource<Map<String, Object>> out, UploadProgress progress, int attempt) {
            this.s = s;
            this.uploadUrl = uploadUrl;
            this.data = data;
            this.next = next;
            this.last = last;
            this.out = out;
            this.progress = progress;
            this.attempt = attempt;
        }

        @Override
        public void onResponse(int status, byte[] body, Map<String, String> headers) {
            if (retriable(status) && attempt < MAX_CHUNK_RETRIES) {
                s.queryUpload(uploadUrl, data, out, progress, attempt + 1);
                return;
            }
            if (CloudHttp.failed(out, status, body)) {
                return;
            }
            if (cancelled(headers)) {
                out.error(new CloudHttpException(status, "Upload cancelled by the server"));
                return;
            }
            if (progress != null) {
                progress.onProgress(next, data.length);
            }
            if (last) {
                out.complete(CloudHttp.parseJson(body));
            } else {
                s.sendChunk(uploadUrl, data, next, out, progress);
            }
        }
    }

    /// Answers an `X-Goog-Upload-Command: query`: finishes, fails or resumes
    /// from the size the server reports.
    private static final class QueryHandler implements CloudHttpTransport.Handler {
        private final FirebaseStorage s;
        private final String uploadUrl;
        private final byte[] data;
        private final AsyncResource<Map<String, Object>> out;
        private final UploadProgress progress;
        private final int attempt;

        QueryHandler(FirebaseStorage s, String uploadUrl, byte[] data, AsyncResource<Map<String, Object>> out,
                     UploadProgress progress, int attempt) {
            this.s = s;
            this.uploadUrl = uploadUrl;
            this.data = data;
            this.out = out;
            this.progress = progress;
            this.attempt = attempt;
        }

        @Override
        public void onResponse(int status, byte[] body, Map<String, String> headers) {
            if (retriable(status) && attempt < MAX_CHUNK_RETRIES) {
                s.queryUpload(uploadUrl, data, out, progress, attempt + 1);
                return;
            }
            if (CloudHttp.failed(out, status, body)) {
                return;
            }
            String st = headers == null ? null : headers.get("x-goog-upload-status");
            if (st != null && st.equalsIgnoreCase("final")) {
                if (progress != null) {
                    progress.onProgress(data.length, data.length);
                }
                out.complete(CloudHttp.parseJson(body));
                return;
            }
            if (cancelled(headers) || st == null || !st.equalsIgnoreCase("active")) {
                out.error(new CloudHttpException(status, "Upload cannot be resumed, status " + st));
                return;
            }
            long received;
            String rv = headers.get("x-goog-upload-size-received");
            if (rv == null) {
                out.error(new CloudHttpException(status, "Missing X-Goog-Upload-Size-Received"));
                return;
            }
            try {
                received = Long.parseLong(rv.trim());
            } catch (NumberFormatException e) {
                out.error(new CloudHttpException(status, "Missing X-Goog-Upload-Size-Received"));
                return;
            }
            if (received < 0 || received > data.length) {
                out.error(new CloudHttpException(status, "Bad X-Goog-Upload-Size-Received " + received));
                return;
            }
            // The resumed chunk keeps this attempt count, so retries stay bounded.
            s.sendChunk(uploadUrl, data, (int) received, out, progress, attempt);
        }
    }

    private static final class UrlFromMeta implements SuccessCallback<Map<String, Object>> {
        private final FirebaseStorage s;
        private final String path;
        private final AsyncResource<String> out;

        UrlFromMeta(FirebaseStorage s, String path, AsyncResource<String> out) {
            this.s = s;
            this.path = path;
            this.out = out;
        }

        @Override
        public void onSucess(Map<String, Object> meta) {
            String url = s.downloadUrl(path, meta);
            if (url == null) {
                out.error(new CloudHttpException(404, "No download token for " + path));
            } else {
                out.complete(url);
            }
        }
    }

    static final class Forward implements SuccessCallback<Throwable> {
        private final AsyncResource<?> out;

        Forward(AsyncResource<?> out) {
            this.out = out;
        }

        @Override
        public void onSucess(Throwable t) {
            out.error(t);
        }
    }
}
