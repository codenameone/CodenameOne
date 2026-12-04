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

import com.codename1.util.Base64;

/// A member's public keys, as the server publishes them. The server can substitute
/// keys of its own here; comparing [#fingerprint()] out of band is what detects it.
public final class MemberKeys {
    final String member;
    final int signAlgorithm;
    final byte[] signPublic;
    final byte[] kemPublic;

    /// The keys of a member.
    ///
    /// #### Parameters
    ///
    /// - `member`: the member id
    /// - `signAlgorithm`: the [Signer#algorithm()] of `signPublic`
    /// - `signPublic`: the signing public key
    /// - `kemPublic`: the hybrid KEM public key
    public MemberKeys(String member, int signAlgorithm, byte[] signPublic, byte[] kemPublic) {
        this.member = member;
        this.signAlgorithm = signAlgorithm;
        this.signPublic = Ed25519Signer.copy(signPublic);
        this.kemPublic = Ed25519Signer.copy(kemPublic);
    }

    /// The member id.
    ///
    /// #### Returns
    ///
    /// the id
    public String getMember() {
        return member;
    }

    /// The keys as one line of text, to publish.
    ///
    /// #### Returns
    ///
    /// the line
    public String serialize() {
        return member + "\t" + signAlgorithm + "\t" + Base64.encodeNoNewline(signPublic) + "\t"
                + Base64.encodeNoNewline(kemPublic);
    }

    /// The first bytes of the signing key in hex, for people to compare.
    ///
    /// #### Returns
    ///
    /// the fingerprint
    public String fingerprint() {
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < 8 && i < signPublic.length; i++) {
            int b = signPublic[i] & 0xff;
            sb.append("0123456789abcdef".charAt(b >> 4)).append("0123456789abcdef".charAt(b & 15));
        }
        return sb.toString();
    }

    /// Reads what [#serialize()] wrote.
    ///
    /// #### Parameters
    ///
    /// - `line`: the published keys
    ///
    /// #### Returns
    ///
    /// the keys, or null when the line is not valid
    public static MemberKeys parse(String line) {
        String[] f = Envelope.fields(line, 4);
        if (f == null) {
            return null;
        }
        int alg = Envelope.parseInt(f[1]);
        byte[] sp = Envelope.b64(f[2]);
        byte[] kp = Envelope.b64(f[3]);
        if (alg < 0 || sp == null || kp == null) {
            return null;
        }
        return new MemberKeys(f[0], alg, sp, kp);
    }
}
