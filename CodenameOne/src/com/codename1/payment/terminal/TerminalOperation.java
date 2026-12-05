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

/// The operations a [PaymentTerminal] can perform, as reported by
/// [PaymentTerminal#supports(TerminalOperation)].
///
/// A terminal asked for an operation it does not support completes the
/// request with an [UnsupportedOperationException] and never touches the
/// card, so checking first is a courtesy to the user rather than a safety
/// requirement.
public enum TerminalOperation {
    /// Charge the card now: [PaymentTerminal#collect(TerminalPaymentRequest)].
    SALE,
    /// Reserve an amount to capture later, as a hotel or a bar tab does:
    /// [TerminalPaymentRequest#setPreAuthorization(boolean)].
    PRE_AUTHORIZATION,
    /// Take money reserved by a pre-authorization:
    /// [PaymentTerminal#capture(String, long, String)].
    CAPTURE,
    /// Cancel a payment that has not settled yet, so it never shows on the
    /// statement: [PaymentTerminal#reverse(String)].
    REVERSAL,
    /// Return money for an earlier payment, by its transaction ID:
    /// [PaymentTerminal#refund(TerminalRefundRequest)].
    REFUND,
    /// Return money to a card presented now, with no earlier payment to
    /// refer to.
    UNLINKED_REFUND,
    /// Find out what became of a payment, by the app's own reference:
    /// [PaymentTerminal#lookup(String)].
    LOOKUP,
    /// Close the day's batch and report its totals:
    /// [PaymentTerminal#reconcile()].
    RECONCILIATION,
    /// Let the customer add a tip on the terminal:
    /// [TerminalPaymentRequest#setAskForTip(boolean)].
    TIPPING,
    /// Hand the customer cash on top of the purchase:
    /// [TerminalPaymentRequest#setCashbackAmount(long)].
    CASHBACK,
    /// Report the data a card receipt must print, through
    /// [TerminalResult#getReceipt()].
    RECEIPT_DATA
}
