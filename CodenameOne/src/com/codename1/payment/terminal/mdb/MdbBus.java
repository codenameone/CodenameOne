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
package com.codename1.payment.terminal.mdb;

import java.io.IOException;

/// The MDB bus as an adapter presents it. MDB runs 9-bit serial at 9600
/// baud, which an ordinary serial port cannot send, so a vending
/// controller reaches it through an adapter board (USB or UART to MDB).
/// Implement this over your adapter's command set.
///
/// The adapter owns the wire: it sets the mode bit on the address byte,
/// appends and checks the checksum, sends ACK, and retransmits on NAK.
public interface MdbBus {
    /// Sends one command block and returns the peripheral's answer.
    ///
    /// #### Parameters
    ///
    /// - `block`: the address byte (with the command in its low three
    ///   bits) and the data, without the checksum
    ///
    /// - `timeout`: how long to wait, in milliseconds
    ///
    /// #### Returns
    ///
    /// the answer's data bytes without the checksum; an empty array for a
    /// bare ACK; null when the peripheral did not answer
    ///
    /// #### Throws
    ///
    /// - `IOException`: when the adapter fails
    byte[] transact(byte[] block, int timeout) throws IOException;
}
