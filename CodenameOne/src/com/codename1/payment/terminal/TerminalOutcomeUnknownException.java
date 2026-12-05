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
package com.codename1.payment.terminal;

import java.io.IOException;

/// The terminal may or may not have charged the card, and could not say
/// which.
///
/// This is the one failure a point-of-sale app must never treat as a
/// decline: charging again can take the money twice. Look the payment up
/// -- with [PaymentTerminal#lookup(String)] where the terminal supports it,
/// or on the provider's dashboard by [#getTransactionId()] or the request's
/// reference -- before asking the customer for another card.
public class TerminalOutcomeUnknownException extends IOException {
    private final String transactionId;

    /// #### Parameters
    ///
    /// - `message`: what was known when contact was lost
    ///
    /// - `transactionId`: the provider's ID for the payment, or null when it
    ///   never assigned one
    public TerminalOutcomeUnknownException(String message, String transactionId) {
        super(message);
        this.transactionId = transactionId;
    }

    /// The provider's ID for the payment in doubt, or null.
    public String getTransactionId() {
        return transactionId;
    }
}
