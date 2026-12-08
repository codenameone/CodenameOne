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
package com.codename1.backend.security.webauthn;

import com.codename1.backend.Crypto;
import com.codename1.backend.security.crypto.Der;
import java.io.IOException;
import java.util.Map;

/// A credential's public key as an authenticator sends it -- a COSE_Key, RFC
/// 9052 -- turned into what [Crypto#verify] takes: an algorithm name and a
/// SubjectPublicKeyInfo.
///
/// Three kinds of key are read, the three Spring Security's relying party
/// offers:
///
/// | COSE algorithm | Key | Verified as |
/// |---|---|---|
/// | -8, EdDSA | OKP on Ed25519 | [com.codename1.security.Ed25519] |
/// | -7, ES256 | EC2 on P-256, uncompressed | [Crypto#ES256] |
/// | -257, RS256 | RSA of 2048 bits or more | [Crypto#RS256] |
///
/// Any other algorithm is refused with
/// [WebAuthnException#UNSUPPORTED_ALGORITHM], and a key that names one of the
/// three and is not such a key with [WebAuthnException#INVALID_KEY]. The
/// registration options offer only these, so a conforming authenticator
/// answers with nothing else. Passkeys a Spring server registered with EdDSA
/// (security keys often choose it) keep working after a migration.
public final class CoseKey {
    /// The COSE identifier of ES256: ECDSA on P-256 with SHA-256.
    public static final long ES256 = -7;
    /// The COSE identifier of RS256: RSASSA-PKCS1-v1_5 with SHA-256.
    public static final long RS256 = -257;
    /// The COSE identifier of EdDSA, which WebAuthn uses with Ed25519 only.
    public static final long EDDSA = -8;

    /// The DER head of an Ed25519 SubjectPublicKeyInfo (RFC 8410), before the
    /// 32 bytes of the key.
    private static final byte[] ED25519_SPKI = {0x30, 0x2a, 0x30, 0x05, 0x06, 0x03, 0x2b, 0x65,
        0x70, 0x03, 0x21, 0x00};

    private static final Long KTY = Long.valueOf(1);
    private static final Long ALG = Long.valueOf(3);
    private static final Long P1 = Long.valueOf(-1);
    private static final Long P2 = Long.valueOf(-2);
    private static final Long P3 = Long.valueOf(-3);

    private final long algorithm;
    private final byte[] publicKey;

    private CoseKey(long algorithm, byte[] publicKey) {
        this.algorithm = algorithm;
        this.publicKey = publicKey;
    }

    /// The key a COSE_Key encodes, as another relying party stored it: what a
    /// migration of passkeys reads.
    ///
    /// - [WebAuthnException]: when it is not CBOR, or not a key of a supported
    /// algorithm
    public static CoseKey parse(byte[] coseKey) {
        if (coseKey == null || coseKey.length == 0) {
            throw invalid("The credential's public key is empty");
        }
        return of(Cbor.decode(coseKey));
    }

    /// The key a CBOR map decodes to.
    ///
    /// - [WebAuthnException]: when it is not a key of a supported algorithm
    static CoseKey of(Object decoded) {
        if (!(decoded instanceof Map)) {
            throw invalid("The credential's public key is not a COSE key");
        }
        Map key = (Map) decoded;
        Object kty = key.get(KTY);
        Object alg = key.get(ALG);
        if (!(kty instanceof Long) || !(alg instanceof Long)) {
            throw invalid("The credential's public key names no key type or no algorithm");
        }
        long algorithm = ((Long) alg).longValue();
        long type = ((Long) kty).longValue();
        try {
            if (algorithm == ES256) {
                Object curve = key.get(P1);
                Object x = key.get(P2);
                Object y = key.get(P3);
                // Key type 2 is EC2 and curve 1 is P-256; a y that is a truth
                // value is the compressed form, which is not read.
                if (type != 2 || !(curve instanceof Long) || ((Long) curve).longValue() != 1
                        || !(x instanceof byte[]) || !(y instanceof byte[])) {
                    throw invalid("The credential's key says ES256 and is not an "
                            + "uncompressed EC2 key on P-256");
                }
                return new CoseKey(algorithm, Der.ecPublicKey(Der.P256, (byte[]) x, (byte[]) y));
            }
            if (algorithm == EDDSA) {
                Object curve = key.get(P1);
                Object x = key.get(P2);
                // Key type 1 is OKP and curve 6 is Ed25519 (RFC 8037); Ed448
                // is not a WebAuthn choice.
                if (type != 1 || !(curve instanceof Long) || ((Long) curve).longValue() != 6
                        || !(x instanceof byte[]) || ((byte[]) x).length != 32) {
                    throw invalid("The credential's key says EdDSA and is not an OKP key on "
                            + "Ed25519");
                }
                return new CoseKey(algorithm, ed25519Spki((byte[]) x));
            }
            if (algorithm == RS256) {
                Object n = key.get(P1);
                Object e = key.get(P2);
                if (type != 3 || !(n instanceof byte[]) || !(e instanceof byte[])) {
                    throw invalid("The credential's key says RS256 and is not an RSA key");
                }
                byte[] spki = Der.rsaPublicKey((byte[]) n, (byte[]) e);
                int bits = Der.rsaModulusBits(spki);
                if (bits < 2048 || bits > 8192) {
                    throw invalid("The credential's RSA key is " + bits + " bits; 2048 to 8192 "
                            + "are accepted");
                }
                return new CoseKey(algorithm, spki);
            }
        } catch (IOException err) {
            throw new WebAuthnException(WebAuthnException.INVALID_KEY, "The credential's public "
                    + "key is not a key of the algorithm it names: " + err.getMessage(), err);
        }
        throw new WebAuthnException(WebAuthnException.UNSUPPORTED_ALGORITHM, "The credential's "
                + "key is of COSE algorithm " + algorithm + ". This server verifies EdDSA (-8), "
                + "ES256 (-7) and RS256 (-257), and offers no other.");
    }

    private static byte[] ed25519Spki(byte[] raw) {
        byte[] spki = new byte[ED25519_SPKI.length + 32];
        System.arraycopy(ED25519_SPKI, 0, spki, 0, ED25519_SPKI.length);
        System.arraycopy(raw, 0, spki, ED25519_SPKI.length, 32);
        return spki;
    }

    /// The 32 key bytes of an Ed25519 SubjectPublicKeyInfo, or null when
    /// `spki` is not one.
    private static byte[] ed25519Raw(byte[] spki) {
        if (spki == null || spki.length != ED25519_SPKI.length + 32) {
            return null;
        }
        for (int i = 0; i < ED25519_SPKI.length; i++) {
            if (spki[i] != ED25519_SPKI[i]) {
                return null;
            }
        }
        byte[] raw = new byte[32];
        System.arraycopy(spki, ED25519_SPKI.length, raw, 0, 32);
        return raw;
    }

    private static WebAuthnException invalid(String message) {
        return new WebAuthnException(WebAuthnException.INVALID_KEY, message);
    }

    /// The key read from stored bytes: what [#getPublicKey] returned.
    ///
    /// - [WebAuthnException]: when `algorithm` is not one this server verifies
    public static CoseKey of(long algorithm, byte[] publicKey) {
        if (algorithm != ES256 && algorithm != RS256 && algorithm != EDDSA) {
            throw new WebAuthnException(WebAuthnException.UNSUPPORTED_ALGORITHM, "COSE "
                    + "algorithm " + algorithm + " is not one this server verifies");
        }
        if (publicKey == null || publicKey.length == 0) {
            throw invalid("A credential needs a public key");
        }
        if (algorithm == EDDSA && ed25519Raw(publicKey) == null) {
            throw invalid("An EdDSA credential's key is an Ed25519 SubjectPublicKeyInfo");
        }
        return new CoseKey(algorithm, publicKey.clone());
    }

    /// The COSE identifier of the key's algorithm: [#EDDSA], [#ES256] or [#RS256].
    public long getAlgorithm() {
        return algorithm;
    }

    /// The key as a SubjectPublicKeyInfo, in DER.
    public byte[] getPublicKey() {
        return publicKey.clone();
    }

    /// Whether `signature` is this key's signature of `data`. An ES256
    /// signature is ASN.1 DER, as an authenticator sends it; an EdDSA one is the
    /// plain 64 bytes.
    ///
    /// - [WebAuthnException]: [WebAuthnException#INVALID_KEY] when the key
    /// cannot be used at all, which is not the same as a signature that is
    /// wrong
    public boolean verify(byte[] data, byte[] signature) {
        if (algorithm == EDDSA) {
            return com.codename1.security.Ed25519.verify(data, signature, ed25519Raw(publicKey));
        }
        try {
            return Crypto.verify(algorithm == ES256 ? Crypto.ES256 : Crypto.RS256, publicKey,
                    data, signature);
        } catch (IOException err) {
            throw new WebAuthnException(WebAuthnException.INVALID_KEY, "The credential's public "
                    + "key cannot be used: " + err.getMessage(), err);
        }
    }
}
