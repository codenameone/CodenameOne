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

import com.codename1.io.JSONParser;
import com.codename1.util.AsyncResource;
import com.codename1.util.SuccessCallback;

import java.io.IOException;
import java.io.InputStreamReader;
import java.io.ByteArrayInputStream;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/// A Cloud Firestore client over the REST API, in pure Java.
///
/// No native SDK, Gradle dependency or pod is involved. Requests carry the
/// Firebase ID token from a [TokenProvider], so Firestore security rules see
/// the signed-in user. Paths are relative to the database root: `cities` is a
/// collection and `cities/SF` a document.
///
/// ```java
/// Firestore db = new Firestore("my-project");
/// db.setTokenProvider(new FirebaseAuthTokenProvider());
/// Map<String, Object> city = new HashMap<String, Object>();
/// city.put("name", "San Francisco");
/// city.put("population", 870000);
/// db.set("cities/SF", city);
/// db.get("cities/SF").ready(new SuccessCallback<DocumentSnapshot>() {
///     public void onSucess(DocumentSnapshot doc) {
///         Log.p("Name: " + doc.get("name"));
///     }
/// });
/// ```
///
/// [#addSnapshotListener(String, SnapshotListener)] and
/// [#addSnapshotListener(Query, SnapshotListener)] deliver live updates.
public class Firestore {
    private final String projectId;
    private final String databaseId;
    private String baseUrl = "https://firestore.googleapis.com";
    private String apiKey;
    private TokenProvider tokenProvider;
    private FirestoreTransport transport;

    /// Creates a client for the `(default)` database.
    ///
    /// #### Parameters
    ///
    /// - `projectId`: the Firebase project ID
    public Firestore(String projectId) {
        this(projectId, "(default)");
    }

    /// Creates a client for a named database.
    ///
    /// #### Parameters
    ///
    /// - `projectId`: the Firebase project ID
    ///
    /// - `databaseId`: the database ID
    public Firestore(String projectId, String databaseId) {
        this.projectId = projectId;
        this.databaseId = databaseId;
    }

    /// Sets the token source. Without one, requests are unauthenticated and
    /// only reach data that security rules leave public.
    ///
    /// #### Parameters
    ///
    /// - `tokenProvider`: the token source, or null
    public void setTokenProvider(TokenProvider tokenProvider) {
        this.tokenProvider = tokenProvider;
    }

    /// Sets the Web API key, sent as the `key` parameter.
    ///
    /// #### Parameters
    ///
    /// - `apiKey`: the key, or null
    public void setApiKey(String apiKey) {
        this.apiKey = apiKey;
    }

    /// Points the client at another host, such as the local emulator
    /// (`http://10.0.2.2:8080`).
    ///
    /// #### Parameters
    ///
    /// - `baseUrl`: scheme, host and port without a trailing slash
    public void setBaseUrl(String baseUrl) {
        this.baseUrl = baseUrl;
    }

    /// #### Returns
    ///
    /// the scheme, host and port requests go to
    public String getBaseUrl() {
        return baseUrl;
    }

    /// Replaces the HTTP transport.
    ///
    /// #### Parameters
    ///
    /// - `transport`: the transport
    public void setTransport(FirestoreTransport transport) {
        this.transport = transport;
    }

    /// #### Returns
    ///
    /// the HTTP transport in use
    public FirestoreTransport getTransport() {
        if (transport == null) {
            transport = new ConnectionRequestTransport();
        }
        return transport;
    }

    /// #### Returns
    ///
    /// the API key, or null
    public String getApiKey() {
        return apiKey;
    }

    /// #### Returns
    ///
    /// the token provider, or null
    public TokenProvider getTokenProvider() {
        return tokenProvider;
    }

    /// #### Returns
    ///
    /// `projects/<project>/databases/<database>`
    public String getDatabaseName() {
        return "projects/" + projectId + "/databases/" + databaseId;
    }

    /// #### Returns
    ///
    /// `projects/<project>/databases/<database>/documents`
    public String getDocumentsRoot() {
        return getDatabaseName() + "/documents";
    }

    /// Reads one document. A missing document completes with a snapshot whose
    /// [DocumentSnapshot#exists()] is false.
    ///
    /// #### Parameters
    ///
    /// - `path`: the document path
    ///
    /// #### Returns
    ///
    /// the snapshot
    public AsyncResource<DocumentSnapshot> get(final String path) {
        final AsyncResource<DocumentSnapshot> out = new AsyncResource<DocumentSnapshot>();
        call("GET", docUrl(path, null), null, new Handler() {
            @Override
            void ok(int status, Map json) {
                out.complete(DocumentSnapshot.fromJson(json));
            }

            @Override
            boolean fail(int status, String body) {
                if (status == 404) {
                    out.complete(new DocumentSnapshot(getDocumentsRoot() + "/" + path, null, null, null));
                    return true;
                }
                out.error(new FirestoreException(status, body));
                return true;
            }
        });
        return out;
    }

    /// Lists the documents of a collection, one page.
    ///
    /// #### Parameters
    ///
    /// - `collectionPath`: the collection path
    ///
    /// - `pageSize`: the maximum number of documents, 0 for the server default
    ///
    /// #### Returns
    ///
    /// the documents
    public AsyncResource<List<DocumentSnapshot>> list(String collectionPath, int pageSize) {
        final AsyncResource<List<DocumentSnapshot>> out = new AsyncResource<List<DocumentSnapshot>>();
        String q = pageSize > 0 ? "pageSize=" + pageSize : null;
        call("GET", docUrl(collectionPath, q), null, new ErrHandler(out) {
            @Override
            void ok(int status, Map json) {
                List<DocumentSnapshot> l = new ArrayList<DocumentSnapshot>();
                Object docs = json.get("documents");
                if (docs instanceof List) {
                    Iterator it = ((List) docs).iterator();
                    while (it.hasNext()) {
                        Object d = it.next();
                        if (d instanceof Map) {
                            l.add(DocumentSnapshot.fromJson((Map) d));
                        }
                    }
                }
                out.complete(l);
            }
        });
        return out;
    }

    /// Creates a document with a server assigned ID.
    ///
    /// #### Parameters
    ///
    /// - `collectionPath`: the collection path
    ///
    /// - `data`: the fields
    ///
    /// #### Returns
    ///
    /// the created document
    public AsyncResource<DocumentSnapshot> add(String collectionPath, Map<String, Object> data) {
        AsyncResource<DocumentSnapshot> out = new AsyncResource<DocumentSnapshot>();
        call("POST", docUrl(collectionPath, null), documentBody(data), new DocHandler(out));
        return out;
    }

    /// Creates or replaces a document.
    ///
    /// #### Parameters
    ///
    /// - `path`: the document path
    ///
    /// - `data`: the full contents
    ///
    /// #### Returns
    ///
    /// the written document
    public AsyncResource<DocumentSnapshot> set(String path, Map<String, Object> data) {
        AsyncResource<DocumentSnapshot> out = new AsyncResource<DocumentSnapshot>();
        call("PATCH", docUrl(path, null), documentBody(data), new DocHandler(out));
        return out;
    }

    /// Changes only the given fields of an existing document. The request
    /// fails with 404 when the document does not exist.
    ///
    /// #### Parameters
    ///
    /// - `path`: the document path
    ///
    /// - `data`: the fields to change
    ///
    /// #### Returns
    ///
    /// the written document
    public AsyncResource<DocumentSnapshot> update(String path, Map<String, Object> data) {
        AsyncResource<DocumentSnapshot> out = new AsyncResource<DocumentSnapshot>();
        call("PATCH", docUrl(path, updateMaskQuery(data) + "&currentDocument.exists=true"),
                documentBody(data), new DocHandler(out));
        return out;
    }

    /// Deletes a document. Deleting a missing document succeeds.
    ///
    /// #### Parameters
    ///
    /// - `path`: the document path
    ///
    /// #### Returns
    ///
    /// true once deleted
    public AsyncResource<Boolean> delete(String path) {
        final AsyncResource<Boolean> out = new AsyncResource<Boolean>();
        call("DELETE", docUrl(path, null), null, new ErrHandler(out) {
            @Override
            void ok(int status, Map json) {
                out.complete(Boolean.TRUE);
            }
        });
        return out;
    }

    /// Runs a query over a top-level collection.
    ///
    /// #### Parameters
    ///
    /// - `query`: the query
    ///
    /// #### Returns
    ///
    /// the matching documents in query order
    public AsyncResource<List<DocumentSnapshot>> runQuery(Query query) {
        return runQuery(null, query);
    }

    /// Runs a query over a subcollection.
    ///
    /// #### Parameters
    ///
    /// - `parentPath`: the parent document path, such as `cities/SF`, or null for the root
    ///
    /// - `query`: the query
    ///
    /// #### Returns
    ///
    /// the matching documents in query order
    public AsyncResource<List<DocumentSnapshot>> runQuery(String parentPath, Query query) {
        final AsyncResource<List<DocumentSnapshot>> out = new AsyncResource<List<DocumentSnapshot>>();
        Map<String, Object> body = new LinkedHashMap<String, Object>();
        body.put("structuredQuery", query.toStructuredQuery());
        String url = resourceUrl(parentPath == null ? getDocumentsRoot()
                : getDocumentsRoot() + "/" + encodePath(parentPath), ":runQuery", null);
        call("POST", url, JSONParser.toJson(body), new ErrHandler(out) {
            @Override
            void ok(int status, Map json) {
                out.complete(parseRunQuery(json));
            }
        });
        return out;
    }

    /// Applies a batch of writes atomically.
    ///
    /// #### Parameters
    ///
    /// - `batch`: the writes
    ///
    /// #### Returns
    ///
    /// true once committed
    public AsyncResource<Boolean> commit(WriteBatch batch) {
        final AsyncResource<Boolean> out = new AsyncResource<Boolean>();
        Map<String, Object> body = new LinkedHashMap<String, Object>();
        body.put("writes", batch.toWrites(getDocumentsRoot()));
        call("POST", resourceUrl(getDatabaseName() + "/documents", ":commit", null),
                JSONParser.toJson(body), new ErrHandler(out) {
                    @Override
                    void ok(int status, Map json) {
                        out.complete(Boolean.TRUE);
                    }
                });
        return out;
    }

    /// Listens to one document. The first callback carries the current
    /// state and later ones every change.
    ///
    /// #### Parameters
    ///
    /// - `path`: the document path
    ///
    /// - `listener`: receives snapshots on the EDT
    ///
    /// #### Returns
    ///
    /// a handle that stops the listener
    public ListenerRegistration addSnapshotListener(String path, SnapshotListener listener) {
        ListenController c = new ListenController(this, path, null, listener);
        c.start();
        return c;
    }

    /// Listens to the results of a query over a top-level collection.
    ///
    /// #### Parameters
    ///
    /// - `query`: the query
    ///
    /// - `listener`: receives snapshots on the EDT
    ///
    /// #### Returns
    ///
    /// a handle that stops the listener
    public ListenerRegistration addSnapshotListener(Query query, SnapshotListener listener) {
        ListenController c = new ListenController(this, null, query, listener);
        c.start();
        return c;
    }

    // ---- internals -------------------------------------------------------

    static List<DocumentSnapshot> parseRunQuery(Map json) {
        List<DocumentSnapshot> l = new ArrayList<DocumentSnapshot>();
        Object root = json.get("root");
        if (root instanceof List) {
            Iterator it = ((List) root).iterator();
            while (it.hasNext()) {
                Object e = it.next();
                if (e instanceof Map) {
                    Object d = ((Map) e).get("document");
                    if (d instanceof Map) {
                        l.add(DocumentSnapshot.fromJson((Map) d));
                    }
                }
            }
        }
        return l;
    }

    String documentBody(Map<String, Object> data) {
        Map<String, Object> doc = new LinkedHashMap<String, Object>();
        doc.put("fields", FirestoreValues.encodeFields(data));
        return JSONParser.toJson(doc);
    }

    static String updateMaskQuery(Map<String, Object> data) {
        StringBuilder sb = new StringBuilder();
        Iterator<String> it = data.keySet().iterator();
        while (it.hasNext()) {
            if (sb.length() > 0) {
                sb.append('&');
            }
            sb.append("updateMask.fieldPaths=").append(encodeSegment(quoteFieldPath(it.next())));
        }
        return sb.toString();
    }

    /// Quotes a field name for use in a field path. Simple identifiers stay
    /// as they are; anything else is wrapped in backticks.
    ///
    /// #### Parameters
    ///
    /// - `name`: a single field name
    ///
    /// #### Returns
    ///
    /// the field path segment
    public static String quoteFieldPath(String name) {
        boolean simple = name.length() > 0;
        for (int i = 0; i < name.length() && simple; i++) {
            char c = name.charAt(i);
            boolean letter = (c >= 'a' && c <= 'z') || (c >= 'A' && c <= 'Z') || c == '_';
            simple = letter || (i > 0 && c >= '0' && c <= '9');
        }
        if (simple) {
            return name;
        }
        StringBuilder sb = new StringBuilder("`");
        for (int i = 0; i < name.length(); i++) {
            char c = name.charAt(i);
            if (c == '`' || c == '\\') {
                sb.append('\\');
            }
            sb.append(c);
        }
        return sb.append('`').toString();
    }

    String docUrl(String path, String query) {
        return resourceUrl(getDocumentsRoot() + "/" + encodePath(path), "", query);
    }

    String resourceUrl(String resource, String verb, String query) {
        StringBuilder sb = new StringBuilder(baseUrl).append("/v1/").append(resource).append(verb);
        char sep = '?';
        if (query != null && query.length() > 0) {
            sb.append(sep).append(query);
            sep = '&';
        }
        if (apiKey != null) {
            sb.append(sep).append("key=").append(encodeSegment(apiKey));
        }
        return sb.toString();
    }

    static String encodePath(String path) {
        StringBuilder sb = new StringBuilder();
        int start = 0;
        while (start <= path.length()) {
            int e = path.indexOf('/', start);
            if (e < 0) {
                e = path.length();
            }
            if (sb.length() > 0) {
                sb.append('/');
            }
            sb.append(encodeSegment(path.substring(start, e)));
            start = e + 1;
        }
        return sb.toString();
    }

    static String encodeSegment(String s) {
        byte[] b;
        try {
            b = s.getBytes("UTF-8");
        } catch (IOException ex) {
            b = s.getBytes();
        }
        StringBuilder sb = new StringBuilder(b.length);
        for (int i = 0; i < b.length; i++) {
            int c = b[i] & 0xff;
            if ((c >= 'a' && c <= 'z') || (c >= 'A' && c <= 'Z') || (c >= '0' && c <= '9')
                    || c == '-' || c == '_' || c == '.' || c == '~' || c == '(' || c == ')') {
                sb.append((char) c);
            } else {
                sb.append('%').append(Character.forDigit(c >> 4, 16)).append(Character.forDigit(c & 15, 16));
            }
        }
        return sb.toString();
    }

    static Map parseJson(String body) {
        if (body == null || body.trim().length() == 0) {
            return new HashMap();
        }
        try {
            JSONParser p = new JSONParser();
            p.setIncludeNullsInstance(true);
            p.setUseBooleanInstance(true);
            p.setUseLongsInstance(true);
            return p.parseJSON(new InputStreamReader(new ByteArrayInputStream(body.getBytes("UTF-8")), "UTF-8"));
        } catch (IOException ex) {
            return new HashMap();
        }
    }

    Map<String, String> headers(String token, boolean json) {
        Map<String, String> h = new LinkedHashMap<String, String>();
        if (json) {
            h.put("Content-Type", "application/json");
        }
        if (token != null) {
            h.put("Authorization", "Bearer " + token);
        }
        return h;
    }

    void call(String method, String url, String body, Handler h) {
        String token = tokenProvider == null ? null : tokenProvider.getIdToken();
        send(method, url, body, h, token, tokenProvider != null);
    }

    private void send(final String method, final String url, final String body, final Handler h,
                      String token, final boolean mayRetry) {
        getTransport().send(method, url, headers(token, body != null), body, new FirestoreTransport.ResponseHandler() {
            @Override
            public void onResponse(int status, String text, Map<String, String> respHeaders) {
                if ((status == 401 || status == 403) && mayRetry) {
                    tokenProvider.refreshIdToken().ready(new SuccessCallback<String>() {
                        @Override
                        public void onSucess(String t) {
                            send(method, url, body, h, t, false);
                        }
                    }).except(new SuccessCallback<Throwable>() {
                        @Override
                        public void onSucess(Throwable t) {
                            h.fail(401, String.valueOf(t));
                        }
                    });
                    return;
                }
                if (status >= 200 && status < 300) {
                    h.ok(status, parseJson(text));
                } else {
                    h.fail(status, text);
                }
            }
        });
    }

    abstract static class Handler {
        abstract void ok(int status, Map json);

        abstract boolean fail(int status, String body);
    }

    abstract static class ErrHandler extends Handler {
        private final AsyncResource<?> out;

        ErrHandler(AsyncResource<?> out) {
            this.out = out;
        }

        @Override
        boolean fail(int status, String body) {
            out.error(new FirestoreException(status, body));
            return true;
        }
    }

    static final class DocHandler extends ErrHandler {
        private final AsyncResource<DocumentSnapshot> out;

        DocHandler(AsyncResource<DocumentSnapshot> out) {
            super(out);
            this.out = out;
        }

        @Override
        void ok(int status, Map json) {
            out.complete(DocumentSnapshot.fromJson(json));
        }
    }
}
