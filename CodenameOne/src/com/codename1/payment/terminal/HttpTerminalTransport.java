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

import com.codename1.impl.HandlesSilentFailure;
import com.codename1.io.ConnectionRequest;
import com.codename1.io.NetworkManager;
import com.codename1.io.Util;
import com.codename1.ui.CN;
import java.io.IOException;
import java.io.InputStream;
import java.util.Map;

/// The default [TerminalTransport], over [ConnectionRequest].
///
/// Error statuses are answered like any other: a provider's error body is
/// what says why a request failed, so it is read and handed on rather than
/// turned into a dialog.
public class HttpTerminalTransport implements TerminalTransport {
    private int timeout = 180000;
    private boolean insecure;

    /// The read timeout in milliseconds. Defaults to three minutes, because
    /// a synchronous terminal request is answered only once the customer has
    /// tapped (Adyen's `/sync` waits up to 150 seconds).
    ///
    /// #### Parameters
    ///
    /// - `timeout`: the timeout in milliseconds
    public void setTimeout(int timeout) {
        this.timeout = timeout;
    }

    /// Skips the platform's certificate check, for a terminal on the shop's
    /// network whose certificate names no host a device can verify. Only for
    /// a protocol that authenticates its messages itself, as Adyen's local
    /// Terminal API does with its shared key: without that, anyone on the
    /// network could answer in the terminal's place.
    ///
    /// #### Parameters
    ///
    /// - `insecure`: true to skip the check
    public void setInsecure(boolean insecure) {
        this.insecure = insecure;
    }

    /// Makes sure a request can run while a long one holds a network thread.
    /// Adyen's `/sync` payment stays open until the customer taps; with the
    /// default single network thread, the abort that cancels it would wait
    /// behind it and arrive only after the payment had ended, and every other
    /// request of the app would wait too. Raises the thread count to two,
    /// only while the queue is idle, because restarting the threads drops
    /// whatever they are running. The count stays at two afterwards.
    ///
    /// #### Returns
    ///
    /// true when two or more network threads are running
    public boolean prepareForLongRequest() {
        NetworkManager nm = NetworkManager.getInstance();
        if (nm.getThreadCount() >= 2) {
            return true;
        }
        if (!nm.isQueueIdle()) {
            return false;
        }
        nm.updateThreadCount(2);
        return true;
    }

    @Override
    public void send(String method, String url, Map<String, String> headers,
            String contentType, String body, final Callback callback) {
        Request req = new Request(callback);
        req.setUrl(url);
        req.setPost("POST".equals(method));
        req.setHttpMethod(method);
        req.setReadResponseForErrors(true);
        req.setFailSilently(true);
        req.setDuplicateSupported(true);
        req.setTimeout(timeout);
        req.setInsecure(insecure);
        req.setReadTimeout(timeout);
        for (Map.Entry<String, String> h : headers.entrySet()) {
            req.addRequestHeader(h.getKey(), h.getValue());
        }
        if (body != null) {
            if (contentType != null) {
                req.setContentType(contentType);
            }
            req.setRequestBody(body);
        }
        NetworkManager.getInstance().addToQueue(req);
    }

    /// One terminal request. Equal only to itself: two requests to the same
    /// URL are two payments, never a duplicate to merge.
    private static final class Request extends ConnectionRequest implements HandlesSilentFailure {
        private final Callback callback;
        private String responseBody = "";
        private boolean answered;

        Request(Callback callback) {
            this.callback = callback;
        }

        @Override
        protected void readResponse(InputStream input) throws IOException {
            responseBody = Util.readToString(input, "UTF-8");
        }

        @Override
        protected void handleErrorResponseCode(int code, String message) {
            // Answered in postResponse with the body; no dialog.
        }

        @Override
        protected void handleException(final Exception err) {
            if (answered) {
                return;
            }
            answered = true;
            CN.callSerially(new Runnable() {
                @Override
                public void run() {
                    callback.onError(err);
                }
            });
        }

        @Override
        protected void postResponse() {
            if (answered) {
                return;
            }
            answered = true;
            callback.onResponse(getResponseCode(), responseBody);
        }

        @Override
        public boolean equals(Object o) {
            return o == this;
        }

        @Override
        public int hashCode() {
            return System.identityHashCode(this);
        }
    }
}
