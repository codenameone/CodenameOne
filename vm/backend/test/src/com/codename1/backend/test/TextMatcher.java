/*
 * Copyright (c) 2012, Codename One and/or its affiliates. All rights reserved.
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
package com.codename1.backend.test;

/// A test on text, what Spring's MockMvc matchers take as a Hamcrest
/// `Matcher<String>`: the response body, a header or a JSON value need only
/// contain something, not equal it.
///
/// ```java
/// import static com.codename1.backend.test.TextMatcher.*;
///
/// mvc.perform(get("/"))
///         .andExpect(content().string(containsString("Welcome")))
///         .andExpect(header().string("Location", startsWith("/login")))
///         .andExpect(jsonPath("$.message", containsString("expired")))
///         .andExpect(content().string(allOf(containsString("form"), not(containsString("action=")))));
/// ```
///
/// The names are Hamcrest's, so a test ported from Spring changes only its
/// import.
public abstract class TextMatcher {
    /// Whether `text` matches; `text` may be null, which only [#nullValue]
    /// and a negation match.
    public abstract boolean matches(String text);

    /// What the matcher expects, for the failure message.
    @Override
    public abstract String toString();

    /// Contains `part`.
    public static TextMatcher containsString(final String part) {
        return new TextMatcher() {
            @Override
            public boolean matches(String text) {
                return text != null && text.indexOf(part) >= 0;
            }

            @Override
            public String toString() {
                return "a string containing \"" + part + "\"";
            }
        };
    }

    /// Starts with `prefix`.
    public static TextMatcher startsWith(final String prefix) {
        return new TextMatcher() {
            @Override
            public boolean matches(String text) {
                return text != null && text.startsWith(prefix);
            }

            @Override
            public String toString() {
                return "a string starting with \"" + prefix + "\"";
            }
        };
    }

    /// Ends with `suffix`.
    public static TextMatcher endsWith(final String suffix) {
        return new TextMatcher() {
            @Override
            public boolean matches(String text) {
                return text != null && text.endsWith(suffix);
            }

            @Override
            public String toString() {
                return "a string ending with \"" + suffix + "\"";
            }
        };
    }

    /// Exactly `expected`.
    public static TextMatcher equalTo(final String expected) {
        return new TextMatcher() {
            @Override
            public boolean matches(String text) {
                return expected == null ? text == null : expected.equals(text);
            }

            @Override
            public String toString() {
                return expected == null ? "null" : "\"" + expected + "\"";
            }
        };
    }

    /// No value at all.
    public static TextMatcher nullValue() {
        return equalTo(null);
    }

    /// Does not match `matcher`.
    public static TextMatcher not(final TextMatcher matcher) {
        return new TextMatcher() {
            @Override
            public boolean matches(String text) {
                return !matcher.matches(text);
            }

            @Override
            public String toString() {
                return "not " + matcher;
            }
        };
    }

    /// Matches every one of `matchers`.
    public static TextMatcher allOf(final TextMatcher... matchers) {
        return new TextMatcher() {
            @Override
            public boolean matches(String text) {
                for (TextMatcher m : matchers) {
                    if (!m.matches(text)) {
                        return false;
                    }
                }
                return true;
            }

            @Override
            public String toString() {
                return join(" and ", matchers);
            }
        };
    }

    /// Matches at least one of `matchers`.
    public static TextMatcher anyOf(final TextMatcher... matchers) {
        return new TextMatcher() {
            @Override
            public boolean matches(String text) {
                for (TextMatcher m : matchers) {
                    if (m.matches(text)) {
                        return true;
                    }
                }
                return false;
            }

            @Override
            public String toString() {
                return join(" or ", matchers);
            }
        };
    }

    private static String join(String separator, TextMatcher[] matchers) {
        StringBuilder b = new StringBuilder("(");
        for (int i = 0; i < matchers.length; i++) {
            if (i > 0) {
                b.append(separator);
            }
            b.append(matchers[i]);
        }
        return b.append(')').toString();
    }

    /// The assertion every overload makes.
    static void check(String what, TextMatcher matcher, String actual) {
        Matchers.check(matcher.matches(actual), what + ": expected " + matcher + " but was "
                + (actual == null ? "null" : "\"" + actual + "\""));
    }
}
