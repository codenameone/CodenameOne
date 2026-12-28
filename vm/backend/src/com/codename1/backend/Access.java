/*
 * Copyright (c) 2012, Codename One and/or its affiliates. All rights reserved.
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
package com.codename1.backend;

import com.codename1.backend.orm.EntityManager;
import com.codename1.impl.backend.BackendAccess;
import com.codename1.impl.backend.BackendApplication;
import com.codename1.impl.backend.mcp.McpServer;
import com.codename1.impl.backend.mcp.McpTool;
import java.io.IOException;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/// The one implementation of [BackendAccess]: this package's internals, for the
/// generated code and the runtime's classes in other packages. Installed by
/// [Backend]'s static initializer; see BackendAccess for why it exists.
final class Access extends BackendAccess {
    @Override
    public void application(Backend.Builder builder, BackendApplication application) {
        builder.application(application);
    }

    @Override
    public void mcp(Backend.Builder builder, McpServer.Extension devTools) {
        builder.mcp(devTools);
    }

    @Override
    public void management(Backend.Builder builder) {
        builder.management();
    }

    @Override
    public void corsProxy(Backend.Builder builder) {
        builder.corsProxy();
    }

    @Override
    public void openApi(Backend.Builder builder, String document) {
        builder.openApi(document);
    }

    @Override
    public void security(Backend.Builder builder) {
        builder.security();
    }

    @Override
    public void compiledSettings(Backend.Builder builder, String[] keysAndValues) {
        builder.compiledSettings(keysAndValues);
    }

    @Override
    public Config testConfig(java.util.Properties values, String profile) {
        return Config.overriding(values, profile);
    }

    @Override
    public void testApplication(Backend.Builder builder) {
        builder.testApplication();
    }

    @Override
    public void mcpTool(Backend.Builder builder, McpTool tool) {
        builder.mcpTool(tool);
    }

    @Override
    public void serviceName(Backend.Builder builder, String name) {
        builder.serviceName(name);
    }

    @Override
    public BackendApplication applicationOf(Backend backend) {
        return backend.getApplication();
    }

    @Override
    public List managedBeans(Backend backend) {
        return backend.getManagedBeans();
    }

    @Override
    public boolean isMeasured(Backend backend) {
        return backend.isMeasured();
    }

    @Override
    public void enableRequestLog(Backend backend, int capacity) {
        backend.getRequestLog().enable(capacity);
    }

    @Override
    public List recentRequests(Backend backend, int limit, boolean failuresOnly) {
        return backend.getRequestLog().recent(limit, failuresOnly);
    }

    @Override
    public HttpServer.Response dispatch(Backend backend, String method, String target,
                                        Map headers, byte[] body) throws Exception {
        return dispatchFrom(backend, null, method, target, headers, body);
    }

    @Override
    public HttpServer.Response dispatchFrom(Backend backend, byte[] peer, String method, String target,
                                            Map headers, byte[] body) throws Exception {
        Map lower = new LinkedHashMap();
        if (headers != null) {
            Iterator it = headers.entrySet().iterator();
            while (it.hasNext()) {
                Map.Entry e = (Map.Entry) it.next();
                lower.put(asciiLower(String.valueOf(e.getKey())), e.getValue());
            }
        }
        // The target is not validated as the HTTP/1 and HTTP/2 parsers validate a
        // wire target (bad escapes, fragments, control characters): MockMvc tests
        // the application, as Spring's does, and the testing guide sends protocol
        // tests to a real port.
        HttpServer.Request request = new HttpServer.Request(method, target, "HTTP/1.1", lower,
                null);
        if (peer != null) {
            request.simulatedPeer(peer.clone());
        }
        if (body != null && body.length > 0) {
            Object[] content;
            try {
                content = HttpServer.bodyContent(request, body, 0, body.length);
            } catch (IOException refused) {
                return HttpServer.Response.text(HttpServer.refusalStatus(refused),
                        refused.getMessage());
            }
            request.setBody((String) content[0], (byte[]) content[1]);
        }
        return backend.dispatch(request);
    }

    /// A header name folded to lower case by hand: names are ASCII by
    /// specification, and toLowerCase() is locale sensitive.
    private static String asciiLower(String value) {
        char[] chars = value.toCharArray();
        for (int iter = 0 ; iter < chars.length ; iter++) {
            char c = chars[iter];
            if (c >= 'A' && c <= 'Z') {
                chars[iter] = (char) (c + ('a' - 'A'));
            }
        }
        return new String(chars);
    }

    @Override
    public boolean hasHeader(HttpServer.Response response, String name) {
        return response.hasHeader(name);
    }

    @Override
    public void setHeader(HttpServer.Response response, String name, String value) {
        Map copy = new LinkedHashMap();
        if (response.extraHeaders != null) {
            Iterator it = response.extraHeaders.entrySet().iterator();
            while (it.hasNext()) {
                Map.Entry e = (Map.Entry) it.next();
                if (e.getKey() == null || !name.equalsIgnoreCase(String.valueOf(e.getKey()))) {
                    copy.put(e.getKey(), e.getValue());
                }
            }
        }
        copy.put(name, value);
        response.extraHeaders = copy;
    }

    @Override
    public void addHeader(HttpServer.Response response, String name, String value) {
        // The map is replaced, not written into: it may be one a handler shares.
        response.extraHeaders = Sessions.withHeader(response, name, value).extraHeaders;
    }

    @Override
    public int status(HttpServer.Response response) {
        return response.status;
    }

    @Override
    public List headers(HttpServer.Response response) {
        List out = new ArrayList();
        if (response.extraHeaders == null) {
            return out;
        }
        Iterator it = response.extraHeaders.entrySet().iterator();
        while (it.hasNext()) {
            Map.Entry e = (Map.Entry) it.next();
            Object value = e.getValue();
            String name = String.valueOf(e.getKey());
            // Only what the writers would put on the wire: a server-owned field
            // (Content-Type, Content-Length...) or an unsafe name or value is
            // dropped there, so a test must not see it either.
            if (e.getKey() == null || HttpServer.isServerOwnedHeader(name) || !HttpServer.isHeaderName(name)) {
                continue;
            }
            if (value instanceof List) {
                List values = (List) value;
                for (Object one : values) {
                    if (one != null && HttpServer.isHeaderSafe(String.valueOf(one))) {
                        out.add(new String[] {name, String.valueOf(one)});
                    }
                }
            } else if (value != null && HttpServer.isHeaderSafe(String.valueOf(value))) {
                out.add(new String[] {name, String.valueOf(value)});
            }
        }
        return out;
    }

    @Override
    public byte[] body(HttpServer.Response response) throws IOException {
        response.serializeDeferredJson();
        if (response.fileFd >= 0) {
            // The writer owns closing a file body, and there is no writer here.
            try {
                return StaticFiles.readAll(response.fileFd, response.fileOffset,
                        response.fileLength);
            } finally {
                response.discard();
            }
        }
        if (response.bodyWriter != null) {
            // A streamed body runs its writer as the server would, so a test sees what
            // a client receives (it used to see an empty body) and whatever the writer
            // holds until it has run -- an admission permit, a file -- is released.
            HttpServer.BodyWriter writer = response.bodyWriter;
            response.bodyWriter = null;
            java.io.ByteArrayOutputStream out = new java.io.ByteArrayOutputStream();
            writer.writeTo(out);
            out.close();
            return out.toByteArray();
        }
        return response.body == null ? new byte[0] : response.body;
    }

    @Override
    public void discard(HttpServer.Response response) {
        response.discard();
    }

    @Override
    public String contentType(HttpServer.Response response) {
        // As both writers send it: a null or unsafe type goes out as the default.
        return HttpServer.safeContentType(response.contentType);
    }

    @Override
    public Object[] requestBeans(HttpServer.Request request, int count) {
        return request.scopedBeans(count);
    }

    @Override
    public Object sessionBeanLock(HttpSession session) {
        return session.beanLock();
    }

    @Override
    public Object[] sessionBeans(HttpSession session, int count) {
        return session.scopedBeans(count);
    }

    @Override
    public void attachSessions(Backend backend, HttpServer.Request request) {
        request.sessions = backend.getSessions();
    }

    @Override
    public String finishSessions(Backend backend, HttpServer.Request request) {
        HttpServer.Response answered = Backend.finishHandshakeSessions(backend.getSessions(),
                request, HttpServer.Response.text(200, ""));
        String cookie = null;
        List all = answered == null ? null : headers(answered);
        for (int i = 0; all != null && i < all.size(); i++) {
            String[] header = (String[]) all.get(i);
            if (!"set-cookie".equalsIgnoreCase(header[0])) {
                continue;
            }
            String value = header[1];
            int semi = value.indexOf(';');
            String pair = semi < 0 ? value : value.substring(0, semi);
            if (pair.indexOf('=') > 0 && pair.indexOf('=') < pair.length() - 1) {
                cookie = pair;
            }
        }
        return cookie;
    }

    @Override
    public void napUntil(long deadlineMillis) {
        HttpServer.napUntil(deadlineMillis);
    }

    @Override
    public Span captureParent() {
        return Tracing.captureParent();
    }

    @Override
    public Tracer captureOwner() {
        return Tracing.captureOwner();
    }

    @Override
    public Tracer untraced() {
        return Tracing.NONE;
    }

    @Override
    public Object inBackground(String name, Span parent, Tracer own, Tracing.Work work)
            throws Exception {
        return Tracing.inBackground(name, parent, own, work);
    }

    @Override
    public Object begin(int propagation, boolean readOnly, int timeoutSeconds) {
        return Transactions.begin(propagation, readOnly, timeoutSeconds);
    }

    @Override
    public Object begin(int propagation, boolean readOnly, int timeoutSeconds,
                        com.codename1.backend.annotations.Isolation isolation) {
        return Transactions.begin(propagation, readOnly, timeoutSeconds, isolation);
    }

    @Override
    public void commit(Object transaction) {
        if (transaction instanceof Transactions.Transaction) {
            Transactions.commit((Transactions.Transaction) transaction);
        } else {
            throw new IllegalArgumentException("Not a transaction begin() returned");
        }
    }

    @Override
    public void afterThrow(Object transaction, boolean rollback) {
        if (transaction instanceof Transactions.Transaction) {
            Transactions.afterThrow((Transactions.Transaction) transaction, rollback);
        } else {
            throw new IllegalArgumentException("Not a transaction begin() returned");
        }
    }

    @Override
    public Database joined(DataSource pool) throws IOException {
        return Transactions.joined(pool);
    }

    @Override
    public boolean isJoined(DataSource pool, Database db) {
        return Transactions.isJoined(pool, db);
    }

    @Override
    public boolean isActiveOn(DataSource pool) {
        return Transactions.isActiveOn(pool);
    }

    @Override
    public com.codename1.orm.session.Session session(EntityManager entities) {
        return Transactions.session(entities);
    }

    @Override
    public CommitStep commitStep() {
        return Transactions.commitStep();
    }

    @Override
    public void atCommit(CommitStep step) {
        Transactions.atCommit(step);
    }

    @Override
    public boolean isReadCommitted(DataSource pool) {
        return pool.isReadCommitted();
    }

    @Override
    public void readCommitted(DataSource pool, boolean on) throws IOException {
        pool.readCommitted(on);
    }

    @Override
    public boolean readsUncertain(Database db) throws IOException {
        return db.readsUncertain();
    }

    @Override
    public void afterTransaction(Runnable work, boolean joined, long order) {
        Transactions.afterTransaction(work, joined, order);
    }

    @Override
    public Object sourceOf(DataSource pool, Database db) {
        return pool != null ? pool.source() : db.source();
    }

    @Override
    public boolean isClosed(Object source) {
        return source instanceof DataSource ? ((DataSource) source).isClosed()
                : source instanceof Database && !((Database) source).isOpen();
    }

    @Override
    public DataSource poolOf(Database db) {
        return db.pool();
    }

    @Override
    public void markRollbackOnly() {
        Transactions.markRollbackOnly();
    }

    @Override
    public void markRollbackOnly(DataSource pool) {
        Transactions.markRollbackOnly(pool);
    }

    @Override
    public TaskExecutor executor(String name, int kind) {
        return Tasks.executor(name, kind);
    }

    @Override
    public Object namedBean(String name) {
        return Tasks.namedBean(name);
    }

    @Override
    public List executorsOf(Collection servers) {
        return Tasks.executorsOf(servers);
    }

    @Override
    public Object serverResource(String key, BackendAccess.ResourceFactory factory)
            throws IOException {
        return Tasks.resource(key, factory);
    }

    @Override
    public Config currentConfig() {
        return Tasks.currentConfig();
    }

    @Override
    public Runnable inServer(Runnable work) {
        return Tasks.inServer(work);
    }
}
