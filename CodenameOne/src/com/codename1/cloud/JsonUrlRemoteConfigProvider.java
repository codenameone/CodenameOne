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

import com.codename1.cloud.firebase.FirestoreException;
import com.codename1.io.JSONParser;
import com.codename1.util.AsyncResource;
import com.codename1.util.StringUtil;

import java.util.LinkedHashMap;
import java.util.Map;

/// A [RemoteConfigProvider] that reads a flat JSON object from a URL, for
/// self-hosted configuration. Nested objects and arrays become JSON text.
///
/// ```json
/// {"welcome_text": "Hello", "new_checkout": true, "max_items": 20}
/// ```
public class JsonUrlRemoteConfigProvider implements RemoteConfigProvider {
    private final String url;
    private CloudHttpTransport transport = new ConnectionRequestHttpTransport();

    /// Creates a provider.
    ///
    /// #### Parameters
    ///
    /// - `url`: the URL of the JSON document
    public JsonUrlRemoteConfigProvider(String url) {
        this.url = url;
    }

    /// Replaces the HTTP transport.
    ///
    /// #### Parameters
    ///
    /// - `transport`: the transport
    public void setTransport(CloudHttpTransport transport) {
        this.transport = transport;
    }

    @Override
    public String getId() {
        return "url" + Integer.toHexString(url.hashCode());
    }

    @Override
    public AsyncResource<Map<String, String>> fetch() {
        final AsyncResource<Map<String, String>> out = new AsyncResource<Map<String, String>>();
        Map<String, String> h = new LinkedHashMap<String, String>();
        h.put("Accept", "application/json");
        transport.send("GET", url, h, null, new JsonHandler(out));
        return out;
    }

    private static final class JsonHandler implements CloudHttpTransport.Handler {
        private final AsyncResource<Map<String, String>> out;

        JsonHandler(AsyncResource<Map<String, String>> out) {
            this.out = out;
        }

        @Override
            public void onResponse(int status, byte[] bodyBytes, Map<String, String> headers) {
                String body = bodyBytes == null ? "" : StringUtil.newString(bodyBytes);
                if (status < 200 || status >= 300) {
                    out.error(new FirestoreException(status, body));
                    return;
                }
                try {
                    Map m = JSONParser.parseJSONTyped(bodyBytes);
                    out.complete(RemoteConfig.flatten(m));
                } catch (java.io.IOException ex) {
                    out.error(ex);
                }
        }
    }
}
