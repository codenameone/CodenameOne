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
import com.codename1.security.PrivateKey;
import com.codename1.security.PublicKey;
import com.codename1.security.Signature;

/// Device-side helpers for PDF signatures, over the platform crypto bridge
/// in `com.codename1.security`.
///
/// A server signs with the same [PdfSignature] API but implements
/// [PdfSignatureProvider] over the JDK; this class is the client's
/// shortcut.
public final class PdfSigner {
    private PdfSigner() {
    }

    /// A provider that signs with `key`, an RSA or EC private key, and
    /// presents `chain` (DER certificates, the signer's first).
    public static PdfSignatureProvider provider(final PrivateKey key, final byte[]... chain) {
        if (key == null || chain == null || chain.length == 0) {
            throw new IllegalArgumentException("A key and the signer's certificate are required");
        }
        final String keyAlgorithm = key.getAlgorithm();
        final String algorithm = PdfCms.signatureAlgorithm(keyAlgorithm);
        return new PdfSignatureProvider() {
            @Override
            public String getKeyAlgorithm() {
                return keyAlgorithm;
            }

            @Override
            public byte[][] getCertificateChain() {
                return chain;
            }

            @Override
            public byte[] sign(byte[] data) {
                return Signature.sign(algorithm, key, data);
            }
        };
    }

    /// True when `info` is a complete, untouched signature: the digest
    /// matches, the certificate is bound to it and the signature verifies
    /// against the certificate's key. It says nothing about whether the
    /// certificate should be trusted.
    public static boolean verify(PdfSignatureInfo info) {
        if (!info.isDigestValid() || !info.isCertificateBound()) {
            return false;
        }
        String alg = info.getSignatureAlgorithm();
        String keyAlg = PdfCms.SHA256_WITH_ECDSA.equals(alg) ? PublicKey.EC : PublicKey.RSA;
        PublicKey pk = PublicKey.fromX509(keyAlg, info.getSignerPublicKey());
        return Signature.verify(alg, pk, info.getSignedAttributes(), info.getSignatureValue());
    }
}
