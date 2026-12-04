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
package com.codenameone.office.nearby;

/// A link to devices in range, as far as Office needs one: frames out to a peer, frames
/// in from one. `TransportLink` is the radio; tests use an in-memory pair.
///
/// Implementations deliver on the EDT.
public interface NearbyLink {
    /// Receives frames.
    interface Receiver {
        /// A frame arrived.
        ///
        /// #### Parameters
        ///
        /// - `peer`: an id for the sending device, to answer it with
        /// - `data`: the bytes
        void received(String peer, byte[] data);
    }

    /// Sends bytes to one peer.
    ///
    /// #### Parameters
    ///
    /// - `peer`: the peer's id
    /// - `data`: the bytes
    void send(String peer, byte[] data);

    /// Adds a receiver of incoming frames.
    ///
    /// #### Parameters
    ///
    /// - `r`: the receiver
    void addReceiver(Receiver r);

    /// Removes a receiver.
    ///
    /// #### Parameters
    ///
    /// - `r`: the receiver
    void removeReceiver(Receiver r);
}
