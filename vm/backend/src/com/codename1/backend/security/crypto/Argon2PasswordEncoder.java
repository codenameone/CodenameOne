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
import com.codename1.security.Hash;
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
    public static final int ARGON2_D = 0;
    /// argon2i: data-independent memory access.
    public static final int ARGON2_I = 1;
    /// argon2id: the hybrid RFC 9106 recommends.
    public static final int ARGON2_ID = 2;

    private static final int VERSION_10 = 0x10;
    private static final int VERSION_13 = 0x13;
    private static final int BLOCK_WORDS = 128;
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
        byte[] hash = hash(ARGON2_ID, VERSION_13, HashText.utf8(rawPassword.toString()), salt,
                new byte[0], new byte[0], iterations, memory, parallelism, hashLength);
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
        byte[] actual = hash(parsed.type, parsed.version, HashText.utf8(rawPassword.toString()),
                parsed.salt, new byte[0], new byte[0], parsed.t, parsed.m, parsed.p,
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
        out.version = VERSION_10;
        if (parts.length == 6) {
            if (!parts[2].startsWith("v=")) {
                return null;
            }
            long version = HashText.number(parts[2].substring(2));
            if (version != VERSION_10 && version != VERSION_13) {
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

    /// RFC 9106 Argon2. The caller bounds the cost.
    static byte[] hash(int type, int version, byte[] password, byte[] salt, byte[] secret,
                       byte[] associated, int passes, int memoryKib, int lanes, int tagLength) {
        Hash h0 = Hash.blake2b(64, new byte[0], new byte[0], new byte[0]);
        h0.update(le32(lanes));
        h0.update(le32(tagLength));
        h0.update(le32(memoryKib));
        h0.update(le32(passes));
        h0.update(le32(version));
        h0.update(le32(type));
        h0.update(le32(password.length));
        h0.update(password);
        h0.update(le32(salt.length));
        h0.update(salt);
        h0.update(le32(secret.length));
        h0.update(secret);
        h0.update(le32(associated.length));
        h0.update(associated);
        byte[] seed = new byte[72];
        System.arraycopy(h0.digest(), 0, seed, 0, 64);

        int segmentLength = memoryKib / (4 * lanes);
        int laneLength = segmentLength * 4;
        long[][] memory = new long[lanes * laneLength][];
        for (int lane = 0 ; lane < lanes ; lane++) {
            for (int col = 0 ; col < 2 ; col++) {
                writeLe32(seed, 64, col);
                writeLe32(seed, 68, lane);
                memory[lane * laneLength + col] = toWords(hashLong(seed, 1024));
            }
        }
        long[] scratch = new long[BLOCK_WORDS];
        long[] work = new long[BLOCK_WORDS];
        long[] address = new long[BLOCK_WORDS];
        long[] input = new long[BLOCK_WORDS];
        long[] zero = new long[BLOCK_WORDS];
        for (int pass = 0 ; pass < passes ; pass++) {
            for (int slice = 0 ; slice < 4 ; slice++) {
                for (int lane = 0 ; lane < lanes ; lane++) {
                    boolean independent = type == ARGON2_I
                            || (type == ARGON2_ID && pass == 0 && slice < 2);
                    int start = pass == 0 && slice == 0 ? 2 : 0;
                    if (independent) {
                        java.util.Arrays.fill(input, 0);
                        input[0] = pass;
                        input[1] = lane;
                        input[2] = slice;
                        input[3] = memory.length;
                        input[4] = passes;
                        input[5] = type;
                        if (start != 0) {
                            nextAddresses(input, address, zero, scratch, work);
                        }
                    }
                    int current = lane * laneLength + slice * segmentLength + start;
                    int previous = current % laneLength == 0 ? current + laneLength - 1
                            : current - 1;
                    for (int index = start ; index < segmentLength ;
                            index++, current++, previous++) {
                        if (current % laneLength == 1) {
                            previous = current - 1;
                        }
                        long pseudo;
                        if (independent) {
                            if (index % BLOCK_WORDS == 0) {
                                nextAddresses(input, address, zero, scratch, work);
                            }
                            pseudo = address[index % BLOCK_WORDS];
                        } else {
                            pseudo = memory[previous][0];
                        }
                        int refLane = (int) ((pseudo >>> 32) % lanes);
                        if (pass == 0 && slice == 0) {
                            refLane = lane;
                        }
                        boolean sameLane = refLane == lane;
                        long area;
                        if (pass == 0) {
                            if (slice == 0) {
                                area = index - 1;
                            } else if (sameLane) {
                                area = (long) slice * segmentLength + index - 1;
                            } else {
                                area = (long) slice * segmentLength + (index == 0 ? -1 : 0);
                            }
                        } else if (sameLane) {
                            area = laneLength - segmentLength + index - 1;
                        } else {
                            area = laneLength - segmentLength + (index == 0 ? -1 : 0);
                        }
                        long relative = pseudo & 0xffffffffL;
                        relative = (relative * relative) >>> 32;
                        relative = area - 1 - ((area * relative) >>> 32);
                        long startPosition = pass == 0 || slice == 3 ? 0
                                : (long) (slice + 1) * segmentLength;
                        int refIndex = (int) ((startPosition + relative) % laneLength);
                        long[] ref = memory[refLane * laneLength + refIndex];
                        long[] prev = memory[previous];
                        long[] target = memory[current];
                        if (target == null) {
                            target = new long[BLOCK_WORDS];
                            memory[current] = target;
                            compress(prev, ref, target, false, scratch, work);
                        } else {
                            compress(prev, ref, target, version != VERSION_10, scratch, work);
                        }
                    }
                }
            }
        }
        long[] last = new long[BLOCK_WORDS];
        for (int lane = 0 ; lane < lanes ; lane++) {
            long[] block = memory[lane * laneLength + laneLength - 1];
            for (int iter = 0 ; iter < BLOCK_WORDS ; iter++) {
                last[iter] ^= block[iter];
            }
        }
        return hashLong(toBytes(last), tagLength);
    }

    private static void nextAddresses(long[] input, long[] address, long[] zero, long[] scratch,
                                      long[] work) {
        input[6]++;
        compress(zero, input, address, false, scratch, work);
        compress(zero, address, address, false, scratch, work);
    }

    /// `next = G(prev, ref)`, or `next ^= G(prev, ref)` when `xor`.
    private static void compress(long[] prev, long[] ref, long[] next, boolean xor,
                                 long[] r, long[] q) {
        for (int iter = 0 ; iter < BLOCK_WORDS ; iter++) {
            r[iter] = prev[iter] ^ ref[iter];
            q[iter] = r[iter];
        }
        for (int row = 0 ; row < 8 ; row++) {
            int b = row * 16;
            permute(q, b, b + 1, b + 2, b + 3, b + 4, b + 5, b + 6, b + 7, b + 8, b + 9, b + 10,
                    b + 11, b + 12, b + 13, b + 14, b + 15);
        }
        for (int col = 0 ; col < 8 ; col++) {
            int b = col * 2;
            permute(q, b, b + 1, b + 16, b + 17, b + 32, b + 33, b + 48, b + 49, b + 64, b + 65,
                    b + 80, b + 81, b + 96, b + 97, b + 112, b + 113);
        }
        for (int iter = 0 ; iter < BLOCK_WORDS ; iter++) {
            long value = q[iter] ^ r[iter];
            next[iter] = xor ? next[iter] ^ value : value;
        }
    }

    @SuppressWarnings("checkstyle:ParameterNumber")
    private static void permute(long[] v, int i0, int i1, int i2, int i3, int i4, int i5, int i6, //NOPMD ExcessiveParameterList - the sixteen words of one permutation
                                int i7, int i8, int i9, int i10, int i11, int i12, int i13,
                                int i14, int i15) {
        mix(v, i0, i4, i8, i12);
        mix(v, i1, i5, i9, i13);
        mix(v, i2, i6, i10, i14);
        mix(v, i3, i7, i11, i15);
        mix(v, i0, i5, i10, i15);
        mix(v, i1, i6, i11, i12);
        mix(v, i2, i7, i8, i13);
        mix(v, i3, i4, i9, i14);
    }

    private static long blaMka(long x, long y) {
        return x + y + 2 * (x & 0xffffffffL) * (y & 0xffffffffL);
    }

    private static void mix(long[] v, int a, int b, int c, int d) {
        v[a] = blaMka(v[a], v[b]);
        v[d] = Long.rotateRight(v[d] ^ v[a], 32);
        v[c] = blaMka(v[c], v[d]);
        v[b] = Long.rotateRight(v[b] ^ v[c], 24);
        v[a] = blaMka(v[a], v[b]);
        v[d] = Long.rotateRight(v[d] ^ v[a], 16);
        v[c] = blaMka(v[c], v[d]);
        v[b] = Long.rotateRight(v[b] ^ v[c], 63);
    }

    /// H', the variable-length hash of RFC 9106 section 3.3.
    private static byte[] hashLong(byte[] input, int length) {
        if (length <= 64) {
            Hash h = Hash.blake2b(length, new byte[0], new byte[0], new byte[0]);
            h.update(le32(length));
            h.update(input);
            return h.digest();
        }
        byte[] out = new byte[length];
        Hash h = Hash.blake2b(64, new byte[0], new byte[0], new byte[0]);
        h.update(le32(length));
        h.update(input);
        byte[] v = h.digest();
        int blocks = (length + 31) / 32 - 2;
        int at = 0;
        System.arraycopy(v, 0, out, at, 32);
        at += 32;
        for (int iter = 1 ; iter < blocks ; iter++) {
            v = Hash.blake2b(64, new byte[0], new byte[0], new byte[0]).digest(v);
            System.arraycopy(v, 0, out, at, 32);
            at += 32;
        }
        v = Hash.blake2b(length - at, new byte[0], new byte[0], new byte[0]).digest(v);
        System.arraycopy(v, 0, out, at, length - at);
        return out;
    }

    private static byte[] le32(int value) {
        byte[] out = new byte[4];
        writeLe32(out, 0, value);
        return out;
    }

    private static void writeLe32(byte[] out, int at, int value) {
        out[at] = (byte) value;
        out[at + 1] = (byte) (value >>> 8);
        out[at + 2] = (byte) (value >>> 16);
        out[at + 3] = (byte) (value >>> 24);
    }

    private static long[] toWords(byte[] data) {
        long[] out = new long[BLOCK_WORDS];
        for (int iter = 0 ; iter < BLOCK_WORDS ; iter++) {
            long word = 0;
            for (int k = 7 ; k >= 0 ; k--) {
                word = (word << 8) | (data[iter * 8 + k] & 0xff);
            }
            out[iter] = word;
        }
        return out;
    }

    private static byte[] toBytes(long[] words) {
        byte[] out = new byte[words.length * 8];
        for (int iter = 0 ; iter < words.length ; iter++) {
            long word = words[iter];
            for (int k = 0 ; k < 8 ; k++) {
                out[iter * 8 + k] = (byte) (word >>> (8 * k));
            }
        }
        return out;
    }
}
