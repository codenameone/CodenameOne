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
package com.codenameone.office.server.quota;

import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.util.LinkedHashMap;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

/// Credentials sealed at rest: a round trip, a fresh nonce each time, and nothing
/// readable under another key or after tampering.
class StorageCryptoTest {
    @Test
    void sealedCredentialsOpenOnlyUnderTheirKey() throws IOException {
        Map<String, String> c = new LinkedHashMap<String, String>();
        c.put("accessKey", "AKID");
        c.put("secretKey", "s3cr3t/with=odd&chars");
        StorageCrypto crypto = new StorageCrypto("server-key");
        String sealed = crypto.seal(StorageCrypto.encode(c));
        assertFalse(sealed.contains("s3cr3t"));
        assertNotEquals(sealed, crypto.seal(StorageCrypto.encode(c)));
        assertEquals(c, StorageCrypto.decode(crypto.open(sealed)));
        assertThrows(IOException.class, () -> new StorageCrypto("other-key").open(sealed));
        char last = sealed.charAt(sealed.length() - 3);
        String tampered = sealed.substring(0, sealed.length() - 3) + (last == 'A' ? 'B' : 'A')
                + sealed.substring(sealed.length() - 2);
        assertThrows(IOException.class, () -> crypto.open(tampered));
        assertThrows(IOException.class, () -> new StorageCrypto("").seal("x"));
    }
}
