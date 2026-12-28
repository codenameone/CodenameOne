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
    static final String REGEX = "(?i)https?://(localhost|127\\.0\\.0\\.1|10\\.0\\.2\\.2|0\\.0\\.0\\.0)(?![\\w-]|\\.\\w)";

    private static final Pattern ADDRESS = Pattern.compile(REGEX + "[^\"\\s?]*");
    /// A sign-in, or a comparison with the address.
    private static final Pattern SIGN_IN = Pattern.compile("(?i)(?<!follow|follow_)(redirect|callback)|oauth|return[_-]?ur[il]"
            + "|(startsWith|equals\\w*|indexOf|contains)\\s*\\(\\s*\"?$");
    /// How far back is read: a line can be generated, and long.
    private static final int WINDOW = 300;

    private LocalAddress() {
    }

    /// A blocker for a line with an address the application fetches, a note when each may be one a
    /// sign-in returns to. `before` is the line above, which a formatter can leave the name on.
    static Outcome of(String line, String before) {
        Matcher m = ADDRESS.matcher(line);
        while (m.find()) {
            // Its parameters are not its name: `/authorize?redirect_uri=` is fetched.
            String address = m.group().toLowerCase(Locale.ROOT);
            if (!address.contains("redirect") && !address.contains("callback")
                    && !SIGN_IN.matcher(statement(line.substring(Math.max(0, m.start() - WINDOW), m.start()), before)).find()) {
                return Outcome.BLOCKER;
            }
        }
        return Outcome.NOTE;
    }

    /// What of the statement is before the address.
    private static String statement(String line, String before) {
        boolean text = false;
        int start = 0;
        for (int i = 0; i < line.length() - 1; i++) {
            char c = line.charAt(i);
            if (c == '"') {
                text = !text;
            } else if (c == ';' && !text) {
                start = i + 1;
            }
        }
        String own = line.substring(start);
        String above = before.trim();
        return start == 0 && own.replace("\"", "").trim().isEmpty() && !above.endsWith(";") && !above.endsWith("}")
                ? above.substring(Math.max(0, above.length() - WINDOW)) + ' ' + own : own;
    }
}
