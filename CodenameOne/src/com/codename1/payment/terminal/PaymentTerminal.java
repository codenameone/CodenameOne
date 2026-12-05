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

import com.codename1.util.AsyncResource;

/// A card terminal: takes in-person payments and, where the terminal
/// supports it, everything a point of sale does around them -- refunds,
/// reversals, pre-authorizations and their capture, lookups after a lost
/// connection, and the end-of-day reconciliation.
///
/// Every operation answers the same way: a resource that completes on the
/// EDT with a [TerminalResult] once the terminal decided -- approved,
/// declined, canceled or failed. It completes with an error only when the
/// terminal could not be asked at all (no connection, a rejected
/// credential, a malformed answer), so a decline is never an exception.
/// One error is special: a [TerminalOutcomeUnknownException] means the
/// card may have been charged, and the app must look the payment up before
/// charging again.
///
/// Not every terminal can do everything. [#supports(TerminalOperation)]
/// says what this one can; an unsupported operation completes with an
/// [UnsupportedOperationException] without touching the card.
///
/// One operation runs at a time per terminal. Starting a second while one
/// is in progress completes it with an [IllegalStateException] and leaves
/// the first alone; [#cancel()] is the exception.
///
/// The implementations in this tree:
///
/// - `com.codename1.payment.terminal.tap.TapToPay` -- the phone itself reads
///   the card (Tap to Pay on iPhone and Android, over the Stripe Terminal SDK).
/// - `com.codename1.payment.terminal.stripe.StripeReaderTerminal` -- a Stripe
///   smart reader on the counter, driven over Stripe's API.
/// - `com.codename1.payment.terminal.adyen.AdyenCloudTerminal` and
///   `AdyenLocalTerminal` -- any Adyen terminal, through Adyen's cloud, or
///   directly over the shop's network.
/// - `com.codename1.payment.terminal.square.SquareTerminal` -- a Square
///   Terminal, through Square's API.
/// - `com.codename1.payment.terminal.zvt.ZvtTerminal` -- any terminal that
///   speaks ZVT, the German ECR standard, over a serial cable, USB or TCP.
/// - `com.codename1.payment.terminal.nexo.NexoTerminal` -- a terminal that
///   speaks the nexo Retailer protocol over the network.
/// - `com.codename1.payment.terminal.mdb.MdbCashlessTerminal` -- a cashless
///   payment module on a vending machine's MDB bus.
public abstract class PaymentTerminal {
    /// Whether this terminal can perform `operation`.
    ///
    /// #### Parameters
    ///
    /// - `operation`: the operation to ask about
    ///
    /// #### Returns
    ///
    /// true when [#collect(TerminalPaymentRequest)] or the matching method
    /// can carry it out
    public abstract boolean supports(TerminalOperation operation);

    /// Takes a payment: a sale, or a pre-authorization when the request
    /// says so.
    ///
    /// #### Parameters
    ///
    /// - `request`: what to charge
    ///
    /// #### Returns
    ///
    /// the outcome, delivered on the EDT
    public abstract AsyncResource<TerminalResult> collect(TerminalPaymentRequest request);

    /// Asks the terminal to abandon the operation in progress.
    ///
    /// Best effort: a card that was already read may still be approved, so
    /// the outcome is whatever the operation delivers, [TerminalResult.Status#CANCELED]
    /// when the cancel won. Does nothing when nothing is in progress.
    public abstract void cancel();

    /// Takes money a pre-authorization reserved. Needs
    /// [TerminalOperation#CAPTURE].
    ///
    /// #### Parameters
    ///
    /// - `transactionId`: the pre-authorization's [TerminalResult#getTransactionId()]
    ///
    /// - `amount`: the amount to take, in the minor unit; at most the
    ///   reserved amount on most acquirers
    ///
    /// - `currency`: the ISO 4217 code
    ///
    /// #### Returns
    ///
    /// the outcome, delivered on the EDT
    public AsyncResource<TerminalResult> capture(String transactionId, long amount, String currency) {
        return unsupported(TerminalOperation.CAPTURE);
    }

    /// Cancels a payment that has not settled yet, so it never reaches the
    /// customer's statement. Once settled, use
    /// [#refund(TerminalRefundRequest)]. Needs [TerminalOperation#REVERSAL].
    ///
    /// #### Parameters
    ///
    /// - `transactionId`: the payment's [TerminalResult#getTransactionId()]
    ///
    /// #### Returns
    ///
    /// the outcome, delivered on the EDT
    public AsyncResource<TerminalResult> reverse(String transactionId) {
        return unsupported(TerminalOperation.REVERSAL);
    }

    /// Returns money to a card. Needs [TerminalOperation#REFUND], or
    /// [TerminalOperation#UNLINKED_REFUND] when the request names no
    /// payment.
    ///
    /// #### Parameters
    ///
    /// - `request`: what to return, and to which payment
    ///
    /// #### Returns
    ///
    /// the outcome, delivered on the EDT
    public AsyncResource<TerminalResult> refund(TerminalRefundRequest request) {
        return unsupported(request != null && request.isUnlinked()
                ? TerminalOperation.UNLINKED_REFUND : TerminalOperation.REFUND);
    }

    /// Finds out what became of a payment -- the way to settle a
    /// [TerminalOutcomeUnknownException]. Needs [TerminalOperation#LOOKUP].
    ///
    /// #### Parameters
    ///
    /// - `reference`: the payment's [TerminalPaymentRequest#getReference()],
    ///   or its transaction ID where the terminal accepts one
    ///
    /// #### Returns
    ///
    /// the payment's result as the terminal or provider recorded it;
    /// completes with an error when it has no such payment
    public AsyncResource<TerminalResult> lookup(String reference) {
        return unsupported(TerminalOperation.LOOKUP);
    }

    /// Closes the day's batch and reports its totals. Needs
    /// [TerminalOperation#RECONCILIATION].
    ///
    /// #### Returns
    ///
    /// the report, delivered on the EDT
    public AsyncResource<TerminalReconciliation> reconcile() {
        AsyncResource<TerminalReconciliation> out = new AsyncResource<TerminalReconciliation>();
        out.error(new UnsupportedOperationException(
                "This terminal does not support " + TerminalOperation.RECONCILIATION));
        return out;
    }

    /// A resource that has already failed because this terminal cannot
    /// perform `operation`; for implementations.
    ///
    /// #### Parameters
    ///
    /// - `operation`: the operation refused
    ///
    /// #### Returns
    ///
    /// a failed resource
    protected static AsyncResource<TerminalResult> unsupported(TerminalOperation operation) {
        AsyncResource<TerminalResult> out = new AsyncResource<TerminalResult>();
        out.error(new UnsupportedOperationException("This terminal does not support " + operation));
        return out;
    }

    /// A resource that has already failed with `error`; for implementations.
    ///
    /// #### Parameters
    ///
    /// - `error`: why
    ///
    /// #### Returns
    ///
    /// a failed resource
    protected static AsyncResource<TerminalResult> failed(Throwable error) {
        AsyncResource<TerminalResult> out = new AsyncResource<TerminalResult>();
        out.error(error);
        return out;
    }

    /// Rejects a request that asks for an option this terminal lacks; for
    /// implementations.
    ///
    /// #### Parameters
    ///
    /// - `request`: the request about to be started
    ///
    /// #### Returns
    ///
    /// the operation the request needs and this terminal lacks, or null
    /// when it can run
    protected TerminalOperation missingCapability(TerminalPaymentRequest request) {
        if (!supports(TerminalOperation.SALE) && !request.isPreAuthorization()) {
            return TerminalOperation.SALE;
        }
        if (request.isPreAuthorization() && !supports(TerminalOperation.PRE_AUTHORIZATION)) {
            return TerminalOperation.PRE_AUTHORIZATION;
        }
        if (request.isAskForTip() && !supports(TerminalOperation.TIPPING)) {
            return TerminalOperation.TIPPING;
        }
        if (request.getCashbackAmount() > 0 && !supports(TerminalOperation.CASHBACK)) {
            return TerminalOperation.CASHBACK;
        }
        return null;
    }
}
