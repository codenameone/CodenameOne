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

import com.codename1.cloud.firebase.ConnectionRequestTransport;
import com.codename1.cloud.firebase.FirestoreException;
import com.codename1.cloud.firebase.FirestoreTransport;
import com.codename1.io.JSONParser;
import com.codename1.io.Preferences;
import com.codename1.ui.CN;
import com.codename1.util.AsyncResource;
import com.codename1.util.Base64;

import java.io.ByteArrayInputStream;
import java.io.InputStreamReader;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Random;

/// A [RemoteConfigProvider] for Firebase Remote Config, over the same REST
/// endpoints the Firebase web SDK uses. No native SDK, Gradle dependency or
/// pod is involved.
///
/// The provider registers a Firebase installation once and keeps its ID and
/// token in [Preferences]. Each fetch then calls the `namespaces/firebase:fetch`
/// endpoint. The project ID, Web API key and app ID come from the Firebase
/// console (`google-services.json` holds all three).
public class FirebaseRemoteConfigProvider implements RemoteConfigProvider {
    private static final String PREF = "cn1.firebase.installation.";
    private static final Random RANDOM = new Random();
    private final String projectId;
    private final String apiKey;
    private final String appId;
    private FirestoreTransport transport = new ConnectionRequestTransport();
    private String installationsUrl = "https://firebaseinstallations.googleapis.com";
    private String configUrl = "https://firebaseremoteconfig.googleapis.com";

    /// Creates a provider.
    ///
    /// #### Parameters
    ///
    /// - `projectId`: the Firebase project ID
    ///
    /// - `apiKey`: the Web API key
    ///
    /// - `appId`: the Firebase app ID, such as `1:1234:web:abcd`
    public FirebaseRemoteConfigProvider(String projectId, String apiKey, String appId) {
        this.projectId = projectId;
        this.apiKey = apiKey;
        this.appId = appId;
    }

    /// Replaces the HTTP transport.
    ///
    /// #### Parameters
    ///
    /// - `transport`: the transport
    public void setTransport(FirestoreTransport transport) {
        this.transport = transport;
    }

    /// Points the provider at other hosts, for tests or a proxy.
    ///
    /// #### Parameters
    ///
    /// - `installationsUrl`: replaces `https://firebaseinstallations.googleapis.com`
    ///
    /// - `configUrl`: replaces `https://firebaseremoteconfig.googleapis.com`
    public void setBaseUrls(String installationsUrl, String configUrl) {
        this.installationsUrl = installationsUrl;
        this.configUrl = configUrl;
    }

    @Override
    public String getId() {
        return "firebase." + projectId;
    }

    @Override
    public AsyncResource<Map<String, String>> fetch() {
        final AsyncResource<Map<String, String>> out = new AsyncResource<Map<String, String>>();
        String fid = Preferences.get(PREF + "fid", null);
        String token = Preferences.get(PREF + "token", null);
        long expires = Preferences.get(PREF + "expires", 0L);
        if (fid != null && token != null && expires > System.currentTimeMillis() + 60000) {
            fetchConfig(fid, token, out);
        } else {
            register(out);
        }
        return out;
    }

    static String generateFid() {
        byte[] b = new byte[17];
        RANDOM.nextBytes(b);
        b[0] = (byte) (0x70 | (b[0] & 0x0f));
        String s = Base64.encodeUrlSafe(b);
        return s.length() > 22 ? s.substring(0, 22) : s;
    }

    private Map<String, String> headers() {
        Map<String, String> h = new LinkedHashMap<String, String>();
        h.put("Content-Type", "application/json");
        h.put("Accept", "application/json");
        h.put("x-goog-api-key", apiKey);
        return h;
    }

    private void register(final AsyncResource<Map<String, String>> out) {
        String fid = Preferences.get(PREF + "fid", null);
        if (fid == null) {
            fid = generateFid();
        }
        Map<String, Object> body = new LinkedHashMap<String, Object>();
        body.put("fid", fid);
        body.put("appId", appId);
        body.put("authVersion", "FIS_v2");
        body.put("sdkVersion", "w:0.6.4");
        transport.send("POST", installationsUrl + "/v1/projects/" + projectId + "/installations", headers(),
                JSONParser.toJson(body), new FirestoreTransport.ResponseHandler() {
                    @Override
                    public void onResponse(int status, String text, Map<String, String> h) {
                        if (status < 200 || status >= 300) {
                            out.error(new FirestoreException(status, text));
                            return;
                        }
                        Map m = parse(text);
                        Object f = m.get("fid");
                        Object at = m.get("authToken");
                        if (f == null || !(at instanceof Map)) {
                            out.error(new FirestoreException(status, "Malformed installation response"));
                            return;
                        }
                        String token = String.valueOf(((Map) at).get("token"));
                        long ttl = parseSeconds(((Map) at).get("expiresIn"));
                        Preferences.set(PREF + "fid", String.valueOf(f));
                        Preferences.set(PREF + "token", token);
                        Preferences.set(PREF + "expires", System.currentTimeMillis() + ttl * 1000);
                        fetchConfig(String.valueOf(f), token, out);
                    }
                });
    }

    static long parseSeconds(Object o) {
        if (o == null) {
            return 3600;
        }
        String s = String.valueOf(o);
        if (s.endsWith("s")) {
            s = s.substring(0, s.length() - 1);
        }
        try {
            return (long) Double.parseDouble(s);
        } catch (NumberFormatException e) {
            return 3600;
        }
    }

    private void fetchConfig(String fid, String token, final AsyncResource<Map<String, String>> out) {
        Map<String, Object> body = new LinkedHashMap<String, Object>();
        body.put("appInstanceId", fid);
        body.put("appInstanceIdToken", token);
        body.put("appId", appId);
        String lang = CN.getProperty("user.language", null);
        if (lang != null) {
            body.put("languageCode", lang);
        }
        String url = configUrl + "/v1/projects/" + projectId + "/namespaces/firebase:fetch?key=" + apiKey;
        transport.send("POST", url, headers(), JSONParser.toJson(body), new FetchHandler(out));
    }

    private static final class FetchHandler implements FirestoreTransport.ResponseHandler {
        private final AsyncResource<Map<String, String>> out;

        FetchHandler(AsyncResource<Map<String, String>> out) {
            this.out = out;
        }

        @Override
        public void onResponse(int status, String text, Map<String, String> h) {
                if (status == 401 || status == 403) {
                    Preferences.delete(PREF + "token");
                }
                if (status < 200 || status >= 300) {
                    out.error(new FirestoreException(status, text));
                    return;
                }
                out.complete(RemoteConfig.flatten(parse(text).get("entries")));
        }
    }

    static Map parse(String text) {
        try {
            JSONParser p = new JSONParser();
            p.setUseBooleanInstance(true);
            p.setUseLongsInstance(true);
            return p.parseJSON(new InputStreamReader(new ByteArrayInputStream(text.getBytes("UTF-8")), "UTF-8"));
        } catch (java.io.IOException ex) {
            return new LinkedHashMap();
        }
    }
}
