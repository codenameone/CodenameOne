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
package com.codenameone.office.server.settings;

import com.codename1.backend.Base64Url;
import com.codename1.backend.Config;
import com.codename1.backend.Crypto;
import com.codename1.backend.annotations.Component;
import com.codenameone.office.server.policy.Policies;

import java.io.IOException;

/// Settings with Spring Boot's precedence and one more layer below it: an explicit
/// property or environment variable wins, otherwise the value stored in the
/// database, otherwise the default. A secret nobody configured is generated on first
/// use and stored, so what it signs survives a restart. Every change is audited, and
/// an audit line never carries a secret's value.
///
/// Values are read on every use rather than cached, so a change applies without a
/// restart.
@Component
public class ServerSettings {
    /// The actor the audit log names for what the server did by itself.
    public static final String SERVER = "server";
    /// The audit action of a setting change.
    public static final String CHANGED = "setting";

    /// The secret that signs LTI file links.
    public static final String LTI_FILE_SECRET = "office.lti.file-secret";
    /// The LTI tool's RSA key: a key file path when configured, else a stored PKCS#8 key.
    public static final String LTI_TOOL_KEY = "office.lti.tool-key";
    /// The LTI platforms, `issuer|clientId|tokenUrl|jwksUrl` entries separated by `;`.
    public static final String LTI_PLATFORMS = "office.lti.platforms";
    /// The SCIM bearer token.
    public static final String SCIM_TOKEN = "office.scim.token";
    /// The registration mode: open, invite or closed.
    public static final String REGISTRATION = "office.registration";
    /// The sign-in providers offered, a comma separated list; empty offers every configured one.
    public static final String SIGNIN_PROVIDERS = "office.signin.providers";
    /// The local blob directory.
    public static final String STORAGE_DIR = "office.storage.dir";
    /// The server's display name.
    public static final String NAME = "office.name";
    /// The authorization server's signing key when no key file is configured.
    public static final String SIGNING_KEY = "office.signing-key";
    /// The public address, which is the issuer of the server's tokens. The same key as the
    /// authorization server's issuer property, so a configured property still wins.
    public static final String PUBLIC_ADDRESS = "cn1.security.authorizationserver.issuer";
    /// Set once the first administrator exists.
    public static final String ADMIN_CLAIMED = "office.setup.admin";

    private final ServerSettingRepository store;
    private final Config config;
    private final Policies policies;

    /// The settings over the configuration and the database.
    public ServerSettings(ServerSettingRepository store, Config config, Policies policies) {
        this.store = store;
        this.config = config;
        this.policies = policies;
    }

    /// The explicitly configured value of `key`, or empty.
    public String explicit(String key) throws IOException {
        String v = config.get(key, "");
        return v == null ? "" : v.trim();
    }

    /// The value stored for `key`, or empty.
    public String stored(String key) {
        ServerSetting s = store.findById(key);
        return s == null ? "" : s.getValue();
    }

    /// The effective value: explicit, else stored, else `fallback`.
    public String get(String key, String fallback) throws IOException {
        String v = explicit(key);
        if (v.length() > 0) {
            return v;
        }
        v = stored(key);
        return v.length() > 0 ? v : fallback;
    }

    /// `address` when it is an `http` or `https` origin with a plain host name and an
    /// optional port and no path, else null. A forwarded header is the client's to
    /// write, so nothing else is accepted as a public address.
    public static String validAddress(String address) {
        if (address == null) {
            return null;
        }
        int start;
        if (address.startsWith("https://")) {
            start = 8;
        } else if (address.startsWith("http://")) {
            start = 7;
        } else {
            return null;
        }
        int len = address.length();
        if (len == start || len > 255) {
            return null;
        }
        for (int i = start; i < len; i++) {
            char c = address.charAt(i);
            if (!((c >= 'a' && c <= 'z') || (c >= 'A' && c <= 'Z') || (c >= '0' && c <= '9')
                    || c == '-' || c == '.' || c == ':' || c == '[' || c == ']')) {
                return null;
            }
        }
        return address;
    }

    /// On first run, with no public address configured or stored, stores the one the
    /// first administrator reached the server at: `X-Forwarded-Proto` and
    /// `X-Forwarded-Host` when a proxy set them, else the scheme and `Host`.
    ///
    /// A loopback name (`localhost`, `127.0.0.1`, `[::1]`) is never stored. It is how the
    /// administrator's own machine reaches the server, and discovery hands the stored
    /// address to every device: a phone told `http://localhost:8080` looks for the server
    /// on itself. With nothing stored, discovery answers paths each device resolves
    /// against the address it asked.
    public void prefillAddress(String actor, String scheme, String host, String forwardedProto,
            String forwardedHost) throws IOException {
        if (explicit(PUBLIC_ADDRESS).length() > 0 || stored(PUBLIC_ADDRESS).length() > 0) {
            return;
        }
        String h = forwardedHost != null && forwardedHost.length() > 0 ? first(forwardedHost) : host;
        String p = forwardedProto != null && forwardedProto.length() > 0 ? first(forwardedProto) : scheme;
        if (h == null || h.length() == 0 || !("https".equals(p) || "http".equals(p)) || loopback(h)) {
            return;
        }
        String address = validAddress(p + "://" + h);
        if (address != null) {
            set(actor, PUBLIC_ADDRESS, address, false);
        }
    }

    // whether `hostPort` (a Host header: a name or an address, and maybe a port) names this
    // machine only
    static boolean loopback(String hostPort) {
        String h = hostPort.trim();
        if (h.startsWith("[")) {
            int end = h.indexOf(']');
            h = end < 0 ? h.substring(1) : h.substring(1, end);
        } else if (h.indexOf(':') == h.lastIndexOf(':') && h.indexOf(':') >= 0) {
            h = h.substring(0, h.indexOf(':'));
        }
        while (h.endsWith(".")) {
            h = h.substring(0, h.length() - 1);
        }
        int n = h.length();
        return "localhost".equalsIgnoreCase(h) || "::1".equals(h) || "0.0.0.0".equals(h) //NOPMD AvoidUsingHardCodedIP - recognizes a Host header, connects nowhere
                || n > 10 && h.regionMatches(true, n - 10, ".localhost", 0, 10)
                || h.startsWith("127.");
    }

    private static String first(String list) {
        int comma = list.indexOf(',');
        return (comma < 0 ? list : list.substring(0, comma)).trim();
    }

    /// The effective secret for `key`; one is generated and stored when there is none.
    public String secret(String key) throws IOException {
        String v = get(key, "");
        if (v.length() > 0) {
            return v;
        }
        v = Base64Url.encode(Crypto.randomBytes(32));
        write(SERVER, key, v, "generated");
        return v;
    }

    /// The PKCS#8 RSA key stored under `key`; one is generated and stored when there is none.
    public byte[] rsaKey(String key) throws IOException {
        String v = stored(key);
        if (v.isEmpty()) {
            v = Base64Url.encode(Crypto.generateRsaKey(2048));
            generated(key, v);
        }
        return Base64Url.decode(v);
    }

    /// Stores a value the server generated itself, such as a key, and audits that it did.
    public void generated(String key, String value) throws IOException {
        write(SERVER, key, value, "generated");
    }

    /// Stores `value` for `key` on behalf of `actor` and audits it. A secret's audit line
    /// says only that it was set or cleared.
    public void set(String actor, String key, String value, boolean secret) throws IOException {
        String v = value == null ? "" : value.trim();
        String detail = v;
        if (secret) {
            detail = v.isEmpty() ? "cleared" : "set";
        }
        write(actor, key, v, detail);
    }

    /// Replaces the secret for `key` with a fresh one and answers it; the caller shows it once.
    public String rotate(String actor, String key) throws IOException {
        String v = Base64Url.encode(Crypto.randomBytes(32));
        write(actor, key, v, "rotated");
        return v;
    }

    private void write(String actor, String key, String value, String detail) throws IOException {
        ServerSetting s = store.findById(key);
        if (s == null) {
            s = new ServerSetting();
            s.setId(key);
            s.setValue(value);
            store.insert(s);
        } else {
            s.setValue(value);
            store.save(s);
        }
        policies.record(actor, CHANGED, key, detail);
    }
}
