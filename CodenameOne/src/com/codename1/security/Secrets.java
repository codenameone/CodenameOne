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
package com.codename1.security;

import com.codename1.io.ConnectionRequest;
import com.codename1.io.Log;
import com.codename1.io.rest.Response;
import com.codename1.io.rest.Rest;
import com.codename1.security.shield.AppShield;
import com.codename1.security.shield.ShieldToken;
import com.codename1.security.shield.spi.ShieldEngineRegistry;
import com.codename1.ui.Display;
import java.util.Map;

/// Runtime access to the secrets your app needs (API keys such as a Google Maps
/// key) WITHOUT shipping them inside the binary, where they are trivially
/// extractable. A secret is defined once in the Codename One Cloud vault (the
/// *Secrets* page of the build console), fetched on demand over TLS, and cached
/// in the device keychain via [SecureStorage] -- so you can rotate the value
/// server-side without reshipping the app.
///
/// ```java
/// // off the EDT (the first call may hit the network):
/// String mapsKey = Secrets.get("googlemaps.key");
/// ```
///
/// Only secrets the developer published to the app-readable namespace are
/// served to a device; server-only credentials (such as the App Store / Google
/// Play keys used by commerce validation) are never reachable from the client.
///
/// #### Who may fetch a secret
///
/// By default the vault recognizes the app by its build key, which ships in the binary, so
/// someone who extracts it can ask for the same values. In a build with App Shield, once
/// [com.codename1.security.shield.AppShield#init(com.codename1.security.shield.ShieldConfig)]
/// has run, the fetch also carries an attestation token, which only a genuine app on a real
/// device can obtain. There is nothing to configure here and no host to register. When no token
/// can be obtained the fetch goes out with the build key alone, and the vault decides whether
/// that is enough for this app.
///
/// Either way the value ends up on the device, where whoever controls the device can read it. A
/// key that has to stay secret from the user belongs on your server.
///
/// On the simulator or a local (non-cloud) build there is no build key, so
/// [#get(String)] returns the cached value if any and otherwise `null`.
public final class Secrets {

    private static final String CACHE_PREFIX = "cn1secret.";
    private static final String PROP_ENDPOINT = "secrets.cloud.endpoint";
    private static final String PROP_BUILD_KEY = "build_key";
    private static final String PROP_PACKAGE = "package_name";
    private static final String DEFAULT_ENDPOINT = "https://cloud.codenameone.com/api/v2/secrets";

    private Secrets() {
    }

    /// The secret named `name` -- from the keychain cache when present,
    /// otherwise fetched from the cloud vault and cached. Returns `null` when
    /// it is unavailable (undefined, not app-readable, or offline with no
    /// cached copy). The first fetch blocks on the network, so call this off
    /// the EDT.
    public static String get(String name) {
        String cached = SecureStorage.getInstance().get(CACHE_PREFIX + name);
        if (cached != null) {
            return cached;
        }
        return refresh(name);
    }

    /// As [#get(String)] but returns `defaultValue` when the secret is absent.
    public static String get(String name, String defaultValue) {
        String v = get(name);
        return v == null ? defaultValue : v;
    }

    /// Force a fresh fetch from the cloud vault, replacing the keychain cache.
    /// Returns the new value, or `null` when unavailable.
    public static String refresh(String name) {
        String v = fetch(name);
        if (v != null) {
            SecureStorage.getInstance().set(CACHE_PREFIX + name, v);
        }
        return v;
    }

    /// Drop the cached copy of `name` from the keychain; the next [#get(String)]
    /// re-fetches it.
    public static void clear(String name) {
        SecureStorage.getInstance().remove(CACHE_PREFIX + name);
    }

    private static String fetch(String name) {
        String key = Display.getInstance().getProperty(PROP_BUILD_KEY, "");
        if (key == null || key.length() == 0) {
            return null; // simulator / local build: no cloud secrets
        }
        String url = Display.getInstance().getProperty(PROP_ENDPOINT, DEFAULT_ENDPOINT);
        if (url == null || url.length() == 0) {
            return null;
        }
        try {
            StringBuilder sb = new StringBuilder();
            sb.append('{');
            field(sb, "buildKey", key);
            sb.append(',');
            field(sb, "packageName", Display.getInstance().getProperty(PROP_PACKAGE, ""));
            sb.append(',');
            field(sb, "name", name);
            String token = attestationToken(url);
            if (token != null) {
                // In the body and not in a header: the name of the token header is the
                // application's to change, and the vault reads only the default one.
                sb.append(',');
                field(sb, "attestToken", token);
            }
            sb.append('}');
            Response resp = Rest.post(url + "/fetch").jsonContent().body(sb.toString()).getAsJsonMap();
            if (resp.getResponseCode() < 200 || resp.getResponseCode() >= 300) {
                return null;
            }
            Object data = resp.getResponseData();
            if (data instanceof Map) {
                Object val = ((Map) data).get("value");
                return val == null ? null : val.toString();
            }
        } catch (Throwable t) {
            Log.p("Secrets.fetch failed: " + t);
        }
        return null;
    }

    /// The App Shield token to send with a fetch, or null when there is none. Never throws: the
    /// vault decides whether a fetch without a token is acceptable, not this class.
    private static String attestationToken(String url) {
        // The token is a bearer credential, so it never travels in the clear.
        if (!url.regionMatches(true, 0, "https://", 0, 8) || !ShieldEngineRegistry.isEngineRegistered()) {
            return null;
        }
        final String[] out = new String[1];
        Runnable fetch = new Runnable() {
            @Override
            public void run() {
                out[0] = engineToken();
            }
        };
        if (Display.getInstance().isEdt()) {
            // Not where this should be called, but it works there, and waiting for an
            // initialization that needs the EDT would not.
            Display.getInstance().invokeAndBlock(fetch);
        } else {
            fetch.run();
        }
        return out[0];
    }

    private static String engineToken() {
        try {
            // Attaches nothing, since a request without a URL has no protected host. It is
            // here because attach() waits for an AppShield.init() still under way, and an
            // engine asked before that is done has no token to give.
            AppShield.attach(new ConnectionRequest());
            // The engine, not AppShield.fetchToken(): that one runs on the only background
            // task thread, so waiting for it from a background task, which is a normal place
            // to call get(), would wait forever.
            ShieldToken token = ShieldEngineRegistry.getEngine().fetchToken(null);
            if (token != null && token.isValid()) {
                return token.getValue();
            }
        } catch (Throwable t) {
            Log.p("Secrets: no attestation token: " + t);
        }
        return null;
    }

    private static void field(StringBuilder sb, String key, String value) {
        sb.append('"').append(key).append('"').append(':');
        if (value == null) {
            sb.append("null");
            return;
        }
        sb.append('"');
        for (int i = 0; i < value.length(); i++) {
            char c = value.charAt(i);
            switch (c) {
                case '"': sb.append("\\\""); break;
                case '\\': sb.append("\\\\"); break;
                case '\n': sb.append("\\n"); break;
                case '\r': sb.append("\\r"); break;
                case '\t': sb.append("\\t"); break;
                default: sb.append(c);
            }
        }
        sb.append('"');
    }
}
