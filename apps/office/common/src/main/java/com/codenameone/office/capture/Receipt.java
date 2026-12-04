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
package com.codenameone.office.capture;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/// The three things an expense row needs from a photographed receipt: when, where,
/// and how much. Read from the receipt's lines by fixed rules, never guessed by a model.
public final class Receipt {
    private static final String[] MONTHS = {"jan", "feb", "mar", "apr", "may", "jun", "jul", "aug", "sep", "oct",
        "nov", "dec"};
    private static final String[] NOT_MERCHANT = {"receipt", "welcome", "invoice", "tax invoice", "customer copy",
        "thank you", "sales receipt"};
    private static final String[] TOTAL_WORDS = {"grand total", "amount due", "balance due", "total due",
        "total amount", "amount paid", "total"};

    private static final String[][] ROLES = {
        {"date", "when", "day"},
        {"merchant", "vendor", "payee", "store", "shop", "description", "where"},
        {"total", "amount", "cost", "price", "sum"},
    };

    private final String date;
    private final String merchant;
    private final String total;

    private Receipt(String date, String merchant, String total) {
        this.date = date;
        this.merchant = merchant;
        this.total = total;
    }

    /// Reads a receipt's lines, top to bottom.
    ///
    /// #### Parameters
    ///
    /// - `lines`: the lines, as [PageLayout#lineTexts] gives them
    ///
    /// #### Returns
    ///
    /// what was found; a part not found is null
    public static Receipt parse(List<String> lines) {
        String date = null;
        String merchant = null;
        String total = null;
        int totalRank = Integer.MAX_VALUE;
        String largest = null;
        double largestValue = -1;
        for (String line : lines) {
            String folded = fold(line);
            if (date == null) {
                date = date(folded);
            }
            String amount = lastAmount(line);
            if (merchant == null && amount == null && date(folded) == null && letters(line) >= 2
                    && !starts(folded, NOT_MERCHANT)) {
                merchant = line.trim();
            }
            if (amount == null) {
                continue;
            }
            double v = value(amount);
            if (v > largestValue) {
                largestValue = v;
                largest = amount;
            }
            if (folded.indexOf("subtotal") >= 0 || folded.indexOf("sub total") >= 0) {
                continue;
            }
            for (int i = 0; i < TOTAL_WORDS.length && i < totalRank; i++) {
                if (folded.indexOf(TOTAL_WORDS[i]) >= 0) {
                    total = amount;
                    totalRank = i;
                    break;
                }
            }
        }
        return new Receipt(date, merchant, total != null ? total : largest);
    }

    /// The date as `yyyy-mm-dd`. Day and month written as numbers are read month
    /// first unless the first is over 12.
    ///
    /// #### Returns
    ///
    /// the date, or null
    public String getDate() {
        return date;
    }

    /// The merchant: the first line with words that is not a date, an amount or a
    /// heading such as "Receipt".
    ///
    /// #### Returns
    ///
    /// the merchant, or null
    public String getMerchant() {
        return merchant;
    }

    /// The total with a dot for the decimal point: the amount on the line naming the
    /// total (never the subtotal), else the largest amount on the receipt.
    ///
    /// #### Returns
    ///
    /// the total, or null
    public String getTotal() {
        return total;
    }

    /// The row to append to an expense table, by matching its column names: a column
    /// whose name holds "date" gets the date, "merchant", "vendor", "payee", "store" or
    /// "description" the merchant, and "total", "amount", "cost" or "price" the total
    /// as a number.
    ///
    /// #### Parameters
    ///
    /// - `columns`: the table's column names
    ///
    /// #### Returns
    ///
    /// column name to value, only for the columns matched
    public Map<String, Object> toRow(List<String> columns) {
        Map<String, Object> row = new LinkedHashMap<String, Object>();
        Object[] values = {date, merchant, total == null ? null : Double.valueOf(value(total))};
        for (int r = 0; r < ROLES.length; r++) {
            if (values[r] == null) {
                continue;
            }
            for (String c : columns) {
                if (!row.containsKey(c) && containsAny(fold(c), ROLES[r])) {
                    row.put(c, values[r]);
                    break;
                }
            }
        }
        return row;
    }

    private static boolean containsAny(String s, String[] words) {
        for (String w : words) {
            if (s.indexOf(w) >= 0) {
                return true;
            }
        }
        return false;
    }

    private static boolean starts(String s, String[] words) {
        for (String w : words) {
            if (s.startsWith(w)) {
                return true;
            }
        }
        return false;
    }

    static String fold(String s) {
        StringBuilder b = new StringBuilder(s.length());
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            b.append(c >= 'A' && c <= 'Z' ? (char) (c + 32) : c);
        }
        return b.toString().trim();
    }

    private static int letters(String s) {
        int n = 0;
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            if (c >= 'a' && c <= 'z' || c >= 'A' && c <= 'Z') {
                n++;
            }
        }
        return n;
    }

    /// The last money amount on a line: digits with two decimals after a dot or a
    /// comma, optional thousands separators and currency sign; normalized to a dot.
    static String lastAmount(String line) {
        String found = null;
        int i = 0;
        while (i < line.length()) {
            if (!digit(line.charAt(i)) || i > 0 && (digit(line.charAt(i - 1)) || line.charAt(i - 1) == '/')) {
                i++;
                continue;
            }
            StringBuilder whole = new StringBuilder();
            int j = i;
            while (j < line.length() && (digit(line.charAt(j))
                    || sep(line.charAt(j)) && j + 1 < line.length() && digit(line.charAt(j + 1)))) {
                whole.append(line.charAt(j));
                j++;
            }
            String a = amount(whole.toString());
            boolean dateLike = j < line.length() && (line.charAt(j) == '/' || line.charAt(j) == '-');
            if (a != null && !dateLike) {
                found = a;
            }
            i = j;
        }
        return found;
    }

    private static String amount(String s) {
        int n = s.length();
        if (n < 4 || !sep(s.charAt(n - 3)) || !digit(s.charAt(n - 1)) || !digit(s.charAt(n - 2))) {
            return null;
        }
        StringBuilder b = new StringBuilder();
        for (int i = 0; i < n - 3; i++) {
            char c = s.charAt(i);
            if (digit(c)) {
                b.append(c);
            } else if (n - 3 - i != 4 && (n - 3 - i) % 4 != 0) {
                // a separator not three digits from the next one is not a thousands mark
                return null;
            }
        }
        if (b.length() == 0) {
            return null;
        }
        return b.append('.').append(s.charAt(n - 2)).append(s.charAt(n - 1)).toString();
    }

    private static double value(String amount) {
        // an amount always has two decimals: count cents, divide once, so 8.37 stays 8.37
        long cents = 0;
        for (int i = 0; i < amount.length(); i++) {
            char c = amount.charAt(i);
            if (c != '.') {
                cents = cents * 10 + (c - '0');
            }
        }
        return cents / 100.0;
    }

    private static boolean digit(char c) {
        return c >= '0' && c <= '9';
    }

    private static boolean sep(char c) {
        return c == '.' || c == ',';
    }

    /// A date anywhere in a folded line: 2026-03-14, 14/03/2026, 3/14/26, 14.03.2026,
    /// 14 Mar 2026, Mar 14, 2026.
    static String date(String s) {
        List<int[]> nums = new java.util.ArrayList<int[]>();
        int i = 0;
        while (i < s.length()) {
            char c = s.charAt(i);
            if (digit(c)) {
                int v = 0;
                int start = i;
                while (i < s.length() && digit(s.charAt(i))) {
                    v = v * 10 + (s.charAt(i) - '0');
                    i++;
                }
                char after = i < s.length() ? s.charAt(i) : ' ';
                nums.add(new int[] {v, i - start, after, start});
            } else if (c >= 'a' && c <= 'z') {
                int start = i;
                while (i < s.length() && s.charAt(i) >= 'a' && s.charAt(i) <= 'z') {
                    i++;
                }
                String w = s.substring(start, i);
                for (int m = 0; m < MONTHS.length; m++) {
                    if (w.length() >= 3 && w.startsWith(MONTHS[m])) {
                        nums.add(new int[] {m + 1, -1, ' ', start});
                    }
                }
            } else {
                i++;
            }
        }
        for (int k = 0; k + 2 < nums.size(); k++) {
            int[] a = nums.get(k);
            int[] b = nums.get(k + 1);
            int[] c = nums.get(k + 2);
            String d;
            if (a[1] == 4 && sepDate(a[2]) && b[1] > 0 && c[1] > 0) {
                d = iso(a[0], b[0], c[0]);
            } else if (a[1] > 0 && a[1] <= 2 && sepDate(a[2]) && b[1] > 0 && b[1] <= 2 && sepDate(b[2])
                    && (c[1] == 2 || c[1] == 4)) {
                boolean dayFirst = a[0] > 12 || a[2] == '.';
                d = dayFirst ? iso(c[0], b[0], a[0]) : iso(c[0], a[0], b[0]);
            } else if (b[1] == -1 && a[1] > 0 && a[1] <= 2 && (c[1] == 4)) {
                d = iso(c[0], b[0], a[0]);
            } else if (a[1] == -1 && b[1] > 0 && b[1] <= 2 && c[1] == 4) {
                d = iso(c[0], a[0], b[0]);
            } else {
                d = null;
            }
            if (d != null) {
                return d;
            }
        }
        return null;
    }

    private static boolean sepDate(int c) {
        return c == '/' || c == '-' || c == '.';
    }

    private static String iso(int y, int m, int d) {
        int year = y < 100 ? 2000 + y : y;
        if (m < 1 || m > 12 || d < 1 || d > 31 || year < 1900 || year > 2199) {
            return null;
        }
        return year + "-" + (m < 10 ? "0" : "") + m + "-" + (d < 10 ? "0" : "") + d;
    }
}
