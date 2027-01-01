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
package com.codename1.builders;

/**
 * Copies build hints an application names into its runtime properties.
 *
 * <p>An application lists hint names in {@code codename1.arg.appProperties}
 * (comma separated), and every listed hint the build sets becomes a
 * {@code Display.setProperty} line in the generated startup stub, so the
 * application reads it with {@code CN.getProperty(name, default)}. This is
 * how a value that differs per build -- an OAuth client id, a service url --
 * reaches the code without a builder knowing the application.</p>
 *
 * <p>Only names the application lists are copied, never every hint: the
 * build request also carries signing passwords and other secrets that must
 * not end up in a binary.</p>
 */
final class AppPropertyHints {

    static final String LIST = "appProperties";

    private AppPropertyHints() {
    }

    /**
     * The generated startup lines for every listed hint the build sets.
     *
     * @param request the build request
     * @return zero or more {@code setProperty} lines, each newline terminated
     * @throws IllegalArgumentException when a listed name is not a property name
     */
    static String stubProperties(BuildRequest request) {
        return stubProperties(request, true, true);
    }

    /**
     * The lines for the listed hints of either kind: the ones {@code Display.setProperty} can
     * take before {@code Display.init}, and the ones it hands to the platform at once, which
     * does not exist until then.
     *
     * @param request the build request
     * @param early include the names that can be set before the display is up
     * @param late include the names that cannot
     * @return zero or more {@code setProperty} lines, each newline terminated
     */
    static String stubProperties(BuildRequest request, boolean early, boolean late) {
        String list = request.getArg(LIST, "");
        StringBuilder out = new StringBuilder();
        if (list == null) {
            return "";
        }
        int start = 0;
        while (start <= list.length()) {
            int comma = list.indexOf(',', start);
            if (comma < 0) {
                comma = list.length();
            }
            String name = list.substring(start, comma).trim();
            start = comma + 1;
            if (name.length() == 0) {
                continue;
            }
            if (!isPropertyName(name)) {
                throw new IllegalArgumentException(LIST + " names \"" + name
                        + "\", which is not a property name (letters, digits, '.', '_' and '-').");
            }
            if (LIST.equals(name) || "modernDefaults".equals(name)) {     // Executor.modernDefaultsStubProperty has that one, as the lower case word it is compared with
                continue;
            }
            if (!(needsDisplay(name) ? late : early)) {
                continue;
            }
            String value = request.getArg(name, null);
            if (value == null || value.trim().length() == 0) {
                continue;
            }
            out.append("        Display.getInstance().setProperty(\"").append(opaque(name))
                    .append("\", \"").append(opaque(javaLiteral(value.trim()))).append("\");\n");
        }
        return out.toString();
    }

    /** Whether Display.setProperty passes the name straight to the platform. */
    private static boolean needsDisplay(String name) {
        return "AppArg".equals(name) || "blockCopyPaste".equals(name) || name.startsWith("platformHint.");
    }

    /**
     * The same literal with its dots and capitals as unicode escapes. Builders edit generated
     * sources as text -- the AndroidX migration renames classes, the Wear build looks for its
     * stub's name -- and a value that spells such a name has to come through as it was.
     */
    private static String opaque(String literal) {
        StringBuilder sb = new StringBuilder(literal.length() + 16);
        for (int i = 0; i < literal.length(); i++) {
            char c = literal.charAt(i);
            if (c == '.' || c >= 'A' && c <= 'Z') {
                sb.append('\\').append("u00").append(Integer.toHexString(c));
            } else {
                sb.append(c);
            }
        }
        return sb.toString();
    }

    static boolean isPropertyName(String name) {
        for (int i = 0; i < name.length(); i++) {
            char c = name.charAt(i);
            boolean ok = (c >= 'a' && c <= 'z') || (c >= 'A' && c <= 'Z') || (c >= '0' && c <= '9')
                    || c == '.' || c == '_' || c == '-';
            if (!ok) {
                return false;
            }
        }
        return name.length() > 0;
    }

    /**
     * The body of a Java string literal holding the value.
     *
     * <p>Backslash and quote are escaped, and anything outside printable
     * ASCII is written as a unicode escape: generated sources are compiled as
     * ASCII. A line break is written with its own escape, since either a raw one or
     * a unicode escape for it would end the literal. The backslash is
     * escaped first, so a value that itself contains a backslash-u sequence
     * stays text instead of becoming an escape.</p>
     *
     * @param value the hint value
     * @return the escaped text, without the surrounding quotes
     */
    static String javaLiteral(String value) {
        StringBuilder sb = new StringBuilder(value.length() + 8);
        for (int i = 0; i < value.length(); i++) {
            char c = value.charAt(i);
            if (c == '\\' || c == '"') {
                sb.append('\\').append(c);
            } else if (c == '\n') {
                // not a unicode escape: javac reads those before it reads the literal, so
                // one for a line break ends the line inside the quotes
                sb.append("\\n");
            } else if (c == '\r') {
                sb.append("\\r");
            } else if (c < ' ' || c > '~') {
                String hex = Integer.toHexString(c);
                sb.append('\\').append('u');
                for (int pad = hex.length(); pad < 4; pad++) {
                    sb.append('0');
                }
                sb.append(hex);
            } else {
                sb.append(c);
            }
        }
        return sb.toString();
    }
}
