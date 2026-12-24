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
    /// Keys this member used before, oldest first. Each carries `successorSig`: its own
    /// signature over the key that replaced it, so the chain leads from a pinned key to
    /// the current one and content those keys signed still verifies.
    final java.util.List<MemberKeys> retired = new java.util.ArrayList<MemberKeys>();
    byte[] successorSig;
    // computed on first use; EDT only
    private String deviceId;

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
        StringBuilder sb = new StringBuilder(serializeBase());
        for (MemberKeys r : retired) {
            sb.append('\t').append(r.signAlgorithm).append('\t').append(Base64.encodeNoNewline(r.signPublic))
                    .append('\t').append(Base64.encodeNoNewline(r.kemPublic)).append('\t')
                    .append(Base64.encodeNoNewline(r.successorSig));
        }
        return sb.toString();
    }

    /// The current keys alone, without the history: what pins and safety numbers cover.
    ///
    /// #### Returns
    ///
    /// the line
    public String serializeBase() {
        return member + "\t" + signAlgorithm + "\t" + Base64.encodeNoNewline(signPublic) + "\t"
                + Base64.encodeNoNewline(kemPublic);
    }

    /// The id of the device these keys are: the hex SHA-256 of the KEM key, which is
    /// what a key wrapped for the device is encrypted to. The server files the device's
    /// keys under it and a wrap names it. It is not the id the account chain vouches
    /// under (that one is the signing key's): a stored identity migrated to a new signing
    /// algorithm keeps its KEM keys, so it stays the same device, and the wraps already
    /// written for it still reach it.
    ///
    /// #### Returns
    ///
    /// 64 hex digits
    public String deviceId() {
        if (deviceId == null) {
            deviceId = AccountChain.hex(com.codename1.security.Hash.sha256(kemPublic));
        }
        return deviceId;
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
        int tabs = 0;
        for (int i = 0; line != null && i < line.length(); i++) {
            if (line.charAt(i) == '\t') {
                tabs++;
            }
        }
        int count = tabs + 1;
        if (count < 4 || (count - 4) % 4 != 0) {
            return null;
        }
        String[] f = Envelope.fields(line, count);
        if (f == null) {
            return null;
        }
        MemberKeys out = parseOne(f[0], f[1], f[2], f[3]);
        for (int at = 4; out != null && at < count; at += 4) {
            MemberKeys r = parseOne(f[0], f[at], f[at + 1], f[at + 2]);
            byte[] sig = Envelope.b64(f[at + 3]);
            if (r == null || sig == null) {
                return null;
            }
            r.successorSig = sig;
            out.retired.add(r);
        }
        return out;
    }

    /// These keys with `previous` (and its own history) retired behind them, the
    /// retirement signed by the previous device's `previousSigner`. A retired key keeps
    /// verifying what it signed before, and can sign nothing new (see [DocumentCrypto]).
    ///
    /// #### Parameters
    ///
    /// - `previous`: the keys being replaced, for the same member
    /// - `previousSigner`: the signing key of `previous`
    ///
    /// #### Returns
    ///
    /// the keys with the history attached
    public MemberKeys succeeding(MemberKeys previous, Signer previousSigner) {
        MemberKeys out = base();
        for (MemberKeys r : previous.retired) {
            out.retired.add(r);
        }
        MemberKeys last = previous.base();
        last.successorSig = previousSigner.sign(Envelope.utf8(statement(this)));
        out.retired.add(last);
        return out;
    }

    /// True when every retired key signed the key that followed it.
    boolean verifyHistory() {
        for (int i = 0; i < retired.size(); i++) {
            MemberKeys r = retired.get(i);
            MemberKeys next = i + 1 < retired.size() ? retired.get(i + 1) : this;
            if (!member.equals(r.member)
                    || !HybridSigner.verify(r.signAlgorithm, r.signPublic, Envelope.utf8(statement(next)),
                            r.successorSig)) {
                return false;
            }
        }
        return true;
    }

    /// These keys without history.
    MemberKeys base() {
        return new MemberKeys(member, signAlgorithm, signPublic, kemPublic);
    }

    private static String statement(MemberKeys next) {
        return "K1\n" + next.serializeBase();
    }

    private static MemberKeys parseOne(String member, String algText, String spText, String kpText) {
        String[] f = {member, algText, spText, kpText};
        int alg = Envelope.parseInt(f[1]);
        byte[] sp = Envelope.b64(f[2]);
        byte[] kp = Envelope.b64(f[3]);
        if (alg < 0 || sp == null || kp == null) {
            return null;
        }
        return new MemberKeys(f[0], alg, sp, kp);
    }
}
