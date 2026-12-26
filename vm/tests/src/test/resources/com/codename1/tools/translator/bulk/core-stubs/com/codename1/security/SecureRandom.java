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

package com.codename1.security;

/// The bulk program's stand-in for core's `SecureRandom`, which reaches the
/// platform's generator through `Util` and so through the rest of core. The
/// post-quantum classes the program compiles name it for their unseeded
/// overloads; the checks call the seeded ones only, so nothing here is ever
/// asked for randomness, and if something is, it fails on both VMs alike.
public final class SecureRandom {
    private SecureRandom() {
    }

    /// Refuses: a bulk check passes its own seeds.
    public static byte[] bytes(int length) {
        throw new IllegalStateException("a bulk check asked for " + length + " random bytes; pass a seed");
    }
}
