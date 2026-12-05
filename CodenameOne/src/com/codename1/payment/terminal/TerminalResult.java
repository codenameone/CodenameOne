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

/// The outcome of one operation on a [PaymentTerminal]: a sale, a
/// pre-authorization, a capture, a reversal, a refund or a lookup.
///
/// Only [Status#APPROVED] means money moved (or, for a pre-authorization,
/// was reserved). The transaction ID is the provider's own -- a Stripe
/// PaymentIntent ID, an Adyen PSP reference, a ZVT receipt number -- and is
/// what the app's server should look the payment up by before it fulfills
/// an order: a result on a device is a report, not proof.
///
/// When a terminal cannot tell whether the card was charged, the request
/// completes with a [TerminalOutcomeUnknownException] instead of a result,
/// so a FAILED result always means no money moved.
public final class TerminalResult {
    /// How an operation ended.
    public enum Status {
        /// The card was charged (or authorized, for a pre-authorization),
        /// or the refund, capture or reversal went through.
        APPROVED,
        /// The card or its issuer refused the payment.
        DECLINED,
        /// The customer or the app abandoned the operation.
        CANCELED,
        /// The terminal reported an error that is neither a decline nor a
        /// cancel, such as a timeout reading the card. No money moved.
        FAILED
    }

    private final Status status;
    private final String transactionId;
    private final String message;
    private final long approvedAmount;
    private final long tipAmount;
    private final String currency;
    private final String reference;
    private final CardReceipt receipt;

    /// #### Parameters
    ///
    /// - `status`: how the operation ended; never null
    ///
    /// - `transactionId`: the provider's ID for the payment, or null
    ///
    /// - `message`: the provider's explanation, or null
    public TerminalResult(Status status, String transactionId, String message) {
        this(new Builder(status).transactionId(transactionId).message(message));
    }

    private TerminalResult(Builder b) {
        if (b.status == null) {
            throw new IllegalArgumentException("status");
        }
        this.status = b.status;
        this.transactionId = b.transactionId;
        this.message = b.message;
        this.approvedAmount = b.approvedAmount;
        this.tipAmount = b.tipAmount;
        this.currency = b.currency;
        this.reference = b.reference;
        this.receipt = b.receipt;
    }

    /// How the operation ended.
    public Status getStatus() {
        return status;
    }

    /// True for [Status#APPROVED].
    public boolean isApproved() {
        return status == Status.APPROVED;
    }

    /// The provider's identifier for the payment, or null when the provider
    /// gave none. Pass it to capture, reverse or refund the payment later.
    public String getTransactionId() {
        return transactionId;
    }

    /// The provider's explanation (a decline code, an error message), or
    /// null.
    public String getMessage() {
        return message;
    }

    /// The amount the terminal reported approved, in the minor unit, tip
    /// and cashback included; -1 when it did not report one. Can be less
    /// than requested when the issuer approved part of it.
    public long getApprovedAmount() {
        return approvedAmount;
    }

    /// The tip included in [#getApprovedAmount()], in the minor unit; 0 for
    /// none.
    public long getTipAmount() {
        return tipAmount;
    }

    /// The ISO 4217 code of the amounts, or null when not reported.
    public String getCurrency() {
        return currency;
    }

    /// The app's reference for the operation, as the request carried it or
    /// a lookup found it; may be null.
    public String getReference() {
        return reference;
    }

    /// The data a card receipt must show, or null when the terminal
    /// reported none.
    public CardReceipt getReceipt() {
        return receipt;
    }

    @Override
    public String toString() {
        return "TerminalResult[" + status + ", " + transactionId + ", " + message + "]";
    }

    /// Assembles a [TerminalResult]; what each terminal implementation uses.
    public static final class Builder {
        private final Status status;
        private String transactionId;
        private String message;
        private long approvedAmount = -1;
        private long tipAmount;
        private String currency;
        private String reference;
        private CardReceipt receipt;

        /// #### Parameters
        ///
        /// - `status`: how the operation ended; never null
        public Builder(Status status) {
            if (status == null) {
                throw new IllegalArgumentException("status");
            }
            this.status = status;
        }

        /// Sets [TerminalResult#getTransactionId()].
        ///
        /// #### Returns
        ///
        /// this builder
        public Builder transactionId(String transactionId) {
            this.transactionId = transactionId;
            return this;
        }

        /// Sets [TerminalResult#getMessage()].
        ///
        /// #### Returns
        ///
        /// this builder
        public Builder message(String message) {
            this.message = message;
            return this;
        }

        /// Sets [TerminalResult#getApprovedAmount()] and
        /// [TerminalResult#getCurrency()].
        ///
        /// #### Returns
        ///
        /// this builder
        public Builder amount(long approvedAmount, String currency) {
            this.approvedAmount = approvedAmount;
            this.currency = currency;
            return this;
        }

        /// Sets [TerminalResult#getTipAmount()].
        ///
        /// #### Returns
        ///
        /// this builder
        public Builder tip(long tipAmount) {
            this.tipAmount = tipAmount;
            return this;
        }

        /// Sets [TerminalResult#getReference()].
        ///
        /// #### Returns
        ///
        /// this builder
        public Builder reference(String reference) {
            this.reference = reference;
            return this;
        }

        /// Sets [TerminalResult#getReceipt()].
        ///
        /// #### Returns
        ///
        /// this builder
        public Builder receipt(CardReceipt receipt) {
            this.receipt = receipt;
            return this;
        }

        /// The result.
        public TerminalResult build() {
            return new TerminalResult(this);
        }
    }
}
