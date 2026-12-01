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
package com.codenameone.office.model;

import com.codename1.security.Aes;
import com.codename1.security.Hmac;
import com.codename1.security.Pbkdf2;
import com.codename1.security.SecureRandom;

import java.io.IOException;
import java.nio.charset.StandardCharsets;

/// Password protection for a saved `.cn1office` file.
///
/// The sealed form is `CN1OFFICE-ENC1`, a 16 byte salt, a 16 byte IV, the AES-256-CBC
/// cipher text of the zip (PKCS#7 padded) and an HMAC-SHA256 tag over everything before
/// it. Both keys come from PBKDF2-HMAC-SHA256 of the password. The tag is checked before
/// anything is decrypted, so a wrong password is reported as such and never yields garbage.
public final class FileCrypto {
    private static final byte[] MAGIC = "CN1OFFICE-ENC1".getBytes(StandardCharsets.US_ASCII);
    private static final int SALT = 16;
    private static final int IV = 16;
    private static final int TAG = 32;
    private static final int BLOCK = 16;
    private static final int ITERATIONS = 20000;
    private static final String DAMAGED = "Damaged protected file";

    /// Thrown by `decrypt` when the password does not open the file.
    public static final class WrongPasswordException extends IOException {
        private static final long serialVersionUID = 1L;

        WrongPasswordException() {
            super("The password is not correct.");
        }
    }

    private FileCrypto() {
    }

    /// Whether `data` is a sealed file.
    ///
    /// #### Parameters
    ///
    /// - `data`: the saved bytes
    ///
    /// #### Returns
    ///
    /// true when a password is needed to read it
    public static boolean isEncrypted(byte[] data) {
        if (data == null || data.length < MAGIC.length) {
            return false;
        }
        for (int i = 0; i < MAGIC.length; i++) {
            if (data[i] != MAGIC[i]) {
                return false;
            }
        }
        return true;
    }

    /// Seals `plain` with `password`.
    ///
    /// #### Parameters
    ///
    /// - `plain`: the file's bytes
    ///
    /// - `password`: a non-empty password
    ///
    /// #### Returns
    ///
    /// the sealed bytes
    public static byte[] encrypt(byte[] plain, String password) {
        byte[] salt = SecureRandom.bytes(SALT);
        byte[] iv = SecureRandom.bytes(IV);
        byte[][] keys = keys(password, salt);
        int pad = BLOCK - plain.length % BLOCK;
        byte[] padded = new byte[plain.length + pad];
        System.arraycopy(plain, 0, padded, 0, plain.length);
        for (int i = plain.length; i < padded.length; i++) {
            padded[i] = (byte) pad;
        }
        byte[] ct = Aes.cbcEncrypt(keys[0], iv, padded);
        int head = MAGIC.length + SALT + IV;
        byte[] body = new byte[head + ct.length];
        System.arraycopy(MAGIC, 0, body, 0, MAGIC.length);
        System.arraycopy(salt, 0, body, MAGIC.length, SALT);
        System.arraycopy(iv, 0, body, MAGIC.length + SALT, IV);
        System.arraycopy(ct, 0, body, head, ct.length);
        byte[] out = new byte[body.length + TAG];
        System.arraycopy(body, 0, out, 0, body.length);
        System.arraycopy(Hmac.sha256(keys[1], body), 0, out, body.length, TAG);
        return out;
    }

    /// Opens a sealed file.
    ///
    /// #### Parameters
    ///
    /// - `sealed`: bytes written by `encrypt`
    ///
    /// - `password`: the password
    ///
    /// #### Returns
    ///
    /// the file's bytes
    ///
    /// #### Throws
    ///
    /// - `IOException`: `WrongPasswordException` for a wrong password, or when the file is damaged
    public static byte[] decrypt(byte[] sealed, String password) throws IOException {
        int head = MAGIC.length + SALT + IV;
        if (!isEncrypted(sealed) || sealed.length < head + BLOCK + TAG || (sealed.length - head - TAG) % BLOCK != 0) {
            throw new IOException(DAMAGED);
        }
        if (password == null || password.length() == 0) {
            throw new WrongPasswordException();
        }
        byte[] salt = new byte[SALT];
        byte[] iv = new byte[IV];
        System.arraycopy(sealed, MAGIC.length, salt, 0, SALT);
        System.arraycopy(sealed, MAGIC.length + SALT, iv, 0, IV);
        byte[][] keys = keys(password, salt);
        byte[] body = new byte[sealed.length - TAG];
        System.arraycopy(sealed, 0, body, 0, body.length);
        byte[] tag = new byte[TAG];
        System.arraycopy(sealed, body.length, tag, 0, TAG);
        if (!Hmac.constantTimeEquals(tag, Hmac.sha256(keys[1], body))) {
            throw new WrongPasswordException();
        }
        byte[] ct = new byte[body.length - head];
        System.arraycopy(body, head, ct, 0, ct.length);
        byte[] padded = Aes.cbcDecrypt(keys[0], iv, ct);
        int pad = padded[padded.length - 1] & 0xff;
        if (pad < 1 || pad > BLOCK) {
            throw new IOException(DAMAGED);
        }
        byte[] plain = new byte[padded.length - pad];
        System.arraycopy(padded, 0, plain, 0, plain.length);
        return plain;
    }

    private static byte[][] keys(String password, byte[] salt) {
        byte[] k = Pbkdf2.hmacSha256(password.getBytes(StandardCharsets.UTF_8), salt, ITERATIONS, 64);
        byte[] enc = new byte[32];
        byte[] mac = new byte[32];
        System.arraycopy(k, 0, enc, 0, 32);
        System.arraycopy(k, 32, mac, 0, 32);
        return new byte[][]{enc, mac};
    }
}
