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

package com.codenameone.examples.hellocodenameone.tests;

import com.codename1.io.ConnectionRequest;
import com.codename1.io.NetworkManager;
import com.codename1.io.Util;
import com.codename1.ui.Display;
import com.codenameone.examples.hellocodenameone.tests.backend.BackendClientTest;
import java.io.IOException;
import java.io.InputStream;

/// A cross-origin ConnectionRequest in the browser reaches its server through
/// the page's CORS proxy, end to end.
///
/// The browser harness (scripts/javascript_browser_harness.py) serves the page
/// under /myapp/ with the cn1-cors-proxy-config.js a real build writes, runs a
/// second origin that sends no CORS headers, and passes that origin's URL as
/// the page's cn1CorsProbe query parameter. Fetched directly, a browser
/// refuses the response; the CI browser runs with --disable-web-security, so
/// that origin also answers a different body unless the request came through
/// the harness proxy. The expected body only arrives here if the port read
/// window.cn1CORSProxyURL and sent the request to
/// /myapp/cn1-cors-proxy?_target=... on the page's own origin. The harness also
/// fails the run when its proxy recorded no hit for that URL.
///
/// Browser only: no other port has a CORS policy or that harness.
public class CorsProxyRoutingTest extends BaseTest {
    static final String EXPECTED_BODY = "cn1-cors-proxy-ok";

    @Override
    public boolean runTest() {
        if (!"HTML5".equals(Display.getInstance().getPlatformName())) {
            done();
            return true;
        }
        String target = probeUrl(Display.getInstance().getProperty("browser.window.location.href", ""));
        if (target == null) {
            fail("no cn1CorsProbe parameter on the page URL; the browser harness sets it");
            return false;
        }
        ConnectionRequest request = new ProbeRequest(target);
        request.setUrl(target);
        request.setPost(false);
        request.setFailSilently(true);
        request.setTimeout(30000);
        NetworkManager.getInstance().addToQueue(request);
        return true;
    }

    @Override
    public boolean shouldTakeScreenshot() {
        return false;
    }

    static String probeUrl(String href) {
        if (href == null) {
            return null;
        }
        String key = "cn1CorsProbe=";
        int at = href.indexOf("?" + key);
        if (at < 0) {
            at = href.indexOf("&" + key);
        }
        if (at < 0) {
            return null;
        }
        int start = at + 1 + key.length();
        int end = href.indexOf('&', start);
        int hash = href.indexOf('#', start);
        if (end < 0 || (hash >= 0 && hash < end)) {
            end = hash;
        }
        String value = Util.decode(end < 0 ? href.substring(start) : href.substring(start, end), "UTF-8", false);
        return value.length() == 0 ? null : value;
    }

    /// Reports its own errors, so the app's network error listener does not
    /// swallow a failure (see BackendClientTest.ReportsOwnErrors).
    private final class ProbeRequest extends ConnectionRequest implements BackendClientTest.ReportsOwnErrors {
        private final String target;
        private String body;

        ProbeRequest(String target) {
            this.target = target;
        }

        @Override
        protected void readResponse(InputStream input) throws IOException {
            body = new String(Util.readInputStream(input), "UTF-8");
        }

        @Override
        protected void postResponse() {
            if (EXPECTED_BODY.equals(body)) {
                done();
            } else {
                fail("cross-origin request to " + target + " answered [" + body
                        + "], not the target's body; it was not routed through the CORS proxy");
            }
        }

        @Override
        protected void handleErrorResponseCode(int code, String message) {
            fail("cross-origin request to " + target + " failed with HTTP " + code + " " + message);
        }

        @Override
        protected void handleException(Exception err) {
            fail("cross-origin request to " + target + " failed (CORS, so not proxied?): " + err);
        }
    }
}
