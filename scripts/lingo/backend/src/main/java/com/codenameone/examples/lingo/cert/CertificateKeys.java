/*
 * Copyright (c) 2026, Codename One and/or its affiliates.
 *
 * Permission is hereby granted, free of charge, to any person obtaining a copy
 * of this software and associated documentation files (the "Software"), to
 * deal in the Software without restriction, including without limitation the
 * rights to use, copy, modify, merge, publish, distribute, sublicense, and/or
 * sell copies of the Software, and to permit persons to whom the Software is
 * furnished to do so.
 *
 * THE SOFTWARE IS PROVIDED "AS IS", WITHOUT WARRANTY OF ANY KIND, EXPRESS OR
 * IMPLIED, INCLUDING BUT NOT LIMITED TO THE WARRANTIES OF MERCHANTABILITY,
 * FITNESS FOR A PARTICULAR PURPOSE AND NONINFRINGEMENT. IN NO EVENT SHALL THE
 * AUTHORS OR COPYRIGHT HOLDERS BE LIABLE FOR ANY CLAIM, DAMAGES OR OTHER
 * LIABILITY, WHETHER IN AN ACTION OF CONTRACT, TORT OR OTHERWISE, ARISING
 * FROM, OUT OF OR IN CONNECTION WITH THE SOFTWARE OR THE USE OR OTHER DEALINGS
 * IN THE SOFTWARE.
 */
package com.codenameone.examples.lingo.cert;

import com.codename1.backend.Base64;
import com.codename1.backend.Crypto;
import com.codename1.backend.annotations.Component;
import com.codename1.backend.annotations.Value;
import com.codename1.backend.security.pki.Certificate;
import com.codename1.backend.security.pki.DistinguishedName;
import com.codename1.pdf.PdfSignatureProvider;
import com.codenameone.examples.lingo.domain.SigningKey;
import com.codenameone.examples.lingo.repository.SigningKeyRepository;
import java.io.IOException;

/// The key certificates are signed with, as a [PdfSignatureProvider].
///
/// A deployment names its own with `lingo.certificates.key` (a PKCS#8 EC or
/// RSA key) and `lingo.certificates.chain` (the signer's certificate first,
/// then its issuers, comma separated), each base 64 DER -- a certificate
/// from a CA that PDF readers trust, so they show the signature as valid.
/// Without them the server makes a P-256 key and a self-signed certificate
/// the first time it signs, and keeps both in the database: every
/// certificate it has issued then verifies against the same key, here and
/// after a restart, and a PDF reader shows the signature intact but its
/// signer unknown.
@Component
public class CertificateKeys implements PdfSignatureProvider {
    static final String ID = "certificates";

    private final SigningKeyRepository keys;
    private final String configuredKey;
    private final String configuredChain;
    private byte[] privateKey;
    private byte[][] chain;
    private String algorithm;

    public CertificateKeys(SigningKeyRepository keys,
            @Value("${lingo.certificates.key:}") String configuredKey,
            @Value("${lingo.certificates.chain:}") String configuredChain) {
        this.keys = keys;
        this.configuredKey = configuredKey.trim();
        this.configuredChain = configuredChain.trim();
    }

    private synchronized void load() throws IOException {
        if (privateKey != null) {
            return;
        }
        if (configuredKey.length() > 0 && configuredChain.length() > 0) {
            // Split by hand: the backend's class library has no String.split.
            java.util.List<byte[]> chain = new java.util.ArrayList<byte[]>();
            int from = 0;
            while (from <= configuredChain.length()) {
                int comma = configuredChain.indexOf(',', from);
                int to = comma < 0 ? configuredChain.length() : comma;
                String part = configuredChain.substring(from, to).trim();
                if (part.length() > 0) {
                    chain.add(Base64.decode(part));
                }
                from = to + 1;
            }
            byte[][] certs = chain.toArray(new byte[chain.size()][]);
            use(Base64.decode(configuredKey), certs);
            return;
        }
        SigningKey row = keys.findById(ID);
        if (row == null) {
            byte[] key = Crypto.generateEcKey(Crypto.P256);
            Certificate cert = Certificate.selfSigned(
                    DistinguishedName.parse("CN=Lingo Certificates,O=Lingo"), key, 3650);
            row = new SigningKey();
            row.setId(ID);
            row.setPrivateKey(key);
            row.setCertificate(cert.getEncoded());
            row.setCreatedAt(System.currentTimeMillis());
            keys.save(row);
        }
        use(row.getPrivateKey(), new byte[][] {row.getCertificate()});
    }

    private void use(byte[] key, byte[][] certs) throws IOException {
        // Signed once to learn which algorithm the key takes.
        byte[] probe = {1, 2, 3};
        try {
            Crypto.sign(Crypto.ES256, key, probe);
            algorithm = "EC";
        } catch (IOException notEc) {
            Crypto.sign(Crypto.RS256, key, probe);
            algorithm = "RSA";
        }
        chain = certs;
        privateKey = key;
    }

    /// The signer's certificate, DER: what a certificate must have been
    /// signed by for this server to call it genuine.
    public byte[] certificate() throws IOException {
        load();
        return chain[0];
    }

    @Override
    public String getKeyAlgorithm() {
        try {
            load();
        } catch (IOException err) {
            throw new IllegalStateException("No signing key: " + err.getMessage(), err);
        }
        return algorithm;
    }

    @Override
    public byte[][] getCertificateChain() {
        try {
            load();
        } catch (IOException err) {
            throw new IllegalStateException("No signing key: " + err.getMessage(), err);
        }
        return chain;
    }

    @Override
    public byte[] sign(byte[] data) throws IOException {
        load();
        return Crypto.sign("EC".equals(algorithm) ? Crypto.ES256 : Crypto.RS256, privateKey,
                data);
    }

    /// Checks `signature` over `data` against the public key `publicKey`
    /// (SubjectPublicKeyInfo DER) with the algorithm a PDF named.
    static boolean verify(String pdfAlgorithm, byte[] publicKey, byte[] data, byte[] signature) {
        try {
            String algorithm = pdfAlgorithm != null && pdfAlgorithm.endsWith("ECDSA")
                    ? Crypto.ES256 : Crypto.RS256;
            return Crypto.verify(algorithm, publicKey, data, signature);
        } catch (IOException unreadable) {
            return false;
        }
    }
}
