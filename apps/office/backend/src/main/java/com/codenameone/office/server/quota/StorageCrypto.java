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

import com.codename1.backend.Crypto;
import com.codename1.backend.Json;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.Base64;
import java.util.LinkedHashMap;
import java.util.Map;

/// Seals bucket credentials at rest: AES-256-GCM ([Crypto#aesGcmEncrypt], which
/// the native build has too) under a key derived (SHA-256) from
/// `office.storage.secret-key`, a fresh 96-bit nonce per value, written as
/// `g1:<Base64 of nonce and ciphertext>`. Without the setting nothing is sealed, and
/// connecting a bucket is refused.
final class StorageCrypto {
    private static final String PREFIX = "g1:";
    private static final int NONCE = 12;
    private final byte[] key;

    StorageCrypto(String secret) {
        String s = secret == null ? "" : secret.trim();
        this.key = s.isEmpty() ? null : Crypto.sha256(s.getBytes(StandardCharsets.UTF_8));
    }

    /// Whether a server key is configured.
    boolean ready() {
        return key != null;
    }

    /// `plain`, sealed.
    String seal(String plain) throws IOException {
        if (key == null) {
            throw new IOException("office.storage.secret-key is not set");
        }
        byte[] nonce = Crypto.randomBytes(NONCE);
        byte[] body = Crypto.aesGcmEncrypt(key, nonce, null, plain.getBytes(StandardCharsets.UTF_8));
        byte[] out = new byte[NONCE + body.length];
        System.arraycopy(nonce, 0, out, 0, NONCE);
        System.arraycopy(body, 0, out, NONCE, body.length);
        return PREFIX + Base64.getEncoder().encodeToString(out);
    }

    /// What [#seal] sealed; an IOException when the key differs or the text was changed.
    String open(String sealed) throws IOException {
        if (key == null) {
            throw new IOException("office.storage.secret-key is not set, so the stored credential cannot be read");
        }
        if (sealed == null || !sealed.startsWith(PREFIX)) {
            throw new IOException("The stored credential is not sealed");
        }
        byte[] in;
        try {
            in = Base64.getDecoder().decode(sealed.substring(PREFIX.length()));
        } catch (IllegalArgumentException bad) {
            throw new IOException("The stored credential is not sealed", bad);
        }
        if (in.length <= NONCE) {
            throw new IOException("The stored credential is truncated");
        }
        byte[] nonce = new byte[NONCE];
        byte[] body = new byte[in.length - NONCE];
        System.arraycopy(in, 0, nonce, 0, NONCE);
        System.arraycopy(in, NONCE, body, 0, body.length);
        byte[] plain = Crypto.aesGcmDecrypt(key, nonce, null, body);
        if (plain == null) {
            throw new IOException("The stored credential cannot be read: office.storage.secret-key changed");
        }
        return new String(plain, StandardCharsets.UTF_8);
    }

    /// `values` as a JSON object.
    static String encode(Map<String, String> values) {
        return Json.write(values);
    }

    /// What [#encode] wrote.
    static Map<String, String> decode(String json) throws IOException {
        Map<String, String> out = new LinkedHashMap<String, String>();
        for (Object e : Json.parseObject(json).entrySet()) {
            Map.Entry entry = (Map.Entry) e;
            if (entry.getValue() instanceof String) {
                out.put(String.valueOf(entry.getKey()), (String) entry.getValue());
            }
        }
        return out;
    }
}
