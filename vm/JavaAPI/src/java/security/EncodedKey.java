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

/// A key that is its encoding, as [KeyPairGenerator] hands it out.
abstract class EncodedKey implements Key {
    private final String algorithm;
    private final byte[] encoded;

    EncodedKey(String algorithm, byte[] encoded) {
        this.algorithm = algorithm;
        this.encoded = encoded;
    }

    @Override
    public String getAlgorithm() {
        return algorithm;
    }

    @Override
    public byte[] getEncoded() {
        return encoded.clone();
    }

    @Override
    public boolean equals(Object other) {
        return other instanceof EncodedKey && getFormat().equals(((EncodedKey) other).getFormat())
                && MessageDigest.isEqual(encoded, ((EncodedKey) other).encoded);
    }

    @Override
    public int hashCode() {
        return java.util.Arrays.hashCode(encoded);
    }

    static final class Public extends EncodedKey implements PublicKey {
        Public(String algorithm, byte[] encoded) {
            super(algorithm, encoded);
        }

        @Override
        public String getFormat() {
            return "X.509";
        }
    }

    static final class Private extends EncodedKey implements PrivateKey {
        Private(String algorithm, byte[] encoded) {
            super(algorithm, encoded);
        }

        @Override
        public String getFormat() {
            return "PKCS#8";
        }
    }
}
