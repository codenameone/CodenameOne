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
package java.security;

import com.codename1.impl.JdkHost;
import java.security.spec.AlgorithmParameterSpec;
import java.security.spec.ECGenParameterSpec;

/// Makes RSA keys, and elliptic curve keys on P-256 and P-384, with the
/// platform's own generator, which `com.codename1.impl.JdkHost` reaches. A
/// platform without one answers every algorithm with a
/// `NoSuchAlgorithmException`: a Codename One application, today, where a
/// server has it.
///
/// There are no providers here, and the random source is always the
/// platform's: a `SecureRandom` given to `initialize` is not used.
public final class KeyPairGenerator {
    private final String algorithm;
    private final boolean rsa;
    private final JdkHost.KeyPairs source;
    private int bits;

    private KeyPairGenerator(String algorithm, boolean rsa, JdkHost.KeyPairs source) {
        this.algorithm = algorithm;
        this.rsa = rsa;
        this.source = source;
        this.bits = rsa ? 2048 : 256;
    }

    public static KeyPairGenerator getInstance(String algorithm) throws NoSuchAlgorithmException {
        if (algorithm == null) {
            throw new NullPointerException("null algorithm name");
        }
        boolean rsa = "RSA".equalsIgnoreCase(algorithm);
        JdkHost.KeyPairs source = rsa || "EC".equalsIgnoreCase(algorithm)
                ? JdkHost.get().keyPairs(rsa ? "RSA" : "EC") : null;
        if (source == null) {
            throw new NoSuchAlgorithmException(algorithm + " KeyPairGenerator not available");
        }
        return new KeyPairGenerator(algorithm, rsa, source);
    }

    public String getAlgorithm() {
        return algorithm;
    }

    /// Chooses the size: 2048 to 8192 for RSA, 256 or 384 for EC.
    public void initialize(int keysize) {
        if (rsa ? keysize < 2048 || keysize > 8192 : keysize != 256 && keysize != 384) {
            throw new InvalidParameterException("Unsupported " + algorithm + " key size: " + keysize);
        }
        bits = keysize;
    }

    public void initialize(int keysize, SecureRandom random) {
        initialize(keysize);
    }

    /// Chooses the curve, with an [ECGenParameterSpec].
    public void initialize(AlgorithmParameterSpec params) throws InvalidAlgorithmParameterException {
        String curve = !rsa && params instanceof ECGenParameterSpec
                ? ((ECGenParameterSpec) params).getName() : null;
        if ("secp256r1".equalsIgnoreCase(curve) || "NIST P-256".equalsIgnoreCase(curve)
                || "P-256".equalsIgnoreCase(curve) || "prime256v1".equalsIgnoreCase(curve)) {
            bits = 256;
        } else if ("secp384r1".equalsIgnoreCase(curve) || "NIST P-384".equalsIgnoreCase(curve)
                || "P-384".equalsIgnoreCase(curve)) {
            bits = 384;
        } else {
            throw new InvalidAlgorithmParameterException(curve == null
                    ? "Unsupported parameters for " + algorithm : "Curve not supported: " + curve);
        }
    }

    public void initialize(AlgorithmParameterSpec params, SecureRandom random)
            throws InvalidAlgorithmParameterException {
        initialize(params);
    }

    public KeyPair generateKeyPair() {
        byte[][] pair = source.generate(bits);
        if (pair == null) {
            throw new IllegalStateException("The platform could not generate a key");
        }
        String name = rsa ? "RSA" : "EC";
        return new KeyPair(new EncodedKey.Public(name, pair[1]), new EncodedKey.Private(name, pair[0]));
    }

    public KeyPair genKeyPair() {
        return generateKeyPair();
    }
}
