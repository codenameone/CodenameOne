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
package com.codename1.tools.advisor;

import java.io.IOException;
import java.net.HttpURLConnection;
import java.net.Inet6Address;
import java.net.InetAddress;
import java.net.URL;
import java.net.URLConnection;
import java.util.List;

/// The rules that need the network. They run only when asked, because their answer depends on
/// the moment and every other row of the report does not.
final class NetworkRules {
    private static final String[] IDS = {"URL-UNREACHABLE", "HOST-UNRESOLVED", "NO-IPV6"};
    private static final int TIMEOUT = 10000;

    private NetworkRules() {
    }

    static void skip(Findings out) {
        for (String id : IDS) {
            out.notChecked(id, "The advisor uses no network unless asked.", "Run it with -Dadvisor.network=true.");
        }
    }

    static void run(Findings out, List<String> urls, List<String> hosts) {
        for (String u : urls) {
            int code = fetch(u);
            if (code < 200 || code >= 300) {
                out.blocker(IDS[0], u, "It answers " + (code < 0 ? "nothing." : "HTTP " + code + '.'),
                        "Publish the page, and let it be read without signing in.");
            }
        }
        if (urls.isEmpty()) {
            out.notChecked(IDS[0], "No address is known.", "Put them in cn1-metadata, or pass -Dadvisor.urls=<url>,<url>.");
        }
        out.settle(IDS[0], "Fetched " + urls.size() + " addresses.");
        int asked = 0;
        int resolved = 0;
        for (String h : hosts) {
            if (isOf(h, "example.com") || isOf(h, "w3.org") || isOf(h, "codenameone.com")) {
                continue;
            }
            asked++;
            try {
                boolean six = false;
                for (InetAddress a : InetAddress.getAllByName(h)) {
                    six |= a instanceof Inet6Address;
                }
                resolved++;
                if (!six) {
                    out.note(IDS[2], h, "The host has no IPv6 address. Apple's network still reaches it by name.",
                            "Check that the server does not refuse a translated address, or publish an IPv6 one.");
                }
            } catch (IOException e) {
                out.warning(IDS[1], h, "The host does not exist, so the reviewer sees an application that does not work.",
                        "Correct the name, or deploy the server.");
            }
        }
        if (asked == 0) {
            out.notApplicable(IDS[1], "The application names no host of its own.");
            out.notApplicable(IDS[2], "The application names no host of its own.");
        } else if (resolved == 0) {
            out.notChecked(IDS[2], "No host was found, so none was asked for an IPv6 address.",
                    "Correct the names first, then run this again.");
        }
        out.settle(IDS[1], "Looked up " + resolved + " hosts.");
        out.settle(IDS[2], "Looked up " + resolved + " hosts.");
    }

    /// What the page answers at the end of its redirects, or -1. The JDK does not follow one from
    /// http to https, so they are followed here.
    private static int fetch(String u) {
        try {
            URL url = new URL(u);
            int code = -1;
            for (int hop = 0; hop < 10; hop++) {
                URLConnection opened = url.openConnection();
                if (url.getHost().isEmpty() || !(opened instanceof HttpURLConnection)) {
                    return -1;
                }
                HttpURLConnection c = (HttpURLConnection) opened;
                c.setInstanceFollowRedirects(false);
                c.setConnectTimeout(TIMEOUT);
                c.setReadTimeout(TIMEOUT);
                c.setRequestProperty("User-Agent", "AppAdvisor");
                code = c.getResponseCode();
                String next = c.getHeaderField("Location");
                c.disconnect();
                if (code < 300 || code >= 400 || next == null) {
                    return code;
                }
                url = new URL(url, next);
            }
            return code;
        } catch (IOException | RuntimeException e) { // NOPMD AvoidCatchingGenericException - the JDK's for a bad port
            return -1;
        }
    }

    /// Whether `host` is `domain` or within it.
    private static boolean isOf(String host, String domain) {
        return host.equals(domain) || host.endsWith('.' + domain);
    }
}
