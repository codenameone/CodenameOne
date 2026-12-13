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
        return proxy.forward(request, url);
    }

    /// `target` with its scheme folded to lower case, or null when it is not an
    /// absolute http(s) URL.
    static String normalize(String target) {
        if (target == null) {
            return null;
        }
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
            return !isInternal(host);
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
    static boolean isInternal(String host) {
        if ("localhost".equals(host) || host.endsWith(".localhost")) {
            return true;
        }
        if (host.startsWith("[")) {
            String v6 = host.substring(1, host.length() - 1);
            return "::1".equals(v6) || "::".equals(v6) || v6.startsWith("fe80:") //NOPMD AvoidUsingHardCodedIP - these ARE the internal ranges refused
                    || v6.startsWith("fc") || v6.startsWith("fd") || v6.startsWith("::ffff:");
        }
        int[] octets = ipv4(host);
        if (octets == null) {
            return false;
        }
        int a = octets[0];
        int b = octets[1];
        return a == 0 || a == 10 || a == 127 || (a == 169 && b == 254)
                || (a == 172 && b >= 16 && b <= 31) || (a == 192 && b == 168)
                || (a == 100 && b >= 64 && b <= 127);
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
