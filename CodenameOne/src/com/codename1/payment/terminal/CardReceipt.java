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

/// What a card receipt has to show, as the terminal reported it.
///
/// Card schemes require a printed or emailed receipt to carry the
/// application identifier, the application label, the masked card number,
/// how the card was read and the authorization code. Each getter answers
/// null when the terminal did not report that field.
///
/// Some terminals compose the whole receipt themselves; those lines are in
/// [#getMerchantReceipt()] and [#getCustomerReceipt()], ready to print as
/// they are. Print those when present -- they carry everything the
/// acquirer requires, including fields this class does not model.
public final class CardReceipt {
    /// How the card was read.
    public enum EntryMode {
        /// Tapped: a contactless card, phone or watch.
        CONTACTLESS,
        /// Inserted: the chip was read.
        CHIP,
        /// Swiped: the magnetic stripe was read.
        MAGSTRIPE,
        /// Typed in by hand.
        MANUAL,
        /// The terminal did not say, or said something else.
        UNKNOWN
    }

    /// How the cardholder proved they hold the card.
    public enum Verification {
        /// A PIN, checked online or by the chip.
        PIN,
        /// A signature, which the merchant must collect on the receipt.
        SIGNATURE,
        /// The device the customer tapped verified them (a phone's
        /// biometrics or passcode).
        CONSUMER_DEVICE,
        /// No verification: a low-value contactless payment.
        NONE,
        /// The terminal did not say.
        UNKNOWN
    }

    private String brand;
    private String maskedPan;
    private String applicationId;
    private String applicationLabel;
    private EntryMode entryMode = EntryMode.UNKNOWN;
    private Verification verification = Verification.UNKNOWN;
    private String authorizationCode;
    private String terminalId;
    private String merchantId;
    private String[] merchantReceipt;
    private String[] customerReceipt;

    /// The card brand as the terminal named it, such as `visa`.
    public String getBrand() {
        return brand;
    }

    /// Sets [#getBrand()].
    ///
    /// #### Returns
    ///
    /// this receipt
    public CardReceipt setBrand(String brand) {
        this.brand = brand;
        return this;
    }

    /// The card number with all but the last four digits hidden, as the
    /// terminal formatted it.
    public String getMaskedPan() {
        return maskedPan;
    }

    /// Sets [#getMaskedPan()].
    ///
    /// #### Returns
    ///
    /// this receipt
    public CardReceipt setMaskedPan(String maskedPan) {
        this.maskedPan = maskedPan;
        return this;
    }

    /// The EMV application identifier (AID), such as `A0000000031010`.
    public String getApplicationId() {
        return applicationId;
    }

    /// Sets [#getApplicationId()].
    ///
    /// #### Returns
    ///
    /// this receipt
    public CardReceipt setApplicationId(String applicationId) {
        this.applicationId = applicationId;
        return this;
    }

    /// The EMV application label, such as `VISA CREDIT`.
    public String getApplicationLabel() {
        return applicationLabel;
    }

    /// Sets [#getApplicationLabel()].
    ///
    /// #### Returns
    ///
    /// this receipt
    public CardReceipt setApplicationLabel(String applicationLabel) {
        this.applicationLabel = applicationLabel;
        return this;
    }

    /// How the card was read; never null.
    public EntryMode getEntryMode() {
        return entryMode;
    }

    /// Sets [#getEntryMode()].
    ///
    /// #### Returns
    ///
    /// this receipt
    public CardReceipt setEntryMode(EntryMode entryMode) {
        this.entryMode = entryMode == null ? EntryMode.UNKNOWN : entryMode;
        return this;
    }

    /// How the cardholder was verified; never null.
    public Verification getVerification() {
        return verification;
    }

    /// Sets [#getVerification()].
    ///
    /// #### Returns
    ///
    /// this receipt
    public CardReceipt setVerification(Verification verification) {
        this.verification = verification == null ? Verification.UNKNOWN : verification;
        return this;
    }

    /// The issuer's authorization code.
    public String getAuthorizationCode() {
        return authorizationCode;
    }

    /// Sets [#getAuthorizationCode()].
    ///
    /// #### Returns
    ///
    /// this receipt
    public CardReceipt setAuthorizationCode(String authorizationCode) {
        this.authorizationCode = authorizationCode;
        return this;
    }

    /// The terminal's ID at the acquirer (the TID).
    public String getTerminalId() {
        return terminalId;
    }

    /// Sets [#getTerminalId()].
    ///
    /// #### Returns
    ///
    /// this receipt
    public CardReceipt setTerminalId(String terminalId) {
        this.terminalId = terminalId;
        return this;
    }

    /// The merchant's ID at the acquirer (the MID).
    public String getMerchantId() {
        return merchantId;
    }

    /// Sets [#getMerchantId()].
    ///
    /// #### Returns
    ///
    /// this receipt
    public CardReceipt setMerchantId(String merchantId) {
        this.merchantId = merchantId;
        return this;
    }

    /// The merchant's copy of the receipt, line by line, as the terminal
    /// composed it; null when it composed none.
    public String[] getMerchantReceipt() {
        return copy(merchantReceipt);
    }

    /// Sets [#getMerchantReceipt()].
    ///
    /// #### Returns
    ///
    /// this receipt
    public CardReceipt setMerchantReceipt(String[] lines) {
        this.merchantReceipt = copy(lines);
        return this;
    }

    /// The customer's copy of the receipt, line by line, as the terminal
    /// composed it; null when it composed none.
    public String[] getCustomerReceipt() {
        return copy(customerReceipt);
    }

    /// Sets [#getCustomerReceipt()].
    ///
    /// #### Returns
    ///
    /// this receipt
    public CardReceipt setCustomerReceipt(String[] lines) {
        this.customerReceipt = copy(lines);
        return this;
    }

    private static String[] copy(String[] lines) {
        if (lines == null) {
            return null;
        }
        String[] out = new String[lines.length];
        System.arraycopy(lines, 0, out, 0, lines.length);
        return out;
    }
}
