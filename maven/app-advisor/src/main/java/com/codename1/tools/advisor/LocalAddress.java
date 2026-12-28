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
package com.codename1.tools.advisor;

import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/// The addresses on the developer's own machine, and which of them the application may not fetch.
///
/// A sign-in page returns to an address the application catches, which may be a local one. Whether
/// one is that is known only to who wrote the code, so this does not guess: a statement that speaks
/// of a sign-in before the address makes a note to look at, and every other one is a finding.
final class LocalAddress {
    /// The host, and not a longer name that starts with it.
    static final String REGEX = "(?i)(https?|wss?)://(localhost|127\\.0\\.0\\.1|10\\.0\\.2\\.2|0\\.0\\.0\\.0|\\[::1\\])(?![\\w-]|\\.\\w)";

    private static final Pattern ADDRESS = Pattern.compile(REGEX + "[^\"\\s?]*");
    /// A sign-in, or a comparison with the address.
    private static final Pattern SIGN_IN = Pattern.compile("(?i)(?<!follow|follow_)(redirect|callback)|oauth|return[_-]?ur[il]"
            + "|(startsWith|equals\\w*|indexOf|contains)\\s*\\(\\s*\"?$|[=!]=\\s*\"?$");
    private static final Pattern COMPARED = Pattern.compile("[^\"]*\"\\s*(\\.\\s*(equals|contentEquals)|[=!]=)");
    /// How far back is read: a line can be generated, and long.
    static final int WINDOW = 300;

    private LocalAddress() {
    }

    /// Another machine of the developer's network, which a phone at the desk reaches.
    static final String PRIVATE = "(192\\.168\\.|172\\.(1[6-9]|2\\d|3[01])\\.|10\\.(?!0\\.2\\.2\\b)\\d{1,3}\\.)"
            + "\\d{1,3}\\.\\d{1,3}";
    static final String NETWORK = "(?i)(https?|wss?)://" + PRIVATE;
    /// A text that is the host alone, whose scheme is added elsewhere.
    static final String HOST = "\"(localhost|127\\.0\\.0\\.1|10\\.0\\.2\\.2)(:\\d+)?\"";

    /// A blocker for a line with an address the application fetches, a note when each may be one a
    /// sign-in returns to.
    static Outcome of(Sources.Hit hit) {
        String line = hit.read;
        Matcher m = ADDRESS.matcher(line);
        while (m.find()) {
            // Its parameters are not its name: `/authorize?redirect_uri=` is fetched.
            String address = m.group().toLowerCase(Locale.ROOT);
            String rest = line.substring(m.end(), Math.min(line.length(), m.end() + WINDOW)) + ' ' + hit.after;
            if (!address.contains("redirect") && !address.contains("callback") && !COMPARED.matcher(rest).lookingAt()
                    && !SIGN_IN.matcher(statement(line.substring(Math.max(0, m.start() - WINDOW), m.start()), hit)).find()) {
                return Outcome.BLOCKER;
            }
        }
        return Outcome.NOTE;
    }

    /// What of the statement is before the address.
    private static String statement(String line, Sources.Hit hit) {
        String type = hit.path.substring(hit.path.lastIndexOf('.') + 1);
        int start = 0;
        for (int i = 0; i < line.length() - 1; i++) {
            char c = line.charAt(i);
            if (c == '"') {
                i = end(line, i, type);
            } else if (c == ';') {
                start = i + 1;
            }
        }
        String own = line.substring(start);
        // Of a line that starts with the address or goes on from the one above, the name is there.
        boolean starts = own.replace("\"", "").trim().isEmpty();
        if (start > 0) {
            return own;
        }
        return hit.head + ' ' + (starts || goesOn(own.trim()) || isOpen(hit.before, type) ? hit.before : "") + own;
    }

    /// Whether a line belongs to the statement above it.
    static boolean goesOn(String line) {
        return line.startsWith("get()") || !line.isEmpty() && "?:+,(.)]".indexOf(line.charAt(0)) >= 0;
    }

    /// Whether what follows `code` is still in its statement: in its brackets, or after an operator.
    static boolean isOpen(String code, String type) {
        String t = code.trim();
        int depth = 0;
        for (int i = 0; i < t.length(); i++) {
            char c = t.charAt(i);
            if (c == '"') {
                i = end(t, i, type);
            } else {
                depth += "([{".indexOf(c) >= 0 ? 1 : ")]}".indexOf(c) >= 0 ? -1 : 0;
            }
        }
        return depth > 0 || !t.isEmpty() && "=+?,.&|".indexOf(t.charAt(t.length() - 1)) >= 0;
    }

    /// Where the text that opens at `open` closes, or the end of the line. A backslash hides a quote but
    /// in C#'s `@"C:\"`, Dart's `r"C:\"` and between three quotes of Kotlin and C#, where it is a
    /// character like any other. Between three of Java, Python and Dart it hides one.
    private static int end(String line, int open, String type) {
        String quotes = line.startsWith("\"\"\"", open) ? "\"\"\"" : "\"";
        boolean cs = "cs".equals(type);
        char prefix = open > 0 ? line.charAt(open - 1) : ' ';
        boolean plain = quotes.length() > 1 && (cs || type.startsWith("kt"))
                || cs && (prefix == '@' || open > 1 && line.startsWith("@$", open - 2))
                || "dart".equals(type) && prefix == 'r' && (open < 2 || !Character.isJavaIdentifierPart(line.charAt(open - 2)));
        for (int i = open + quotes.length(); i < line.length(); i++) {
            if (line.charAt(i) == '\\' && !plain) {
                i++;
            } else if (line.startsWith(quotes, i)) {
                return i + quotes.length() - 1;
            }
        }
        return line.length();
    }
}
