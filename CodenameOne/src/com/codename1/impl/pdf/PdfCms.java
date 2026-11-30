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
package com.codename1.impl.pdf;

import com.codename1.security.Hash;
import java.io.ByteArrayOutputStream;
import java.util.ArrayList;
import java.util.List;

/// The DER half of a PDF signature: builds the CMS `SignedData` a
/// `/adbe.pkcs7.detached` signature carries, and reads one back.
///
/// Only what a PAdES baseline (B-B) signature needs is produced: SHA-256,
/// the `contentType`, `messageDigest` and `signingCertificateV2` signed
/// attributes, and the signer's certificate chain. The signing time is
/// deliberately not a signed attribute; PAdES puts it in the signature
/// dictionary's `/M` instead.
///
/// Nothing here signs or verifies. The bytes to sign are handed to the
/// caller, so the same code serves a device (the platform crypto bridge)
/// and a server (the JDK) without depending on either.
@com.codename1.impl.SharedWithBackend
public final class PdfCms {
    private static final int SEQUENCE = 0x30;
    private static final int SET = 0x31;
    private static final int INTEGER = 0x02;
    private static final int OCTET_STRING = 0x04;
    private static final int NULL = 0x05;
    private static final int OID = 0x06;
    private static final int CONTEXT_0 = 0xA0;

    static final String OID_DATA = "1.2.840.113549.1.7.1";
    static final String OID_SIGNED_DATA = "1.2.840.113549.1.7.2";
    static final String OID_CONTENT_TYPE = "1.2.840.113549.1.9.3";
    static final String OID_MESSAGE_DIGEST = "1.2.840.113549.1.9.4";
    static final String OID_SIGNING_CERTIFICATE_V2 = "1.2.840.113549.1.9.16.2.47";
    static final String OID_SHA256 = "2.16.840.1.101.3.4.2.1";
    static final String OID_SHA256_WITH_RSA = "1.2.840.113549.1.1.11";
    static final String OID_RSA = "1.2.840.113549.1.1.1";
    static final String OID_ECDSA_WITH_SHA256 = "1.2.840.10045.4.3.2";
    static final String OID_COMMON_NAME = "2.5.4.3";

    /// `SHA256withRSA`, the value [#signatureAlgorithm(String)] answers for
    /// an RSA key.
    public static final String SHA256_WITH_RSA = "SHA256withRSA";

    /// `SHA256withECDSA`, the value [#signatureAlgorithm(String)] answers for
    /// an EC key.
    public static final String SHA256_WITH_ECDSA = "SHA256withECDSA";

    private PdfCms() {
    }

    /// Maps a key algorithm (`RSA` or `EC`) to the signature algorithm a
    /// signature over the signed attributes uses.
    public static String signatureAlgorithm(String keyAlgorithm) {
        if ("EC".equalsIgnoreCase(keyAlgorithm) || "ECDSA".equalsIgnoreCase(keyAlgorithm)) {
            return SHA256_WITH_ECDSA;
        }
        if ("RSA".equalsIgnoreCase(keyAlgorithm)) {
            return SHA256_WITH_RSA;
        }
        throw new IllegalArgumentException("Unsupported signing key algorithm: " + keyAlgorithm);
    }

    /// The DER `SET` of signed attributes for a document whose byte ranges
    /// hash to `documentDigest`, signed by `certificate`. These are the
    /// exact bytes the signature is computed over.
    public static byte[] signedAttributes(byte[] documentDigest, byte[] certificate) {
        List<byte[]> attrs = new ArrayList<byte[]>();
        attrs.add(attribute(OID_CONTENT_TYPE, oid(OID_DATA)));
        attrs.add(attribute(OID_MESSAGE_DIGEST, tlv(OCTET_STRING, documentDigest)));
        // SigningCertificateV2 ::= SEQUENCE { certs SEQUENCE OF ESSCertIDv2 }
        // ESSCertIDv2 ::= SEQUENCE { hashAlgorithm DEFAULT sha256, certHash }
        byte[] essCertId = tlv(SEQUENCE, tlv(OCTET_STRING, Hash.sha256(certificate)));
        attrs.add(attribute(OID_SIGNING_CERTIFICATE_V2, tlv(SEQUENCE, tlv(SEQUENCE, essCertId))));
        return setOf(attrs);
    }

    /// The complete `ContentInfo` holding `SignedData`.
    ///
    /// @param signedAttributes what [#signedAttributes(byte[], byte[])] returned
    /// @param signature the signature over `signedAttributes`; for ECDSA the
    ///        DER `ECDSA-Sig-Value` the JDK and the platform bridges produce
    /// @param signatureAlgorithm [#SHA256_WITH_RSA] or [#SHA256_WITH_ECDSA]
    /// @param chain the signer's certificate first, then any intermediates
    public static byte[] signedData(byte[] signedAttributes, byte[] signature, String signatureAlgorithm,
            byte[][] chain) {
        if (chain == null || chain.length == 0) {
            throw new IllegalArgumentException("A signature needs the signer's certificate");
        }
        byte[][] issuerSerial = issuerAndSerial(chain[0]);
        byte[] sigAlg = SHA256_WITH_ECDSA.equals(signatureAlgorithm)
                ? tlv(SEQUENCE, oid(OID_ECDSA_WITH_SHA256))
                : tlv(SEQUENCE, concat(oid(OID_SHA256_WITH_RSA), new byte[] {NULL, 0}));
        byte[] digestAlg = tlv(SEQUENCE, oid(OID_SHA256));
        // signedAttrs is [0] IMPLICIT: the SET's tag replaced, its body kept.
        byte[] implicitAttrs = signedAttributes.clone();
        implicitAttrs[0] = (byte) CONTEXT_0;
        byte[] signerInfo = tlv(SEQUENCE, concat(
                tlv(INTEGER, new byte[] {1}),
                tlv(SEQUENCE, concat(issuerSerial[0], issuerSerial[1])),
                digestAlg,
                implicitAttrs,
                sigAlg,
                tlv(OCTET_STRING, signature)));
        ByteArrayOutputStream certs = new ByteArrayOutputStream();
        for (int i = 0; i < chain.length; i++) {
            certs.write(chain[i], 0, chain[i].length);
        }
        byte[] signedData = tlv(SEQUENCE, concat(
                tlv(INTEGER, new byte[] {1}),
                tlv(SET, digestAlg),
                tlv(SEQUENCE, oid(OID_DATA)),
                tlv(CONTEXT_0, certs.toByteArray()),
                tlv(SET, signerInfo)));
        return tlv(SEQUENCE, concat(oid(OID_SIGNED_DATA), tlv(CONTEXT_0, signedData)));
    }

    /// The parts of a `SignedData` a verifier needs, or null when `der` is
    /// not a `SignedData` this class can read. Index 0 is the signed
    /// attributes re-tagged as a `SET` (the bytes that were signed), 1 the
    /// signature value, 2 the signer's certificate, 3 the `messageDigest`
    /// attribute, 4 the `signingCertificateV2` hash (empty when absent) and
    /// 5 the signature algorithm name as a US-ASCII byte string.
    public static byte[][] parse(byte[] der) {
        try {
            Reader ci = new Reader(der, 0, der.length);
            Reader contentInfo = ci.enter(SEQUENCE);
            if (!OID_SIGNED_DATA.equals(oidString(contentInfo.read(OID)))) {
                return null;
            }
            Reader sd = contentInfo.enter(CONTEXT_0).enter(SEQUENCE);
            sd.read(INTEGER);
            sd.skip();
            sd.skip();
            List<byte[]> certificates = new ArrayList<byte[]>();
            if (sd.peek() == CONTEXT_0) {
                Reader certs = sd.enter(CONTEXT_0);
                while (certs.hasMore()) {
                    certificates.add(certs.element());
                }
            }
            while (sd.peek() == 0xA1) {
                sd.skip();
            }
            Reader si = sd.enter(SET).enter(SEQUENCE);
            si.read(INTEGER);
            Reader sid = si.enter(SEQUENCE);
            byte[] issuer = sid.element();
            byte[] serial = sid.element();
            si.skip();
            if (si.peek() != CONTEXT_0) {
                return null;
            }
            byte[] attrs = si.element();
            byte[] algId = si.element();
            byte[] signature = si.read(OCTET_STRING);
            Reader alg = new Reader(algId, 0, algId.length).enter(SEQUENCE);
            String algOid = oidString(alg.read(OID));
            String algorithm;
            if (OID_ECDSA_WITH_SHA256.equals(algOid)) {
                algorithm = SHA256_WITH_ECDSA;
            } else if (OID_SHA256_WITH_RSA.equals(algOid) || OID_RSA.equals(algOid)) {
                algorithm = SHA256_WITH_RSA;
            } else {
                return null;
            }
            byte[] signer = null;
            for (int i = 0; i < certificates.size(); i++) {
                byte[][] is = issuerAndSerial(certificates.get(i));
                if (equal(is[0], issuer) && equal(is[1], serial)) {
                    signer = certificates.get(i);
                    break;
                }
            }
            if (signer == null) {
                return null;
            }
            byte[] signedAttrs = attrs.clone();
            signedAttrs[0] = (byte) SET;
            byte[] digest = null;
            byte[] certHash = new byte[0];
            Reader as = new Reader(attrs, 0, attrs.length).enter(CONTEXT_0);
            while (as.hasMore()) {
                Reader a = as.enter(SEQUENCE);
                String type = oidString(a.read(OID));
                Reader values = a.enter(SET);
                if (OID_MESSAGE_DIGEST.equals(type)) {
                    digest = values.read(OCTET_STRING);
                } else if (OID_SIGNING_CERTIFICATE_V2.equals(type)) {
                    Reader ess = values.enter(SEQUENCE).enter(SEQUENCE).enter(SEQUENCE);
                    if (ess.peek() == SEQUENCE) {
                        ess.skip();
                    }
                    certHash = ess.read(OCTET_STRING);
                }
            }
            if (digest == null) {
                return null;
            }
            return new byte[][] {signedAttrs, signature, signer, digest, certHash, PdfFormat.ascii(algorithm)};
        } catch (IllegalStateException malformed) {
            return null;
        }
    }

    /// The `subjectPublicKeyInfo` of an X.509 certificate.
    public static byte[] subjectPublicKeyInfo(byte[] certificate) {
        Reader tbs = tbs(certificate);
        tbs.skip(); // signature
        tbs.skip(); // issuer
        tbs.skip(); // validity
        tbs.skip(); // subject
        return tbs.element();
    }

    /// The common name (CN) of a certificate's subject, or null.
    public static String subjectCommonName(byte[] certificate) {
        try {
            Reader tbs = tbs(certificate);
            tbs.skip();
            tbs.skip();
            tbs.skip();
            Reader name = tbs.enter(SEQUENCE);
            while (name.hasMore()) {
                Reader rdn = name.enter(SET);
                while (rdn.hasMore()) {
                    Reader atv = rdn.enter(SEQUENCE);
                    if (OID_COMMON_NAME.equals(oidString(atv.read(OID)))) {
                        byte[] value = atv.element();
                        Reader v = new Reader(value, 0, value.length);
                        int[] hl = v.header();
                        return utf8(value, hl[1], hl[2]);
                    }
                }
            }
        } catch (IllegalStateException malformed) {
            return null;
        }
        return null;
    }

    private static Reader tbs(byte[] certificate) {
        Reader tbs = new Reader(certificate, 0, certificate.length).enter(SEQUENCE).enter(SEQUENCE);
        if (tbs.peek() == CONTEXT_0) {
            tbs.skip();
        }
        tbs.skip(); // serial
        return tbs;
    }

    /// Index 0 the issuer Name element, 1 the serialNumber element.
    private static byte[][] issuerAndSerial(byte[] certificate) {
        Reader tbs = new Reader(certificate, 0, certificate.length).enter(SEQUENCE).enter(SEQUENCE);
        if (tbs.peek() == CONTEXT_0) {
            tbs.skip();
        }
        byte[] serial = tbs.element();
        tbs.skip();
        byte[] issuer = tbs.element();
        return new byte[][] {issuer, serial};
    }

    private static byte[] attribute(String type, byte[] value) {
        return tlv(SEQUENCE, concat(oid(type), tlv(SET, value)));
    }

    /// A DER `SET OF`: the members sorted by their encodings.
    private static byte[] setOf(List<byte[]> members) {
        byte[][] sorted = members.toArray(new byte[members.size()][]);
        for (int i = 1; i < sorted.length; i++) {
            byte[] key = sorted[i];
            int j = i - 1;
            while (j >= 0 && compare(sorted[j], key) > 0) {
                sorted[j + 1] = sorted[j];
                j--;
            }
            sorted[j + 1] = key;
        }
        ByteArrayOutputStream bo = new ByteArrayOutputStream();
        for (int i = 0; i < sorted.length; i++) {
            bo.write(sorted[i], 0, sorted[i].length);
        }
        return tlv(SET, bo.toByteArray());
    }

    private static int compare(byte[] a, byte[] b) {
        int n = Math.min(a.length, b.length);
        for (int i = 0; i < n; i++) {
            int d = (a[i] & 0xff) - (b[i] & 0xff);
            if (d != 0) {
                return d;
            }
        }
        return a.length - b.length;
    }

    static byte[] oid(String dotted) {
        String[] parts = split(dotted);
        ByteArrayOutputStream bo = new ByteArrayOutputStream();
        long first = Long.parseLong(parts[0]) * 40 + Long.parseLong(parts[1]);
        base128(bo, first);
        for (int i = 2; i < parts.length; i++) {
            base128(bo, Long.parseLong(parts[i]));
        }
        return tlv(OID, bo.toByteArray());
    }

    static String oidString(byte[] body) {
        StringBuilder sb = new StringBuilder();
        long value = 0;
        boolean first = true;
        for (int i = 0; i < body.length; i++) {
            value = (value << 7) | (body[i] & 0x7f);
            if ((body[i] & 0x80) == 0) {
                if (first) {
                    long a = value < 80 ? value / 40 : 2;
                    sb.append(a).append('.').append(value - a * 40);
                    first = false;
                } else {
                    sb.append('.').append(value);
                }
                value = 0;
            }
        }
        return sb.toString();
    }

    private static String[] split(String dotted) {
        List<String> out = new ArrayList<String>();
        int start = 0;
        for (int i = 0; i <= dotted.length(); i++) {
            if (i == dotted.length() || dotted.charAt(i) == '.') {
                out.add(dotted.substring(start, i));
                start = i + 1;
            }
        }
        return out.toArray(new String[out.size()]);
    }

    private static void base128(ByteArrayOutputStream bo, long v) {
        int groups = 1;
        for (long t = v >>> 7; t != 0; t >>>= 7) {
            groups++;
        }
        for (int g = groups - 1; g >= 0; g--) {
            int b = (int) ((v >>> (7 * g)) & 0x7f);
            bo.write(g == 0 ? b : b | 0x80);
        }
    }

    static byte[] tlv(int tag, byte[] content) {
        int len = content.length;
        byte[] lenBytes;
        if (len < 0x80) {
            lenBytes = new byte[] {(byte) len};
        } else {
            int n = 0;
            for (int t = len; t != 0; t >>>= 8) {
                n++;
            }
            lenBytes = new byte[n + 1];
            lenBytes[0] = (byte) (0x80 | n);
            for (int i = 0; i < n; i++) {
                lenBytes[n - i] = (byte) (len >>> (8 * i));
            }
        }
        byte[] out = new byte[1 + lenBytes.length + len];
        out[0] = (byte) tag;
        System.arraycopy(lenBytes, 0, out, 1, lenBytes.length);
        System.arraycopy(content, 0, out, 1 + lenBytes.length, len);
        return out;
    }

    private static byte[] concat(byte[]... parts) {
        ByteArrayOutputStream bo = new ByteArrayOutputStream();
        for (int i = 0; i < parts.length; i++) {
            bo.write(parts[i], 0, parts[i].length);
        }
        return bo.toByteArray();
    }

    static boolean equal(byte[] a, byte[] b) {
        if (a.length != b.length) {
            return false;
        }
        int diff = 0;
        for (int i = 0; i < a.length; i++) {
            diff |= a[i] ^ b[i];
        }
        return diff == 0;
    }

    private static String utf8(byte[] b, int off, int len) {
        try {
            return new String(b, off, len, "UTF-8");
        } catch (java.io.UnsupportedEncodingException e) {
            return null;
        }
    }

    /// A cursor over the elements of one DER constructed value. Malformed
    /// input throws IllegalStateException, which [#parse(byte[])] turns
    /// into "not a signature".
    private static final class Reader {
        private final byte[] data;
        private int pos;
        private final int end;

        Reader(byte[] data, int start, int end) {
            if (end > data.length || start < 0 || start > end) {
                throw new IllegalStateException("truncated");
            }
            this.data = data;
            this.pos = start;
            this.end = end;
        }

        boolean hasMore() {
            return pos < end;
        }

        int peek() {
            if (pos >= end) {
                return -1;
            }
            return data[pos] & 0xff;
        }

        /// {tag, content start, content length, element end}
        int[] header() {
            if (pos + 2 > end) {
                throw new IllegalStateException("truncated");
            }
            int tag = data[pos] & 0xff;
            int p = pos + 1;
            int len = data[p++] & 0xff;
            if (len >= 0x80) {
                int n = len & 0x7f;
                if (n == 0 || n > 4 || p + n > end) {
                    throw new IllegalStateException("bad length");
                }
                len = 0;
                for (int i = 0; i < n; i++) {
                    len = (len << 8) | (data[p++] & 0xff);
                }
                if (len < 0) {
                    throw new IllegalStateException("bad length");
                }
            }
            if (p + len > end) {
                throw new IllegalStateException("truncated");
            }
            return new int[] {tag, p, len, p + len};
        }

        Reader enter(int tag) {
            int[] h = header();
            if (h[0] != tag) {
                throw new IllegalStateException("unexpected tag");
            }
            pos = h[3];
            return new Reader(data, h[1], h[3]);
        }

        byte[] read(int tag) {
            int[] h = header();
            if (h[0] != tag) {
                throw new IllegalStateException("unexpected tag");
            }
            pos = h[3];
            byte[] out = new byte[h[2]];
            System.arraycopy(data, h[1], out, 0, h[2]);
            return out;
        }

        byte[] element() {
            int[] h = header();
            byte[] out = new byte[h[3] - pos];
            System.arraycopy(data, pos, out, 0, out.length);
            pos = h[3];
            return out;
        }

        void skip() {
            pos = header()[3];
        }
    }
}
