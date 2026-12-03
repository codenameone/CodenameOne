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
package com.codename1.backend.security.crypto;

import com.codename1.backend.Crypto;
import java.io.IOException;

/// scrypt (RFC 7914) as a [PasswordEncoder], reading and writing the layouts
/// the frameworks a user table comes from store it in.
///
/// | format | stored value |
/// |---|---|
/// | [Format#SPRING] | `$<hex params>$<base64 salt>$<base64 key>` -- Spring Security's `SCryptPasswordEncoder` |
/// | [Format#DJANGO] | `scrypt$<N>$<salt>$<r>$<p>$<base64 key>` |
/// | [Format#WERKZEUG] | `scrypt:<N>:<r>:<p>$<salt>$<hex key>` |
/// | [Format#PASSLIB] | `$scrypt$ln=<log2 N>,r=<r>,p=<p>$<ab64 salt>$<ab64 key>` |
///
/// [PasswordEncoderFactories#createDelegatingPasswordEncoder()] registers the
/// Spring layout as `{scrypt}`. For a Django or Werkzeug table, register one
/// under an id of its own, as with [ModularPbkdf2PasswordEncoder]:
///
/// ```java
/// encoders.put("werkzeug-scrypt", new SCryptPasswordEncoder(SCryptPasswordEncoder.Format.WERKZEUG));
/// ```
///
/// A stored value names its own cost, and scrypt's cost is memory:
/// `128 * N * r` bytes. One asking for more than `maxMemory` (128 MB by
/// default) or for more than `maxParallelism` passes does not verify, so a
/// hostile row cannot take the server's heap. Werkzeug's default (`N = 32768,
/// r = 8`) needs 32 MB.
///
/// scrypt is computed in Java here, one pass after another. A login occupies
/// its host thread for the whole computation, so the encoding cost stays
/// modest; rows are re-hashed with the default encoder as their owners sign in
/// when this is not the encoding id.
public final class SCryptPasswordEncoder implements PasswordEncoder {
    /// The stored layouts read and written.
    public enum Format {
        SPRING,
        DJANGO,
        WERKZEUG,
        PASSLIB
    }

    private final Format format;
    private final int cpuCost;
    private final int memoryCost;
    private final int parallelization;
    private final int keyLength;
    private final int saltLength;
    private long maxMemory = 128L * 1024 * 1024;
    private int maxParallelism = 16;

    /// Spring's layout with Spring's defaults for a new hash
    /// (`N = 65536, r = 8, p = 1`, 32 byte key, 16 byte salt).
    public SCryptPasswordEncoder() {
        this(Format.SPRING);
    }

    /// `format`, writing new hashes with that framework's defaults.
    public SCryptPasswordEncoder(Format format) {
        this(format, format == Format.SPRING ? 65536 : format == Format.PASSLIB ? 65536 : 32768,
                8, 1, format == Format.SPRING || format == Format.PASSLIB ? 32 : 64, 16);
    }

    /// Spring's constructor: the cost parameters a new hash is written with.
    public SCryptPasswordEncoder(int cpuCost, int memoryCost, int parallelization, int keyLength,
                                 int saltLength) {
        this(Format.SPRING, cpuCost, memoryCost, parallelization, keyLength, saltLength);
    }

    /// `format` with the cost parameters a new hash is written with.
    public SCryptPasswordEncoder(Format format, int cpuCost, int memoryCost, int parallelization,
                                 int keyLength, int saltLength) {
        if (format == null) {
            throw new IllegalArgumentException("A format is required");
        }
        if (cpuCost < 2 || (cpuCost & (cpuCost - 1)) != 0) {
            throw new IllegalArgumentException("cpuCost must be a power of 2 greater than 1");
        }
        if (memoryCost < 1 || parallelization < 1 || keyLength < 1 || saltLength < 1) {
            throw new IllegalArgumentException("Cost, key and salt lengths must be positive");
        }
        this.format = format;
        this.cpuCost = cpuCost;
        this.memoryCost = memoryCost;
        this.parallelization = parallelization;
        this.keyLength = keyLength;
        this.saltLength = saltLength;
    }

    /// Spring's defaults as of Spring Security 5.8: `N = 65536, r = 8, p = 1`.
    public static SCryptPasswordEncoder defaultsForSpringSecurity_v5_8() { //NOPMD MethodNamingConventions - Spring's name
        return new SCryptPasswordEncoder(65536, 8, 1, 32, 16);
    }

    /// The most memory, `128 * N * r` bytes, a stored value may ask for.
    public void setMaxMemory(long maxMemory) {
        if (maxMemory < 1024) {
            throw new IllegalArgumentException("maxMemory is too small");
        }
        this.maxMemory = maxMemory;
    }

    /// The largest `p` a stored value may ask for. Default 16.
    public void setMaxParallelism(int maxParallelism) {
        if (maxParallelism < 1) {
            throw new IllegalArgumentException("maxParallelism must be positive");
        }
        this.maxParallelism = maxParallelism;
    }

    @Override
    public String encode(CharSequence rawPassword) {
        if (rawPassword == null) {
            throw new IllegalArgumentException("rawPassword cannot be null");
        }
        byte[] random;
        try {
            random = Crypto.randomBytes(saltLength);
        } catch (IOException err) {
            throw new IllegalStateException("Could not hash a password: " + err.getMessage(), err);
        }
        byte[] password = HashText.utf8(rawPassword.toString());
        switch (format) {
            case DJANGO: {
                // Django and Werkzeug use the salt's characters as the salt.
                String salt = HashText.hex(random);
                byte[] key = scrypt(password, HashText.utf8(salt), cpuCost, memoryCost,
                        parallelization, keyLength);
                return "scrypt$" + cpuCost + "$" + salt + "$" + memoryCost + "$" + parallelization
                        + "$" + com.codename1.backend.Base64.encode(key);
            }
            case WERKZEUG: {
                String salt = HashText.hex(random);
                byte[] key = scrypt(password, HashText.utf8(salt), cpuCost, memoryCost,
                        parallelization, keyLength);
                return "scrypt:" + cpuCost + ":" + memoryCost + ":" + parallelization + "$" + salt
                        + "$" + HashText.hex(key);
            }
            case PASSLIB: {
                byte[] key = scrypt(password, random, cpuCost, memoryCost, parallelization,
                        keyLength);
                return "$scrypt$ln=" + log2(cpuCost) + ",r=" + memoryCost + ",p=" + parallelization
                        + "$" + HashText.toAb64(random) + "$" + HashText.toAb64(key);
            }
            default: {
                byte[] key = scrypt(password, random, cpuCost, memoryCost, parallelization,
                        keyLength);
                long params = ((long) log2(cpuCost) << 16) | ((long) memoryCost << 8)
                        | parallelization;
                return "$" + Long.toHexString(params) + "$"
                        + com.codename1.backend.Base64.encode(random) + "$"
                        + com.codename1.backend.Base64.encode(key);
            }
        }
    }

    @Override
    public boolean matches(CharSequence rawPassword, String encodedPassword) {
        if (rawPassword == null || encodedPassword == null || encodedPassword.length() == 0) {
            return false;
        }
        Parsed parsed = readable(encodedPassword);
        if (parsed == null) {
            return false;
        }
        byte[] actual = scrypt(HashText.utf8(rawPassword.toString()), parsed.salt, parsed.n,
                parsed.r, parsed.p, parsed.key.length);
        return Crypto.equalsConstantTime(parsed.key, actual);
    }

    /// True when the stored value was written with weaker parameters than
    /// this encoder writes; always true for a layout other than Spring's.
    @Override
    public boolean upgradeEncoding(String encodedPassword) {
        Parsed parsed = encodedPassword == null ? null : parse(encodedPassword);
        if (parsed == null || format != Format.SPRING) {
            return true;
        }
        return parsed.n < cpuCost || parsed.r < memoryCost || parsed.p < parallelization;
    }

    /// Whether `encodedPassword` is a value of this layout within the memory
    /// and parallelism limits. What a migration asks before importing a row.
    public boolean isReadable(String encodedPassword) {
        return encodedPassword != null && readable(encodedPassword) != null;
    }

    private Parsed readable(String encodedPassword) {
        Parsed parsed = parse(encodedPassword);
        if (parsed == null || parsed.n < 2 || (parsed.n & (parsed.n - 1)) != 0 || parsed.r < 1
                || parsed.p < 1 || parsed.p > maxParallelism || parsed.key.length < 16
                || parsed.key.length > 128 || parsed.salt.length == 0) {
            return null;
        }
        if (128L * parsed.n * parsed.r > maxMemory || 128L * parsed.r * parsed.p > maxMemory) {
            return null;
        }
        return parsed;
    }

    private static final class Parsed {
        long n;
        int r;
        int p;
        byte[] salt;
        byte[] key;
    }

    private Parsed parse(String value) {
        Parsed out = new Parsed();
        String[] parts = ModularPbkdf2PasswordEncoder.splitOn(value, '$');
        switch (format) {
            case DJANGO: {
                if (parts.length != 6 || !"scrypt".equals(parts[0])) {
                    return null;
                }
                out.n = HashText.number(parts[1]);
                out.salt = HashText.utf8(parts[2]);
                out.r = (int) HashText.number(parts[3]);
                out.p = (int) HashText.number(parts[4]);
                out.key = HashText.b64(parts[5]);
                break;
            }
            case WERKZEUG: {
                if (parts.length != 3 || !parts[0].startsWith("scrypt:")) {
                    return null;
                }
                String[] cost = ModularPbkdf2PasswordEncoder.splitOn(parts[0], ':');
                if (cost.length != 4) {
                    return null;
                }
                out.n = HashText.number(cost[1]);
                out.r = (int) HashText.number(cost[2]);
                out.p = (int) HashText.number(cost[3]);
                out.salt = HashText.utf8(parts[1]);
                out.key = HashText.unhex(parts[2]);
                break;
            }
            case PASSLIB: {
                if (parts.length != 5 || parts[0].length() != 0 || !"scrypt".equals(parts[1])) {
                    return null;
                }
                long ln = -1;
                out.r = -1;
                out.p = -1;
                for (String setting : ModularPbkdf2PasswordEncoder.splitOn(parts[2], ',')) {
                    if (setting.startsWith("ln=")) {
                        ln = HashText.number(setting.substring(3));
                    } else if (setting.startsWith("r=")) {
                        out.r = (int) HashText.number(setting.substring(2));
                    } else if (setting.startsWith("p=")) {
                        out.p = (int) HashText.number(setting.substring(2));
                    } else {
                        return null;
                    }
                }
                if (ln < 1 || ln > 40) {
                    return null;
                }
                out.n = 1L << ln;
                out.salt = HashText.ab64(parts[3]);
                out.key = HashText.ab64(parts[4]);
                break;
            }
            default: {
                if (parts.length != 4 || parts[0].length() != 0 || parts[1].length() == 0
                        || parts[1].length() > 8) {
                    return null;
                }
                long params;
                try {
                    params = Long.parseLong(parts[1], 16);
                } catch (NumberFormatException err) {
                    return null;
                }
                long ln = params >> 16;
                if (ln < 1 || ln > 40) {
                    return null;
                }
                out.n = 1L << ln;
                out.r = (int) ((params >> 8) & 0xff);
                out.p = (int) (params & 0xff);
                out.salt = HashText.b64(parts[2]);
                out.key = HashText.b64(parts[3]);
                break;
            }
        }
        if (out.n < 0 || out.r < 0 || out.p < 0 || out.salt == null || out.key == null) {
            return null;
        }
        return out;
    }

    private static int log2(long value) {
        int out = 0;
        while ((1L << out) < value) {
            out++;
        }
        return out;
    }

    /// RFC 7914 scrypt. `n` must be a power of 2 the caller has bounded.
    static byte[] scrypt(byte[] password, byte[] salt, long n, int r, int p, int length) {
        try {
            int blockBytes = 128 * r;
            byte[] b = Crypto.pbkdf2(Crypto.SHA256, password, salt, 1, p * blockBytes);
            int words = 32 * r;
            int[] x = new int[words];
            int[] v = new int[(int) n * words];
            int[] y = new int[words];
            int[] scratch = new int[16];
            for (int block = 0 ; block < p ; block++) {
                int offset = block * blockBytes;
                for (int iter = 0 ; iter < words ; iter++) {
                    int at = offset + iter * 4;
                    x[iter] = (b[at] & 0xff) | ((b[at + 1] & 0xff) << 8)
                            | ((b[at + 2] & 0xff) << 16) | ((b[at + 3] & 0xff) << 24);
                }
                for (int iter = 0 ; iter < n ; iter++) {
                    System.arraycopy(x, 0, v, iter * words, words);
                    blockMix(x, y, scratch, r);
                }
                int mask = (int) n - 1;
                for (int iter = 0 ; iter < n ; iter++) {
                    int j = x[(2 * r - 1) * 16] & mask;
                    int base = j * words;
                    for (int k = 0 ; k < words ; k++) {
                        x[k] ^= v[base + k];
                    }
                    blockMix(x, y, scratch, r);
                }
                for (int iter = 0 ; iter < words ; iter++) {
                    int at = offset + iter * 4;
                    int w = x[iter];
                    b[at] = (byte) w;
                    b[at + 1] = (byte) (w >>> 8);
                    b[at + 2] = (byte) (w >>> 16);
                    b[at + 3] = (byte) (w >>> 24);
                }
            }
            return Crypto.pbkdf2(Crypto.SHA256, password, b, 1, length);
        } catch (IOException err) {
            throw new IllegalStateException("Could not hash a password: " + err.getMessage(), err);
        }
    }

    /// scryptBlockMix in place on `b`, using `y` as the output buffer.
    private static void blockMix(int[] b, int[] y, int[] t, int r) {
        System.arraycopy(b, (2 * r - 1) * 16, t, 0, 16);
        for (int iter = 0 ; iter < 2 * r ; iter++) {
            for (int k = 0 ; k < 16 ; k++) {
                t[k] ^= b[iter * 16 + k];
            }
            salsa208(t);
            // even blocks to the first half, odd to the second
            int dest = ((iter & 1) == 0 ? iter / 2 : r + iter / 2) * 16;
            System.arraycopy(t, 0, y, dest, 16);
        }
        System.arraycopy(y, 0, b, 0, 32 * r);
    }

    private static int rotl(int a, int b) {
        return (a << b) | (a >>> (32 - b));
    }

    private static void salsa208(int[] b) {
        int x0 = b[0], x1 = b[1], x2 = b[2], x3 = b[3], x4 = b[4], x5 = b[5], x6 = b[6]; //NOPMD OneDeclarationPerLine - the cipher's state
        int x7 = b[7], x8 = b[8], x9 = b[9], x10 = b[10], x11 = b[11], x12 = b[12]; //NOPMD OneDeclarationPerLine - the cipher's state
        int x13 = b[13], x14 = b[14], x15 = b[15]; //NOPMD OneDeclarationPerLine - the cipher's state
        for (int iter = 0 ; iter < 8 ; iter += 2) {
            x4 ^= rotl(x0 + x12, 7);   x8 ^= rotl(x4 + x0, 9);
            x12 ^= rotl(x8 + x4, 13);  x0 ^= rotl(x12 + x8, 18);
            x9 ^= rotl(x5 + x1, 7);    x13 ^= rotl(x9 + x5, 9);
            x1 ^= rotl(x13 + x9, 13);  x5 ^= rotl(x1 + x13, 18);
            x14 ^= rotl(x10 + x6, 7);  x2 ^= rotl(x14 + x10, 9);
            x6 ^= rotl(x2 + x14, 13);  x10 ^= rotl(x6 + x2, 18);
            x3 ^= rotl(x15 + x11, 7);  x7 ^= rotl(x3 + x15, 9);
            x11 ^= rotl(x7 + x3, 13);  x15 ^= rotl(x11 + x7, 18);
            x1 ^= rotl(x0 + x3, 7);    x2 ^= rotl(x1 + x0, 9);
            x3 ^= rotl(x2 + x1, 13);   x0 ^= rotl(x3 + x2, 18);
            x6 ^= rotl(x5 + x4, 7);    x7 ^= rotl(x6 + x5, 9);
            x4 ^= rotl(x7 + x6, 13);   x5 ^= rotl(x4 + x7, 18);
            x11 ^= rotl(x10 + x9, 7);  x8 ^= rotl(x11 + x10, 9);
            x9 ^= rotl(x8 + x11, 13);  x10 ^= rotl(x9 + x8, 18);
            x12 ^= rotl(x15 + x14, 7); x13 ^= rotl(x12 + x15, 9);
            x14 ^= rotl(x13 + x12, 13); x15 ^= rotl(x14 + x13, 18);
        }
        b[0] += x0; b[1] += x1; b[2] += x2; b[3] += x3; b[4] += x4; b[5] += x5; b[6] += x6;
        b[7] += x7; b[8] += x8; b[9] += x9; b[10] += x10; b[11] += x11; b[12] += x12;
        b[13] += x13; b[14] += x14; b[15] += x15;
    }
}
