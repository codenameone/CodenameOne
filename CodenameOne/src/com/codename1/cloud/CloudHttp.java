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

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStreamReader;
import java.io.UnsupportedEncodingException;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Random;

/// Helpers shared by the REST clients: UTF-8 conversion, JSON and URL
/// component encoding.
public final class CloudHttp {
    private static final Random RANDOM = new Random(System.currentTimeMillis());

    private CloudHttp() {
    }

    /// Encodes a string as UTF-8 bytes.
    ///
    /// #### Parameters
    ///
    /// - `s`: the string
    ///
    /// #### Returns
    ///
    /// the bytes
    public static byte[] utf8(String s) {
        try {
            return s.getBytes("UTF-8");
        } catch (UnsupportedEncodingException ex) {
            throw new IllegalStateException(ex.toString());
        }
    }

    /// Decodes UTF-8 bytes.
    ///
    /// #### Parameters
    ///
    /// - `b`: the bytes, may be null
    ///
    /// #### Returns
    ///
    /// the string, empty for null
    public static String string(byte[] b) {
        if (b == null) {
            return "";
        }
        try {
            return new String(b, "UTF-8");
        } catch (UnsupportedEncodingException ex) {
            throw new IllegalStateException(ex.toString());
        }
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
            return utf8(JSONParser.toJson((Map) value));
        }
        if (value instanceof List) {
            Map<String, Object> m = new HashMap<String, Object>();
            m.put("v", value);
            String s = JSONParser.toJson(m);
            int start = s.indexOf('[');
            int end = s.lastIndexOf(']');
            return utf8(s.substring(start, end + 1));
        }
        return utf8("null");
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
        String s = string(body).trim();
        if (s.length() == 0) {
            return new HashMap<String, Object>();
        }
        try {
            JSONParser p = new JSONParser();
            p.setIncludeNullsInstance(true);
            p.setUseBooleanInstance(true);
            p.setUseLongsInstance(true);
            return p.parseJSON(new InputStreamReader(new ByteArrayInputStream(utf8(s)), "UTF-8"));
        } catch (IOException ex) {
            return new HashMap<String, Object>();
        }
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

    /// Percent-encodes a URL component as UTF-8. Only the RFC 3986
    /// unreserved characters are kept, so `/` becomes `%2F`.
    ///
    /// #### Parameters
    ///
    /// - `s`: the component
    ///
    /// #### Returns
    ///
    /// the encoded text
    public static String encodeComponent(String s) {
        byte[] b = utf8(s);
        StringBuilder sb = new StringBuilder(b.length + 8);
        String hex = "0123456789ABCDEF";
        for (int i = 0; i < b.length; i++) {
            int c = b[i] & 0xff;
            if (c >= 'a' && c <= 'z' || c >= 'A' && c <= 'Z' || c >= '0' && c <= '9'
                    || c == '-' || c == '_' || c == '.' || c == '~') {
                sb.append((char) c);
            } else {
                sb.append('%').append(hex.charAt(c >> 4)).append(hex.charAt(c & 15));
            }
        }
        return sb.toString();
    }

    /// Encodes each segment of a slash-separated path and keeps the slashes.
    ///
    /// #### Parameters
    ///
    /// - `path`: the path
    ///
    /// #### Returns
    ///
    /// the encoded path
    public static String encodePath(String path) {
        StringBuilder sb = new StringBuilder();
        int start = 0;
        while (true) {
            int slash = path.indexOf('/', start);
            if (slash < 0) {
                sb.append(encodeComponent(path.substring(start)));
                return sb.toString();
            }
            sb.append(encodeComponent(path.substring(start, slash))).append('/');
            start = slash + 1;
        }
    }

    /// Folds ASCII letters to lower case without consulting the locale.
    ///
    /// #### Parameters
    ///
    /// - `s`: the text
    ///
    /// #### Returns
    ///
    /// the folded text
    public static String asciiLower(String s) {
        StringBuilder sb = new StringBuilder(s.length());
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            sb.append(c >= 'A' && c <= 'Z' ? (char) (c + 32) : c);
        }
        return sb.toString();
    }

    /// Creates a random hexadecimal token, used for session tokens.
    ///
    /// #### Parameters
    ///
    /// - `length`: the number of hex digits
    ///
    /// #### Returns
    ///
    /// the token
    public static String randomToken(int length) {
        StringBuilder sb = new StringBuilder(length);
        String hex = "0123456789abcdef";
        for (int i = 0; i < length; i++) {
            sb.append(hex.charAt(RANDOM.nextInt(16)));
        }
        return sb.toString();
    }

    /// Reads a string value from a parsed JSON map.
    ///
    /// #### Parameters
    ///
    /// - `m`: the map, may be null
    ///
    /// - `key`: the key
    ///
    /// #### Returns
    ///
    /// the value as a string, or null when absent
    public static String str(Map m, String key) {
        if (m == null) {
            return null;
        }
        Object o = m.get(key);
        if (o == null || o instanceof Map || o instanceof List) {
            return null;
        }
        String s = o.toString();
        return "null".equals(s) ? null : s;
    }

    /// Reads a nested map from a parsed JSON map.
    ///
    /// #### Parameters
    ///
    /// - `m`: the map, may be null
    ///
    /// - `key`: the key
    ///
    /// #### Returns
    ///
    /// the nested map, or null when absent
    public static Map<String, Object> map(Map m, String key) {
        if (m == null) {
            return null;
        }
        Object o = m.get(key);
        return o instanceof Map ? (Map<String, Object>) o : null;
    }

    /// Reads a number from a parsed JSON map.
    ///
    /// #### Parameters
    ///
    /// - `m`: the map, may be null
    ///
    /// - `key`: the key
    ///
    /// - `def`: the value when absent
    ///
    /// #### Returns
    ///
    /// the number
    public static double num(Map m, String key, double def) {
        if (m == null) {
            return def;
        }
        Object o = m.get(key);
        return o instanceof Number ? ((Number) o).doubleValue() : def;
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
        out.error(new CloudHttpException(status, string(body)));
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
