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

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

/// What a live-editing avatar says. It was an initial on a colour, silent to a screen reader,
/// and the person's own other device looked like a stranger with the same initial.
public class PresenceNamesTest {
    @Test
    public void anotherPersonIsNamed() {
        assertEquals("bob@office.example is editing",
                LiveEditing.describe("bob@office.example", "alice@office.example", "alice@office.example"));
    }

    @Test
    public void yourOwnOtherDeviceIsYou() {
        assertEquals("You, on another device",
                LiveEditing.describe("alice@office.example", "alice@office.example", null));
        // an organization's sign-in records no e-mail: the server's name for the account counts
        assertEquals("You, on another device", LiveEditing.describe("a.smith", null, "a.smith"));
    }

    @Test
    public void signedOutNobodyIsYou() {
        assertEquals("alice is editing", LiveEditing.describe("alice", null, null));
    }
}
