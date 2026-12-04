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

/// Signs messages with a device key. The algorithm id travels with every signature,
/// so a stronger scheme (a hybrid of Ed25519 and ML-DSA) can be added beside
/// [Ed25519Signer] without changing the envelope format.
public interface Signer {
    /// The algorithm id written into envelopes; [Ed25519Signer#ALGORITHM] is 1.
    ///
    /// #### Returns
    ///
    /// the id
    int algorithm();

    /// The public half, published to the server for other members to verify with.
    ///
    /// #### Returns
    ///
    /// the encoded public key
    byte[] publicKey();

    /// Signs a message.
    ///
    /// #### Parameters
    ///
    /// - `message`: the bytes to sign
    ///
    /// #### Returns
    ///
    /// the signature
    byte[] sign(byte[] message);
}
