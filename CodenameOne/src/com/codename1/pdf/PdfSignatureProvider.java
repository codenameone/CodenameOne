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

import java.io.IOException;

/// Supplies the key material of a PDF signature without exposing the key.
///
/// [PdfDocument] computes what has to be signed and calls [#sign(byte[])]
/// exactly once while saving. On a device, `PdfSigner.provider` answers
/// with the platform crypto bridge. On a Codename One server, implement it
/// over `com.codename1.backend.Crypto.sign` (`RS256` or `ES256` with the
/// PKCS#8 key), which runs on the JVM and compiled alike; a hardware
/// security module fits the same shape, so the private key never leaves
/// it.
@com.codename1.impl.SharedWithBackend
public interface PdfSignatureProvider {
    /// The key algorithm, `RSA` or `EC`. The signature is SHA-256 with
    /// that key (`SHA256withRSA` or `SHA256withECDSA`).
    String getKeyAlgorithm();

    /// The DER X.509 certificates: the signer's first, then any
    /// intermediates a verifier needs to build the chain.
    byte[][] getCertificateChain();

    /// Signs `data` with SHA-256 and the private key. ECDSA signatures are
    /// returned DER encoded (`ECDSA-Sig-Value`), as every Codename One port and
    /// the backend's `Crypto.sign` produce them.
    ///
    /// @throws IOException when the key cannot sign: a hardware key that is
    /// locked, a remote signing service that cannot be reached. The save
    /// that asked fails with it.
    byte[] sign(byte[] data) throws IOException;
}
