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

import com.codename1.io.JSONParser;
import com.codename1.security.SecureRandom;
import java.io.IOException;
import java.util.Map;

/// Helpers shared by the [PaymentTerminal] implementations: reading the
/// loosely typed maps [JSONParser] returns, request keys, and converting
/// amounts between minor units and the decimal text many provider APIs use.
///
/// Request bodies are written with `com.codename1.io.JSONWriter`; this class
/// only covers what core has no equivalent for. A custom provider can use it
/// the same way the bundled ones do.
public final class ProviderSupport {
    private static int keyCounter;

    private ProviderSupport() {
    }

    /// Parses a JSON object.
    ///
    /// #### Parameters
    ///
    /// - `text`: the JSON text, possibly null or empty
    ///
    /// #### Returns
    ///
    /// the parsed object, or null when the text is empty or unreadable
    public static Map<String, Object> parseJson(String text) {
        if (text == null || text.length() == 0) {
            return null;
        }
        try {
            return JSONParser.parseJSON(text);
        } catch (IOException e) {
            return null;
        }
    }

    /// The value as a map, when it is one.
    ///
    /// #### Parameters
    ///
    /// - `o`: a value read from a parsed JSON tree
    ///
    /// #### Returns
    ///
    /// the map, or null for any other value
    @SuppressWarnings("unchecked")
    public static Map<String, Object> map(Object o) {
        return o instanceof Map ? (Map<String, Object>) o : null;
    }

    /// The value as a string, when it is one.
    ///
    /// #### Parameters
    ///
    /// - `o`: a value read from a parsed JSON tree
    ///
    /// #### Returns
    ///
    /// the string, or null for any other value
    public static String string(Object o) {
        return o instanceof String ? (String) o : null;
    }

    /// The value as a whole number. Numbers parse as doubles, and some APIs
    /// send integral fields as digit strings, so both are accepted.
    ///
    /// #### Parameters
    ///
    /// - `o`: a value read from a parsed JSON tree
    ///
    /// #### Returns
    ///
    /// the number, or -1 when the value is absent or not a whole number
    public static long number(Object o) {
        if (o instanceof Number) {
            return ((Number) o).longValue();
        }
        if (!(o instanceof String)) {
            return -1;
        }
        String s = (String) o;
        if (s.length() == 0 || s.length() > 18) {
            return -1;
        }
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            if (c < '0' || c > '9') {
                return -1;
            }
        }
        return Long.parseLong(s);
    }

    /// Folds ASCII letters to upper case. `toUpperCase()` is locale
    /// sensitive, and a Turkish device would turn the i of a currency code
    /// into a dotted capital.
    ///
    /// #### Parameters
    ///
    /// - `s`: the text, possibly null
    ///
    /// #### Returns
    ///
    /// the folded text, or null for null
    public static String asciiUpper(String s) {
        if (s == null) {
            return null;
        }
        StringBuilder b = new StringBuilder(s.length());
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            b.append(c >= 'a' && c <= 'z' ? (char) (c - ('a' - 'A')) : c);
        }
        return b.toString();
    }

    /// A key unique to one request, for idempotency headers and client
    /// references: the clock, a counter and a secure random part, so two tills
    /// started in the same millisecond still differ.
    ///
    /// #### Returns
    ///
    /// a new key of letters, digits and dashes, at most 32 characters
    public static String idempotencyKey() {
        keyCounter++;
        String k = Long.toString(System.currentTimeMillis(), 36) + "-" + keyCounter + "-"
                + Long.toString(SecureRandom.longBelow(Long.MAX_VALUE), 36);
        return k.length() > 32 ? k.substring(0, 32) : k;
    }

    /// The ISO 4217 minor-unit exponent of a currency: 0 for JPY, 3 for
    /// KWD, 2 for most others.
    ///
    /// #### Parameters
    ///
    /// - `currency`: an ISO 4217 code in any case
    ///
    /// #### Returns
    ///
    /// the number of decimal places
    public static int currencyExponent(String currency) {
        String c = "," + asciiUpper(currency) + ",";
        if (",BIF,CLP,DJF,GNF,ISK,JPY,KMF,KRW,PYG,RWF,UGX,UYI,VND,VUV,XAF,XOF,XPF,".indexOf(c) >= 0) {
            return 0;
        }
        if (",BHD,IQD,JOD,KWD,LYD,OMR,TND,".indexOf(c) >= 0) {
            return 3;
        }
        return 2;
    }

    /// Formats minor units as decimal text, such as 1050 USD as `10.50`.
    ///
    /// #### Parameters
    ///
    /// - `minor`: the amount in minor units
    ///
    /// - `currency`: the ISO 4217 code
    ///
    /// #### Returns
    ///
    /// the decimal text
    public static String toDecimal(long minor, String currency) {
        int exponent = currencyExponent(currency);
        if (exponent == 0) {
            return Long.toString(minor);
        }
        long div = exponent == 3 ? 1000L : 100L;
        long abs = Math.abs(minor);
        StringBuilder frac = new StringBuilder(Long.toString(abs % div));
        while (frac.length() < exponent) {
            frac.insert(0, '0');
        }
        return (minor < 0 ? "-" : "") + abs / div + "." + frac;
    }

    /// Parses decimal text to minor units, such as `10.5` USD as 1050.
    ///
    /// #### Parameters
    ///
    /// - `value`: the decimal text
    ///
    /// - `currency`: the ISO 4217 code
    ///
    /// #### Returns
    ///
    /// the amount in minor units, or -1 when unreadable or more precise than
    /// the currency allows
    public static long fromDecimal(String value, String currency) {
        if (value == null || value.length() == 0) {
            return -1;
        }
        int d = currencyExponent(currency);
        int dot = value.indexOf('.');
        String whole = dot < 0 ? value : value.substring(0, dot);
        StringBuilder frac = new StringBuilder(dot < 0 ? "" : value.substring(dot + 1));
        while (frac.length() < d) {
            frac.append('0');
        }
        if (frac.length() > d) {
            return -1;
        }
        try {
            return Long.parseLong(whole + frac);
        } catch (NumberFormatException e) {
            return -1;
        }
    }

    /// Converts a decimal amount a parsed JSON tree carries as a number to
    /// minor units, rounding to the nearest unit.
    ///
    /// #### Parameters
    ///
    /// - `amount`: the amount as parsed
    ///
    /// - `currency`: the ISO 4217 code
    ///
    /// #### Returns
    ///
    /// the amount in minor units, or -1 when absent or not a number
    public static long minorUnits(Object amount, String currency) {
        if (!(amount instanceof Number) || currency == null) {
            return -1;
        }
        int exponent = currencyExponent(currency);
        double scale = exponent == 0 ? 1 : exponent == 3 ? 1000 : 100;
        return (long) Math.floor(((Number) amount).doubleValue() * scale + 0.5);
    }
}
