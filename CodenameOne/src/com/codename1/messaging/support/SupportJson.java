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
package com.codename1.messaging.support;

import com.codename1.ai.ToolLoop;
import com.codename1.io.NetworkEvent;
import com.codename1.io.rest.ErrorCodeHandler;
import com.codename1.io.rest.RequestBuilder;
import com.codename1.io.rest.Response;
import com.codename1.io.rest.Rest;

import com.codename1.ui.events.ActionListener;

import java.util.List;
import java.util.Map;

/// The HTTP and JSON plumbing both support accounts share.
final class SupportJson {
    private SupportJson() {
    }

    static String obj(String... keyValues) {
        StringBuilder b = new StringBuilder("{");
        for (int i = 0; i + 1 < keyValues.length; i += 2) {
            if (keyValues[i + 1] == null) {
                continue;
            }
            if (b.length() > 1) {
                b.append(',');
            }
            b.append(ToolLoop.quoteJson(keyValues[i])).append(':')
                    .append(ToolLoop.quoteJson(keyValues[i + 1]));
        }
        return b.append('}').toString();
    }

    /// GET or POST; null when the server could not be reached or refused.
    static Map call(String method, String url, String body, String bearer) {
        return call(method, url, body, bearer, null);
    }

    /// As [#call(String, String, String, String)], also writing the HTTP
    /// status into `status[0]` when `status` is not null (0 when unreachable).
    static Map call(String method, String url, String body, String bearer, int[] status) {
        RequestBuilder r = "POST".equals(method) ? Rest.post(url) : Rest.get(url);
        r.acceptJson().timeout(20000);
        // A refusal or an outage is answered by the caller (null), never by
        // the default retry dialog, which would block a background thread on
        // the user and show desk errors to someone who did not ask.
        r.onErrorCodeJSON(new ErrorCodeHandler<Map>() {
            @Override
            public void onError(Response<Map> err) {
            }
        });
        r.onError(new ActionListener<NetworkEvent>() {
            @Override
            public void actionPerformed(NetworkEvent evt) {
                evt.consume();
            }
        });
        if (bearer != null) {
            r.header("Authorization", "Bearer " + bearer);
        }
        if (body != null) {
            r.jsonContent().body(body);
        }
        Response<Map> res = r.getAsJsonMap();
        if (status != null && status.length > 0) {
            status[0] = res.getResponseCode();
        }
        if (res.getResponseCode() < 200 || res.getResponseCode() >= 300) {
            return null;
        }
        return res.getResponseData();
    }

    /// Writes a flat string map as a JSON object.
    static String map(Map<String, String> m) {
        StringBuilder b = new StringBuilder("{");
        for (Map.Entry<String, String> e : m.entrySet()) {
            if (e.getValue() == null) {
                continue;
            }
            if (b.length() > 1) {
                b.append(',');
            }
            b.append(ToolLoop.quoteJson(e.getKey())).append(':').append(ToolLoop.quoteJson(e.getValue()));
        }
        return b.append('}').toString();
    }

    /// POSTs raw bytes as a file; null when refused or unreachable.
    static Map upload(String url, String fileName, final byte[] data, String bearer) {
        RequestBuilder r = Rest.post(url);
        r.acceptJson().timeout(60000);
        r.onErrorCodeJSON(new ErrorCodeHandler<Map>() {
            @Override
            public void onError(Response<Map> err) {
            }
        });
        r.onError(new ActionListener<NetworkEvent>() {
            @Override
            public void actionPerformed(NetworkEvent evt) {
                evt.consume();
            }
        });
        if (bearer != null) {
            r.header("Authorization", "Bearer " + bearer);
        }
        r.header("X-File-Name", fileName == null ? "file" : fileName);
        r.contentType("application/octet-stream");
        r.body(new com.codename1.io.Data() {
            @Override
            public void appendTo(java.io.OutputStream output) throws java.io.IOException {
                output.write(data);
            }

            @Override
            public long getSize() {
                return data.length;
            }
        });
        Response<Map> res = r.getAsJsonMap();
        if (res.getResponseCode() < 200 || res.getResponseCode() >= 300) {
            return null;
        }
        return res.getResponseData();
    }

    /// GETs bytes; null when refused or unreachable.
    static byte[] download(String url, String bearer) {
        RequestBuilder r = Rest.get(url);
        r.timeout(60000);
        r.onErrorCodeBytes(new ErrorCodeHandler<byte[]>() {
            @Override
            public void onError(Response<byte[]> err) {
            }
        });
        r.onError(new ActionListener<NetworkEvent>() {
            @Override
            public void actionPerformed(NetworkEvent evt) {
                evt.consume();
            }
        });
        if (bearer != null) {
            r.header("Authorization", "Bearer " + bearer);
        }
        Response<byte[]> res = r.getAsBytes();
        if (res.getResponseCode() < 200 || res.getResponseCode() >= 300) {
            return null;
        }
        return res.getResponseData();
    }

    static Map sub(Map m, String key) {
        Object o = m == null ? null : m.get(key);
        return o instanceof Map ? (Map) o : null;
    }

    static String str(Map m, String key) {
        Object o = m == null ? null : m.get(key);
        return o == null ? null : o.toString();
    }

    static long num(Map m, String key) {
        Object o = m == null ? null : m.get(key);
        if (o instanceof Number) {
            return ((Number) o).longValue();
        }
        if (o instanceof String) {
            try {
                return Long.parseLong((String) o);
            } catch (NumberFormatException e) {
                return 0;
            }
        }
        return 0;
    }

    static boolean bool(Map m, String key) {
        Object o = m == null ? null : m.get(key);
        return Boolean.TRUE.equals(o) || "true".equals(o);
    }

    static List list(Map m, String key) {
        Object o = m == null ? null : m.get(key);
        return o instanceof List ? (List) o : null;
    }

    static String encode(String s) {
        return com.codename1.io.Util.encodeUrl(s);
    }
}
