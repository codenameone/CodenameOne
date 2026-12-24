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
package com.codenameone.office.e2ee;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;

/// The id a device is known by: the hex SHA-256 of its KEM key, the key its wraps are
/// encrypted to. The key server computes the same id from the published line
/// (KeyService.deviceId, held to the same vector in KeyExchangeTest), and the two must
/// agree for a device to find its wraps.
public class E2eeDeviceIdTest {
    @Test
    public void theDeviceIdIsTheHashOfTheKemKey() {
        // "AAAA" in base64 is three zero bytes
        MemberKeys k = new MemberKeys("alice", 2, new byte[] {1, 2, 3}, new byte[3]);
        assertEquals("709e80c88487a2411e1ee4dfb9f22a861492d20c4765150c0c794abd70f8147c", k.deviceId());
        assertEquals(k.deviceId(), MemberKeys.parse(k.serialize()).deviceId());
        // the signing key and the account name are not part of it: a device that moves to
        // a new signing key is still the device its wraps were written for
        assertEquals(k.deviceId(), new MemberKeys("bob", 2, new byte[] {9}, new byte[3]).deviceId());
        assertNotEquals(k.deviceId(), new MemberKeys("alice", 2, new byte[] {1, 2, 3}, new byte[] {0, 0, 1}).deviceId());
    }
}
