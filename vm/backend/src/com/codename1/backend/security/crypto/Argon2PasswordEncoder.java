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
import com.codename1.security.Argon2;
import java.io.IOException;

/// Argon2 (RFC 9106) as a [PasswordEncoder]: argon2id, argon2i and argon2d,
/// stored in the PHC string format every framework writes.
///
/// | format | stored value |
/// |---|---|
/// | [Format#PHC] | `$argon2id$v=19$m=<KiB>,t=<passes>,p=<lanes>$<salt>$<hash>` -- Spring Security, passlib, argon2-cffi |
/// | [Format#DJANGO] | `argon2$argon2id$v=19$m=...,t=...,p=...$<salt>$<hash>` |
///
/// [PasswordEncoderFactories#createDelegatingPasswordEncoder()] registers the
/// PHC layout as `{argon2}`, which reads what Spring's
/// `Argon2PasswordEncoder` stores. For a Django table, register the Django
/// layout under an id of its own:
///
/// ```java
/// encoders.put("django-argon2", new Argon2PasswordEncoder(Argon2PasswordEncoder.Format.DJANGO));
/// ```
///
/// A stored value names its own cost. One asking for more than `maxMemory`
/// KiB (128 MiB by default), more than `maxIterations` passes (64) or more than
/// `maxParallelism` lanes (64) does not verify, so a hostile row cannot take
/// the server's heap or a host thread for minutes.
///
/// Argon2 is computed in Java here, one lane after another; the lane count
/// changes the result, as it must, but not the threading. A login occupies its
/// host thread for the whole computation.
public final class Argon2PasswordEncoder implements PasswordEncoder {
    /// The stored layouts read and written.
    public enum Format {
        PHC,
        DJANGO
    }

    /// argon2d: data-dependent memory access.
    public static final int ARGON2_D = Argon2.ARGON2_D;
    /// argon2i: data-independent memory access.
    public static final int ARGON2_I = Argon2.ARGON2_I;
    /// argon2id: the hybrid RFC 9106 recommends.
    public static final int ARGON2_ID = Argon2.ARGON2_ID;

    private static final String[] NAMES = {"argon2d", "argon2i", "argon2id"};

    private final Format format;
    private final int saltLength;
    private final int hashLength;
    private final int parallelism;
    private final int memory;
    private final int iterations;
    private long maxMemory = 128 * 1024;
    private int maxIterations = 64;
    private int maxParallelism = 64;

    /// The PHC layout with Spring Security 5.8's defaults for a new hash
    /// (argon2id, 16 byte salt, 32 byte hash, `p = 1`, `m = 16384`, `t = 2`).
    public Argon2PasswordEncoder() {
        this(Format.PHC);
    }

    /// `format`, writing new hashes with that framework's defaults.
    public Argon2PasswordEncoder(Format format) {
        this(format, 16, 32, format == Format.DJANGO ? 8 : 1,
                format == Format.DJANGO ? 102400 : 16384, 2);
    }

    /// Spring's constructor: the cost a new argon2id hash is written with,
    /// memory in KiB.
    public Argon2PasswordEncoder(int saltLength, int hashLength, int parallelism, int memory,
                                 int iterations) {
        this(Format.PHC, saltLength, hashLength, parallelism, memory, iterations);
    }

    /// `format` with the cost a new argon2id hash is written with, memory in
    /// KiB.
    public Argon2PasswordEncoder(Format format, int saltLength, int hashLength, int parallelism,
                                 int memory, int iterations) {
        if (format == null) {
            throw new IllegalArgumentException("A format is required");
        }
        if (saltLength < 8 || hashLength < 4 || parallelism < 1 || iterations < 1
                || memory < 8 * parallelism) {
            throw new IllegalArgumentException("Invalid Argon2 parameters");
        }
        this.format = format;
        this.saltLength = saltLength;
        this.hashLength = hashLength;
        this.parallelism = parallelism;
        this.memory = memory;
        this.iterations = iterations;
    }

    /// Spring's defaults as of Spring Security 5.8.
    public static Argon2PasswordEncoder defaultsForSpringSecurity_v5_8() { //NOPMD MethodNamingConventions - Spring's name
        return new Argon2PasswordEncoder(16, 32, 1, 16384, 2);
    }

    /// The most memory, in KiB, a stored value may ask for. Default 131072.
    public void setMaxMemory(long maxMemoryKib) {
        if (maxMemoryKib < 8) {
            throw new IllegalArgumentException("maxMemory is too small");
        }
        this.maxMemory = maxMemoryKib;
    }

    /// The most passes a stored value may ask for. Default 64.
    public void setMaxIterations(int maxIterations) {
        if (maxIterations < 1) {
            throw new IllegalArgumentException("maxIterations must be positive");
        }
        this.maxIterations = maxIterations;
    }

    /// The most lanes a stored value may ask for. Default 64.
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
        byte[] salt;
        try {
            salt = Crypto.randomBytes(saltLength);
        } catch (IOException err) {
            throw new IllegalStateException("Could not hash a password: " + err.getMessage(), err);
        }
        byte[] hash = Argon2.hash(ARGON2_ID, Argon2.VERSION_13, HashText.utf8(rawPassword.toString()), salt,
                null, null, iterations, memory, parallelism, hashLength);
        String phc = "$argon2id$v=19$m=" + memory + ",t=" + iterations + ",p=" + parallelism
                + "$" + HashText.b64NoPad(salt) + "$" + HashText.b64NoPad(hash);
        return format == Format.DJANGO ? "argon2" + phc : phc;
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
        byte[] actual = Argon2.hash(parsed.type, parsed.version, HashText.utf8(rawPassword.toString()),
                parsed.salt, null, null, parsed.t, parsed.m, parsed.p,
                parsed.hash.length);
        return Crypto.equalsConstantTime(parsed.hash, actual);
    }

    /// True when the stored value is not argon2id or was written with less
    /// memory or fewer passes than this encoder writes; always true for the
    /// Django layout, a format to migrate away from.
    @Override
    public boolean upgradeEncoding(String encodedPassword) {
        Parsed parsed = encodedPassword == null ? null : parse(encodedPassword);
        if (parsed == null || format == Format.DJANGO) {
            return true;
        }
        return parsed.type != ARGON2_ID || parsed.m < memory || parsed.t < iterations;
    }

    /// Whether `encodedPassword` is a value of this layout within the memory,
    /// pass and lane limits. What a migration asks before importing a row.
    public boolean isReadable(String encodedPassword) {
        return encodedPassword != null && readable(encodedPassword) != null;
    }

    private Parsed readable(String encodedPassword) {
        Parsed parsed = parse(encodedPassword);
        if (parsed == null || parsed.p < 1 || parsed.p > maxParallelism || parsed.t < 1
                || parsed.t > maxIterations || parsed.m < 8L * parsed.p || parsed.m > maxMemory
                || parsed.hash.length < 4 || parsed.hash.length > 1024 || parsed.salt.length < 1) {
            return null;
        }
        return parsed;
    }

    private static final class Parsed {
        int type;
        int version;
        int m;
        int t;
        int p;
        byte[] salt;
        byte[] hash;
    }

    private Parsed parse(String value) {
        String phc = value;
        if (format == Format.DJANGO) {
            if (!value.startsWith("argon2$")) {
                return null;
            }
            phc = value.substring(6);
        }
        String[] parts = ModularPbkdf2PasswordEncoder.splitOn(phc, '$');
        // "", type, [v=..], params, salt, hash
        if ((parts.length != 6 && parts.length != 5) || parts[0].length() != 0) {
            return null;
        }
        Parsed out = new Parsed();
        out.type = -1;
        for (int iter = 0 ; iter < NAMES.length ; iter++) {
            if (NAMES[iter].equals(parts[1])) {
                out.type = iter;
            }
        }
        if (out.type < 0) {
            return null;
        }
        int at = 2;
        out.version = Argon2.VERSION_10;
        if (parts.length == 6) {
            if (!parts[2].startsWith("v=")) {
                return null;
            }
            long version = HashText.number(parts[2].substring(2));
            if (version != Argon2.VERSION_10 && version != Argon2.VERSION_13) {
                return null;
            }
            out.version = (int) version;
            at = 3;
        }
        long m = -1;
        long t = -1;
        long p = -1;
        for (String setting : ModularPbkdf2PasswordEncoder.splitOn(parts[at], ',')) {
            if (setting.startsWith("m=")) {
                m = HashText.number(setting.substring(2));
            } else if (setting.startsWith("t=")) {
                t = HashText.number(setting.substring(2));
            } else if (setting.startsWith("p=")) {
                p = HashText.number(setting.substring(2));
            } else {
                return null;
            }
        }
        if (m < 0 || t < 0 || p < 0 || m > Integer.MAX_VALUE || t > Integer.MAX_VALUE
                || p > Integer.MAX_VALUE) {
            return null;
        }
        out.m = (int) m;
        out.t = (int) t;
        out.p = (int) p;
        out.salt = HashText.b64(parts[at + 1]);
        out.hash = HashText.b64(parts[at + 2]);
        if (out.salt == null || out.hash == null) {
            return null;
        }
        return out;
    }
}
