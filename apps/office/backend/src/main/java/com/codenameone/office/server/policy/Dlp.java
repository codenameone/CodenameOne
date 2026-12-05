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
package com.codenameone.office.server.policy;

/// Finds sensitive data in text without regular expressions: payment card
/// numbers (13 to 19 digits, spaces or dashes between them, passing the Luhn
/// check), national-id style numbers (`ddd-dd-dddd`), and e-mail addresses or
/// phone numbers in bulk ([#BULK] or more of either).
public final class Dlp {
    /// How many addresses or phone numbers make a list worth stopping.
    public static final int BULK = 10;

    private Dlp() {
    }

    /// What `text` holds that the policy cares about, or null when nothing.
    public static String scan(String text) {
        if (text == null || text.isEmpty()) {
            return null;
        }
        int emails = 0;
        int phones = 0;
        int n = text.length();
        int i = 0;
        while (i < n) {
            char c = text.charAt(i);
            if (c == '@' && i > 0 && word(text.charAt(i - 1)) && i + 1 < n && word(text.charAt(i + 1))) {
                emails++;
                i++;
                continue;
            }
            if (!digit(c) || i > 0 && digit(text.charAt(i - 1))) {
                i++;
                continue;
            }
            // a run of digits with single spaces or dashes between groups
            StringBuilder digits = new StringBuilder();
            StringBuilder shape = new StringBuilder();
            int j = i;
            while (j < n) {
                char d = text.charAt(j);
                if (digit(d)) {
                    digits.append(d);
                    shape.append('d');
                    j++;
                } else if ((d == ' ' || d == '-') && j + 1 < n && digit(text.charAt(j + 1))
                        && j > i && digit(text.charAt(j - 1))) {
                    shape.append(d);
                    j++;
                } else {
                    break;
                }
            }
            int len = digits.length();
            if (len >= 13 && len <= 19 && luhn(digits)) {
                return "a payment card number";
            }
            if ("ddd-dd-dddd".equals(shape.toString())) {
                return "a national identity number";
            }
            if (len >= 10 && len <= 15) {
                phones++;
            }
            i = j;
        }
        if (emails >= BULK) {
            return emails + " e-mail addresses";
        }
        if (phones >= BULK) {
            return phones + " phone numbers";
        }
        return null;
    }

    /// Whether the digits pass the Luhn checksum card numbers carry.
    public static boolean luhn(CharSequence digits) {
        int sum = 0;
        boolean twice = false;
        for (int k = digits.length() - 1; k >= 0; k--) {
            int v = digits.charAt(k) - '0';
            if (twice) {
                v *= 2;
                if (v > 9) {
                    v -= 9;
                }
            }
            sum += v;
            twice = !twice;
        }
        return sum % 10 == 0;
    }

    /// Standard or URL-safe Base64 decoded as Latin-1 text; characters outside
    /// the alphabet are skipped, so a damaged value still yields what it can.
    public static String base64Text(String b64) {
        if (b64 == null) {
            return "";
        }
        StringBuilder out = new StringBuilder(b64.length() * 3 / 4);
        int bits = 0;
        int count = 0;
        for (int k = 0; k < b64.length(); k++) {
            int v = value(b64.charAt(k));
            if (v < 0) {
                continue;
            }
            bits = bits << 6 | v;
            count += 6;
            if (count >= 8) {
                count -= 8;
                out.append((char) (bits >> count & 0xff));
            }
        }
        return out.toString();
    }

    private static int value(char c) {
        if (c >= 'A' && c <= 'Z') {
            return c - 'A';
        }
        if (c >= 'a' && c <= 'z') {
            return c - 'a' + 26;
        }
        if (c >= '0' && c <= '9') {
            return c - '0' + 52;
        }
        if (c == '+' || c == '-') {
            return 62;
        }
        if (c == '/' || c == '_') {
            return 63;
        }
        return -1;
    }

    private static boolean digit(char c) {
        return c >= '0' && c <= '9';
    }

    private static boolean word(char c) {
        return digit(c) || c >= 'a' && c <= 'z' || c >= 'A' && c <= 'Z' || c == '.' || c == '_' || c == '-';
    }
}
