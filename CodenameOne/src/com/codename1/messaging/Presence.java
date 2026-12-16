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
package com.codename1.messaging;

/// A participant's availability, where the service reports one.
public enum Presence {
    /// Connected and available.
    ONLINE(0x2ecc71),

    /// Connected but idle.
    AWAY(0xf1c40f),

    /// Connected and asked not to be disturbed.
    BUSY(0xe74c3c),

    /// Not connected.
    OFFLINE(0x95a5a6),

    /// The service does not say.
    UNKNOWN(-1);

    private final int color;

    Presence(int color) {
        this.color = color;
    }

    /// The color of the status dot for this state, ready for
    /// `com.codename1.components.Avatar.setStatusColor(int)`; -1 for no dot.
    ///
    /// #### Returns
    ///
    /// an RGB color, or -1
    public int getStatusColor() {
        return color;
    }
}
