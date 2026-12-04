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
package com.codenameone.office.script;

import com.codename1.security.HybridSignature;
import com.codename1.util.Base64;

import java.nio.charset.StandardCharsets;

/// Detached signatures for macros, for an organization whose policy runs
/// signed macros only.
///
/// The organization publishes one or more [HybridSignature] public keys in its
/// policy (`macroSigningKeys`, Base64, one per line). A signed macro carries
/// `macros/<name>.sig` in the file: the Base64 signature over the macro's name,
/// a newline and its UTF-8 source, under a fixed domain-separation context.
/// Changing the name or one byte of the source makes the signature fail.
public final class MacroSigning {
    private static final byte[] CONTEXT = "cn1-office-macro-v1".getBytes(StandardCharsets.UTF_8);

    private MacroSigning() {
    }

    private static byte[] message(String name, String source) {
        return (name + "\n" + source).getBytes(StandardCharsets.UTF_8);
    }

    /// A new signing key pair: `{publicKeyBase64, privateKeyBase64}`. The public
    /// key goes into the policy; the private key stays with the administrator.
    ///
    /// #### Returns
    ///
    /// the public and the private key, Base64
    public static String[] generateKeyPair() {
        byte[][] pair = HybridSignature.generateKeyPair();
        return new String[] {Base64.encodeNoNewline(pair[0]), Base64.encodeNoNewline(pair[1])};
    }

    /// Signs a macro.
    ///
    /// #### Parameters
    ///
    /// - `privateKey`: the administrator's private key, Base64
    /// - `name`: the macro name
    /// - `source`: the macro source
    ///
    /// #### Returns
    ///
    /// the Base64 signature, or null when `privateKey` is not a signing key
    public static String sign(String privateKey, String name, String source) {
        byte[] key = decode(privateKey);
        if (key.length != HybridSignature.PRIVATE_KEY_BYTES || source == null) {
            return null;
        }
        return Base64.encodeNoNewline(HybridSignature.sign(key, message(name, source), CONTEXT));
    }

    /// Whether `signature` is a valid signature of the macro by any of `keys`.
    ///
    /// #### Parameters
    ///
    /// - `name`: the macro name
    /// - `source`: the macro source
    /// - `signature`: the Base64 signature, or null
    /// - `keys`: the organization's public keys, Base64, one per line
    ///
    /// #### Returns
    ///
    /// true when one of the keys verifies it
    public static boolean verify(String name, String source, String signature, String keys) {
        byte[] sig = decode(signature);
        if (sig.length != HybridSignature.SIGNATURE_BYTES || keys == null || source == null) {
            return false;
        }
        byte[] msg = message(name, source);
        int at = 0;
        while (at < keys.length()) {
            int end = keys.indexOf('\n', at);
            if (end < 0) {
                end = keys.length();
            }
            byte[] key = decode(keys.substring(at, end));
            if (key.length == HybridSignature.PUBLIC_KEY_BYTES
                    && HybridSignature.verify(msg, sig, key, CONTEXT)) {
                return true;
            }
            at = end + 1;
        }
        return false;
    }

    private static byte[] decode(String text) {
        if (text == null) {
            return new byte[0];
        }
        String t = text.trim();
        if (t.length() == 0) {
            return new byte[0];
        }
        for (int i = 0; i < t.length(); i++) {
            char c = t.charAt(i);
            boolean ok = c >= 'A' && c <= 'Z' || c >= 'a' && c <= 'z' || c >= '0' && c <= '9'
                    || c == '+' || c == '/' || c == '=';
            if (!ok) {
                return new byte[0];
            }
        }
        return Base64.decode(t.getBytes(StandardCharsets.ISO_8859_1));
    }
}
