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
package com.codename1.mail.store;

import com.codename1.mail.MailException;

import java.util.ArrayList;
import java.util.List;

/// Splits an IMAP response into its values (RFC 3501 section 9): an atom or a
/// number is a `String`, a quoted string is a `String`, `NIL` is null, a
/// parenthesized list is a `List`, and a literal is the `byte[]` that was read
/// for it, taken in order from the literals the line carried.
///
/// An atom may hold a bracketed section with spaces and parentheses inside it,
/// as `BODY[HEADER.FIELDS (FROM TO)]` does; that is one value.
@com.codename1.impl.SharedWithBackend
final class ImapTokens {
    private static final int MAX_DEPTH = 64;
    private int depth;

    private final String line;
    private final List<byte[]> literals;
    private int pos;
    private int literal;

    private ImapTokens(String line, List<byte[]> literals) {
        this.line = line;
        this.literals = literals;
    }

    /// The values of `line` from `from` to its end.
    static List<Object> parse(String line, int from, List<byte[]> literals)
            throws MailException {
        ImapTokens t = new ImapTokens(line, literals);
        t.pos = from;
        List<Object> out = new ArrayList<Object>();
        t.values(out, false);
        return out;
    }

    private void values(List<Object> out, boolean inList) throws MailException {
        while (true) {
            while (pos < line.length() && line.charAt(pos) == ' ') {
                pos++;
            }
            if (pos >= line.length()) {
                if (inList) {
                    throw new MailException("Unbalanced parentheses from the mail server");
                }
                return;
            }
            char c = line.charAt(pos);
            if (c == ')') {
                if (!inList) {
                    throw new MailException("Unbalanced parentheses from the mail server");
                }
                pos++;
                return;
            }
            if (c == '(') {
                // Real responses nest a handful of levels; a hostile server
                // nesting thousands would overflow the stack.
                depth++;
                if (depth > MAX_DEPTH) {
                    throw new MailException("The mail server nested a reply too deeply");
                }
                pos++;
                List<Object> inner = new ArrayList<Object>();
                values(inner, true);
                depth--;
                out.add(inner);
            } else if (c == '"') {
                out.add(quoted());
            } else if (c == '{') {
                out.add(literal());
            } else {
                String a = atom();
                out.add("NIL".equalsIgnoreCase(a) ? null : a);
            }
        }
    }

    private String quoted() throws MailException {
        StringBuilder sb = new StringBuilder();
        pos++;
        while (pos < line.length()) {
            char c = line.charAt(pos++);
            if (c == '"') {
                return sb.toString();
            }
            if (c == '\\' && pos < line.length()) {
                c = line.charAt(pos++);
            }
            sb.append(c);
        }
        throw new MailException("Unterminated string from the mail server");
    }

    private byte[] literal() throws MailException {
        int close = line.indexOf('}', pos);
        if (close < 0) {
            throw new MailException("Malformed literal from the mail server");
        }
        pos = close + 1;
        if (literal >= literals.size()) {
            throw new MailException("Malformed literal from the mail server");
        }
        return literals.get(literal++);
    }

    private String atom() {
        int start = pos;
        int depth = 0;
        // cn1-rule: BracketsByHand - an atom of IMAP cannot hold a quote, so only the section's brackets count
        while (pos < line.length()) {
            char c = line.charAt(pos);
            if (c == '[') {
                depth++;
            } else if (c == ']') {
                depth--;
            } else if (depth <= 0 && (c == ' ' || c == '(' || c == ')')) {
                break;
            }
            pos++;
        }
        return line.substring(start, pos);
    }
}
