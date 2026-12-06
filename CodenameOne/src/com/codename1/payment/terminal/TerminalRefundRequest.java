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

/// What a [PaymentTerminal#refund(TerminalRefundRequest)] should return.
///
/// A linked refund names the payment it returns money for, and goes back to
/// that card without the customer present where the provider allows it. An
/// unlinked refund names none: the customer presents a card on the
/// terminal, and the money goes to that card. Terminals that support only
/// one kind say so through [TerminalOperation#REFUND] and
/// [TerminalOperation#UNLINKED_REFUND].
///
/// ```java
/// TerminalRefundRequest linked = new TerminalRefundRequest(500, "USD")
///         .setOriginalTransactionId("pi_3Nk...");
/// ```
public final class TerminalRefundRequest {
    private final long amount;
    private final String currency;
    private String originalTransactionId;
    private String reference;

    /// #### Parameters
    ///
    /// - `amount`: the amount to return, in the currency's minor unit; must
    ///   be positive. A partial refund is an amount below the original's.
    ///
    /// - `currency`: the ISO 4217 code, such as `USD`
    public TerminalRefundRequest(long amount, String currency) {
        if (amount <= 0) {
            throw new IllegalArgumentException("amount must be positive: " + amount);
        }
        if (currency == null || currency.length() != 3) {
            throw new IllegalArgumentException("currency must be an ISO 4217 code: " + currency);
        }
        this.amount = amount;
        this.currency = currency;
    }

    /// The amount to return, in the currency's minor unit.
    public long getAmount() {
        return amount;
    }

    /// The ISO 4217 currency code.
    public String getCurrency() {
        return currency;
    }

    /// The transaction ID of the payment being refunded, as its
    /// [TerminalResult#getTransactionId()] reported it; null for an unlinked
    /// refund.
    public String getOriginalTransactionId() {
        return originalTransactionId;
    }

    /// Sets [#getOriginalTransactionId()].
    ///
    /// #### Returns
    ///
    /// this request
    public TerminalRefundRequest setOriginalTransactionId(String originalTransactionId) {
        this.originalTransactionId = originalTransactionId;
        return this;
    }

    /// True when the refund names no earlier payment.
    public boolean isUnlinked() {
        return originalTransactionId == null || originalTransactionId.length() == 0;
    }

    /// The app's own identifier for the refund; may be null.
    public String getReference() {
        return reference;
    }

    /// Sets [#getReference()].
    ///
    /// #### Returns
    ///
    /// this request
    public TerminalRefundRequest setReference(String reference) {
        this.reference = reference;
        return this;
    }
}
