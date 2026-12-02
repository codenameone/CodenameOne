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

import com.codename1.io.JSONParser;
import com.codename1.util.AsyncResource;
import com.codename1.util.StringUtil;
import com.codename1.util.SuccessCallback;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStreamReader;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/// Helpers shared by the REST clients: JSON bodies and the response handlers.
/// UTF-8 conversion is `com.codename1.util.StringUtil`, URL encoding
/// `com.codename1.io.Util#encodeUriComponent(String)` and JSON member reads
/// `com.codename1.mapping.JsonValues`.
public final class CloudHttp {
    private CloudHttp() {
    }

    /// Serializes a map or list to JSON bytes.
    ///
    /// #### Parameters
    ///
    /// - `value`: a `Map` or `List`
    ///
    /// #### Returns
    ///
    /// the UTF-8 JSON
    public static byte[] toJson(Object value) {
        if (value instanceof Map) {
            return StringUtil.getBytes(JSONParser.toJson((Map) value));
        }
        if (value instanceof List) {
            Map<String, Object> m = new HashMap<String, Object>();
            m.put("v", value);
            String s = JSONParser.toJson(m);
            int start = s.indexOf('[');
            int end = s.lastIndexOf(']');
            return StringUtil.getBytes(s.substring(start, end + 1));
        }
        return StringUtil.getBytes("null");
    }

    /// Parses a JSON response. A top level array is returned under the key `root`.
    ///
    /// #### Parameters
    ///
    /// - `body`: the response body
    ///
    /// #### Returns
    ///
    /// the parsed map, empty when the body is empty or invalid
    public static Map<String, Object> parseJson(byte[] body) {
        // Kept as a delegate rather than inlined at every caller: the handlers
        // need an empty map (never null, never an exception) for 204 bodies.
        try {
            return parseTyped(body);
        } catch (IOException ex) {
            return new HashMap<String, Object>();
        }
    }

    /// Parses JSON with typed values whatever the global `JSONParser`
    /// defaults are: booleans as `Boolean`, integers as `Long`, and a JSON
    /// null kept as a key mapped to null. Blank input answers an empty map.
    static Map<String, Object> parseTyped(byte[] body) throws IOException {
        if (body == null || isBlank(body)) {
            return new HashMap<String, Object>();
        }
        JSONParser p = new JSONParser();
        p.setIncludeNullsInstance(true);
        p.setUseBooleanInstance(true);
        p.setUseLongsInstance(true);
        return p.parseJSON(new InputStreamReader(new ByteArrayInputStream(body), "UTF-8"));
    }

    private static boolean isBlank(byte[] body) {
        for (int i = 0; i < body.length; i++) {
            byte b = body[i];
            if (b != ' ' && b != '\t' && b != '\n' && b != '\r') {
                return false;
            }
        }
        return true;
    }

    /// Parses a JSON array response into a list of objects.
    ///
    /// #### Parameters
    ///
    /// - `body`: the response body
    ///
    /// #### Returns
    ///
    /// the rows, empty when the body holds no objects
    public static List<Map<String, Object>> parseJsonArray(byte[] body) {
        Map<String, Object> m = parseJson(body);
        List<Map<String, Object>> out = new ArrayList<Map<String, Object>>();
        Object root = m.get("root");
        if (root instanceof List) {
            List l = (List) root;
            for (int i = 0; i < l.size(); i++) {
                Object o = l.get(i);
                if (o instanceof Map) {
                    out.add((Map<String, Object>) o);
                }
            }
        } else if (!m.isEmpty()) {
            out.add(m);
        }
        return out;
    }

    /// Completes `out` with an error when `status` is not a 2xx code.
    ///
    /// #### Parameters
    ///
    /// - `out`: the result to fail
    ///
    /// - `status`: the HTTP status
    ///
    /// - `body`: the response body
    ///
    /// #### Returns
    ///
    /// true when the status was an error and `out` was failed
    public static boolean failed(AsyncResource<?> out, int status, byte[] body) {
        if (status >= 200 && status < 300) {
            return false;
        }
        out.error(new CloudHttpException(status, body == null ? "" : StringUtil.newString(body)));
        return true;
    }

    /// A handler that completes `out` with the parsed JSON object of a 2xx response.
    ///
    /// #### Parameters
    ///
    /// - `out`: the result
    ///
    /// #### Returns
    ///
    /// the handler
    public static CloudHttpTransport.Handler jsonHandler(AsyncResource<Map<String, Object>> out) {
        return new ResultHandler(out, 0);
    }

    /// A handler that completes `out` with the body of a 2xx response.
    ///
    /// #### Parameters
    ///
    /// - `out`: the result
    ///
    /// #### Returns
    ///
    /// the handler
    public static CloudHttpTransport.Handler bytesHandler(AsyncResource<byte[]> out) {
        return new ResultHandler(out, 1);
    }

    /// A handler that completes `out` with true on a 2xx response.
    ///
    /// #### Parameters
    ///
    /// - `out`: the result
    ///
    /// #### Returns
    ///
    /// the handler
    public static CloudHttpTransport.Handler doneHandler(AsyncResource<Boolean> out) {
        return new ResultHandler(out, 2);
    }

    /// A handler that completes `out` with the rows of a 2xx JSON array response.
    ///
    /// #### Parameters
    ///
    /// - `out`: the result
    ///
    /// #### Returns
    ///
    /// the handler
    public static CloudHttpTransport.Handler rowsHandler(AsyncResource<List<Map<String, Object>>> out) {
        return new ResultHandler(out, 3);
    }

    /// What `#retryOn401(CloudHttpTransport.Handler, Reauthenticator)` does
    /// when a request is refused with 401: refresh the credentials, then send
    /// the same request again without another retry.
    public interface Reauthenticator {
        /// Starts refreshing the credentials.
        ///
        /// #### Returns
        ///
        /// a resource that completes when fresh credentials are in place
        AsyncResource<?> refresh();

        /// Sends the original request again with the fresh credentials, to
        /// the original handler, without retrying a second time.
        void resend();
    }

    /// Wraps a handler so that a 401 response refreshes the credentials and
    /// resends the request once. Any other status, and a 401 whose refresh
    /// fails, reaches `handler` unchanged.
    ///
    /// #### Parameters
    ///
    /// - `handler`: the handler of the original request
    /// - `auth`: refreshes the credentials and resends
    ///
    /// #### Returns
    ///
    /// the wrapping handler
    public static CloudHttpTransport.Handler retryOn401(CloudHttpTransport.Handler handler, Reauthenticator auth) {
        return new RetryOn401(handler, auth);
    }

    private static final class RetryOn401 implements CloudHttpTransport.Handler {
        private final CloudHttpTransport.Handler handler;
        private final Reauthenticator auth;

        RetryOn401(CloudHttpTransport.Handler handler, Reauthenticator auth) {
            this.handler = handler;
            this.auth = auth;
        }

        @Override
        public void onResponse(final int status, final byte[] resp, final Map<String, String> h) {
            if (status != 401) {
                handler.onResponse(status, resp, h);
                return;
            }
            AsyncResource refresh = auth.refresh();
            refresh.ready(new SuccessCallback() {
                @Override
                public void onSucess(Object value) {
                    auth.resend();
                }
            });
            refresh.except(new SuccessCallback<Throwable>() {
                @Override
                public void onSucess(Throwable t) {
                    handler.onResponse(status, resp, h);
                }
            });
        }
    }

    private static final class ResultHandler implements CloudHttpTransport.Handler {
        private final AsyncResource out;
        private final int kind;

        ResultHandler(AsyncResource out, int kind) {
            this.out = out;
            this.kind = kind;
        }

        @Override
        public void onResponse(int status, byte[] body, Map<String, String> headers) {
            if (failed(out, status, body)) {
                return;
            }
            switch (kind) {
                case 0:
                    out.complete(parseJson(body));
                    break;
                case 1:
                    out.complete(body);
                    break;
                case 2:
                    out.complete(Boolean.TRUE);
                    break;
                default:
                    out.complete(parseJsonArray(body));
                    break;
            }
        }
    }
}
