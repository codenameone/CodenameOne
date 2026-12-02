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
package com.codename1.backend.security.oauth2.server.authorization;

import com.codename1.backend.Tasks;
import com.codename1.backend.Web;
import com.codename1.backend.security.oauth2.core.OAuth2Parameters;
import java.util.ArrayList;
import java.util.List;

/// Posts logout tokens with the runtime's HTTP client, on a background
/// thread: the user's sign-out does not wait on a client, and a client that
/// is down is logged, not retried.
final class WebBackChannelLogoutSender implements BackChannelLogoutSender {
    @Override
    public void send(final String uri, final String logoutToken) {
        Tasks.virtual(new Delivery(uri, logoutToken));
    }

    private static final class Delivery implements Runnable {
        private final String uri;
        private final String logoutToken;

        Delivery(String uri, String logoutToken) {
            this.uri = uri;
            this.logoutToken = logoutToken;
        }

        @Override
        public void run() {
            List<String> headers = new ArrayList<String>();
            headers.add("Content-Type: application/x-www-form-urlencoded");
            try {
                Web.Result result = Web.request("POST", uri, headers,
                        OAuth2Parameters.utf8("logout_token=" + OAuth2Parameters.encode(logoutToken)));
                if (!result.isSuccess()) {
                    System.err.println("cn1: back-channel logout to " + uri + " answered "
                            + result.getStatus());
                }
            } catch (java.io.IOException | RuntimeException failed) {
                System.err.println("cn1: back-channel logout to " + uri + " failed: "
                        + failed.getMessage());
            }
        }
    }
}
