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
package com.codename1.payment.terminal;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/// A transport that records each request and answers from a script, at
/// once and on the calling thread.
public final class ScriptedTransport implements TerminalTransport {
    /// One recorded request.
    public static final class Sent {
        public final String method;
        public final String url;
        public final Map<String, String> headers;
        public final String body;

        public Sent(String method, String url, Map<String, String> headers, String body) {
            this.method = method;
            this.url = url;
            this.headers = headers;
            this.body = body;
        }
    }

    public final List<Sent> sent = new ArrayList<Sent>();
    private final List<Object[]> answers = new ArrayList<Object[]>();

    /// Queues the answer to the next request.
    public ScriptedTransport answer(int status, String body) {
        answers.add(new Object[] {Integer.valueOf(status), body});
        return this;
    }

    /// Queues a transport error (no HTTP answer) for the next request.
    public ScriptedTransport drop() {
        answers.add(null);
        return this;
    }

    @Override
    public void send(String method, String url, Map<String, String> headers, String contentType,
            String body, Callback callback) {
        sent.add(new Sent(method, url, headers, body));
        if (answers.isEmpty()) {
            callback.onError(new java.io.IOException("no scripted answer for " + url));
            return;
        }
        Object[] a = answers.remove(0);
        if (a == null) {
            callback.onError(new java.io.IOException("connection dropped"));
            return;
        }
        callback.onResponse(((Integer) a[0]).intValue(), (String) a[1]);
    }
}
