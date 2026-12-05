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

import com.codename1.appkit.server.Caller;
import com.codename1.backend.ResponseStatusException;
import com.codename1.backend.annotations.Component;
import com.codenameone.office.api.LtiPlatformDto;
import com.codenameone.office.api.SecretDto;
import com.codenameone.office.api.ServerSettingsApiServer;
import com.codenameone.office.api.ServerSettingsDto;
import com.codenameone.office.server.account.Accounts;
import com.codenameone.office.server.workflow.LtiSubmissions;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/// `/api/settings`: what an administrator changes on a running server. Every call is
/// refused with 403 for anybody else, every change lands in the audit log through
/// [ServerSettings], and a setting a property fixes is refused with 409, since the
/// property would win anyway.
@Component
public class SettingsEndpoint implements ServerSettingsApiServer {
    private final ServerSettings settings;

    /// The endpoint over the settings store.
    public SettingsEndpoint(ServerSettings settings) {
        this.settings = settings;
    }

    @Override
    public ServerSettingsDto settings() throws Exception {
        admin();
        return current();
    }

    @Override
    public ServerSettingsDto update(ServerSettingsDto in) throws Exception {
        admin();
        if (in == null) {
            throw new ResponseStatusException(400, "Say which settings to change");
        }
        String registration = Accounts.email(in.registration());
        if (registration.length() > 0 && !"open".equals(registration) && !"invite".equals(registration)
                && !"closed".equals(registration)) {
            throw new ResponseStatusException(400, "Registration is open, invite or closed");
        }
        change(ServerSettings.NAME, in.name());
        change(ServerSettings.REGISTRATION, registration);
        change(ServerSettings.SIGNIN_PROVIDERS, in.signInProviders());
        change(ServerSettings.STORAGE_DIR, in.storageDir());
        String address = in.publicAddress() == null ? "" : in.publicAddress().trim();
        if (address.length() > 0) {
            if (ServerSettings.validAddress(address) == null) {
                throw new ResponseStatusException(400,
                        "The public address is an http or https address with no path");
            }
            change(ServerSettings.PUBLIC_ADDRESS, address);
        }
        return current();
    }

    @Override
    public SecretDto secret(String name, SecretDto in) throws Exception {
        admin();
        String key;
        if ("lti-file".equals(name)) {
            key = ServerSettings.LTI_FILE_SECRET;
        } else if ("scim".equals(name)) {
            key = ServerSettings.SCIM_TOKEN;
        } else {
            throw new ResponseStatusException(404, "No secret is called " + name);
        }
        fixed(key);
        String value = in == null || in.value() == null ? "" : in.value().trim();
        if (value.isEmpty()) {
            return new SecretDto(settings.rotate(Caller.name(), key));
        }
        if (value.length() < 16) {
            throw new ResponseStatusException(400, "A secret needs at least 16 characters");
        }
        settings.set(Caller.name(), key, value, true);
        return new SecretDto(value);
    }

    @Override
    public List<LtiPlatformDto> platforms() throws Exception {
        admin();
        return list();
    }

    @Override
    public List<LtiPlatformDto> savePlatform(LtiPlatformDto p) throws Exception {
        admin();
        if (p == null || blank(p.issuer()) || blank(p.clientId()) || blank(p.tokenUrl()) || blank(p.jwksUrl())) {
            throw new ResponseStatusException(400, "A platform needs an issuer, client id, token URL and JWKS URL");
        }
        if (bad(p.issuer()) || bad(p.clientId()) || bad(p.tokenUrl()) || bad(p.jwksUrl())) {
            throw new ResponseStatusException(400, "Platform fields cannot hold | or ;");
        }
        Map<String, LtiSubmissions.Platform> stored = LtiSubmissions.parse(
                settings.stored(ServerSettings.LTI_PLATFORMS));
        stored.put(p.issuer().trim(), LtiSubmissions.newPlatform(p.issuer().trim(), p.clientId().trim(),
                p.tokenUrl().trim(), p.jwksUrl().trim()));
        settings.set(Caller.name(), ServerSettings.LTI_PLATFORMS, LtiSubmissions.format(stored), false);
        return list();
    }

    @Override
    public List<LtiPlatformDto> removePlatform(LtiPlatformDto p) throws Exception {
        admin();
        Map<String, LtiSubmissions.Platform> stored = LtiSubmissions.parse(
                settings.stored(ServerSettings.LTI_PLATFORMS));
        if (p != null && p.issuer() != null && stored.remove(p.issuer().trim()) != null) {
            settings.set(Caller.name(), ServerSettings.LTI_PLATFORMS, LtiSubmissions.format(stored), false);
        }
        return list();
    }

    private List<LtiPlatformDto> list() throws IOException {
        Map<String, LtiSubmissions.Platform> all = LtiSubmissions.parse(settings.stored(ServerSettings.LTI_PLATFORMS));
        all.putAll(LtiSubmissions.parse(settings.explicit(ServerSettings.LTI_PLATFORMS)));
        List<LtiPlatformDto> out = new ArrayList<>();
        for (LtiSubmissions.Platform p : all.values()) {
            out.add(new LtiPlatformDto(p.getIssuer(), p.getClientId(), p.getTokenUrl(), p.getJwksUrl()));
        }
        return out;
    }

    private ServerSettingsDto current() throws IOException {
        StringBuilder explicit = new StringBuilder();
        String[] keys = {ServerSettings.NAME, ServerSettings.REGISTRATION, ServerSettings.SIGNIN_PROVIDERS,
            ServerSettings.STORAGE_DIR, ServerSettings.LTI_FILE_SECRET, ServerSettings.SCIM_TOKEN,
            ServerSettings.LTI_PLATFORMS, ServerSettings.PUBLIC_ADDRESS};
        for (String k : keys) {
            if (settings.explicit(k).length() > 0) {
                if (explicit.length() > 0) {
                    explicit.append(',');
                }
                explicit.append(k);
            }
        }
        return new ServerSettingsDto(settings.get(ServerSettings.NAME, "Codename One Office"),
                settings.get(ServerSettings.REGISTRATION, ""), settings.get(ServerSettings.SIGNIN_PROVIDERS, ""),
                settings.get(ServerSettings.STORAGE_DIR, "data/blobs"), explicit.toString(),
                settings.get(ServerSettings.PUBLIC_ADDRESS, ""));
    }

    private void change(String key, String value) throws IOException {
        String v = value == null ? "" : value.trim();
        if (v.equals(settings.get(key, "")) || v.equals(settings.stored(key))) {
            return;
        }
        fixed(key);
        settings.set(Caller.name(), key, v, false);
    }

    private void fixed(String key) throws IOException {
        if (settings.explicit(key).length() > 0) {
            throw new ResponseStatusException(409, key + " is set by the server's configuration");
        }
    }

    private static boolean blank(String s) {
        return s == null || s.trim().isEmpty();
    }

    private static boolean bad(String s) {
        return s.indexOf('|') >= 0 || s.indexOf(';') >= 0;
    }

    private static void admin() {
        if (!Caller.hasRole(Accounts.ADMIN)) {
            throw new ResponseStatusException(403, "Only an administrator can do that");
        }
    }
}
