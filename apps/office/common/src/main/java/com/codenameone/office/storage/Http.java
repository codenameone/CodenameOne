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
package com.codenameone.office.storage;

import com.codename1.io.ConnectionRequest;
import com.codename1.io.NetworkManager;

import java.io.IOException;
import java.io.OutputStream;
import java.util.LinkedHashMap;
import java.util.Map;

/// The few HTTP calls the cloud providers make, behind an interface so their tests can
/// answer them without a network.
public interface Http {
    /// One request.
    ///
    /// #### Parameters
    ///
    /// - `method`: `GET`, `POST`, `PUT`, `PATCH` or `DELETE`
    /// - `url`: the absolute URL
    /// - `headers`: request headers
    /// - `body`: the request body, or null
    ///
    /// #### Returns
    ///
    /// the response; a status that is not 2xx is returned, not thrown
    ///
    /// #### Throws
    ///
    /// - `IOException`: when no response arrived
    Reply send(String method, String url, Map<String, String> headers, byte[] body) throws IOException;

    /// A response: status code and body bytes.
    final class Reply {
        private final int status;
        private final byte[] body;

        /// A response.
        ///
        /// #### Parameters
        ///
        /// - `status`: the HTTP status
        /// - `body`: the body, never null
        public Reply(int status, byte[] body) {
            this.status = status;
            this.body = body == null ? new byte[0] : body;
        }

        /// The HTTP status.
        ///
        /// #### Returns
        ///
        /// the status code
        public int getStatus() {
            return status;
        }

        /// The body.
        ///
        /// #### Returns
        ///
        /// the bytes
        public byte[] getBody() {
            return body;
        }

        /// Whether the status is 2xx.
        ///
        /// #### Returns
        ///
        /// true on success
        public boolean ok() {
            return status >= 200 && status < 300;
        }
    }

    /// A request whose body is a fixed byte array.
    final class BodyRequest extends ConnectionRequest {
        private final byte[] body;

        BodyRequest(byte[] body) {
            this.body = body;
        }

        @Override
        protected void buildRequestBody(OutputStream os) throws IOException {
            if (body != null) {
                os.write(body);
            }
        }
    }

    /// The real network, through Codename One's `NetworkManager`. Blocks the calling
    /// thread (`addToQueueAndWait`), which is safe on the EDT.
    final class Network implements Http {
        @Override
        public Reply send(String method, String url, Map<String, String> headers, final byte[] body)
                throws IOException {
            final Map<String, String> h = new LinkedHashMap<String, String>(headers);
            ConnectionRequest r = new BodyRequest(body);
            r.setUrl(url);
            r.setHttpMethod(method);
            r.setPost(body != null);
            r.setFailSilently(true);
            r.setReadResponseForErrors(true);
            r.setDuplicateSupported(true);
            for (Map.Entry<String, String> e : h.entrySet()) {
                r.addRequestHeader(e.getKey(), e.getValue());
            }
            NetworkManager.getInstance().addToQueueAndWait(r);
            int code = r.getResponseCode();
            if (code <= 0) {
                throw new IOException("No response from " + url);
            }
            return new Reply(code, r.getResponseData());
        }
    }
}
