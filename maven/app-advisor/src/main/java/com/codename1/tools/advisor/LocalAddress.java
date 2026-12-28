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

/// The addresses on the developer's own machine, and which of them the application fetches.
///
/// A sign-in page returns to an address the application catches: it may be a local one, and is
/// never fetched. What takes the address says so, `redirectUri = "http://localhost/"`. A word like
/// it elsewhere in the statement says nothing: `callback() { get("http://localhost/api"); }`.
final class LocalAddress {
    /// The host, and not a longer name that starts with it.
    static final String REGEX = "(?i)https?://(localhost|127\\.0\\.0\\.1|10\\.0\\.2\\.2|0\\.0\\.0\\.0)(?![\\w-]|\\.\\w)";

    private static final String WORD = "(?<!follow|follow_)(redirect|callback)";
    private static final String ATTRIBUTES = "(\\s+[\\w:.-]+\\s*=\\s*\"[^\"]*\")*";
    /// `redirectUri =`, `redirectUri: String =`, `setRedirectUri(`, `"redirect_uri":` and `["redirect"] =`.
    private static final String CODE = WORD + "\\w{0,20}\"?(\\[)?\\]?(\\s*:\\s*[\\w.<>\\[\\]]+\\??(?=\\s*=))?\\s*[=:(]=?\\s*";
    /// `put("redirect_uri", ` and `put(REDIRECT_URI, `. A callback alone is an argument of its own.
    private static final String ARGUMENT = "((?<!follow|follow_)redirect\\w{0,20}\"?|callback_?ur[il]\\w{0,10}\"?|callback\")\\s*,\\s*";
    /// `<string name="redirect_uri" translatable="false">`, `<add key="redirect" value=` and `<redirect-uri>`.
    private static final String MARKUP = WORD + "[\\w-]{0,20}\"" + ATTRIBUTES + "(\\s*>|\\s+[\\w:.-]+\\s*=)\\s*"
            + "|<[\\w:.-]{0,40}" + WORD + "[\\w-]{0,20}" + ATTRIBUTES + "\\s*>\\s*";
    /// What can stand between the two: a list with others before it, a URI made of it, or a condition.
    private static final String VALUE = "(((new\\s+[\\w.]+\\s*(\\[\\s*\\]\\s*)?[({]|[\\w.]{0,60}(parse|create|of|list|uri|url)\\s*\\(|[\\[{])"
            + "\\s*(\"[^\"]*\"\\s*,\\s*){0,8})"
            + "|[^\"?;{},]{0,80}\\?\\s*(\"[^\"]*\"\\s*:\\s*)?"
            + "|if\\s*\\([^\"{};]{0,80}\\)\\s*(\"[^\"]*\"\\s*else\\s*)?"
            + "|\"[^\"]*\"\\s*if\\s[^\"]{0,80}else\\s*){0,3}\"?$";
    private static final Pattern RETURNS = Pattern.compile("(?i)(" + CODE + '|' + ARGUMENT + '|' + MARKUP + ')' + VALUE);
    private static final Pattern ADDRESS = Pattern.compile(REGEX + "[^\"\\s?]*");
    /// How far back the name is looked for: a line can be generated, and long.
    private static final int WINDOW = 300;

    private LocalAddress() {
    }

    /// Whether a line, with its texts in double quotes, has one that the application fetches.
    static boolean isFetched(String line) {
        Matcher m = ADDRESS.matcher(line);
        while (m.find()) {
            // Its parameters are not its name: `/authorize?redirect_uri=` is fetched.
            String address = m.group().toLowerCase(Locale.ROOT);
            if (!address.contains("redirect") && !address.contains("callback")
                    && !RETURNS.matcher(line.substring(Math.max(0, m.start() - WINDOW), m.start())).find()) {
                return true;
            }
        }
        return false;
    }
}
