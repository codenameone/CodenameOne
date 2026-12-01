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

import com.codename1.io.ConnectionRequest;
import com.codename1.io.NetworkManager;
import com.codename1.io.Util;
import com.codename1.ui.CN;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.util.HashMap;
import java.util.Iterator;
import java.util.Map;

/// The default [FirestoreTransport], built on [ConnectionRequest].
public class ConnectionRequestTransport implements FirestoreTransport {
    private int timeout = 60000;

    /// Sets the connection timeout.
    ///
    /// #### Parameters
    ///
    /// - `timeout`: the timeout in milliseconds
    public void setTimeout(int timeout) {
        this.timeout = timeout;
    }

    @Override
    public void send(String method, String url, Map<String, String> headers, String body, ResponseHandler handler) {
        Req r = new Req(handler, body);
        r.setUrl(url);
        r.setPost(body != null);
        r.setHttpMethod(method);
        r.setTimeout(timeout);
        r.setReadResponseForErrors(true);
        r.setFailSilently(true);
        r.setDuplicateSupported(true);
        if (headers != null) {
            Iterator<Map.Entry<String, String>> it = headers.entrySet().iterator();
            while (it.hasNext()) {
                Map.Entry<String, String> e = it.next();
                if ("Content-Type".equalsIgnoreCase(e.getKey())) {
                    r.setContentType(e.getValue());
                } else {
                    r.addRequestHeader(e.getKey(), e.getValue());
                }
            }
        }
        NetworkManager.getInstance().addToQueue(r);
    }

    private static final class Req extends ConnectionRequest {
        private final ResponseHandler handler;
        private final String body;
        private final Map<String, String> respHeaders = new HashMap<String, String>();
        private String text = "";
        private int status;
        private boolean done;

        Req(ResponseHandler handler, String body) {
            this.handler = handler;
            this.body = body;
        }

        @Override
        protected void readHeaders(Object connection) throws IOException {
            super.readHeaders(connection);
            String sid = getHeader(connection, "X-HTTP-Session-Id");
            if (sid != null) {
                respHeaders.put("X-HTTP-Session-Id", sid);
            }
        }

        @Override
        protected void buildRequestBody(OutputStream os) throws IOException {
            if (body != null) {
                os.write(body.getBytes("UTF-8"));
            }
        }

        @Override
        protected void handleErrorResponseCode(int code, String message) {
            status = code;
        }

        @Override
        protected void readResponse(InputStream input) throws IOException {
            text = new String(Util.readInputStream(input), "UTF-8");
        }

        @Override
        protected void handleException(Exception err) {
            final String msg = String.valueOf(err);
            CN.callSerially(new Runnable() {
                @Override
                public void run() {
                    finish(0, msg);
                }
            });
        }

        @Override
        protected void postResponse() {
            finish(status == 0 ? getResponseCode() : status, text);
        }

        @Override
        public boolean equals(Object o) {
            return super.equals(o);
        }

        @Override
        public int hashCode() {
            return super.hashCode();
        }

        void finish(int code, String t) {
            if (done) {
                return;
            }
            done = true;
            handler.onResponse(code, t == null ? "" : t, respHeaders);
        }
    }
}
