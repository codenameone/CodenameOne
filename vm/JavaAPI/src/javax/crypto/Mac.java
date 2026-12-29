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
package javax.crypto;

import java.security.InvalidKeyException;
import java.security.Key;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.Arrays;

/// HMAC (RFC 2104) over [MessageDigest]: `HmacMD5`, `HmacSHA1`, `HmacSHA224`,
/// `HmacSHA256`, `HmacSHA384` and `HmacSHA512`, where the platform has the
/// digest.
///
/// There are no providers here.
public final class Mac {
    private final String algorithm;
    private final MessageDigest digest;
    private final int blockSize;
    private byte[] inner;
    private byte[] outer;

    private Mac(String algorithm, MessageDigest digest) {
        this.algorithm = algorithm;
        this.digest = digest;
        this.blockSize = digest.getDigestLength() > 32 ? 128 : 64;
    }

    public static Mac getInstance(String algorithm) throws NoSuchAlgorithmException {
        if (algorithm == null) {
            throw new NullPointerException("null algorithm name");
        }
        String name = null;
        if ("HmacSHA256".equalsIgnoreCase(algorithm)) {
            name = "SHA-256";
        } else if ("HmacSHA1".equalsIgnoreCase(algorithm)) {
            name = "SHA-1";
        } else if ("HmacSHA512".equalsIgnoreCase(algorithm)) {
            name = "SHA-512";
        } else if ("HmacSHA384".equalsIgnoreCase(algorithm)) {
            name = "SHA-384";
        } else if ("HmacSHA224".equalsIgnoreCase(algorithm)) {
            name = "SHA-224";
        } else if ("HmacMD5".equalsIgnoreCase(algorithm)) {
            name = "MD5";
        }
        if (name == null) {
            throw new NoSuchAlgorithmException("Algorithm " + algorithm + " not available");
        }
        return new Mac(algorithm, MessageDigest.getInstance(name));
    }

    public String getAlgorithm() {
        return algorithm;
    }

    public int getMacLength() {
        return digest.getDigestLength();
    }

    public void init(Key key) throws InvalidKeyException {
        if (!(key instanceof SecretKey)) {
            throw new InvalidKeyException("Secret key expected");
        }
        byte[] secret = key.getEncoded();
        if (secret == null) {
            throw new InvalidKeyException("Missing key data");
        }
        digest.reset();
        if (secret.length > blockSize) {
            secret = digest.digest(secret);
        }
        byte[] first = Arrays.copyOf(secret, blockSize);
        byte[] second = Arrays.copyOf(secret, blockSize);
        for (int i = 0; i < blockSize; i++) {
            first[i] ^= 0x36;
            second[i] ^= 0x5c;
        }
        inner = first;
        outer = second;
        digest.update(inner);
    }

    private void requireKey() {
        if (inner == null) {
            throw new IllegalStateException("MAC not initialized");
        }
    }

    public void update(byte input) {
        requireKey();
        digest.update(input);
    }

    public void update(byte[] input) {
        requireKey();
        if (input != null) {
            digest.update(input);
        }
    }

    public void update(byte[] input, int offset, int len) {
        requireKey();
        if (input != null) {
            if (offset < 0 || len < 0 || len > input.length - offset) {
                throw new IllegalArgumentException("Bad arguments");
            }
            digest.update(input, offset, len);
        }
    }

    /// The MAC of everything given so far; the next one starts empty, with the
    /// same key.
    public byte[] doFinal() {
        requireKey();
        byte[] hash = digest.digest();
        digest.update(outer);
        byte[] out = digest.digest(hash);
        digest.update(inner);
        return out;
    }

    public byte[] doFinal(byte[] input) {
        update(input);
        return doFinal();
    }

    /// Forgets what was given since the last MAC; the key stays.
    public void reset() {
        if (inner != null) {
            digest.reset();
            digest.update(inner);
        }
    }
}
