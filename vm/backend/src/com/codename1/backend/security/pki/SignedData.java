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
package com.codename1.backend.security.pki;

import java.io.IOException;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

import com.codename1.backend.Crypto;
import com.codename1.backend.security.crypto.Der;

/// The content and the certificates of a CMS SignedData structure (RFC 5652),
/// the PKCS#7 envelope a `.mobileprovision` profile, a signed manifest or a
/// detached signature file arrives in.
///
/// ```java
/// SignedData signed = SignedData.decode(profileBytes);
/// byte[] plist = signed.getContent();
/// List<Certificate> chain = signed.getCertificates();
/// ```
///
/// Decoding it proves nothing. [#verify(Certificate...)] checks the signatures
/// over the content against certificates the caller trusts, and does not ask why
/// they are trusted: the chain behind a certificate that came in the envelope is
/// for [CertificateValidator] to validate first. The envelope promises no order;
/// `chain` below is its certificates with the signer's first.
///
/// ```java
/// Certificate signer = new CertificateValidator(roots).validate(chain).get(0);
/// boolean genuine = signed.verify(signer);
/// ```
///
/// Like the rest of this package it reads DER, so a BER encoding with
/// indefinite lengths is reported as such.
public final class SignedData {
    /// `id-signedData`.
    public static final String SIGNED_DATA = "1.2.840.113549.1.7.2";
    /// `id-data`, the content type of plain content.
    public static final String DATA = "1.2.840.113549.1.7.1"; //NOPMD AvoidUsingHardCodedIP - an OID

    private final String contentType;
    private final byte[] content;
    private final List<Certificate> certificates;
    private final List<Signer> signers;

    private SignedData(String contentType, byte[] content, List<Certificate> certificates,
                       List<Signer> signers) {
        this.contentType = contentType;
        this.content = content;
        this.certificates = certificates;
        this.signers = signers;
    }

    /// Reads a ContentInfo that holds SignedData.
    public static SignedData decode(byte[] der) throws IOException {
        if (der == null) {
            throw new CertificateException("No CMS data was given");
        }
        try {
            Asn1.Reader info = new Asn1.Reader(der).open(Asn1.SEQUENCE);
            String type = info.oid();
            if (!SIGNED_DATA.equals(type)) {
                throw new CertificateException("Not CMS SignedData: the content type is " + type);
            }
            Asn1.Reader signed = info.open(Asn1.explicit(0)).open(Asn1.SEQUENCE);
            info.finish();
            signed.smallInteger();
            signed.read(Asn1.SET);
            Asn1.Reader encap = signed.open(Asn1.SEQUENCE);
            String contentType = encap.oid();
            byte[] content = null;
            Asn1.Reader wrapped = encap.openOptional(Asn1.explicit(0));
            if (wrapped != null) {
                content = wrapped.read(Asn1.OCTET_STRING);
                wrapped.finish();
            }
            encap.finish();
            List<Certificate> certificates = new ArrayList<Certificate>();
            // [0] IMPLICIT SET OF CertificateChoices: the same constructed tag.
            Asn1.Reader certs = signed.openOptional(Asn1.explicit(0));
            if (certs != null) {
                while (certs.hasMore()) {
                    if (certs.peek() == Asn1.SEQUENCE) {
                        certificates.add(Certificate.decode(certs.raw(Asn1.SEQUENCE)));
                    } else {
                        // An attribute or other certificate format: not X.509.
                        certs.skip();
                    }
                }
            }
            if (signed.hasMore() && signed.peek() == Asn1.explicit(1)) {
                // Revocation lists: not read here.
                signed.skip();
            }
            Asn1.Reader signers = signed.open(Asn1.SET);
            List<Signer> infos = new ArrayList<Signer>();
            while (signers.hasMore()) {
                infos.add(new Signer(signers.open(Asn1.SEQUENCE)));
            }
            signed.finish();
            return new SignedData(contentType, content, Collections.unmodifiableList(certificates),
                    infos);
        } catch (CertificateException err) {
            throw err;
        } catch (IOException err) {
            throw new CertificateException("Not CMS SignedData: " + err.getMessage(), err);
        }
    }

    /// The type of the content, [#DATA] for plain bytes.
    public String getContentType() {
        return contentType;
    }

    /// The signed content, or null when the signature is detached.
    public byte[] getContent() {
        return content == null ? null : copy(content);
    }

    /// The certificates the sender included, in the order sent; usually the
    /// signer's and the intermediates behind it.
    public List<Certificate> getCertificates() {
        return certificates;
    }

    /// How many signers signed it.
    public int getSignerCount() {
        return signers.size();
    }

    /// Whether the content was signed by `signers`: there is at least one
    /// signature, and EVERY one of them was made with the key of one of these
    /// certificates. A signature by anybody else makes the answer false, so an
    /// envelope cannot carry an unknown signer past the caller unseen.
    ///
    /// Signatures may be RSA PKCS#1 v1.5 with SHA-1, SHA-256, SHA-384 or
    /// SHA-512, RSASSA-PSS with SHA-256, and ECDSA P-256/SHA-256 or
    /// P-384/SHA-384. SHA-1 is accepted because app store receipts carry it.
    ///
    /// Only the keys are compared: whether a certificate is valid now, and what
    /// it may be used for, is for [CertificateValidator].
    ///
    /// @return false when a signature does not verify, uses an algorithm other
    /// than those, or was made by another key
    /// @throws IOException when the content is detached (see
    /// [#verifyDetached(byte[], Certificate...)]) or a certificate's key
    /// cannot be read
    public boolean verify(Certificate... signers) throws IOException {
        if (content == null) {
            throw new CertificateException("The signature is detached: its content is not here");
        }
        return verifyContent(content, signers);
    }

    /// [#verify(Certificate...)] for a detached signature, over the `content`
    /// that came separately.
    ///
    /// @throws IOException when the envelope has content of its own, which is
    /// then what was signed, or a certificate's key cannot be read
    public boolean verifyDetached(byte[] content, Certificate... signers) throws IOException {
        if (this.content != null) {
            throw new CertificateException("The signature is not detached: it holds its content");
        }
        if (content == null) {
            throw new CertificateException("No content was given");
        }
        return verifyContent(content, signers);
    }

    private boolean verifyContent(byte[] data, Certificate[] trusted) throws IOException {
        if (signers.isEmpty()) {
            return false;
        }
        for (Signer signer : signers) {
            if (!signer.signed(contentType, data, trusted)) {
                return false;
            }
        }
        return true;
    }

    /// One SignerInfo (RFC 5652 5.3).
    private static final class Signer {
        private static final String CONTENT_TYPE = "1.2.840.113549.1.9.3";
        private static final String MESSAGE_DIGEST = "1.2.840.113549.1.9.4";
        private static final String RSA_ENCRYPTION = "1.2.840.113549.1.1.1";

        private final String digestOid;
        /// The signed attributes as sent, under their [0] tag, or null.
        private final byte[] attributes;
        private final byte[] algorithm;
        private final byte[] signature;

        Signer(Asn1.Reader info) throws IOException {
            info.smallInteger();
            // Which certificate the signer says it used. verify() tries the keys
            // it was given instead, so nothing here can point it at another.
            info.skip();
            digestOid = info.open(Asn1.SEQUENCE).oid();
            attributes = info.hasMore() && info.peek() == Asn1.explicit(0)
                    ? info.raw(Asn1.explicit(0)) : null;
            algorithm = info.raw(Asn1.SEQUENCE);
            signature = info.read(Asn1.OCTET_STRING);
            // What may follow is not covered by the signature.
        }

        boolean signed(String contentType, byte[] content, Certificate[] trusted)
                throws IOException {
            String crypto = algorithm();
            if (crypto == null) {
                return false;
            }
            byte[] input = content;
            if (attributes != null) {
                if (!describes(contentType, digest(content))) {
                    return false;
                }
                // Signed as the SET OF it is, not under the [0] it is sent with.
                input = copy(attributes);
                input[0] = (byte) Asn1.SET;
            } else if (!DATA.equals(contentType)) {
                // RFC 5652 5.3 requires the attributes for any other type: they
                // are what binds the type to the signature.
                return false;
            } else if (isAttributes(content)) {
                // The two forms sign their input alike, so a signature over
                // attributes is also one over content that is those bytes
                // (RFC 5652, security considerations). Nobody signs such content.
                return false;
            }
            for (Certificate certificate : trusted) {
                byte[] key = certificate.getPublicKey();
                if (fits(crypto, key) && Crypto.verify(crypto, key, input, signature)) {
                    return true;
                }
            }
            return false;
        }

        /// Whether the algorithm uses keys of this kind. [Crypto] throws for one it
        /// does not, and an unrelated certificate must not hide the right one.
        private static boolean fits(String crypto, byte[] key) {
            try {
                if (crypto.charAt(0) != 'E') {
                    return Der.RSA.equals(Der.publicKeyType(key));
                }
                return Der.EC.equals(Der.publicKeyType(key))
                        && (Crypto.ES256.equals(crypto) ? Der.P256 : Der.P384).equals(Der.ecCurve(key));
            } catch (IOException other) {
                // A kind of key, or a curve, no algorithm here uses.
                return false;
            }
        }

        /// Whether `content` is the SET OF signed attributes of some message,
        /// which always hold a message digest.
        private static boolean isAttributes(byte[] content) {
            try {
                Asn1.Reader outer = new Asn1.Reader(content);
                Asn1.Reader list = outer.open(Asn1.SET);
                outer.finish();
                boolean digest = false;
                while (list.hasMore()) {
                    digest |= MESSAGE_DIGEST.equals(list.open(Asn1.SEQUENCE).oid());
                }
                return digest;
            } catch (IOException other) {
                return false;
            }
        }

        /// The [Crypto] algorithm, or null when it is not one this class
        /// accepts or hashes with something other than the digest algorithm
        /// the signer names.
        private String algorithm() throws IOException {
            String oid = new Asn1.Reader(algorithm).open(Asn1.SEQUENCE).oid();
            String paired = SignatureAlgorithms.rsaWith(digestOid);
            if (RSA_ENCRYPTION.equals(oid)) {
                // The key's algorithm alone; the digest is named beside it.
                return paired;
            }
            String named;
            try {
                named = SignatureAlgorithms.forIdentifier(algorithm);
            } catch (CertificateException unsupported) {
                return null;
            }
            String expected = Crypto.ES256.equals(named) || Crypto.PS256.equals(named) ? Crypto.RS256
                    : Crypto.ES384.equals(named) ? Crypto.RS384 : named;
            return expected.equals(paired) ? named : null;
        }

        private byte[] digest(byte[] content) throws IOException {
            String rsa = SignatureAlgorithms.rsaWith(digestOid);
            return Crypto.RS1.equals(rsa) ? Crypto.sha1(content)
                    : Crypto.RS256.equals(rsa) ? Crypto.sha256(content)
                    : Crypto.RS384.equals(rsa) ? Crypto.sha384(content) : Crypto.sha512(content);
        }

        /// Whether the signed attributes hold exactly one content type and one
        /// message digest, and they are these.
        private boolean describes(String contentType, byte[] digest) throws IOException {
            Asn1.Reader list = new Asn1.Reader(attributes).open(Asn1.explicit(0));
            int types = 0;
            int digests = 0;
            while (list.hasMore()) {
                Asn1.Reader attribute = list.open(Asn1.SEQUENCE);
                String oid = attribute.oid();
                boolean type = CONTENT_TYPE.equals(oid);
                if (!type && !MESSAGE_DIGEST.equals(oid)) {
                    continue;
                }
                Asn1.Reader values = attribute.open(Asn1.SET);
                if (type) {
                    types++;
                    if (!contentType.equals(values.oid())) {
                        return false;
                    }
                } else {
                    digests++;
                    if (!Crypto.equalsConstantTime(digest, values.read(Asn1.OCTET_STRING))) {
                        return false;
                    }
                }
                values.finish();
            }
            return types == 1 && digests == 1;
        }
    }

    private static byte[] copy(byte[] value) {
        byte[] out = new byte[value.length];
        System.arraycopy(value, 0, out, 0, value.length);
        return out;
    }
}
