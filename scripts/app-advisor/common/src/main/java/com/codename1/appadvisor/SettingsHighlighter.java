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
package com.codename1.appadvisor;

import com.codename1.ui.editor.SyntaxHighlightResult;
import com.codename1.ui.editor.SyntaxHighlighter;
import com.codename1.ui.editor.SyntaxToken;

import java.util.ArrayList;
import java.util.List;

/// Colours a properties file: comments, keys and values.
final class SettingsHighlighter implements SyntaxHighlighter {
    private static final int VALUE = 1;

    @Override
    public SyntaxHighlightResult tokenize(String line, int startState) {
        List<SyntaxToken> tokens = new ArrayList<SyntaxToken>();
        String t = line.trim();
        boolean comment = startState != VALUE && (t.startsWith("#") || t.startsWith("!"));
        int end = startState == VALUE ? -1 : separator(line);
        int value = startState == VALUE ? 0 : value(line, end);
        if (comment) {
            tokens.add(new SyntaxToken(0, line.length(), SyntaxToken.COMMENT));
        } else if (startState == VALUE || end >= 0) {
            if (end > 0) {
                tokens.add(new SyntaxToken(0, end, SyntaxToken.KEYWORD));
            }
            if (value < line.length()) {
                tokens.add(new SyntaxToken(value, line.length() - value, SyntaxToken.STRING));
            }
        }
        int slashes = 0;
        while (slashes < line.length() && line.charAt(line.length() - 1 - slashes) == '\\') {
            slashes++;
        }
        return new SyntaxHighlightResult(tokens, !comment && slashes % 2 == 1 ? VALUE : 0);
    }

    /// Where the key of a line ends: at the first `=`, `:` or space that is not escaped, or -1 without one.
    private static int separator(String line) {
        int i = 0;
        while (i < line.length() && isSpace(line.charAt(i))) {
            i++;
        }
        for (; i < line.length(); i++) {
            char c = line.charAt(i);
            if (c == '\\') {
                i++;
            } else if (c == '=' || c == ':' || isSpace(c)) {
                return i;
            }
        }
        return -1;
    }

    /// Where the value starts: after the spaces around one `=` or `:`, which spaces alone replace.
    private static int value(String line, int end) {
        int i = Math.max(0, end);
        boolean sign = false;
        while (i < line.length() && (isSpace(line.charAt(i)) || !sign && (line.charAt(i) == '=' || line.charAt(i) == ':'))) {
            sign |= !isSpace(line.charAt(i));
            i++;
        }
        return i;
    }

    private static boolean isSpace(char c) {
        return c == ' ' || c == '\t' || c == '\f';
    }
}
