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

import java.io.IOException;
import java.io.UnsupportedEncodingException;
import java.net.URLDecoder;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.util.Base64;
import java.util.LinkedHashMap;
import java.util.Map;
import javax.crypto.Cipher;
import javax.crypto.spec.GCMParameterSpec;
import javax.crypto.spec.SecretKeySpec;

/// Seals bucket credentials at rest: AES-256-GCM under a key derived (SHA-256) from
/// `office.storage.secret-key`, a fresh 96-bit nonce per value, written as
/// `g1:<Base64 of nonce and ciphertext>`. Without the setting nothing is sealed, and
/// connecting a bucket is refused.
final class StorageCrypto {
    private static final String PREFIX = "g1:";
    private static final int NONCE = 12;
    private final byte[] key;
    private final SecureRandom random = new SecureRandom();

    StorageCrypto(String secret) {
        String s = secret == null ? "" : secret.trim();
        this.key = s.isEmpty() ? null : sha256(s.getBytes(StandardCharsets.UTF_8));
    }

    static byte[] sha256(byte[] in) {
        try {
            return MessageDigest.getInstance("SHA-256").digest(in);
        } catch (GeneralSecurityException impossible) {
            throw new IllegalStateException(impossible);
        }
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
        try {
            byte[] nonce = new byte[NONCE];
            random.nextBytes(nonce);
            Cipher c = Cipher.getInstance("AES/GCM/NoPadding");
            c.init(Cipher.ENCRYPT_MODE, new SecretKeySpec(key, "AES"), new GCMParameterSpec(128, nonce));
            byte[] body = c.doFinal(plain.getBytes(StandardCharsets.UTF_8));
            byte[] out = new byte[NONCE + body.length];
            System.arraycopy(nonce, 0, out, 0, NONCE);
            System.arraycopy(body, 0, out, NONCE, body.length);
            return PREFIX + Base64.getEncoder().encodeToString(out);
        } catch (GeneralSecurityException failed) {
            throw new IOException("The credential could not be sealed", failed);
        }
    }

    /// What [#seal] sealed; an IOException when the key differs or the text was changed.
    String open(String sealed) throws IOException {
        if (key == null) {
            throw new IOException("office.storage.secret-key is not set, so the stored credential cannot be read");
        }
        if (sealed == null || !sealed.startsWith(PREFIX)) {
            throw new IOException("The stored credential is not sealed");
        }
        try {
            byte[] in = Base64.getDecoder().decode(sealed.substring(PREFIX.length()));
            if (in.length <= NONCE) {
                throw new IOException("The stored credential is truncated");
            }
            Cipher c = Cipher.getInstance("AES/GCM/NoPadding");
            c.init(Cipher.DECRYPT_MODE, new SecretKeySpec(key, "AES"), new GCMParameterSpec(128, in, 0, NONCE));
            return new String(c.doFinal(in, NONCE, in.length - NONCE), StandardCharsets.UTF_8);
        } catch (GeneralSecurityException | IllegalArgumentException failed) {
            throw new IOException("The stored credential cannot be read: office.storage.secret-key changed", failed);
        }
    }

    /// `values` as one line of URL-encoded `name=value` pairs.
    static String encode(Map<String, String> values) {
        StringBuilder b = new StringBuilder();
        try {
            for (Map.Entry<String, String> e : values.entrySet()) {
                if (b.length() > 0) {
                    b.append('&');
                }
                b.append(URLEncoder.encode(e.getKey(), "UTF-8")).append('=')
                        .append(URLEncoder.encode(e.getValue(), "UTF-8"));
            }
        } catch (UnsupportedEncodingException impossible) {
            throw new IllegalStateException(impossible);
        }
        return b.toString();
    }

    /// What [#encode] wrote.
    static Map<String, String> decode(String line) {
        Map<String, String> out = new LinkedHashMap<String, String>();
        try {
            for (String pair : line.split("&")) {
                int eq = pair.indexOf('=');
                if (eq > 0) {
                    out.put(URLDecoder.decode(pair.substring(0, eq), "UTF-8"),
                            URLDecoder.decode(pair.substring(eq + 1), "UTF-8"));
                }
            }
        } catch (UnsupportedEncodingException impossible) {
            throw new IllegalStateException(impossible);
        }
        return out;
    }
}
