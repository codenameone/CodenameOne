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

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import javax.net.ssl.HttpsURLConnection;
import javax.net.ssl.SSLSocketFactory;

/// Java SE twin of Web, on HttpURLConnection.
///
/// Certificate verification is the JVM's default trust store, and there is
/// deliberately no way to turn it off here either -- an "insecure" flag is the kind
/// of thing that ships enabled.
public final class Web {

    /// ASCII lower case, because String.toLowerCase() is LOCALE SENSITIVE and this
    /// platform has no Locale to ask for the root one. On a device set to Turkish
    /// the I of an ASCII token folds to a dotless i, so a header stored under one
    /// spelling is looked up under another and getHeader answers null: nothing is
    /// thrown, nothing is logged, and the caller reads a header that is there as
    /// absent. A header name is ASCII by specification. Copied rather than shared;
    /// see CLAUDE.md. Both arms of Web carry it, because both index headers.
    private static String asciiLower(String value) {
        if (value == null) {
            return null;
        }
        StringBuilder out = new StringBuilder(value.length());
        for (int iter = 0 ; iter < value.length() ; iter++) {
            char c = value.charAt(iter);
            out.append(c >= 'A' && c <= 'Z' ? (char) (c + 32) : c);
        }
        return out.toString();
    }

    private Web() {
    }

    public static final class Result {
        private final int status;
        private final byte[] body;
        private final String error;
        private final Map headers;
        private final Map values;
        private final String protocol;

        /// @param values name (lower case) to every value, as the twin takes.
        Result(int status, byte[] body, String error, Map values) {
            this(status, body, error, values, null);
        }

        Result(int status, byte[] body, String error, Map values, String protocol) {
            this.protocol = protocol;
            this.status = status;
            this.body = body;
            this.error = error;
            this.values = values == null ? new LinkedHashMap() : values;
            this.headers = new LinkedHashMap();
            java.util.Iterator it = this.values.entrySet().iterator();
            while (it.hasNext()) {
                Map.Entry entry = (Map.Entry) it.next();
                List all = (List) entry.getValue();
                if (all != null && !all.isEmpty()) {
                    this.headers.put(entry.getKey(), all.get(0));
                }
            }
        }

        public int getStatus() {
            return status;
        }

        /// The response headers, lower-cased names to values. See the translated
        /// twin for why this exists.
        public Map getHeaders() {
            return headers;
        }

        /// The FIRST value for a name; see the translated twin.
        public String getHeader(String name) {
            List all = getHeaderValues(name);
            return all.isEmpty() ? null : (String) all.get(0);
        }

        /// Every value for a name, in arrival order; empty when absent.
        public List getHeaderValues(String name) {
            if (name == null) {
                return new ArrayList();
            }
            List all = (List) values.get(asciiLower(name));
            return all == null ? new ArrayList() : all;
        }

        public boolean isSuccess() {
            return status >= 200 && status < 300;
        }

        public byte[] getBody() {
            return body;
        }

        public String getBodyAsString() {
            if (body == null) {
                return null;
            }
            // A JDK always has UTF-8, so the old fallback to the platform default
            // charset could not run -- but it named a charset nobody meant.
            return new String(body, StandardCharsets.UTF_8);
        }

        public String getError() {
            return error;
        }

        /// The protocol the response came over; see the translated twin. Always
        /// an HTTP/1 version here.
        public String getProtocol() {
            return protocol;
        }
    }

    public static Result get(String url) throws IOException {
        return request("GET", url, null, null);
    }

    public static Result getJson(String url, String bearerToken) throws IOException {
        List headers = new ArrayList();
        headers.add("Accept: application/json");
        if (bearerToken != null) {
            headers.add("Authorization: Bearer " + bearerToken);
        }
        return request("GET", url, headers, null);
    }

    public static Result postJson(String url, String json, String bearerToken) throws IOException {
        List headers = new ArrayList();
        headers.add("Content-Type: application/json");
        headers.add("Accept: application/json");
        if (bearerToken != null) {
            headers.add("Authorization: Bearer " + bearerToken);
        }
        return request("POST", url, headers, json == null ? new byte[0] : json.getBytes("UTF-8"));
    }

    /*
     * BOUND THE RESPONSE HEADER BLOCK OURSELVES, rather than inheriting whatever
     * this JDK happens to default to.
     *
     * A body ceiling does not cover the headers: libcurl caps one header LINE and
     * nothing caps how many arrive, so an upstream streaming legal header lines can
     * exhaust the process before a body exists at all. On the translated arm
     * libcurl's own 300KB aggregate cap answers that. On this arm the equivalent is
     * the JDK's, and its default is NOT something to rely on -- it is a property
     * whose value has changed across 8u releases, and on a JDK 8u that does not set
     * one, SelfTest's "an oversized header block is refused" case reported
     * "accepted 7": the block was read in full and this process was as exposed as
     * having no bound at all. Same code, same test, a different JDK.
     *
     * Set here so the answer is this project's on every JDK, and matched to
     * libcurl's 300KB so the two arms refuse at the same size. A value the operator
     * has already chosen is left alone -- this is a floor under a missing default,
     * not a policy that overrides one.
     *
     * The property is read once when the HTTP protocol handler initialises, so it
     * has to be set before the first connection; a static initialiser on the class
     * that makes every outbound request is the last point that is still true.
     */
    static {
        if (System.getProperty("sun.net.http.maxHeaderSize") == null) {
            System.setProperty("sun.net.http.maxHeaderSize", "307200");
        }
    }

    /// The ceiling on one outbound response body, from CN1_WEB_MAX_RESPONSE_MB.
    ///
    /// Defaults to the 64MB CN1_HTTP_MAX_UPLOAD_MB uses for the inbound direction.
    /// A value that is not 1..2047 plain digits is IGNORED rather than clamped: a
    /// misconfigured bound must not silently become a different one than the
    /// caller believes it set.
    private static long maxResponseBytes() {
        long mb = 64;
        String text = System.getenv("CN1_WEB_MAX_RESPONSE_MB");
        if (text != null && text.length() > 0) {
            long parsed = 0;
            boolean digits = text.length() <= 4;
            for (int iter = 0 ; digits && iter < text.length() ; iter++) {
                char c = text.charAt(iter);
                if (c < '0' || c > '9') {
                    digits = false;
                } else {
                    parsed = parsed * 10 + (c - '0');
                }
            }
            if (digits && parsed >= 1 && parsed <= 2047) {
                mb = parsed;
            }
        }
        return mb * 1024L * 1024L;
    }

    public static Result request(String method, String url, List headers, byte[] body)
            throws IOException {
        return request(null, method, url, headers, body);
    }

    /// Creates the per-client transport the first time a WebClient is used.
    interface TransportFactory {
        Object create(WebClient client) throws IOException;
    }

    /// A WebClient's transport on this arm: the socket factory carrying its
    /// client certificate, or none. HttpURLConnection's keep-alive cache keys an
    /// HTTPS connection by its socket factory as well as its host, so a client's
    /// own factory is also what keeps its authenticated connections from being
    /// handed to another client -- the translated twin's per-client pool, in the
    /// JDK's spelling.
    private static final class Transport {
        private final TrackingSockets sockets;
        /// The java.net.http clients a WebClient that requires HTTP/2 uses.
        private final JdkHttp2.Clients http2 = new JdkHttp2.Clients();

        Transport(SSLSocketFactory sockets) {
            this.sockets = new TrackingSockets(sockets);
        }
    }

    /// The client's factory, remembering every socket it makes so close() can
    /// shut the ones idling in the JDK's keep-alive cache. That cache has no
    /// API to evict by factory, and without this a closed client's sockets --
    /// with its certificate's session on them -- stayed open until the server
    /// or the JDK timed them out. Closed sockets are pruned as new ones are
    /// made, so the list holds at most what is open.
    private static final class TrackingSockets extends SSLSocketFactory {
        private final SSLSocketFactory delegate;
        private final List open = new ArrayList();
        private boolean closed;

        TrackingSockets(SSLSocketFactory delegate) {
            this.delegate = delegate;
        }

        private java.net.Socket track(java.net.Socket socket) throws IOException {
            synchronized (open) {
                if (closed) {
                    socket.close();
                    throw new IOException("This WebClient has been closed");
                }
                for (int i = open.size() - 1; i >= 0; i--) {
                    if (((java.net.Socket) open.get(i)).isClosed()) {
                        open.remove(i);
                    }
                }
                open.add(socket);
            }
            return socket;
        }

        void closeAll() {
            List all;
            synchronized (open) {
                closed = true;
                all = new ArrayList(open);
                open.clear();
            }
            for (Object socket : all) {
                try {
                    ((java.net.Socket) socket).close();
                } catch (IOException ignored) {
                    // Already gone; nothing else to release.
                }
            }
        }

        @Override
        public String[] getDefaultCipherSuites() {
            return delegate.getDefaultCipherSuites();
        }

        @Override
        public String[] getSupportedCipherSuites() {
            return delegate.getSupportedCipherSuites();
        }

        @Override
        public java.net.Socket createSocket() throws IOException {
            return track(delegate.createSocket());
        }

        @Override
        public java.net.Socket createSocket(java.net.Socket s, String host, int port,
                                            boolean autoClose) throws IOException {
            return track(delegate.createSocket(s, host, port, autoClose));
        }

        @Override
        public java.net.Socket createSocket(String host, int port) throws IOException {
            return track(delegate.createSocket(host, port));
        }

        @Override
        public java.net.Socket createSocket(String host, int port, java.net.InetAddress local,
                                            int localPort) throws IOException {
            return track(delegate.createSocket(host, port, local, localPort));
        }

        @Override
        public java.net.Socket createSocket(java.net.InetAddress host, int port)
                throws IOException {
            return track(delegate.createSocket(host, port));
        }

        @Override
        public java.net.Socket createSocket(java.net.InetAddress host, int port,
                                            java.net.InetAddress local, int localPort)
                throws IOException {
            return track(delegate.createSocket(host, port, local, localPort));
        }
    }

    private static final TransportFactory TRANSPORTS = new TransportFactory() {
        @Override
        public Object create(WebClient client) throws IOException {
            ClientCertificate credential = client.getClientCertificate();
            // A factory per client even without a certificate: the keep-alive
            // cache keys HTTPS connections by it, so a shared default factory
            // would let certificate-less clients hand each other connections.
            // Plain http:// carries no factory and the JDK's cache cannot be
            // split for it; there is no credential on such a connection to
            // confuse, and the packaged arm's pools are separate either way.
            return new Transport(credential == null ? ClientCredentials.defaultSocketFactory()
                    : ClientCredentials.socketFactory(credential));
        }
    };

    /// Enforces WebClient request timeouts; see perform(). A scheduler that
    /// removes a task when it is cancelled: java.util.Timer only marks it, so a
    /// burst of fast requests with a long timeout kept every task, and the
    /// connection it captured, queued until its deadline.
    private static final java.util.concurrent.ScheduledThreadPoolExecutor DEADLINES =
            deadlineScheduler();

    private static java.util.concurrent.ScheduledThreadPoolExecutor deadlineScheduler() {
        java.util.concurrent.ScheduledThreadPoolExecutor scheduler =
                new java.util.concurrent.ScheduledThreadPoolExecutor(1,
                        new java.util.concurrent.ThreadFactory() {
                            @Override
                            public Thread newThread(Runnable task) {
                                Thread thread = new Thread(task, "cn1-web-deadlines");
                                thread.setDaemon(true);
                                return thread;
                            }
                        });
        scheduler.setRemoveOnCancelPolicy(true);
        return scheduler;
    }

    static void closeTransport(Object transport) {
        // Runs once no request of the client is in flight (WebClient.close),
        // so every socket left is idle in the keep-alive cache. A plain
        // http:// connection has no factory to track it by and expires there
        // on its own; it carries no credential.
        ((Transport) transport).sockets.closeAll();
        ((Transport) transport).http2.close();
    }

    static Result request(WebClient client, String method, String url, List headers,
                          byte[] body) throws IOException {
        Urls.requireHttp(url);
        // The request line's other field; see HeaderLines.requireMethod.
        HeaderLines.requireMethod(method);
        HeaderLines.validate(headers);
        // The translated twin's span, the same way; see Tracing.startHttpClient.
        Span span = Tracing.startHttpClient(method, url, headers);
        int status = -1;
        Throwable failure = null;
        try {
            Result result = performFollowing(client, method, url, headers, body,
                    Tracing.propagationHeaders(span, headers));
            status = result.getStatus();
            return result;
        } catch (IOException err) {
            failure = err;
            throw err;
        } catch (RuntimeException err) {
            failure = err;
            throw err;
        } finally {
            Tracing.endHttpClient(span, status, failure);
        }
    }

    /// A step's timeout cut to what is left of the request's ceiling. 0 for no
    /// limit, as HttpURLConnection reads it.
    private static int bounded(int stepMillis, long deadline, String url) throws IOException {
        if (deadline == 0) {
            return stepMillis;
        }
        long left = deadline - System.currentTimeMillis();
        if (left <= 0) {
            throw new IOException("Request to " + Urls.forMessage(url)
                    + " failed: its request timeout elapsed");
        }
        return stepMillis == 0 || left < stepMillis ? (int) left : stepMillis;
    }

    /// "HTTP/1.1" out of the status line.
    private static String protocolOf(String statusLine) {
        if (statusLine == null || !statusLine.startsWith("HTTP/")) {
            return null;
        }
        int space = statusLine.indexOf(' ');
        return space < 0 ? statusLine : statusLine.substring(0, space);
    }

    /// The verbs HttpURLConnection accepts.
    private static final java.util.Set URL_CONNECTION_VERBS = new java.util.HashSet(
            java.util.Arrays.asList(new String[] {"GET", "POST", "HEAD", "OPTIONS", "PUT",
                "DELETE", "TRACE"}));

    private static WebClient defaultClient;

    /// The client a request made without one is sent with, for the verbs only
    /// the JDK's other client sends.
    private static synchronized WebClient defaultClient() {
        if (defaultClient == null) {
            defaultClient = new WebClient();
        }
        return defaultClient;
    }

    /// [#perform], with a redirect limit of the client's own applied here: neither
    /// of the JDK's clients takes one per connection. WHICH requests follow is the
    /// rule perform() and the packaged arm have.
    private static Result performFollowing(WebClient client, String method, String url,
                                           List headers, byte[] body, List trace)
            throws IOException {
        int timeout = client == null ? 0 : client.getRequestTimeoutMillis();
        int limit = client == null ? WebClient.DEFAULT_REDIRECTS : client.getFollowRedirects();
        if (limit < 0) {
            return perform(client, method, url, headers, body, trace, true, false, timeout);
        }
        boolean free = (headers == null || headers.isEmpty()) && (body == null || body.length == 0)
                && (method == null || "GET".equals(method) || "HEAD".equals(method))
                && client.getClientCertificate() == null;
        // One ceiling for the whole chain, as CURLOPT_TIMEOUT_MS is.
        long deadline = timeout > 0 ? System.currentTimeMillis() + timeout : 0;
        String at = url;
        for (int hops = 0 ; ; hops++) {
            Result result = perform(client, method, at, headers, body, trace, false, free && limit > 0,
                    bounded(timeout, deadline, at));
            String location = result.getHeader("Location");
            if (limit == 0 || !free || location == null
                    || !HttpProxy.isRedirect(result.getStatus())) {
                return result;
            }
            if (hops == limit) {
                throw new IOException("Request to " + Urls.forMessage(url) + " failed: more than "
                        + limit + " redirects");
            }
            try {
                at = new URL(new URL(at), location).toString();
            } catch (java.net.MalformedURLException err) {
                throw new IOException("Request to " + Urls.forMessage(url)
                        + " failed: it was redirected to something that is not a URL", err);
            }
            Urls.requireHttp(at);
        }
    }

    /// @param trace the trace-context lines, or null. Sent, but not counted as the
    /// caller's headers when deciding whether to follow a redirect --
    /// the translated twin's rule, for the translated twin's reason.
    /// @param follow false when the caller handles redirects itself
    /// @param dropRedirectBody the caller follows a redirect it gets: its body is not
    /// read, as neither the JDK nor libcurl reads one they follow
    /// @param requestTimeout the whole-request ceiling, 0 for none
    private static Result perform(WebClient client, String method, String url, List headers,
                                  byte[] body, List trace, boolean follow, boolean dropRedirectBody,
                                  int requestTimeout)
            throws IOException {
        if (client != null && client.isRequireHttp2()) {
            // HttpURLConnection speaks HTTP/1.1 only; the JDK's other client
            // negotiates HTTP/2 and is refused if it does not get it.
            return JdkHttp2.perform(client, ((Transport) client.transport(TRANSPORTS)).http2,
                    method, url, headers, body, trace, maxResponseBytes(), true, follow, dropRedirectBody,
                    requestTimeout);
        }
        // On Java 8 there is no java.net.http, so such a verb falls through to
        // the HttpURLConnection path below, which refuses it with an
        // explanation rather than the JDK's bare "Invalid HTTP method".
        if (method != null && !URL_CONNECTION_VERBS.contains(method) && JdkHttp2.available()) {
            // HttpURLConnection has a FIXED set of verbs and PATCH is not in it,
            // on every JDK; reflecting over its private field throws on 21+. The
            // JDK's other client sends any verb, so such a request goes through
            // it over HTTP/1.1, as the packaged arm sends it through libcurl
            // (issue 6240).
            WebClient sender = client != null ? client : defaultClient();
            return JdkHttp2.perform(sender, ((Transport) sender.transport(TRANSPORTS)).http2,
                    method, url, headers, body, trace, maxResponseBytes(), false, follow, dropRedirectBody,
                    requestTimeout);
        }
        int connectTimeout = 30000;
        int readTimeout = 30000;
        SSLSocketFactory sockets = null;
        if (client != null) {
            connectTimeout = client.getConnectTimeoutMillis();
            readTimeout = client.getReadTimeoutMillis();
            sockets = ((Transport) client.transport(TRANSPORTS)).sockets;
        }
        // The whole-request ceiling, as libcurl's CURLOPT_TIMEOUT_MS is on the
        // packaged arm. HttpURLConnection has no such thing, so it is applied by
        // shortening each blocking step to what is left of it.
        long deadline = requestTimeout > 0 ? System.currentTimeMillis() + requestTimeout : 0;
        HttpURLConnection connection;
        try {
            connection = (HttpURLConnection) new URL(url).openConnection();
        } catch (IOException err) {
            throw new IOException("Request to " + Urls.forMessage(url) + " failed: " + err.getMessage(), err);
        }
        boolean keepAlive = false;
        // Shortening each step bounds connects and reads, but not a write: a
        // server that stops reading an upload blocks OutputStream.write() and
        // setReadTimeout() never applies to it. The watchdog closes the
        // connection at the deadline, which fails whatever step is blocked.
        java.util.concurrent.ScheduledFuture watchdog = null;
        if (deadline != 0) {
            final HttpURLConnection watched = connection;
            watchdog = DEADLINES.schedule(new Runnable() {
                @Override
                public void run() {
                    watched.disconnect();
                }
            }, Math.max(1, deadline - System.currentTimeMillis()),
                    java.util.concurrent.TimeUnit.MILLISECONDS);
        }
        if (sockets != null && connection instanceof HttpsURLConnection) {
            ((HttpsURLConnection) connection).setSSLSocketFactory(sockets);
        }
        try {
            String verb = method == null ? "GET" : method;
            try {
                connection.setRequestMethod(verb);
            } catch (java.net.ProtocolException unsupported) {
                // HttpURLConnection has a FIXED set of verbs and PATCH is not in
                // it, on every JDK this runs on. The packaged arm sends it through
                // CURLOPT_CUSTOMREQUEST and does not care, so an integration that
                // works once packaged fails here -- and the JDK's own message,
                // "Invalid HTTP method: PATCH", says nothing about that being the
                // difference. Reflecting over the private field is the usual trick
                // and is not one: measured, it works on 8 and throws
                // InaccessibleObjectException on 21 and 25, which are the versions
                // this actually runs on.
                throw new IOException("The local Java SE runtime cannot send " + verb
                        + " -- HttpURLConnection accepts a fixed set of verbs and this "
                        + "is not one of them. The packaged backend sends it normally, "
                        + "so this is a limitation of cn1:backend rather than of your "
                        + "code. Exercise this path against the packaged binary, or use "
                        + "POST with the override header your service expects.", unsupported);
            }
            connection.setConnectTimeout(bounded(connectTimeout, deadline, url));
            connection.setReadTimeout(bounded(readTimeout, deadline, url));
            if (client != null && !client.isReuseConnections()) {
                // The JDK reuses through its keep-alive cache whenever the
                // response allows it; asking for close is how one request says
                // "not this connection". The packaged arm forbids reuse outright.
                connection.setRequestProperty("Connection", "close");
            }
            // Following a redirect RESENDS the caller's headers to wherever it
            // points, and HttpURLConnection carries every request property over
            // -- it knows nothing about which of them is an X-Api-Key. A single
            // 3xx from a service that has been taken over, or one that simply
            // redirects off-domain, is then enough to hand the credential to the
            // new host, with the caller never seeing where its header went.
            // The packaged arm makes exactly this distinction (see the
            // CURLOPT_FOLLOWLOCATION comment in cn1_backend_web.c) and the two
            // must not disagree about it: whatever is unsafe there is unsafe
            // here, and a difference between the arms is one more thing that
            // only shows up after packaging.
            //
            // AND A BODY IS A SECRET TOO. "No headers, nothing to leak" reads as
            // though only a header field can carry one: a 307 or a 308 preserves
            // the method AND the payload, so a POST redirected off-domain arrives
            // at the new host complete -- a form with a password in it, a token
            // exchange, a signed document -- and a bodied request is also the
            // state-changing kind, so following blindly can perform it twice, the
            // second time somewhere the caller never named. Both arms take the
            // restricted path for one.
            // AND ONLY FOR A SAFE METHOD. An empty DELETE or PUT carries neither a
            // header nor a body, so the two tests above find nothing to leak --
            // and there is nothing, but leaking is only half of it. A 307 or a 308
            // preserves the METHOD, so following one repeats the state change at a
            // Location the caller never chose. GET and HEAD are the methods
            // RFC 9110 4.2.1 calls safe; anything else, including a method spelled
            // in lower case, is treated as unsafe, which is the direction to be
            // wrong in. A null method means GET on both arms.
            boolean safeMethod = method == null || "GET".equals(method)
                    || "HEAD".equals(method);
            // AND A CLIENT CERTIFICATE. HttpURLConnection keeps this
            // connection's socket factory when it follows an HTTPS redirect, so
            // the certificate would be presented to the new host; the packaged
            // arm keeps its blob on the handle and restricts it the same way.
            boolean credential = client != null && client.getClientCertificate() != null;
            connection.setInstanceFollowRedirects(follow && (headers == null || headers.isEmpty())
                    && (body == null || body.length == 0) && safeMethod && !credential);
            connection.setRequestProperty("User-Agent", "codenameone-backend");
            List lines = headers;
            if (trace != null) {
                lines = new ArrayList();
                if (headers != null) {
                    lines.addAll(headers);
                }
                lines.addAll(trace);
            }
            if (lines != null) {
                for (Object line : lines) {
                    String header = String.valueOf(line);
                    int colon = header.indexOf(':');
                    if (colon > 0) {
                        // addRequestProperty, not set: the packaged client appends
                        // every line it is given, so two Cookie or two extension
                        // lines both go out there while setRequestProperty kept
                        // only the last -- an integration that depends on a
                        // repeated header works once packaged and quietly sends
                        // half of what it meant to under cn1:backend.
                        connection.addRequestProperty(header.substring(0, colon).trim(),
                                header.substring(colon + 1).trim());
                    }
                }
            }
            // An empty body under an explicit verb other than GET is still a
            // body: the packaged arm (cn1_backend_web.c) sends it with
            // Content-Length: 0, and HttpURLConnection sends no length at all
            // unless output is enabled. Azure answers a PUT without one with
            // 411 Length Required, so the two arms must agree here.
            if (body != null && (body.length > 0
                    || !"GET".equals(verb) && !"HEAD".equals(verb))) {
                if ("GET".equals(verb)) {
                    // SILENTLY REWRITTEN OTHERWISE. HttpURLConnection turns a GET
                    // into a POST the moment anything is written to it -- the JDK
                    // does it for backward compatibility and says nothing -- while
                    // the packaged arm sends the GET the caller asked for through
                    // CUSTOMREQUEST. A search endpoint that takes a body would be
                    // exercised with the wrong verb in development and the right
                    // one in production, which is the failure this arm exists to
                    // not have. Said out loud instead, the way PATCH above is.
                    throw new IOException("The local Java SE runtime cannot send a "
                            + "GET with a body -- HttpURLConnection rewrites the verb "
                            + "to POST as soon as one is written, and does it "
                            + "silently. The packaged backend sends it as GET, so "
                            + "this is a limitation of cn1:backend rather than of "
                            + "your code. Exercise this path against the packaged "
                            + "binary, or move the payload into the query string.");
                }
                connection.setDoOutput(true);
                connection.setFixedLengthStreamingMode(body.length);
                OutputStream out = connection.getOutputStream(); //NOPMD CloseResource - the connection owns it; disconnect() below releases it
                out.write(body);
                out.flush();
            }
            int status;
            try {
                status = connection.getResponseCode();
            } catch (IOException err) {
                // No status at all: DNS, connect or TLS failed. The translated twin
                // throws here too rather than reporting a status of -1.
                throw new IOException("Request to " + Urls.forMessage(url) + " failed: " + err.getMessage(), err);
            }
            InputStream in = status >= 400 ? connection.getErrorStream() : connection.getInputStream();
            ByteArrayOutputStream buffer = new ByteArrayOutputStream();
            boolean dropped = dropRedirectBody && HttpProxy.isRedirect(status)
                    && connection.getHeaderField("Location") != null;
            if (in != null && !dropped) {
                // BOUNDED. This arm had no ceiling at all, so an endless or merely
                // huge upstream response grew this buffer until the JVM died --
                // and a read timeout is no help when the bytes arrive quickly.
                // The packaged arm reads the SAME variable with the SAME default,
                // so the two refuse the same response; see
                // CN1_WEB_MAX_RESPONSE_MB in cn1_backend_web.c.
                long allowed = maxResponseBytes();
                byte[] chunk = new byte[8192];
                int n;
                long total = 0;
                while ((n = in.read(chunk)) > 0) {
                    if (deadline != 0) {
                        connection.setReadTimeout(bounded(readTimeout, deadline, url));
                    }
                    total += n;
                    if (total > allowed) {
                        throw new IOException("Request to " + Urls.forMessage(url) + " failed: the response "
                                + "is larger than the " + (allowed / (1024 * 1024))
                                + "MB CN1_WEB_MAX_RESPONSE_MB allows");
                    }
                    buffer.write(chunk, 0, n);
                }
            }
            // Lower-cased names, as the translated twin produces: a caller must
            // not have to know which case this particular server chose.
            Map responseHeaders = new LinkedHashMap();
            // BY INDEX, not through getHeaderFields. Every value is kept now --
            // taking one delivered a single cookie out of a response that set
            // three -- and the order has to be the order they arrived in, which is
            // what the translated twin produces and what this documents. The map
            // getHeaderFields builds is in the JDK's own order, and for a repeated
            // field that is not arrival order; the indexed accessors are.
            for (int iter = 0 ; ; iter++) {
                String name = connection.getHeaderFieldKey(iter);
                String value = connection.getHeaderField(iter);
                if (name == null && value == null) {
                    break;      // past the end
                }
                if (name == null) {
                    continue;   // the status line, which has no key
                }
                String key = asciiLower(name);
                List all = (List) responseHeaders.get(key);
                if (all == null) {
                    all = new ArrayList();
                    responseHeaders.put(key, all);
                }
                all.add(value);
            }
            if (in != null && !dropped && client != null && client.isReuseConnections()) {
                // Read to the end and CLOSED, which is what hands the socket back
                // to the JDK's keep-alive cache. disconnect() closes the socket
                // instead, so a pooled client never reused anything on this arm
                // while the packaged one did -- measured by MtlsCheck's
                // source-port comparison. The static methods keep disconnecting,
                // as they always have, matching the packaged arm's no-pool path.
                in.close();
                keepAlive = true;
            }
            return new Result(status, buffer.toByteArray(), null, responseHeaders,
                    protocolOf(connection.getHeaderField(0)));
        } catch (java.net.SocketTimeoutException err) {
            if (deadline != 0 && System.currentTimeMillis() >= deadline) {
                throw new IOException("Request to " + Urls.forMessage(url) + " failed: it "
                        + "did not complete within its " + requestTimeout + "ms request timeout", err);
            }
            throw new IOException("Request to " + Urls.forMessage(url) + " failed: "
                    + err.getMessage(), err);
        } catch (IOException err) {
            // The watchdog's disconnect surfaces as whatever the blocked step
            // makes of a closed socket; name the real cause.
            if (deadline != 0 && System.currentTimeMillis() >= deadline) {
                throw new IOException("Request to " + Urls.forMessage(url) + " failed: it "
                        + "did not complete within its " + requestTimeout + "ms request timeout", err);
            }
            throw err;
        } finally {
            if (watchdog != null) {
                watchdog.cancel(false);
            }
            if (!keepAlive) {
                connection.disconnect();
            }
        }
    }

    /// The request has no body.
    public static final long NO_BODY = -2;
    /// The request has a body whose length is not known in advance: chunked on
    /// HTTP/1.1, DATA frames until the end on HTTP/2.
    public static final long UNKNOWN_LENGTH = -1;

    /// Opens a streamed exchange; see [Exchange]. Every default, no pool.
    public static Exchange open(String method, String url, List headers, long requestLength)
            throws IOException {
        return open(null, method, url, headers, requestLength);
    }

    static Exchange open(WebClient client, String method, String url, List headers,
                         long requestLength) throws IOException {
        if (client != null && client.isRequireHttp2()) {
            throw new IOException("The local Java SE runtime cannot stream an HTTP/2 "
                    + "exchange; Web.request makes the whole request over HTTP/2 instead");
        }
        Urls.requireHttp(url);
        HeaderLines.requireMethod(method);
        HeaderLines.validate(headers);
        if (requestLength < NO_BODY) {
            throw new IllegalArgumentException("requestLength " + requestLength);
        }
        int connectTimeout = 30000;
        int readTimeout = 30000;
        SSLSocketFactory sockets = null;
        if (client != null) {
            connectTimeout = client.getConnectTimeoutMillis();
            readTimeout = client.getReadTimeoutMillis();
            sockets = ((Transport) client.transport(TRANSPORTS)).sockets;
        }
        HttpURLConnection connection;
        try {
            connection = (HttpURLConnection) new URL(url).openConnection();
        } catch (IOException err) {
            throw new IOException("Request to " + Urls.forMessage(url) + " failed: "
                    + err.getMessage(), err);
        }
        if (sockets != null && connection instanceof HttpsURLConnection) {
            ((HttpsURLConnection) connection).setSSLSocketFactory(sockets);
        }
        String verb = method == null ? "GET" : method;
        try {
            connection.setRequestMethod(verb);
        } catch (java.net.ProtocolException unsupported) {
            connection.disconnect();
            throw new IOException("The local Java SE runtime cannot send " + verb
                    + "; see Web.request", unsupported);
        }
        if (requestLength != NO_BODY && "GET".equals(verb)) {
            connection.disconnect();
            throw new IOException("The local Java SE runtime cannot send a GET with a "
                    + "body; see Web.request");
        }
        connection.setConnectTimeout(connectTimeout);
        connection.setReadTimeout(readTimeout);
        // Never followed by the transport: a streamed body cannot be sent twice,
        // and a caller that follows redirects (HttpProxy) has to see each hop to
        // apply its own destination rules to it.
        connection.setInstanceFollowRedirects(false);
        connection.setRequestProperty("User-Agent", "codenameone-backend");
        if (headers != null) {
            for (Object line : headers) {
                String header = String.valueOf(line);
                int colon = header.indexOf(':');
                if (colon > 0) {
                    connection.addRequestProperty(header.substring(0, colon).trim(),
                            header.substring(colon + 1).trim());
                }
            }
        }
        if (requestLength != NO_BODY) {
            connection.setDoOutput(true);
            if (requestLength >= 0) {
                connection.setFixedLengthStreamingMode(requestLength);
            } else {
                connection.setChunkedStreamingMode(16 * 1024);
            }
        }
        return new Exchange(client, connection, url, requestLength != NO_BODY);
    }

    /// One streamed HTTP exchange: the request body written as it is produced,
    /// the response read as it arrives, neither held in memory whole. The way to
    /// move a large upload or download, or to forward one (see HttpProxy).
    ///
    /// Use it from one thread, in order: write and close [#getRequestBody] when
    /// the request has one, then [#getStatus] and the headers, then read
    /// [#getResponseBody]. Writes block until the transport has taken the bytes
    /// and reads until some have arrived, so a slow peer at either end slows the
    /// producer rather than filling memory -- each direction buffers a fixed
    /// window. [#close] ends the exchange whatever state it is in; before the
    /// response has been read to its end that CANCELS it, closing the upstream
    /// connection rather than draining it. Always close it, in a finally.
    ///
    /// Redirects are never followed here: a streamed body cannot be replayed.
    /// The request timeout of a WebClient does not apply either -- a stream may
    /// legitimately run for as long as it moves -- while its connect and read
    /// timeouts do, the read timeout bounding each wait for the peer.
    public static final class Exchange {
        private final WebClient client;
        private final HttpURLConnection connection;
        private final String url;
        private final boolean hasBody;
        private OutputStream requestBody;
        private boolean requestDone;
        private int status = -1;
        private Map values;
        private Map firstValues;
        private InputStream responseBody;
        private boolean closed;
        private boolean finished;

        Exchange(WebClient client, HttpURLConnection connection, String url, boolean hasBody) {
            this.client = client;
            this.connection = connection;
            this.url = url;
            this.hasBody = hasBody;
            this.requestDone = !hasBody;
        }

        /// Where the request body goes. Closing it ends the request body; the
        /// stream is the exchange's and closing it does not end the exchange.
        public OutputStream getRequestBody() throws IOException {
            if (!hasBody) {
                throw new IllegalStateException("this exchange was opened with NO_BODY");
            }
            requireOpen();
            if (requestBody == null) {
                final OutputStream raw; //NOPMD CloseResource - the wrapper below closes it, and close() of the exchange disconnects
                try {
                    raw = connection.getOutputStream();
                } catch (IOException err) {
                    throw failed(err);
                }
                requestBody = new OutputStream() {
                    @Override
                    public void write(int b) throws IOException {
                        write(new byte[] {(byte) b}, 0, 1);
                    }

                    @Override
                    public void write(byte[] data, int offset, int length) throws IOException {
                        if (requestDone) {
                            throw new IOException("the request body has been closed");
                        }
                        requireOpen();
                        try {
                            raw.write(data, offset, length);
                        } catch (IOException err) {
                            throw failed(err);
                        }
                    }

                    @Override
                    public void flush() throws IOException {
                        if (!requestDone) {
                            raw.flush();
                        }
                    }

                    @Override
                    public void close() throws IOException {
                        if (!requestDone) {
                            requestDone = true;
                            try {
                                raw.close();
                            } catch (IOException err) {
                                throw failed(err);
                            }
                        }
                    }
                };
            }
            return requestBody;
        }

        /// The response status, waiting for the response headers. Ends a request
        /// body that is still open first.
        public int getStatus() throws IOException {
            awaitResponse();
            return status;
        }

        /// "HTTP/1.1" here; the packaged runtime also answers "HTTP/2".
        public String getProtocol() throws IOException {
            awaitResponse();
            return protocolOf(connection.getHeaderField(0));
        }

        /// The first value of every response header, by lower-case name.
        public Map getHeaders() throws IOException {
            awaitResponse();
            return firstValues;
        }

        /// Every response header, by lower-case name, each a List of values in
        /// arrival order -- Set-Cookie and the like keep every line.
        public Map getHeaderValueMap() throws IOException {
            awaitResponse();
            return values;
        }

        public String getHeader(String name) throws IOException {
            List all = getHeaderValues(name);
            return all.isEmpty() ? null : (String) all.get(0);
        }

        public List getHeaderValues(String name) throws IOException {
            awaitResponse();
            List all = name == null ? null : (List) values.get(asciiLower(name));
            return all == null ? new ArrayList() : all;
        }

        /// The response body as it arrives. Reading it to the end completes the
        /// exchange; [#close] before that cancels it.
        public InputStream getResponseBody() throws IOException {
            awaitResponse();
            if (responseBody == null) {
                InputStream in; //NOPMD CloseResource - the wrapper below owns it; close() of the exchange disconnects
                try {
                    in = status >= 400 ? connection.getErrorStream() : connection.getInputStream();
                } catch (IOException err) {
                    in = connection.getErrorStream();
                }
                final InputStream raw = in; //NOPMD CloseResource - closed by the wrapper it is handed to
                responseBody = new InputStream() {
                    @Override
                    public int read() throws IOException {
                        byte[] one = new byte[1];
                        int n = read(one, 0, 1);
                        return n <= 0 ? -1 : one[0] & 0xff;
                    }

                    @Override
                    public int read(byte[] target, int offset, int length) throws IOException {
                        requireOpen();
                        if (raw == null || finished) {
                            return -1;
                        }
                        int n;
                        try {
                            n = raw.read(target, offset, length);
                        } catch (IOException err) {
                            throw failed(err);
                        }
                        if (n < 0) {
                            finished = true;
                        }
                        return n;
                    }

                    @Override
                    public void close() throws IOException {
                        Exchange.this.close();
                    }
                };
            }
            return responseBody;
        }

        /// Ends the exchange. Before the response body has been read to its end
        /// this cancels it: the connection is closed, never drained or reused.
        public void close() {
            if (closed) {
                return;
            }
            closed = true;
            connection.disconnect();
            if (client != null) {
                client.exchangeEnded();
            }
        }

        /// The status. HttpURLConnection cannot read a response while it is still
        /// sending, so here this closes the request body first, as [#getStatus]
        /// does; the translated twin keeps sending. The JavaSE gRPC client does
        /// not use this class.
        ///
        /// @return the HTTP status
        /// @throws IOException when the exchange failed
        public int getStatusWhileSending() throws IOException {
            return getStatus();
        }

        /// The response trailers: always empty here, since this runtime speaks
        /// HTTP/1.1 and HttpURLConnection drops chunked trailers. See the
        /// translated twin.
        ///
        /// @return an empty map
        /// @throws IOException when the exchange has been closed
        public Map getTrailers() throws IOException {
            requireOpen();
            return new LinkedHashMap();
        }

        private void awaitResponse() throws IOException {
            requireOpen();
            if (status >= 0) {
                return;
            }
            if (hasBody && !requestDone) {
                getRequestBody().close();
            }
            try {
                status = connection.getResponseCode();
            } catch (IOException err) {
                throw failed(err);
            }
            values = new LinkedHashMap();
            firstValues = new LinkedHashMap();
            for (int iter = 0 ; ; iter++) {
                String name = connection.getHeaderFieldKey(iter);
                String value = connection.getHeaderField(iter);
                if (name == null && value == null) {
                    break;
                }
                if (name == null) {
                    continue;
                }
                String key = asciiLower(name);
                List all = (List) values.get(key);
                if (all == null) {
                    all = new ArrayList();
                    values.put(key, all);
                    firstValues.put(key, value);
                }
                all.add(value);
            }
        }

        private void requireOpen() throws IOException {
            if (closed) {
                throw new IOException("this exchange has been closed");
            }
        }

        private IOException failed(IOException cause) {
            return new IOException("Request to " + Urls.forMessage(url) + " failed: "
                    + cause.getMessage(), cause);
        }
    }
}
