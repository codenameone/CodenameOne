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
package com.codenameone.office.e2ee;

import com.codename1.security.Hash;
import com.codename1.security.HybridSignature;
import com.codename1.security.SecureRandom;

/// The account recovery key: 32 random bytes shown to the user once as
/// [#text()], kept by them, and never stored by the app or the server. The
/// root device certifies its public half (see [AccountChain#addRecovery]), so
/// it can vouch for a new device after every old one is lost.
public final class RecoveryKey {
    private final byte[] seed;
    private HybridSigner signer;

    private RecoveryKey(byte[] seed) {
        this.seed = seed;
    }

    /// A new random recovery key.
    public static RecoveryKey generate() {
        return new RecoveryKey(SecureRandom.bytes(32));
    }

    /// The key as the user writes it down: 64 hex digits in groups of four.
    public String text() {
        String h = AccountChain.hex(seed);
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < h.length(); i += 4) {
            if (i > 0) {
                sb.append('-');
            }
            sb.append(h, i, i + 4);
        }
        return sb.toString();
    }

    /// Reads what the user typed: hex digits in either case, with dashes and any
    /// whitespace ignored. Null when it is not 64 hex digits.
    public static RecoveryKey parse(String typed) {
        if (typed == null) {
            return null;
        }
        byte[] out = new byte[32];
        int n = 0;
        for (int i = 0; i < typed.length(); i++) {
            char c = typed.charAt(i);
            // what a key picks up between the page it was shown on and the field it is typed
            // into: the spaces it was shown with, the dashes it is written with, and the line
            // breaks, tabs and no-break spaces of a note it was kept in
            if (c <= ' ' || c == '-' || c == '\u00a0') {
                continue;
            }
            int v = Character.digit(c, 16);
            if (v < 0 || n >= 64) {
                return null;
            }
            out[n / 2] = (byte) (n % 2 == 0 ? v << 4 : (out[n / 2] & 0xf0) | v);
            n++;
        }
        return n == 64 ? new RecoveryKey(out) : null;
    }

    /// The signing key derived from the seed.
    public Signer signer() {
        if (signer == null) {
            byte[][] kp = HybridSignature.generateKeyPair(derive("ed"), derive("ml"));
            signer = HybridSigner.fromKeys(kp[0], kp[1]);
        }
        return signer;
    }

    private byte[] derive(String tag) {
        byte[] t = Envelope.utf8("R1\n" + tag);
        byte[] in = new byte[seed.length + t.length];
        System.arraycopy(seed, 0, in, 0, seed.length);
        System.arraycopy(t, 0, in, seed.length, t.length);
        return Hash.sha256(in);
    }
}
