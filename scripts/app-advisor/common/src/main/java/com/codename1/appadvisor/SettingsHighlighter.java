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
        int eq = startState == VALUE ? -1 : separator(line);
        if (comment) {
            tokens.add(new SyntaxToken(0, line.length(), SyntaxToken.COMMENT));
        } else if (startState == VALUE || eq >= 0) {
            if (eq > 0) {
                tokens.add(new SyntaxToken(0, eq, SyntaxToken.KEYWORD));
            }
            if (eq + 1 < line.length()) {
                tokens.add(new SyntaxToken(eq + 1, line.length() - eq - 1, SyntaxToken.STRING));
            }
        }
        int slashes = 0;
        while (slashes < line.length() && line.charAt(line.length() - 1 - slashes) == '\\') {
            slashes++;
        }
        return new SyntaxHighlightResult(tokens, !comment && slashes % 2 == 1 ? VALUE : 0);
    }

    private static int separator(String line) {
        for (int i = 0; i < line.length(); i++) {
            char c = line.charAt(i);
            if ((c == '=' || c == ':') && (i == 0 || line.charAt(i - 1) != '\\')) {
                return i;
            }
        }
        return -1;
    }
}
