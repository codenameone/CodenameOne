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
package com.codename1.components;

import com.codename1.ui.InputMask;
import com.codename1.ui.TextArea;
import com.codename1.ui.TextField;
import com.codename1.ui.events.DataChangedListener;

/// A text field for a payment card number. It groups the digits as the brand prints
/// them (4-6-5 for American Express, fours otherwise), detects the brand from the
/// leading digits and checks the number with the Luhn checksum.
///
/// ```java
/// CreditCardField card = new CreditCardField();
/// Button pay = new Button("Pay");
/// card.addDataChangedListener((type, index) -> pay.setEnabled(card.isValidNumber()));
/// ```
///
/// The field only formats and validates. It never stores or sends the number; hand
/// `getNumber()` to the payment provider's own API, preferably one that tokenizes it.
public class CreditCardField extends TextField {
    /// A brand the leading digits do not identify.
    public static final String UNKNOWN = "unknown";
    /// Visa.
    public static final String VISA = "visa";
    /// Mastercard.
    public static final String MASTERCARD = "mastercard";
    /// American Express.
    public static final String AMEX = "amex";
    /// Discover.
    public static final String DISCOVER = "discover";
    /// Diners Club.
    public static final String DINERS = "diners";
    /// JCB.
    public static final String JCB = "jcb";
    /// UnionPay.
    public static final String UNIONPAY = "unionpay";

    private static final InputMask FOURS = new InputMask("9999 9999 9999 9999 999");
    private static final InputMask AMEX_MASK = new InputMask("9999 999999 99999");
    private static final InputMask DINERS_MASK = new InputMask("9999 999999 9999");

    private String brand = UNKNOWN;

    /// A card number field.
    public CreditCardField() {
        setConstraint(TextArea.NUMERIC);
        setHint("Card number");
        setInputMask(FOURS);
        addDataChangedListener(new DataChangedListener() {
            @Override
            public void dataChanged(int type, int index) {
                updateBrand();
            }
        });
    }

    private void updateBrand() {
        String n = getNumber();
        brand = detectBrand(n);
        // only the 36 range keeps the 14 digit 4-6-4 card; the rest of Diners is 16 digits
        InputMask m = AMEX.equals(brand) ? AMEX_MASK
                : DINERS.equals(brand) && n.startsWith("36") ? DINERS_MASK : FOURS;
        if (m != getInputMask()) { //NOPMD CompareObjectsWithEquals
            setInputMask(m);
        }
    }

    /// The brand the number belongs to.
    ///
    /// #### Returns
    ///
    /// one of the brand constants, `#UNKNOWN` while the leading digits are not enough
    public String getBrand() {
        return brand;
    }

    /// The digits typed, without the grouping spaces.
    ///
    /// #### Returns
    ///
    /// the card number
    public String getNumber() {
        String t = getText();
        StringBuilder b = new StringBuilder(t.length());
        for (int i = 0; i < t.length(); i++) {
            char c = t.charAt(i);
            if (c >= '0' && c <= '9') {
                b.append(c);
            }
        }
        return b.toString();
    }

    /// Whether the number has a valid length for its brand and passes the Luhn check.
    ///
    /// #### Returns
    ///
    /// true for a number worth sending to the payment provider
    public boolean isValidNumber() {
        String n = getNumber();
        int len = n.length();
        boolean lengthOk;
        if (AMEX.equals(brand)) {
            lengthOk = len == 15;
        } else if (DINERS.equals(brand)) {
            lengthOk = len == 14 || len == 16;
        } else {
            lengthOk = len >= 13 && len <= 19;
        }
        return lengthOk && luhn(n);
    }

    /// The Luhn (mod 10) checksum card numbers carry in their last digit.
    ///
    /// #### Parameters
    ///
    /// - `digits`: the number, digits only
    ///
    /// #### Returns
    ///
    /// true when the checksum holds
    public static boolean luhn(String digits) {
        if (digits == null || digits.length() < 2) {
            return false;
        }
        int sum = 0;
        boolean dbl = false;
        for (int i = digits.length() - 1; i >= 0; i--) {
            int d = digits.charAt(i) - '0';
            if (d < 0 || d > 9) {
                return false;
            }
            if (dbl) {
                d *= 2;
                if (d > 9) {
                    d -= 9;
                }
            }
            sum += d;
            dbl = !dbl;
        }
        return sum % 10 == 0;
    }

    /// The brand the leading digits of a number belong to.
    ///
    /// #### Parameters
    ///
    /// - `digits`: the number or its first digits
    ///
    /// #### Returns
    ///
    /// one of the brand constants
    public static String detectBrand(String digits) {
        if (digits == null || digits.length() == 0) {
            return UNKNOWN;
        }
        if (digits.charAt(0) == '4') {
            return VISA;
        }
        int p2 = prefix(digits, 2);
        int p4 = prefix(digits, 4);
        int p6 = prefix(digits, 6);
        if (p2 == 34 || p2 == 37) {
            return AMEX;
        }
        if (p2 >= 51 && p2 <= 55 || p4 >= 2221 && p4 <= 2720) {
            return MASTERCARD;
        }
        if (p4 == 6011 || p2 == 65 || p6 >= 622126 && p6 <= 622925 || p4 >= 6440 && p4 <= 6499) {
            return DISCOVER;
        }
        if (p2 == 36 || p2 == 38 || p2 == 39 || p4 >= 3000 && p4 <= 3059) {
            return DINERS;
        }
        if (p4 >= 3528 && p4 <= 3589) {
            return JCB;
        }
        if (p2 == 62) {
            return UNIONPAY;
        }
        return UNKNOWN;
    }

    private static int prefix(String digits, int n) {
        if (digits.length() < n) {
            return -1;
        }
        int v = 0;
        for (int i = 0; i < n; i++) {
            v = v * 10 + (digits.charAt(i) - '0');
        }
        return v;
    }
}
