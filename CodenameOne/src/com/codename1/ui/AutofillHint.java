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
package com.codename1.ui;

/// What a text field holds, in the vocabulary password managers and the platform autofill services
/// match on.
///
/// A password manager offers a saved sign-in, an address book offers a street address, and the
/// keyboard offers a code that just arrived by message -- but only on a field that says what it is
/// for. A Codename One field is drawn by Codename One, so the platform cannot guess from the page
/// the way it does for a native form; the hint is the whole of what it knows. Set one on every
/// field of a sign-in, sign-up, address or payment form:
///
/// ```java
/// TextField user = new TextField();
/// user.setAutofillHint(AutofillHint.USERNAME);
/// TextField pass = new TextField();
/// pass.setConstraint(TextArea.PASSWORD);
/// pass.setAutofillHint(AutofillHint.NEW_PASSWORD);
/// ```
///
/// The values are the W3C `autocomplete` tokens, so the web port hands them to the browser as they
/// are; iOS maps them to `UITextContentType` and Android to its autofill hints. A field with no
/// hint of its own takes one from its constraint: `TextArea#USERNAME` is [#USERNAME],
/// `TextArea#PASSWORD` is [#CURRENT_PASSWORD], `TextArea#ONE_TIME_CODE` is [#ONE_TIME_CODE],
/// `TextArea#EMAILADDR` is [#EMAIL] and `TextArea#PHONENUMBER` is [#PHONE]. A field marked
/// `TextArea#SENSITIVE` takes [#OFF] instead, so a value it holds is never offered or saved.
///
/// Two fields of the same form are filled together: choosing a saved sign-in on the username
/// field fills the password field too. Call `Display#commitAutofill()` once the form has been
/// submitted successfully, so the platform can offer to save what was typed.
///
/// A passkey can be offered on the username field itself, beside saved passwords, with
/// [#withPasskeys(String)] and `com.codename1.io.webauthn.WebAuthnClient#getConditional`.
public final class AutofillHint {
    /// The field holds nothing the platform should fill or remember.
    public static final String OFF = "off";
    /// The account name of a sign-in, whether it is a user name, an email address or a phone number.
    public static final String USERNAME = "username";
    /// The existing password of a sign-in form.
    public static final String CURRENT_PASSWORD = "current-password";
    /// A password being chosen, on a sign-up or change-password form. Platforms that can, offer a
    /// strong generated password here and save it with the username of the same form.
    public static final String NEW_PASSWORD = "new-password";
    /// A one-time code the user received out of band, typically by SMS or email.
    public static final String ONE_TIME_CODE = "one-time-code";
    /// An email address.
    public static final String EMAIL = "email";
    /// A full telephone number.
    public static final String PHONE = "tel";
    /// A person's full name.
    public static final String NAME = "name";
    /// A person's given (first) name.
    public static final String GIVEN_NAME = "given-name";
    /// A person's middle name.
    public static final String MIDDLE_NAME = "additional-name";
    /// A person's family (last) name.
    public static final String FAMILY_NAME = "family-name";
    /// A company or organization name.
    public static final String ORGANIZATION = "organization";
    /// A full street address, possibly several lines.
    public static final String STREET_ADDRESS = "street-address";
    /// The first line of a street address.
    public static final String ADDRESS_LINE1 = "address-line1";
    /// The second line of a street address.
    public static final String ADDRESS_LINE2 = "address-line2";
    /// The city or town of an address.
    public static final String CITY = "address-level2";
    /// The state, province or region of an address.
    public static final String REGION = "address-level1";
    /// A postal or ZIP code.
    public static final String POSTAL_CODE = "postal-code";
    /// A country name.
    public static final String COUNTRY = "country-name";
    /// The name printed on a payment card.
    public static final String CREDIT_CARD_NAME = "cc-name";
    /// A payment card number.
    public static final String CREDIT_CARD_NUMBER = "cc-number";
    /// A payment card expiry date, month and year in one field.
    public static final String CREDIT_CARD_EXPIRY = "cc-exp";
    /// The month of a payment card's expiry date.
    public static final String CREDIT_CARD_EXPIRY_MONTH = "cc-exp-month";
    /// The year of a payment card's expiry date.
    public static final String CREDIT_CARD_EXPIRY_YEAR = "cc-exp-year";
    /// A payment card's security code (CVV, CVC).
    public static final String CREDIT_CARD_SECURITY_CODE = "cc-csc";
    /// A date of birth.
    public static final String BIRTHDAY = "bday";
    /// A web address.
    public static final String URL = "url";

    /// The token that asks for passkeys to be offered on a field, beside saved passwords.
    public static final String WEBAUTHN = "webauthn";

    private AutofillHint() {
    }

    /// The hint that also offers passkeys on the field: `withPasskeys(USERNAME)` is
    /// `"username webauthn"`, the W3C spelling. Passkeys appear there only while a
    /// `com.codename1.io.webauthn.WebAuthnClient#getConditional` request is pending.
    ///
    /// #### Parameters
    ///
    /// - `hint`: the field's hint, normally [#USERNAME]
    ///
    /// #### Returns
    ///
    /// the hint with the [#WEBAUTHN] token appended
    public static String withPasskeys(String hint) {
        if (hint == null || hint.length() == 0) {
            return USERNAME + " " + WEBAUTHN;
        }
        if (hasPasskeys(hint)) {
            return hint;
        }
        return hint + " " + WEBAUTHN;
    }

    /// True when the hint carries the [#WEBAUTHN] token.
    ///
    /// #### Parameters
    ///
    /// - `hint`: a hint, possibly null
    ///
    /// #### Returns
    ///
    /// true when passkeys should be offered on the field
    public static boolean hasPasskeys(String hint) {
        if (hint == null) {
            return false;
        }
        int start = 0;
        int len = hint.length();
        while (start < len) {
            while (start < len && hint.charAt(start) == ' ') {
                start++;
            }
            int end = start;
            while (end < len && hint.charAt(end) != ' ') {
                end++;
            }
            if (end > start && hint.regionMatches(true, start, WEBAUTHN, 0, WEBAUTHN.length())
                    && end - start == WEBAUTHN.length()) {
                return true;
            }
            start = end;
        }
        return false;
    }

    /// The hint without the [#WEBAUTHN] token, folded to lower case ASCII, or null when nothing
    /// remains. This is the token a port maps to its own vocabulary.
    ///
    /// #### Parameters
    ///
    /// - `hint`: a hint, possibly null
    ///
    /// #### Returns
    ///
    /// the field purpose token, or null
    public static String purpose(String hint) {
        if (hint == null) {
            return null;
        }
        StringBuilder out = new StringBuilder();
        int start = 0;
        int len = hint.length();
        while (start < len) {
            while (start < len && hint.charAt(start) == ' ') {
                start++;
            }
            int end = start;
            while (end < len && hint.charAt(end) != ' ') {
                end++;
            }
            if (end > start) {
                boolean webauthn = end - start == WEBAUTHN.length()
                        && hint.regionMatches(true, start, WEBAUTHN, 0, WEBAUTHN.length());
                if (!webauthn && out.length() == 0) {
                    for (int i = start; i < end; i++) {
                        char c = hint.charAt(i);
                        if (c >= 'A' && c <= 'Z') {
                            c = (char) (c + ('a' - 'A'));
                        }
                        out.append(c);
                    }
                }
            }
            start = end;
        }
        return out.length() == 0 ? null : out.toString();
    }

    /// The hint a field with these constraint bits takes when it has none of its own, or null when
    /// the constraint says nothing autofill can use.
    ///
    /// #### Parameters
    ///
    /// - `constraint`: `TextArea` constraint bits
    ///
    /// #### Returns
    ///
    /// the derived hint, or null
    public static String fromConstraint(int constraint) {
        if ((constraint & TextArea.ONE_TIME_CODE) != 0) {
            return ONE_TIME_CODE;
        }
        // Ahead of the password case on purpose: SENSITIVE asks that the value is never retained
        // for predictive or completing schemes, and a password hint is an invitation to offer
        // and to save one.
        if ((constraint & TextArea.SENSITIVE) != 0) {
            return OFF;
        }
        if ((constraint & TextArea.PASSWORD) != 0) {
            return CURRENT_PASSWORD;
        }
        if ((constraint & TextArea.USERNAME) != 0) {
            return USERNAME;
        }
        switch (constraint & 0xffff) {
            case TextArea.EMAILADDR:
                return EMAIL;
            case TextArea.PHONENUMBER:
                return PHONE;
            case TextArea.URL:
                return URL;
            default:
                return null;
        }
    }

    /// True for the purposes that belong to a sign-in: what a password manager pairs and saves.
    ///
    /// #### Parameters
    ///
    /// - `hint`: a hint, possibly null
    ///
    /// #### Returns
    ///
    /// true for a username, a password or a new password
    public static boolean isCredential(String hint) {
        String p = purpose(hint);
        return USERNAME.equals(p) || CURRENT_PASSWORD.equals(p) || NEW_PASSWORD.equals(p);
    }
}
