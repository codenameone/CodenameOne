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
package com.codenameone.office.server.apikeys;

import com.codename1.backend.Crypto;
import com.codename1.backend.annotations.Component;
import com.codename1.backend.security.apikey.ApiKey;
import com.codename1.backend.security.apikey.ApiKeyAuthenticationToken;
import com.codename1.backend.security.Authentication;
import com.codename1.backend.security.SecurityContextHolder;
import com.codename1.backend.ResponseStatusException;
import com.codenameone.office.api.ApiKeyDto;
import com.codenameone.office.server.Ids;
import com.codenameone.office.server.policy.Policies;

import java.io.IOException;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;

/// Makes, finds, checks and revokes API keys.
///
/// A key reads `cn1o_<id>_<secret>`. The id finds the stored row; the secret is
/// checked against `SHA-256(salt || secret)` in constant time, so the database
/// alone never yields a usable key and two keys never share a hash.
@Component
public class ApiKeys {
    public static final String PREFIX = "cn1o_";
    public static final String DOCUMENTS_READ = "documents:read";
    public static final String DOCUMENTS_WRITE = "documents:write";
    public static final String WORKFLOWS = "workflows";
    public static final String ADMIN = "admin";
    /// Every scope a key may carry, in the order the settings page lists them.
    static final String[] SCOPES = {DOCUMENTS_READ, DOCUMENTS_WRITE, WORKFLOWS, ADMIN};
    static final String CREATED = "apikey.create";
    static final String REVOKED = "apikey.revoke";
    static final String THROTTLED = "apikey.throttle";
    private static final int MAX_KEY_CHARS = 200;

    private final OfficeApiKeyRepository keys;
    private final Policies policies;

    public ApiKeys(OfficeApiKeyRepository keys, Policies policies) {
        this.keys = keys;
        this.policies = policies;
    }

    /// Makes a key for `owner`; the answer's `secret` is the only copy of it.
    public ApiKeyDto create(String owner, String name, String scopes, String documentId)
            throws IOException {
        String normalized = normalizeScopes(scopes);
        if (normalized.length() == 0) {
            throw new ResponseStatusException(400, "A key needs at least one scope");
        }
        OfficeApiKey key = new OfficeApiKey();
        key.setId(Ids.next());
        key.setOwner(owner);
        key.setName(name == null ? "" : clip(name.trim(), 190));
        key.setScopes(normalized);
        key.setDocumentId(documentId == null ? "" : clip(documentId.trim(), 64));
        String secret = Ids.hex(Crypto.randomBytes(24));
        key.setSalt(Ids.hex(Crypto.randomBytes(16)));
        key.setHash(hash(key.getSalt(), secret));
        key.setLastFour(secret.substring(secret.length() - 4));
        key.setCreatedAt(Instant.now());
        keys.insert(key);
        policies.record(owner, CREATED, key.getId(), normalized);
        return dto(key, PREFIX + key.getId() + "_" + secret);
    }

    /// The caller's keys, or every key for an admin.
    public List<ApiKeyDto> list(String caller, boolean admin) {
        List<OfficeApiKey> found = admin ? keys.findAll() : keys.findByOwner(caller);
        List<ApiKeyDto> out = new ArrayList<ApiKeyDto>();
        for (OfficeApiKey k : found) {
            out.add(dto(k, null));
        }
        return out;
    }

    /// Withdraws a key at once; its owner or an admin may.
    public ApiKeyDto revoke(String caller, boolean admin, String id) throws IOException {
        OfficeApiKey key = id == null ? null : keys.findById(id);
        if (key == null || !admin && !key.getOwner().equals(caller)) {
            throw new ResponseStatusException(404, "No such key");
        }
        if (!key.isRevoked()) {
            key.setRevoked(true);
            keys.save(key);
            policies.record(caller, REVOKED, key.getId(), key.getOwner());
        }
        return dto(key, null);
    }

    /// The live key `presented` names, or null for an unknown, revoked or malformed one.
    public OfficeApiKey authenticate(String presented) {
        if (presented == null || !presented.startsWith(PREFIX)
                || presented.length() > MAX_KEY_CHARS) {
            return null;
        }
        int split = presented.lastIndexOf('_');
        if (split <= PREFIX.length()) {
            return null;
        }
        String id = presented.substring(PREFIX.length(), split);
        String secret = presented.substring(split + 1);
        OfficeApiKey key = keys.findById(id);
        if (key == null || key.isRevoked()) {
            return null;
        }
        if (!Crypto.equalsConstantTime(utf8(hash(key.getSalt(), secret)), utf8(key.getHash()))) {
            return null;
        }
        return key;
    }

    /// Records that a key ran into its rate limit.
    void throttled(OfficeApiKey key) throws IOException {
        policies.record(key.getOwner(), THROTTLED, key.getId(), "");
    }

    /// The authentication a request made with `key` carries: its owner, with the
    /// key's scopes as `SCOPE_` authorities.
    static ApiKeyAuthenticationToken token(OfficeApiKey key) {
        List<String> scopes = new ArrayList<String>();
        String s = key.getScopes();
        int at = 0;
        while (at < s.length()) {
            int sp = s.indexOf(' ', at);
            int end = sp < 0 ? s.length() : sp;
            if (end > at) {
                scopes.add(s.substring(at, end));
            }
            at = end + 1;
        }
        if (key.getDocumentId().length() > 0) {
            scopes.add("document:" + key.getDocumentId());
        }
        return new ApiKeyAuthenticationToken(new ApiKey(key.getId(), key.getOwner(), scopes,
                key.getHash(), PREFIX, key.getLastFour(), key.isRevoked()));
    }

    /// The API key the current request was made with, or null for a session.
    public static ApiKey current() {
        Authentication who = SecurityContextHolder.getContext().getAuthentication();
        if (who instanceof ApiKeyAuthenticationToken) {
            return ((ApiKeyAuthenticationToken) who).getApiKey();
        }
        return null;
    }

    /// Refuses with 403 unless the current request is a session or a key holding `scope`.
    public static void require(String scope) {
        ApiKey key = current();
        if (key != null && !key.getScopes().contains(scope)) {
            throw new ResponseStatusException(403, "This API key lacks the " + scope + " scope");
        }
    }

    /// Refuses with 403 when the current key is restricted to a different document.
    public static void requireDocument(String documentId) {
        String only = restriction(current());
        if (only != null && !only.equals(documentId)) {
            throw new ResponseStatusException(403, "This API key is limited to another document");
        }
    }

    /// The one document `key` is limited to, or null.
    public static String restriction(ApiKey key) {
        if (key == null) {
            return null;
        }
        for (String s : key.getScopes()) {
            if (s.startsWith("document:")) {
                return s.substring(9);
            }
        }
        return null;
    }

    static String normalizeScopes(String scopes) {
        StringBuilder out = new StringBuilder();
        if (scopes == null) {
            return "";
        }
        for (String known : SCOPES) {
            if (containsWord(scopes, known)) {
                if (out.length() > 0) {
                    out.append(' ');
                }
                out.append(known);
            }
        }
        return out.toString();
    }

    private static boolean containsWord(String list, String word) {
        int at = list.indexOf(word);
        while (at >= 0) {
            int end = at + word.length();
            boolean startOk = at == 0 || list.charAt(at - 1) == ' ' || list.charAt(at - 1) == ',';
            boolean endOk = end == list.length() || list.charAt(end) == ' '
                    || list.charAt(end) == ',';
            if (startOk && endOk) {
                return true;
            }
            at = list.indexOf(word, at + 1);
        }
        return false;
    }

    static String hash(String salt, String secret) {
        byte[] s = utf8(salt);
        byte[] k = utf8(secret);
        byte[] both = new byte[s.length + k.length];
        System.arraycopy(s, 0, both, 0, s.length);
        System.arraycopy(k, 0, both, s.length, k.length);
        return Ids.hex(Crypto.sha256(both));
    }

    private static byte[] utf8(String s) {
        try {
            return s.getBytes("UTF-8");
        } catch (java.io.UnsupportedEncodingException e) {
            throw new IllegalStateException(e);
        }
    }

    private static String clip(String s, int max) {
        return s.length() <= max ? s : s.substring(0, max);
    }

    private static ApiKeyDto dto(OfficeApiKey k, String secret) {
        return new ApiKeyDto(k.getId(), k.getName(), k.getOwner(), k.getScopes(),
                k.getDocumentId(), k.getLastFour(), k.getCreatedAt().toString(), k.isRevoked(),
                secret);
    }
}
