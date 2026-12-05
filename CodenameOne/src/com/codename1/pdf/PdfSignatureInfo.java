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
package com.codename1.pdf;

import com.codename1.impl.pdf.PdfCms;
import com.codename1.security.Hash;
import java.util.ArrayList;
import java.util.List;

/// One digital signature found in a PDF, as [#find(byte[])] reads it.
///
/// This class checks everything that needs no public-key cryptography:
/// that the signed byte ranges hash to the digest the signature commits
/// to ([#isDigestValid()]), that the certificate is the one the signature
/// names ([#isCertificateBound()]) and that nothing was appended after
/// signing ([#coversWholeDocument()]). The signature itself is verified by
/// `PdfSigner.verify` on a device, or by the JDK on a
/// server over [#getSignedAttributes()] and [#getSignatureValue()].
///
/// Trust is out of scope: a self-signed certificate verifies as well as a
/// CA-issued one. Compare [#getSignerCertificate()] with the certificate
/// you expect, or validate its chain, before believing who signed.
@com.codename1.impl.SharedWithBackend
public final class PdfSignatureInfo {
    private final long[] byteRange;
    private final boolean wholeDocument;
    private final boolean digestValid;
    private final boolean certificateBound;
    private final byte[] signedAttributes;
    private final byte[] signatureValue;
    private final byte[] certificate;
    private final String algorithm;

    private PdfSignatureInfo(long[] byteRange, boolean wholeDocument, boolean digestValid, byte[][] parts) {
        this.byteRange = byteRange;
        this.wholeDocument = wholeDocument;
        this.digestValid = digestValid;
        this.signedAttributes = parts[0];
        this.signatureValue = parts[1];
        this.certificate = parts[2];
        byte[] certHash = parts[4];
        this.certificateBound = certHash.length > 0 && equal(certHash, Hash.sha256(parts[2]));
        this.algorithm = ascii(parts[5]);
    }

    /// Every `adbe.pkcs7.detached` (or `ETSI.CAdES.detached`) signature in
    /// `pdf`, in file order. A signature dictionary whose contents cannot
    /// be read as a SHA-256 CMS signature is skipped.
    public static List<PdfSignatureInfo> find(byte[] pdf) {
        List<PdfSignatureInfo> out = new ArrayList<PdfSignatureInfo>();
        byte[] key = {'/', 'B', 'y', 't', 'e', 'R', 'a', 'n', 'g', 'e'};
        int from = 0;
        while (true) {
            int at = indexOf(pdf, key, from);
            if (at < 0) {
                return out;
            }
            from = at + key.length;
            long[] br = parseByteRange(pdf, from);
            if (br == null) {
                continue;
            }
            PdfSignatureInfo info = read(pdf, br);
            if (info != null) {
                out.add(info);
            }
        }
    }

    private static PdfSignatureInfo read(byte[] pdf, long[] br) {
        long len = pdf.length;
        if (br[0] != 0 || br[1] <= 0 || br[2] <= br[1] || br[3] < 0 || br[2] + br[3] > len) {
            return null;
        }
        int gapStart = (int) br[1];
        int gapEnd = (int) br[2];
        if (pdf[gapStart] != '<' || pdf[gapEnd - 1] != '>') {
            return null;
        }
        byte[] cms = unhex(pdf, gapStart + 1, gapEnd - 1);
        if (cms == null) {
            return null;
        }
        byte[][] parts = PdfCms.parse(cms);
        if (parts == null) {
            return null;
        }
        Hash h = Hash.create(Hash.SHA256);
        h.update(pdf, 0, gapStart);
        h.update(pdf, gapEnd, (int) br[3]);
        boolean digestValid = equal(h.digest(), parts[3]);
        return new PdfSignatureInfo(br, br[2] + br[3] == len, digestValid, parts);
    }

    /// The four `/ByteRange` numbers: offset and length of the bytes signed
    /// before the signature, then after it.
    public long[] getByteRange() {
        return byteRange.clone();
    }

    /// True when the signed ranges reach the end of the file, so nothing
    /// was added after signing. An incremental update after the signature
    /// (a later annotation, a second signature) makes this false while the
    /// signature itself stays valid for the bytes it covers.
    public boolean coversWholeDocument() {
        return wholeDocument;
    }

    /// True when the signed bytes hash to the digest the signature commits
    /// to. False means the document was changed after it was signed.
    public boolean isDigestValid() {
        return digestValid;
    }

    /// True when the signature's `signingCertificateV2` attribute names the
    /// embedded signer certificate, so the certificate cannot have been
    /// swapped for another with the same key.
    public boolean isCertificateBound() {
        return certificateBound;
    }

    /// The DER signed attributes, the exact bytes the signature is over.
    public byte[] getSignedAttributes() {
        return signedAttributes.clone();
    }

    /// The raw signature value (DER for ECDSA).
    public byte[] getSignatureValue() {
        return signatureValue.clone();
    }

    /// The signer's DER X.509 certificate.
    public byte[] getSignerCertificate() {
        return certificate.clone();
    }

    /// The certificate's DER `SubjectPublicKeyInfo`, the key to verify with.
    public byte[] getSignerPublicKey() {
        return PdfCms.subjectPublicKeyInfo(certificate);
    }

    /// The common name of the signer's certificate, or null.
    public String getSignerName() {
        return PdfCms.subjectCommonName(certificate);
    }

    /// `SHA256withRSA` or `SHA256withECDSA`.
    public String getSignatureAlgorithm() {
        return algorithm;
    }

    private static long[] parseByteRange(byte[] pdf, int p) {
        while (p < pdf.length && isSpace(pdf[p])) {
            p++;
        }
        if (p >= pdf.length || pdf[p] != '[') {
            return null;
        }
        p++;
        long[] out = new long[4];
        for (int i = 0; i < 4; i++) {
            while (p < pdf.length && isSpace(pdf[p])) {
                p++;
            }
            int start = p;
            long v = 0;
            while (p < pdf.length && pdf[p] >= '0' && pdf[p] <= '9' && p - start < 15) {
                v = v * 10 + (pdf[p] - '0');
                p++;
            }
            if (p == start) {
                return null;
            }
            out[i] = v;
        }
        return out;
    }

    private static boolean isSpace(byte b) {
        return b == ' ' || b == '\n' || b == '\r' || b == '\t' || b == '\f' || b == 0;
    }

    private static int indexOf(byte[] data, byte[] key, int from) {
        for (int i = from; i <= data.length - key.length; i++) {
            if (matchesAt(data, key, i)) {
                return i;
            }
        }
        return -1;
    }

    private static boolean matchesAt(byte[] data, byte[] key, int at) {
        for (int j = 0; j < key.length; j++) {
            if (data[at + j] != key[j]) {
                return false;
            }
        }
        return true;
    }

    /// Hex digits between `start` and `end`, whitespace ignored. Trailing
    /// zero padding past the DER element is harmless: the parser reads one
    /// element and stops.
    private static byte[] unhex(byte[] pdf, int start, int end) {
        byte[] out = new byte[(end - start) / 2 + 1];
        int n = 0;
        int hi = -1;
        for (int i = start; i < end; i++) {
            int c = pdf[i];
            int v;
            if (c >= '0' && c <= '9') {
                v = c - '0';
            } else if (c >= 'a' && c <= 'f') {
                v = c - 'a' + 10;
            } else if (c >= 'A' && c <= 'F') {
                v = c - 'A' + 10;
            } else if (isSpace((byte) c)) {
                continue;
            } else {
                return null;
            }
            if (hi < 0) {
                hi = v;
            } else {
                out[n++] = (byte) ((hi << 4) | v);
                hi = -1;
            }
        }
        byte[] r = new byte[n];
        System.arraycopy(out, 0, r, 0, n);
        return r;
    }

    private static boolean equal(byte[] a, byte[] b) {
        if (a.length != b.length) {
            return false;
        }
        int diff = 0;
        for (int i = 0; i < a.length; i++) {
            diff |= a[i] ^ b[i];
        }
        return diff == 0;
    }

    private static String ascii(byte[] b) {
        StringBuilder sb = new StringBuilder(b.length);
        for (byte c : b) {
            sb.append((char) (c & 0x7f));
        }
        return sb.toString();
    }
}
