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
package com.codename1.backend;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;

/// -1 is a real descriptor value inside a host: wakeWaiterAt blanks the ready[]
/// slots of an outbound wait it already woke to -1, and the host loop goes on to
/// read them. handleFor(-1) indexed vtByFd[-1]; the ArrayIndexOutOfBounds ended
/// the host loop and stranded every virtual thread on it, and the native server
/// stopped answering in the middle of a push burst (1 boot in ~20).
class VtHostNegativeDescriptorTest {

    @Test
    @DisplayName("every per-descriptor read and write of a host treats -1 as no descriptor")
    void negativeDescriptorIsNoDescriptor() {
        HttpServer.VtHost host = new HttpServer.VtHost(null);
        assertEquals(0L, host.handleFor(-1));
        assertEquals(0L, host.waiterFor(-1));
        assertNull(host.connOf(-1));
        assertFalse(host.isArmed(-1));
        assertFalse(host.isWebSocket(-1));
        host.setHandle(-1, 42L);
        host.setWaiter(-1, 42L);
        host.setConn(-1, null);
        host.setDeadline(-1, 1L);
        host.setArmed(-1, true);
        host.setWebSocket(-1, true);
        host.forget(-1);
        assertEquals(0L, host.handleFor(-1));
        // And the tables are untouched for a real descriptor next to it.
        assertEquals(0L, host.handleFor(0));
    }
}
