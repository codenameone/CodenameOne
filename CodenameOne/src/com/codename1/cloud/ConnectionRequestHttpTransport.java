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
package com.codename1.cloud;

import com.codename1.impl.HandlesSilentFailure;
import com.codename1.io.ConnectionRequest;
import com.codename1.io.NetworkManager;
import com.codename1.io.Util;
import com.codename1.ui.CN;
import com.codename1.util.StringUtil;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.util.HashMap;
import java.util.Iterator;
import java.util.Map;

/// The default `CloudHttpTransport`, built on `ConnectionRequest` and the
/// `NetworkManager` queue.
public class ConnectionRequestHttpTransport implements CloudHttpTransport {
    private int timeout = 60000;

    /// Sets the request timeout in milliseconds. The default is 60 seconds.
    ///
    /// #### Parameters
    ///
    /// - `timeout`: the timeout in milliseconds
    public void setTimeout(int timeout) {
        this.timeout = timeout;
    }

    @Override
    public void send(String method, String url, Map<String, String> headers, byte[] body, Handler handler) {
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

    private static final class Req extends ConnectionRequest implements HandlesSilentFailure {
        private final Handler handler;
        private final byte[] body;
        private Map<String, String> respHeaders = new HashMap<String, String>();
        private byte[] data = new byte[0];
        private int status;
        private boolean done;

        Req(Handler handler, byte[] body) {
            this.handler = handler;
            this.body = body;
        }

        @Override
        protected void readHeaders(Object connection) throws IOException {
            super.readHeaders(connection);
            Map<String, String> read = new HashMap<String, String>();
            String[] names = getHeaderFieldNames(connection);
            if (names != null) {
                for (String e : names) {
                    if (e != null) {
                        String v = getHeader(connection, e);
                        if (v != null) {
                            read.put(StringUtil.asciiLowerCase(e), v);
                        }
                    }
                }
            }
            // Whole, since a timeout is told on another thread.
            respHeaders = read;
        }

        @Override
        protected void buildRequestBody(OutputStream os) throws IOException {
            if (body != null) {
                os.write(body);
            }
        }

        @Override
        protected void handleErrorResponseCode(int code, String message) {
            status = code;
        }

        @Override
        protected void readResponse(InputStream input) throws IOException {
            data = Util.readInputStream(input);
        }

        @Override
        protected void handleException(Exception err) {
            // Status 0 with the error text as the body, so the caller's
            // exception says why the request never reached the server. A status the
            // server refused with stands, also when the rest was lost. Not by way
            // of the fields: the network thread can still be reading an answer.
            CN.callSerially(new Finisher(this, status, StringUtil.getBytes(String.valueOf(err)), respHeaders));
        }

        @Override
        protected void postResponse() {
            finish(status == 0 ? getResponseCode() : status, data, respHeaders);
        }

        @Override
        public boolean equals(Object o) { //NOPMD UselessOverridingMethod - declared so SpotBugs sees equals/hashCode on a subclass that adds fields (EQ_DOESNT_OVERRIDE_EQUALS); identity is the intent
            return super.equals(o);
        }

        @Override
        public int hashCode() { //NOPMD UselessOverridingMethod - declared so SpotBugs sees equals/hashCode on a subclass that adds fields (EQ_DOESNT_OVERRIDE_EQUALS); identity is the intent
            return super.hashCode();
        }

        void finish(int code, byte[] content, Map<String, String> headers) {
            if (done) {
                return;
            }
            done = true;
            handler.onResponse(code, content == null ? new byte[0] : content, headers);
        }
    }

    private static final class Finisher implements Runnable {
        private final Req req;
        private final int code;
        private final byte[] content;
        private final Map<String, String> headers;

        Finisher(Req req, int code, byte[] content, Map<String, String> headers) {
            this.req = req;
            this.code = code;
            this.content = content;
            this.headers = headers;
        }

        @Override
        public void run() {
            req.finish(code, content, headers);
        }
    }
}
