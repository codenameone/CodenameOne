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
package com.codenameone.office.server.quota;

import com.codename1.backend.Json;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;

/// Turns a Cloudflare API token into R2's S3 keys. Cloudflare's R2 documentation
/// gives the S3 access key id as the token's **id** and the secret as the hex
/// SHA-256 of the token's **value**; the id comes from the token-verify API.
///
/// The API base is `office.cloudflare.api` (`https://api.cloudflare.com/client/v4`),
/// so a test points it at a local fake.
final class Cloudflare {
    private final String api;

    Cloudflare(String api) {
        String a = api == null ? "" : api.trim();
        while (a.endsWith("/")) {
            a = a.substring(0, a.length() - 1);
        }
        this.api = a;
    }

    /// The keys and the account: `{accessKeyId, secret, accountId}`.
    ///
    /// An account id given is tried with the account-scoped verify first, which is
    /// what an account-owned token answers; then the user-token verify. Without one,
    /// the token must be a user token that can list its accounts.
    String[] derive(String token, String accountId) throws ConnectFailure {
        String account = accountId == null ? "" : accountId.trim();
        try {
            Map verified = null;
            if (!account.isEmpty()) {
                verified = get("/accounts/" + account + "/tokens/verify", token);
            }
            if (verified == null) {
                verified = get("/user/tokens/verify", token);
            }
            if (verified == null) {
                if (account.isEmpty()) {
                    throw new ConnectFailure("token", "account-id-needed", "Cloudflare did not verify the token "
                            + "without an account ID.", "Paste your account ID (in the dashboard URL) and try again; "
                            + "an account-owned token is verified against its account.");
                }
                throw new ConnectFailure("token", "bad-token", "Cloudflare did not accept the token.",
                        "Copy the token again, or create a new one with the token link; check the account ID.");
            }
            Map result = (Map) verified.get("result");
            Object id = result == null ? null : result.get("id");
            Object status = result == null ? null : result.get("status");
            if (!(id instanceof String) || status != null && !"active".equals(status)) {
                throw new ConnectFailure("token", "bad-token", "The token is not active.",
                        "Create a new token with the token link; a disabled or expired token cannot be used.");
            }
            if (account.isEmpty()) {
                account = firstAccount(token);
            }
            return new String[] {(String) id, hex(StorageCrypto.sha256(token.getBytes(StandardCharsets.UTF_8))),
                account};
        } catch (IOException unreachable) {
            throw ConnectFailure.classify("token", unreachable, StorageProviders.R2, false);
        }
    }

    private String firstAccount(String token) throws IOException, ConnectFailure {
        Map listed = get("/accounts", token);
        Object result = listed == null ? null : listed.get("result");
        if (result instanceof List && !((List) result).isEmpty() && ((List) result).get(0) instanceof Map) {
            Object id = ((Map) ((List) result).get(0)).get("id");
            if (id instanceof String && !((String) id).isEmpty()) {
                return (String) id;
            }
        }
        throw new ConnectFailure("token", "account-id-needed", "The token cannot list your Cloudflare accounts.",
                "Paste your account ID: it is the long hex string in the dashboard URL.");
    }

    /// The body of a successful call, or null when Cloudflare answered with an error.
    private Map get(String path, String token) throws IOException {
        HttpURLConnection c = (HttpURLConnection) new URL(api + path).openConnection();
        c.setConnectTimeout(10000);
        c.setReadTimeout(20000);
        c.setRequestProperty("Authorization", "Bearer " + token);
        c.setRequestProperty("Accept", "application/json");
        int status = c.getResponseCode();
        InputStream in = status >= 400 ? c.getErrorStream() : c.getInputStream();
        String body = in == null ? "" : read(in);
        if (status >= 400 || body.isEmpty()) {
            return null;
        }
        Map m = Json.parseObject(body);
        return Boolean.TRUE.equals(m.get("success")) ? m : null;
    }

    private static String read(InputStream in) throws IOException {
        try (InputStream s = in) {
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            byte[] buf = new byte[4096];
            for (int n = s.read(buf); n > 0; n = s.read(buf)) {
                out.write(buf, 0, n);
            }
            return new String(out.toByteArray(), StandardCharsets.UTF_8);
        }
    }

    static String hex(byte[] b) {
        StringBuilder s = new StringBuilder();
        for (byte x : b) {
            s.append(Character.forDigit((x >> 4) & 0xf, 16)).append(Character.forDigit(x & 0xf, 16));
        }
        return s.toString();
    }
}
