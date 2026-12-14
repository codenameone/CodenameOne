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

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;

/// The same-origin proxy a Codename One JavaScript client uses to reach hosts
/// that send no CORS headers, served by the backend when
/// `cn1.corsProxy.enabled=true` is in the module's `application.properties`.
///
/// It speaks the protocol of the proxy the JavaScript build packages
/// (`maven/parparvm/src/proxy/CORSProxy.java.template`), which the port's
/// network layer is written against:
///
/// - the destination is the `_target` query parameter, an absolute http(s) URL;
/// - the client's `X-CN1-Cookie` goes upstream as `Cookie`, and the upstream's
///   `Set-Cookie` and `Location` come back as `X-CN1-Set-Cookie` and
///   `X-CN1-Location`, which a browser would otherwise hide or act on;
/// - an answer outside 2xx (304 aside) is a 200 carrying the real status in
///   `X-CN1-Status`; redirects are handed back, never followed;
/// - `Origin` and `Referer` are not sent upstream, and the upstream's
///   `Content-Security-Policy` is not passed back.
///
/// It is served at `cn1-cors-proxy` under `cn1.webapp.path`, beside the web
/// build, which is where the build's default proxy URL -- resolved against the
/// page -- points.
///
/// `cn1.corsProxy.allowedTargets` limits the destinations: a comma-separated
/// list of origins (`https://api.example.com`), host names and `*.suffix`
/// patterns, matched as the packaged proxy matches `javascript.proxy.allowedTargets`.
/// Without it any public host can be reached, which makes the server an open
/// proxy, and the start-up log says so. Loopback, private, link-local and
/// unspecified address literals and `localhost` are refused then, so the open
/// proxy is not also a way into the server's own network -- a cloud metadata
/// endpoint, an internal admin port. A host NAME that resolves to such an
/// address is not caught by that (DNS rebinding); set the allow list for any
/// deployment that is reachable from the Internet.
final class CorsProxyRoute implements HttpServer.Handler {
    static final String ENABLED = "cn1.corsProxy.enabled";
    static final String ALLOWED_TARGETS = "cn1.corsProxy.allowedTargets";
    static final String ENDPOINT = "cn1-cors-proxy";

    private final String path;
    private final List allowed;
    private final WebClient client;

    CorsProxyRoute(String path, List allowed, WebClient client) {
        this.path = path;
        this.allowed = allowed;
        this.client = client;
    }

    /// The route the configuration asks for, or null when it is off.
    static CorsProxyRoute fromConfig(Config config) throws IOException {
        if (!config.getBoolean(ENABLED, false)) {
            return null;
        }
        String base = config.get(Config.WEBAPP_PATH, "/");
        if (base == null || base.trim().length() == 0) {
            base = "/";
        }
        base = base.trim();
        if (!base.startsWith("/")) {
            base = "/" + base;
        }
        if (!base.endsWith("/")) {
            base = base + "/";
        }
        return new CorsProxyRoute(base + ENDPOINT, parse(config.get(ALLOWED_TARGETS, "")), null);
    }

    /// Whether any public host can be reached, for the start-up warning.
    boolean isOpen() {
        return allowed.isEmpty();
    }

    String path() {
        return path;
    }

    static List parse(String csv) {
        List out = new ArrayList();
        if (csv == null) {
            return out;
        }
        int start = 0;
        while (start <= csv.length()) {
            int comma = csv.indexOf(',', start);
            int end = comma < 0 ? csv.length() : comma;
            String value = csv.substring(start, end).trim();
            while (value.endsWith("/")) {
                value = value.substring(0, value.length() - 1);
            }
            if (value.length() > 0) {
                out.add(HttpProxy.asciiLower(value));
            }
            if (comma < 0) {
                break;
            }
            start = comma + 1;
        }
        return out;
    }

    @Override
    public HttpServer.Response handle(HttpServer.Request request) throws Exception {
        String requested = request.getTarget();
        int query = requested.indexOf('?');
        String requestPath = query < 0 ? requested : requested.substring(0, query);
        if (!path.equals(requestPath)) {
            return null;
        }
        String target = request.queryParam("_target");
        String url = normalize(target);
        String host = url == null ? null : HttpProxy.hostOf(url);
        if (host == null) {
            return HttpServer.Response.text(400, "Invalid _target");
        }
        if (!isAllowed(url, host)) {
            return HttpServer.Response.text(403, "Target is not allowed");
        }
        HttpProxy proxy = new HttpProxy(url)
                .setForwardedHeaders(false)
                // The page shares this server's origin, so the browser attaches
                // the server's OWN cookies -- its session -- to every proxied
                // request. Those must never reach a third-party host; only what
                // the client put in X-CN1-Cookie is sent there.
                .dropRequestHeader("cookie")
                .renameRequestHeader("X-CN1-Cookie", "Cookie")
                .renameResponseHeader("Set-Cookie", "X-CN1-Set-Cookie")
                .renameResponseHeader("Location", "X-CN1-Location")
                .dropRequestHeader("origin")
                .dropRequestHeader("referer")
                .dropResponseHeader("content-security-policy")
                .foldErrorStatus();
        if (client != null) {
            proxy.setClient(client);
        }
        // The answer is served from THIS server's origin, so it must never run
        // as this server's page: a proxied text/html with script, navigated to
        // directly, would otherwise execute with the backend origin's
        // privileges. `sandbox` gives the document an opaque origin and no
        // scripts; the JavaScript port reads the body through XHR, which a CSP
        // on the response does not affect. `no-store` keeps the browser from
        // answering one X-CN1-Cookie identity with another's cached body: its
        // cache keys on the Cookie it sends, which is this server's, not the
        // upstream identity. Lower case, the key the relayed upstream headers
        // are stored under, so these replace theirs instead of doubling them.
        return proxy.forward(request, url)
                .header("content-security-policy", "sandbox")
                .header("x-content-type-options", "nosniff")
                .header("cache-control", "no-store");
    }

    /// `target` with its scheme folded to lower case, or null when it is not an
    /// absolute http(s) URL.
    static String normalize(String target) {
        if (target == null) {
            return null;
        }
        // Plain http targets stay allowed, credentials included: the client named
        // the scheme, and on every other port the same request goes out in the
        // clear directly from the device. The proxy adds no exposure the app's
        // own URL choice did not; an app that needs encryption uses https.
        if (target.regionMatches(true, 0, "http://", 0, 7)) {
            return "http://" + target.substring(7);
        }
        if (target.regionMatches(true, 0, "https://", 0, 8)) {
            return "https://" + target.substring(8);
        }
        return null;
    }

    boolean isAllowed(String url, String hostAndPort) {
        String host = stripPort(hostAndPort);
        if (allowed.isEmpty()) {
            // Not pinned to the checked address: the connection resolves again
            // (see resolvesInternal). Pinning would mean dialling an address while
            // keeping Host and the TLS server name, which WebClient does not do;
            // the open mode is a convenience for development, and the allow list
            // is the production answer, as the class comment says.
            return !isInternal(host) && !resolvesInternal(host);
        }
        String origin = url.substring(0, url.indexOf("://") + 3) + hostAndPort;
        for (int i = 0; i < allowed.size(); i++) { //NOPMD ForLoopCanBeForeach - raw List, an iterator per request for nothing
            String pattern = (String) allowed.get(i);
            if (pattern.startsWith("*.")) {
                if (host.endsWith(pattern.substring(1))) {
                    return true;
                }
            } else if (pattern.indexOf("://") >= 0) {
                if (origin.equals(pattern)) {
                    return true;
                }
            } else if (host.equals(pattern) || hostAndPort.equals(pattern)) {
                return true;
            }
        }
        return false;
    }

    static String stripPort(String hostAndPort) {
        if (hostAndPort.startsWith("[")) {
            int close = hostAndPort.indexOf(']');
            return close < 0 ? hostAndPort : hostAndPort.substring(0, close + 1);
        }
        int colon = hostAndPort.lastIndexOf(':');
        return colon < 0 ? hostAndPort : hostAndPort.substring(0, colon);
    }

    /// Whether `host` (lower case, no port) names this machine or a private
    /// network by its address literal, or is `localhost`.
    static boolean isInternal(String rawHost) {
        String host = rawHost;
        while (host.endsWith(".")) {
            host = host.substring(0, host.length() - 1);
        }
        if (host.length() == 0 || "localhost".equals(host) || host.endsWith(".localhost")) {
            return true;
        }
        if (host.startsWith("[")) {
            // An open proxy has no business reaching an IPv6 literal: there are
            // too many spellings of an internal one (::1, 0::1, ::127.0.0.1,
            // mapped forms) to enumerate safely.
            return true;
        }
        int[] octets = ipv4(host);
        if (octets == null) {
            // No real top-level domain is numeric, so a host whose last label
            // is digits or 0x... is an address in a spelling the resolver
            // accepts and this parser does not: 127.1, 2130706433, 0x7f.0.0.1.
            String last = host.substring(host.lastIndexOf('.') + 1);
            return last.startsWith("0x") || isDigits(last);
        }
        for (int i = 0; i < 4; i++) {
            // 0177 is octal 127 to inet_aton; only canonical octets are read.
            if (String.valueOf(octets[i]).length() != octetLength(host, i)) {
                return true;
            }
        }
        int a = octets[0];
        int b = octets[1];
        return a == 0 || a == 10 || a == 127 || (a == 169 && b == 254)
                || (a == 172 && b >= 16 && b <= 31) || (a == 192 && b == 168)
                || (a == 100 && b >= 64 && b <= 127);
    }

    private static boolean isDigits(String s) {
        if (s.length() == 0) {
            return false;
        }
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            if (c < '0' || c > '9') {
                return false;
            }
        }
        return true;
    }

    /// The number of characters of octet `index` of a dotted quad.
    private static int octetLength(String host, int index) {
        int start = 0;
        for (int i = 0; i < index; i++) {
            start = host.indexOf('.', start) + 1;
        }
        int end = host.indexOf('.', start);
        return (end < 0 ? host.length() : end) - start;
    }

    /// Whether the name resolves to an address [#isInternalAddress] refuses, or
    /// does not resolve. This catches names such as `127.0.0.1.nip.io`. It does
    /// not stop DNS rebinding, since the request resolves the name again, which
    /// is why a deployment reachable from the Internet sets the allow list.
    static boolean resolvesInternal(String host) {
        try {
            java.net.InetAddress[] all = java.net.InetAddress.getAllByName(host);
            if (all.length == 0) {
                return true;
            }
            for (int i = 0; i < all.length; i++) { //NOPMD ForLoopCanBeForeach - kept indexed like the loop above
                if (isInternalAddress(all[i].getAddress())) {
                    return true;
                }
            }
            return false;
        } catch (IOException unresolved) {
            return true;
        }
    }

    /// Loopback, unspecified, private, link-local, shared (CGNAT), multicast,
    /// IPv6 unique-local, and the IPv4-mapped or -compatible forms of those.
    static boolean isInternalAddress(byte[] a) {
        if (a == null) {
            return true;
        }
        if (a.length == 4) {
            int b0 = a[0] & 0xff;
            int b1 = a[1] & 0xff;
            return b0 == 0 || b0 == 10 || b0 == 127 || b0 >= 224 || (b0 == 169 && b1 == 254)
                    || (b0 == 172 && b1 >= 16 && b1 <= 31) || (b0 == 192 && b1 == 168)
                    || (b0 == 100 && b1 >= 64 && b1 <= 127);
        }
        if (a.length != 16) {
            return true;
        }
        boolean zeroPrefix = true;
        for (int i = 0; i < 10; i++) {
            zeroPrefix &= a[i] == 0;
        }
        boolean mapped = a[10] == (byte) 0xff && a[11] == (byte) 0xff;
        if (zeroPrefix && (mapped || (a[10] == 0 && a[11] == 0))) {
            // ::, ::1, ::a.b.c.d and ::ffff:a.b.c.d all carry an IPv4 meaning.
            byte[] v4 = {a[12], a[13], a[14], a[15]};
            return isInternalAddress(v4) || (!mapped && a[12] == 0);
        }
        int first = a[0] & 0xff;
        return first == 0xff || (first & 0xfe) == 0xfc
                || (first == 0xfe && (a[1] & 0xc0) == 0x80);
    }

    /// The four octets of a dotted-decimal IPv4 literal, or null.
    private static int[] ipv4(String host) {
        int[] out = new int[4];
        int part = 0;
        int value = -1;
        for (int i = 0; i <= host.length(); i++) {
            char c = i < host.length() ? host.charAt(i) : '.';
            if (c >= '0' && c <= '9') {
                value = (value < 0 ? 0 : value * 10) + (c - '0');
                if (value > 255) {
                    return null;
                }
            } else if (c == '.' && value >= 0 && part < 4) {
                out[part++] = value;
                value = -1;
            } else {
                return null;
            }
        }
        return part == 4 ? out : null;
    }
}
