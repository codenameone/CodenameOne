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
package com.codenameone.office.server;

import com.codename1.backend.Crypto;
import com.codename1.backend.security.crypto.Jwk;
import com.codename1.backend.security.oauth2.server.authorization.AuthorizationServerKeys;

import java.io.IOException;

/// Keys for the tests that sign as an outside party (an LMS, an identity provider, a
/// webhook sender), made with the server runtime's own generator rather than the
/// JDK's KeyPairGenerator, so the tests compile and run in the native test binary as
/// well as on the JVM.
public final class TestKeys {
    private TestKeys() {
    }

    /// A new 2048-bit RSA key, usable for signing, with the key id `kid`.
    public static Jwk rsa(String kid) throws IOException {
        return AuthorizationServerKeys.usable(Jwk.ofPrivateKey(Crypto.generateRsaKey(2048)), kid);
    }
}
